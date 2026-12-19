package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bios.MaskRom;
import io.github.muxue1230.mi.plc.codegen.SoftFloat.Op;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.LinkScript;
import io.github.muxue1230.mi.plc.link.LinkedProgram;
import io.github.muxue1230.mi.plc.link.Linker;
import io.github.muxue1230.mi.plc.link.ObjectFile;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static io.github.muxue1230.mi.plc.Target.Isa.*;
import static io.github.muxue1230.mi.plc.codegen.SoftFloat.Op.*;
import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;
import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static java.lang.Float.*;
import static org.junit.jupiter.api.Assertions.*;

class SoftFloatTest {
    private static final List<Target> TARGETS = List.of(R1, R2, new Target(RISC, 32, false),
            C1, C2, new Target(CISC, 32, false));

    private record Result(int raw, CpuFault.Code fault) {
        static Result real(float value) {
            return isFinite(value) ? new Result(floatToRawIntBits(value), null) : error(FAULT_NON_FINITE);
        }
        static Result error(CpuFault.Code code) { return new Result(0, code); }
    }

    private static Result expected(Op op, int x, int y) {
        float a = intBitsToFloat(x), b = intBitsToFloat(y);
        if (op == I2F) return Result.real(x);
        if ((op == FDIV || op == FMOD) && b == 0) return Result.error(FAULT_DIVIDE_BY_ZERO);
        if (!isFinite(a) || op.binary && !isFinite(b)) return Result.error(FAULT_NON_FINITE);
        return switch (op) {
            case FADD -> Result.real(a + b);
            case FSUB -> Result.real(a - b);
            case FMUL -> Result.real(a * b);
            case FDIV -> Result.real(a / b);
            case FMOD -> Result.real(a % b);
            case FCMP -> new Result(a < b ? -1 : a == b ? 0 : 1, null);
            case F2I -> a < -0x1p31f || a >= 0x1p31f ? Result.error(FAULT_CONVERSION) : new Result((int) a, null);
            case FROUND -> Result.real((float) StrictMath.rint(a));
            case FSQRT -> Result.real((float) StrictMath.sqrt(a));
            default -> throw new AssertionError();
        };
    }

    private static final class Runner {
        final Target target;
        final boolean risc;
        final LinkedProgram linked;
        final Processor cpu;
        final Processor.State start;
        final int[] saved;
        final int sp;

        Runner(Target t) { this(t, EnumSet.allOf(Op.class)); }

        Runner(Target t, Set<Op> operations) {
            target = t;
            risc = t.isa() == RISC;
            var library = SoftFloat.object(t, operations);
            assertEquals(operations.stream().map(Op::symbol).sorted().toList(), library.symbols().stream()
                    .filter(ObjectFile.Symbol::global).map(ObjectFile.Symbol::name).sorted().toList());
            var caller = new StringBuilder(".global main\nmain:\n");
            for (Op op : operations) {
                caller.append(".global call_").append(op).append("\ncall_").append(op).append(":\n");
                caller.append(risc ? "BL " : "CALL ").append(op.symbol()).append("\nHLT\n");
            }
            var script = new LinkScript(0, 0, 0, 0, 0, 128, 0,
                    risc ? MaskRom.code(t).exports() : Map.of(), List.of());
            linked = Linker.link(List.of(Assembler.assemble(t, "caller", caller.toString()), library), "main", script);
            assertFalse(linked.target().fpu());
            var post = Bios.post(Hardware.minimum(t), linked.image());
            assertTrue(post.ready(), () -> t + " " + post.failure() + " " + library.text().length);
            cpu = post.machine().cpu();
            saved = risc ? new int[] {4, 5, 6, 7, 8, 9, 10, 11} : new int[] {3, 5, 6, 7};
            sp = cpu.boot().stackTop() - (risc ? 0 : 8);
            if (!risc) cpu.setRegister(4, sp);
            for (int i : saved) cpu.setRegister(i, 0x52340000 + i);
            start = cpu.save();
        }

