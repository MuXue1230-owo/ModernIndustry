package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscCondition;
import io.github.muxue1230.mi.plc.cisc.CiscRegisters;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Loader;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.peripheral.Peripherals;
import io.github.muxue1230.mi.plc.peripheral.Timers;
import io.github.muxue1230.mi.plc.risc.RiscCondition;

import java.lang.management.ManagementFactory;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** A reproducible cross-engine check. Every scored program must execute generated code.
 * Use a separate, bounded JVM for the larger corpus and class-unloading assertions. */
public final class JitDifferential {
    private static final long SEED = 0x4d49504c434a4954L;
    private static final String[] ALU = {"ADD", "ADC", "SUB", "SBB", "AND", "OR", "XOR", "CMP"};
    private static final String[] RALU = {"ADD", "SUB", "ADD.S", "SUB.S", "ADC.S", "SBC.S", "EOR", "AND", "ORR", "MUL"};
    private static final List<Region> BANKS = List.of(Region.IVT, Region.LOW_RAM, Region.EXT_RAM,
            Region.NVRAM, Region.IO_IN, Region.IO_OUT);
    private static final List<Target> TARGETS = List.of(R1, R2, R3, C1, C2, C3);

    private JitDifferential() {}

    private static String risc(SplittableRandom r) {
        var s = new StringBuilder("MOVW R0, #").append(r.nextInt(65536)).append("\nMOVT R0, #")
                .append(r.nextInt(65536)).append("\n");
        for (int n = r.nextInt(8, 34); n > 0; n--) {
            int dst = r.nextInt(8), a = r.nextInt(8), b = r.nextInt(8), offset = r.nextInt(8) * 4;
            String op = switch (r.nextInt(16)) {
                case 0 -> "CMP R" + a + ", R" + b;
                case 1 -> "MOV.S R" + dst + ", R" + a;
                case 2 -> "MOV R" + dst + ", R" + a + ", LSR #" + r.nextInt(1, 32);
                case 3 -> "MOV R" + dst + ", R" + a + ", LSL #" + r.nextInt(1, 32);
                case 4, 5 -> "STR R" + a + ", [R9, #" + offset + "]";
                case 6, 7 -> "LDR R" + dst + ", [R9, #" + offset + "]";
                case 8 -> "STRH R" + a + ", [R9, #" + (offset + 2) + "]";
                case 9 -> "LDRB R" + dst + ", [R9, #" + (offset + 1) + "]";
                default -> RALU[r.nextInt(RALU.length)] + " R" + dst + ", R" + a + ", R" + b;
            };
            s.append(op).append('\n');
        }
        s.append("STR R0, [R10]\n");
        return s.append(switch (r.nextInt(7)) {
            case 0 -> "TRAP #42";
            case 1 -> "UDIV R3, R0, R8";
            case 2 -> "LDR R4, [R8]";
            default -> "NOP";
        }).append("\nHLT").toString();
    }

    private static String reg(Target target, int i) {
        return CiscRegisters.name(i, target.bits(), false);
    }

    private static String cisc(Target t, SplittableRandom r) {
        int mask = Arithmetic.low(-1, t.bits());
        var s = new StringBuilder("MOV ").append(reg(t, 0)).append(", ").append(r.nextInt() & mask)
                .append("\nMOV ").append(reg(t, 1)).append(", ").append(r.nextInt() & mask).append('\n');
        for (int n = r.nextInt(8, 34); n > 0; n--) {
            String a = reg(t, r.nextInt(4)), b = reg(t, r.nextInt(4));
            String memory = "[" + (32768 + r.nextInt(8) * 4) + "]";
            String op = switch (r.nextInt(13)) {
                case 0, 1 -> "MOV " + memory + ", " + a;
                case 2, 3 -> "MOV " + a + ", " + memory;
                case 4 -> "MOV " + a + ", " + b;
                case 5 -> "ADD " + a + ", " + memory;
                case 7 -> "INC " + a;
                case 8 -> "DEC " + a;
                case 6 -> "CMP " + a + ", " + (r.nextInt() & mask);
                default -> ALU[r.nextInt(ALU.length)] + " " + a + ", " + b;
            };
            s.append(op).append('\n');
        }
        s.append("MOV [59392], ").append(reg(t, 0)).append('\n');
        return s.append(switch (r.nextInt(7)) {
            case 0 -> "INT 42";
            case 1 -> "UDIV " + reg(t, 3) + ", " + reg(t, 6);
            case 2 -> "MOV [0], " + reg(t, 1);
            default -> "MOV " + reg(t, 3) + ", " + reg(t, 0);
        }).append("\nHLT").toString();
    }

