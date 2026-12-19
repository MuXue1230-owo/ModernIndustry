package io.github.muxue1230.mi.plc.runtime;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.muxue1230.mi.plc.runtime.ScanBatch.*;
import static org.junit.jupiter.api.Assertions.*;

class ScanBatchTest {
    private static Job<Integer> job(int id, int estimate, Operation<Integer> work) {
        return new Job<>(new UUID(1, id), 17, estimate, work);
    }

    @Test void thresholdIsForBatchAndSubmissionOrderIsIrrelevant() throws Exception {
        try (var pool = new ScanBatch<Integer>(1, TimeUnit.SECONDS.toNanos(2))) {
            assertEquals(1, pool.workers());
            assertEquals(8, pool.capacity());
            var caller = Thread.currentThread();
            Operation<Integer> identify = cancel -> Thread.currentThread() == caller ? 1 : 2;
            var direct = pool.pre(List.of(job(2, 2047, identify), job(1, 2048, identify)));
            assertTrue(direct.direct());
            var results = direct.post();
            assertEquals(1, results.getFirst().event().id().getLeastSignificantBits());
            assertTrue(results.stream().allMatch(r -> r.value() == 1 && r.event().waited() == 0));
            assertThrows(IllegalStateException.class, direct::post);
            var workers = pool.pre(List.of(job(1, 2048, identify), job(2, 2048, identify)));
            assertFalse(workers.direct());
            assertTrue(workers.post().stream().allMatch(r -> r.success() && r.value() == 2));
            assertThrows(IllegalArgumentException.class, () -> pool.pre(List.of(job(3, 1, identify), job(3, 2, identify))));
            assertEquals(1, pool.replay(List.of(job(3, 9999, identify)), List.of()).getFirst().value());
        }
    }

    @Test void aLateCpuCannotPublishAndAnUnrelatedCompletedCpuStillCommits() throws Exception {
        var release = new CountDownLatch(1);
        var cancelled = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        var early = new CountDownLatch(1);
        try (var pool = new ScanBatch<Integer>(2, POST_NANOS)) {
            var jobs = List.of(job(1, 8000, cancel -> {
                started.countDown();
                while (!cancel.getAsBoolean()) Thread.onSpinWait();
                cancelled.countDown();
                await(release);
                return 123;
            }), job(2, 200, cancel -> { early.countDown(); return 7; }));
            var pending = pool.pre(jobs);
            await(started);
            await(early);
            // A fence on the second thread makes the success independent of scheduler jitter in this test.
            var fence = new CountDownLatch(1);
            var trailing = pool.pre(List.of(job(9, 5000, cancel -> { fence.countDown(); return 0; })));
            await(fence);
            var results = pending.post();
            var late = results.getFirst();
            assertEquals(Status.TIMEOUT, late.event().status());
            assertNull(late.value());
            assertEquals(7, results.getLast().value());
            assertEquals(late.event().waited(), results.getLast().event().waited());
            await(cancelled);
            assertFalse(late.exited().getAsBoolean());
            release.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (!late.exited().getAsBoolean() && System.nanoTime() < deadline) Thread.onSpinWait();
            assertTrue(late.exited().getAsBoolean());
            assertNull(late.value());
            assertTrue(trailing.post().getFirst().success());
            var replay = pool.replay(jobs, List.of(late.event()));
            assertEquals(Status.TIMEOUT, replay.getFirst().event().status());
            assertEquals(7, replay.getLast().value());
        } finally {
            release.countDown();
        }
    }

    @Test void queueLimitIsDistinctFromTimeoutAndRejectedWorkNeverStarts() {
        var release = new CountDownLatch(1);
        try (var pool = new ScanBatch<Integer>(1, 0)) {
            var started = new CountDownLatch(1);
            var first = pool.pre(List.of(job(1, 4096, cancel -> {
                started.countDown();
                await(release);
                return 0;
            })));
            try {
                await(started);
                var work = new ArrayList<Job<Integer>>();
                var ran = new AtomicInteger();
                for (int i = 0; i <= pool.capacity(); i++) work.add(job(i + 2, 4096, cancel -> ran.incrementAndGet()));
                var jobs = pool.pre(work).post();
                assertEquals(Status.OVERLOAD, jobs.getLast().event().status());
                assertEquals(pool.capacity(), jobs.getLast().event().queueDepth());
                assertEquals(pool.capacity(), jobs.stream().filter(r -> r.event().status() == Status.TIMEOUT).count());
                assertTrue(jobs.stream().allMatch(r -> r.exited().getAsBoolean()));
                var replay = pool.replay(work, jobs.stream().map(Result::event).toList());
                assertEquals(jobs.stream().map(r -> r.event().status()).toList(),
                        replay.stream().map(r -> r.event().status()).toList());
                assertEquals(0, ran.get());
            } finally {
                release.countDown();
                first.cancel();
            }
        }
    }

    @Test void exceptionIsolationAndReplayValidation() {
        try (var pool = new ScanBatch<Integer>()) {
            assertTrue(pool.workers() >= 1 && pool.workers() <= 4);
            assertEquals(Math.max(8, 4 * pool.workers()), pool.capacity());
            var jobs = List.of(job(1, 0, c -> { throw new IllegalStateException("failed"); }), job(2, 1, c -> 2));
            var result = pool.pre(jobs).post();
            assertEquals(Status.FAILED, result.getFirst().event().status());
            assertEquals("failed", result.getFirst().error().getMessage());
            assertEquals(2, result.getLast().value());
            assertThrows(IllegalArgumentException.class, () -> pool.replay(jobs, List.of(result.getLast().event())));
            assertThrows(IllegalArgumentException.class, () -> pool.replay(jobs,
                    List.of(new Event(jobs.getFirst().id(), 16, Status.TIMEOUT, 0, 0, 1, 1))));
        }
    }

    @Test void independentSmallScansShareQueueSlotsAndKeepIndividualResults() {
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        try (var pool = new ScanBatch<Integer>(1, TimeUnit.SECONDS.toNanos(5))) {
            var blocker = pool.pre(List.of(job(1, 4096, cancel -> {
                started.countDown();
                await(release);
                return 1;
            })));
            try {
                await(started);
                var work = new ArrayList<Job<Integer>>();
                for (int i = 0; i < 32; i++) {
                    int id = i + 2;
                    work.add(job(id, 256, cancel -> {
                        if (id == 3) throw new IllegalStateException("one failure");
                        return id;
                    }));
                }
                var batch = pool.pre(work);
                assertFalse(batch.direct());
                release.countDown();
                assertTrue(blocker.post().getFirst().success());
                var results = batch.post();
                assertEquals(32, results.size());
                assertEquals(3, results.getLast().event().queueDepth());
                assertEquals(Status.FAILED, results.get(1).event().status());
                for (int i = 0; i < 32; i++) if (i != 1) assertEquals(i + 2, results.get(i).value());
            } finally {
                release.countDown();
            }
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Worker barrier timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
