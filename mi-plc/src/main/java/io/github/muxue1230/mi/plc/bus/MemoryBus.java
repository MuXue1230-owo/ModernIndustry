package io.github.muxue1230.mi.plc.bus;

import io.github.muxue1230.mi.plc.Target;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import static io.github.muxue1230.mi.plc.bus.Region.*;

/** 24 位 CPU 窗口，独立物理总线。只分配实际安装的芯片和已映射 ROM 段。访问检查先于计费与副作用。 */
public final class MemoryBus {
    public enum Access { FETCH, READ, WRITE }

    @FunctionalInterface
    public interface Observer {
        void transferred(int pc, Access access, int address, int width, int value);

        /** Observers default to seeing every ordinary RAM transfer. */
        default boolean observesRam() { return true; }
    }

    public static final class Fault extends RuntimeException {
        public final int pc;
        public final long address;
        public final int bytes;
        public final Access access;

        public final int reason;

        private Fault(int pc, long address, int bytes, Access access) {
            this(pc, address, bytes, access, BoardBridge.UNMAPPED);
        }

        private Fault(int pc, long address, int bytes, Access access, int reason) {
            super("FAULT_SEGFAULT pc=" + pc + " address=" + address + " size=" + bytes + " access=" + access);
            this.pc = pc;
            this.address = address;
            this.bytes = bytes;
            this.access = access;
            this.reason = reason;
        }
    }

    // The 640 KiB extension dwarfs a typical control program. Give an untouched
    // full-size bank a read-only zero backing. Keep the Segment itself stable:
    // cached address lookups must see the first store, including a firmware alias.
    private static final byte[] EMPTY_EXT = new byte[EXT_RAM.size()];

    private static final class Segment {
        private byte[] data;
        final boolean writable, executable;
        final int offset, length;

        Segment(byte[] data, boolean writable, boolean executable, int offset, int length) {
            this.data = data;
            this.writable = writable;
            this.executable = executable;
            this.offset = offset;
            this.length = length;
        }

        Segment(byte[] data, boolean writable, boolean executable) {
            this(data, writable, executable, 0, data.length);
        }

        byte[] forWrite() {
            if (data == EMPTY_EXT) data = new byte[length];
            return data;
        }

        void replace(byte[] source) {
            if (source != EMPTY_EXT || data != EMPTY_EXT)
                System.arraycopy(source, 0, forWrite(), 0, source.length);
        }
    }
    private record Register(int width, int waitCycles, IntSupplier read, IntConsumer write) {}

    private static final VarHandle WORD = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private final Target configured;
    private Target target;
    private final MemoryLayout layout;
    private final boolean service;
    private final BoardBridge bridge;
    private final PagedRam high;
    private int[] frozenPages;
    private final java.util.BitSet pinned = new java.util.BitSet();
    private final Segment[] workerBanks;
    // Ordinary CPUs always have the full low bank. A service view can bank-switch this
    // address range and must go through the segment lookup even for stack accesses.
    private final byte[] lowRam;
    private final RamPort directPort = new RamPort(true), checkedPort = new RamPort(false);
    private final NavigableMap<Integer, Segment> memory = new TreeMap<>();
    // Keep both sides of a firmware call hot. A hit never bypasses the requested width,
    // address limit or access policy. MMIO is resolved separately and always runs its callbacks.
    private Map.Entry<Integer, Segment> fetchBank, previousFetchBank, dataBank;
    private final Map<Integer, Register> registers = new HashMap<>();
    private int pc;
    private int addressLimit;
    private long codeRevision;
    private long transferCycles;
    private long waitCycles;
    private Observer observer, scanIo;

    /** 主机快照覆盖物理芯片、影子表和中断向量。客机当前模式和 CR_LIMIT 不截断物理存储。 */
    public static final class State {
        private static final Region[] BANKS = {IVT, LOW_RAM, EXT_RAM, NVRAM, IO_IN, IO_OUT};
        private final byte[][] data = new byte[BANKS.length][];
        private final MemoryLayout layout;
        private final Target configured, target;
        private final int limit;
        private final PagedRam high;
        private final int[] latches;

        private State(MemoryBus bus) {
            layout = bus.layout;
            configured = bus.configured;
            target = bus.target;
            limit = bus.addressLimit;
            high = new PagedRam(layout.highRam());
            high.share(bus.high);
            latches = bus.bridge.snapshot();
            for (int i = 0; i < BANKS.length; i++) {
                var segment = bus.memory.get(BANKS[i].base);
                if (segment != null) data[i] = segment.data == EMPTY_EXT ? EMPTY_EXT : segment.data.clone();
            }
        }

        public byte[] bank(Region region) {
            for (int i = 0; i < BANKS.length; i++) {
                if (region == BANKS[i]) return data[i] == null ? new byte[0] : data[i].clone();
            }
            throw new IllegalArgumentException("Not a saved bank " + region);
        }
    }

    public State save() { return new State(this); }

