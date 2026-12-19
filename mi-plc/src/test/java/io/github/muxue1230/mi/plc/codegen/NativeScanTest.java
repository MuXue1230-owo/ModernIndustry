package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.Binary;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import io.github.muxue1230.mi.plc.runtime.SegmentPlan;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.*;

import static io.github.muxue1230.mi.plc.codegen.PlcToolchainTest.boot;
import static io.github.muxue1230.mi.plc.frontend.SourceLanguage.ST;
import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class NativeScanTest {
    private static final CpuProfiles PROFILES = CpuProfiles.defaults();
    private static final String SUM = """
            VAR 库存 : ARRAY[0..1999] OF INT; 总数, 次数 : INT; END_VAR
            次数 := 次数 + 1;
            TASK 盘点 : BACKGROUND ON go
               总数 := 0;
               FOR i := 0 TO 1999 DO
                 库存[i] := i + 1;
                 总数 := 总数 + 库存[i];
               END_FOR
               pump.run := 1;
            END_TASK
            """;

    private static PlcMachine machine(CpuModel model, byte[] image) {
        return new PlcMachine(boot(model, image), PROFILES, false);
    }

    private static PlcMachine build(CpuModel model, String source) {
        return machine(model, PlcToolchain.compile(model.hardware, ST, source).image());
    }

    private static PlcMachine.Scan scan(PlcMachine plc, Map<String, Double> inputs) {
        var s = plc.scan((plc.bios().cpu().scan() + 1) * plc.layout().scanTicks(), inputs, PROFILES);
        assertNull(s.fault(), s::toString);
        assertTrue(s.cycles() <= s.budget(), s::toString);
        return s;
    }

    @TestFactory
    List<DynamicTest> debuggerPinsSurviveNarrowStoresUntilReleased() {
        var tests = new ArrayList<DynamicTest>();
        for (var model : CpuModel.values()) tests.add(DynamicTest.dynamicTest(model.id, () -> {
            var plc = build(model, """
                    VAR count, observed : INT; buf : ARRAY[3..6] OF INT; END_VAR
                    count := count + 1;
                    buf[4] := 17;
                    observed := count + buf[4];
                    """);
            assertFalse(plc.preset("buf[2]", 17));
            assertFalse(plc.preset("missing", 0));
            assertTrue(plc.preset("count", 3));
            plc.forces(Map.of("count", (double) 0x10304, "buf[4]", (double) 0x20506));
            scan(plc, Map.of());
            assertEquals(0x10304, plc.inspect("count"));
            assertEquals(0x20506, plc.inspect("buf[4]"));
            assertEquals(0x10304 + 0x20506, plc.inspect("observed"));
            plc.forces(Map.of());
            scan(plc, Map.of());
            assertEquals(0x10305 + 17, plc.inspect("observed"));
        }));
        return tests;
    }

    @TestFactory
    List<DynamicTest> twoThousandElementsExactlyOnceThroughRestarts() {
        var tests = new ArrayList<DynamicTest>();
        for (var model : CpuModel.values()) tests.add(DynamicTest.dynamicTest(model.id, () -> {
            byte[] bytes = PlcToolchain.compile(model.hardware, ST, SUM).image();
            var uninterrupted = machine(model, bytes);
            var reloaded = machine(model, bytes);
            int scans = 0, published = 0, liveRestores = 0;
            do {
                var in = Map.of("go", 1d);
                var expected = scan(uninterrupted, in);
                var actual = scan(reloaded, in);
                assertEquals(expected, actual);
                scans++;
                assertTrue(scans < 1000);
                assertEquals(scans, reloaded.symbol("次数"));
                assertEquals(scans, reloaded.symbol("盘点.SCANS"));
                if (!actual.outputs().isEmpty()) {
                    assertEquals(Map.of("pump.RUN", 1d), actual.outputs());
                    published++;
                }
                // Faster backends need fewer scans. Exercise actual suspended states instead of imposing
                // a minimum execution cost on the code generator.
                if (scans <= 5 || scans == 45 || scans == 320) {
                    boolean suspended = reloaded.activeTasks() == 1;
                    if (suspended) liveRestores++;
                    byte[] image = reloaded.save();
                    reloaded = machine(model, bytes);
                    reloaded.restore(image);
                    assertEquals(suspended, reloaded.activeTasks() == 1);
                    assertArrayEquals(image, reloaded.save());
                }
            } while (reloaded.activeTasks() != 0);
            assertTrue(liveRestores >= 3, model + " live task restores " + liveRestores);
            assertEquals(1, published);
            assertEquals(2_001_000, reloaded.symbol("总数"));
            assertEquals(1, reloaded.symbol("盘点.DONE"));
            assertEquals(2000, reloaded.inspect(reloaded.layout().arrays().get("库存").element(1999)));
            assertArrayEquals(uninterrupted.save(), reloaded.save());
            assertTrue(scan(reloaded, Map.of("go", 1d)).outputs().isEmpty());
        }));
        return tests;
    }

    @Test
    void detachedWorkersKeepPreviousBoundaryVisibleAcrossTaskYieldsAndAbandonedScans() {
        for (var model : List.of(RISC_3, CISC_3)) {
            var base = build(model, SUM);
            var reference = build(model, SUM);
            PlcMachine spare = null;
            for (int i = 0; i < 10; i++) {
                var before = base.save();
                var input = Map.of("go", 1d);
                if (i == 2) {
                    var abandoned = base.detached(null, PROFILES);
                    abandoned.bios().cpu().cancellation(() -> true);
                    var cancelled = abandoned.scan(3, input, PROFILES);
                    assertEquals(CpuFault.Code.FAULT_CANCELLED, cancelled.fault().code());
                    assertArrayEquals(before, base.save());
                }
                var next = base.detached(spare, PROFILES);
                var actual = next.scan(i, input, PROFILES);
                assertArrayEquals(before, base.save());
                assertEquals(reference.scan(i, input, PROFILES), actual);
                assertArrayEquals(reference.save(), next.save());
                assertEquals(reference.activeTasks(), next.activeTasks());
                if (i == 0) assertTrue(next.activeTasks() > 0);
                spare = base;
                base = next;
            }
        }
    }

    @Test
    void explicitYieldsRefreshInputButKeepValuesAndTimeoutIsLocal() {
        for (var model : List.of(RISC_3, CISC_3)) {
            var plc = build(model, """
                    VAR n : INT; END_VAR
                    n := n + 1;
                    TASK 读表 : BACKGROUND ON go
                      a := sensor;
                      YIELD;
                      YIELD;
                      b := sensor;
                    END_TASK
                    TASK 慢 : BACKGROUND ON go TIMEOUT := 1
                      YIELD;
                      pump.run := 1;
                    END_TASK
                    """);
            for (int i = 1; i <= 3; i++) {
                var s = scan(plc, Map.of("go", 1d, "sensor", (double) i));
                assertTrue(s.outputs().isEmpty());
                assertEquals(i, plc.symbol("n"));
                assertEquals(1, plc.symbol("a"));
                assertEquals(i == 3 ? 3 : 0, plc.symbol("b"));
                assertEquals(i > 1 ? 1 : 0, plc.symbol("慢.FAULT"));
            }
            assertEquals(1, plc.symbol("读表.DONE"));
            assertEquals(1, plc.symbol("慢.SCANS"));
        }
    }

    @Test
    void aSavedCommandRequiresItsOwnLaterReceiptAndNeverReissuesItself() {
        for (var model : CpuModel.values()) {
            byte[] image = PlcToolchain.compile(model.hardware, ST, """
                    TASK job : BACKGROUND ON go
                      查询 := CALL("mi:order_read", INDEX := 2)
                      result := 查询.RESULT;
                      pump.run := 查询.Q;
                    END_TASK
                    """).image();
            var in = Map.of("go", 1d);
            var plc = machine(model, image);
            var first = scan(plc, in);
            var command = first.requests().getFirst();
            assertEquals("mi:order_read", command.command());
            assertEquals(Map.of("INDEX", 2d), command.numbers());
            assertTrue(first.outputs().isEmpty());
            byte[] bytes = plc.save();
            plc = machine(model, image);
            plc.restore(bytes);
            var wait = scan(plc, in);
            assertTrue(wait.requests().isEmpty());
            assertTrue(wait.outputs().isEmpty());
            var receipt = new PlcMachine.Receipt(command.request(), true, 17, Map.of());
            var result = plc.scan(12, in, PROFILES, 0, List.of(receipt));
            assertNull(result.fault(), result::toString);
            assertEquals(17, plc.symbol("result"));
            assertEquals(Map.of("pump.RUN", 1d), result.outputs());
            assertTrue(result.requests().isEmpty());
            var duplicate = plc.scan(16, in, PROFILES, 0, List.of(receipt));
            assertTrue(duplicate.outputs().isEmpty());
            assertTrue(duplicate.requests().isEmpty());
        }
    }

    @Test
    void rejectSnapshotsWithoutPartialWritesAndRejectOversizedSegmentsWithLocations() {
        var plc = build(RISC_2, SUM);
        var plan = plc.segments();
        long max = plan.all().stream().mapToLong(SegmentPlan.Segment::maximum).max().orElseThrow();
        plan.requireFits(max);
        var rejected = assertThrows(BuildException.class, () -> plan.requireFits(max - 1));
        assertEquals("task.segment_budget", rejected.diagnostic.code());
        scan(plc, Map.of("go", 1d));
        var save = plc.save();
        scan(plc, Map.of("go", 1d));
        byte[] expected = plc.save();
        var stale = build(RISC_2, "x := 0;").save();
        var badCpu = build(RISC_3, SUM).save();
        byte[] truncated = Binary.checked(Arrays.copyOf(save, save.length - 5));
        save[100] ^= 1;
        for (var broken : List.of(save, stale, badCpu, truncated, new byte[0])) {
            assertThrows(IllegalArgumentException.class, () -> plc.restore(broken));
            assertArrayEquals(expected, plc.save());
        }
    }

    @Test
    void periodicWatchdogCancelsTheOutputAndRequiresReset() {
        var plc = build(RISC_3, "pump.run := 1; WHILE 1 DO x := 1; END_WHILE;");
        var result = plc.scan(4, Map.of(), PROFILES);
        assertEquals(CpuFault.Code.FAULT_WATCHDOG, result.fault().code());
        assertEquals(Map.of("pump.RUN", 0d), result.outputs());
        assertThrows(IllegalStateException.class, plc::save);
        assertThrows(IllegalStateException.class, () -> plc.scan(8, Map.of(), PROFILES));
    }

    @Test
    void overlappingArrayCopyPublishesAllDestinationsTogether() {
        for (var model : List.of(RISC_2, RISC_3, CISC_2, CISC_3)) {
            var plc = build(model, """
                    VAR buf : ARRAY[0..256] OF INT; count : INT; END_VAR
                    TASK transfer : BACKGROUND ON go
                      count := ARR_COPY(buf, 1, buf, 0, length);
                    END_TASK
                    """);
            MiIr.Array buf = plc.layout().arrays().get("buf");
            for (int i = 0; i <= 256; i++) plc.bios().cpu().bus().supply(buf.element(i).offset(), 4, i + 11);
            int n = 0;
            do {
                scan(plc, Map.of("go", 1d, "length", 256d));
                int diff = plc.activeTasks() == 0 ? 1 : 0;
                for (int i = 1; i <= 256; i++) assertEquals(i + 11 - diff, plc.inspect(buf.element(i)));
                assertTrue(++n < 100);
            } while (plc.activeTasks() > 0);
            assertEquals(256, plc.symbol("count"));
        }
    }
}
