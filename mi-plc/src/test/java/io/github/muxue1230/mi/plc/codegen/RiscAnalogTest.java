package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bios.MaskRom;
import io.github.muxue1230.mi.plc.codegen.RiscAnalog.Block;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.LinkScript;
import io.github.muxue1230.mi.plc.link.Linker;
import io.github.muxue1230.mi.plc.link.ObjectFile;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static org.junit.jupiter.api.Assertions.*;

class RiscAnalogTest {
    private static final class Runner {
        final boolean risc;
        final Bios bios;
        final Processor cpu;
        final Map<String, Integer> entries;

        Runner(Target target) { this(target, 0); }

        Runner(Target target, int ticks) {
            risc = target.isa() == Target.Isa.RISC;
            var source = new StringBuilder(".global main\nmain:\n");
            for (Block block : Block.values()) {
                source.append(".global call_").append(block).append("\ncall_").append(block).append(": ");
                source.append(risc ? "BL " + block.symbol() : "HW." + block + " [0x8000]").append("\nHLT\n");
            }
            var modules = new ArrayList<ObjectFile>();
            modules.add(Assembler.assemble(target, "call", source.toString()));
            if (risc) {
                var fb = ticks == 0 ? RiscAnalog.build(target, EnumSet.allOf(Block.class))
                        : RiscAnalog.build(target, EnumSet.allOf(Block.class), ticks);
                modules.add(fb.object());
                assertEquals(target.fpu(), fb.required().isEmpty());
                if (!fb.required().isEmpty()) modules.add(SoftFloat.object(target, fb.required()));
            }
            var script = new LinkScript(0, 0, 0, 0, 0, 128, 0,
                    risc ? MaskRom.code(target).exports() : Map.of(), List.of());
            var program = Linker.link(modules, "main", script);
            entries = program.exports();
            bios = Bios.post(Hardware.minimum(target), program.image()).machine();
            cpu = bios.cpu();
            if (risc) for (int i = 4; i < 12; i++) cpu.setRegister(i, 0xa0190000 + i);
        }

        int[] apply(Block block, int[] state, int dt, boolean failure) {
            for (int i = 0; i < state.length; i++) cpu.bus().write(0x8000 + 4 * i, 4, state[i]);
            bios.beginScan(cpu.scan() + 1, 0, dt);
            cpu.startAt(entries.get("call_" + block));
            cpu.setRegister(0, 0x8000);
            cpu.run(500_000);
            if (failure) {
                assertNotNull(cpu.fault(), () -> "Did not trap " + block);
                assertEquals(CpuFault.Code.FAULT_NON_FINITE, cpu.fault().code());
            } else {
                assertEquals(Processor.Status.HALTED, cpu.status(), () -> block + " " + cpu.fault());
                assertEquals(0, cpu.callDepth());
                assertEquals(0xc000, cpu.register(risc ? 13 : 4));
                assertEquals(cpu.bus().read(0x8004, 4), risc ? cpu.register(0) : (cpu.rlo() ? 1 : 0));
                if (risc) for (int i = 4; i < 12; i++) assertEquals(0xa0190000 + i, cpu.register(i));
            }
            int[] result = new int[state.length];
            for (int i = 0; i < result.length; i++) result[i] = cpu.bus().read(0x8000 + 4 * i, 4);
            return result;
        }
    }

    private static int f(float value) { return Float.floatToRawIntBits(value); }

