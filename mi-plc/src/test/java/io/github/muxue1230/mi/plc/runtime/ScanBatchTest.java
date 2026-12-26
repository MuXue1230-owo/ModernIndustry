package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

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
            assertThrows(IllegalStateException.class, direct::timing);
            var results = direct.post();
            assertEquals(direct.executionNanos(), direct.timing().executionNanos());
            assertEquals(0, direct.timing().running());
            assertEquals(0, direct.timing().notStarted());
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

    @Test void orderedCaptureCanOverlapWorkersButPreservesTheThresholdAndCommitOrder() {
        var first = new CountDownLatch(1);
        var owner = Thread.currentThread();
        try (var pool = new ScanBatch<Integer>(2, TimeUnit.SECONDS.toNanos(2))) {
            var batch = pool.beginOrdered(5);
            batch.add(job(1, DIRECT_LIMIT - 1, cancel -> {
                first.countDown();
                return Thread.currentThread() == owner ? 0 : 1;
            }));
            assertEquals(1, first.getCount());
            assertThrows(IllegalStateException.class, batch::post);
            batch.add(job(2, 1, cancel -> 2));
            await(first); // the third snapshot has not been captured yet
            batch.add(job(4, 12, cancel -> 4));
            assertThrows(IllegalArgumentException.class, () -> batch.add(job(3, 1, cancel -> 3)));
            assertThrows(IllegalArgumentException.class, () -> batch.add(job(4, 1, cancel -> 4)));
            batch.finishPre(); // two candidates were skipped by the caller
            assertFalse(batch.direct());
            assertThrows(IllegalStateException.class, batch::finishPre);
            assertThrows(IllegalStateException.class, () -> batch.add(job(5, 1, cancel -> 5)));
            assertEquals(List.of(1, 2, 4), batch.post().stream().map(Result::value).toList());

            var small = pool.beginOrdered(2);
            small.add(job(1, DIRECT_LIMIT - 1, cancel -> Thread.currentThread() == owner ? 1 : 0));
            small.finishPre();
            assertTrue(small.direct());
            assertEquals(1, small.post().getFirst().value());
        }
    }

    @Test void warmingPeersReuseTheFirstDrainAndKeepSeparateOutcomes() {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var first = new AtomicReference<Thread>();
        try (var pool = new ScanBatch<Integer>(2, TimeUnit.SECONDS.toNanos(2))) {
            var batch = pool.beginOrdered(2);
            batch.add(job(1, DIRECT_LIMIT, cancel -> {
                first.set(Thread.currentThread());
                started.countDown();
                await(release);
                throw new IllegalStateException("one CPU failed");
            }), "firmware");
            try {
                await(started); // A hint must not delay the first scan until finishPre.
                batch.add(job(2, DIRECT_LIMIT, cancel -> Thread.currentThread() == first.get() ? 2 : -1),
                        new String("firmware"));
                batch.finishPre();
            } finally {
                release.countDown();
            }
            var out = batch.post();
            assertEquals(Status.FAILED, out.getFirst().event().status());
            assertEquals(2, out.getLast().value());
            assertEquals(Status.OK, out.getLast().event().status());
        }
    }

    @Test void unrelatedImagesAndLargeBatchesCanStillWakeAnotherWorker() {
        for (int mode = 0; mode < 3; mode++) {
            var started = new CountDownLatch(1);
            var independent = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var pool = new ScanBatch<Integer>(2, TimeUnit.SECONDS.toNanos(2))) {
                var batch = pool.beginOrdered(mode == 2 ? pool.capacity() + 1 : 2);
                batch.add(job(1, DIRECT_LIMIT, cancel -> {
                    started.countDown();
                    await(release);
                    return 1;
                }), "firmware");
                try {
                    await(started);
                    batch.add(job(2, DIRECT_LIMIT, cancel -> {
                        independent.countDown();
                        return 2;
                    }), mode == 0 ? "other" : mode == 1 ? null : "firmware");
                    batch.finishPre();
                    await(independent);
                } finally {
                    release.countDown();
                }
                assertEquals(List.of(1, 2), batch.post().stream().map(Result::value).toList());
            }
        }
    }

    @Test void warmingPeersKeepIndividualCancellationAndReturnQueueSlots() {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var ran = new AtomicInteger();
        try (var pool = new ScanBatch<Integer>(2, TimeUnit.SECONDS.toNanos(2))) {
            var batch = pool.beginOrdered(3);
            batch.add(job(1, DIRECT_LIMIT, cancel -> {
                started.countDown();
                await(release);
                return 1;
            }), "firmware");
            try {
                await(started);
                batch.add(job(2, DIRECT_LIMIT, cancel -> ran.incrementAndGet()), "firmware");
                batch.add(job(3, DIRECT_LIMIT, cancel -> ran.incrementAndGet()), "firmware");
                batch.finishPre();
                var draining = batch.cancelAndTrack();
                assertEquals(java.util.Set.of(new UUID(1, 1)), draining.keySet());
                assertEquals(0, ran.get());
                var next = pool.pre(List.of(job(4, DIRECT_LIMIT, cancel -> 4)));
                var result = next.post().getFirst();
                assertEquals(0, result.event().queueDepth());
                assertEquals(4, result.value());
            } finally {
                release.countDown();
            }
        }
    }

    @Test void abortDuringCaptureDoesNotQuarantineAnUnsubmittedTail() {
        var running = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var tail = new AtomicInteger();
        try (var pool = new ScanBatch<Integer>(1, TimeUnit.SECONDS.toNanos(2))) {
            var batch = pool.beginOrdered(3);
            batch.add(job(1, DIRECT_LIMIT, cancel -> {
                running.countDown();
                await(release);
                return 1;
            }));
            batch.add(job(2, 8, cancel -> tail.incrementAndGet()));
            await(running);
            var held = batch.cancelAndTrack();
            assertEquals(java.util.Set.of(new UUID(1, 1)), held.keySet());
            release.countDown();
            assertTrue(pool.pre(List.of(job(3, DIRECT_LIMIT, cancel -> 3))).post().getFirst().success());
            assertTrue(held.values().iterator().next().getAsBoolean());
            assertEquals(0, tail.get());
        } finally {
            release.countDown();
        }
    }

    @Test void aCancelledWorkerDoesNotPoisonTheNextScanOrStartup() {
        var entered = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        try (var pool = new ScanBatch<Integer>(1, TimeUnit.SECONDS.toNanos(2))) {
            var job = pool.pre(List.of(job(1, DIRECT_LIMIT, cancel -> {
                entered.countDown();
                while (!cancel.getAsBoolean()) Thread.onSpinWait();
                stopped.countDown();
                return 0;
            })));
            await(entered);
            job.cancel();
            await(stopped);
            assertFalse(ScanCancellation.NONE.getAsBoolean());
            Operation<Integer> probe = flag -> flag.getAsBoolean() ? 0 : 1;
            for (int estimate : List.of(1, DIRECT_LIMIT)) {
                var result = pool.pre(List.of(job(1, estimate, probe))).post().getFirst();
                assertTrue(result.success());
                assertEquals(1, result.value());
            }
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
            var timing = pending.timing();
            assertEquals(1, timing.running());
            assertEquals(0, timing.notStarted());
            assertTrue(timing.maxExecutionNanos() > 0);
            assertTrue(timing.executionNanos() >= timing.maxExecutionNanos());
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
            assertEquals(timing, pending.timing(), "Do not count time spent in quarantine");
            assertNull(late.value());
            assertTrue(trailing.post().getFirst().success());
            var replay = pool.replay(jobs, List.of(late.event()));
            assertEquals(Status.TIMEOUT, replay.getFirst().event().status());
            assertEquals(7, replay.getLast().value());
        } finally {
            release.countDown();
        }
    }

    @Test void cancellingALevelRetainsItsExitFenceWithoutRunningQueuedPackets() {
        var entered = new CountDownLatch(1);
        var cancelled = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var extras = new AtomicInteger();
        try (var pool = new ScanBatch<Integer>(1, TimeUnit.SECONDS.toNanos(3))) {
            var pending = pool.pre(List.of(job(1, 4096, cancel -> {
                entered.countDown();
                while (!cancel.getAsBoolean()) Thread.onSpinWait();
                cancelled.countDown();
                await(release);
                return 10;
            }), job(2, 256, cancel -> extras.incrementAndGet()), job(3, 256, cancel -> extras.incrementAndGet())));
            await(entered);
            var draining = pending.cancelAndTrack();
            try {
                await(cancelled);
                assertEquals(java.util.Set.of(new UUID(1, 1)), draining.keySet());
                assertFalse(draining.get(new UUID(1, 1)).getAsBoolean());
                assertThrows(IllegalStateException.class, pending::post);
                pending.cancel();
                assertTrue(pool.pre(List.of(job(5, 3, cancel -> 3))).cancelAndTrack().isEmpty());
            } finally {
                release.countDown();
            }
            // A subsequent full-size job on this sole worker is an exit barrier.
            assertTrue(pool.pre(List.of(job(4, 4096, cancel -> 5))).post().getFirst().success());
            assertTrue(draining.get(new UUID(1, 1)).getAsBoolean());
            assertEquals(0, extras.get());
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

    @Test void anotherWorkerCanFinishTheQueueWhileOneChassisIsBlocked() {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = new ScanBatch<Integer>(2, TimeUnit.SECONDS.toNanos(5))) {
            var blocked = pool.pre(List.of(job(1, 4100, cancel -> {
                entered.countDown();
                await(release);
                return -1;
            })));
            await(entered);
            var caller = Thread.currentThread();
            try {
                for (int round = 0; round < 100; round++) {
                    var work = new ArrayList<Job<Integer>>();
                    var ran = new java.util.concurrent.atomic.AtomicIntegerArray(pool.capacity());
                    for (int i = 0; i < pool.capacity(); i++) {
                        int index = i;
                        work.add(job(i + 2, 3300, cancel -> {
                            if (Thread.currentThread() == caller) throw new IllegalStateException("Caller ran worker job");
                            return ran.incrementAndGet(index);
                        }));
                    }
                    var results = pool.pre(work).post();
                    for (int i = 0; i < results.size(); i++) {
                        var result = results.get(i);
                        assertTrue(result.success(), result::toString);
                        assertEquals(1, result.value());
                        assertEquals(1, ran.get(i));
                        assertEquals(work.get(i).id(), result.event().id());
                        assertEquals(results.getFirst().event().waited(), result.event().waited());
                    }
                }
            } finally {
                release.countDown();
            }
            assertTrue(blocked.post().getFirst().success());
        }
    }

    @Test void cancelledQueueSlotsReturnExactlyOnceForSingleAndGroupedJobs() {
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        try (var pool = new ScanBatch<Integer>(1, TimeUnit.SECONDS.toNanos(5))) {
            var active = pool.pre(List.of(job(1, 4096, cancel -> {
                started.countDown();
                await(release);
                return 0;
            })));
            try {
                await(started);
                for (int round = 0; round < 4; round++) {
                    var work = new ArrayList<Job<Integer>>();
                    for (int i = 0; i < pool.capacity() * 2; i++)
                        work.add(job(i + 2, 1024, cancel -> fail("Queued work escaped")));
                    var queued = pool.pre(work);
                    var rejected = pool.pre(List.of(job(200, 4096, cancel -> fail("Capacity exceeded"))));
                    var event = rejected.post().getFirst().event();
                    assertEquals(Status.OVERLOAD, event.status());
                    assertEquals(pool.capacity(), event.queueDepth());
                    assertTrue(queued.cancelAndTrack().isEmpty());
                }
            } finally {
                release.countDown();
            }
            assertTrue(active.post().getFirst().success());
            assertTrue(pool.pre(List.of(job(2, 4096, cancel -> 1))).post().getFirst().success());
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

    @Test void measuredStationPairsFitOneBoundedQueueAndIsolateErrorsAndRejections() {
        for (boolean measured : new boolean[]{false, true}) {
            var release = new CountDownLatch(1);
            var started = new CountDownLatch(1);
            try (var pool = new ScanBatch<Integer>(1, TimeUnit.SECONDS.toNanos(5))) {
                var blocker = pool.pre(List.of(job(1, DIRECT_LIMIT, cancel -> {
                    started.countDown();
                    await(release);
                    return 1;
                })));
                try {
                    await(started);
                    int accepted = pool.capacity() * (measured ? 2 : 1);
                    var batch = pool.beginOrdered(accepted + 1);
                    var runs = new AtomicInteger();
                    for (int i = 0; i <= accepted; i++) {
                        int id = i + 2;
                        batch.add(job(id, 3208, cancel -> {
                            runs.incrementAndGet();
                            if (id == 2) throw new IllegalStateException("only this station");
                            return id;
                        }), null, measured);
                    }
                    batch.finishPre();
                    release.countDown();
                    assertTrue(blocker.post().getFirst().success());
                    var results = batch.post();
                    assertEquals(accepted, runs.get());
                    assertEquals(Status.FAILED, results.getFirst().event().status());
                    for (int i = 1; i < accepted; i++) {
                        assertEquals(i + 2, results.get(i).value());
                        assertEquals(i / (measured ? 2 : 1), results.get(i).event().queueDepth());
                    }
                    assertEquals(Status.OVERLOAD, results.getLast().event().status());
                } finally {
                    release.countDown();
                }
            }
        }
    }

    @Test void forecastsMixWithCurrentInputsInOrderAndMoveTheCompletionBarrierOnce() {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = new ScanBatch<Integer>(2, TimeUnit.SECONDS.toNanos(3))) {
            var hits = new AtomicInteger();
            Job<Integer> slow = job(2, DIRECT_LIMIT, cancel -> {
                started.countDown();
                await(release);
                return hits.incrementAndGet();
            });
            Job<Integer> fast = job(4, DIRECT_LIMIT, cancel -> 44);
            var early = pool.advanceOrdered(List.of(slow, fast));
            try {
                await(started);
                var batch = pool.beginOrdered(5);
                batch.add(job(1, 2, cancel -> 11));
                assertThrows(IllegalArgumentException.class, () -> batch.adopt(fast, early.getFirst()));
                batch.adopt(slow, early.getFirst());
                assertThrows(IllegalStateException.class, early.getFirst()::discard);
                batch.add(job(3, 25, cancel -> 33));
                batch.adopt(fast, early.getLast());
                batch.finishPre();
                assertFalse(batch.direct());
                release.countDown();
                var out = batch.post();
                assertEquals(List.of(11, 1, 33, 44), out.stream().map(Result::value).toList());
                assertEquals(1, hits.get());
                assertThrows(IllegalStateException.class, () -> pool.beginOrdered(1).adopt(fast, early.getLast()));
                assertThrows(IllegalArgumentException.class,
                        () -> pool.advanceOrdered(List.of(job(1, DIRECT_LIMIT - 1, cancel -> 0))));
            } finally {
                release.countDown();
            }
        }
    }

    @Test void cancelledForecastDoesNotDropValidSiblingsInTheSamePacket() {
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        try (var pool = new ScanBatch<Integer>(1, TimeUnit.SECONDS.toNanos(3))) {
            var blocker = pool.pre(List.of(job(1, DIRECT_LIMIT, cancel -> {
                started.countDown();
                await(release);
                return 1;
            })));
            try {
                await(started);
                var jobs = new ArrayList<Job<Integer>>();
                int count = pool.capacity() * 4;
                for (int i = 0; i < count; i++) {
                    int id = i + 2;
                    jobs.add(job(id, 800_000, cancel -> id == 3 ? fail("Invalidated scan ran") : id));
                }
                var early = pool.advanceOrdered(jobs);
                var actual = pool.beginOrdered(count);
                var exited = early.get(1).discard();
                for (int i = 0; i < count; i++) {
                    if (i == 1) continue;
                    assertTrue(early.get(i).admitted());
                    actual.adopt(jobs.get(i), early.get(i));
                }
                actual.finishPre();
                release.countDown();
                assertTrue(blocker.post().getFirst().success());
                var out = actual.post();
                assertEquals(count - 1, out.size());
                assertTrue(out.stream().allMatch(Result::success));
                assertEquals(2, out.getFirst().value());
                assertEquals(4, out.get(1).value());
                assertTrue(exited.getAsBoolean());
                assertThrows(IllegalArgumentException.class, () -> pool.advanceOrdered(Collections.nCopies(count + 1, jobs.getFirst())));
            } finally {
                release.countDown();
            }
        }
    }

    @Test void measuredHeavyScansFillFourPlacesPerSlotAndStillRejectExcess() {
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        try (var pool = new ScanBatch<Integer>(1, TimeUnit.SECONDS.toNanos(5))) {
            var blocker = pool.pre(List.of(job(1, DIRECT_LIMIT, cancel -> {
                started.countDown();
                await(release);
                return 1;
            })));
            try {
                await(started);
                int accepted = pool.capacity() * 4;
                var batch = pool.beginOrdered(accepted + 1);
                var ran = new AtomicInteger();
                for (int i = 0; i <= accepted; i++) {
                    int id = i + 2;
                    batch.add(job(id, 800_000, cancel -> {
                        ran.incrementAndGet();
                        if (id == 3) throw new IllegalArgumentException("one chassis only");
                        return id;
                    }), null, true);
                }
                batch.finishPre();
                release.countDown();
                assertTrue(blocker.post().getFirst().success());
                var results = batch.post();
                assertEquals(accepted, ran.get());
                for (int i = 0; i < accepted; i++) {
                    var result = results.get(i);
                    assertEquals(i / 4, result.event().queueDepth());
                    if (i == 1) assertEquals(Status.FAILED, result.event().status());
                    else assertEquals(i + 2, result.value());
                }
                assertEquals(Status.OVERLOAD, results.getLast().event().status());
            } finally {
                release.countDown();
            }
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

    @Test void twentyPidLoopsRunOnARealWorkerAndMatchEightSerialScansPerIsa() {
        var code = new StringBuilder("SCAN 2\n");
        for (int i = 1; i <= 20; i++) {
            code.append("p").append(i).append(" := PID(PV := 90, SP := 100, KP := 1, KI := 0.1)\n");
        }
        code.append("out := p1.OUT + p20.OUT;\n");
        var profiles = CpuProfiles.defaults();
        var main = Thread.currentThread();
        for (var model : List.of(CpuModel.CISC_2, CpuModel.RISC_3)) {
            var media = PlcToolchain.compile(model.hardware, code.toString()).image();
            var reference = new PlcMachine(Bios.post(Hardware.minimum(model.hardware), media).machine(), profiles, false);
            var original = reference.detached(null, profiles);
            try (var pool = new ScanBatch<PlcMachine.Scan>(1, POST_NANOS)) {
                for (int tick = 2; tick <= 16; tick += 2) {
                    int now = tick;
                    var cpu = original.detached(null, profiles);
                    var pending = pool.pre(List.of(new Job<>(new UUID(0, 1), 1, 8192, cancel -> {
                        if (Thread.currentThread() == main) throw new IllegalStateException("Expected worker");
                        cpu.bios().cpu().cancellation(cancel);
                        return cpu.scan(now, Map.of(), profiles);
                    })));
                    var serial = reference.scan(now, Map.of(), profiles);
                    // Fence in the same FIFO. Keep host preemption out of the guest cycle comparison.
                    var finished = new CountDownLatch(1);
                    var fence = pool.pre(List.of(new Job<>(new UUID(0, 2), 1, 4096, cancel -> {
                        finished.countDown();
                        return serial;
                    })));
                    await(finished);
                    var result = pending.post().getFirst();
                    assertTrue(result.success(), result::toString);
                    assertTrue(result.value().success() && result.value().cycles() > DIRECT_LIMIT);
                    fence.post();
                    assertEquals(serial, result.value());
                    assertArrayEquals(reference.save(), cpu.save());
                    original = cpu;
                }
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