    /** Copy a physical bank from a committed boundary into an owned save buffer.
     * No guest addressing, device reads or references to the live arrays escape. */
    public void copySavedBank(Region region, ByteBuffer destination) {
        var segment = savedBank(region);
        if (segment != null) destination.put(segment.data);
    }

    private Segment savedBank(Region region) {
        if (workerBanks == null) throw new IllegalStateException("Service bus has no physical banks");
        for (int i = 0; i < State.BANKS.length; i++) if (State.BANKS[i] == region) return workerBanks[i];
        throw new IllegalArgumentException("Not a saved bank " + region);
    }

    /** World snapshot v3. Each populated block has an unsigned 16-bit index
     * followed by up to 1 KiB of data. Callers use the dense form if smaller. */
    public static final int SAVE_BLOCK = 1024;

    public int sparseBank(Region region, ByteBuffer out) {
        var segment = savedBank(region);
        if (segment == null || segment.data == EMPTY_EXT) return 0;
        byte[] data = segment.data;
        int bytes = 0;
        for (int start = 0; start < data.length; start += SAVE_BLOCK) {
            int n = Math.min(SAVE_BLOCK, data.length - start);
            if (java.util.Arrays.equals(data, start, start + n, EMPTY_EXT, 0, n)) continue;
            if (out != null) out.putShort((short) (start / SAVE_BLOCK)).put(data, start, n);
            bytes += Short.BYTES + n;
        }
        return bytes;
    }

    /** Restore also replaces bytes dirtied after the saved boundary. */
    public void clearSavedBank(Region region) {
        var segment = savedBank(region);
        if (segment != null && segment.data != EMPTY_EXT) java.util.Arrays.fill(segment.data, (byte) 0);
    }

    /** A handoff keeps the ISA mode selected by the new image. */
    public void inherit(State state) {
        if (service || !layout.equals(state.layout) || state.configured.isa() != configured.isa())
            throw new IllegalArgumentException("Incompatible board");
        for (int i = 0; i < State.BANKS.length; i++) {
            if (state.data[i] != null) workerBanks[i].replace(state.data[i]);
        }
        high.share(state.high);
        bridge.restore(state.latches);
        beginInstruction(0);
    }

    public void restore(State state) {
        if (!configured.equals(state.configured) || !layout.equals(state.layout)) {
            throw new IllegalArgumentException("Incompatible memory layout");
        }
        inherit(state);
        target = state.target;
        addressLimit = state.limit;
        beginInstruction(0);
    }

    /** Transfer a committed boundary to an inactive worker machine. Never share writable arrays.
     * ROM, firmware windows, callbacks and observers remain owned by the destination. */
    public void copyBanksFrom(MemoryBus source) {
        if (source == this || service || source.service || !configured.equals(source.configured)
                || !layout.equals(source.layout)) throw new IllegalArgumentException("Incompatible worker memory");
        for (int i = 0; i < workerBanks.length; i++) {
            var from = source.workerBanks[i];
            if (from != null) workerBanks[i].replace(from.data);
        }
        high.share(source.high);
        bridge.copyFrom(source.bridge);
        target = source.target;
        addressLimit = source.addressLimit;
        beginInstruction(0);
    }

    public MemoryBus(Target target, MemoryLayout layout) {
        this(target, layout, false);
    }

    /** A bank-switched firmware view. Only the supervisor control block, stack and ROM are private.
     * All bulk working storage has to be mapped from the board's ordinary physical SRAM. */
    public static MemoryBus service(Target target, MemoryLayout layout) {
        return new MemoryBus(target, layout, true);
    }

    /** The removable firmware can call the same immutable instruction helpers as at reset. */
    public static MemoryBus serviceWithMaskRom(MemoryBus reset) {
        if (reset.service) throw new IllegalArgumentException("Expected a board");
        var bus = service(reset.configured, reset.layout);
        var mask = reset.memory.get(MASK_ROM.base);
        bus.memory.put(MASK_ROM.base, new Segment(mask.data.clone(), false, true));
        return bus;
    }

    private MemoryBus(Target target, MemoryLayout layout, boolean service) {
        this.service = service;
        this.configured = this.target = Objects.requireNonNull(target);
        this.layout = Objects.requireNonNull(layout);
        addressLimit = target.addressLimit();
        high = new PagedRam(layout.highRam());
        bridge = new BoardBridge(this);
        if (service) {
            workerBanks = null;
            lowRam = null;
            memory.put(LOW_RAM.end - 256, new Segment(new byte[256], true, false));
            allocate(IO_IN, IO_IN.size(), false, false);
            allocate(IO_OUT, IO_OUT.size(), true, false);
            return;
        }
        allocate(IVT, IVT.size(), true, true);
        allocate(BIOS, BIOS.size(), false, true);
        allocate(MASK_ROM, MASK_ROM.size(), false, true);
        lowRam = new byte[LOW_RAM.size()];
        memory.put(LOW_RAM.base, new Segment(lowRam, true, true));
        allocate(EXT_RAM, layout.extendedRam(), true, true);
        allocate(NVRAM, layout.nvramBytes(), true, true);
        allocate(IO_IN, IO_IN.size(), true, true);
        allocate(IO_OUT, IO_OUT.size(), true, true);
        // Only the fixed physical data banks are copied for a worker. Executable ROM
        // and the service aperture can be mapped later and are never part of this list.
        workerBanks = new Segment[State.BANKS.length];
        for (int i = 0; i < workerBanks.length; i++) workerBanks[i] = memory.get(State.BANKS[i].base);
    }

