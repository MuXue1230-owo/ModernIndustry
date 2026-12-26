package io.github.muxue1230.mi.plc.bus;

import io.github.muxue1230.mi.plc.peripheral.Spi;
import io.github.muxue1230.mi.plc.profile.CpuModel;

import java.nio.ByteBuffer;
import java.util.function.IntConsumer;

import static io.github.muxue1230.mi.plc.bus.MemoryBus.Access.*;
import static io.github.muxue1230.mi.plc.bus.PagedRam.PAGE;

/**
 * Board registers at F300. All addresses on the device side are physical
 * unless the owner explicitly programs a domain. No software runs here.
 */
public final class BoardBridge {
    public static final int CPU = 0, COPY = 1, DISPLAY = 2, SPI0 = 3, SPI1 = 4;
    public static final int MMU = 0xf300, STRIDE = 16;
    public static final int READABLE = 1, WRITABLE = 2, EXECUTABLE = 4;
    public static final int FAULT_ADDR = 0xf350, FAULT_INFO = 0xf354, EPC = 0xf358, SERVICE = 0xf35c;
    public static final int SRC = 0xf360, DST = 0xf364, DMA = 0xf368, GO = 0xf36c;
    public static final int VIDEO = 0xf370, FRAME = 0xf374;
    public static final int CPU_HZ = 0xf380, CPU_MAX = 0xf384, RAM_HZ = 0xf388, RAM_SIZE = 0xf38c;
    public static final int CONTROL = 0xf390, PANEL_PINS = 0xf394, CPU_RATED = 0xf398;
    public static final int RESIDENT = 1, KEEP_BOARD = 2, KEEP_CLOCK = 4;
    public static final int MEDIA_LENGTH = 0xf3a0;
    public static final int MAIN = 0x0100_0000, LIB = 0x0104_0000, BOOT = 0x0108_0000, RESCUE = 0x010c_0000;
    public static final int CHIP_SIZE = 1 << 18;
    public static final int MAX_HZ = 16_000_000;
    public static final int IRQ_DMA = 12, IRQ_IO_FAULT = 13;
    public static final int RANGE = 1, TABLE = 2, RIGHTS = 3, UNMAPPED = 4;
    private static final int COUNT = (CONTROL - MMU) / 4 + 1;
    private final int[] state = new int[COUNT];
    private final MemoryBus bus;
    private int panelPins;
    // An immutable event shared only at the worker boundary. Identity distinguishes
    // consecutive failed frames even if both attempted exactly the same address.
    private record DisplayFault(int address, int reason) {}
    private DisplayFault lastDisplayFault;
    private int maxHz, ratedHz;
    private int ramHz = 1_000_000, waitStates;
    private IntConsumer irq = ignored -> {};

    BoardBridge(MemoryBus bus) {
        this.bus = bus;
        maxHz = maximum(bus.configured().bits());
        ratedHz = CpuModel.ratedHz(bus.configured().isa(), bus.configured().bits());
        if (bus.serviceWindow()) return;
        for (int master = CPU; master <= SPI1; master++) {
            int base = MMU + master * STRIDE;
            latch(base);
            latch(base + 4);
            latch(base + 8);
        }
        latch(FAULT_ADDR);
        latch(FAULT_INFO);
        latch(EPC);
        latch(SERVICE);
        latch(SRC);
        latch(DST);
        latch(DMA);
        bus.register(GO, 4, 0, () -> get(GO), v -> start());
        latch(VIDEO);
        latch(FRAME);
        bus.register(CPU_HZ, 4, 0, this::clock, this::programClock);
        bus.register(CPU_MAX, 4, 0, () -> maxHz, null);
        bus.register(RAM_HZ, 4, 0, () -> ramHz, null);
        bus.register(RAM_SIZE, 4, 0, () -> bus.layout().ramBytes(), null);
        latch(CONTROL);
        bus.register(PANEL_PINS, 4, 0, () -> panelPins, null);
        bus.register(CPU_RATED, 4, 0, () -> ratedHz, null);
        for (int i = 0; i < 4; i++) {
            int bar = MAIN + i * CHIP_SIZE;
            bus.register(MEDIA_LENGTH + i * 4, 4, 0, () -> bus.mediaLength(bar), null);
        }
    }

    public static int maximum(int bits) {
        return switch (bits) { case 8 -> 1_000_000; case 16 -> 4_000_000; default -> MAX_HZ; };
    }

