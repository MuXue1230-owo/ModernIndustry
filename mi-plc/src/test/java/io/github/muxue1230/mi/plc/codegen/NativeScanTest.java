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

    @Test
    void narrowDivisionSkipsOnlyLeadingZeroQuotientBits() {
        int[] values = {0, 1, 2, 15, 20, 127, 128, 255, 256, 257, 1510, 4095, 4096, 65535, 65536, 65537,
                8388607, 8388608, Integer.MAX_VALUE, -1, -20, -255, -65536, Integer.MIN_VALUE};
        for (var model : List.of(RISC_1, CISC_2, RISC_2)) {
            var machine = build(model, "VAR a, b, q, r, product : INT; END_VAR\nq := a / b; r := a MOD b; product := a * b;");
            long tick = 0;
            for (int a : values) for (int b : values) {
                if (b == 0) continue;
                assertTrue(machine.preset("a", a));
                assertTrue(machine.preset("b", b));
                // Measure correctness independently of the installed board's production watchdog.
                var scan = machine.scan(++tick, Map.of(), PROFILES, 100_000, List.of());
                String where = model + " " + a + " / " + b;
                assertNull(scan.fault(), where);
                assertEquals(a / b, machine.inspect("q"), where);
                assertEquals(a % b, machine.inspect("r"), where);
                assertEquals(a * b, machine.inspect("product"), where);
            }
        }
        var small = build(RISC_1, "VAR v : INT := 15; full : INT := 20; n : INT; END_VAR\nn := (v * 100 + full / 2) / full;");
        scan(small, Map.of());
        assertEquals(75, small.inspect("n"));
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
            var writes = new java.util.concurrent.atomic.AtomicInteger();
            plc.bios().cpu().bus().observe((pc, access, address, width, value) -> {
                if (access == io.github.muxue1230.mi.plc.bus.MemoryBus.Access.WRITE) writes.incrementAndGet();
            });
            plc.forces(Map.of("count", (double) 0x10304, "buf[4]", (double) 0x20506));
            scan(plc, Map.of());
            assertEquals(0x10304, plc.inspect("count"));
            assertEquals(0x20506, plc.inspect("buf[4]"));
            assertEquals(0x10304 + 0x20506, plc.inspect("observed"));
            assertTrue(writes.getAndSet(0) > 0);
            plc.forces(Map.of());
            scan(plc, Map.of());
            assertTrue(writes.get() > 0);
            assertEquals(0x10305 + 17, plc.inspect("observed"));
        }));
        return tests;
    }

    @Test
    void scaledCiscArrayAddressesRejectAHighHalfOrANegativeIndexBeforeAnyWrite() {
        String source = """
                VAR index, value, seen : INT; enabled : BOOL;
                    words : ARRAY[3..6] OF INT; flags : ARRAY[3..6] OF BOOL; END_VAR
                words[index] := value;
                flags[index] := TRUE;
                seen := words[index];
                enabled := flags[index];
                """;
        for (var model : List.of(CISC_2, CISC_3)) {
            var program = PlcToolchain.compile(model.hardware, ST, source);
            assertTrue(program.assembly().contains("CX*4"), program::assembly);
            for (int index : new int[]{3, 6, 2, 7, -1, 0x10003, -65533, Integer.MIN_VALUE}) {
                var plc = machine(model, program.image());
                assertTrue(plc.preset("index", index));
                assertTrue(plc.preset("value", 0x77665544));
                var scan = plc.scan(4, Map.of(), PROFILES);
                boolean valid = index >= 3 && index <= 6;
                if (valid) {
                    assertTrue(scan.success(), scan::toString);
                    assertEquals(0x77665544, plc.inspect("seen"));
                    assertEquals(1, plc.inspect("enabled"));
                } else assertEquals(CpuFault.Code.FAULT_INDEX, scan.fault().code());
                for (int j = 3; j <= 6; j++) {
                    assertEquals(index == j ? 0x77665544 : 0, plc.inspect("words[" + j + "]"));
                    assertEquals(index == j ? 1 : 0, plc.inspect("flags[" + j + "]"));
                }
            }
        }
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
    void repeatedTimerAndControllerScansFitTheRealTierTwoBudget() throws java.io.IOException {
        for (String name : List.of("02_batch_dosing_timers", "03_ladder_safety_interlock", "06_fb_cascade_controllers")) {
            String source = PlcToolchainTest.fixture("benchmarks/" + name + ".mipl");
            var language = io.github.muxue1230.mi.plc.frontend.SourceLanguage.MIXED;
            var risc = machine(RISC_2, PlcToolchain.compile(RISC_2.hardware, language, source).image());
            var cisc = machine(CISC_2, PlcToolchain.compile(CISC_2.hardware, language, source).image());
            for (int i = 0; i < 32; i++) {
                scan(risc, Map.of());
                scan(cisc, Map.of());
                assertEquals(cisc.inspect("out"), risc.inspect("out"), name + " scan " + i);
            }
        }
    }

    @Test
    void nestedCiscCountersCrossBothHalfWordAndSignBoundariesThroughLiveRestores() {
        var nativeCode = PlcToolchain.compile(CISC_2.hardware, ST, """
                SCAN 1
                VAR total, runs : INT; END_VAR
                TASK batch : BACKGROUND ON go TIMEOUT := 1024
                    total := 0;
                    runs := 0;
                    FOR i := 65534 TO 65537 DO
                        FOR j := 4 TO -4 BY -2 DO
                            total := total + i + j;
                            runs := runs + 1;
                            YIELD;
                        END_FOR;
                    END_FOR;
                END_TASK
                """);
        assertTrue(nativeCode.assembly().contains("SBB CX, 1"));
        assertTrue(nativeCode.assembly().contains("SBB CX, 65535"));
        var image = nativeCode.image();
        var cpu = machine(CISC_2, image);
        var uninterrupted = machine(CISC_2, image);
        int jobs = 0;
        do {
            var start = Map.of("go", 1d);
            assertEquals(scan(uninterrupted, start), scan(cpu, start));
            var state = cpu.save();
            cpu = machine(CISC_2, image);
            cpu.restore(state);
            assertArrayEquals(uninterrupted.save(), cpu.save());
            assertTrue(++jobs < 100);
        } while (cpu.activeTasks() > 0);
        assertTrue(jobs > 20);
        assertEquals(20, cpu.inspect("runs"));
        assertEquals(1_310_710, cpu.inspect("total"));
        assertEquals(1, cpu.inspect("batch.DONE"));
    }

    @Test
    void compactStoresKeepTheLowThenHighWritesIncludingRepeatedConstants() {
        var cpu = build(CISC_2, """
                VAR a, b, c, d, e, f, g, h : INT; END_VAR
                a := 1;
                b := 127;
                c := 65537;
                d := 327682;
                e := 1;
                f := 65537;
                g := 127;
                h := 0;
                """);
        var observed = new ArrayList<Integer>();
        cpu.bios().cpu().bus().observe((pc, access, address, width, value) -> {
            if (access == io.github.muxue1230.mi.plc.bus.MemoryBus.Access.WRITE
                    && address >= 32768 && address < 32800) {
                assertEquals(2, width);
                observed.add(address);
            }
        });
        scan(cpu, Map.of());
        assertEquals(java.util.stream.IntStream.range(0, 16).map(i -> 32768 + i * 2).boxed().toList(), observed);
        int[] expected = {1, 127, 65537, 327682, 1, 65537, 127, 0};
        for (int i = 0; i < expected.length; i++) assertEquals(expected[i], cpu.inspect(Character.toString('a' + i)));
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
    void pairedConversionKeepsTheEntireUnsignedWordAndTheWideFallbackExact() {
        var plc = build(CISC_2, "VAR x : INT; out : REAL; END_VAR\nout := x;");
        for (int i = 0; i <= 65535; i++) {
            assertTrue(plc.preset("x", i));
            scan(plc, Map.of());
            assertEquals((double) i, plc.inspect("out"));
        }
        for (int i : new int[]{Integer.MIN_VALUE, -65535, -1, 65536, 16777217, 16777219, Integer.MAX_VALUE}) {
            assertTrue(plc.preset("x", i));
            scan(plc, Map.of());
            assertEquals((double) (float) i, plc.inspect("out"));
        }
    }

    @Test
    void pairedRealSumChecksTheWholeRangeAndPreservesBinary32Order() {
        String source = """
                VAR buf : ARRAY[3..11] OF REAL; first, count : INT; out : REAL; END_VAR
                out := ARR_SUM(buf, first, count);
                """;
        var plc = build(CISC_2, source);
        float[] data = {90, 16777216, 1, -16777216, -0.0f, 0, Float.MIN_VALUE, 0, 90};
        var buf = plc.layout().arrays().get("buf");
        for (int i = 0; i < data.length; i++)
            plc.bios().cpu().bus().supply(buf.element(i + 3).offset(), 4, Float.floatToRawIntBits(data[i]));
        assertTrue(plc.preset("first", 4));
        for (int n = 0; n <= 7; n++) {
            assertTrue(plc.preset("count", n));
            scan(plc, Map.of());
            float expected = 0;
            for (int i = 1; i <= n; i++) expected += data[i];
            assertEquals(Float.floatToRawIntBits(expected), Float.floatToRawIntBits((float) plc.inspect("out")));
        }
        plc.bios().cpu().bus().supply(buf.element(4).offset(), 4, 0x7fc00001);
        assertEquals(CpuFault.Code.FAULT_NON_FINITE, plc.scan(100, Map.of(), PROFILES).fault().code());
        var invalid = build(CISC_2, source);
        assertTrue(invalid.preset("first", 11));
        assertTrue(invalid.preset("count", 2));
        assertEquals(CpuFault.Code.FAULT_INDEX, invalid.scan(4, Map.of(), PROFILES).fault().code());
    }

    @Test
    void pairedRealSumResumesWithPointerAndAccumulatorAcrossSaves() {
        var code = PlcToolchain.compile(CISC_2.hardware, ST, """
                VAR buf : ARRAY[0..63] OF REAL; out : REAL; END_VAR
                TASK reduce : BACKGROUND ON go
                  out := ARR_SUM(buf, 0, 64);
                END_TASK
                """);
        var plc = machine(CISC_2, code.image());
        for (int i = 0; i < 64; i++) assertTrue(plc.preset("buf[" + i + "]", i - 32));
        int scans = 0;
        do {
            scan(plc, Map.of("go", 1d));
            var state = plc.save();
            plc = machine(CISC_2, code.image());
            plc.restore(state);
            assertTrue(++scans < 100);
        } while (plc.activeTasks() > 0);
        assertTrue(scans > 1);
        assertEquals(-32, plc.inspect("out"));
        assertEquals(1, plc.inspect("reduce.DONE"));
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
