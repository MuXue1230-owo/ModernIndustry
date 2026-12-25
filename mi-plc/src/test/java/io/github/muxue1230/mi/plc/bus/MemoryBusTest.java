package io.github.muxue1230.mi.plc.bus;

import io.github.muxue1230.mi.plc.Target;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.muxue1230.mi.plc.Target.Isa.*;
import static io.github.muxue1230.mi.plc.bus.MemoryBus.Access.*;
import static io.github.muxue1230.mi.plc.bus.Region.*;
import static org.junit.jupiter.api.Assertions.*;

class MemoryBusTest {
    private static MemoryBus bus(Target.Isa isa, int bits) {
        return new MemoryBus(new Target(isa, bits, false), new MemoryLayout(32768, 1024));
    }

    @Test
    void compiledRamRejectsMissesBeforeAnyReadWriteOrCharge() {
        var memory = bus(CISC, 32);
        memory.beginInstruction(1234);
        int last = LOW_RAM.end - 4;
        memory.supply(last, 4, -1);
        assertEquals(0xffff_ffffL, memory.tryReadRam(last, 4));
        for (int width : new int[]{1, 2, 4}) {
            int address = LOW_RAM.end - width;
            assertTrue(memory.tryWriteRam(address, width, -1));
            assertEquals((1L << (width * 8)) - 1, memory.tryReadRam(address, width));
        }
        for (int width : new int[]{-1, 0, 3, 5, 8, Integer.MAX_VALUE}) {
            assertFalse(memory.tryWriteRam(last, width, 0));
            assertEquals(-1L, memory.tryReadRam(last, width));
        }
        for (int address : new int[]{Integer.MIN_VALUE, -1, LOW_RAM.base - 4, LOW_RAM.base + 1,
                last + 1, LOW_RAM.end, SYS.base, Integer.MAX_VALUE}) {
            assertFalse(memory.tryWriteRam(address, 4, 0));
            assertEquals(-1L, memory.tryReadRam(address, 4));
        }
        memory.setAddressLimit(last + 2);
        assertFalse(memory.tryWriteRam(last, 4, 0));
        assertEquals(-1L, memory.tryReadRam(last, 4));
        assertEquals(65535, memory.tryReadRam(last, 2));
        memory.setAddressLimit(0xffffff);
        memory.observe((pc, op, a, w, v) -> fail("Guard miss contacted a watchpoint"));
        assertFalse(memory.tryWriteRam(last, 4, 0));
        assertEquals(-1L, memory.tryReadRam(last, 4));
        memory.observe(null);
        assertEquals(-1, memory.inspect(last, 4));
        assertEquals(0, memory.transferCycles());
        assertEquals(0, memory.waitCycles());
        var service = MemoryBus.service(memory.target(), memory.layout());
        assertFalse(service.tryWriteRam(last, 4, 0));
        assertEquals(-1L, service.tryReadRam(last, 4));
    }

    @Test
    void alternatingExecutableBanksStillEnforceWidthAccessAndTheLiveLimit() {
        var mem = bus(CISC, 32);
        mem.mapRom(USER_ROM.base, new byte[]{1, 2, 3, 4}, true);
        mem.mapRom(USER_ROM.base + 4, new byte[]{5, 6, 7, 8}, false);
        for (int i = 0; i < 2; i++) {
            assertEquals(1, mem.fetchByte(USER_ROM.base, 0));
            assertEquals(0, mem.fetchByte(BIOS.base, 0));
            assertThrows(MemoryBus.Fault.class, () -> mem.fetchByte(USER_ROM.base, 4));
            assertEquals(5, mem.fetchByte(USER_ROM.base + 4, 0));
            assertThrows(MemoryBus.Fault.class, () -> mem.write(USER_ROM.base, 1, 9));
            assertEquals(4, mem.fetchByte(USER_ROM.base, 3));
            mem.setAddressLimit(USER_ROM.base + 2);
            assertThrows(MemoryBus.Fault.class, () -> mem.fetchByte(USER_ROM.base, 3));
            mem.setAddressLimit(0xffffff);
        }
    }

