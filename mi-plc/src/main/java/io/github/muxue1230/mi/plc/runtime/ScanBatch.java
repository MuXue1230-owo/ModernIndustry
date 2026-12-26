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

    private void enqueue(Queued work, Ticket prior) {
        if (!queueSlots.tryAcquire()) {
            work.reject(Status.OVERLOAD);
            return;
        }
        backlog.add(work);
        if (executor.isShutdown()) remove(work);
        // Check after publication. If the prior job hasn't finished, its drain
        // will see this ticket. Another active worker can still steal it. Keep
        // waking workers when the queue is under pressure.
        else if (prior == null || prior.exited || queueSlots.availablePermits() < workers) wake();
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
        final String warmingImage;
        final int group;
        private CountDownLatch ready;
        final ScanCancellation cancel = new ScanCancellation();
        int queued;
        long started;
        volatile boolean exited;
        volatile long finished;
        volatile long workStart;
        T value;
        RuntimeException error;
        Status rejected;

        Ticket(Job<T> job, CountDownLatch ready, String warmingImage, int group) {
            this.group = group;
            this.job = job;
            this.warmingImage = job.estimate >= DIRECT_LIMIT ? warmingImage : null;
            this.ready = ready;
        }

        void dispatched() {
            started = System.nanoTime();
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

        synchronized void finish() {
            finished = System.nanoTime();
            exited = true;
            ready.countDown();
        }

        // Transfer the completion notification to the real tick. A worker
        // finishing concurrently must release that barrier exactly once.
        synchronized void attach(CountDownLatch barrier) {
            if (exited) barrier.countDown();
            else ready = barrier;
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

    /**
     * A single-use, detached local computation. It has no authority to publish.
     * At the real Pre the caller either validates the full input boundary and
     * adopts it, or cancels just this member without touching its neighbours.
     */
    public final class Advance {
        private Ticket ticket;
        private Advance(Ticket ticket) { this.ticket = ticket; }

        private Ticket current(ScanBatch<T> owner) {
            if (owner != ScanBatch.this || ticket == null) throw new IllegalStateException("Not a live forecast");
            return ticket;
        }

        public boolean admitted() { return current(ScanBatch.this).rejected == null; }

        public BooleanSupplier discard() {
            var t = current(ScanBatch.this);
            ticket = null;
            if (!t.exited) {
                t.cancel.request();
                // A grouped packet can still have valid siblings.
                if (t.packet == null) remove(t);
            }
            return t.exitFlag();
        }
    }

    /** Start heavy deterministic local work only, in a bounded packet batch.
     * No result, exception or side effect can escape until the next real Post. */
    public List<Advance> advanceOrdered(List<Job<T>> jobs) {
        if (jobs.size() > capacity * 4) throw new IllegalArgumentException("Forecast too large");
        var batch = beginOrdered(jobs.size());
        try {
            for (var job : jobs) {
                if (job.estimate < DIRECT_LIMIT) throw new IllegalArgumentException("Small forecast");
                batch.add(job, null, true);
            }
            batch.finishPre();
            var handles = new ArrayList<Advance>(jobs.size());
            for (var t : batch.jobs) handles.add(new Advance(t));
            return handles;
        } catch (RuntimeException | Error failure) {
            batch.cancel();
            throw failure;
        }
    }

    public final class Pending {
        private final List<Ticket> jobs;
        private final CountDownLatch ready;
        private final int maximum;
        private boolean direct = true, sealed, closed;
        private long cycles, observedAt;
        private int submitted;

        private Pending(int maximum) {
            this.maximum = maximum;
            jobs = new ArrayList<>(maximum);
            ready = new CountDownLatch(maximum);
        }

        /** Pre, level thread only. The caller has already taken a detached snapshot.
         * Lower estimates never make a worker batch direct again, so the first
         * complete packets can run while later input snapshots are being prepared. */
        public void add(Job<T> job) { add(job, null); }

        /** A hint for adjacent heavy scans sharing newly generated code. A cold
         * JVM can spend more time updating the same profiling counters across
         * cores than executing the block. Do not hold up the first submission. */
        public void add(Job<T> job, String warmingImage) { add(job, warmingImage, false); }

        private void checkNext(Job<T> job) {
            if (sealed || closed || jobs.size() == maximum) throw new IllegalStateException("Batch full or closed");
            if (!jobs.isEmpty() && jobs.getLast().job.id.compareTo(job.id) >= 0)
                throw new IllegalArgumentException("Expected distinct chassis in UUID order");
        }

        /** A measured burst can outgrow the FIFO even before the first
         * core finishes. Use at most four consecutive heavy scans per slot.
         * Cold work has no reliable cost or load balance yet. */
        public void add(Job<T> job, String warmingImage, boolean measured) {
            checkNext(job);
            int group = 1;
            if (maximum > capacity && measured && job.estimate >= DIRECT_LIMIT / 2)
                group = job.estimate < DIRECT_LIMIT ? 2 : Math.min(4, Math.ceilDiv(maximum, capacity));
            jobs.add(new Ticket(job, ready, maximum <= capacity ? warmingImage : null, group));
            cycles += job.estimate;
            if (cycles >= DIRECT_LIMIT) {
                direct = false;
                dispatch(false);
            }
        }

        /** Adopt the very same job only after validating the current tick's inputs. */
        public void adopt(Job<T> job, Advance advance) {
            var ticket = advance.current(ScanBatch.this);
            if (ticket.job != job || ticket.rejected != null) throw new IllegalArgumentException("Different or rejected forecast");
            checkNext(job);
            direct = false;
            cycles += job.estimate;
            dispatch(true);
            ticket.attach(ready);
            jobs.add(ticket);
            submitted++;
            advance.ticket = null;
        }

        /** Close registration before entering the world tick, including any partial packet. */
        public void finishPre() { finishPre(Map.of()); }

        private void finishPre(Map<UUID, Event> replay) {
            if (sealed || closed) throw new IllegalStateException("Batch already closed");
            sealed = true;
            // A candidate can disappear or fail validation during capture.
            for (int i = jobs.size(); i < maximum; i++) ready.countDown();
            if (!direct) {
                dispatch(true);
                return;
            }
            for (var ticket : jobs) {
                ticket.dispatched();
                submitted++;
                var event = replay.get(ticket.job.id);
                if (event != null) ticket.reject(event.status);
                else ticket.run();
            }
        }

        private void dispatch(boolean last) {
            while (submitted < jobs.size()) {
                int start = submitted, end = start + 1;
                int group = jobs.get(start).group;
                if (group > 1) {
                    while (end < jobs.size() && end - start < group && jobs.get(end).group == group) end++;
                    if (!last && end == jobs.size() && end - start < group) return;
                } else {
                    int total = jobs.get(start).job.estimate;
                    while (end < jobs.size() && end - start < 8
                            && jobs.get(end).job.estimate <= DIRECT_LIMIT / 2 - total) {
                        total += jobs.get(end++).job.estimate;
                    }
                    // Hold an incomplete packet only until the next capture or end of Pre.
                    if (!last && end == jobs.size() && end - start < 8 && total < DIRECT_LIMIT / 2) return;
                }
                for (int i = start; i < end; i++) jobs.get(i).dispatched();
                Queued work = end == start + 1 ? jobs.get(start)
                        : new Packet(new ArrayList<>(jobs.subList(start, end)));
                submitted = end;
                var image = jobs.get(start).warmingImage;
                var prior = image != null && start > 0 ? jobs.get(start - 1) : null;
                enqueue(work, prior != null && image.equals(prior.warmingImage) ? prior : null);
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
            if (!sealed) throw new IllegalStateException("Pre is still capturing jobs");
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
            // An interrupted Pre may own a partial packet that never reached a worker.
            for (int i = submitted; i < jobs.size(); i++) jobs.get(i).reject(Status.TIMEOUT);
            for (var ticket : jobs) if (!ticket.exited) ticket.cancel.request();
            for (var ticket : jobs) if (!ticket.exited) ticket.abandon();
            var draining = new HashMap<UUID, BooleanSupplier>();
            for (var ticket : jobs) if (!ticket.exited) draining.put(ticket.job.id(), ticket.exitFlag());
            return Map.copyOf(draining);
        }
    }

    public Pending beginOrdered(int maximum) {
        if (executor.isShutdown()) throw new IllegalStateException("PLC worker pool stopped");
        return new Pending(maximum);
    }

    private List<Job<T>> sorted(List<Job<T>> jobs) {
        var sorted = new ArrayList<>(jobs);
        sorted.sort(Comparator.comparing(Job::id));
        for (int i = 1; i < sorted.size(); i++) {
            if (sorted.get(i - 1).id.equals(sorted.get(i).id))
                throw new IllegalArgumentException("Duplicate chassis id " + sorted.get(i).id);
        }
        return sorted;
    }

    public Pending pre(List<Job<T>> jobs) {
        var batch = beginOrdered(jobs.size());
        for (var job : sorted(jobs)) batch.add(job);
        batch.finishPre();
        return batch;
    }

    public List<Result<T>> replay(List<Job<T>> jobs, List<Event> faults) {
        Map<UUID, Event> recorded = new HashMap<>();
        for (var event : faults) {
            if (recorded.putIfAbsent(event.id, event) != null) throw new IllegalArgumentException("Duplicate event");
        }
        if (jobs.stream().filter(j -> recorded.containsKey(j.id)).count() != recorded.size()) {
            throw new IllegalArgumentException("Unknown chassis in replay");
        }
        // Offline replay never schedules a second wall-clock decision.
        var batch = new Pending(jobs.size());
        for (var job : sorted(jobs)) {
            var event = recorded.get(job.id);
            if (event != null && (event.epoch != job.epoch
                    || (event.status != Status.TIMEOUT && event.status != Status.OVERLOAD))) {
                throw new IllegalArgumentException("Invalid replay event");
            }
            batch.jobs.add(new Ticket(job, batch.ready, null, 1));
        }
        batch.finishPre(recorded);
        return batch.post();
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
