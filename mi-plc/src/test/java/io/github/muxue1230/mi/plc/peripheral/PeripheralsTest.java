package io.github.muxue1230.mi.plc.peripheral;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.api.plc.PlcExpansionCard.Register;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.api.plc.PlcExpansionCard.Access.*;
import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.FAULT_WATCHDOG;
import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static io.github.muxue1230.mi.plc.peripheral.InterruptController.*;
import static org.junit.jupiter.api.Assertions.*;

class PeripheralsTest {
    private static final PlcExpansionCard CARD = new PlcExpansionCard("test:card", List.of(
            new Register(0, 4, 0x8000_0001, 7, READ_WRITE),
            new Register(4, 1, 42, 0, READ),
            new Register(6, 2, 0, 1, WRITE),
            new Register(1020, 4, 0, 0, W1C)));

    @Test
    void recycledWorkersCopyBothCardsAndFifosWithoutSharingTheLiveBoard() {
        var a = load(R2, "MOVW R0, #37\nSTR R0, [R1]\nHLT");
        var b = load(R2, "MOVW R0, #37\nSTR R0, [R1]\nHLT");
        var source = new Peripherals(a, CARD, CARD);
        var worker = new Peripherals(b, CARD, CARD);
        var cold = worker.save();
        a.setRegister(1, 0x8000);
        a.run(500);
        source.gpio().sample(0x87654321);
        a.interrupts().enable(ORDINARY);
        a.interrupts().latch(2);
        source.uart().restore(new Uart.State(true, 3, 3, 2, 44, 21, 23,
                List.of(1, 255), List.of(75, 126), List.of(4)));
        source.timers().restore(new Timers.State(new Timers.ChannelState(12, 70, 7, false),
                new Timers.ChannelState(6, 0, 1, false)));
        a.bus().write(0xf400, 4, 0x80000002);
        a.bus().write(0xf806, 2, 18);
        var frozen = source.save();
        for (int i = 0; i < 3; i++) {
            worker.copyBoundaryFrom(source);
            b.copyBoundaryFrom(a);
            assertEquals(frozen, worker.save());
            assertArrayEquals(a.registers(), b.registers());
            assertEquals(a.ticks(), b.ticks());
            assertEquals(37, b.bus().inspect(0x8000, 4));
            worker.advance(200);
            b.setRegister(0, 0);
            b.bus().supply(0x8000, 4, 0);
            b.bus().write(0xf400, 4, 0);
            b.bus().write(0xf806, 2, 0);
            assertEquals(frozen, source.save());
            assertEquals(37, a.register(0));
            assertEquals(37, a.bus().inspect(0x8000, 4));
            worker.restore(cold);
        }
        var incompatible = new Peripherals(load(R2, "HLT"), CARD, null);
        var before = incompatible.save();
        assertThrows(IllegalArgumentException.class, () -> incompatible.copyBoundaryFrom(source));
        assertEquals(before, incompatible.save());
    }

    @Test
    void narrowCiscTransfersAll32PinsAndChargesTheActiveBusWidth() {
        for (var target : List.of(C1, C2, C3)) {
            var cpu = load(target, """
                    MMIO.W32 [0xf240], EAX
                    MMIO.W32 [0xf248], EAX
                    MMIO.R32 EBX, [0xf244]
                    HLT
                    """);
            var pins = new Peripherals(cpu).gpio();
            assertEquals(0, cpu.bus().read(0xf240, 4));
            assertEquals(0, pins.driven());
            pins.sample(0x4000_0012);
            cpu.setRegister(0, 0x8000_0003);
            for (int i = 0; i < 3; i++) {
                var step = cpu.step(20);
                assertNull(step.fault());
                assertEquals(4 / target.busBytes(), step.cycles().data());
                assertEquals(0, step.cycles().waitCycles());
            }
            assertEquals(0x8000_0003, pins.driven());
            assertEquals(0xc000_0013, cpu.register(3));
            assertEquals(cpu.register(3), pins.pins());
        }
    }