    static void compare(Processor ref, Processor hot) {
        assertEquals(ref.status(), hot.status());
        assertEquals(ref.pc(), hot.pc());
        assertEquals(ref.flags(), hot.flags());
        assertArrayEquals(ref.registers(), hot.registers());
        assertEquals(ref.stackUsed(), hot.stackUsed());
        assertEquals(ref.callDepth(), hot.callDepth());
        assertEquals(ref.inHandler(), hot.inHandler());
        assertEquals(ref.runnable(), hot.runnable());
        assertEquals(ref.ticks(), hot.ticks());
        assertEquals(ref.scan(), hot.scan());
        assertEquals(ref.fault(), hot.fault());
        assertEquals(ref.request(), hot.request());
        assertEquals(ref.commandSequence(), hot.commandSequence());
        assertEquals(ref.interrupts().save(), hot.interrupts().save());
        assertEquals(ref.bus().target(), hot.bus().target());
        assertEquals(ref.bus().addressLimit(), hot.bus().addressLimit());
        assertEquals(ref.bus().transferCycles(), hot.bus().transferCycles());
        assertEquals(ref.bus().waitCycles(), hot.bus().waitCycles());
        var a = ref.bus().save();
        var b = hot.bus().save();
        for (var region : BANKS) assertArrayEquals(a.bank(region), b.bank(region), region.name());
    }

    private final List<WeakReference<Class<?>>> samples = new ArrayList<>();
    private long retired, faults, runs;
    private int longest, largest;

    private void program(Target target, String source, SplittableRandom random, boolean sample)
            throws ReflectiveOperationException {
        var ref = load(target, source);
        var hot = new Processor(Loader.load(Hardware.minimum(target), Mirm.write(ref.boot.firmware())));
        ref.acceleration(false);
        hot.acceleration(true);
        var first = new Peripherals(ref);
        var second = new Peripherals(hot);
        ref.flags = random.nextInt(128);
        for (int i = 0; i < (ref.risc ? 8 : 4); i++) ref.setRegister(i, random.nextInt());
        if (ref.risc) {
            ref.setRegister(8, 0);
            ref.setRegister(9, random.nextInt(5) == 0 ? 0x8001 : 0x8000);
            ref.setRegister(10, Region.IO_OUT.base);
        }
        for (int i = 0; i < 10; i++) ref.bus.supply(0x8000 + 4 * i, 4, random.nextInt());
        var timer = new Timers.ChannelState(random.nextInt(1, 51), random.nextInt(1, 200), 7, false);
        first.timers().restore(new Timers.State(timer, timer));
        var initial = ref.save();
        var devices = first.save();
        var table = hot.prepareBlocks();
        table.populate(hot.pc);
        var block = table.at(hot.pc);
        assertNotNull(block, "Missing compiled entry");
        assertTrue(block.layout.bytes() <= 1200 && block.layout.symbols().size() <= 64);
        longest = Math.max(longest, block.layout.symbols().size());
        largest = Math.max(largest, block.layout.bytes());
        if (sample) {
            Class<?> cls = block.hiddenClass();
            assertTrue(cls.isHidden());
            samples.add(new WeakReference<>(cls));
        }
        long limit = 100_000;
        for (int phase = 0; phase < 2; phase++) {
            ref.restore(initial);
            hot.restore(initial);
            first.restore(devices);
            second.restore(devices);
            long used = ref.run(limit);
            assertEquals(used, hot.run(limit));
            if (phase == 0) {
                assertTrue(hot.compiledInstructions() > 0);
                limit = random.nextBoolean() ? random.nextLong(used) : used - 1;
            }
            compare(ref, hot);
            assertEquals(first.save(), second.save());
            if (ref.fault() != null) faults++;
            runs++;
        }
        retired += hot.compiledInstructions();
    }

    static JitDifferential run(int each) throws ReflectiveOperationException {
        var result = new JitDifferential();
        var r = new SplittableRandom(SEED);
        for (int i = 0; i < each; i++) {
            for (var target : TARGETS) {
                var random = r.split();
                String source = target.isa() == Target.Isa.RISC ? risc(random) : cisc(target, random);
                try {
                    result.program(target, source, random, i % 20 == 0);
                } catch (Exception | AssertionError e) {
                    throw new AssertionError("Seed " + SEED + ", " + target + ", iteration " + i + "\n" + source, e);
                }
            }
        }
        return result;
    }

