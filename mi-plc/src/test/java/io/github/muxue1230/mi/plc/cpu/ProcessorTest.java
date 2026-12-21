package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Loader;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.image.Section;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.Linker;
import io.github.muxue1230.mi.plc.link.LinkerTest;
import io.github.muxue1230.mi.plc.isa.Fee;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfile;
import io.github.muxue1230.mi.plc.risc.RiscAssembler;
import io.github.muxue1230.mi.plc.risc.RiscOp;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static io.github.muxue1230.mi.plc.Target.Isa.*;
import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;
import static io.github.muxue1230.mi.plc.cpu.Processor.Status.*;
import static org.junit.jupiter.api.Assertions.*;

public class ProcessorTest {
    public static final Target R1 = new Target(RISC, 8, false);
    public static final Target R2 = new Target(RISC, 16, false);
    public static final Target R3 = new Target(RISC, 32, true);
    public static final Target C1 = new Target(CISC, 8, false);
    public static final Target C2 = new Target(CISC, 16, false);
    public static final Target C3 = new Target(CISC, 32, true);

    public static Processor load(Target t, String source) {
        var object = Assembler.assemble(t, "test", ".global main\nmain:\n" + source);
        var program = Linker.link(List.of(object));
        return new Processor(Loader.load(Hardware.minimum(t), program.image()));
    }

    public static Processor raw(Target t, byte[] code) {
        var firmware = Firmware.of(0, 16, List.of(Section.text(t, 0x1000, code)));
        return new Processor(Loader.load(Hardware.minimum(t), Mirm.write(firmware)));
    }

    private record Replay(List<Processor.Step> steps, List<String> memory, List<String> registers) {}

    private static Replay replay(Target t, byte[] fat) {
        var cpu = new Processor(Loader.load(new Hardware(t, 16384, List.of(16384), List.of(1024)), fat));
        List<Processor.Step> steps = new ArrayList<>();
        List<String> memory = new ArrayList<>(), registers = new ArrayList<>();
        cpu.bus().observe((pc, access, address, width, value) ->
                memory.add(pc + " " + access + " " + address + " " + width + " " + value));
        cpu.observe(step -> {
            steps.add(step);
            registers.add(cpu.flags() + " " + java.util.Arrays.toString(cpu.registers()));
        });
        long cycles = cpu.run(4096);
        assertEquals(HALTED, cpu.status(), () -> String.valueOf(cpu.fault()));
        assertEquals(t.isa() == RISC ? 40 : 33, cycles);
        assertEquals(t.isa() == RISC ? 11 : 9, steps.size());
        assertEquals(cycles, steps.stream().mapToLong(step -> step.cycles().total()).sum());
        assertEquals(0, cpu.callDepth());
        assertEquals(t.isa() == RISC ? 0 : 4, cpu.stackUsed());
        assertEquals(0xc000, cpu.register(t.isa() == RISC ? 13 : 4));
        cpu.bus().observe(null);
        assertEquals(42, cpu.bus().read(0x8000, 4));
        assertEquals(513, cpu.bus().read(0xc000, 2));
        return new Replay(steps, memory, registers);
    }

    @Test
    void bootsTheSameFatAndReplaysCallsAndMemoryExactly() throws IOException {
        var image = LinkerTest.sample().image();
        for (Target t : List.of(R2, C2)) assertEquals(replay(t, image), replay(t, image));
    }

    @Test
    void riscWidthAndSignedLoadsDoNotTruncateAddressesOrFullContainers() {
        for (Target t : List.of(R1, R2, R3)) {
            var cpu = load(t, """
                    MOV R0, #0xffffffff
                    MOV R1, #1
                    MOV R2, #0x8000
                    ADD.S R3, R0, R1
                    MOV R4, R0
                    ADDA R5, R2, R1
                    LDRSB R6, [R2]
                    LDRSH R7, [R2]
                    LDRH R8, [R2]
                    LDR R9, [R2]
                    HLT
                    """);
            cpu.bus().write(0x8000, 4, 0xabcdfe80);
            cpu.run(500);
            assertEquals(HALTED, cpu.status());
            assertTrue(cpu.zero() && cpu.carry());
            assertFalse(cpu.overflow());
            assertEquals(0, cpu.register(3));
            assertEquals(-1, cpu.register(4));
            assertEquals(0x8001, cpu.register(5));
            assertEquals(-128, cpu.register(6));
            assertEquals(-384, cpu.register(7));
            assertEquals(0xfe80, cpu.register(8));
            assertEquals(0xabcdfe80, cpu.register(9));
        }
    }