    @Test
    void gpioEdgesMergeWhileMaskedAndW1cIsLocalToEachLatch() {
        var cpu = load(R2, "HLT");
        var bus = cpu.bus();
        var pins = new Peripherals(cpu).gpio();
        bus.write(0xf240, 4, 8);
        bus.write(0xf24c, 4, 0x8000_0008);
        assertEquals(8, pins.driven());
        bus.write(0xf250, 4, 8);
        assertEquals(0x8000_0000, bus.read(0xf248, 4));
        bus.write(0xf254, 4, 15);
        bus.write(0xf258, 4, 0x1b);
        bus.write(0xf25c, 4, 4);
        pins.sample(31);
        pins.sample(31);
        pins.sample(0);
        assertEquals(7, bus.read(0xf260, 4));
        assertEquals(1 << 6, bus.read(PENDING, 4));
        assertEquals(-1, cpu.interrupts().next());
        bus.write(MASK, 4, -1);
        assertEquals(6, cpu.interrupts().next());
        bus.write(0xf260, 4, 2);
        assertEquals(5, bus.read(0xf260, 4));
        bus.write(PENDING, 4, -1);
        pins.sample(0);
        assertEquals(-1, cpu.interrupts().next());
        assertEquals(5, bus.read(0xf260, 4));
        assertThrows(MemoryBus.Fault.class, () -> bus.read(0xf24c, 4));
        assertThrows(MemoryBus.Fault.class, () -> bus.read(0xf250, 4));
        assertThrows(MemoryBus.Fault.class, () -> bus.write(0xf244, 4, 1));
    }

    @Test
    void resetFaultAndSvcAreNeverOrdinaryIrqs() {
        var cpu = load(R2, "HLT");
        var irq = cpu.interrupts();
        for (int i : List.of(0, 4, 5, -1, 16)) assertThrows(IllegalArgumentException.class, () -> irq.latch(i));
        int[] order = {2, 1, 3, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};
        for (int i : order) { irq.latch(i); irq.latch(i); }
        assertEquals(ORDINARY, irq.pending());
        irq.enable(-1);
        assertEquals(ORDINARY, irq.mask());
        for (int i : order) {
            assertEquals(i, irq.next());
            irq.clear(1 << i);
        }
        assertEquals(-1, irq.next());
    }

    @Test
    void timerChannelsShareOneIrqButKeepSeparateExpiryAndUnsignedPhase() {
        var cpu = load(R1, "HLT");
        var bus = cpu.bus();
        var devices = new Peripherals(cpu);
        for (int base : List.of(0xf280, 0xf290)) {
            bus.write(base + 4, 4, 5);
            bus.write(base + 8, 4, base == 0xf280 ? 7 : 5);
        }
        devices.advance(4);
        assertEquals(1, bus.read(0xf280, 4));
        assertEquals(0, bus.read(PENDING, 4));
        devices.advance(1);
        assertEquals(1 << 7, bus.read(PENDING, 4));
        assertEquals(5, bus.read(0xf280, 4));
        assertEquals(0, bus.read(0xf290, 4));
        assertEquals(4, bus.read(0xf298, 4));
        assertEquals(1, bus.read(0xf28c, 4));
        bus.write(0xf28c, 4, 1);
        assertEquals(0, bus.read(0xf28c, 4));
        assertEquals(1, bus.read(0xf29c, 4));
        bus.write(0xf29c, 4, 1);
        bus.write(PENDING, 4, -1);
        devices.advance(1_000_000_002);
        assertEquals(3, bus.read(0xf280, 4));
        assertEquals(1, bus.read(0xf28c, 4));
        assertEquals(0, bus.read(0xf29c, 4));
        bus.write(0xf290, 4, -1);
        bus.write(0xf298, 4, 1);
        devices.advance(0xffff_fffeL);
        assertEquals(1, bus.read(0xf290, 4));
        assertThrows(IllegalArgumentException.class, () -> devices.advance(-1));
    }