    public void connect(IntConsumer irq, int slowestChip, int processorBits) {
        maxHz = maximum(processorBits);
        ratedHz = CpuModel.ratedHz(bus.configured().isa(), processorBits);
        this.irq = irq;
        ramHz = memoryHz(slowestChip);
        updateTiming();
    }

    public static int memoryHz(int bytes) {
        return bytes >= (64 << 20) ? 16_000_000 : bytes >= (8 << 20) ? 8_000_000
                : bytes >= (1 << 20) ? 4_000_000 : 1_000_000;
    }

    private void latch(int address) {
        bus.register(address, 4, 0, () -> get(address), v -> set(address, v));
    }

    private int get(int a) { return state[(a - MMU) >>> 2]; }
    private void set(int a, int value) { state[(a - MMU) >>> 2] = value; }
    // CISC II represents a 32-bit C store as two halfwords. A single board
    // latch stages the low half. Only the upper store strobes the device.
    void stage(int low) { set(0xf37c, low & 0xffff); }
    int staged() { return get(0xf37c) & 0xffff; }

    public int clock() { return get(CPU_HZ); }
    public int ramClock() { return ramHz; }
    public int video() { return get(VIDEO) & 3; }
    public int frame() { return get(FRAME); }
    public int control() { return get(CONTROL); }
    public int epc() { return get(EPC); }
    public void epc(int pc) { set(EPC, pc); }
    public void service(int number) { set(SERVICE, number); }
    public boolean paged() { return get(MMU + 8) != 0; }
    public int waits() { return waitStates; }

    /** Same oscillator input for a register write and a latched warm-start clock. */
    public void programClock(int value) {
        set(CPU_HZ, Math.clamp(value, 0, maxHz));
        updateTiming();
    }

    private void updateTiming() {
        waitStates = clock() <= ramHz ? 0 : (clock() - 1) / ramHz;
    }

    /** A checked CPU range outside the virtual aperture is always direct.
     * Even an unrelated range must fault if the aperture itself is malformed.
     * Never inspect PTEs speculatively: the running guest can change them. */
    public boolean direct(int address, int bytes) {
        int count = get(MMU + 8);
        if (count == 0) return true;
        int first = get(MMU + 4);
        if (count < 0 || count > 65536 || (first & (PAGE - 1)) != 0) return false;
        int page = first >>> 12;
        return ((address + bytes - 1) >>> 12) < page || (address >>> 12) >= page + count;
    }

    /** Zero retains the installed profile's scan budget, including older data packs. */
    public int budget(int profile, int ticks) {
        return clock() == 0 ? profile : Math.max(1, (int) ((long) clock() * ticks / 20));
    }

    int[] snapshot() { return state.clone(); }
    void restore(int[] data) {
        System.arraycopy(data, 0, state, 0, COUNT);
        if (clock() < 0 || clock() > maxHz) throw new IllegalArgumentException("Invalid oscillator");
        updateTiming();
    }
    /** Physical inputs are sampled, never persisted as guest control latches. */
    public void panel(boolean connected, boolean debug) {
        panelPins = (connected ? 1 : 0) | (debug ? 2 : 0);
    }

    void copyFrom(BoardBridge other) {
        restore(other.state);
        panelPins = other.panelPins;
        lastDisplayFault = other.lastDisplayFault;
    }

    /** Panel DMA samples the committed board while its private worker runs.
     * After joining, deliver only events newer than the worker's input snapshot.
     * An IRQ acknowledged by the guest without a new bad frame stays cleared. */
    public void mergeScanout(BoardBridge committed) {
        var event = committed.lastDisplayFault;
        if (event != null && event != lastDisplayFault) {
            lastDisplayFault = event;
            fault(DISPLAY, event.address, READ, event.reason);
        }
    }

    int bytes() { return COUNT * Integer.BYTES; }
    void save(ByteBuffer buffer) { for (int value : state) buffer.putInt(value); }
    void restore(ByteBuffer buffer) {
        int[] data = new int[COUNT];
        for (int i = 0; i < COUNT; i++) data[i] = buffer.getInt();
        restore(data);
    }

    public void fault(int master, int address, MemoryBus.Access access, int reason) {
        set(FAULT_ADDR, address);
        set(FAULT_INFO, (master << 16) | (accessBit(access) << 8) | reason);
        if (master != CPU) irq.accept(IRQ_IO_FAULT);
    }

