package io.github.muxue1230.mi.plc.bus;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.Linker;
import io.github.muxue1230.mi.plc.peripheral.ExpansionWindow;
import io.github.muxue1230.mi.plc.peripheral.InterruptController;
import io.github.muxue1230.mi.plc.peripheral.Spi;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.Binary;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.bus.BoardBridge.*;
import static io.github.muxue1230.mi.plc.bus.MemoryBus.Access.*;
import static io.github.muxue1230.mi.plc.bus.MemoryLayout.*;
import static io.github.muxue1230.mi.plc.bus.Region.*;
import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static org.junit.jupiter.api.Assertions.*;

class BoardBridgeTest {
    static final int LAST = LINEAR + MAX_RAM - 4096;

    @Test
    void oscillatorExposesTheFittedChipRatingWithoutChangingTheClock() {
        for (var model : io.github.muxue1230.mi.plc.profile.CpuModel.values()) {
            var b = new MemoryBus(model.hardware, new MemoryLayout(16384, 4096));
            assertEquals(model.ratedHz(), b.read(CPU_RATED, 4));
            assertEquals(0, b.read(CPU_HZ, 4));
            b.write(CPU_HZ, 4, Integer.MAX_VALUE);
            assertEquals(maximum(model.hardware.bits()), b.read(CPU_HZ, 4));
            assertTrue(b.read(CPU_HZ, 4) > b.read(CPU_RATED, 4));
            assertThrows(MemoryBus.Fault.class, () -> b.write(CPU_RATED, 4, 123));
        }
    }

    @Test
    void aGuestChangingItsClockCannotRepriceTheCurrentScan() {
        var image = Linker.link(List.of(Assembler.assemble(C3, "clock",
                ".global main\nmain:\nMOV EAX, 0\nMMIO.W32 [0xf380], EAX\nHLT"))).image();
        var hw = new Hardware(C3, 16384, List.of(65536), List.of());
        var profiles = CpuProfiles.defaults();
        var m = new PlcMachine(Bios.post(hw, image).machine(), profiles, false);
        var b = m.bios().cpu().bus();
        b.write(CPU_HZ, 4, MAX_HZ);
        var scan = m.scan(1, Map.of(), profiles, 400_000, List.of());
        assertTrue(scan.success(), () -> String.valueOf(scan.fault()));
        assertEquals(0, b.bridge().clock());
        assertEquals(profiles.profile(C3).watts(scan.cycles(), 800_000 * m.layout().scanTicks(), MAX_HZ),
                scan.watts(), 1e-9);
        var next = m.scan(2, Map.of(), profiles);
        assertEquals(profiles.profile(C3).watts(next.cycles(), next.budget()), next.watts());
    }


    static MemoryBus board() { return new MemoryBus(R3, new MemoryLayout(MAX_RAM, 8192)); }

    static void map(MemoryBus b, int master, int table, int va, int... ptes) {
        int config = MMU + master * STRIDE;
        for (int i = 0; i < ptes.length; i++) b.write(table + i * 4, 4, ptes[i]);
        b.write(config, 4, table);
        b.write(config + 4, 4, va);
        b.write(config + 8, 4, ptes.length);
        b.beginInstruction(0);
    }

    @Test
    void ciscMmioChecksTheMappedPeripheralAndReportsTheOriginalOperand() {
        var cpu = load(C3, "MOV EAX, 16000000\nMMIO.W32 [0x9380], EAX\nMMIO.R32 EAX, [0x9384]\nHLT");
        var b = cpu.bus();
        map(b, CPU, 0x8000, 0x9000, 0xf003);
        cpu.run(200);
        assertNull(cpu.fault());
        assertEquals(16_000_000, b.bridge().clock());
        assertEquals(16_000_000, cpu.register(0));
        var invalid = assertThrows(MemoryBus.Fault.class, () -> b.write(0x9384, 4, 0));
        assertEquals(0x9384, invalid.address);
        map(b, CPU, 0x8000, 0xf000, 0x9003);
        assertThrows(MemoryBus.Fault.class, () -> b.checkMmio(CPU_HZ, 4, READ));
        b.write(CPU_HZ, 4, 42);
        assertEquals(42, b.read(0x9380, 4));
        assertEquals(16_000_000, b.bridge().clock());
    }