    @Test
    void uartIsEightNOneWithIndependentFifosAndMidFrameRestore() {
        var cpu = load(C2, "HLT");
        var bus = cpu.bus();
        var devices = new Peripherals(cpu);
        var uart = devices.uart();
        assertFalse(uart.receive(7));
        assertEquals(6, bus.read(0xf2c4, 4));
        bus.write(0xf2cc, 4, 0);
        assertEquals(1, bus.read(0xf2cc, 4));
        bus.write(0xf2c8, 4, 1);
        bus.write(0xf2cc, 4, 3);
        bus.write(0xf2d0, 4, 3);
        assertTrue(uart.receive(0xe1));
        assertFalse(uart.receive(2));
        bus.write(0xf2c0, 1, 0x1ac);
        devices.advance(29);
        assertEquals(-1, uart.pollTransmitted());
        assertEquals(0, bus.read(0xf2c0, 1));
        assertEquals(0, bus.read(PENDING, 4));
        var saved = devices.save();
        devices.advance(1);
        var finished = devices.save();
        devices.restore(saved);
        devices.advance(1);
        assertEquals(finished, devices.save());
        assertEquals(0xac, uart.pollTransmitted());
        assertEquals(0xe1, bus.read(0xf2c0, 1));
        assertEquals(3 << 8, bus.read(PENDING, 4));
        assertEquals(3, bus.read(0xf2d4, 4));
        bus.write(0xf2d4, 4, 1);
        assertEquals(2, bus.read(0xf2d4, 4));
        assertThrows(MemoryBus.Fault.class, () -> bus.write(0xf2c4, 4, 0));
    }

    @Test
    void overflowDropsOnlyExcessBytesAndLatchesStatusWithoutEnablingIrqs() {
        var cpu = load(C2, "HLT");
        var bus = cpu.bus();
        var devices = new Peripherals(cpu);
        var uart = devices.uart();
        bus.write(0xf2c8, 4, 1);
        for (int i = 0; i < 17; i++) bus.write(0xf2c0, 1, i);
        assertEquals(Uart.TX_FULL, bus.read(0xf2c4, 4));
        for (int i = 0; i < 17; i++) {
            assertTrue(uart.receive(i + 1));
            devices.advance(10);
        }
        assertEquals(15, bus.read(0xf2d4, 4));
        assertEquals(0, bus.read(PENDING, 4));
        assertEquals(15, bus.read(0xf2c4, 4));
        for (int i = 0; i < 16; i++) {
            assertEquals(i, uart.pollTransmitted());
            assertEquals(i + 1, bus.read(0xf2c0, 1));
        }
        assertEquals(-1, uart.pollTransmitted());
        assertEquals(0, bus.read(0xf2c0, 1));
        bus.write(0xf2d4, 4, -1);
        assertEquals(0, bus.read(0xf2d4, 4));
    }

    @Test
    void reservedOffsetsDirectionsAndWidthsFailBeforeSideEffects() {
        var cpu = load(R3, "HLT");
        var bus = cpu.bus();
        var devices = new Peripherals(cpu);
        var reset = devices.save();
        for (int address : List.of(0xf240, 0xf280, 0xf290, 0xf2c4, 0xf2c8, 0xf2cc, 0xf2d0, 0xf2d4)) {
            assertThrows(MemoryBus.Fault.class, () -> bus.read(address, 2));
            assertThrows(MemoryBus.Fault.class, () -> bus.write(address + 1, 4, -1));
        }
        for (int address : List.of(0xf264, 0xf2a0, 0xf2c0, 0xf2d8, 0xf400, 0xfbfc)) {
            assertThrows(MemoryBus.Fault.class, () -> bus.read(address, 4));
            assertThrows(MemoryBus.Fault.class, () -> bus.write(address, 4, -1));
        }
        assertEquals(reset, devices.save());
        assertEquals(0, bus.transferCycles());
    }

