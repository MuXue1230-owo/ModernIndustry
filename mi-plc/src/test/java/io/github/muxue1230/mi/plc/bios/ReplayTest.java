package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.Linker;
import io.github.muxue1230.mi.plc.peripheral.Peripherals;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.bus.Region.*;
import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ReplayTest {
    private record Trace(List<Processor.Step> steps, List<String> registers, List<String> memory,
                         List<Bios.Event> events, Peripherals.State devices, long ticks, int stack) {}

    private static Trace finish(Bios machine) {
        var cpu = machine.cpu();
        var steps = new ArrayList<Processor.Step>();
        var registers = new ArrayList<String>();
        var memory = new ArrayList<String>();
        cpu.observe(step -> {
            steps.add(step);
            registers.add(cpu.flags() + " " + cpu.inHandler() + " " + Arrays.toString(cpu.registers()));
        });
        cpu.bus().observe((pc, access, address, width, value) ->
                memory.add(pc + " " + access + " " + address + " " + width + " " + value));
        cpu.run(1024);
        assertEquals(Processor.Status.HALTED, cpu.status(), () -> String.valueOf(cpu.fault()));
        assertFalse(cpu.inHandler());
        assertEquals(0, cpu.callDepth());
        assertEquals(42, cpu.bus().read(0x8000, 2));
        assertEquals(0x65432101, cpu.bus().read(0xf000, 4));
        assertEquals(41, cpu.scan());
        machine.devices().advance(1000);
        assertEquals(0xfa, cpu.bus().read(0xf2c0, 1));
        assertEquals(0xe1, machine.devices().uart().pollTransmitted());
        return new Trace(steps, registers, memory, machine.drainEvents(), machine.devices().save(),
                cpu.ticks(), cpu.stackUsed());
    }

    @Test
    void replayInsideNestedCallAndIrqMatchesRegisterCycleAndMemoryTraceOnBothIsas() {
        for (var target : List.of(R2, C2)) {
            String source = target == R2 ? """
                    .global main, handler
                    main: SVC #16
                    BL worker
                    HLT
                    worker: MOV R0, #42
                    MOV R1, #0x8000
                    STRH R0, [R1]
                    RET
                    handler: CMP R0, R1
                    MOV R3, R1
                    IRET
                    """ : """
                    .global main, handler
                    main: INT 16
                    CALL worker
                    HLT
                    worker: MOV AX, 42
                    MOV [0x8000], AX
                    RET
                    handler: CMP AX, CX
                    MOV DX, CX
                    IRET
                    """;
            var linked = Linker.link(List.of(Assembler.assemble(target, "irq", source)));
            var hw = Hardware.minimum(target);
            var bios = Bios.post(hw, linked.image()).machine();
            var cpu = bios.cpu();
            bios.beginScan(41, 0x1_65432101L, 200);
            cpu.setRegister(0, 65);
            cpu.setRegister(1, 5);
            cpu.installVector(6, linked.exports().get("handler"));
            cpu.interrupts().enable(1 << 6);
            cpu.step(64);
            cpu.step(64);
            assertEquals(1, cpu.callDepth());
            cpu.bus().write(0xf254, 4, 1);
            cpu.bus().write(0xf258, 4, 1);
            bios.devices().gpio().sample(1);
            cpu.bus().write(0xf2c8, 4, 1);
            cpu.bus().write(0xf2cc, 4, 10);
            cpu.bus().write(0xf2c0, 1, 0xe1);
            assertTrue(bios.devices().uart().receive(0xfa));
            cpu.bus().write(0xf284, 4, 13);
            cpu.bus().write(0xf288, 4, 7);
            assertEquals(6, cpu.step(32).interrupt());
            assertTrue(cpu.inHandler());
            var state = bios.save();
            assertTrue(state.devices().uart().rxRemaining() > 0);
            assertTrue(state.devices().uart().rxRemaining() < 100);
            var expected = finish(bios);
            assertEquals(List.of(new Bios.Event(16, 65)), expected.events());
            for (int repeat = 0; repeat < 2; repeat++) {
                var fresh = Bios.post(hw, linked.image()).machine();
                fresh.restore(state);
                assertTrue(fresh.cpu().inHandler());
                assertEquals(1, fresh.cpu().callDepth());
                assertEquals(expected, finish(fresh));
                assertArrayEquals(bios.cpu().bus().snapshot(0x8000, 16384), fresh.cpu().bus().snapshot(0x8000, 16384));
            }
        }
    }

    @Test
    void hostCapturesAllInstalledBanksRegardlessOfActiveModeWithoutRomOrMmioWrites() {
        var hw = new Hardware(C3, 16384, List.of(65536), List.of(4096));
        var rom = BiosTest.image(C3, "HLT", 0x1000, Metadata.EMPTY);
        var bios = Bios.post(hw, rom).machine();
        var bus = bios.cpu().bus();
        var banks = List.of(LOW_RAM, EXT_RAM, NVRAM, IO_IN, IO_OUT);
        for (var bank : banks) bus.initialize(bank.base, new byte[]{(byte) bank.ordinal()});
        bus.setCiscBits(8);
        assertThrows(MemoryBus.Fault.class, () -> bus.read(EXT_RAM.base, 1));
        var transfers = new ArrayList<MemoryBus.Access>();
        bus.observe((pc, access, address, width, value) -> transfers.add(access));
        var saved = bios.save();
        assertEquals(49152, saved.processor().memory().bank(EXT_RAM).length);
        assertThrows(IllegalArgumentException.class, () -> saved.processor().memory().bank(Region.BIOS));
        bus.setCiscBits(32);
        for (var bank : banks) {
            saved.processor().memory().bank(bank)[0] = 42;
            bus.initialize(bank.base, new byte[]{0});
        }
        bios.restore(saved);
        assertTrue(transfers.isEmpty());
        assertEquals(8, bios.cpu().bits());
        bus.setCiscBits(32);
        for (var bank : banks) assertEquals(bank.ordinal(), bus.read(bank.base, 1));
        bus.setAddressLimit(0x1000);
        var limited = bios.save();
        bus.setAddressLimit(0xffffff);
        bios.restore(limited);
        assertThrows(MemoryBus.Fault.class, () -> bus.read(LOW_RAM.base, 1));
    }

    @Test
    void mismatchedFirmwareHardwareRescueAndCardsCannotPartiallyRestore() {
        byte[] rom = BiosTest.image(R2, "HLT", 0x1000, Metadata.EMPTY);
        var hw = Hardware.minimum(R2);
        var source = Bios.post(hw, rom).machine();
        source.cpu().setRegister(2, 78);
        source.cpu().bus().write(0x8000, 4, 123);
        source.devices().gpio().sample(422);
        var state = source.save();
        var card = new PlcExpansionCard("card", List.of());
        var a = new Bios.Options(f -> true, f -> true, null, card, null);
        var b = new Bios.Options(f -> true, f -> true, new byte[]{77}, null, null);
        var bigger = new Hardware(R2, 16384, List.of(65536), List.of());
        var other = BiosTest.image(R2, "NOP\nHLT", 0x1000, Metadata.EMPTY);
        for (var machine : List.of(Bios.post(hw, rom, null, new byte[2048], a).machine(),
                Bios.post(hw, rom, null, new byte[2048], b).machine(),
                Bios.post(bigger, rom).machine(), Bios.post(hw, other).machine())) {
            var before = machine.devices().save();
            assertThrows(IllegalArgumentException.class, () -> machine.restore(state));
            assertEquals(before, machine.devices().save());
            assertEquals(0, machine.cpu().bus().read(0x8000, 4));
            assertEquals(0, machine.cpu().register(2));
        }
    }

    @Test
    void mailboxRetainsSequenceAmountAndCostAcrossRebootWithoutResending() {
        var map = new Metadata(List.of(), List.of(new Metadata.Mailbox("order", 12)), List.of(), List.of());
        var rom = BiosTest.image(C2, "HW.MBOX [0x8000]\nHW.MBOX [0x8000]\nHLT", 0x1000, map);
        var hw = Hardware.minimum(C2);
        var bios = Bios.post(hw, rom).machine();
        var cpu = bios.cpu();
        cpu.commandCosts(Map.of(12, 11));
        cpu.bus().write(0x8000, 4, 1);
        cpu.bus().write(0x8008, 4, 12);
        cpu.bus().write(0x800c, 4, 123);
        cpu.run(1000);
        var req = cpu.request();
        var saved = bios.save();
        var resume = Bios.post(hw, rom).machine();
        resume.restore(saved);
        var resumed = resume.cpu();
        assertEquals(0, resumed.run(1000));
        assertEquals(req, resumed.request());
        assertEquals(123, resumed.request().arg0());
        resume.beginScan(1, 1, 50);
        assertTrue(resumed.complete(req, true, 1234));
        resumed.bus().write(0x8000, 4, 1);
        assertEquals(11, resumed.step(1000).cycles().extension());
        assertEquals(2, resumed.request().sequence());
        assertFalse(resumed.complete(req, true, 1000));
        assertEquals(1234, resumed.bus().read(0x8018, 4));
    }
}
