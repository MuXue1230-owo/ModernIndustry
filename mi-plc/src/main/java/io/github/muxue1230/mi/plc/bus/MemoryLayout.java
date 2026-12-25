package io.github.muxue1230.mi.plc.bus;

import io.github.muxue1230.mi.plc.Target;

import static io.github.muxue1230.mi.plc.bus.Region.*;

/** 实际安装的总容量，低区从第一条 SRAM 扣除。ROM 容量由单独的启动介质给出。 */
public record MemoryLayout(int ramBytes, int nvramBytes) {
    /** Physical linear view of the very same chips, including both legacy aliases. */
    public static final int LINEAR = 0x1000_0000;
    public static final int MAX_RAM = 256 << 20;
    public static final int LEGACY_RAM = LOW_RAM.size() + EXT_RAM.size();

    public MemoryLayout {
        if (ramBytes < LOW_RAM.size() || ramBytes > MAX_RAM) {
            throw new IllegalArgumentException("Invalid SRAM capacity " + ramBytes);
        }
        if (nvramBytes < 0 || nvramBytes > NVRAM.size()) {
            throw new IllegalArgumentException("Invalid NVRAM capacity " + nvramBytes);
        }
    }

    public int extendedRam() { return Math.min(ramBytes, LEGACY_RAM) - LOW_RAM.size(); }

    public int highRam() { return Math.max(0, ramBytes - LEGACY_RAM); }

    int physical(int address) {
        int offset = address - LINEAR;
        if (address < LINEAR || offset >= ramBytes || offset >= LEGACY_RAM) return address;
        return offset < LOW_RAM.size() ? LOW_RAM.base + offset : EXT_RAM.base + offset - LOW_RAM.size();
    }

    public boolean inRam(int address, int size) {
        return LOW_RAM.contains(address, size)
                || EXT_RAM.contains(address, size) && address - EXT_RAM.base <= extendedRam() - size;
    }

    public boolean inNvram(int address, int size) {
        return NVRAM.contains(address, size) && address - NVRAM.base <= nvramBytes - size;
    }

    public static boolean inUserRom(int address, int size) {
        return USER_ROM.contains(address, size) || EXT_ROM.contains(address, size);
    }

    public static boolean reachable(Target target, int address, int size) {
        return address >= 0 && size > 0 && address <= target.addressLimit() + 1 - size;
    }
}