    private void allocate(Region region, int size, boolean write, boolean execute) {
        if (size > 0) {
            byte[] bytes = region == EXT_RAM && size == EMPTY_EXT.length ? EMPTY_EXT : new byte[size];
            memory.put(region.base, new Segment(bytes, write, execute));
        }
    }

    /** The 16-bit firmware aperture can also see SRAM above a CISC II program's address limit.
     * The ordinary CPU mapping is unchanged, including SP-relative writes into the same bytes. */
    public void mapSram(int base, MemoryBus board, int address, int bytes) {
        if (!service || board.service || !layout.equals(board.layout) || !layout.inRam(address, bytes)
                || base < USER_ROM.base || base > LOW_RAM.end - 256 - bytes) {
            throw new IllegalArgumentException("Invalid SRAM window");
        }
        var prev = memory.floorEntry(base);
        var next = memory.higherKey(base);
        if (prev != null && (prev.getKey() == base ? !prev.getValue().writable
                : prev.getKey() + prev.getValue().length > base) || next != null && next < base + bytes) {
            throw new IllegalArgumentException("Overlapping firmware window");
        }
        var bank = Region.at(address);
        memory.put(base, new Segment(board.memory.get(bank.base).forWrite(), true, false, address - bank.base, bytes));
        dataBank = null;
    }

    public void unmapSram(int base) {
        if (!service || base < USER_ROM.base || base >= LOW_RAM.end - 256) throw new IllegalArgumentException();
        var bank = memory.get(base);
        if (bank != null && bank.writable) {
            memory.remove(base);
            dataBank = null;
        }
    }

    public BoardBridge bridge() { return bridge; }
    public boolean fixedTiming() { return !bridge.paged() && bridge.waits() == 0; }

    public void resetExtension() {
        readExtension(ByteBuffer.allocate(bridge.bytes() + 4));
    }
    public int extensionSize() { return bridge.bytes() + high.save(null); }
    public void writeExtension(ByteBuffer out) { bridge.save(out); high.save(out); }
    public void readExtension(ByteBuffer in) {
        try {
            bridge.restore(in);
            high.restore(in);
        } catch (java.nio.BufferUnderflowException ex) {
            throw new IllegalArgumentException("Truncated board state", ex);
        }
    }

    public Target target() { return target; }
    public Target configured() { return configured; }
    public MemoryLayout layout() { return layout; }
    public int addressLimit() { return addressLimit; }

    /** Only immutable guest mappings may be copied to the background block compiler.
     * Host replacement of a mask window invalidates every old copy at the next boundary. */
    public long codeRevision() { return codeRevision; }
    public boolean serviceWindow() { return service; }

    /** Reset private service latches and stack, never an aperture onto the board's SRAM. */
    public void clearServiceScratch() {
        if (!service) throw new IllegalStateException("Not a firmware service");
        java.util.Arrays.fill(memory.get(LOW_RAM.end - 256).data, (byte) 0);
        java.util.Arrays.fill(memory.get(IO_OUT.base).data, (byte) 0);
    }

    public byte[] executableCopy(int base) {
        var bank = memory.get(base);
        if (service || bank == null || !bank.executable || bank.writable) return new byte[0];
        return java.util.Arrays.copyOfRange(bank.data, bank.offset, bank.offset + bank.length);
    }

    /** Borrow only for one guarded CPU block. Its instructions cannot touch MMIO,
     * change the address limit, call observers or move the MMU aperture. An
     * incomplete window still uses the full per-access checks below. */
    public RamPort blockRam() {
        return lowRam != null && addressLimit >= LOW_RAM.end - 1 && observer == null
                && (scanIo == null || !scanIo.observesRam()) && bridge.direct(LOW_RAM.base, LOW_RAM.size())
                ? directPort : checkedPort;
    }

    public final class RamPort {
        private static final int WORD_MASK = ~(LOW_RAM.size() - Integer.BYTES); // 16 KiB, four-byte aligned
        private final boolean direct;

        private RamPort(boolean direct) { this.direct = direct; }

        /** Multi-register transfers may only start when the whole frame is
         * aligned, directly accessible and free of observers or MMIO. */
        public boolean containsWords(int start, int count) {
            return direct && count > 0 && count <= 16 && (start & 3) == 0
                    && start >= LOW_RAM.base && start <= LOW_RAM.end - count * Integer.BYTES;
        }