    @Test
    void chargesConditionalBranchesAndUnalignedTransfersOnce() {
        var cpu = load(R2, """
                BL.EQ skip
                BL sub
                skip: HLT
                sub: LDR R0, [R2]
                LDR R1, [R2, #1]
                RET
                """);
        cpu.setRegister(2, 0x8000);
        var skipped = cpu.step(3);
        assertFalse(skipped.executed());
        assertEquals(new Cycles(2, 1, 0, 0, 0), skipped.cycles());
        assertEquals(0, cpu.register(14));
        assertEquals(4, cpu.step(4).cycles().total());
        assertEquals(0x1008, cpu.register(14));
        assertEquals(5, cpu.step(5).cycles().total());
        assertEquals(6, cpu.step(6).cycles().total());
        assertEquals(6, cpu.run(6));
        assertEquals(HALTED, cpu.status());
        var mmio = load(R2, "LDR R0, [R1]\nHLT");
        int[] sideEffects = {0};
        mmio.bus().register(0xf400, 4, 3, () -> ++sideEffects[0], null);
        mmio.setRegister(1, 0xf400);
        mmio.step(7);
        assertEquals(FAULT_WATCHDOG, mmio.fault().code());
        assertEquals(0, sideEffects[0]);
        var exact = load(R2, "LDR R0, [R1]\nHLT");
        exact.bus().register(0xf400, 4, 3, () -> ++sideEffects[0], null);
        exact.setRegister(1, 0xf400);
        assertEquals(new Cycles(2, 1, 2, 3, 0), exact.step(8).cycles());
        assertEquals(1, sideEffects[0]);
    }

    @Test
    void ciscPreservesSubregistersAndCallerOrCalleeCleansTheFrame() {
        var narrow = load(C1, "MOV.R8 AH, BL\nADD AL, 1\nHLT");
        narrow.setRegister(0, 0xabcd00ff);
        narrow.setRegister(3, 0x12);
        narrow.run(100);
        assertEquals(0xabcd1200, narrow.register(0));
        assertTrue(narrow.zero() && narrow.carry() && narrow.parity());
        var cpu = load(C2, """
                MOV AX, 12
                PUSH AX
                CALL plus
                HLT
                plus: MOV AX, [SP + 2]
                ADD AX, 10
                RET 2
                """);
        cpu.setRegister(0, 0x71ff0000);
        cpu.run(128);
        assertEquals(HALTED, cpu.status());
        assertEquals(0x71ff0016, cpu.register(0));
        assertEquals(0xc000, cpu.register(4));
        assertEquals(0, cpu.callDepth());
    }

    @Test
    void faultsArePreciseAndDoNotCommitPartialStackOperations() {
        for (var cpu : List.of(load(R1, "SDIV R0, R0, R1\nHLT"), load(C1, "UDIV AL, CL\nHLT"))) {
            cpu.setRegister(0, 0x12345678);
            cpu.run(50);
            assertEquals(FAULTED, cpu.status());
            assertEquals(FAULT_DIVIDE_BY_ZERO, cpu.fault().code());
            assertEquals(0x1000, cpu.fault().pc());
            assertEquals(0x12345678, cpu.register(0));
        }
        var bad = load(R2, "PUSH {R0, R1, R2}\nHLT");
        bad.setRegister(13, 0x8008);
        bad.setRegister(0, 12);
        bad.run(100);
        assertEquals(FAULT_SEGFAULT, bad.fault().code());
        assertEquals(0x7ffc, bad.fault().address());
        assertEquals(0x8008, bad.register(13));
        assertEquals(0, bad.bus().read(0x8000, 4));
        var stack = load(R2, "PUSH {R0, R1, LR}\nHLT");
        stack.setRegister(0, 42);
        stack.step(9);
        assertEquals(FAULT_WATCHDOG, stack.fault().code());
        assertEquals(0, stack.bus().read(0xbff4, 4));
        assertEquals(0xc000, stack.register(13));
        var recurse = load(C2, "CALL main");
        recurse.run(1000);
        assertEquals(FAULT_WATCHDOG, recurse.fault().code());
        assertTrue(recurse.callDepth() > 8);
        assertEquals(0xc000 - 2 * recurse.callDepth(), recurse.register(4));
        var addr = load(R1, "ADDA R0, R1, R2\nHLT");
        addr.setRegister(1, 0xffffff);
        addr.setRegister(2, 1);
        addr.run(100);
        assertEquals(FAULT_SEGFAULT, addr.fault().code());
        assertEquals(0x1000000, addr.fault().address());
        var clipped = load(C3, "MOV EAX, [EBX + 2]\nHLT");
        clipped.setRegister(3, -1);
        clipped.run(100);
        assertEquals(0x100000001L, clipped.fault().address());
        for (var invalid : List.of(raw(R2, new byte[]{1, 0, 0, -32}), raw(C2, new byte[]{15, -114}))) {
            invalid.run(100);
            assertEquals(FAULT_ILLEGAL_INSTRUCTION, invalid.fault().code());
        }
        var truncated = raw(C2, new byte[]{15});
        truncated.run(100);
        assertEquals(FAULT_SEGFAULT, truncated.fault().code());
        assertEquals(0x1000, truncated.fault().pc());
    }