    @Test
    void everyFieldMatchesHardwareAfterRepeatedCallsAndEnableChanges() {
        var reference = new Runner(C2);
        var targets = List.of(new Runner(R1), new Runner(R2), new Runner(R3));
        var random = new Random(0x51ca1e);
        for (var block : Block.values()) {
            int[] state = new int[16];
            for (int i = 0; i < 40; i++) {
                state[0] = i % 5 == 0 ? 0 : 1;
                state[2] = f(random.nextFloat(-200, 200));
                state[3] = f(random.nextFloat(-50, 50));
                switch (block) {
                    case PID -> {
                        state[4] = f(i % 7 == 1 ? -0.0f : -20);
                        state[5] = f(i % 7 == 2 ? 0.0f : 20);
                        state[6] = f(1.5f);
                        state[7] = f(.05f);
                        state[8] = f(.01f);
                        state[9] = i & 1;
                    }
                    case SCALE -> {
                        state[0] = f(random.nextFloat(-500, 500));
                        if (i % 4 == 0) state[3] = state[2];
                        state[4] = f(-10);
                        state[5] = f(20);
                    }
                    case AVG -> {
                        if (i == 0) state[4] = f(Float.NaN);
                    }
                    case RAMP -> {
                        if (i % 7 == 1) state[2] = f(-0.0f);
                        if (i % 3 == 1) state[3] = f(-1000);
                    }
                }
                int dt = (1 + i % 20) * 50;
                var result = reference.apply(block, state, dt, false);
                for (var runner : targets) assertArrayEquals(result, runner.apply(block, state, dt, false),
                        block + " " + runner.cpu.boot().target() + " at " + i);
                state = result;
            }
        }
    }

    @Test
    void everyCompiledScanIntervalMatchesTheDynamicClockBitForBit() {
        var reference = new Runner(C2);
        for (int ticks = 1; ticks <= 20; ticks++) {
            int dt = ticks * 50;
            for (var target : List.of(R1, R2, R3)) {
                var fixed = new Runner(target, ticks);
                for (var block : List.of(Block.PID, Block.AVG, Block.RAMP)) {
                    int[] state = new int[16];
                    state[0] = 1;
                    state[2] = f(7.125f);
                    state[3] = f(3.375f);
                    if (block == Block.PID) {
                        state[4] = f(-100);
                        state[5] = f(100);
                        state[6] = f(.75f);
                        state[7] = f(.125f);
                        state[8] = f(.01f);
                    }
                    for (int i = 0; i < 2; i++) {
                        var result = reference.apply(block, state, dt, false);
                        assertArrayEquals(result, fixed.apply(block, state, dt, false),
                                block + " " + target + " dt=" + dt + " round=" + i);
                        state = result;
                        state[2] = f(1.25f);
                    }
                }
            }
        }
    }

    @Test
    void stationaryPidStillChecksTheDerivativeGainAndPreservesSignedZero() {
        var reference = new Runner(C2);
        for (var target : List.of(R1, R2, R3)) {
            var runner = new Runner(target, 4);
            var start = runner.bios.save();
            for (float error : new float[]{0f, -0f, 3.5f, -3.5f}) {
                for (float gain : new float[]{0f, -0f, Float.MAX_VALUE, -1f, Float.NaN, Float.NEGATIVE_INFINITY}) {
                    runner.bios.restore(start);
                    int[] state = {1, 0, f(0), f(error), f(-10), f(10), f(1), f(-0f),
                            f(gain), 0, 0, f(-0f), f(error), 1, 0};
                    boolean bad = !Float.isFinite(gain);
                    int[] expected = bad ? state : reference.apply(Block.PID, state, 200, false);
                    assertArrayEquals(expected, runner.apply(Block.PID, state, 200, bad),
                            target + " error=" + error + " gain=" + gain);
                }
            }
        }
    }

    @Test
    void nonFiniteInputsAndOverflowBeforeClampingLeaveAllSlotsUntouched() {
        for (var t : List.of(C2, C3, R1, R2, R3)) {
            var r = new Runner(t);
            var start = r.bios.save();
            for (var block : Block.values()) {
                int[] state = switch (block) {
                    case PID -> new int[]{1, 0, f(0), f(2), 0, f(100), f(Float.MAX_VALUE), f(.1f),
                            0, 0, f(1), f(4), f(1.5f), 1, f(90)};
                    case RAMP -> new int[]{1, 0, f(Float.MAX_VALUE), f(Float.MAX_VALUE), f(2e38f), 0};
                    case AVG -> new int[]{1, 0, f(0), f(Float.NaN), f(4), 1};
                    case SCALE -> new int[]{f(1), 0, f(-Float.MAX_VALUE), f(Float.MAX_VALUE), 0, f(1), f(.5f)};
                };
                r.bios.restore(start);
                assertArrayEquals(state, r.apply(block, state, 1000, true), t + " " + block);
            }
        }
    }
}