        public long readWord(int address) {
            if (!direct) return tryReadRam(address, 4);
            if ((address & WORD_MASK) != LOW_RAM.base) return -1L;
            return Integer.toUnsignedLong((int) WORD.get(lowRam, address - LOW_RAM.base));
        }

        public boolean writeWord(int address, int value) {
            if (!direct) return tryWriteRam(address, 4, value);
            if ((address & WORD_MASK) != LOW_RAM.base) return false;
            WORD.set(lowRam, address - LOW_RAM.base, value);
            return true;
        }
    }

    public boolean plainRam(int address, int bytes) {
        return lowRam != null && validWidth(bytes) && LOW_RAM.contains(address, bytes)
                && address <= addressLimit - bytes + 1 && bridge.direct(address, bytes)
                && (address & (bytes - 1)) == 0 && observer == null && (scanIo == null || !scanIo.observesRam());
    }

    /** A compiled block accounts for aligned SRAM transfers at retirement.
     * All 32 data bits are valid, so use a negative long for a side exit. */
    public long tryReadRam(int address, int width) {
        if (!plainRam(address, width)) return -1L;
        int off = address - LOW_RAM.base;
        return Integer.toUnsignedLong(width == 4 ? (int) WORD.get(lowRam, off) : load(lowRam, off, width));
    }

    /** A miss leaves the bus untouched. Successful stores are visible before the next cancellation point. */
    public boolean tryWriteRam(int address, int width, int value) {
        if (!plainRam(address, width)) return false;
        int off = address - LOW_RAM.base;
        if (width == 4) WORD.set(lowRam, off, value);
        else store(lowRam, off, width, value);
        return true;
    }

    /** Publish only the last retired instruction, even after a speculative read exits. */
    public void retireBlock(int pc, int transfer) {
        this.pc = pc;
        transferCycles = transfer;
        waitCycles = transfer * bridge.waits();
    }

    public void observe(Observer observer) { this.observer = observer; }

    /** The runtime's shadow table and forced values are independent of debugger watchpoints. */
    public void bindScanIo(Observer scanIo) { this.scanIo = scanIo; }

    /** BIOS 从 Mode 0 升至所选 TEXT 的执行模式，不能超出该镜像声明的地址能力。 */
    public void setCiscBits(int bits) {
        if (configured.isa() != Target.Isa.CISC || bits > configured.bits()) {
            throw new IllegalArgumentException("Invalid CR0 width " + bits);
        }
        target = new Target(Target.Isa.CISC, bits, configured.fpu());
        addressLimit = target.addressLimit();
    }

    /** 由执行器在解码前设置本条指令的起始 PC，用于故障报告。 */
    public void beginInstruction(int pc) {
        this.pc = pc;
        if (!pinned.isEmpty()) pinned.clear();
        transferCycles = 0;
        waitCycles = 0;
    }

    public long transferCycles() { return transferCycles; }
    public long waitCycles() { return waitCycles; }

    public void setAddressLimit(int limit) {
        if (target.isa() != Target.Isa.CISC || target.bits() != 32 || limit < 0 || limit > 0xffffff) {
            throw new IllegalArgumentException("Invalid CR_LIMIT " + limit);
        }
        addressLimit = limit;
    }

    /** POST 映射活跃 TEXT 或 RODATA。物理窗口的空洞始终不可读。 */
    public void mapRom(int base, byte[] payload, boolean executable) {
        if (!MemoryLayout.inUserRom(base, payload.length) || !MemoryLayout.reachable(target, base, payload.length)) {
            throw new IllegalArgumentException("ROM mapping outside target window");
        }
        var previous = memory.floorEntry(base);
        var next = memory.ceilingKey(base);
        if ((previous != null && previous.getKey() + previous.getValue().length > base)
                || (next != null && base + payload.length > next)) {
            throw new IllegalArgumentException("Overlapping ROM mapping");
        }
        memory.put(base, new Segment(payload.clone(), false, true));
        codeRevision++;
    }

    /** Immutable chip contents, including the container header and unselected ISA.
     * Addressable via page mappings and DMA. The host mounts a chip only once. */
    public void mount(int base, byte[] image) {
        if (service || base < BoardBridge.MAIN || base > BoardBridge.RESCUE
                || base % BoardBridge.CHIP_SIZE != 0 || image.length > BoardBridge.CHIP_SIZE)
            throw new IllegalArgumentException("Invalid ROM chip");
        if (image.length == 0) return;
        if (memory.putIfAbsent(base, new Segment(image.clone(), false, true)) != null)
            throw new IllegalStateException("ROM chip already installed");
    }

    int mediaLength(int base) {
        var segment = memory.get(base);
        return segment == null ? 0 : segment.length;
    }

    public static final class Media {
        private final Segment[] slots = new Segment[4];

        private Media(MemoryBus bus) {
            for (int i = 0; i < slots.length; i++) slots[i] = bus.memory.get(BoardBridge.MAIN + i * BoardBridge.CHIP_SIZE);
        }