    @Test
    void everyEndpointMatchesThePhysicalMap() {
        int[] starts = {0, 0x40, 0x800, 0x1000, 0x8000, 0xc000, 0xe000, 0xe800, 0xf000, 0xf100, 0xf200,
                0xf240, 0xf280, 0xf2c0, 0xf300, 0xf400, 0xf800, 0xfc00, 0x10000, 0xb0000, 0x100000, 0x1000000};
        var regions = Region.values();
        assertEquals(starts.length - 1, regions.length);
        var full = new MemoryLayout(656 * 1024, 8192);
        var memory = new MemoryBus(new Target(RISC, 8, false), full);
        memory.mapRom(USER_ROM.base, new byte[USER_ROM.size()], true);
        memory.mapRom(EXT_ROM.base, new byte[EXT_ROM.size()], false);
        for (int i = 0; i < regions.length; i++) {
            Region region = regions[i];
            int first = starts[i], last = starts[i + 1] - 1;
            assertEquals(region, Region.at(first));
            assertEquals(region, Region.at(last));
            assertTrue(region.contains(first, last - first + 1));
            assertFalse(region.contains(last, 2));
            for (int address : new int[]{first, last}) {
                switch (region) {
                    case IVT, LOW_RAM, EXT_RAM, NVRAM, IO_IN, IO_OUT -> {
                        memory.write(address, 1, 129);
                        assertEquals(129, memory.read(address, 1));
                    }
                    case BIOS, MASK_ROM, USER_ROM, EXT_ROM -> {
                        assertEquals(0, memory.read(address, 1));
                        assertThrows(MemoryBus.Fault.class, () -> memory.write(address, 1, 0));
                    }
                    default -> {
                        assertThrows(MemoryBus.Fault.class, () -> memory.read(address, 1));
                        assertThrows(MemoryBus.Fault.class, () -> memory.write(address, 1, 0));
                    }
                }
            }
            assertThrows(MemoryBus.Fault.class, () -> memory.read(last, 2));
            assertThrows(MemoryBus.Fault.class, () -> memory.write(last, 2, 1));
        }
        assertThrows(IllegalArgumentException.class, () -> new MemoryLayout(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new MemoryLayout(MemoryLayout.MAX_RAM + 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new MemoryLayout(16384, 8193));
    }

    @Test
    void littleEndianAndFaultAtomicityIncludeTheStartingPcAndUntruncatedAddress() {
        var memory = bus(RISC, 16);
        memory.beginInstruction(0x1004);
        memory.write(0x8001, 4, 0xfedcba98);
        assertEquals(3, memory.transferCycles());
        assertEquals(0x98, memory.read(0x8001, 1));
        assertEquals(0xdcba, memory.read(0x8002, 2));
        assertEquals(0xfedcba98, memory.read(0x8001, 4));
        assertEquals(8, memory.transferCycles());
        memory.write(0xbfff, 1, 23);
        memory.write(0xc000, 1, 45);
        memory.beginInstruction(0x1008);
        for (long address : new long[]{0xbfff, 0xc3ff, 0x13fff, 0xffffff, -1, 0x1_0000_8000L, Long.MAX_VALUE}) {
            var fault = assertThrows(MemoryBus.Fault.class, () -> memory.write(address, 2, -1));
            assertEquals(0x1008, fault.pc);
            assertEquals(address, fault.address);
            assertEquals(WRITE, fault.access);
        }
        assertThrows(MemoryBus.Fault.class, () -> memory.read(0x8000, 3));
        assertEquals(0, memory.transferCycles());
        assertEquals(23, memory.read(0xbfff, 1));
        assertEquals(45, memory.read(0xc000, 1));
        assertThrows(MemoryBus.Fault.class, () -> memory.checkBlock(0x8000, Integer.MAX_VALUE, READ));
        var minimal = new MemoryBus(new Target(RISC, 8, false), new MemoryLayout(16384, 0));
        assertThrows(MemoryBus.Fault.class, () -> minimal.read(0xc000, 1));
        assertThrows(MemoryBus.Fault.class, () -> minimal.read(0x10000, 1));
    }

    @Test
    void installedMemoryIsExecutableButPhysicalHolesAndUnalignedWordsFault() {
        var memory = bus(RISC, 8);
        byte[] code = {1, 2, 3, 4};
        memory.mapRom(0x1000, code, true);
        memory.mapRom(0x1004, code, false);
        memory.mapRom(0xb0000, code, true);
        code[0] = 0;
        assertEquals(0x04030201, memory.fetchWord(0x1000));
        assertEquals(0x04030201, memory.fetchWord(0xb0000));
        assertEquals(0, memory.fetchWord(0x40));
        assertEquals(0, memory.fetchWord(0x800));
        assertEquals(0, memory.transferCycles());
        assertEquals(0x04030201, memory.read(0x1004, 4));
        assertEquals(0x04030201, memory.fetchWord(0x1004));
        for (int address : new int[]{0, 0x8000, 0xc000, 0xe800}) assertEquals(0, memory.fetchWord(address));
        for (int address : new int[]{0x1001, 0x1008}) {
            assertThrows(MemoryBus.Fault.class, () -> memory.fetchWord(address));
        }
        assertThrows(MemoryBus.Fault.class, () -> memory.fetchByte(0x1002, 2));
        assertThrows(MemoryBus.Fault.class, () -> memory.read(0x1008, 1));
        assertThrows(MemoryBus.Fault.class, () -> memory.read(0x1002, 4));
        assertThrows(IllegalArgumentException.class, () -> memory.mapRom(0x1001, code, true));
        assertThrows(IllegalArgumentException.class, () -> memory.initialize(0x1000, code));
    }

    @Test
    void mmioHasExactWidthsNoPartialSideEffectsAndExplicitWaits() {
        var memory = bus(CISC, 8);
        var counter = new AtomicInteger();
        memory.register(0xf240, 4, 3, counter::incrementAndGet, counter::set);
        memory.register(0xf2c0, 1, 0, () -> -1, null);
        assertThrows(IllegalArgumentException.class, () -> memory.register(0xf242, 2, 2, counter::get, null));
        assertThrows(IllegalArgumentException.class, () -> memory.register(0xf300, 4, 0, counter::get, null));
        assertThrows(IllegalArgumentException.class, () -> memory.register(0xf200, 4, 0, counter::get, null));
        assertThrows(MemoryBus.Fault.class, () -> memory.read(0xf240, 1));
        assertThrows(MemoryBus.Fault.class, () -> memory.write(0xf242, 4, 23));
        assertThrows(MemoryBus.Fault.class, () -> memory.write(0xf2c0, 1, 23));
        assertThrows(MemoryBus.Fault.class, () -> memory.checkBlock(0xf240, 4, READ));
        assertEquals(0, counter.get());
        assertEquals(0, memory.transferCycles());
        assertEquals(0, memory.waitCycles());
        memory.write(0xf240, 4, 0x76543210);
        assertEquals(0x76543211, memory.read(0xf240, 4));
        assertEquals(8, memory.transferCycles());
        assertEquals(6, memory.waitCycles());
        assertEquals(255, memory.read(0xf2c0, 1));
    }

    @Test
    void ciscLowModesAndCrLimitCheckTheLastByte() {
        for (int width : new int[]{8, 16}) {
            var low = bus(CISC, width);
            assertThrows(MemoryBus.Fault.class, () -> low.write(0x10000, 1, 255));
            assertThrows(IllegalArgumentException.class, () -> low.mapRom(0xb0000, new byte[]{1}, true));
        }
        var high = bus(CISC, 32);
        high.setAddressLimit(0x10003);
        high.write(0x10000, 4, -1);
        assertThrows(MemoryBus.Fault.class, () -> high.write(0x10001, 4, 0));
        assertEquals(-1, high.read(0x10000, 4));
    }

    @Test
    void ordinaryLowRamUsesTheSameCostsBoundariesAndWatchpointsAsExtendedRam() {
        for (int bits : new int[]{8, 16, 32}) {
            var board = bus(RISC, bits);
            var seen = new AtomicInteger();
            board.observe((pc, access, address, width, value) -> {
                assertEquals(0x1234, pc);
                assertEquals(0x89abcdef & (-1 >>> (32 - 8 * width)), value);
                seen.incrementAndGet();
            });
            for (int width : new int[]{1, 2, 4}) for (int offset = 0; offset < width; offset++) {
                int beats = Math.ceilDiv(width, bits / 8) + (offset == 0 ? 0 : 1);
                for (var region : new Region[]{LOW_RAM, EXT_RAM}) {
                    int address = region.base + offset;
                    board.beginInstruction(0x1234);
                    assertEquals(beats, board.estimate(address, width, WRITE));
                    board.write(address, width, 0x89abcdef);
                    assertEquals(beats, board.estimate(address, width, READ));
                    assertEquals(0x89abcdef & (-1 >>> (32 - 8 * width)), board.read(address, width));
                    assertEquals(2L * beats, board.transferCycles());
                    assertEquals(0, board.waitCycles());
                }
            }
            assertThrows(MemoryBus.Fault.class, () -> board.write(LOW_RAM.end - 3, 4, 1));
            assertThrows(MemoryBus.Fault.class, () -> board.estimate(LOW_RAM.end - 1, 2, READ));
            assertEquals(board.inspect(LOW_RAM.base, 4), board.fetchWord(LOW_RAM.base));
            assertEquals(28, seen.get());
        }
        var limited = bus(CISC, 32);
        limited.write(LOW_RAM.base, 4, 42);
        limited.setAddressLimit(LOW_RAM.base + 2);
        assertThrows(MemoryBus.Fault.class, () -> limited.write(LOW_RAM.base, 4, 0));
        assertThrows(MemoryBus.Fault.class, () -> limited.read(LOW_RAM.base, 4));
        assertThrows(MemoryBus.Fault.class, () -> limited.estimate(LOW_RAM.base, 4, WRITE));
        assertEquals(42, limited.read(LOW_RAM.base, 2));
    }

    @Test
    void repeatedHitsStillCheckWidthsPermissionsAndFirmwareWindowChanges() {
        var board = bus(RISC, 32);
        var window = MemoryBus.service(board.target(), board.layout());
        board.write(0x8000, 4, 17);
        board.write(0x8010, 4, 32);
        window.mapSram(0x4000, board, 0x8000, 4);
        assertEquals(17, window.read(0x4000, 4));
        assertThrows(MemoryBus.Fault.class, () -> window.read(0x4001, 4));
        assertThrows(MemoryBus.Fault.class, () -> window.fetchWord(0x4000));
        window.mapSram(0x4000, board, 0x8010, 4);
        assertEquals(32, window.read(0x4000, 4));
        window.write(0x4000, 4, 55);
        assertEquals(55, board.read(0x8010, 4));
        assertEquals(17, board.read(0x8000, 4));
        window.unmapSram(0x4000);
        assertThrows(MemoryBus.Fault.class, () -> window.inspect(0x4000, 4));
        window.mapRom(0x4000, new byte[8], true);
        assertEquals(0, window.fetchWord(0x4000));
        assertEquals(0, window.read(0x4000, 4));
        assertThrows(MemoryBus.Fault.class, () -> window.write(0x4000, 4, 3));
        assertThrows(MemoryBus.Fault.class, () -> window.estimate(0x4000, 4, WRITE));
        assertThrows(MemoryBus.Fault.class, () -> window.fetchWord(0x4008));
    }

    @Test
    void savedBankCopiesMatchIsolatedSnapshotsEvenOutsideTheActiveAddressLimit() {
        var main = bus(CISC, 32);
        var banks = new Region[]{IVT, LOW_RAM, EXT_RAM, NVRAM, IO_IN, IO_OUT};
        for (var bank : banks) main.initialize(bank.base, new byte[]{(byte) (bank.ordinal() + 1)});
        main.setCiscBits(16);
        var reference = main.save();
        main.observe((pc, access, address, width, value) -> fail("Physical save charged a guest access"));
        for (var bank : banks) {
            byte[] expected = reference.bank(bank);
            var record = ByteBuffer.allocate(expected.length + 4).putInt(expected.length);
            main.copySavedBank(bank, record);
            main.initialize(bank.base, new byte[]{99});
            assertEquals(0, record.remaining());
            record.flip();
            assertEquals(expected.length, record.getInt());
            assertEquals(ByteBuffer.wrap(expected), record);
        }
        var empty = new MemoryBus(main.configured(), new MemoryLayout(16384, 0));
        var out = ByteBuffer.allocate(0);
        empty.copySavedBank(EXT_RAM, out);
        empty.copySavedBank(NVRAM, out);
        assertThrows(IllegalArgumentException.class, () -> main.copySavedBank(MASK_ROM, out));
        assertThrows(IllegalArgumentException.class, () -> main.copySavedBank(SYS, out));
        var service = MemoryBus.service(main.configured(), main.layout());
        assertThrows(IllegalStateException.class, () -> service.copySavedBank(LOW_RAM, out));
    }

    @Test
    void workerCopiesOnlyMutableBanksAndKeepsItsOwnAccessHooks() {
        var main = bus(CISC, 32);
        var worker = bus(CISC, 32);
        int[] words = {0x04, 0x8000, 0x10000, 0xc000, 0xe000, 0xe800};
        main.mapRom(0x1000, new byte[]{1, 2, 3, 4}, true);
        worker.mapRom(0x1000, new byte[]{4, 3, 2, 1}, true);
        for (int address : words) main.initialize(address, new byte[]{53});
        var checkpoint = main.save();
        var calls = new AtomicInteger();
        worker.observe((pc, access, address, width, value) -> calls.incrementAndGet());
        worker.copyBanksFrom(main);
        assertEquals(0, calls.get());
        for (int address : words) {
            assertEquals(53, worker.read(address, 1));
            worker.initialize(address, new byte[]{88});
            assertEquals(53, main.read(address, 1));
            main.initialize(address, new byte[]{99});
            assertEquals(88, worker.inspect(address, 1));
        }
        assertEquals(words.length, calls.get());
        assertEquals(0x01020304, worker.fetchWord(0x1000));
        worker.restore(checkpoint);
        for (int address : words) assertEquals(53, worker.inspect(address, 1));
        main.setCiscBits(16);
        worker.copyBanksFrom(main);
        assertEquals(16, worker.target().bits());
        assertThrows(MemoryBus.Fault.class, () -> worker.read(0x10000, 1));
        assertThrows(IllegalArgumentException.class, () -> worker.copyBanksFrom(worker));
        assertThrows(IllegalArgumentException.class, () -> worker.copyBanksFrom(bus(RISC, 32)));
        assertThrows(IllegalArgumentException.class, () -> worker.copyBanksFrom(MemoryBus.service(main.configured(), main.layout())));
    }
}
