package io.github.muxue1230.mi.plc.runtime;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/**
 * One Pre/Post barrier per level tick. Jobs operate only on detached CPU state. The caller owns
 * world access, checks the epoch again and commits the returned list in its existing UUID order.
 */
public final class ScanBatch<T> implements AutoCloseable {
    public static final int DIRECT_LIMIT = 4096;
    public static final long POST_NANOS = 5_000_000L;
    public enum Status { OK, OVERLOAD, TIMEOUT, FAILED }

    @FunctionalInterface
    public interface Operation<T> {
        T run(BooleanSupplier cancelled);
    }

    public record Job<T>(UUID id, long epoch, int estimate, Operation<T> work) {
        public Job {
            Objects.requireNonNull(id);
            Objects.requireNonNull(work);
            if (estimate < 0) throw new IllegalArgumentException("Negative cycle estimate");
        }
    }

    /** Host timing is outside the ISA. Keep the exceptions so the same tick can be replayed offline. */
    public record Event(UUID id, long epoch, Status status, int queueDepth,
                        long started, long finished, long waited) {
        public Event {
            Objects.requireNonNull(id);
            Objects.requireNonNull(status);
            if (queueDepth < 0 || waited < 0) throw new IllegalArgumentException("Invalid timing data");
        }
    }

    /** Wall times through the Post barrier only. Dispatch includes submission and queueing.
     * Workers may still be in flight at the cutoff. No timing is used to alter the deadline. */
    public record Timing(long executionNanos, long maxDispatchNanos, long maxExecutionNanos,
                         int notStarted, int running) {
        public static final Timing EMPTY = new Timing(0, 0, 0, 0, 0);
    }

    public record Result<T>(Event event, T value, RuntimeException error, BooleanSupplier exited) {
        public boolean success() { return event.status() == Status.OK; }
    }

    private static final BooleanSupplier DONE = () -> true;
    private final ThreadPoolExecutor executor;
    private final Semaphore queueSlots, available;
    private final ConcurrentLinkedQueue<Queued> backlog = new ConcurrentLinkedQueue<>();
    private final Runnable drain = this::drain;
    private final int workers, capacity;
    private final long waitNanos;

    public ScanBatch() {
        this(Math.clamp(Runtime.getRuntime().availableProcessors() - 2, 1, 4), POST_NANOS);
    }

    ScanBatch(int workers, long waitNanos) {
        if (workers < 1 || workers > 4 || waitNanos < 0) throw new IllegalArgumentException();
        this.workers = workers;
        this.waitNanos = waitNanos;
        capacity = Math.max(8, 4 * workers);
        // Only wake-up requests are assigned to threads. Actual work stays in a
        // shared bounded FIFO until a running worker is ready to execute it.
        queueSlots = new Semaphore(capacity);
        available = new Semaphore(workers);
        executor = new ThreadPoolExecutor(workers, workers, 0, TimeUnit.SECONDS,
                new LinkedTransferQueue<>(), Thread.ofPlatform().daemon().name("mi-plc-worker-", 1).factory(),
                new ThreadPoolExecutor.AbortPolicy());
        executor.prestartAllCoreThreads();
    }

    public int workers() { return workers; }
    public int capacity() { return capacity; }

    private void wake() {
        if (!available.tryAcquire()) return;
        try {
            executor.execute(drain);
        } catch (RejectedExecutionException stopped) {
            available.release();
            // close() drains pending work. Never run a rejected job on the caller.
        }
    }

    private void drain() {
        try {
            Queued work;
            while (!executor.isShutdown() && (work = backlog.poll()) != null) {
                queueSlots.release();
                work.run();
            }
        } finally {
            available.release();
            // Close the race between the last empty poll and a concurrent submission.
            if (!backlog.isEmpty() && !executor.isShutdown()) wake();
        }
    }

    private void enqueue(Queued work) {
        if (!queueSlots.tryAcquire()) {
            work.reject(Status.OVERLOAD);
            return;
        }
        backlog.add(work);
        if (executor.isShutdown()) remove(work);
        else wake();
    }

