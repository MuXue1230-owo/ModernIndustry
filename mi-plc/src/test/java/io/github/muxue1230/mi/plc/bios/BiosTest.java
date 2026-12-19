package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.LinkScript;
import io.github.muxue1230.mi.plc.link.Linker;
import io.github.muxue1230.mi.plc.link.LinkerTest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static io.github.muxue1230.mi.plc.image.ImageException.Code.*;
import static org.junit.jupiter.api.Assertions.*;

class BiosTest {
    static byte[] image(Target target, String source, int entry, Metadata metadata) {
        var object = Assembler.assemble(target, "test", ".global main\nmain:\n" + source);
        var script = new LinkScript(entry, 0, 0, 0, 0, 128, 0, Map.of(), metadata.sections());
        return Linker.link(List.of(object), "main", script).image();
    }

    private static Bios boot(Target target, String source, int entry) {
        var result = Bios.post(Hardware.minimum(target), image(target, source, entry, Metadata.EMPTY));
        assertTrue(result.ready(), () -> String.valueOf(result.failure()));
        return result.machine();
    }

    @Test
    void resetExecutesOnEveryWidthAndLeavesUserRegistersUntouched() {
        for (var target : List.of(R1, R2, R3, C1, C2, C3)) {
            for (int entry : target.addressLimit() == 65535 ? List.of(0x1000, 0x7ffc) : List.of(0x1000, 0xb0040)) {
                var machine = boot(target, "HLT", entry);
                var cpu = machine.cpu();
                var trace = machine.resetTrace();
                assertEquals(0x40, trace.getFirst().pc());
                assertEquals(entry, trace.getLast().nextPc());
                assertEquals(trace.stream().mapToLong(s -> s.cycles().total()).sum(), cpu.ticks());
                if (target.isa() == Target.Isa.CISC && target.bits() > 8) {
                    assertEquals(4, trace.size());
                    assertEquals(0x0f01, trace.get(1).opcode());
                    assertEquals(trace.get(1).length(), trace.get(1).cycles().fetch());
                } else assertEquals(1, trace.size());
                assertEquals(target.bits(), cpu.bits());
                assertEquals(entry, cpu.pc());
                assertEquals(0, cpu.register(0));
                assertEquals(0, cpu.flags());
                assertEquals(0, cpu.stackUsed());
                assertEquals(0, cpu.callDepth());
                assertEquals(0x40, cpu.bus().read(0, 4));
                assertEquals(0x64, cpu.bus().read(16, 4));
                assertThrows(MemoryBus.Fault.class, () -> cpu.bus().write(0x40, 4, 0));
                assertThrows(MemoryBus.Fault.class, () -> cpu.bus().write(0x800, 4, 0));
                cpu.run(32);
                assertEquals(Processor.Status.HALTED, cpu.status());
            }
        }
    }

    @Test
    void defaultVectorReturnsToFatProgramBeforeAnyUserInstruction() throws Exception {
        var image = LinkerTest.sample().image();
        for (var target : List.of(R2, C2, C3)) {
            var result = Bios.post(new Hardware(target, 16384, List.of(16384), List.of(1024)), image);
            assertTrue(result.ready());
            var bios = result.machine();
            var cpu = bios.cpu();
            assertEquals(16, cpu.bits());
            cpu.interrupts().enable(-1);
            bios.beginScan(1, 0x1_1234_5678L, 100);
            var irq = cpu.step(32);
            assertEquals(1, irq.interrupt());
            assertEquals(0x60, irq.pc());
            assertEquals(cpu.boot().entry(), cpu.pc());
            assertFalse(cpu.inHandler());
            assertEquals(0x1234_5678, cpu.bus().read(0xf000, 4));
            assertEquals(100, cpu.bus().read(0xf004, 4));
            assertEquals(1, cpu.bus().read(0xf008, 4));
            assertEquals(0, cpu.bus().read(0xf00c, 4));
            assertEquals(cpu.ticks(), cpu.bus().read(0xf010, 4));
            assertThrows(MemoryBus.Fault.class, () -> cpu.bus().write(0xf000, 4, 0));
            cpu.run(4096);
            assertEquals(Processor.Status.HALTED, cpu.status());
            assertEquals(42, cpu.bus().read(0x8000, 4));
            assertEquals(513, cpu.bus().read(0xc000, 2));
        }
    }