    @Test
    void executablePageWithoutBackingReportsTheVirtualProgramCounter() {
        var b = board();
        map(b, CPU, 0x8000, 0x400000, 0x20000000 | EXECUTABLE);
        var invalid = assertThrows(MemoryBus.Fault.class, () -> b.fetchWord(0x400004));
        assertEquals(0x400004, invalid.address);
        assertEquals(FETCH, invalid.access);
    }

    @Test
    void highestByteIsRealRamAndWorkerForkIsIsolated() {
        var b = board();
        map(b, CPU, 0xa000, 0x400000, LINEAR | 7, (LINEAR + 16384) | 7, LAST | 7);
        b.write(0x400010, 4, 12);
        b.write(0x401010, 4, 13);
        b.write(0x402fff, 1, 249);
        assertEquals(12, b.read(0x8010, 4));
        assertEquals(13, b.read(0x10010, 4));
        assertEquals(249, b.read(0x402fff, 1));
        assertTrue(b.extensionSize() < 5000);
        var worker = board();
        worker.copyBanksFrom(b);
        var saved = b.save();
        b.write(0x402fff, 1, 8);
        assertEquals(249, worker.read(0x402fff, 1));
        worker.write(0x402fff, 1, 9);
        assertEquals(8, b.read(0x402fff, 1));
        b.restore(saved);
        assertEquals(249, b.read(0x402fff, 1));
        assertEquals(9, worker.read(0x402fff, 1));
        b.write(0xa008, 4, (LINEAR + MAX_RAM) | 7);
        assertThrows(MemoryBus.Fault.class, () -> b.read(0x402000, 4));
    }

    @Test
    void noHalfWritesIntoRamOrRomEvenWithWritablePteAndDma() {
        var b = board();
        b.mapRom(0x1000, new byte[]{11, 12, 13, 14}, false);
        map(b, CPU, 0xa000, 0x400000, LAST | 7, 0x1000 | 7);
        b.write(0x400fff, 1, 26);
        var err = assertThrows(MemoryBus.Fault.class, () -> b.write(0x400fff, 4, -1));
        assertEquals(0x401000, err.address);
        assertEquals(26, b.read(0x400fff, 1));
        assertEquals(0x0d0c0b1a, b.read(0x400fff, 4));
        assertThrows(MemoryBus.Fault.class, () -> b.estimate(0x401000, 1, WRITE));
        assertThrows(MemoryBus.Fault.class, () -> b.write(0x40, 4, 1));
        assertThrows(MemoryBus.Fault.class, () -> b.write(0x800, 4, 1));
        b.write(0x8010, 4, 0x25242322);
        map(b, COPY, 0xa020, 0, 0x8000 | 1, LAST | 2, 0x1000 | 7);
        b.write(SRC, 4, 16);
        b.write(DST, 4, 0x1fff);
        b.write(DMA, 4, 4);
        b.write(GO, 4, 1);
        assertEquals(2, b.read(GO, 4));
        assertEquals(26, b.read(0x400fff, 1));
        assertArrayEquals(new byte[]{11, 12, 13, 14}, b.snapshot(0x1000, 4));
        assertEquals(0x2000, b.read(FAULT_ADDR, 4));
        assertEquals(COPY, b.read(FAULT_INFO, 4) >>> 16);
        b.write(0xa028, 4, 0x9000 | 2);
        b.write(GO, 4, 1);
        assertEquals(1, b.read(GO, 4));
        assertEquals(0x22, b.read(0x400fff, 1));
        assertEquals(0x252423, b.read(0x9000, 4));
        b.write(0xa004, 4, 0x9000 | 3);
        assertEquals(0x25242322, b.read(0x400fff, 4));
        b.write(0x400fff, 4, 0xffeeddcc);
        assertEquals(0xffeeddcc, b.read(0x400fff, 4));
        assertThrows(MemoryBus.Fault.class, () -> b.fetchWord(0x401000));
    }