        /** Siblings and handoffs share only immutable chips, never writable storage. */
        public void attach(MemoryBus to) {
            if (to.service) throw new IllegalArgumentException("A service view has no chip slots");
            for (int i = 0; i < slots.length; i++) {
                if (slots[i] != null) to.memory.putIfAbsent(BoardBridge.MAIN + i * BoardBridge.CHIP_SIZE, slots[i]);
            }
        }
    }

    public Media media() { return new Media(this); }

    /** 主机提供的固件、启动数据或冻结输入。不允许借此修改已映射的用户 ROM。 */
    public void initialize(int address, byte[] data) {
        if (address < 0 || address >= 0x1000000 || data.length == 0) {
            throw new IllegalArgumentException("Invalid initialization range");
        }
        Region region = Region.at(address);
        var segment = memory.get(region.base);
        if (region == USER_ROM || region == EXT_ROM || segment == null
                || address - region.base > segment.data.length - data.length) {
            throw new IllegalArgumentException("Initialization outside backing store");
        }
        System.arraycopy(data, 0, segment.forWrite(), address - region.base, data.length);
        if (segment.executable && !segment.writable) codeRevision++;
    }

    /** 仅声明的宽度可访问。空回调表示禁止对应方向，未实现的扩展卡不登记。 */
    public void register(int address, int width, int wait, IntSupplier read, IntConsumer write) {
        Region region = Region.at(address);
        if (!region.mmio() || !validWidth(width) || !region.contains(address, width)
                || address % width != 0 || wait < 0 || (read == null && write == null)
                || (region == PROBE && read != null)) {
            throw new IllegalArgumentException("Invalid MMIO declaration " + address);
        }
        for (int i = address; i < address + width; i++) {
            if (registers.containsKey(i)) throw new IllegalArgumentException("Overlapping register " + address);
        }
        registers.put(address, new Register(width, wait, read, write));
        // 标记其余字节，阻止随后登记重叠或从内部地址访问。
        for (int i = 1; i < width; i++) registers.put(address + i, null);
    }

    Fault failure(int address, int bytes, Access access, int reason) {
        return new Fault(pc, Integer.toUnsignedLong(address), bytes, access, reason);
    }

    private static boolean validWidth(int width) {
        return width == 1 || width == 2 || width == 4;
    }

    private static int mask(int width) {
        return -1 >>> (32 - 8 * width);
    }

    private int checkedAddress(long address, int size, Access access) {
        if (size <= 0 || address < 0 || address > addressLimit + 1L - size) {
            throw new Fault(pc, address, size, access);
        }
        return (int) address;
    }

    private static boolean covers(Map.Entry<Integer, Segment> entry, int address, int size) {
        return entry != null && address >= entry.getKey() && address - entry.getKey() <= entry.getValue().length - size;
    }

    private Map.Entry<Integer, Segment> segment(int address, int size, Access access) {
        boolean fetch = access == Access.FETCH;
        var entry = fetch ? fetchBank : dataBank;
        if (!covers(entry, address, size)) {
            if (fetch && covers(previousFetchBank, address, size)) {
                entry = previousFetchBank;
            } else {
                entry = memory.floorEntry(address);
                if (!covers(entry, address, size) || fetch && !entry.getValue().executable) {
                    throw new Fault(pc, address, size, access);
                }
            }
            if (fetch) {
                previousFetchBank = fetchBank;
                fetchBank = entry;
            } else dataBank = entry;
        }
        if (access == Access.WRITE && !entry.getValue().writable) throw new Fault(pc, address, size, access);
        return entry;
    }

    /** 不触发 MMIO、计费或实际读写。块指令使用此入口一次检查整个普通内存区间。 */
    public void checkBlock(long address, int bytes, Access access) {
        Objects.requireNonNull(access);
        int a = checkedAddress(address, bytes, access);
        if (bridge.paged()) validatePages(a, bytes, access, false);
        else segment(a, bytes, access);
    }

    /** 只复制普通内存，不触发寄存器、副作用、等待或计费。用于已提交边界的快照。 */
    public byte[] snapshot(long address, int bytes) {
        int a = checkedAddress(address, bytes, Access.READ);
        var entry = segment(a, bytes, Access.READ);
        int start = entry.getValue().offset + a - entry.getKey();
        return java.util.Arrays.copyOfRange(entry.getValue().data, start, start + bytes);
    }

    /** Scanout/DMA. This cannot sample MMIO or cross a mapping boundary. */
    public void copy(int address, byte[] dest, int offset, int bytes) {
        var entry = segment(checkedAddress(address, bytes, Access.READ), bytes, Access.READ);
        var bank = entry.getValue();
        System.arraycopy(bank.data, bank.offset + address - entry.getKey(), dest, offset, bytes);
    }

    private static boolean mmio(int address) { return address >= SYS.base && address < EXT_1.end; }

    boolean isSram(int a, int n) {
        return layout.inRam(a, n) || a >= PagedRam.BASE && a - PagedRam.BASE <= layout.highRam() - n;
    }

