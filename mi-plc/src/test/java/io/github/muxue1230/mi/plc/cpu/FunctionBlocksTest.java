package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Loader;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.LinkScript;
import io.github.muxue1230.mi.plc.link.Linker;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static org.junit.jupiter.api.Assertions.*;

class FunctionBlocksTest {
    private static Processor instance(String kind, int... values) {
        var cpu = load(C2, "HW." + kind + " [0x8000]\nHLT");
        for (int i = 0; i < values.length; i++) set(cpu, i, values[i]);
        return cpu;
    }

    private static int get(Processor cpu, int i) { return cpu.bus().read(0x8000 + i * 4, 4); }
    private static void set(Processor cpu, int i, int value) { cpu.bus().write(0x8000 + i * 4, 4, value); }
    private static int f(float n) { return Float.floatToIntBits(n); }

    private static boolean update(Processor cpu, long scan) {
        cpu.startAt(0x1000);
        cpu.scanEntry(scan, 50);
        cpu.run(2048);
        assertNull(cpu.fault());
        assertEquals(cpu.rlo(), get(cpu, 1) != 0);
        return cpu.rlo();
    }

    @Test
    void timerInstanceConsumesDeltaAtMostOnceEachScan() {
        var on = instance("TON", 1, 0, 100);
        assertFalse(update(on, 0));
        assertFalse(update(on, 0));
        assertEquals(50, get(on, 3));
        assertTrue(update(on, 1));
        set(on, 0, 0);
        assertFalse(update(on, 1));
        assertEquals(0, get(on, 3));
        var off = instance("TOF", 1, 0, 100);
        assertTrue(update(off, 0));
        set(off, 0, 0);
        assertTrue(update(off, 1));
        assertFalse(update(off, 2));
        var pulse = instance("TP", 1, 0, 100);
        assertTrue(update(pulse, 0));
        assertTrue(update(pulse, 1));
        assertFalse(update(pulse, 2));
        assertFalse(update(pulse, 3));
        set(pulse, 0, 0);
        update(pulse, 4);
        set(pulse, 0, 1);
        assertTrue(update(pulse, 5));
    }

    @Test
    void edgeCountersLatchesAndAlarmsMatchTheScanContract() {
        var rising = instance("TRIGP", 1);
        assertTrue(update(rising, 1));
        assertFalse(update(rising, 2));
        var falling = instance("TRIGN", 0, 0, 1);
        assertTrue(update(falling, 1));
        assertFalse(update(falling, 2));
        var up = instance("CTU", 1, 0, 0, 0, 0, 1);
        assertTrue(update(up, 1));
        assertTrue(update(up, 2));
        assertEquals(1, get(up, 6));
        set(up, 3, 1);
        assertFalse(update(up, 3));
        var down = instance("CTD", 0, 0, 0, 0, 1, 1);
        assertFalse(update(down, 0));
        set(down, 4, 0);
        set(down, 0, 1);
        assertTrue(update(down, 1));
        var both = instance("CTUD", 1, 0, 1, 0, 0, 1);
        assertFalse(update(both, 1));
        assertEquals(0, get(both, 6));
        assertEquals(1, get(both, 9));
        assertTrue(update(instance("SR", 1, 0, 1), 0));
        assertFalse(update(instance("RS", 1, 0, 1), 0));
        var alarm = instance("ALARM", 1);
        assertTrue(update(alarm, 0));
        assertEquals(1, get(alarm, 5));
        set(alarm, 0, 0);
        assertTrue(update(alarm, 1));
        set(alarm, 2, 1);
        assertFalse(update(alarm, 2));
        assertEquals(0, get(alarm, 5));
    }

    @Test
    void pidRampAverageAndScaleUseFiniteSinglePrecisionFields() {
        var pid = instance("PID", 1, 0, f(2), f(5), f(0), f(100), f(2), f(0), f(10));
        assertTrue(update(pid, 0));
        assertEquals(f(6), get(pid, 14));
        set(pid, 0, 0);
        assertFalse(update(pid, 1));
        assertEquals(0, get(pid, 11));
        var ramp = instance("RAMP", 1, 0, f(1), f(10));
        assertFalse(update(ramp, 1));
        assertEquals(f(.5f), get(ramp, 4));
        assertTrue(update(ramp, 2));
        var avg = instance("AVG", 1, 0, f(10), f(.1f));
        assertTrue(update(avg, 1));
        set(avg, 2, f(20));
        update(avg, 2);
        assertEquals(f(15), get(avg, 4));
        var scale = instance("SCALE", f(50), 0, f(0), f(100), f(-10), f(10));
        update(scale, 1);
        assertEquals(f(0), get(scale, 6));
        set(scale, 3, f(0));
        update(scale, 2);
        assertEquals(f(-10), get(scale, 6));
    }