    private static int accessBit(MemoryBus.Access access) {
        return switch (access) { case READ -> READABLE; case WRITE -> WRITABLE; case FETCH -> EXECUTABLE; };
    }

    /** Flat PTE array in physical SRAM. A CPU aperture leaves other pages direct.
     * A device with an enabled domain cannot escape it. CPU mappings are latched
     * per block instruction, never persisted between instructions. */
    int translate(int master, int address, MemoryBus.Access access) {
        int base = MMU + STRIDE * master;
        int count = get(base + 8);
        if (count == 0) return bus.layout().physical(address);
        int first = get(base + 4);
        int page = (address >>> 12) - (first >>> 12);
        if ((first & (PAGE - 1)) != 0 || count < 0 || count > 65536)
            return denied(master, address, access, RANGE);
        if (page < 0 || page >= count) {
            if (master == CPU) return address;
            return denied(master, address, access, RANGE);
        }
        int root = get(base);
        long pointer = Integer.toUnsignedLong(root) + page * 4L;
        if ((root & 3) != 0 || pointer > Integer.MAX_VALUE)
            return denied(master, address, access, TABLE);
        int table = bus.layout().physical((int) pointer);
        if (!bus.isSram(table, 4)) return denied(master, address, access, TABLE);
        int pte = bus.rawRead(table, 4);
        if ((pte & accessBit(access)) == 0 || (pte & 0xff8) != 0)
            return denied(master, address, access, RIGHTS);
        return bus.layout().physical((pte & -PAGE) | (address & (PAGE - 1)));
    }

    private int denied(int master, int address, MemoryBus.Access access, int reason) {
        fault(master, address, access, reason);
        throw bus.failure(address, 1, access, reason);
    }

    // Low 16 bits: copy length in bytes. High 16 bits: 0=copy, 1/2=SPI0 TX/RX,
    // 3/4=SPI1 TX/RX. GO is charged before any transfer and reads back 1/2.
    int dmaWait() {
        int mode = get(DMA) >>> 16, n = get(DMA) & 0xffff;
        if (mode == 0) return n <= PAGE ? 2 * Math.ceilDiv(n, bus.target().busBytes()) * (1 + waits()) : 0;
        return mode <= 4 ? 1 + waits() + ((mode & 1) != 0 ? Spi.CLOCKS : 0) : 0;
    }

    private void start() {
        int mode = get(DMA) >>> 16, n = get(DMA) & 0xffff;
        int master = mode == 0 ? COPY : mode <= 2 ? SPI0 : SPI1;
        int source = get(SRC), destination = get(DST);
        try {
            if (mode == 0) {
                if (n == 0 || n > PAGE) denied(master, source, READ, RANGE);
                byte[] data = new byte[n];
                bus.deviceRead(COPY, source, data);
                bus.deviceWrite(COPY, destination, data);
            } else {
                if (mode > 4 || n != 2 || !spi[master - SPI0])
                    denied(master, (mode & 1) == 0 ? destination : source, (mode & 1) == 0 ? WRITE : READ, RANGE);
                int port = master == SPI0 ? Region.EXT_0.base : Region.EXT_1.base;
                if ((mode & 1) != 0) {
                    byte[] data = new byte[2];
                    bus.deviceRead(master, source, data);
                    bus.spiWrite(port + Spi.TX, (data[0] & 255) | ((data[1] & 255) << 8));
                } else {
                    int word = bus.spiRead(port + Spi.RX);
                    bus.deviceWrite(master, destination, new byte[]{(byte) word, (byte) (word >>> 8)});
                }
            }
            set(GO, 1);
            irq.accept(IRQ_DMA);
        } catch (MemoryBus.Fault fault) {
            set(GO, 2);
        }
    }

    private final boolean[] spi = new boolean[2];
    public void wireSpi(int slot) { spi[slot] = true; }

    /** Scanout only reads ordinary board storage. A bad frame must never expose
     * a partial buffer, perform MMIO reads or interrupt the host renderer. */
    public boolean scanout(byte[] frame) {
        try {
            bus.deviceRead(DISPLAY, frame(), frame);
            return true;
        } catch (MemoryBus.Fault fault) {
            lastDisplayFault = new DisplayFault(get(FAULT_ADDR), get(FAULT_INFO) & 255);
            java.util.Arrays.fill(frame, (byte) 0);
            return false;
        }
    }
}