    @Test
    void fpuAndFiniteConversionsHaveExplicitFaultsAndReferenceResults() {
        var r = load(R3, "I2F R1, R0\nFSQRT R2, R1\nF2I R3, R2\nHLT");
        r.setRegister(0, 81);
        r.run(256);
        assertEquals(9, r.register(3));
        var c = load(C3, "FROUND EAX, EBX\nF2I ECX, EAX\nHLT");
        c.setRegister(3, Float.floatToIntBits(2.5f));
        c.run(256);
        assertEquals(2, c.register(1));
        var invalid = load(R3, "FSQRT R1, R0\nHLT");
        invalid.setRegister(0, Float.floatToIntBits(-1f));
        invalid.run(256);
        assertEquals(FAULT_NON_FINITE, invalid.fault().code());
        var large = load(C3, "F2I ECX, EAX\nHLT");
        large.setRegister(0, Float.floatToIntBits(0x1p31f));
        large.run(256);
        assertEquals(FAULT_CONVERSION, large.fault().code());
        var unsupported = raw(C2, new byte[]{15, 16, -53});
        unsupported.run(256);
        assertEquals(FAULT_CAPABILITY, unsupported.fault().code());
    }

    @Test
    void irqDispatchRestoresPcFlagsAndDefersNestedEvents() {
        var cpu = load(R2, """
                CMP R0, R0
                WFI
                HLT
                CMP R1, R2
                B done
                done: IRET
                MOV R5, R2
                IRET
                """);
        cpu.setRegister(2, 12);
        cpu.installVector(1, 0x1018);
        cpu.installVector(2, 0x100c);
        cpu.interrupts().enable(-1);
        cpu.run(20);
        assertEquals(WAITING, cpu.status());
        int saved = cpu.flags();
        cpu.interrupts().latch(1);
        cpu.interrupts().latch(2);
        assertEquals(2, cpu.step(10).interrupt());
        assertTrue(cpu.inHandler());
        assertNotEquals(saved, cpu.flags());
        cpu.interrupts().latch(2);
        assertEquals(-1, cpu.step(10).interrupt());
        assertEquals(-1, cpu.step(10).interrupt());
        assertFalse(cpu.inHandler());
        assertEquals(saved, cpu.flags());
        assertEquals(0x1008, cpu.pc());
        cpu.interrupts().clear(1 << 2);
        cpu.scanEntry();
        assertEquals(1, cpu.step(10).interrupt());
        cpu.run(40);
        assertEquals(HALTED, cpu.status());
        assertEquals(12, cpu.register(5));
        assertEquals(0, cpu.interrupts().pending());
        var fault = load(C2, "TRAP\nHLT");
        fault.run(100);
        fault.interrupts().enable(-1);
        fault.interrupts().latch(2);
        assertFalse(fault.runnable());
        assertEquals(FAULT_TRAP, fault.fault().code());
    }

    @Test
    void sustainedExecutionAndSingleStepChargeTheSameInstructionEvenOnACacheHit() {
        for (var cpu : List.of(load(R3, "ADD R0, R0, R1\nHLT"), load(C3, "ADD EAX, 1\nHLT"))) {
            cpu.setRegister(1, 1);
            var before = cpu.save();
            var trace = new ArrayList<Processor.Step>();
            cpu.observe(trace::add);
            long ticks = cpu.run(64);
            assertEquals(2, trace.size());
            assertEquals(1, cpu.register(0));
            cpu.restore(before);
            cpu.observe(null);
            assertEquals(trace.get(0), cpu.step(64));
            cpu.runInstruction(64);
            assertEquals(ticks, cpu.ticks());
            assertEquals(1, cpu.register(0));
            cpu.restore(before);
            cpu.cancellation(() -> true);
            cpu.run(64);
            assertEquals(FAULT_CANCELLED, cpu.fault().code());
            assertEquals(0, cpu.register(0));
        }
    }

    @Test
    void riscRefetchesReplacedFirmwareEvenAtTheSamePc() {
        var cpu = load(R2, "HLT");
        int entry = cpu.pc();
        for (int address : new int[]{0x40, 0x840, 0x40}) {
            for (int value : new int[]{17, 17, 29}) {
                cpu.bus().initialize(address, RiscAssembler.encode(R2, "MOVW R0, #" + value).bytes());
                cpu.setRegister(0, 0);
                cpu.startAt(address);
                cpu.step(64);
                assertNull(cpu.fault());
                assertEquals(value, cpu.register(0));
                cpu.startAt(entry);
                cpu.run(64);
                assertEquals(HALTED, cpu.status());
            }
        }
    }