    private void remove(Queued work) {
        if (backlog.remove(work)) {
            queueSlots.release();
            work.reject(Status.TIMEOUT);
        }
    }

    private interface Queued extends Runnable {
        void reject(Status status);
    }

    /** A packet has one queue slot. Every chassis has its own cancellation flag, completion time and result. */
    private final class Packet implements Queued {
        private final List<Ticket> tickets;
        Packet(List<Ticket> tickets) {
            this.tickets = tickets;
            for (var t : tickets) t.packet = this;
        }
        @Override public void run() { for (var t : tickets) t.run(); }
        @Override public void reject(Status status) { for (var t : tickets) t.reject(status); }
    }

    private final class Ticket implements Queued {
        Packet packet;
        final Job<T> job;
        final CountDownLatch ready;
        final ScanCancellation cancel = new ScanCancellation();
        final int queued;
        final long started = System.nanoTime();
        volatile boolean exited;
        volatile long finished;
        volatile long workStart;
        T value;
        RuntimeException error;
        Status rejected;

        Ticket(Job<T> job, CountDownLatch ready) {
            this.job = job;
            this.ready = ready;
            queued = capacity - queueSlots.availablePermits();
        }

        @Override public void run() {
            try {
                if (!cancel.getAsBoolean()) {
                    workStart = System.nanoTime();
                    value = Objects.requireNonNull(job.work.run(cancel));
                }
            } catch (RuntimeException e) {
                error = e;
            } finally {
                finish();
            }
        }

        void finish() {
            finished = System.nanoTime();
            exited = true;
            ready.countDown();
        }

        @Override public void reject(Status reason) {
            rejected = reason;
            finish();
        }

        void abandon() {
            cancel.request();
            // A queued packet has not started any member. Its members share this deadline.
            remove(packet == null ? this : packet);
        }

        BooleanSupplier exitFlag() { return exited ? DONE : () -> exited; }

        Result<T> resolve(long deadline, long waited, boolean direct) {
            boolean complete = exited;
            long end = complete ? finished : System.nanoTime();
            Status status = rejected;
            if (status == null) {
                if (!complete || !direct && end - deadline > 0) {
                    status = Status.TIMEOUT;
                    abandon();
                } else status = error == null && value != null ? Status.OK : Status.FAILED;
            }
            var event = new Event(job.id, job.epoch, status, queued, started, end, waited);
            return new Result<>(event, status == Status.OK ? value : null, status == Status.FAILED ? error : null,
                    exitFlag());
        }
    }

    public final class Pending {
        private final List<Ticket> jobs;
        private final CountDownLatch ready;
        private final boolean direct;
        private boolean closed;
        private long observedAt;

        private Pending(List<Job<T>> input, Map<UUID, Event> replay, boolean offline) {
            var sorted = new ArrayList<>(input);
            sorted.sort(Comparator.comparing(Job::id));
            long cycles = 0;
            UUID previous = null;
            for (var job : sorted) {
                if (job.id.equals(previous)) throw new IllegalArgumentException("Duplicate chassis id " + job.id);
                previous = job.id;
                cycles += job.estimate;
                var event = replay.get(job.id);
                if (event != null && (!event.id.equals(job.id) || event.epoch != job.epoch
                        || (event.status != Status.TIMEOUT && event.status != Status.OVERLOAD))) {
                    throw new IllegalArgumentException("Invalid replay event");
                }
            }
            // Replay runs without a second wall-clock decision. Only recorded host faults are injected.
            direct = cycles < DIRECT_LIMIT || offline;
            jobs = new ArrayList<>(sorted.size());
            ready = new CountDownLatch(sorted.size());
            if (direct) {
                for (var job : sorted) {
                    var ticket = new Ticket(job, ready);
                    jobs.add(ticket);
                    var event = replay.get(job.id);
                    if (event != null) ticket.reject(event.status);
                    else ticket.run();
                }
                return;
            }
            for (int start = 0; start < sorted.size();) {
                int total = sorted.get(start).estimate(), end = start + 1;
                while (end < sorted.size() && end - start < 8
                        && sorted.get(end).estimate() <= DIRECT_LIMIT / 2 - total) {
                    total += sorted.get(end++).estimate();
                }
                Queued work;
                if (end == start + 1) {
                    var ticket = new Ticket(sorted.get(start++), ready);
                    jobs.add(ticket);
                    work = ticket;
                } else {
                    var members = new ArrayList<Ticket>(end - start);
                    while (start < end) {
                        var ticket = new Ticket(sorted.get(start++), ready);
                        members.add(ticket);
                        jobs.add(ticket);
                    }
                    work = new Packet(members);
                }
                enqueue(work);
            }
        }