    @Test
    void extensionWindowsFreezeInputsKeepOutputsSeparateAndValidateBeforeRestoring() {
        var cpu = load(R2, "HLT");
        var bus = cpu.bus();
        var devices = new Peripherals(cpu, CARD, CARD);
        assertEquals(0x8000_0001, bus.read(0xf400, 4));
        assertEquals(7, bus.waitCycles());
        devices.slot(0).sample(Map.of(4, 53, 1020, 7), true);
        devices.slot(1).sample(Map.of(4, 54), true);
        assertEquals(3 << 10, bus.read(PENDING, 4));
        assertEquals(53, bus.read(0xf404, 1));
        assertEquals(54, bus.read(0xf804, 1));
        bus.write(0xf7fc, 4, 2);
        assertEquals(5, bus.read(0xf7fc, 4));
        bus.write(0xf406, 2, 0xabcd);
        bus.write(0xf400, 4, 11);
        bus.write(0xf400, 4, 23);
        assertThrows(MemoryBus.Fault.class, () -> bus.read(0xf406, 2));
        assertThrows(MemoryBus.Fault.class, () -> bus.write(0xf404, 1, 7));
        assertThrows(MemoryBus.Fault.class, () -> bus.read(0xf408, 4));
        var state = devices.save();
        assertThrows(IllegalArgumentException.class, () -> devices.slot(1).sample(Map.of(0, 99, 4, 256), true));
        assertEquals(state, devices.save());
        assertEquals(Map.of(0, 23, 6, 0xabcd), devices.slot(0).drainOutputs());
        assertTrue(devices.slot(0).drainOutputs().isEmpty());
        assertTrue(devices.slot(1).drainOutputs().isEmpty());
        devices.restore(state);
        assertEquals(state, devices.save());
        var other = new Peripherals(load(R2, "HLT"), CARD, null);
        var old = other.save();
        assertThrows(IllegalArgumentException.class, () -> other.restore(state));
        assertEquals(old, other.save());
    }

    @Test
    void waitsAdvanceTheTimerExactlyOnceAndWatchdogCannotCommitLateWrites() {
        for (int budget : List.of(11, 12)) {
            var cpu = load(C2, "MMIO.W32 [0xf400], EAX\nHLT");
            var devices = new Peripherals(cpu, CARD, null);
            cpu.setRegister(0, 0xcafe_beef);
            cpu.bus().write(0xf280, 4, 100);
            cpu.bus().write(0xf288, 4, 1);
            var step = cpu.step(budget);
            assertEquals(2, step.cycles().fetch());
            assertEquals(1, step.cycles().execute());
            if (budget == 11) {
                assertEquals(FAULT_WATCHDOG, step.fault().code());
                assertEquals(3, step.cycles().total());
                assertTrue(devices.slot(0).drainOutputs().isEmpty());
            } else {
                assertNull(step.fault());
                assertEquals(2, step.cycles().data());
                assertEquals(7, step.cycles().waitCycles());
                assertEquals(Map.of(0, 0xcafe_beef), devices.slot(0).drainOutputs());
            }
            assertEquals(100 - step.cycles().total(), cpu.bus().read(0xf280, 4));
        }
    }

    @Test
    void descriptorRejectsAliasingOverflowMisalignmentAndInvalidSnapshots() {
        for (int width : List.of(0, 3, 8)) {
            assertThrows(IllegalArgumentException.class, () -> new Register(0, width, 0, 0, READ));
        }
        for (int offset : List.of(-4, 2, 1024, Integer.MAX_VALUE)) {
            assertThrows(IllegalArgumentException.class, () -> new Register(offset, 4, 0, 0, READ));
        }
        assertThrows(IllegalArgumentException.class, () -> new Register(0, 1, 256, 0, READ));
        assertThrows(IllegalArgumentException.class, () -> new Register(0, 2, 0, -1, READ));
        var regs = new ArrayList<>(CARD.registers());
        var copy = new PlcExpansionCard(CARD.id(), regs);
        regs.addFirst(new Register(2, 2, 0, 0, READ));
        assertThrows(IllegalArgumentException.class, () -> new PlcExpansionCard("bad", regs));
        assertEquals(CARD, copy);
        assertThrows(IllegalArgumentException.class, () ->
                new ExpansionWindow.State(CARD, List.of(0, 0, 0, 0), List.of(1)));
        assertThrows(IllegalArgumentException.class, () -> new Timers.ChannelState(1, 2, 8, false));
        assertThrows(IllegalArgumentException.class, () ->
                new Uart.State(true, 1, 0, 0, -1, 0, 0, List.of(), List.of(23), List.of()));
    }