    @Test
    void reusedPopBufferCommitsOnlySelectedRegistersAfterValidatingThePc() {
        var cpu = load(R2, "POP {R2, R9}\nPOP {R0, R9, PC}\nHLT");
        cpu.setRegister(0, 42);
        cpu.setRegister(13, 0xbfe8);
        cpu.bus().write(0xbfe8, 4, 22);
        cpu.bus().write(0xbfec, 4, 99);
        cpu.bus().write(0xbff0, 4, 123);
        cpu.bus().write(0xbff4, 4, 456);
        cpu.bus().write(0xbff8, 4, 0x1001);
        cpu.step(64);
        var before = cpu.save();
        cpu.step(64);
        assertEquals(FAULT_SEGFAULT, cpu.fault().code());
        assertEquals(0x1001, cpu.fault().address());
        assertEquals(42, cpu.register(0));
        assertEquals(22, cpu.register(2));
        assertEquals(99, cpu.register(9));
        assertEquals(0xbff0, cpu.register(13));
        cpu.restore(before);
        cpu.bus().write(0xbff8, 4, 0x1008);
        cpu.bus().write(0xbff0, 4, 321);
        cpu.run(128);
        assertEquals(HALTED, cpu.status());
        assertEquals(321, cpu.register(0));
        assertEquals(22, cpu.register(2));
        assertEquals(456, cpu.register(9));
        assertEquals(0xbffc, cpu.register(13));
    }

    @Test
    void ciscCacheTracksModeAddressLimitAndTheCurrentAddressRegisters() {
        var cpu = load(C3, "MOV EAX, 0x12345678\nHLT");
        int entry = cpu.pc();
        var start = cpu.save();
        var wide = cpu.step(64);
        assertEquals(0x12345678, cpu.register(0));
        cpu.restore(start);
        cpu.bus().setCiscBits(16);
        assertEquals(wide.length() - 2, cpu.step(64).length());
        assertEquals(0x5678, cpu.register(0));
        cpu.restore(start);
        assertEquals(wide, cpu.step(64));
        cpu.restore(start);
        cpu.bus().setAddressLimit(entry + 1);
        cpu.run(64);
        assertEquals(new CpuFault(FAULT_SEGFAULT, entry, entry, 3), cpu.fault());
        assertEquals(0, cpu.register(0));

        var address = load(C3, "MOV EAX, [EBX]\nHLT");
        for (int i = 0; i < 3; i++) {
            int addr = 0x8000 + 4 * i;
            address.setRegister(3, addr);
            address.bus().write(addr, 4, 11 + i);
            address.startAt(address.boot().entry());
            address.run(64);
            assertEquals(11 + i, address.register(0));
        }
    }

    @Test
    void replacingSystemRomBetweenCallsNeverReusesAnOldInstruction() {
        for (var target : List.of(C3, R3)) {
            var cpu = load(target, "HLT");
            for (int i : new int[]{17, 32}) {
                var image = load(target, (target == R3 ? "MOV R0, #" : "MOV EAX, ") + i + "\nHLT");
                var bytes = image.boot().firmware().text(target.isa()).bytes();
                cpu.bus().initialize(0x800, bytes);
                cpu.startAt(0x800);
                cpu.run(64);
                assertEquals(HALTED, cpu.status());
                assertEquals(i, cpu.register(0));
            }
        }
    }

    @Test
    void switchingPriceTablesAndAttachingObserversTakeEffectOnTheNextInstruction() {
        var cpu = load(R3, "ADD R0, R0, R1\nHLT");
        int entry = cpu.pc();
        var initial = cpu.save();
        var op = RiscOp.ADD;
        var defaults = CpuModel.RISC_3.defaults();
        var prices = new java.util.HashMap<>(defaults.prices());
        prices.put(op.code(), new Fee.Price(19, 0));
        var custom = new CpuProfile(defaults.model(), 4096, 16384, 10, 20, prices);
        for (var table : List.of(defaults, custom, defaults)) {
            cpu.restore(initial);
            cpu.schedule(table);
            var trace = new ArrayList<Processor.Step>();
            cpu.observe(trace::add);
            cpu.runInstruction(64);
            assertEquals(table.prices().get(op.code()).base(), trace.getFirst().cycles().execute());
            assertEquals(entry, trace.getFirst().pc());
            assertEquals(1, trace.size());
        }
        int[] price = {7};
        cpu.schedule((instruction, bits, taken, memory, count) -> price[0]++);
        for (int n = 7; n <= 9; n++) {
            cpu.startAt(entry);
            assertEquals(n, cpu.step(64).cycles().execute());
        }
    }
}