        public boolean direct() { return direct; }

        /** Wall time spent in completed jobs, summed across workers. Excludes time in the queue. */
        public long executionNanos() {
            long total = 0;
            for (var job : jobs) {
                if (job.exited && job.workStart != 0) total += job.finished - job.workStart;
            }
            return total;
        }

        /** Diagnostics for an observed batch. The Pre/Post path never waits for a late worker here. */
        public Timing timing() {
            if (!closed) throw new IllegalStateException("Batch has not been collected");
            long total = 0, dispatch = 0, execution = 0;
            int notStarted = 0, running = 0;
            for (var job : jobs) {
                if (job.rejected == Status.OVERLOAD) continue;
                long start = job.workStart;
                if (start == 0 || start - observedAt > 0) {
                    notStarted++;
                    dispatch = Math.max(dispatch, observedAt - job.started);
                    continue;
                }
                dispatch = Math.max(dispatch, start - job.started);
                long end = job.finished;
                if (end == 0 || end - observedAt > 0) {
                    end = observedAt;
                    running++;
                }
                long elapsed = end - start;
                execution = Math.max(execution, elapsed);
                total += elapsed;
            }
            return new Timing(total, dispatch, execution, notStarted, running);
        }

        /** A single timed wait. Even a job that finishes while results are being collected must meet the original deadline. */
        public List<Result<T>> post() {
            if (closed) throw new IllegalStateException("Batch already closed");
            closed = true;
            long start = System.nanoTime(), deadline = start + waitNanos;
            if (!direct && ready.getCount() > 0) {
                try {
                    ready.await(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            observedAt = System.nanoTime();
            long waited = direct ? 0 : observedAt - start;
            var out = new ArrayList<Result<T>>(jobs.size());
            for (var ticket : jobs) out.add(ticket.resolve(deadline, waited, direct));
            return List.copyOf(out);
        }

        public void cancel() { cancelAndTrack(); }

        /**
         * Drop a level without waiting for Post. Removing a queued packet is synchronous,
         * but an executing worker may still own a snapshot for this chassis ID.
         */
        public Map<UUID, BooleanSupplier> cancelAndTrack() {
            if (closed) return Map.of();
            closed = true;
            observedAt = System.nanoTime();
            for (var ticket : jobs) if (!ticket.exited) ticket.cancel.request();
            for (var ticket : jobs) if (!ticket.exited) ticket.abandon();
            var draining = new HashMap<UUID, BooleanSupplier>();
            for (var ticket : jobs) if (!ticket.exited) draining.put(ticket.job.id(), ticket.exitFlag());
            return Map.copyOf(draining);
        }
    }

    public Pending pre(List<Job<T>> jobs) {
        if (executor.isShutdown()) throw new IllegalStateException("PLC worker pool stopped");
        return new Pending(jobs, Map.of(), false);
    }

    public List<Result<T>> replay(List<Job<T>> jobs, List<Event> faults) {
        Map<UUID, Event> recorded = new HashMap<>();
        for (var event : faults) {
            if (recorded.putIfAbsent(event.id, event) != null) throw new IllegalArgumentException("Duplicate event");
        }
        if (jobs.stream().filter(j -> recorded.containsKey(j.id)).count() != recorded.size()) {
            throw new IllegalArgumentException("Unknown chassis in replay");
        }
        return new Pending(jobs, recorded, true).post();
    }

    @Override public void close() {
        executor.shutdownNow();
        Queued task;
        while ((task = backlog.poll()) != null) {
            queueSlots.release();
            task.reject(Status.TIMEOUT);
        }
    }
}