    private void ordinary(int a, int n, Access access) {
        if (a >= PagedRam.BASE) {
            if (a - PagedRam.BASE > layout.highRam() - n) throw failure(a, n, access, BoardBridge.UNMAPPED);
        } else if (lowRam == null || !LOW_RAM.contains(a, n)) segment(a, n, access);
    }

    int rawRead(int a, int width) {
        if (lowRam != null && LOW_RAM.contains(a, width)) return load(lowRam, a - LOW_RAM.base, width);
        if (a >= PagedRam.BASE) return load(high.page(a, false), a & 4095, width);
        var entry = segment(a, width, Access.READ);
        return load(entry.getValue().data, entry.getValue().offset + a - entry.getKey(), width);
    }

    private void rawWrite(int a, int width, int value) {
        if (lowRam != null && LOW_RAM.contains(a, width)) store(lowRam, a - LOW_RAM.base, width, value);
        else if (a >= PagedRam.BASE) store(high.page(a, true), a & 4095, width, value);
        else {
            var entry = segment(a, width, Access.WRITE);
            store(entry.getValue().forWrite(), entry.getValue().offset + a - entry.getKey(), width, value);
        }
    }

    private static int span(int address, int n) { return Math.min(n, PagedRam.PAGE - (address & 4095)); }

    private int translate(int a, Access access) {
        if (!bridge.paged()) return a;
        int key = (a >>> 12) + (access.ordinal() << 12);
        if (pinned.get(key)) return frozenPages[key] | (a & 4095);
        return bridge.translate(BoardBridge.CPU, a, access);
    }

    /** Latch a REP/PUSH/POP translation before the first write. A guest may use
     * its page table itself as destination, including across a page boundary. */
    private void validatePages(int a, int bytes, Access access, boolean pin) {
        while (bytes > 0) {
            int n = span(a, bytes);
            int physical = translate(a, access);
            try {
                ordinary(physical, n, access);
            } catch (Fault e) {
                throw failure(a, n, access, e.reason);
            }
            if (pin) {
                if (frozenPages == null) frozenPages = new int[3 << 12];
                int key = (a >>> 12) + (access.ordinal() << 12);
                frozenPages[key] = physical & -4096;
                pinned.set(key);
            }
            a += n;
            bytes -= n;
        }
    }

    private int dataAddress(int a, int width, Access access) {
        if (bridge.paged() && span(a, width) != width) {
            validatePages(a, width, access, false);
            return -1; // validated split ordinary-memory transfer
        }
        int physical = translate(a, access);
        if (!mmio(physical)) {
            try {
                ordinary(physical, width, access);
            } catch (Fault ex) {
                if (a == physical) throw ex;
                throw failure(a, width, access, ex.reason);
            }
        }
        return physical;
    }

    /** Explicit MMIO opcodes use the same bus address translation as loads and stores. */
    public void checkMmio(long address, int width, Access access) {
        int a = checkedAddress(address, width, access);
        int physical = translate(a, access);
        if (!mmio(physical) || span(a, width) != width) throw failure(a, width, access, BoardBridge.UNMAPPED);
    }

    private Register mappedRegister(int a, int physical, int width, Access access) {
        try {
            return registerFor(physical, width, access);
        } catch (Fault invalid) {
            if (a == physical) throw invalid;
            throw failure(a, width, access, invalid.reason);
        }
    }

    private int delay(int physical, int width) {
        if (bridge.waits() == 0) return 0;
        return physical == -1 || isSram(physical, width) ? (int) transfer(physical, width) * bridge.waits() : 0;
    }

    private int ioDelay(int physical, Register reg, Access access) {
        boolean strobe = physical == BoardBridge.GO && reg.width == 4 || physical == BoardBridge.GO + 2;
        return reg.waitCycles + (strobe && access == Access.WRITE ? bridge.dmaWait() : 0);
    }

    /** No device callbacks during preflight, even for mapped registers. */
    public long estimate(long address, int width, Access access) {
        if (access == Access.FETCH || !validWidth(width)) throw new IllegalArgumentException("Invalid data transfer");
        int a = checkedAddress(address, width, access);
        int physical = dataAddress(a, width, access);
        int wait = mmio(physical) ? ioDelay(physical, mappedRegister(a, physical, width, access), access) : delay(physical, width);
        return transfer(a, width) + wait;
    }

    public long estimateBlock(long address, int width, long count, Access access) {
        if (!validWidth(width) || count < 0 || count > Integer.MAX_VALUE / width || access == Access.FETCH) {
            throw new Fault(pc, address, width, access);
        }
        if (count == 0) return 0;
        int bytes = (int) count * width;
        int a = checkedAddress(address, bytes, access);
        if (bridge.paged()) validatePages(a, bytes, access, true);
        else segment(a, bytes, access);
        long cycles = count * transfer(a, width);
        if (bridge.waits() == 0) return cycles;
        if (!bridge.paged()) return cycles + count * delay(a, width);
        while (bytes > 0) {
            int whole = span(a, bytes) / width;
            if (whole == 0) {
                cycles += delay(-1, width);
                whole = 1;
            } else cycles += (long) whole * delay(translate(a, access), width);
            a += whole * width;
            bytes -= whole * width;
        }
        return cycles;
    }

