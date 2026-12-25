package io.github.muxue1230.mi.plc.bus;

/** 物理窗口按基址升序排列，end 为排他上界。未安装的芯片和 MMIO 孔洞由总线进一步拒绝。 */
public enum Region {
    IVT(0x000000, 0x000040),
    BIOS(0x000040, 0x000800),
    MASK_ROM(0x000800, 0x001000),
    USER_ROM(0x001000, 0x008000),
    LOW_RAM(0x008000, 0x00c000),
    NVRAM(0x00c000, 0x00e000),
    IO_IN(0x00e000, 0x00e800),
    IO_OUT(0x00e800, 0x00f000),
    SYS(0x00f000, 0x00f100),
    MBOX(0x00f100, 0x00f200),
    PROBE(0x00f200, 0x00f240),
    GPIO(0x00f240, 0x00f280),
    TIMER(0x00f280, 0x00f2c0),
    UART(0x00f2c0, 0x00f300),
    BRIDGE(0x00f300, 0x00f400),
    EXT_0(0x00f400, 0x00f800),
    EXT_1(0x00f800, 0x00fc00),
    RESERVED_2(0x00fc00, 0x010000),
    EXT_RAM(0x010000, 0x0b0000),
    EXT_ROM(0x0b0000, 0x100000),
    RESERVED_3(0x100000, 0x1000000);

    public final int base;
    public final int end;
    private static final Region[] BY_ADDRESS = values();

    Region(int base, int end) {
        this.base = base;
        this.end = end;
    }

    public int size() { return end - base; }

    public boolean contains(int start, int bytes) {
        return start >= base && bytes > 0 && start <= end - bytes;
    }

    public boolean mmio() {
        return switch (this) {
            case SYS, MBOX, PROBE, GPIO, TIMER, UART, BRIDGE, EXT_0, EXT_1 -> true;
            default -> false;
        };
    }

    public static Region at(int address) {
        if (address < 0 || address >= 0x1000000) throw new IllegalArgumentException("Invalid address " + address);
        int lo = 0, hi = BY_ADDRESS.length;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (address < BY_ADDRESS[mid].base) hi = mid;
            else lo = mid;
        }
        return BY_ADDRESS[lo];
    }
}