    @Test
    void pteWritesDoNotChangeTheRemainingBlockUntilNextInstruction() {
        var b = board();
        map(b, CPU, 0x8000, 0x400000, 0x8003, 0x9003);
        b.estimateBlock(0x400000, 4, 1025, WRITE);
        b.write(0x400004, 4, 0);
        b.write(0x401000, 4, 17);
        b.beginInstruction(4);
        assertThrows(MemoryBus.Fault.class, () -> b.write(0x401000, 4, 19));
        assertEquals(17, b.read(0x9000, 4));
    }

    @Test
    void onlyNewPanelFaultsCrossTheWorkerBoundaryEvenWhenTheyHaveTheSameAddress() {
        var host = board();
        var worker = board();
        var irq = new InterruptController();
        worker.bridge().connect(irq::latch, 65536, 32);
        host.write(FRAME, 4, 16);
        map(host, DISPLAY, 0xa000, 0, 0x8002);
        var pixels = new byte[]{1, 2};
        for (int frame = 0; frame < 2; frame++) {
            worker.copyBanksFrom(host);
            worker.write(0xa000, 4, 0x8001); // the scan repaired its own next frame
            assertFalse(host.bridge().scanout(pixels));
            assertArrayEquals(new byte[2], pixels);
            assertEquals(0, irq.pending());
            worker.bridge().mergeScanout(host.bridge());
            assertEquals(1 << IRQ_IO_FAULT, irq.pending());
            assertEquals(16, worker.read(FAULT_ADDR, 4));
            assertEquals(0x20103, worker.read(FAULT_INFO, 4));
            assertEquals(0x8001, worker.read(0xa000, 4));
            irq.clear(1 << IRQ_IO_FAULT);
            worker.bridge().mergeScanout(host.bridge());
            assertEquals(0, irq.pending(), "Duplicate IRQ from the preceding sample");
        }
    }

    @Test
    void spiAndScanoutHaveIndependentFailClosedDomains() {
        var b = board();
        var irq = new InterruptController();
        b.bridge().connect(irq::latch, 65536, 32);
        var slot = new ExpansionWindow(b, irq, 0, Spi.card("mi:adc", Spi.ADC_PWM));
        slot.sample(Map.of(Spi.RX, 0xbeef), false);
        b.write(0x8010, 2, 0x1234);
        map(b, SPI0, 0xa000, 0, 0x8001);
        b.write(SRC, 4, 16);
        b.write(DST, 4, 16);
        b.write(DMA, 4, 0x10002);
        assertEquals(2 + Spi.CLOCKS, b.estimate(GO, 4, WRITE));
        b.write(GO, 4, 1);
        assertEquals(Map.of(Spi.TX, 0x1234), slot.drainOutputs());
        assertNotEquals(0, irq.pending() & (1 << IRQ_DMA));
        b.write(DMA, 4, 0x20002);
        b.write(GO, 4, 1);
        assertEquals(2, b.read(GO, 4));
        assertEquals(0x1234, b.read(0x8010, 2));
        assertNotEquals(0, irq.pending() & (1 << IRQ_IO_FAULT));
        b.write(0xa000, 4, 0x8002);
        b.write(GO, 4, 1);
        assertEquals(0xbeef, b.read(0x8010, 2));
        map(b, DISPLAY, 0xa010, 0, 0x8001);
        byte[] pixels = new byte[2];
        b.write(FRAME, 4, 16);
        assertTrue(b.bridge().scanout(pixels));
        assertArrayEquals(new byte[]{(byte) 0xef, (byte) 0xbe}, pixels);
        b.write(FRAME, 4, 0x8000);
        assertFalse(b.bridge().scanout(pixels));
        assertArrayEquals(new byte[2], pixels);
        assertEquals(DISPLAY, b.read(FAULT_INFO, 4) >>> 16);
    }