    int spiRead(int address) { return registerFor(address, 2, Access.READ).read.getAsInt(); }
    void spiWrite(int address, int word) { registerFor(address, 2, Access.WRITE).write.accept(word); }

    void deviceRead(int master, int address, byte[] dest) {
        device(master, address, dest, Access.READ);
    }

    void deviceWrite(int master, int address, byte[] src) {
        device(master, address, src, Access.WRITE);
    }

    /** Devices never read an MMIO register through a descriptor. Pin both sides
     * of a two-page store so a page-table alias cannot redirect the second half. */
    private void device(int master, int address, byte[] data, Access access) {
        if (address < 0 || address > Integer.MAX_VALUE - data.length) {
            bridge.fault(master, address, access, BoardBridge.RANGE);
            throw failure(address, data.length, access, BoardBridge.RANGE);
        }
        boolean write = access == Access.WRITE;
        int[] pages = write ? new int[Math.ceilDiv((address & 4095) + data.length, PagedRam.PAGE)] : null;
        for (int i = 0, index = 0; i < data.length; index++) {
            int n = span(address + i, data.length - i);
            int a = bridge.translate(master, address + i, access);
            try {
                ordinary(a, n, access);
            } catch (Fault ex) {
                bridge.fault(master, address + i, access, ex.reason);
                throw failure(address + i, n, access, ex.reason);
            }
            if (write) pages[index] = a;
            else copyChunk(a, data, i, n, false);
            i += n;
        }
        if (write) {
            int i = 0;
            for (int a : pages) {
                int n = span(a, data.length - i);
                copyChunk(a, data, i, n, true);
                i += n;
            }
        }
    }

    private void copyChunk(int a, byte[] data, int offset, int n, boolean write) {
        byte[] bytes;
        int start;
        if (a >= PagedRam.BASE) {
            bytes = high.page(a, write);
            start = a & 4095;
        } else {
            var entry = segment(a, n, write ? Access.WRITE : Access.READ);
            bytes = write ? entry.getValue().forWrite() : entry.getValue().data;
            start = entry.getValue().offset + a - entry.getKey();
        }
        if (write) System.arraycopy(data, offset, bytes, start, n);
        else System.arraycopy(bytes, start, data, offset, n);
    }

    private Register registerFor(int address, int width, Access access) {
        if (width == 2 && (address & 1) == 0 && BRIDGE.contains(address, width)
                && target.isa() == Target.Isa.CISC && target.bits() < 32) {
            Register reg = registers.get(address & -4);
            if (reg != null && reg.width == 4 && (access == Access.READ ? reg.read != null : reg.write != null)) {
                boolean high = (address & 2) != 0;
                return new Register(2, 0, () -> reg.read.getAsInt() >>> (high ? 16 : 0), value -> {
                    if (high) reg.write.accept((value << 16) | bridge.staged());
                    else bridge.stage(value);
                });
            }
        }
        Register reg = registers.get(address);
        if (reg == null || reg.width != width || (access == Access.WRITE ? reg.write == null : reg.read == null)) {
            throw new Fault(pc, address, width, access);
        }
        return reg;
    }

    private long transfer(int address, int width) {
        // Both the transfer width and the bus width are powers of two.
        int bus = target.busBytes();
        int beats = width <= bus ? 1 : width >> (bus == 2 ? 1 : 0);
        return beats + ((address & (width - 1)) == 0 ? 0 : 1);
    }

    private void charge(int address, int physical, int width, int wait, Access access, int value) {
        transferCycles += transfer(address, width);
        waitCycles += wait;
        if (scanIo != null) scanIo.transferred(pc, access, physical, width, value & mask(width));
        if (observer != null) observer.transferred(pc, access, address, width, value & mask(width));
    }

    /** Host-side access to ordinary banks. Never touches MMIO, notifies observers or charges a guest instruction. */
    public int inspect(int address, int width) {
        if (!validWidth(width)) throw new IllegalArgumentException("Invalid width");
        var entry = segment(checkedAddress(address, width, Access.READ), width, Access.READ);
        return load(entry.getValue().data, entry.getValue().offset + address - entry.getKey(), width);
    }

    /** The reply is one bus transaction at a later scan boundary. Translation
     * is sampled again there and all three words commit together, without
     * MMIO side effects or a second charge for the requesting instruction. */
    public void reply(int base, boolean success, int value) {
        if ((base & 3) != 0) throw failure(base, 28, Access.WRITE, BoardBridge.RANGE);
        beginInstruction(pc);
        try {
            estimateBlock(base, 4, 7, Access.WRITE);
            int flag = translate(base + 4, Access.WRITE);
            int status = translate(base + 20, Access.WRITE);
            int data = translate(base + 24, Access.WRITE);
            rawWrite(flag, 4, success ? 1 : 0);
            rawWrite(status, 4, success ? 2 : 3);
            rawWrite(data, 4, value);
        } finally {
            pinned.clear();
        }
    }