        long check(Op op, int x, int y) {
            cpu.restore(start);
            cpu.startAt(linked.exports().get("call_" + op));
            if (risc) {
                cpu.setRegister(0, x);
                cpu.setRegister(1, y);
            } else {
                cpu.bus().write(sp, 4, x);
                cpu.bus().write(sp + 4, 4, y);
            }
            long cycles = cpu.run(200_000);
            var result = cpu.fault() == null
                    ? new Result(risc ? cpu.register(0) : cpu.bus().read(sp, 4), null)
                    : Result.error(cpu.fault().code());
            assertEquals(expected(op, x, y), result, () -> "%s %s(%08x,%08x) fault=%s".formatted(target, op, x, y, cpu.fault()));
            if (cpu.fault() == null) {
                assertEquals(Processor.Status.HALTED, cpu.status());
                assertEquals(sp, cpu.register(risc ? 13 : 4));
                assertEquals(0, cpu.callDepth());
                for (int i : saved) assertEquals(0x52340000 + i, cpu.register(i));
                if (!risc) {
                    assertEquals(y, cpu.bus().read(sp + 4, 4));
                    assertEquals(0, (result.raw ^ cpu.register(0)) & (-1 >>> (32 - target.bits())));
                }
            }
            return cycles;
        }
    }

    @Test
    void edgeCasesMatchBinary32IncludingSignedZeroSubnormalsAndHalfwayTies() {
        int[] values = {0, 0x80000000, 1, -1, 0x80000001, 0x007fffff, 0x00800000, 0x00800001,
                0x3effffff, 0x3f000000, 0x3f000001, 0xbf000000, 0x3f800000, 0xbf800000,
                0x3fc00000, 0x40200000, 0xc0200000, 0x4b000000, 0x4effffff, 0x4f000000,
                0xcf000000, 0xcf000001, 0x7f7fffff, 0xff7fffff, 0x7f800000, 0xff800000, 0x7fc00000};
        for (var target : TARGETS) {
            var runner = new Runner(target);
            for (int i = 0; i < values.length; i++) {
                for (Op op : Op.values()) runner.check(op, values[i], values[(i * 7 + 1) % values.length]);
            }
            runner.check(FMOD, 0x7f7fffff, 3);
            runner.check(FMOD, 0xff7fffff, 0x00800001);
            runner.check(FMOD, 0x80000001, 0x80000001);
            for (Op op : List.of(FADD, FSUB, FMUL, FDIV, FMOD, FCMP)) {
                runner.check(op, 0x80000000, 0);
                runner.check(op, 0x80000000, 0x80000000);
                runner.check(op, 0x7f7fffff, 0x7f7fffff);
                runner.check(op, 0x00800000, 0x007fffff);
                runner.check(op, 0x3f800000, 0x33800000);
                runner.check(op, 0x3f800001, 0x33800000);
                runner.check(op, 0x7fc00000, 0);
            }
            runner.check(I2F, 16_777_217, 0);
            runner.check(I2F, 16_777_219, 0);
            runner.check(FMUL, 1, 0x3f000000);
            runner.check(FDIV, 3, 0x40000000);
        }
    }

    @Test
    void seededRawPatternsMatchForEveryOperation() {
        for (var target : TARGETS) {
            var runner = new Runner(target);
            var random = new Random(0x519a3);
            int samples = Integer.parseInt(System.getenv().getOrDefault("MI_PLC_FLOAT_CASES", "32"));
            for (int i = 0; i < Math.max(32, samples); i++) {
                int x = random.nextInt(), y = random.nextInt();
                // 另覆盖指数相等的抵消、次正规数参与乘除。
                if (i % 4 == 1) y = (y & 0x807fffff) | (x & 0x7f800000);
                if (i % 4 == 2) x &= 0x807fffff;
                if (i % 4 == 3) y &= 0x807fffff;
                for (Op op : Op.values()) runner.check(op, x, y);
            }
        }
    }

    @Test
    void representativeNarrowCoreCostsFitAControllerScan() {
        for (Target target : List.of(R1, R2, C2)) {
            var runner = new Runner(target);
            int budget = target == R1 ? 4096 : target == R2 ? 12288 : 8192;
            for (var op : Op.values()) {
                // RISC I 的除法和开方仍需后台执行。
                if (target == R1 && (op == FDIV || op == FSQRT)) continue;
                long used = runner.check(op, 0x40200000, 0x3fc00000);
                assertTrue(used <= budget, () -> target + " " + op + " used=" + used);
            }
        }
    }

    @Test
    void standaloneObjectsOnlyExportSelectedEntryAndLinkWithoutFpu() {
        assertThrows(IllegalArgumentException.class, () -> SoftFloat.object(R1, Set.of()));
        assertFalse(SoftFloat.object(R3, Set.of(FSUB)).target().fpu());
        for (var target : List.of(R1, C2)) {
            for (var op : Op.values()) {
                new Runner(target, Set.of(op)).check(op, 0x40200000, 0x3fc00000);
            }
        }
    }
}
