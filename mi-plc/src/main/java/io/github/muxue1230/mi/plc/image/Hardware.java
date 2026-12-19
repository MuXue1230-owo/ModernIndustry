package io.github.muxue1230.mi.plc.image;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;

import java.util.List;

import static io.github.muxue1230.mi.plc.image.ImageException.Code.*;

/** POST 看到的硬件快照。容量均为字节，空槽省略，已安装的芯片按槽顺序排列。 */
public record Hardware(Target cpu, int romBytes, List<Integer> ram, List<Integer> nvram) {
    public Hardware {
        ram = List.copyOf(ram);
        nvram = List.copyOf(nvram);
    }

    public static Hardware minimum(Target cpu) {
        return new Hardware(cpu, 16384, List.of(16384), List.of());
    }

    public MemoryLayout layout() {
        if (cpu == null) throw new ImageException(POST_01_NO_CPU, "CPU");
        if (ram.isEmpty()) throw new ImageException(POST_02_NO_RAM, "SRAM");
        if (romBytes == 0) throw new ImageException(POST_03_NO_ROM, "ROM");
        if (!validSize(romBytes, 16384) || ram.size() > 4 || nvram.size() > 4
                || ram.stream().anyMatch(n -> !validSize(n, 16384))
                || nvram.stream().anyMatch(n -> !validSize(n, 1024))) {
            throw new ImageException(INVALID_HARDWARE, "Invalid chip or slot count");
        }
        try {
            return new MemoryLayout(ram.stream().mapToInt(Integer::intValue).sum(),
                    nvram.stream().mapToInt(Integer::intValue).sum());
        } catch (IllegalArgumentException ex) {
            throw new ImageException(INVALID_HARDWARE, ex.getMessage());
        }
    }

    private static boolean validSize(int n, int min) {
        return n >= min && n <= (min == 1024 ? 8192 : 262144) && Integer.bitCount(n) == 1;
    }

    public int taskLimit() { return ram.stream().mapToInt(Integer::intValue).max().orElse(0) / 16384; }
    public int callLimit() { return taskLimit() * 8; }
}