    public void supply(int address, int width, int value) {
        if (!validWidth(width) || address < 0 || address > 0xffffff) {
            throw new IllegalArgumentException("Invalid host write");
        }
        Region region = Region.at(address);
        var bank = memory.get(region.base);
        int offset = address - region.base;
        if (bank == null || !bank.writable && region != IO_IN || offset > bank.data.length - width) {
            throw new IllegalArgumentException("Invalid host bank");
        }
        byte[] data = bank.forWrite();
        for (int i = 0; i < width; i++) data[offset + i] = (byte) (value >>> (i * 8));
    }

    public int read(long address, int width) {
        if (!validWidth(width)) throw new Fault(pc, address, width, Access.READ);
        int a = checkedAddress(address, width, Access.READ);
        int physical = dataAddress(a, width, Access.READ);
        int value, wait;
        if (mmio(physical)) {
            Register reg = mappedRegister(a, physical, width, Access.READ);
            wait = ioDelay(physical, reg, Access.READ);
            value = reg.read.getAsInt() & mask(width);
        } else {
            wait = delay(physical, width);
            if (physical != -1) value = rawRead(physical, width);
            else {
                value = 0;
                for (int i = 0; i < width; i++) value |= rawRead(translate(a + i, Access.READ), 1) << (i * 8);
            }
        }
        charge(a, physical, width, wait, Access.READ, value);
        return value;
    }

    public void write(long address, int width, int value) {
        if (!validWidth(width)) throw new Fault(pc, address, width, Access.WRITE);
        int a = checkedAddress(address, width, Access.WRITE);
        int physical = dataAddress(a, width, Access.WRITE);
        int wait;
        if (mmio(physical)) {
            Register reg = mappedRegister(a, physical, width, Access.WRITE);
            wait = ioDelay(physical, reg, Access.WRITE);
            reg.write.accept(value & mask(width));
        } else {
            wait = delay(physical, width);
            if (physical != -1) rawWrite(physical, width, value);
            else {
                int n = span(a, width);
                int first = translate(a, Access.WRITE), second = translate(a + n, Access.WRITE);
                for (int i = 0; i < width; i++) rawWrite((i < n ? first : second - n) + i, 1, value >>> (i * 8));
            }
        }
        charge(a, physical, width, wait, Access.WRITE, value);
    }

    /** Execute reads never call MMIO. RAM instruction bytes are never cached. */
    public int fetchWord(long address) {
        int a = checkedAddress(address, 4, Access.FETCH);
        if ((a & 3) != 0) throw new Fault(pc, address, 4, Access.FETCH);
        int physical = translate(a, Access.FETCH);
        try {
            if (physical >= PagedRam.BASE) {
                ordinary(physical, 4, Access.FETCH);
                return rawRead(physical, 4);
            }
            var entry = segment(physical, 4, Access.FETCH);
            return load(entry.getValue().data, entry.getValue().offset + physical - entry.getKey(), 4);
        } catch (Fault invalid) {
            if (a == physical) throw invalid;
            throw failure(a, 4, Access.FETCH, invalid.reason);
        }
    }

    public int fetchByte(long start, int offset) {
        if (offset < 0 || offset >= 7) throw new IllegalArgumentException("Invalid instruction offset");
        int a = checkedAddress(start, offset + 1, Access.FETCH);
        if (bridge.paged()) {
            validatePages(a, offset + 1, Access.FETCH, false);
            return rawRead(translate(a + offset, Access.FETCH), 1);
        }
        var entry = segment(a, offset + 1, Access.FETCH);
        return entry.getValue().data[entry.getValue().offset + a - entry.getKey() + offset] & 255;
    }

    public int fetchWait(int pc, int bytes) {
        if (bridge.waits() == 0) return 0;
        int beats = 0;
        while (bytes > 0) {
            int n = span(pc, bytes);
            if (isSram(translate(pc, Access.FETCH), n)) beats += Math.ceilDiv(n, target.busBytes());
            pc += n;
            bytes -= n;
        }
        return beats * bridge.waits();
    }

    private static int load(byte[] data, int offset, int width) {
        int value = data[offset] & 255;
        if (width > 1) value |= (data[offset + 1] & 255) << 8;
        if (width == 4) value |= (data[offset + 2] & 255) << 16 | data[offset + 3] << 24;
        return value;
    }

    private static void store(byte[] data, int offset, int width, int value) {
        data[offset] = (byte) value;
        if (width > 1) data[offset + 1] = (byte) (value >>> 8);
        if (width == 4) {
            data[offset + 2] = (byte) (value >>> 16);
            data[offset + 3] = (byte) (value >>> 24);
        }
    }
}