    /** Keep the original corpus and its unloading sample stable as the loop corpus grows. */
    private static String riscLoop(SplittableRandom random) {
        return """
                loop:
                MOVW R11, #1
                MOVW R12, #%d
                %s R%d, R%d, R%d
                CMP R%d, R%d
                B.%s skip
                STR R%d, [R9, #%d]
                skip:
                LDR R4, [R9]
                ADD R8, R8, R11
                CMP R8, R12
                B.CS done
                B loop
                done:
                STR R4, [R10]
                HLT
                """.formatted(random.nextInt(2, 16), RALU[random.nextInt(RALU.length)], random.nextInt(8),
                random.nextInt(8), random.nextInt(8), random.nextInt(8), random.nextInt(8),
                RiscCondition.values()[random.nextInt(14)], random.nextInt(8), 4 * random.nextInt(8));
    }

    private static String ciscLoop(Target t, SplittableRandom r) {
        String a = reg(t, 0), b = reg(t, 1), c = reg(t, 2), count = reg(t, 3);
        String width = r.nextBoolean() ? "S" : "L";
        String read = t == C3 && r.nextBoolean()
                ? List.of("FADD", "FSUB", "FMUL", "I2F").get(r.nextInt(4)) : "MOV.RW";
        return """
                MOV %1$s, 0
                loop:
                %2$s.MW %3$s, %4$s
                CMP.MW %3$s, %5$s
                J%6$s.%7$s skip
                MOV.MW [%8$d], %3$s
                skip:
                %9$s %4$s, [32768]
                INC %1$s
                CMP.IW %1$s, %10$d
                JAE.%7$s done
                JMP.%7$s loop
                done:
                MOV [59392], %3$s
                HLT
                """.formatted(count, ALU[r.nextInt(ALU.length)], a, b, c, CiscCondition.of(r.nextInt(16)),
                width, 32768 + 4 * r.nextInt(8), read, r.nextInt(2, 16));
    }

    private static void verifyLoops(int each) throws ReflectiveOperationException {
        var result = new JitDifferential();
        long seed = SEED ^ 0x4c4f4f50L;
        var risc = new SplittableRandom(seed);
        var cisc = new SplittableRandom(seed ^ 0x43495343L);
        for (int i = 0; i < each; i++) {
            for (var target : TARGETS) {
                boolean isRisc = target.isa() == Target.Isa.RISC;
                var random = (isRisc ? risc : cisc).split();
                String source = isRisc ? riscLoop(random) : ciscLoop(target, random);
                try {
                    result.program(target, source, random, false);
                } catch (Exception | AssertionError e) {
                    throw new AssertionError("Seed " + seed + ", " + target + ", loop " + i + "\n" + source, e);
                }
            }
        }
        System.out.printf("loop_programs=%d loop_runs=%d loop_faults=%d loop_jit_instructions=%d%n",
                each * TARGETS.size(), result.runs, result.faults, result.retired);
    }

    private static long metaspace() {
        return ManagementFactory.getMemoryPoolMXBeans().stream().filter(p -> p.getName().equals("Metaspace"))
                .findFirst().orElseThrow().getUsage().getUsed();
    }

    public static void main(String... args) throws ReflectiveOperationException {
        int each = 2000;
        var result = run(each);
        verifyLoops(400);
        long before = metaspace();
        var classes = ManagementFactory.getClassLoadingMXBean();
        long unloaded = classes.getUnloadedClassCount();
        for (int i = 0; i < 5 && result.samples.stream().anyMatch(ref -> !ref.refersTo(null)); i++) System.gc();
        long alive = result.samples.stream().filter(ref -> !ref.refersTo(null)).count();
        System.out.printf("seed=%d programs=%d runs=%d faults=%d jit_instructions=%d max_instructions=%d max_bytes=%d%n",
                SEED, each * TARGETS.size(), result.runs, result.faults, result.retired, result.longest, result.largest);
        System.out.printf("hidden_samples=%d alive=%d unloaded_delta=%d metaspace_before=%d after=%d%n",
                result.samples.size(), alive, classes.getUnloadedClassCount() - unloaded, before, metaspace());
        assertEquals(0, alive, "Discarded images kept a generated class reachable");
    }
}