    @Test
    void spiLatchesOneFrameAndBothFamiliesObserveTheSamePinsAndWaitStates() {
        for (var target : List.of(R2, C2)) {
            var cpu = load(target, target == R2 ? "STRH R0, [R1]\nLDRH R2, [R3]\nHLT"
                    : "MOV [0xf402], AX\nMOV CX, [0xf404]\nHLT");
            var devices = new Peripherals(cpu, Spi.card("test:analog", Spi.ADC_PWM), Spi.card("test:net", Spi.FAST_NETWORK));
            var bus = cpu.bus();
            var pins = new Spi.Pins(11, 8192, 5, 2, 100000);
            var chip = new Spi.Slave();
            assertEquals(Spi.ADC_PWM, bus.read(0xf400, 2));
            assertEquals(Spi.FAST_NETWORK, bus.read(0xf800, 2));
            bus.write(0xf408, 2, 1);
            assertThrows(MemoryBus.Fault.class, () -> bus.read(0xf402, 2));
            assertThrows(MemoryBus.Fault.class, () -> bus.write(0xf404, 2, 4));
            assertThrows(MemoryBus.Fault.class, () -> bus.write(0xf402, 4, 7));
            cpu.setRegister(0, 0x1000);
            if (target == R2) {
                cpu.setRegister(1, 0xf402);
                cpu.setRegister(3, 0xf404);
            }
            var tx = cpu.step(200);
            assertNull(tx.fault());
            assertTrue(tx.cycles().total() >= Spi.CLOCKS);
            assertEquals(0, bus.read(0xf404, 2), "CPU writes cannot sample the world");
            assertEquals(3003, chip.commit(devices.slot(0), Spi.ADC_PWM, pins, 8));
            assertEquals(Spi.READY, bus.read(0xf406, 2));
            assertEquals(1 << 10, bus.read(PENDING, 4));
            assertNull(cpu.step(200).fault());
            assertEquals(3003, cpu.register(target == R2 ? 2 : 1));
            assertNull(chip.commit(devices.slot(0), Spi.ADC_PWM, pins, 9));
            bus.write(0xf402, 2, 0x2008);
            bus.write(0xf402, 2, 0x2001);
            assertEquals(-1, chip.commit(devices.slot(0), Spi.ADC_PWM, pins, 10));
            assertEquals(20, chip.period(), "Only the last frame may leave the latch");
            assertEquals(0xffff, bus.read(0xf404, 2));
            assertEquals(Spi.READY | Spi.ERROR, bus.read(0xf406, 2));
            bus.write(0xf406, 2, Spi.ERROR);
            assertEquals(Spi.READY, bus.read(0xf406, 2));
            bus.write(0xf808, 2, 1);
            bus.write(0xf802, 2, 0x1000);
            var nic = new Spi.Slave();
            assertEquals(8192, nic.commit(devices.slot(1), Spi.FAST_NETWORK, pins, 11));
            assertEquals(3 << 10, bus.read(PENDING, 4));
            assertEquals(5, nic.transfer(Spi.FAST_NETWORK, 0x2000, pins, 12));
            assertEquals(2, nic.transfer(Spi.FAST_NETWORK, 0x3000, pins, 12));
            assertEquals(100000, nic.transfer(Spi.FAST_NETWORK, 0x4000, pins, 12)
                    | nic.transfer(Spi.FAST_NETWORK, 0x5000, pins, 12) << 16);
        }
    }

    @Test
    void spiAdcScalesTheWholeRedstoneRangeAndPwmKeepsPhaseAcrossRepeatedFrames() {
        var slave = new Spi.Slave();
        for (int i = 0; i <= 15; i++) {
            assertEquals(i * 273, slave.transfer(Spi.ADC_PWM, 0x1000, new Spi.Pins(i, 0, 0, 0, 0), i));
        }
        var pins = new Spi.Pins(0, 0, 0, 0, 0);
        assertEquals(-1, slave.transfer(Spi.ADC_PWM, 0x2000, pins, 0));
        assertEquals(-1, slave.transfer(Spi.ADC_PWM, 0x1001, pins, 0));
        assertEquals(-1, slave.transfer(Spi.ADC_PWM, 0x10000, pins, 0));
        assertEquals(6, slave.transfer(Spi.ADC_PWM, 0x2006, pins, 13));
        assertEquals(1365, slave.transfer(Spi.ADC_PWM, 0x3555, pins, 13));
        for (int n = 0; n < 60; n++) {
            slave.transfer(Spi.ADC_PWM, 0x2006, pins, 13 + n);
            assertEquals(n % 6 < 2, slave.output(13 + n));
        }
        assertEquals(4095, slave.transfer(Spi.ADC_PWM, 0x3fff, pins, 100));
        assertTrue(slave.output(101));
        slave.reset();
        assertEquals(0, slave.duty());
        assertFalse(slave.output(102));
    }
}