    @Test
    void repairedPageFaultRetriesActualCodeAndSamePcCanBeReprogrammed() {
        var cpu = load(R3, "LDR R0, [R1]\nHLT\nSTR R2, [R3]\nIRET");
        var b = cpu.bus();
        b.write(4 * 4, 4, cpu.pc() + 8);
        b.write(0x9000, 4, 0x77);
        map(b, CPU, 0x8000, 0x200000, 0);
        cpu.setRegister(1, 0x200000);
        cpu.setRegister(2, 0x9001);
        cpu.setRegister(3, 0x8000);
        cpu.run(100);
        assertEquals(Processor.Status.HALTED, cpu.status(), () -> String.valueOf(cpu.fault()));
        assertEquals(0x77, cpu.register(0));
        assertEquals(0x200000, b.read(FAULT_ADDR, 4));
        assertEquals(RIGHTS, b.read(FAULT_INFO, 4) & 255);
        for (var target : List.of(C3, R3)) {
            var m = load(target, target == C3 ? "MOV EAX, 1\nHLT" : "MOV R0, #1\nHLT");
            var other = load(target, target == C3 ? "MOV EAX, 2\nHLT" : "MOV R0, #2\nHLT");
            int entry = m.pc();
            m.run(100);
            assertEquals(1, m.register(0));
            map(m.bus(), CPU, 0xa000, entry, 0x8007);
            for (int i = 0; i < other.boot().firmware().text(target.isa()).size(); i++)
                m.bus().write(entry + i, 1, other.bus().read(entry + i, 1));
            m.startAt(entry);
            m.run(100);
            assertEquals(2, m.register(0));
            m.bus().write(0xa000, 4, 0x1005);
            m.startAt(entry);
            m.run(100);
            assertEquals(1, m.register(0));
        }
    }

    @Test
    void lazyBankIsPrivateForEveryWritePathAndSurvivesRecycling() {
        var spare = board();
        int address = EXT_RAM.base;
        for (int path = 0; path < 5; path++) {
            var b = board();
            var blank = b.save();
            int value = 53 + path;
            assertEquals(0, b.read(address, 1));
            switch (path) {
                case 0 -> {
                    map(b, CPU, 0x8000, 0xa000, (LINEAR + LOW_RAM.size()) | 3);
                    b.write(0xa000, 1, value);
                }
                case 1 -> b.supply(address, 1, value);
                case 2 -> b.initialize(address, new byte[]{(byte) value});
                case 3 -> b.deviceWrite(COPY, address, new byte[]{(byte) value});
                case 4 -> {
                    var firmware = MemoryBus.service(R3, b.layout());
                    firmware.mapSram(USER_ROM.base, b, address, 4);
                    firmware.write(USER_ROM.base, 1, value);
                }
            }
            spare.copyBanksFrom(b);
            assertEquals(value, spare.read(address, 1));
            spare.write(address, 1, value + 1);
            assertEquals(value, b.read(address, 1));
            b.restore(blank);
            assertEquals(0, b.read(address, 1));
            assertEquals(value + 1, spare.read(address, 1));
            spare.copyBanksFrom(board());
            assertEquals(0, spare.read(address, 1));
        }
    }