    @Test
    void mailboxWaitsForTheNextScanAndAcceptsOnlyOneMatchingReceipt() {
        var symbols = new Metadata(List.of(), List.of(new Metadata.Mailbox("order", 12)), List.of(), List.of());
        var obj = Assembler.assemble(C2, "mail", ".global main\nmain: HW.MBOX [0x8000]\nHLT");
        var script = new LinkScript(0, 0, 0, 0, 0, 16, 0, Map.of(), symbols.sections());
        var image = Linker.link(List.of(obj), "main", script).image();
        var cpu = new Processor(Loader.load(Hardware.minimum(C2), image));
        set(cpu, 0, 1);
        set(cpu, 2, 12);
        set(cpu, 3, 0x12345678);
        cpu.run(1024);
        assertEquals(Processor.Status.WAITING, cpu.status());
        var req = cpu.request();
        assertEquals(new Processor.Request(0x8000, 12, 1, 0, 0x12345678, 0), req);
        assertEquals(1, get(cpu, 5));
        assertFalse(cpu.complete(req, true, 77));
        cpu.scanEntry(1, 50);
        assertFalse(cpu.complete(new Processor.Request(0x8000, 12, 2, 0, 0x12345678, 0), true, 77));
        assertTrue(cpu.complete(req, true, 77));
        assertFalse(cpu.complete(req, true, 99));
        assertEquals(2, get(cpu, 5));
        assertEquals(77, get(cpu, 6));
        cpu.run(10);
        assertEquals(Processor.Status.HALTED, cpu.status());
        var denied = instance("MBOX", 1, 0, 12);
        denied.run(1024);
        assertEquals(CpuFault.Code.FAULT_CAPABILITY, denied.fault().code());
        assertNull(denied.request());
        assertEquals(1, get(denied, 0));
    }

    @Test
    void mailboxReceiptFollowsTheCurrentTwoPageMappingOrWritesNothing() {
        var symbols = new Metadata(List.of(), List.of(new Metadata.Mailbox("order", 12)), List.of(), List.of());
        var obj = Assembler.assemble(C2, "mail", ".global main\nmain: HW.MBOX [0x7ff0]\nHLT");
        var script = new LinkScript(0, 0, 0, 0, 0, 16, 0, Map.of(), symbols.sections());
        var image = Linker.link(List.of(obj), "main", script).image();
        for (boolean revoke : new boolean[]{false, true}) {
            var cpu = new Processor(Loader.load(Hardware.minimum(C2), image));
            var bus = cpu.bus();
            bus.write(0xb000, 4, 0x9003);
            bus.write(0xb004, 4, 0xa003);
            bus.write(0xf300, 4, 0xb000);
            bus.write(0xf304, 4, 0x7000);
            bus.write(0xf308, 4, 2);
            bus.write(0x7ff0, 4, 1);
            bus.write(0x7ff8, 4, 12);
            cpu.run(1024);
            assertNotNull(cpu.request());
            cpu.resume(cpu.suspend());
            cpu.scanEntry(1, 50);
            bus.write(0xb004, 4, revoke ? 0xa001 : 0x9003);
            assertEquals(!revoke, cpu.complete(cpu.request(), true, 77));
            assertEquals(revoke ? 0 : 1, bus.read(0x9ff4, 4));
            assertEquals(revoke ? 0 : 77, bus.read(0x9008, 4));
            assertEquals(0, bus.read(0xa008, 4));
            if (revoke) {
                assertEquals(CpuFault.Code.FAULT_SEGFAULT, cpu.fault().code());
                assertEquals(0x8000, bus.read(0xf350, 4));
            } else {
                assertNull(cpu.fault());
                assertEquals(2, bus.read(0x8004, 4));
            }
        }
    }

    @Test
    void boundsAndBudgetAreCheckedBeforeMutatingAnyInstanceWord() {
        var bad = load(C2, "HW.TON [0xbff0]\nHLT");
        bad.run(100);
        assertEquals(CpuFault.Code.FAULT_SEGFAULT, bad.fault().code());
        var shortByOne = instance("TON", 1, 0, 50);
        var before = shortByOne.bus().snapshot(0x8000, 28);
        shortByOne.step(3 + 4 + 7 * 2 * 2 - 1);
        assertEquals(CpuFault.Code.FAULT_WATCHDOG, shortByOne.fault().code());
        assertArrayEquals(before, shortByOne.bus().snapshot(0x8000, 28));
    }
}
