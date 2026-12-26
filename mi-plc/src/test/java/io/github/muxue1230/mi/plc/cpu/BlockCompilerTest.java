package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscAssembler;
import io.github.muxue1230.mi.plc.cisc.CiscCondition;
import io.github.muxue1230.mi.plc.cisc.CiscRegisters;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.isa.Fee;
import io.github.muxue1230.mi.plc.peripheral.Peripherals;
import io.github.muxue1230.mi.plc.peripheral.Timers;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfile;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.risc.RiscCondition;
import io.github.muxue1230.mi.plc.risc.RiscOp;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static org.junit.jupiter.api.Assertions.*;

class BlockCompilerTest {
    private static BlockCache prime(Processor cpu) throws ReflectiveOperationException {
        cpu.acceleration(true);
        var table = cpu.prepareBlocks();
        table.populate(cpu.pc());
        return table;
    }

    @Test
    void ladderBitsPreserveByteLanesFlagsAndBranchPolarity() throws ReflectiveOperationException {
        for (String branch : new String[]{"JR", "JNR"}) {
            String source = """
                    RLO.LD [32768]
                    RLO.ANDN AH
                    RLO.OR [32769]
                    RLO.ST [32768]
                    RLO.LDN [32768]
                    RLO.AND BL
                    RLO.ORN BH
                    RLO.ST CL
                    %s done
                    MOV EDX, 33
                    done:
                    HLT
                    """.formatted(branch);
            var ref = load(C3, source);
            var jit = load(C3, source);
            ref.acceleration(false);
            assertEquals(10, prime(jit).at(jit.pc()).layout.symbols().size());
            var initial = ref.save();
            for (int bits = 0; bits < 32; bits++) {
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.restore(initial);
                    cpu.flags(63, bits | Arithmetic.RLO);
                    cpu.setRegister(0, (bits & 4) << 6);
                    cpu.setRegister(1, 0x123456ff);
                    cpu.setRegister(3, ((bits & 8) >> 3) | ((bits & 16) << 4));
                    cpu.bus().supply(0x8000, 4, 0xabcd8080 | (bits & 1) | ((bits & 2) << 7));
                }
                long before = jit.compiledInstructions();
                assertEquals(ref.run(256), jit.run(256));
                JitDifferential.compare(ref, jit);
                assertEquals(bits, jit.flags() & 31);
                assertEquals(0x12345600 | (jit.rlo() ? 1 : 0), jit.register(1));
                assertEquals(jit.rlo() == branch.equals("JR") ? 8 : 10, jit.compiledInstructions() - before);
            }
        }
    }

    @Test
    void scaledAccessKeepsTheCarryAndLeaDoesNotReadMemory() throws ReflectiveOperationException {
        for (String op : new String[]{"MOV EAX, [EBX+ECX*4]", "MOV [EBX+ECX*4], EAX",
                "LEA EAX, [EBX+ECX*4]", "RLO.ST [EBX+ECX*4]"}) {
            String source = "MOV EDX, 1\nMOV ESI, 2\n" + op + "\nMOV EDX, 3\nHLT";
            var ref = load(C3, source);
            var jit = load(C3, source);
            ref.acceleration(false);
            assertEquals(4, prime(jit).at(jit.pc()).layout.symbols().size());
            var initial = ref.save();
            for (int index : new int[]{0, 1, 0x40000000, -1}) {
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.restore(initial);
                    cpu.setRegister(0, 0x1badcafe);
                    cpu.setRegister(1, index);
                    cpu.setRegister(3, 0x8000);
                    cpu.bus().supply(0x8000, 4, 0x12345678);
                    cpu.bus().supply(0x8004, 4, 0xabcdef01);
                }
                long before = jit.compiledInstructions();
                assertEquals(ref.run(256), jit.run(256));
                JitDifferential.compare(ref, jit);
                boolean wrapped = index < 0 || index == 0x40000000;
                assertEquals(wrapped ? 2 : 4, jit.compiledInstructions() - before);
                if (wrapped) {
                    assertNotNull(jit.fault());
                    assertEquals(0x12345678, jit.bus().read(0x8000, 4));
                } else if (op.startsWith("LEA")) assertEquals(0x8000 + index * 4, jit.register(0));
            }
        }
    }

    @Test
    void addressArithmeticValidatesEachOperandAndCommitsTheStackAtTheRightInstruction()
            throws ReflectiveOperationException {
        String source = "NOP\nNOP\nSUBA R13, R0, R1\nADDA R4, R13, R1\nHLT";
        var ref = load(R3, source);
        var jit = load(R3, source);
        ref.acceleration(false);
        assertEquals(4, prime(jit).at(jit.pc()).layout.symbols().size());
        var initial = ref.save();
        for (var values : new int[][]{{0xc000, 36}, {0xffffff, 0}, {1, 2}, {0x1008000, 0x1000000}, {-1, -1}}) {
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.restore(initial);
                cpu.setRegister(0, values[0]);
                cpu.setRegister(1, values[1]);
            }
            long before = jit.compiledInstructions();
            assertEquals(ref.run(256), jit.run(256));
            JitDifferential.compare(ref, jit);
            assertEquals(ref.fault() == null ? 4 : 2, jit.compiledInstructions() - before);
            if (values[0] == 0xc000) assertEquals(36, jit.stackUsed());
        }
    }

    @Test
    void floatCompareTrapsOnlyAtTheOriginalInstructionOnBothCores() throws ReflectiveOperationException {
        for (var target : new io.github.muxue1230.mi.plc.Target[]{R3, C3}) {
            String source = target == R3 ? "NOP\nNOP\nFCMP R0, R1\nNOP\nHLT"
                    : "MOV EBX, 1\nMOV EDX, 2\nFCMP EAX, [32768]\nMOV EBX, 3\nHLT";
            var ref = load(target, source);
            var jit = load(target, source);
            ref.acceleration(false);
            assertEquals(4, prime(jit).at(jit.pc()).layout.symbols().size());
            var initial = ref.save();
            int[] operands = {0, 0x80000000, 0x3f800000, 0xc0000000, 0x7f800000, 0x7fc00001};
            for (int a : operands) for (int b : operands) {
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.restore(initial);
                    cpu.flags(63, 63);
                    cpu.setRegister(0, a);
                    cpu.setRegister(1, b);
                    cpu.bus().supply(0x8000, 4, b);
                }
                long before = jit.compiledInstructions();
                assertEquals(ref.run(256), jit.run(256));
                JitDifferential.compare(ref, jit);
                assertEquals(ref.fault() == null ? 4 : 2, jit.compiledInstructions() - before);
            }
        }
    }

    @Test
    void repeatedReadsSurviveFloatScratchButNotStoresThroughAliasesOrBaseChanges()
            throws ReflectiveOperationException {
        String source = """
                MOV EAX, [ECX]
                MOV EDX, [EBX]
                FADD EAX, [ECX]
                MOV EDI, [ECX]
                MOV [EBX], ESI
                MOV EAX, [ECX]
                MOV EDX, [ECX]
                MOV ECX, [ECX]
                MOV EBX, [ECX]
                HLT
                """;
        var ref = load(C3, source);
        var jit = load(C3, source);
        ref.acceleration(false);
        assertEquals(9, prime(jit).at(jit.pc()).layout.symbols().size());
        for (var cpu : new Processor[]{ref, jit}) {
            cpu.setRegister(1, 0x8000);
            cpu.setRegister(3, 0x8000);
            cpu.setRegister(6, 0x8004);
            cpu.bus().supply(0x8000, 4, 0x3f800000);
            cpu.bus().supply(0x8004, 4, -1);
        }
        assertEquals(ref.run(256), jit.run(256));
        JitDifferential.compare(ref, jit);
        assertEquals(9, jit.compiledInstructions());
        assertEquals(0x3f800000, jit.register(7));
        assertEquals(0x8004, jit.register(0));
        assertEquals(0x8004, jit.register(2));
        assertEquals(-1, jit.register(3));
    }

    @Test
    void repeatedRamReadsRespectWidthOverlapsAndObservers() throws ReflectiveOperationException {
        String source = """
                LDR R0, [R8]
                LDRB R1, [R8]
                LDR R2, [R8]
                STRB R3, [R8, #1]
                LDR R4, [R8]
                LDR R5, [R8]
                HLT
                """;
        for (boolean observed : new boolean[]{false, true}) {
            var cpu = load(R3, source);
            cpu.setRegister(3, 0x87);
            cpu.setRegister(8, 0x8000);
            cpu.bus().supply(0x8000, 4, 0x12345678);
            var reads = new AtomicInteger();
            if (observed) cpu.bus().bindScanIo((pc, type, address, width, data) -> {
                if (address == 0x8000 && type == io.github.muxue1230.mi.plc.bus.MemoryBus.Access.READ)
                    reads.incrementAndGet();
            });
            assertEquals(6, prime(cpu).at(cpu.pc()).layout.symbols().size());
            cpu.run(256);
            assertEquals(Processor.Status.HALTED, cpu.status());
            assertEquals(observed ? 5 : 0, reads.get());
            if (!observed) assertEquals(6, cpu.compiledInstructions());
            assertEquals(0x78, cpu.register(1));
            assertEquals(0x12345678, cpu.register(2));
            assertEquals(0x12348778, cpu.register(4));
            assertEquals(0x12348778, cpu.register(5));
        }
    }

    @Test
    void forwardedLoadsKeepTheStoredWidthAndInvalidateOverlapsAliasesAndChangedBases()
            throws ReflectiveOperationException {
        String source = """
                STR R1, [R8]
                MOVW R1, #123
                LDR R0, [R8]
                STRB R2, [R8, #1]
                LDRB R3, [R8, #1]
                LDR R4, [R8]
                STRH R2, [R8, #2]
                LDRH R5, [R8, #2]
                STR R2, [R9]
                LDR R6, [R8]
                MOV R9, R10
                LDR R7, [R9]
                HLT
                """;
        var ref = load(R3, source);
        ref.acceleration(false);
        var jit = load(R3, source);
        var block = prime(jit).at(jit.pc());
        assertEquals(12, block.layout.symbols().size());
        for (var cpu : new Processor[]{ref, jit}) {
            cpu.setRegister(1, -1);
            cpu.setRegister(2, 0x87654321);
            cpu.setRegister(8, 0x8000);
            cpu.setRegister(9, 0x8000);
            cpu.setRegister(10, 0x8004);
            cpu.bus().supply(0x8004, 4, 123456);
        }
        long budget = block.last.elapsed();
        for (int n = 0; n < 12; n++) ref.runInstruction(budget - ref.ticks());
        jit.runTaskStep(budget, block.last.next());
        assertEquals(12, jit.compiledInstructions());
        JitDifferential.compare(ref, jit);
        assertEquals(-1, jit.register(0));
        assertEquals(0x21, jit.register(3));
        assertEquals(0xffff21ff, jit.register(4));
        assertEquals(0x4321, jit.register(5));
        assertEquals(0x87654321, jit.register(6));
        assertEquals(123456, jit.register(7));
    }

    @Test
    void compiledCiscReadsTheFullUnsignedWordAndRespectsPinnedRam() throws ReflectiveOperationException {
        String source = "MOV [ECX], EAX\nMOV EAX, 0\nMOV EDX, [ECX]\nHLT";
        for (boolean pin : new boolean[]{false, true}) {
            var cpu = load(C3, source);
            cpu.setRegister(1, 0x8000);
            cpu.setRegister(0, -1);
            var transfers = new AtomicInteger();
            if (pin) cpu.bus().bindScanIo((pc, access, address, width, data) -> {
                if (address == 0x8000) {
                    transfers.incrementAndGet();
                    if (access == io.github.muxue1230.mi.plc.bus.MemoryBus.Access.WRITE)
                        cpu.bus().supply(0x8000, 4, 77);
                }
            });
            var block = prime(cpu).at(cpu.pc());
            assertEquals(3, block.layout.symbols().size());
            cpu.run(256);
            assertEquals(Processor.Status.HALTED, cpu.status());
            assertEquals(pin ? 77 : -1, cpu.register(2));
            assertEquals(pin ? 2 : 0, transfers.get());
            if (!pin) assertEquals(3, cpu.compiledInstructions());
        }
    }

    @Test
    void directBanksStayHotUnderPagingAndChargeTheInstalledRamSpeed() throws ReflectiveOperationException {
        for (var target : new io.github.muxue1230.mi.plc.Target[]{R3, C3}) {
            String source = target == R3 ? "LDR R0, [R1]\nADD R0, R0, R2\nSTR R0, [R1]\nHLT"
                    : "MOV EAX, [ECX]\nINC EAX\nMOV [ECX], EAX\nHLT";
            var ref = load(target, source);
            var jit = load(target, source);
            ref.acceleration(false);
            long fast = prime(jit).at(jit.pc()).last.elapsed();
            for (int mhz : new int[]{16, 8, 4, 1, 0}) {
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.startAt(cpu.boot().entry());
                    cpu.setRegister(1, 0x8000);
                    cpu.setRegister(2, 1);
                    cpu.bus().write(0x8000, 4, 1234);
                    cpu.bus().write(0xf304, 4, 0x400000);
                    cpu.bus().write(0xf308, 4, 65536);
                    cpu.bus().write(0xf380, 4, mhz * 1_000_000);
                }
                long start = ref.ticks();
                long compiled = jit.compiledInstructions();
                var block = prime(jit).at(jit.pc());
                long price = fast + 2L * Math.max(0, mhz - 1);
                assertEquals(price, block.last.elapsed());
                for (int i = 0; i < 3; i++) ref.runInstruction(price - (ref.ticks() - start));
                jit.runTaskStep(price, block.last.next());
                assertEquals(3, jit.compiledInstructions() - compiled);
                JitDifferential.compare(ref, jit);
                assertEquals(1235, jit.bus().read(0x8000, 4));
            }
        }
    }

    @Test
    void movingTheApertureCannotReuseCompiledCodeOrBypassAPageTableWrite() throws ReflectiveOperationException {
        for (var target : new io.github.muxue1230.mi.plc.Target[]{R3, C3}) {
            String source = target == R3 ? "LDR R0, [R1]\nADD R0, R0, R2\nSTR R0, [R1]\nHLT"
                    : "MOV EAX, [ECX]\nINC EAX\nMOV [ECX], EAX\nHLT";
            var cpu = load(target, source);
            int entry = cpu.pc();
            var bus = cpu.bus();
            cpu.setRegister(1, 0x8000);
            cpu.setRegister(2, 1);
            bus.write(0x8000, 4, 51);
            bus.write(0x9000, 4, 123);
            bus.write(0xa000, 4, 0x9003);
            bus.write(0xf300, 4, 0xa000);
            bus.write(0xf304, 4, 0x8000);
            bus.write(0xf308, 4, 1);
            prime(cpu);
            cpu.run(1000);
            assertEquals(124, bus.read(0x9000, 4));
            bus.write(0xf304, 4, 0x7000);
            assertEquals(51, bus.read(0x8000, 4));
            cpu.startAt(entry);
            long prior = cpu.compiledInstructions();
            cpu.run(1000);
            assertTrue(cpu.compiledInstructions() >= prior + 3);
            assertEquals(52, bus.read(0x8000, 4));
            cpu.startAt(entry);
            prior = cpu.compiledInstructions();
            bus.write(0xf304, 4, entry & -4096);
            cpu.run(1000); // no X permission through this PTE
            assertEquals(CpuFault.Code.FAULT_SEGFAULT, cpu.fault().code());
            assertEquals(entry, bus.read(0xf350, 4));
            assertEquals(prior, cpu.compiledInstructions());
            assertEquals(52, bus.read(0x8000, 4));
        }
    }

    @Test
    void aTaskStepAlwaysReturnsAtTheFirstSelfEdge() throws ReflectiveOperationException {
        var cpu = load(R3, "loop: ADD R0, R0, R1\nB loop\nHLT");
        int entry = cpu.pc();
        cpu.setRegister(1, 1);
        var block = prime(cpu).at(entry);
        cpu.runTaskStep(1000, block.last.next());
        assertEquals(entry, cpu.pc());
        assertEquals(1, cpu.register(0));
        assertEquals(2, cpu.compiledInstructions());
        assertEquals(block.last.elapsed(), cpu.ticks());
    }

    @Test
    void smokeCorpusExercisesCompiledCodeAndPartialBudgets() throws ReflectiveOperationException {
        JitDifferential.run(10);
    }

    @Test
    void bothLimitsStopAtACompleteInstruction() throws ReflectiveOperationException {
        var shortOps = load(R3, "NOP\n".repeat(100) + "HLT");
        var shortBlock = prime(shortOps).at(shortOps.pc());
        assertEquals(64, shortBlock.layout.symbols().size());
        assertTrue(shortBlock.layout.bytes() <= 1200);
        var longOps = load(C2, "ADC AX, [32768]\n".repeat(64) + "HLT");
        var longBlock = prime(longOps).at(longOps.pc());
        assertTrue(longBlock.layout.symbols().size() < 64);
        assertTrue(longBlock.layout.bytes() > 1100 && longBlock.layout.bytes() <= 1200);
        longOps.run(8192);
        assertEquals(Processor.Status.HALTED, longOps.status());
        assertTrue(longOps.compiledInstructions() > 0);
    }

    @Test
    void budgetsAndSideExitsKeepExactlyTheCommittedPrefix() throws ReflectiveOperationException {
        String source = """
                MOVW R0, #65535
                MOVW R1, #1
                ADD.S R2, R0, R1
                STR R2, [R8]
                ADC.S R3, R1, R1
                STR R3, [R9]
                MOVW R3, #123
                HLT
                """;
        for (int address : new int[]{0x8004, 0x8005, 0xe800, 0x1000, -1}) {
            var ref = load(R2, source);
            ref.acceleration(false);
            var jit = load(R2, source);
            ref.setRegister(8, 0x8000);
            ref.setRegister(9, address);
            var initial = ref.save();
            prime(jit);
            for (int budget = 0; budget <= 48; budget++) {
                ref.restore(initial);
                jit.restore(initial);
                assertEquals(ref.run(budget), jit.run(budget));
                JitDifferential.compare(ref, jit);
            }
            assertTrue(jit.compiledInstructions() > 0);
        }
    }

    @Test
    void predicatedHalfwordMovesKeepBothHalvesAndTheCyclePrice() throws ReflectiveOperationException {
        for (var condition : RiscCondition.values()) {
            String suffix = condition == RiscCondition.AL ? "" : "." + condition;
            String source = "NOP\nMOVW" + suffix + " R2, #125\nMOVT" + suffix + " R2, #219\nHLT";
            var ref = load(R3, source);
            var jit = load(R3, source);
            ref.acceleration(false);
            var initial = ref.save();
            assertEquals(3, prime(jit).at(jit.pc()).layout.symbols().size());
            for (int f = 0; f < 16; f++) {
                ref.restore(initial);
                jit.restore(initial);
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.flags(15, f);
                    cpu.setRegister(2, 0x55aa7711);
                }
                assertEquals(ref.run(80), jit.run(80));
                JitDifferential.compare(ref, jit);
            }
        }
    }

    @Test
    void conditionBitCommitsOnlyWhenSetccRetiresBeforeTheFault() throws ReflectiveOperationException {
        String source = "RLO.ST AL\nMOV EBX, [ECX]\nSETCC E\nMOV EBX, [EDX]\nRLO.ST AH\nHLT";
        for (int fail = 0; fail < 3; fail++) for (int old = 0; old < 2; old++) {
            var ref = load(C3, source);
            var jit = load(C3, source);
            ref.acceleration(false);
            assertEquals(5, prime(jit).at(jit.pc()).layout.symbols().size());
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.flags(63, old == 0 ? Arithmetic.Z : Arithmetic.RLO);
                cpu.setRegister(1, fail == 0 ? -1 : 0x8000);
                cpu.setRegister(2, fail == 1 ? -1 : 0x8000);
            }
            assertEquals(ref.run(256), jit.run(256));
            JitDifferential.compare(ref, jit);
            assertEquals(fail * 2 + 1, jit.compiledInstructions());
            assertEquals(fail == 0 ? old == 1 : old == 0, jit.rlo());
            assertEquals(old, jit.register(0) & 255);
        }
    }

    @Test
    void adjacentCompareAndSetccPreserveOverflowBorrowAndFaultBoundaries() throws ReflectiveOperationException {
        int[] values = {Integer.MIN_VALUE, -1, 0, 1, 0x7fffffff};
        for (var condition : CiscCondition.values()) {
            String source = "CMP EAX, EBX\nSETCC " + condition
                    + "\nRLO.ST CL\nMOV EDX, [ESI]\nXOR EAX, EAX\nSETCC E\nHLT";
            var ref = load(C3, source);
            var jit = load(C3, source);
            ref.acceleration(false);
            var initial = ref.save();
            var blocks = prime(jit);
            var ops = blocks.at(jit.pc()).layout.symbols();
            assertEquals(6, ops.size());
            blocks.populate(ops.get(4).pc()); // Pin coverage after the unaligned fallback.
            for (int a : values) for (int b : values) for (int address : new int[]{0x8000, 0x8001, -1}) {
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.restore(initial);
                    cpu.setRegister(0, a);
                    cpu.setRegister(3, b);
                    cpu.setRegister(6, address);
                }
                long prior = jit.compiledInstructions();
                assertEquals(ref.run(128), jit.run(128));
                JitDifferential.compare(ref, jit);
                // Unaligned CISC reads retire in the interpreter, then resume the block.
                assertEquals(address == -1, jit.fault() != null);
                assertEquals(address == -1 ? 3 : address == 0x8001 ? 5 : 6, jit.compiledInstructions() - prior);
            }
        }
    }

    @Test
    void setccAndBothByteLanesRetireTogetherWithTheLoopTest() throws ReflectiveOperationException {
        for (var condition : CiscCondition.values()) {
            String source = "SETCC " + condition + "\nMOV EBX, 0x33445566\nRLO.ST BL\nRLO.ST AH\nOR EAX, EAX\nHLT";
            var ref = load(C3, source);
            var jit = load(C3, source);
            ref.acceleration(false);
            var initial = ref.save();
            assertEquals(5, prime(jit).at(jit.pc()).layout.symbols().size());
            for (int f = 0; f < 64; f++) {
                ref.restore(initial);
                jit.restore(initial);
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.flags(63, f);
                    cpu.setRegister(0, 0x77665544);
                }
                assertEquals(ref.run(80), jit.run(80));
                JitDifferential.compare(ref, jit);
            }
        }
    }

    @Test
    void everyPredicateUsesLiveFlagsAndOnlyTheInactivePathFallsThrough() throws ReflectiveOperationException {
        for (var condition : RiscCondition.values()) {
            if (condition == RiscCondition.AL) continue;
            String source = "NOP\nB." + condition + " done\nMOVW R3, #123\ndone:\nHLT";
            var ref = load(R3, source);
            var jit = load(R3, source);
            ref.acceleration(false);
            var initial = ref.save();
            var block = prime(jit).at(jit.pc());
            assertEquals(3, block.layout.symbols().size());
            assertEquals(1, block.layout.symbols().get(1).execution());
            for (int f = 0; f < 16; f++) {
                ref.restore(initial);
                jit.restore(initial);
                ref.flags(15, f);
                jit.flags(15, f);
                assertEquals(ref.run(80), jit.run(80));
                JitDifferential.compare(ref, jit);
            }
        }
    }

    @Test
    void backEdgeHonoursExactBudgetsAndTakesTheTimerBeforeAnotherIteration() throws ReflectiveOperationException {
        String source = """
                loop:
                ADD R0, R0, R1
                CMP R0, R2
                B.GE done
                B loop
                done:
                HLT
                timer:
                MOV R8, R0
                IRET
                """;
        for (var target : new io.github.muxue1230.mi.plc.Target[]{R1, R2, R3}) {
            var ref = load(target, source);
            var jit = load(target, source);
            ref.setRegister(1, 1);
            ref.setRegister(2, 3);
            ref.acceleration(false);
            var initial = ref.save();
            var block = prime(jit).at(jit.pc());
            assertEquals(jit.pc(), block.layout.backEdge());
            assertEquals(jit.pc() + 16, block.last.next());
            for (int budget = 0; budget <= 80; budget++) {
                ref.restore(initial);
                jit.restore(initial);
                assertEquals(ref.run(budget), jit.run(budget));
                JitDifferential.compare(ref, jit);
            }
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.restore(initial);
                var peripherals = new Peripherals(cpu);
                var timer = new Timers.ChannelState(2, 0, 5, false);
                peripherals.timers().restore(new Timers.State(timer, timer));
                cpu.installVector(7, cpu.pc() + 5 * 4);
                cpu.interrupts().enable(1 << 7);
            }
            assertEquals(ref.run(500), jit.run(500));
            assertEquals(1, jit.register(8));
            assertEquals(3, jit.register(0));
            JitDifferential.compare(ref, jit);
        }
    }

    @Test
    void repeatedBlocksKeepFlagsTimersAndExactExitAfterMoreThanOneHostBatch()
            throws ReflectiveOperationException {
        for (var target : new io.github.muxue1230.mi.plc.Target[]{R3, C3}) {
            String source = target == R3 ? """
                    loop:
                    ADD R0, R0, R2
                    CMP R0, R1
                    B.GE done
                    B loop
                    done:
                    HLT
                    """ : """
                    loop:
                    INC EAX
                    CMP EAX, 2061
                    JGE.S done
                    JMP.S loop
                    done:
                    HLT
                    """;
            var ref = load(target, source);
            var jit = load(target, source);
            ref.acceleration(false);
            long price = prime(jit).at(jit.pc()).last.elapsed();
            var initial = ref.save();
            var left = new Peripherals(ref);
            var right = new Peripherals(jit);
            var timer = new Timers.ChannelState(44, 47, Timers.ENABLE | Timers.PERIODIC | Timers.IRQ, false);
            for (long budget : new long[]{1024 * price - 1, 1024 * price, 1024 * price + 1, 2061 * price, 3000 * price}) {
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.restore(initial);
                    cpu.setRegister(1, 2061);
                    cpu.setRegister(2, 1);
                }
                for (var clock : new Peripherals[]{left, right}) clock.timers().restore(new Timers.State(timer, timer));
                assertEquals(ref.run(budget), jit.run(budget));
                JitDifferential.compare(ref, jit);
                assertEquals(left.save(), right.save());
                assertTrue(jit.compiledInstructions() >= 1023 * 4);
            }
            assertEquals(2061, jit.register(0));
            assertEquals(Processor.Status.HALTED, jit.status());
        }
    }

    @Test
    void repeatedStoresExitOnFirstGuardWithoutLosingTheLastBackEdge() throws ReflectiveOperationException {
        String source = """
                loop:
                STR R0, [R1]
                ADD R1, R1, R2
                ADD R0, R0, R3
                B loop
                """;
        var ref = load(R3, source);
        var jit = load(R3, source);
        ref.acceleration(false);
        var block = prime(jit).at(jit.pc());
        for (var cpu : new Processor[]{ref, jit}) {
            cpu.setRegister(1, Region.LOW_RAM.end - 3888);
            cpu.setRegister(2, 4);
            cpu.setRegister(3, 1);
        }
        long budget = block.last.elapsed() * 1050L;
        assertEquals(ref.run(budget), jit.run(budget));
        JitDifferential.compare(ref, jit);
        assertEquals(971, jit.bus().read(Region.LOW_RAM.end - 4, 4));
    }

    @Test
    void ciscPredicatesReadAllLiveFlagsAndChargeTheCurrentProfile() throws ReflectiveOperationException {
        var defaults = CpuModel.CISC_3.defaults();
        var fees = new HashMap<>(defaults.prices());
        for (var cc : CiscCondition.values()) for (int prefix : new int[]{0x70, 0xf70})
            fees.put(prefix + cc.ordinal(), new Fee.Price(7, 19));
        var profile = new CpuProfile(defaults.model(), 4096, 16384, 10, 20, fees);
        for (var cc : CiscCondition.values()) for (String width : new String[]{".S", ".L"}) {
            String source = "MOV EAX, EAX\nJ" + cc + width + " done\nMOV EBX, 123\ndone:\nHLT";
            var ref = load(C3, source);
            var jit = load(C3, source);
            ref.acceleration(false);
            ref.schedule(profile, 1);
            jit.schedule(profile, 1);
            var initial = ref.save();
            var block = prime(jit).at(jit.pc());
            assertEquals(3, block.layout.symbols().size());
            assertEquals(7, block.layout.symbols().get(1).execution());
            for (int flags = 0; flags < 32; flags++) {
                ref.restore(initial);
                jit.restore(initial);
                ref.flags(31, flags);
                jit.flags(31, flags);
                assertEquals(ref.run(80), jit.run(80));
                JitDifferential.compare(ref, jit);
            }
        }
    }

    @Test
    void ciscLoopBackEdgesRespectBudgetsAndPendingInterrupts() throws ReflectiveOperationException {
        for (var target : new io.github.muxue1230.mi.plc.Target[]{C1, C2, C3}) for (String width : new String[]{"S", "L"}) {
            String a = CiscRegisters.name(0, target.bits(), false);
            String b = CiscRegisters.name(3, target.bits(), false);
            String source = """
                    loop:
                    INC %1$s
                    CMP.AW %1$s, 3
                    JGE.%3$s done
                    JMP.%3$s loop
                    done:
                    HLT
                    timer:
                    MOV.MW %2$s, %1$s
                    IRET
                    """.formatted(a, b, width);
            var ref = load(target, source);
            var jit = load(target, source);
            ref.acceleration(false);
            var initial = ref.save();
            var block = prime(jit).at(jit.pc());
            assertEquals(jit.pc(), block.layout.backEdge());
            for (int budget = 0; budget <= 96; budget++) {
                ref.restore(initial);
                jit.restore(initial);
                assertEquals(ref.run(budget), jit.run(budget));
                JitDifferential.compare(ref, jit);
            }
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.restore(initial);
                var peripherals = new Peripherals(cpu);
                var timer = new Timers.ChannelState(2, 0, 5, false);
                peripherals.timers().restore(new Timers.State(timer, timer));
                cpu.installVector(7, block.last.next() + 1);
                cpu.interrupts().enable(1 << 7);
            }
            assertEquals(ref.run(500), jit.run(500));
            assertEquals(1, jit.register(3));
            assertEquals(3, jit.register(0));
            JitDifferential.compare(ref, jit);
        }
    }

    @Test
    void ciscFloatMemoryGuardsPreserveFaultAndDeviceState() throws ReflectiveOperationException {
        for (String op : new String[]{"I2F", "FADD", "FSUB", "FMUL"}) {
            String source = "MOV EAX, EAX\n" + op + " EAX, [ECX]\nMOV EBX, EAX\nHLT";
            var ref = load(C3, source);
            var jit = load(C3, source);
            ref.acceleration(false);
            var initial = ref.save();
            assertEquals(3, prime(jit).at(jit.pc()).layout.symbols().size());
            for (int addr : new int[]{0x8000, 0x8001, 0x1000, 0xe800, -1}) {
                for (int data : new int[]{0, Integer.MIN_VALUE, 1, 0x3fc00000, 0x7f7fffff, 0xff800000, 0x7fc01234}) {
                    for (var cpu : new Processor[]{ref, jit}) {
                        cpu.restore(initial);
                        cpu.setRegister(0, 0x40000000);
                        cpu.setRegister(1, addr);
                        cpu.bus().supply(0x8000, 4, data);
                    }
                    long before = jit.compiledInstructions();
                    assertEquals(ref.run(100), jit.run(100));
                    JitDifferential.compare(ref, jit);
                    long retired = jit.compiledInstructions() - before;
                    if (addr == 0x8000 && ref.fault() == null) assertEquals(3, retired);
                    else assertTrue(retired < 3);
                }
            }
        }
    }

    @Test
    void ciscFramesPreserveTheArgumentReturnAddressAndEveryBudgetBoundary()
            throws ReflectiveOperationException {
        for (var target : new io.github.muxue1230.mi.plc.Target[]{C2, C3}) {
            int slot = target.stackBytes();
            String program = """
                    MOV EAX, 7
                    PUSH EAX
                    CALL twice
                    ADD EAX, 1
                    MOV EDX, EAX
                    HLT
                    twice:
                    PUSH EBP
                    MOV EBP, ESP
                    SUB ESP, 12
                    MOV EAX, [EBP+%d]
                    ADD EAX, EAX
                    LEA ESP, [EBP]
                    POP EBP
                    RET %d
                    """.formatted(2 * slot, slot);
            if (target == C2) program = program.replaceAll("E(AX|DX|SP|BP)", "$1");
            var ref = load(target, program);
            var jit = load(target, program);
            ref.acceleration(false);
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.setRegister(5, 0x76543210);
                cpu.bus().write(0xf380, 4, 16_000_000);
            }
            int start = jit.stackPointer();
            var initial = ref.save();
            var blocks = prime(jit);
            int helper = blocks.at(jit.pc()).layout.link();
            assertTrue(helper > jit.pc());
            assertEquals(HotBlock.RETURN, blocks.at(helper).layout.link());
            long cycles = ref.run(1024);
            assertEquals(cycles, jit.run(1024));
            JitDifferential.compare(ref, jit);
            assertEquals(13, jit.compiledInstructions());
            assertEquals(15, jit.register(2));
            assertEquals(0x76543210, jit.register(5));
            assertEquals(0, jit.callDepth());
            assertEquals(start, jit.stackPointer());
            assertEquals(3 * slot + 12, jit.stackUsed());
            for (long n = 0; n <= cycles; n++) {
                ref.restore(initial);
                jit.restore(initial);
                assertEquals(ref.run(n), jit.run(n));
                JitDifferential.compare(ref, jit);
            }
        }
    }

    @Test
    void ciscCallObserverSeesTheCommittedPushAndInvalidReturnsDoNotPop()
            throws ReflectiveOperationException {
        String program = "MOV EAX, 4\nMOV EBX, 7\nCALL subroutine\nHLT\nsubroutine:\nMOV ECX, 11\nRET";
        for (int sp : new int[]{0x9000, 0x9001, 0x8000, 0x1004}) {
            var ref = load(C3, program);
            var jit = load(C3, program);
            ref.acceleration(false);
            var calls = new ArrayList<String>();
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.setRegister(4, sp);
                cpu.observeCalls((from, to) -> calls.add(from + ">" + to + "@" + cpu.stackPointer()
                        + "=" + cpu.bus().read(cpu.stackPointer(), 4) + "/" + cpu.register(3)));
            }
            prime(jit);
            assertEquals(ref.run(256), jit.run(256));
            JitDifferential.compare(ref, jit);
            if (sp == 0x9000) assertEquals(2, calls.size());
            if (!calls.isEmpty()) assertEquals(calls.getFirst(), calls.getLast());
        }
        for (int returnPc : new int[]{0x8000, 0xffffff, -1}) {
            String body = "MOV EBX, 42\nMOV EAX, 9\nRET 8";
            var ref = load(C3, body);
            var jit = load(C3, body);
            ref.acceleration(false);
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.setRegister(4, 0x9000);
                cpu.bus().supply(0x9000, 4, returnPc);
                cpu.bus().supply(0x8000, 1, 0xf4); // executable SRAM, never a cached ROM link
            }
            prime(jit);
            assertEquals(ref.run(128), jit.run(128));
            JitDifferential.compare(ref, jit);
            assertEquals(2, jit.compiledInstructions());
            if (returnPc == 0x8000) {
                assertEquals(0x900c, jit.stackPointer());
                assertEquals(Processor.Status.HALTED, jit.status());
                assertEquals(0x8001, jit.pc());
            } else {
                assertEquals(0x9000, jit.stackPointer());
                assertEquals(CpuFault.Code.FAULT_SEGFAULT, jit.fault().code());
            }
        }
    }

    @Test
    void riscFramesReturnToTheSavedLinkWithOnePricePerTransfer() throws ReflectiveOperationException {
        String source = """
                MOVW R4, #1
                MOVW R11, #2
                BL helper
                HLT
                helper:
                PUSH {R4, R11, LR}
                MOV.EQ R4, R0
                MOV.NE R11, R0
                MOV R2, R4
                MOV R3, R11
                POP {R4, R11, PC}
                """;
        for (var t : new io.github.muxue1230.mi.plc.Target[]{R1, R2, R3}) {
            var ref = load(t, source);
            var jit = load(t, source);
            ref.acceleration(false);
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.bus().write(0xf380, 4, 16_000_000);
                cpu.setRegister(0, 0x12345678);
                cpu.flags(Arithmetic.Z, t == R1 ? 0 : Arithmetic.Z);
            }
            var initial = ref.save();
            var blocks = prime(jit);
            assertEquals(HotBlock.RETURN, blocks.at(jit.pc() + 16).layout.link());
            long cost = ref.run(4096);
            assertEquals(cost, jit.run(4096));
            JitDifferential.compare(ref, jit);
            assertEquals(9, jit.compiledInstructions());
            assertEquals(1, jit.register(4));
            assertEquals(2, jit.register(11));
            assertEquals(0x12345678, jit.register(t == R1 ? 3 : 2));
            assertEquals(12, jit.stackUsed());
            assertEquals(0, jit.callDepth());
            for (long n = 0; n <= cost; n++) {
                ref.restore(initial);
                jit.restore(initial);
                assertEquals(ref.run(n), jit.run(n));
                JitDifferential.compare(ref, jit);
            }
        }
    }

    @Test
    void framesCannotPartlyWriteACrossingRangeOrPartlyRestoreAnInvalidPc()
            throws ReflectiveOperationException {
        for (boolean push : new boolean[]{true, false}) {
            String source = "NOP\nNOP\n" + (push ? "PUSH {R1, R2, LR}" : "POP {R1, R2, PC}") + "\nHLT";
            var ref = load(R3, source);
            var jit = load(R3, source);
            ref.acceleration(false);
            prime(jit);
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.setRegister(13, push ? 0x8008 : 0x8000);
                cpu.setRegister(1, 123);
                cpu.setRegister(2, 456);
                cpu.bus().supply(0x8000, 4, 789);
                cpu.bus().supply(0x8004, 4, 987);
                cpu.bus().supply(0x8008, 4, 0x1003);
            }
            assertEquals(ref.run(512), jit.run(512));
            JitDifferential.compare(ref, jit);
            assertEquals(CpuFault.Code.FAULT_SEGFAULT, jit.fault().code());
            assertEquals(2, jit.compiledInstructions());
            assertEquals(push ? 0x8008 : 0x8000, jit.stackPointer());
            assertEquals(123, jit.register(1));
            assertEquals(456, jit.register(2));
            assertEquals(789, jit.bus().read(0x8000, 4));
            assertEquals(987, jit.bus().read(0x8004, 4));
        }
    }

    @Test
    void linkedHelpersPreserveStackTrafficAndEveryWatchdogBoundary() throws ReflectiveOperationException {
        String source = """
                MOVW R0, #4660
                MOVT R0, #43981
                BL helper
                HLT
                helper:
                PUSH {R0}
                MOVW R0, #7
                POP {R1}
                RET
                """;
        for (var t : new io.github.muxue1230.mi.plc.Target[]{R1, R2, R3}) {
            var ref = load(t, source);
            var jit = load(t, source);
            ref.acceleration(false);
            for (var cpu : new Processor[]{ref, jit}) cpu.bus().write(0xf380, 4, 16_000_000);
            var initial = ref.save();
            var blocks = prime(jit);
            assertEquals(ref.pc() + 16, blocks.at(ref.pc()).layout.link());
            assertEquals(HotBlock.RETURN, blocks.at(ref.pc() + 16).layout.link());
            long cost = ref.run(1000);
            assertEquals(cost, jit.run(1000));
            JitDifferential.compare(ref, jit);
            assertEquals(7, jit.compiledInstructions());
            assertEquals(0xabcd1234, jit.register(1));
            assertEquals(4, jit.stackUsed());
            assertEquals(0, jit.callDepth());
            for (int budget = 0; budget <= cost; budget++) {
                ref.restore(initial);
                jit.restore(initial);
                assertEquals(ref.run(budget), jit.run(budget));
                JitDifferential.compare(ref, jit);
            }
        }
    }

    @Test
    void tracedCallsAndNonDirectStacksResumeAtTheExactInstruction() throws ReflectiveOperationException {
        String source = """
                MOVW R0, #21
                BL helper
                HLT
                helper:
                PUSH {R0}
                MOVW R0, #5
                POP {R2}
                RET
                """;
        for (int sp : new int[]{0x9000, 0x9001, 0x8000, 0x1004, 0x7000}) {
            var ref = load(R2, source);
            var jit = load(R2, source);
            var trace = new ArrayList<String>();
            for (var cpu : new Processor[]{ref, jit}) {
                cpu.setRegister(13, sp);
                cpu.observeCalls((from, to) -> trace.add(from + ":" + to + ":" + cpu.register(14)));
            }
            ref.acceleration(false);
            prime(jit);
            assertEquals(ref.run(200), jit.run(200));
            JitDifferential.compare(ref, jit);
            assertEquals(2, trace.size());
            assertEquals(trace.getFirst(), trace.getLast());
        }
        for (int lr : new int[]{0, 0x1001, 0xfffffc}) {
            var ref = load(R2, "MOVW R0, #21\nRET\nHLT");
            var jit = load(R2, "MOVW R0, #21\nRET\nHLT");
            ref.acceleration(false);
            prime(jit);
            ref.setRegister(14, lr);
            jit.setRegister(14, lr);
            assertEquals(ref.run(128), jit.run(128));
            JitDifferential.compare(ref, jit);
        }
    }

    @Test
    void sourceTraceRecordsTheFaultingCallEvenInCompiledNarrowMath() throws ReflectiveOperationException {
        var profiles = CpuProfiles.defaults();
        for (var model : new CpuModel[]{CpuModel.RISC_1, CpuModel.RISC_2}) {
            var image = PlcToolchain.compile(model.hardware, SourceLanguage.ST, """
                    VAR a, b, c, d : INT; END_VAR
                    a := 9;
                    b := a / 3;
                    c := 0;
                    d := b / c;
                    """).image();
            var ref = task(model, image, profiles);
            var jit = task(model, image, profiles);
            ref.traceFaults();
            jit.traceFaults();
            ref.bios().cpu().acceleration(false);
            var cpu = jit.bios().cpu();
            cpu.schedule(profiles.profile(model.hardware), profiles.version());
            prime(cpu);
            var expected = ref.scan(5, Map.of(), profiles);
            var got = jit.scan(5, Map.of(), profiles);
            assertEquals(expected.fault(), got.fault());
            assertEquals(CpuFault.Code.FAULT_DIVIDE_BY_ZERO, got.fault().code());
            assertNotEquals(got.fault().pc(), jit.faultSourcePc());
            assertEquals(ref.faultSourcePc(), jit.faultSourcePc());
            assertTrue(cpu.compiledInstructions() > 0);
            JitDifferential.compare(ref.bios().cpu(), cpu);
        }
    }

    @Test
    void pushInvalidatesEarlierAliasesAndIndirectTargetsStillCheckTheMmu() throws ReflectiveOperationException {
        String source = """
                STR R0, [R2]
                PUSH {R1}
                LDR R3, [R2]
                POP {R4}
                RET
                """;
        var ref = load(R2, source);
        var jit = load(R2, source);
        ref.acceleration(false);
        for (var cpu : new Processor[]{ref, jit}) {
            cpu.setRegister(0, 1);
            cpu.setRegister(1, 999);
            cpu.setRegister(2, 0x8ffc);
            cpu.setRegister(13, 0x9000);
            cpu.setRegister(14, Region.MASK_ROM.base);
            cpu.bus().write(0xa000, 4, 0x8003);
            cpu.bus().write(0xf300, 4, 0xa000);
            cpu.bus().write(0xf304, 4, Region.MASK_ROM.base & -4096);
            cpu.bus().write(0xf308, 4, 1);
        }
        prime(jit);
        assertEquals(ref.run(200), jit.run(200));
        assertEquals(CpuFault.Code.FAULT_SEGFAULT, jit.fault().code());
        assertEquals(999, jit.register(3));
        assertEquals(999, jit.register(4));
        assertEquals(4, jit.compiledInstructions());
        JitDifferential.compare(ref, jit);
    }

    @Test
    void pendingInterruptIsTakenAtTheCallWithTheSameRegistersAndClock() throws ReflectiveOperationException {
        String source = """
                MOVW R0, #5
                ADD R1, R0, R0
                MOVW R2, #11
                BL body
                HLT
                body:
                ADD R2, R2, R0
                RET
                timer:
                MOV R8, R2
                IRET
                """;
        var ref = load(R2, source);
        var jit = load(R2, source);
        for (var cpu : new Processor[]{ref, jit}) {
            var peripherals = new Peripherals(cpu);
            var timer = new Timers.ChannelState(4, 0, 5, false);
            peripherals.timers().restore(new Timers.State(timer, timer));
            cpu.installVector(7, cpu.pc() + 7 * 4);
            cpu.interrupts().enable(1 << 7);
        }
        ref.acceleration(false);
        prime(jit);
        assertEquals(ref.run(500), jit.run(500));
        assertEquals(11, ref.register(8));
        assertTrue(jit.compiledInstructions() > 0);
        JitDifferential.compare(ref, jit);
    }

    @Test
    void priceReloadAndMutableMaskWindowInvalidateOldCode() throws ReflectiveOperationException {
        String source = "MOVW R0, #9\nADD R1, R0, R0\nHLT";
        var cpu = load(R2, source);
        var other = load(R2, source);
        var defaults = CpuModel.RISC_2.defaults();
        cpu.schedule(defaults, 1);
        other.schedule(defaults, 1);
        var original = prime(cpu);
        assertSame(original, prime(other));
        long base = cpu.run(500);
        var fees = new HashMap<>(defaults.prices());
        fees.put(RiscOp.ADD.code(), new Fee.Price(19, 0));
        var changed = new CpuProfile(defaults.model(), 4096, 16384, 10, 20, fees);
        cpu.schedule(changed, 2);
        cpu.startAt(cpu.boot().entry());
        assertEquals(base + 18, cpu.run(500));
        cpu.startAt(cpu.boot().entry());
        var repriced = prime(cpu);
        assertNotSame(original, repriced);
        assertEquals(base + 18, cpu.run(500));
        cpu.schedule(changed, 3);
        assertNotSame(repriced, prime(cpu));

        int mask = Region.MASK_ROM.base;
        cpu.bus().initialize(mask, cpu.boot().firmware().text(R2.isa()).bytes());
        cpu.startAt(mask);
        prime(cpu);
        long before = cpu.compiledInstructions();
        cpu.run(500);
        assertTrue(cpu.compiledInstructions() > before);
        assertEquals(18, cpu.register(1));
        var update = load(R2, source.replace("#9", "#17"));
        cpu.bus().initialize(mask, update.boot().firmware().text(R2.isa()).bytes());
        cpu.startAt(mask);
        cpu.run(500);
        assertEquals(34, cpu.register(1));
    }

    @Test
    void interpreterInvalidatesFirmwareSlotsAndChecksCollidingAddresses() {
        var cpu = load(R2, "HLT");
        cpu.acceleration(false);
        int mask = Region.MASK_ROM.base;
        int other = mask + 512;
        int bios = Region.BIOS.base;
        for (int n = 1; n <= 4; n++) {
            var code = load(R2, "MOVW R1, #" + n + "\nHLT").boot().firmware().text(R2.isa()).bytes();
            int address = n <= 2 ? mask : n == 3 ? other : bios;
            cpu.bus().initialize(address, code);
            cpu.startAt(address);
            cpu.run(64);
            assertEquals(Processor.Status.HALTED, cpu.status());
            assertEquals(n, cpu.register(1));
        }
        for (int address : new int[]{mask, other, bios, mask, other}) {
            cpu.startAt(address);
            cpu.run(64);
            assertEquals(address == mask ? 2 : address == other ? 3 : 4, cpu.register(1));
        }
    }

    @Test
    void collidingCiscEntriesTrackModeAndRecheckTheFetchLimitOnBothWays() {
        byte[] code = new byte[1040];
        for (int i = 0; i < 3; i++) {
            var instruction = CiscAssembler.encode(C3, "MOV EAX, " + (0x12345670 + i)).bytes();
            System.arraycopy(instruction, 0, code, i * 512, instruction.length);
        }
        var cpu = raw(C3, code);
        cpu.acceleration(false);
        int base = cpu.pc();
        for (int i : new int[]{0, 1, 0, 2, 1, 2, 0}) {
            cpu.startAt(base + 512 * i);
            cpu.step(64);
            assertEquals(0x12345670 + i, cpu.register(0));
        }
        // Reuse the same PC in two modes. Only the low word is written in 16-bit mode.
        for (int width : new int[]{16, 32, 16, 32}) {
            cpu.bus().setCiscBits(width);
            cpu.startAt(base);
            cpu.setRegister(0, 0);
            cpu.step(64);
            assertEquals(width == 16 ? 0x5670 : 0x12345670, cpu.register(0));
        }
        // The 32-bit decode is resident behind the 16-bit entry. The current
        // address limit cuts through its immediate and must still fault.
        cpu.startAt(base);
        cpu.setRegister(0, 77);
        cpu.bus().setAddressLimit(base + 3);
        cpu.step(64);
        assertEquals(CpuFault.Code.FAULT_SEGFAULT, cpu.fault().code());
        assertEquals(77, cpu.register(0));
    }

    @Test
    void compilerBackpressureOnlyDelaysTheLastImage() throws InterruptedException {
        var tables = new ArrayList<BlockCache>();
        Processor last = null;
        for (int i = 0; i < 72; i++) {
            last = load(R2, "MOVW R0, #" + (32768 + i) + "\nADD R1, R0, R0\nHLT");
            last.acceleration(true);
            tables.add(last.prepareBlocks());
        }
        // Hold the compiler on the first populate call. Queue saturation must
        // leave the last image executable, and a later hit must be able to compile.
        int entry = last.pc();
        synchronized (tables.getFirst()) {
            for (var table : tables) table.at(entry);
            last.run(64);
            assertEquals(Processor.Status.HALTED, last.status());
            assertEquals(142, last.register(1));
            assertEquals(0, last.compiledInstructions());
        }
        var table = tables.getLast();
        long start = System.nanoTime();
        while (table.at(entry) == null && System.nanoTime() - start < 10_000_000_000L) Thread.sleep(1);
        assertNotNull(table.at(entry));
        last.startAt(entry);
        last.run(64);
        assertEquals(142, last.register(1));
        assertEquals(2, last.compiledInstructions());
    }

    @Test
    void ciscIncrementAndDecrementPreserveCarryAcrossARegisterPair() throws ReflectiveOperationException {
        for (var target : new io.github.muxue1230.mi.plc.Target[]{C2, C3}) {
            String source = """
                    MOV AX, 0
                    SUB AX, 1
                    INC AX
                    DEC AX
                    ADC CX, 0
                    HLT
                    """;
            if (target == C3) source = source.replace("AX", "EAX").replace("CX", "ECX");
            var ref = load(target, source);
            var jit = load(target, source);
            ref.acceleration(false);
            prime(jit);
            assertEquals(ref.run(500), jit.run(500));
            assertEquals(1, jit.register(1));
            assertEquals(5, jit.compiledInstructions());
            JitDifferential.compare(ref, jit);
        }
    }

    @Test
    void ciscNarrowedLimitStillFaultsOnTheFirstUnavailableByte() throws ReflectiveOperationException {
        String source = "MOV EAX, 15\nADD EAX, 3\nMOV [32768], EAX\nHLT";
        var ref = load(C3, source);
        ref.acceleration(false);
        var jit = load(C3, source);
        var block = prime(jit).at(jit.pc());
        int limit = block.layout.symbols().get(1).pc();
        ref.bus().setAddressLimit(limit);
        jit.bus().setAddressLimit(limit);
        assertEquals(ref.run(200), jit.run(200));
        assertEquals(CpuFault.Code.FAULT_SEGFAULT, ref.fault().code());
        JitDifferential.compare(ref, jit);
    }

    @Test
    void finiteFloatResultsRetireButFaultsResumeAtTheExactInstruction() throws ReflectiveOperationException {
        for (var target : new io.github.muxue1230.mi.plc.Target[]{R3, C3}) {
            var source = target == R3
                    ? "I2F R3, R2\nNOP\nFADD R0, R0, R1\nFSUB R0, R0, R3\nFMUL R0, R0, R3\nHLT"
                    : "I2F EBX, EDX\nMOV EAX, EAX\nFADD EAX, ECX\nFSUB EAX, EBX\nFMUL EAX, EBX\nHLT";
            var ref = load(target, source);
            var jit = load(target, source);
            ref.acceleration(false);
            var table = prime(jit);
            assertEquals(5, table.at(jit.pc()).layout.symbols().size());
            var start = ref.save();
            int[] inputs = {0, Integer.MIN_VALUE, 1, 0x3fc00000, 0x7f7fffff, 0xff7fffff,
                    0x7f800000, 0xff800000, 0x7fc01234, 0x7f800001};
            for (int a : inputs) for (int b : inputs) {
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.restore(start);
                    cpu.setRegister(0, a);
                    cpu.setRegister(1, b);
                    cpu.setRegister(2, -3);
                }
                long before = jit.compiledInstructions();
                assertEquals(ref.run(512), jit.run(512));
                JitDifferential.compare(ref, jit);
                long count = jit.compiledInstructions() - before;
                if (ref.fault() == null) assertEquals(5, count);
                else {
                    assertEquals(CpuFault.Code.FAULT_NON_FINITE, ref.fault().code());
                    assertTrue(count >= 2 && count < 5);
                }
            }
        }
    }

    @Test
    void firstLongScanCanUseASharedLoopWithoutChangingTheWatchdog() throws ReflectiveOperationException {
        for (var target : new io.github.muxue1230.mi.plc.Target[]{C3, R3}) {
            String source = target == C3
                    ? "loop:\nINC EAX\nCMP EAX, ECX\nJGE.S done\nJMP.S loop\ndone:\nHLT"
                    : "loop:\nADD R0, R0, R2\nCMP R0, R1\nB.GE done\nB loop\ndone:\nHLT";
            var shared = prime(load(target, source));
            for (int budget : new int[]{4095, 4096, 4097, 8123, 32000}) {
                var ref = load(target, source);
                var jit = load(target, source);
                ref.acceleration(false);
                jit.acceleration(true);
                for (var cpu : new Processor[]{ref, jit}) {
                    cpu.setRegister(1, 1800);
                    cpu.setRegister(2, 1);
                }
                assertEquals(ref.run(budget), jit.run(budget));
                JitDifferential.compare(ref, jit);
                assertEquals(budget > 4097, jit.compiledInstructions() > 0);
                if (budget == 32000) assertEquals(1800, jit.register(0));
                else assertEquals(CpuFault.Code.FAULT_WATCHDOG, jit.fault().code());
            }
            java.lang.ref.Reference.reachabilityFence(shared);
        }
    }

    @Test
    void restartedMainFetchFaultsOnTheGuestBoardAndCanRetryThroughVectorFour() throws ReflectiveOperationException {
        var profiles = CpuProfiles.defaults();
        for (var model : new CpuModel[]{CpuModel.RISC_3, CpuModel.CISC_3}) {
            var image = PlcToolchain.compile(model.hardware, SourceLanguage.ST,
                    "VAR count : INT; END_VAR\ncount := count + 1;").image();
            for (boolean repair : new boolean[]{false, true}) {
                if (repair && model != CpuModel.RISC_3) continue;
                var machine = task(model, image, profiles);
                assertTrue(machine.scan(5, Map.of(), profiles).success());
                var cpu = machine.bios().cpu();
                var bus = cpu.bus();
                int entry = cpu.boot().entry();
                if (repair) {
                    int address = 0x9800;
                    for (var op : new String[]{"MOVW R1, #0xf308", "MOVW R0, #0", "STR R0, [R1]", "IRET"}) {
                        bus.initialize(address, io.github.muxue1230.mi.plc.risc.RiscAssembler.encode(R3, op).bytes());
                        address += 4;
                    }
                    cpu.installVector(4, 0x9800);
                }
                bus.write(0xa000, 4, 0x8003); // R/W, no execute
                bus.write(0xf300, 4, 0xa000);
                bus.write(0xf304, 4, entry & -4096);
                bus.write(0xf308, 4, 1);
                cpu.prepareBlocks().populate(entry);
                var second = machine.scan(10, Map.of(), profiles);
                assertEquals(entry, bus.read(0xf350, 4));
                if (repair) {
                    assertTrue(second.success(), () -> String.valueOf(second.fault()));
                    assertEquals(2, machine.inspect("count"));
                } else {
                    assertEquals(CpuFault.Code.FAULT_SEGFAULT, second.fault().code());
                    assertEquals(entry, second.fault().pc());
                }
            }
        }
    }

    @Test
    void firmwareMayOverrunASliceByOnlyTheLastInstruction() throws ReflectiveOperationException {
        var source = "loop:\nADD R0, R0, R1\nSTR R0, [R2]\nB loop";
        var ref = load(R3, source);
        var jit = load(R3, source);
        for (var cpu : new Processor[]{ref, jit}) {
            cpu.setRegister(1, 1);
            cpu.setRegister(2, 0x8000);
            cpu.bus().write(0xf380, 4, 16_000_000);
        }
        ref.acceleration(false);
        var block = prime(jit).at(jit.pc());
        long edge = block.last.elapsed();
        for (long slice : new long[]{1, 4, 5, edge - 1, edge, edge + 1, 91, 999, 800_000, 23}) {
            long end = ref.ticks() + slice;
            while (ref.ticks() < end) ref.runInstruction(800_000);
            while (jit.ticks() < end) jit.runFirmwareStep(end - jit.ticks());
            JitDifferential.compare(ref, jit);
        }
        assertTrue(jit.compiledInstructions() > 20_000);
    }

    @Test
    void hotImageCanRunOnTheFirstTurnOfTheAlternateSnapshot() throws ReflectiveOperationException {
        var profiles = CpuProfiles.defaults();
        var model = CpuModel.RISC_3;
        var image = PlcToolchain.compile(model.hardware, SourceLanguage.ST, """
                VAR total, i : INT; END_VAR
                total := 0;
                FOR i := 1 TO 256 DO total := total + i; END_FOR;
                """).image();
        var live = task(model, image, profiles);
        live.bios().cpu().acceleration(false);
        var first = live.scan(5, Map.of(), profiles);
        assertTrue(first.success() && first.cycles() >= BlockCache.WARM_CYCLES);
        var peer = task(model, image, profiles).bios().cpu();
        peer.schedule(profiles.profile(model.hardware), profiles.version());
        var shared = prime(peer);
        var alternate = live.detached(null, profiles);
        assertArrayEquals(live.save(), alternate.save());
        assertEquals(live.scan(10, Map.of(), profiles), alternate.scan(10, Map.of(), profiles));
        assertArrayEquals(live.save(), alternate.save());
        assertTrue(alternate.bios().cpu().compiledInstructions() > 0);
        java.lang.ref.Reference.reachabilityFence(shared);
    }

    @Test
    void taskStepStopsAtTheNextAdmissionPoint() throws ReflectiveOperationException {
        String source = "MOVW R0, #3\nADD R1, R0, R0\nADD R2, R1, R0\nHLT";
        var ref = load(R2, source);
        var jit = load(R2, source);
        var table = prime(jit);
        var begin = jit.pc();
        assertEquals(3, table.at(begin).layout.symbols().size());
        ref.runInstruction(80);
        jit.runTaskStep(80, begin + 4);
        JitDifferential.compare(ref, jit);
        assertEquals(begin + 4, jit.pc());
        table.populate(jit.pc());
        for (int i = 0; i < 2; i++) ref.runInstruction(80 - ref.ticks());
        jit.runTaskStep(80 - jit.ticks(), begin + 12);
        JitDifferential.compare(ref, jit);
        assertEquals(2, jit.compiledInstructions());
    }

    private static PlcMachine task(CpuModel model, byte[] image, CpuProfiles profiles) {
        var options = new Bios.Options(f -> true, f -> true, null, null, null);
        var post = Bios.post(Hardware.minimum(model.hardware), image, null, new byte[Region.IO_OUT.size()], options);
        assertTrue(post.ready(), () -> model + " " + post.failure());
        return new PlcMachine(post.machine(), profiles, false);
    }

    @Test
    void backgroundYieldsAndCheckpointImagesMatchTierZero() throws ReflectiveOperationException {
        String source = """
                VAR total : INT; END_VAR
                TASK batch : BACKGROUND ON go TIMEOUT := 200
                    FOR i := 1 TO 40 DO
                        total := total + i;
                        YIELD;
                        YIELD;
                        total := total - 1;
                    END_FOR;
                END_TASK
                """;
        var profiles = CpuProfiles.defaults();
        for (var model : CpuModel.values()) {
            var image = PlcToolchain.compile(model.hardware, SourceLanguage.ST, source).image();
            var ref = task(model, image, profiles);
            var jit = task(model, image, profiles);
            var cpu = jit.bios().cpu();
            ref.bios().cpu().acceleration(false);
            cpu.schedule(profiles.profile(model.hardware), profiles.version());
            var table = prime(cpu);
            for (var segment : jit.segments().all()) table.populate(segment.pc());
            var trigger = Map.of("go", 1d);
            int scans = 0;
            do {
                long tick = ++scans * jit.layout().scanTicks();
                var expected = ref.scan(tick, trigger, profiles);
                assertNull(expected.fault(), expected::toString);
                assertEquals(expected, jit.scan(tick, trigger, profiles));
                var state = ref.save();
                assertArrayEquals(state, jit.save());
                if (scans % 7 == 0) jit.restore(state);
                assertTrue(scans < 200);
            } while (ref.activeTasks() != 0);
            assertTrue(scans >= 81, model::toString);
            assertEquals(780, jit.inspect("total"));
            assertEquals(1, jit.inspect("batch.DONE"));
            assertTrue(cpu.compiledInstructions() > 0, model::toString);
        }
    }

    @Test
    void singleStepsObserversAndCustomClocksKeepOriginalTiming() throws ReflectiveOperationException {
        var cpu = load(C2, "MOV AX, 1\nADD AX, 1\nADD AX, 1\nHLT");
        prime(cpu);
        var trace = new ArrayList<Processor.Step>();
        cpu.observe(trace::add);
        cpu.run(100);
        cpu.observe(null);
        assertEquals(4, trace.size());
        cpu.startAt(cpu.boot().entry());
        for (var s : trace) assertEquals(s, cpu.step(100));
        cpu.startAt(cpu.boot().entry());
        var clocks = new ArrayList<Long>();
        cpu.clock(clocks::add);
        cpu.run(100);
        assertEquals(4, clocks.size());
        assertEquals(0, cpu.compiledInstructions());
        cpu.startAt(cpu.boot().entry());
        var polls = new AtomicInteger();
        cpu.cancellation(() -> polls.incrementAndGet() == 3);
        cpu.run(100);
        assertEquals(CpuFault.Code.FAULT_CANCELLED, cpu.fault().code());
        assertEquals(2, cpu.register(0));
        assertEquals(3, polls.get());
    }
}
