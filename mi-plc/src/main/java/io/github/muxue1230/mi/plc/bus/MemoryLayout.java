package io.github.muxue1230.mi.plc.bus;

import io.github.muxue1230.mi.plc.Target;

import static io.github.muxue1230.mi.plc.bus.Region.*;

/** 实际安装的总容量，低区从第一条 SRAM 扣除。ROM 容量由单独的启动介质给出。 */
public record MemoryLayout(int ramBytes, int nvramBytes) {
    public MemoryLayout {
        if (ramBytes < LOW_RAM.size() || ramBytes > LOW_RAM.size() + EXT_RAM.size()) {
            throw new IllegalArgumentException("Invalid SRAM capacity " + ramBytes);
        }
        if (nvramBytes < 0 || nvramBytes > NVRAM.size()) {
            throw new IllegalArgumentException("Invalid NVRAM capacity " + nvramBytes);
        }
    }

    public int extendedRam() { return ramBytes - LOW_RAM.size(); }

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
