package io.github.muxue1230.mi.plc.cpu;

import org.junit.jupiter.api.Test;

import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;
import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static org.junit.jupiter.api.Assertions.*;

class CiscBlocksTest {
    private static Processor block(String op, int n, int width, int dest) {
        var cpu = load(C2, op + "\nHLT");
        cpu.setRegister(6, 0x8000);
        int[] descriptor = {0x8100, dest, n, width};
        for (int i = 0; i < descriptor.length; i++) cpu.bus().write(0x8000 + i * 4, 4, descriptor[i]);
        for (int i = 0; i < 256; i++) cpu.bus().write(0x8100 + i * 4, 4, i + 1);
        return cpu;
    }

    @Test
    void arrayCopyIsAtomicForBoundsOverlapAndSingleMissingCycle() {
        for (int n : new int[]{0, 1, 2, 3, 255, 256}) {
            long expected = 1 + 8 + 2 + Math.ceilDiv(n, 2) + n * 4L;
            var exact = block("ARR_COPY", n, 4, 0x8500);
            assertEquals(expected, exact.step(expected).cycles().total());
            assertNull(exact.fault());
            for (int i = 0; i < n; i++) assertEquals(i + 1, exact.bus().read(0x8500 + i * 4, 4));
            var shortByOne = block("ARR_COPY", n, 4, 0x8500);
            shortByOne.step(expected - 1);
            assertEquals(FAULT_WATCHDOG, shortByOne.fault().code());
            assertArrayEquals(new byte[1024], shortByOne.bus().snapshot(0x8500, 1024));
        }
        var overlap = block("ARR_COPY", 8, 4, 0x8104);
        overlap.run(100);
        for (int i = 0; i < 8; i++) assertEquals(i + 1, overlap.bus().read(0x8104 + i * 4, 4));
        var tooMany = block("ARR_COPY", 257, 4, 0x8500);
        tooMany.run(10000);
        assertEquals(FAULT_INDEX, tooMany.fault().code());
        var cross = block("ARR_COPY", 2, 4, 0xbffc);
        cross.run(100);
        assertEquals(FAULT_SEGFAULT, cross.fault().code());
        assertEquals(0, cross.bus().read(0xbffc, 4));
    }

    @Test
    void sumAndFindCheckEveryElementWithCeilingExecutionCost() {
        var sum = block("ARR_SUM", 5, 4, 0);
        var step = sum.step(128);
        assertEquals(15, sum.register(0));
        assertEquals(new Cycles(1, 5, 18, 0, 0), step.cycles());
        var find = block("ARR_FIND", 6, 4, 3);
        assertEquals(5, find.step(128).cycles().execute());
        assertEquals(2, find.register(0));
        var missing = block("ARR_FIND", 6, 4, 7);
        missing.step(128);
        assertEquals(-1, missing.register(0));
        var invalid = block("ARR_SUM", 5, 3, 0);
        invalid.step(128);
        assertEquals(FAULT_INDEX, invalid.fault().code());
    }

    @Test
    void repeatUsesActualReadAndWriteCountAndRejectsShortBudget() {
        for (boolean move : new boolean[]{true, false}) {
            int total = move ? 18 : 12;
            for (int budget : new int[]{total, total - 1}) {
                var cpu = load(C2, (move ? "REP MOVSD" : "REP STOSD") + "\nHLT");
                cpu.setRegister(0, 0xabbafeed);
                cpu.setRegister(1, 3);
                cpu.setRegister(6, 0x8000);
                cpu.setRegister(7, 0x8010);
                for (int i = 0; i < 3; i++) cpu.bus().write(0x8000 + i * 4, 4, 14 + i);
                var step = cpu.step(budget);
                if (budget == total) {
                    assertEquals(total, step.cycles().total());
                    assertEquals(0, cpu.register(1));
                    assertEquals(move ? 0x800c : 0x8000, cpu.register(6));
                    assertEquals(0x801c, cpu.register(7));
                    for (int i = 0; i < 3; i++) assertEquals(move ? 14 + i : 0xabbafeed, cpu.bus().read(0x8010 + i * 4, 4));
                } else {
                    assertEquals(FAULT_WATCHDOG, step.fault().code());
                    assertEquals(3, cpu.register(1));
                    assertArrayEquals(new byte[12], cpu.bus().snapshot(0x8010, 12));
                }
            }
        }
        var empty = load(C2, "REP MOVSD\nHLT");
        empty.setRegister(6, -1);
        assertEquals(new Cycles(1, 2, 0, 0, 0), empty.step(3).cycles());
    }
}
