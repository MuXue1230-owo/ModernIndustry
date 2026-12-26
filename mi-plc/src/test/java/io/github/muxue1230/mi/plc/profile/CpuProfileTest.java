package io.github.muxue1230.mi.plc.profile;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.cisc.CiscOp;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.isa.Fee;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.Linker;
import io.github.muxue1230.mi.plc.risc.RiscOp;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;

import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class CpuProfileTest {
    @Test
    void ratedFrequenciesArePhysicalAndOverclockingRaisesEnergyPerCycle() {
        var models = List.of(RISC_1, CISC_2, RISC_2, CISC_3, RISC_3);
        int[] rated = {800_000, 3_000_000, 3_500_000, 14_000_000, 15_000_000};
        for (int i = 0; i < models.size(); i++) {
            var model = models.get(i);
            var p = model.defaults();
            int hz = rated[i], limit = io.github.muxue1230.mi.plc.bus.BoardBridge.maximum(model.hardware.bits());
            assertEquals(hz, model.ratedHz());
            assertEquals(p.idleWatts(), p.watts(0, limit / 20, limit));
            assertEquals(p.fullWatts(), p.watts(hz / 20, hz / 20, hz));
            assertEquals(p.watts(100, 300), p.watts(100, 300, 0));
            int fixed = hz / 80;
            assertEquals(p.watts(fixed, hz / 20, hz), p.watts(fixed, hz / 40, hz / 2), 1e-6);
            assertTrue(p.watts(fixed, limit / 20, limit) > p.watts(fixed, hz / 20, hz));
            assertTrue(p.watts(limit / 20, limit / 20, limit) > p.fullWatts());
            assertEquals(p.watts(limit / 20, limit / 20, limit), p.watts(limit, limit / 20, limit));
        }
        assertTrue(CISC_3.defaults().watts(800_000, 800_000, 16_000_000)
                > RISC_3.defaults().watts(800_000, 800_000, 16_000_000));
    }

    @Test
    void physicalPartsHaveFixedCapabilitiesWorldLimitsAndIndependentPower() {
        int[][] expected = {{4096, 100, 500, 1}, {8192, 400, 2000, 2}, {12288, 200, 800, 3},
                {32768, 1200, 8000, 8}, {49152, 600, 3000, 12}};
        var models = List.of(RISC_1, CISC_2, RISC_2, CISC_3, RISC_3);
        var hardware = List.of(R1, C2, R2, C3, R3);
        var parts = List.of("cpu_1", "high_speed_processor", "risc_cpu_2", "cisc_cpu_3", "risc_cpu_3");
        for (int i = 0; i < expected.length; i++) {
            var model = models.get(i);
            int[] row = expected[i];
            assertSame(model, CpuModel.fromItem(parts.get(i)));
            assertSame(model, CpuModel.fromId(model.id));
            assertSame(model, CpuModel.installed(hardware.get(i)));
            var p = model.defaults();
            assertEquals(row[0], p.budget(false));
            assertEquals(4 * row[0], p.budget(true));
            assertEquals(row[1], p.watts(0, row[0]));
            assertEquals((row[1] + row[2]) / 2.0, p.watts(row[0] / 2, row[0]));
            assertEquals(row[2], p.watts(Long.MAX_VALUE, row[0]));
            assertEquals(7 * row[3], model.worldCalls(7, false));
            assertEquals(28 * row[3], model.worldCalls(7, true));
        }
        assertThrows(IllegalArgumentException.class, () -> CpuModel.installed(C1));
        assertThrows(IllegalArgumentException.class, () -> CpuModel.fromItem("fast_cpu"));
        assertEquals(Integer.MAX_VALUE, RISC_3.worldCalls(Integer.MAX_VALUE, true));
    }

    @Test
    void pricesCoverEveryEncodingWithExactWidthAndRounding() {
        int total = 0;
        for (var model : CpuModel.values()) {
            var p = model.defaults();
            for (var op : model.instructions()) {
                total++;
                for (int mask = 0; mask < 4; mask++) {
                    boolean jump = (mask & 1) != 0, mem = (mask & 2) != 0;
                    for (int n : List.of(0, 1, 3, 256)) {
                        int bits = model.hardware.bits();
                        assertEquals(op.fee().cycles(bits, jump, mem, n), p.execute(op, bits, jump, mem, n));
                    }
                }
            }
        }
        assertEquals(567, total);
        var rows = CpuProfile.standardPrices(CISC_3);
        rows.put(0x66, new Fee.Price(3, 0));
        rows.put(0x61, new Fee.Price(7, 3));
        rows.put(0x0f74, new Fee.Price(11, 14));
        rows.put(0x87, new Fee.Price(9, 17));
        rows.put(0xf3ab, new Fee.Price(5, 6));
        var p = new CpuProfile(CISC_3, 100, 400, 20, 100, rows);
        rows.clear();
        assertEquals(6, p.execute(CiscOp.fromCode(0x66), 16, false, false, 0));
        assertEquals(13, p.execute(CiscOp.fromCode(0x61), 8, true, false, 3));
        assertEquals(14, p.execute(CiscOp.fromCode(0x0f74), 16, true, false, 0));
        assertEquals(17, p.execute(CiscOp.fromCode(0x87), 16, true, true, 0));
        assertEquals(5L + 6L * 0xffffffffL, p.execute(CiscOp.fromCode(0xf3ab), 32, true, false, 0xffffffffL));
        assertThrows(IllegalArgumentException.class, () -> p.execute(RiscOp.ADD, 16, true, false, 0));
        assertThrows(IllegalArgumentException.class, () -> p.execute(CiscOp.fromCode(0x61), 16, false, false, 257));
    }

    @Test
    void reloadOnlyChangesNextScanAndReplayKeepsTheLockedVersion() {
        var defaults = CpuProfiles.defaults();
        var all = new EnumMap<>(defaults.models());
        var prices = CpuProfile.standardPrices(CISC_3);
        prices.put(0x40, new Fee.Price(15, 0));
        all.put(CISC_3, new CpuProfile(CISC_3, 32, 123, 1, 7, prices));
        var replacement = defaults.replace(all);
        var obj = Assembler.assemble(C2, "scan", ".global main\nmain: INC AX\nINC AX\nHLT");
        var image = Linker.link(List.of(obj)).image();
        var bios = Bios.post(Hardware.minimum(C3), image).machine();
        var cpu = bios.cpu();
        var first = bios.beginScan(11, 16, 100, defaults);
        assertEquals(16, cpu.bits());
        assertEquals(CISC_3, first.profile().model());
        assertEquals(1, cpu.step(16).cycles().execute());
        var saved = bios.save();
        assertSame(first, bios.beginScan(11, 16, 100, replacement));
        assertThrows(IllegalArgumentException.class, () -> bios.beginScan(11, 17, 150, replacement));
        assertEquals(1, cpu.step(16).cycles().execute());
        var second = bios.beginScan(12, 18, 100, replacement);
        assertEquals(1, second.version());
        assertEquals(32, second.profile().plcBudget());
        assertEquals(8, second.profile().model().worldCalls(1, false));
        cpu.startAt(cpu.boot().entry());
        assertEquals(15, cpu.step(16).cycles().execute());
        bios.restore(saved);
        assertSame(first, bios.beginScan(11, 16, 100, replacement));
        assertEquals(1, cpu.step(16).cycles().execute());
        assertEquals(2, cpu.register(0));
    }

    @Test
    void malformedSetsAreRejectedBeforeTheyCanReplaceTheActiveTable() {
        var profiles = CpuProfiles.defaults();
        var partial = new EnumMap<>(profiles.models());
        partial.remove(RISC_1);
        assertThrows(IllegalArgumentException.class, () -> profiles.replace(partial));
        partial.put(RISC_1, CISC_2.defaults());
        assertThrows(IllegalArgumentException.class, () -> profiles.replace(partial));
        var prices = new HashMap<>(RISC_1.defaults().prices());
        prices.remove(RiscOp.HLT.code());
        assertThrows(IllegalArgumentException.class, () -> new CpuProfile(RISC_1, 1, 1, 0, 1, prices));
        assertThrows(IllegalArgumentException.class, () -> new Fee.Price(-1, 0));
        assertEquals(5, profiles.models().size());
        assertEquals(0, profiles.version());
    }
}