    @Test
    void sparseAndDenseRecordsClearHolesAndRejectBadBlockIdsAtomically() {
        var machine = computer(64 << 20);
        var b = machine.bios().cpu().bus();
        var empty = machine.save();
        int marker = 0x6dea23b5;
        b.write(EXT_RAM.base, 4, marker);
        b.write(EXT_RAM.end - 1, 1, 88);
        var sparse = machine.save();
        assertEquals(2 * (MemoryBus.SAVE_BLOCK + 2), sparse.length - empty.length);
        byte[] fill = new byte[EXT_RAM.size()];
        Arrays.fill(fill, (byte) 17);
        b.initialize(EXT_RAM.base, fill);
        var dense = machine.save();
        assertEquals(EXT_RAM.size(), dense.length - empty.length);
        machine.restore(sparse);
        assertEquals(marker, b.read(EXT_RAM.base, 4));
        assertEquals(0, b.read(EXT_RAM.base + 3000, 1));
        assertEquals(88, b.read(EXT_RAM.end - 1, 1));
        machine.restore(empty);
        assertEquals(0, b.read(EXT_RAM.end - 1, 1));
        machine.restore(dense);
        assertArrayEquals(fill, b.snapshot(EXT_RAM.base, fill.length));

        var bad = ByteBuffer.wrap(Arrays.copyOf(sparse, sparse.length - 4)).order(ByteOrder.LITTLE_ENDIAN);
        int offset = 0;
        while (bad.getInt(offset) != marker) offset++;
        int second = offset + MemoryBus.SAVE_BLOCK;
        for (int id : new int[]{0, EXT_RAM.size() / MemoryBus.SAVE_BLOCK, 65535}) {
            bad.putShort(second, (short) id);
            assertThrows(IllegalArgumentException.class, () -> machine.restore(Binary.checked(bad.array())));
            assertArrayEquals(dense, machine.save());
        }
    }

    private static PlcMachine computer(int chip) {
        return computer(chip, CpuProfiles.defaults());
    }

    private static PlcMachine computer(int chip, CpuProfiles profiles) {
        var image = Linker.link(List.of(Assembler.assemble(R3, "test",
                ".global main\nmain:\nLDR R0, [R1]\nSTR R0, [R1]\nHLT"))).image();
        var hw = new Hardware(R3, 16384, List.of(chip, chip, chip, chip), List.of());
        var machine = new PlcMachine(Bios.post(hw, image).machine(), profiles, false);
        machine.bios().cpu().setRegister(1, 0x8000);
        return machine;
    }

    @Test
    void firstWorkerReusesPostButKeepsPrivateRamAndReadOnlyChips() {
        var profiles = CpuProfiles.defaults();
        var base = computer(64 << 20, profiles);
        var host = base.bios().cpu().bus();
        host.mount(LIB, new byte[] {9, 8, 7, 6});
        map(host, CPU, 0xa000, 0x400000, MAIN | 3, LIB | 3, LAST | 3);
        host.write(0x402000, 4, 137);
        var copy = base.detached(null, profiles);
        assertNotSame(base.segments(), base.detached(null, profiles.replace(CpuProfiles.defaults().models())).segments());
        var worker = copy.bios().cpu().bus();
        assertSame(base.bios().cpu().boot().firmware(), copy.bios().cpu().boot().firmware());
        assertSame(base.layout(), copy.layout());
        assertSame(base.segments(), copy.segments());
        assertEquals(base.identity(), copy.identity());
        assertNotSame(host, worker);
        assertEquals(host.read(0x400000, 4), worker.read(0x400000, 4));
        assertEquals(0x06070809, worker.read(0x401000, 4));
        assertEquals(137, worker.read(0x402000, 4));
        worker.write(0x402000, 4, 1);
        assertEquals(137, host.read(0x402000, 4));
        assertThrows(MemoryBus.Fault.class, () -> worker.write(0x400000, 4, -1));
        assertThrows(MemoryBus.Fault.class, () -> worker.write(0x401000, 4, -1));
        assertEquals(0x06070809, host.read(0x401000, 4));
    }

