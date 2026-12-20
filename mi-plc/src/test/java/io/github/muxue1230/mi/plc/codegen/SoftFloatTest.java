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
    void zeroAndSparseSignificandsUseTheSameRoundingAndExceptionalCasesAsBinary32() {
        int[] samples = {0, 0x80000000, 1, 0x80000001, 0x007fffff, 0x00800000, 0x00800001,
                0x300fffff, 0x3effffff, 0x3f800000, 0xbf800000, 0x3f800001, 0x7f7fffff,
                0xff7fffff, 0x7f800000, 0x7fc00000};
        for (var target : TARGETS) {
            var runner = new Runner(target);
            for (int x : samples) {
                for (int y : new int[]{0, 0x80000000, x, x ^ Integer.MIN_VALUE}) {
                    for (var op : List.of(FADD, FSUB, FCMP, FDIV)) runner.check(op, x, y);
                }
                for (int y : new int[]{1, 0x00800000, 0x3f000000, 0xbf800000, 0x40000000, 0x7f000000}) {
                    runner.check(FDIV, x, y);
                    runner.check(FMUL, x, y);
                }
                for (int high = 0; high < 8; high++) {
                    int y = 0x3f800000 | high << 20;
                    runner.check(FMUL, x, y);
                    runner.check(FMUL, y ^ Integer.MIN_VALUE, x);
                    runner.check(FMUL, x, y | 1);
                }
            }
        }
    }

    @Test
    void comparisonRespectsTheFirstDifferingLaneAndRejectsNonFiniteInputs() {
        int[] magnitudes = {0, 1, 0xff, 0x100, 0x10000, 0x007fffff, 0x00800000, 0x3f800000,
                0x3f800001, 0x3f800080, 0x3f808000, 0x3f810000, 0x40000000, 0x7f7fffff, 0x7f800000, 0x7fc00000};
        for (var target : TARGETS) {
            var runner = new Runner(target, EnumSet.of(FCMP));
            for (int a : magnitudes) for (int b : magnitudes) {
                runner.check(FCMP, a, b);
                runner.check(FCMP, a | Integer.MIN_VALUE, b | Integer.MIN_VALUE);
                runner.check(FCMP, a | Integer.MIN_VALUE, b);
                runner.check(FCMP, a, b | Integer.MIN_VALUE);
            }
        }
    }

    @Test
    void roundingRespectsTiesAtEveryShiftCountAndCarriesIntoTheExponent() {
        for (var target : TARGETS) {
            var runner = new Runner(target);
            for (int bit = 0; bit <= 23; bit++) {
                float power = Math.scalb(1.0f, bit);
                for (float half : new float[]{power - 0.5f, power + 0.5f}) {
                    for (float x : new float[]{Math.nextDown(half), half, Math.nextUp(half)}) {
                        runner.check(FROUND, Float.floatToRawIntBits(x), 0);
                        runner.check(FROUND, Float.floatToRawIntBits(-x), 0);
                    }
                }
            }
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
    void pairedCiscHelpersMatchThePublicRoutinesWithoutAnArgumentStack() {
        var code = new StringBuilder(".global main\nmain:\n");
        for (Op op : Op.values()) code.append(".global call_").append(op).append("\ncall_").append(op)
                .append(":\nCALL ").append(CiscWords.pairedName(op.symbol())).append("\nHLT\n");
        var library = SoftFloat.object(C2, EnumSet.allOf(Op.class), true);
        var linked = Linker.link(List.of(Assembler.assemble(C2, "caller", code.toString()), library));
        var cpu = bootCiscPair(linked);
        var reference = new Runner(C2);
        int[] values = {0, 0x80000000, 1, -1, 0x007fffff, 0x00800000, 0x3f800000, 0xbf800000,
                0x40200000, 0x4f000000, 0x7f7fffff, 0x7fc00000};
        var initial = cpu.save();
        for (Op op : Op.values()) for (int i = 0; i < values.length; i++) {
            int x = values[i], y = values[(i * 5 + 1) % values.length];
            reference.check(op, x, y);
            cpu.restore(initial);
            cpu.startAt(linked.exports().get("call_" + op));
            cpu.setRegister(0, x & 65535);
            cpu.setRegister(2, x >>> 16);
            cpu.setRegister(3, y & 65535);
            cpu.setRegister(1, y >>> 16);
            cpu.setRegister(7, 0x4567);
            int sp = cpu.stackPointer();
            cpu.run(200_000);
            var actual = cpu.fault() == null
                    ? new Result((cpu.register(0) & 65535) | (cpu.register(2) << 16), null)
                    : Result.error(cpu.fault().code());
            assertEquals(expected(op, x, y), actual, op.name());
            if (cpu.fault() == null) {
                assertEquals(Processor.Status.HALTED, cpu.status());
                assertEquals(sp, cpu.stackPointer());
                assertEquals(0, cpu.callDepth());
                assertEquals(y & 65535, cpu.register(3));
                assertEquals(0x4567, cpu.register(7));
            }
        }
    }

    @Test
    void pairedLoadsMustPayForTheirEntryAndKeepEachCallerMappedToItsOwnLine() {
        var cases = Map.of("x + y", "_load_ab", "x + 2.5", "_load_a", "2.5 + y", "_load_b");
        for (var expression : cases.entrySet()) {
            for (int copies : new int[]{1, 3}) {
                String source = "VAR x, y, q : REAL; END_VAR\n"
                        + ("q := " + expression.getKey() + ";\n").repeat(copies) + "match := x = y;";
                var program = PlcToolchain.compile(C2, source);
                var linked = program.linked();
                String entry = FADD.symbol() + (copies == 1 ? "_regs" : expression.getValue());
                assertEquals(copies, program.assembly().lines().filter(s -> s.equals("CALL " + entry)).count());
                assertEquals(copies == 3, linked.exports().containsKey(FADD.symbol() + expression.getValue()));
                var obj = Assembler.assemble(C2, "check.mcasm", program.assembly());
                var rows = program.assembly().lines().toList();
                int base = linked.firmware().text(CISC).address();
                int expectedLine = 2;
                for (var line : obj.lines()) {
                    if (!rows.get(line.number() - 1).startsWith("CALL ")) continue;
                    var where = linked.locate(base + line.offset());
                    assertNotNull(where);
                    assertEquals(expectedLine++, where.line().number());
                }
                assertEquals(3 + copies, expectedLine);
            }
        }
    }

    @Test
    void sharedAddressEntriesReadLowThenHighInSourceOrderAndKeepTheCallerFrame() {
        String symbol = FSUB.symbol();
        var entries = new java.util.HashSet<String>();
        StringBuilder caller = new StringBuilder(".global main\nmain:\n");
        int[] variants = {CiscPairLoads.LEFT, CiscPairLoads.RIGHT, CiscPairLoads.BOTH};
        for (int v : variants) {
            String name = CiscPairLoads.name(symbol, v);
            entries.add(name);
            caller.append(".global start_").append(v).append("\nstart_").append(v)
                    .append(":\nCALL ").append(name).append("\nHLT\n");
        }
        var lib = SoftFloat.object(C2, EnumSet.of(FSUB), true, entries);
        var linked = Linker.link(List.of(Assembler.assemble(C2, "calls", caller.toString()), lib));
        for (int v : variants) {
            var cpu = bootCiscPair(linked);
            cpu.startAt(linked.exports().get("start_" + v));
            int x = floatToRawIntBits(12.75f), y = floatToRawIntBits(-1.25f);
            cpu.bus().write(32768, 4, x);
            cpu.bus().write(32772, 4, y);
            cpu.setRegister(0, x & 65535);
            cpu.setRegister(2, v == CiscPairLoads.RIGHT ? x >>> 16 : 32768);
            cpu.setRegister(3, y & 65535);
            cpu.setRegister(1, v == CiscPairLoads.LEFT ? y >>> 16 : 32772);
            var addresses = new java.util.ArrayList<Integer>();
            cpu.bus().observe((pc, access, address, width, value) -> {
                if (address >= 32768 && address < 32776) addresses.add(address);
            });
            int sp = cpu.stackPointer();
            cpu.run(200_000);
            assertNull(cpu.fault());
            assertEquals(sp, cpu.stackPointer());
            assertEquals(0, cpu.callDepth());
            assertEquals(14f, intBitsToFloat(cpu.register(0) & 65535 | cpu.register(2) << 16));
            assertEquals(v == CiscPairLoads.LEFT ? List.of(32768, 32770)
                    : v == CiscPairLoads.RIGHT ? List.of(32772, 32774)
                    : List.of(32768, 32770, 32772, 32774), addresses);
        }
    }

    private static Processor bootCiscPair(LinkedProgram linked) {
        var boot = Bios.post(Hardware.minimum(C2), linked.image());
        assertTrue(boot.ready(), () -> String.valueOf(boot.failure()));
        return boot.machine().cpu();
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
