package io.github.muxue1230.mi.plc.bus;

import io.github.muxue1230.mi.plc.Target;
import org.junit.jupiter.api.Test;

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
                    case LOW_RAM, EXT_RAM, NVRAM, IO_OUT -> {
                        memory.write(address, 1, 129);
                        assertEquals(129, memory.read(address, 1));
                    }
                    case IVT, BIOS, MASK_ROM, USER_ROM, EXT_ROM, IO_IN -> {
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
        assertThrows(IllegalArgumentException.class, () -> new MemoryLayout(1024 * 1024, 0));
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
    void onlyInstalledTextAndSystemFirmwareAreExecutable() {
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
        for (int address : new int[]{0, 0x1001, 0x1004, 0x1008, 0x8000, 0xc000, 0xe800}) {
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
}