    @Test
    void failureNeverBootsOrTrustsCorruptOutputMetadataAndRescueCannotSatisfyLibraries() {
        var map = new Metadata(List.of(new Metadata.Io("valve", 2, true, Scalar.Type.INT, -10, 10, 7)),
                List.of(), List.of(), List.of());
        var image = image(R2, "HLT", 0x1000, map);
        byte[] previous = new byte[2048];
        previous[8] = 4;
        var hw = Hardware.minimum(R2);
        var missing = new Bios.Options(f -> true, f -> false, image, null, null);
        var denied = Bios.post(hw, image);
        assertEquals(BINDING_MISMATCH, denied.failure().code);
        assertArrayEquals(map.safeOutputs(), denied.outputs());
        var result = Bios.post(hw, image, null, previous, missing);
        assertNull(result.machine());
        assertEquals(MISSING_LIBRARY, result.failure().code);
        assertArrayEquals(map.safeOutputs(), result.outputs());
        image[image.length - 1] ^= 1;
        var bad = Bios.post(hw, image, null, previous, missing);
        assertEquals(POST_07_CRC_FAIL, bad.failure().code);
        assertArrayEquals(previous, bad.outputs());
        assertNull(bad.machine());
        previous[8] = 9;
        bad.outputs()[8] = 0;
        assertEquals(4, bad.outputs()[8]);
        assertEquals(POST_01_NO_CPU, Bios.post(Hardware.minimum(null), image).failure().code);
    }

    @Test
    void synchronousServicesStageEventsAndUseOnlyFrozenInputs() {
        for (var target : List.of(R1, C1, C3)) {
            String call = target == R1 ? "SVC #" : "INT ";
            var image = image(target, call + "16\n" + call + "17\n" + call + "19\n" + call + "19\n"
                    + call + "21\n" + call + "26\n" + call + "99", 0x1000, Metadata.EMPTY);
            byte[] rescue = {3, (byte) 255};
            var options = new Bios.Options(f -> true, f -> true, rescue, null, null);
            rescue[1] = 4;
            var machine = Bios.post(Hardware.minimum(target), image, null, new byte[2048], options).machine();
            machine.beginScan(2, 0x1_fff0_0001L, 150);
            var cpu = machine.cpu();
            cpu.setRegister(0, 65);
            cpu.step(64);
            cpu.setRegister(0, 7);
            cpu.step(64);
            assertEquals(List.of(new Bios.Event(16, 65), new Bios.Event(17, 7)), machine.drainEvents());
            assertTrue(machine.drainEvents().isEmpty());
            cpu.setRegister(0, 1);
            cpu.step(64);
            assertEquals(255, cpu.register(0));
            cpu.step(64);
            assertEquals(-1, cpu.register(0));
            cpu.setRegister(0, 1);
            cpu.step(64);
            assertEquals(target.bits(), cpu.register(0));
            cpu.step(64);
            assertEquals(0xfff0_0001, cpu.register(0));
            var fault = cpu.step(64).fault();
            assertEquals(CpuFault.Code.FAULT_TRAP, fault.code());
            assertEquals(99, fault.detail());
        }
    }

    @Test
    void networkUsesDeclaredMailboxFeesAndNextScanReceiptOnBothCores() {
        var names = new Metadata(List.of(), List.of(new Metadata.Mailbox("order", 9)), List.of(), List.of());
        for (var target : List.of(R2, C2)) {
            var rom = image(target, (target == R2 ? "SVC #33" : "INT 33") + "\nHLT", 0x1000, names);
            long full = 0;
            for (int attempt = 0; attempt < 2; attempt++) {
                var bios = Bios.post(Hardware.minimum(target), rom).machine();
                var cpu = bios.cpu();
                cpu.commandCosts(Map.of(9, 17));
                cpu.bus().write(0x8000, 4, 1);
                cpu.bus().write(0x8008, 4, 9);
                cpu.bus().write(0x800c, 4, 0x1234_5678);
                cpu.setRegister(0, 0x8000);
                bios.beginScan(15, 300, 50);
                var step = cpu.step(attempt == 0 ? 1000 : full - 1);
                if (attempt == 0) {
                    full = step.cycles().total();
                    assertEquals(17, step.cycles().extension());
                    assertEquals(Processor.Status.WAITING, cpu.status());
                    var request = cpu.request();
                    assertEquals(0x1234_5678, request.arg0());
                    assertFalse(cpu.complete(request, true, 5));
                    bios.beginScan(16, 301, 50);
                    assertTrue(cpu.complete(request, true, 5));
                    assertEquals(1 << 3, cpu.interrupts().pending() & (1 << 3));
                    assertEquals(5, cpu.bus().read(0x8018, 4));
                    assertFalse(cpu.complete(request, true, 5));
                    cpu.run(10);
                    assertEquals(Processor.Status.HALTED, cpu.status());
                } else {
                    assertNull(cpu.request());
                    assertEquals(CpuFault.Code.FAULT_WATCHDOG, step.fault().code());
                    assertEquals(1, cpu.bus().read(0x8000, 4));
                    assertEquals(0, cpu.bus().read(0x8014, 4));
                }
            }
        }
    }
}