    @Test
    void identicalProgramPaysRealMemoryWaitsAtSixteenMHz() {
        long previous = Long.MAX_VALUE;
        for (int chip : new int[]{16384, 1 << 20, 8 << 20, 64 << 20}) {
            var machine = computer(chip);
            var b = machine.bios().cpu().bus();
            b.write(CPU_HZ, 4, 20_000_000);
            assertEquals(MAX_HZ, b.read(CPU_HZ, 4));
            assertEquals(800_000, b.bridge().budget(100, 1));
            assertEquals(3_200_000, b.bridge().budget(100, 4));
            var report = machine.scan(4, Map.of(), CpuProfiles.defaults());
            assertTrue(report.success(), () -> String.valueOf(report.fault()));
            assertEquals(800_000 * machine.layout().scanTicks(), report.budget());
            assertTrue(report.cycles() < previous);
            previous = report.cycles();
        }
    }

    @Test
    void boardStateAndSparseRamSurviveSavesWithLegacyImportAndBadPageRejection() {
        var machine = computer(64 << 20);
        var b = machine.bios().cpu().bus();
        map(b, CPU, 0xa000, 0x400000, LAST | 3);
        b.write(CPU_HZ, 4, MAX_HZ);
        b.write(0x400fff, 1, 99);
        var bytes = machine.save();
        assertTrue(bytes.length < 16 << 10, "One high page should not serialize empty physical RAM");
        var copy = computer(64 << 20);
        copy.restore(bytes);
        var restored = copy.bios().cpu().bus();
        assertEquals(99, restored.read(0x400fff, 1));
        assertEquals(MAX_HZ, restored.bridge().clock());
        assertArrayEquals(bytes, copy.save());
        var extension = ByteBuffer.allocate(b.extensionSize()).order(ByteOrder.LITTLE_ENDIAN);
        b.writeExtension(extension);
        int offset = -1;
        for (int i = 0; i <= bytes.length - extension.capacity(); i++) {
            if (Arrays.equals(bytes, i, i + extension.capacity(), extension.array(), 0, extension.capacity())) {
                offset = i;
                break;
            }
        }
        assertTrue(offset > 0);
        var bad = Arrays.copyOf(bytes, bytes.length - 4);
        ByteBuffer.wrap(bad).order(ByteOrder.LITTLE_ENDIAN).putInt(offset + b.bridge().bytes() + 4, 65536);
        assertThrows(IllegalArgumentException.class, () -> copy.restore(Binary.checked(bad)));
        assertArrayEquals(bytes, copy.save());
        // Reconstruct actual dense v2 and v1 banks. Relabelling a sparse
        // record as an older version must never be accepted.
        byte[] wrong = Arrays.copyOf(bytes, bytes.length - 4);
        wrong[4] = 2;
        assertThrows(IllegalArgumentException.class, () -> copy.restore(Binary.checked(wrong)));
        assertArrayEquals(bytes, copy.save());
        var banks = List.of(IVT, LOW_RAM, EXT_RAM, NVRAM, IO_IN, IO_OUT);
        var state = b.save();
        int header = offset;
        for (var bank : banks) header -= 4 + Math.min(state.bank(bank).length, b.sparseBank(bank, null));
        var dense = ByteBuffer.allocate(1 << 20).order(ByteOrder.LITTLE_ENDIAN);
        dense.put(bytes, 0, header);
        for (var bank : banks) {
            var data = state.bank(bank);
            dense.putInt(data.length).put(data);
        }
        int end = dense.position();
        dense.put(bytes, offset, bytes.length - offset - 4).putShort(4, (short) 2);
        copy.restore(Binary.checked(Arrays.copyOf(dense.array(), dense.position())));
        assertArrayEquals(bytes, copy.save());
        dense.position(end);
        int tail = offset + extension.capacity();
        dense.put(bytes, tail, bytes.length - tail - 4).putShort(4, (short) 1);
        copy.restore(Binary.checked(Arrays.copyOf(dense.array(), dense.position())));
        assertEquals(0, restored.bridge().clock());
        assertFalse(restored.bridge().paged());
        map(restored, CPU, 0xa000, 0x400000, LAST | 3);
        assertEquals(0, restored.read(0x400fff, 1));
    }
}
