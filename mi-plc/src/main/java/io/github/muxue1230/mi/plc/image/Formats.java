package io.github.muxue1230.mi.plc.image;

/** 目标代码及容器的互操作版本。与模组、公开 API、存档和 profile 版本独立。 */
public final class Formats {
    private Formats() {}

    public static final int ISA_REVISION = 1;
    public static final int ABI_REVISION = 1;
    public static final int OBJECT_VERSION = 1;
    public static final int IMAGE_MAGIC = 0x4d52494d; // 小端 MIRM
    public static final int IMAGE_LAYOUT = 1 << 6;
    public static final int IMAGE_FAT = 3;
    public static final int MIN_RAM_UNIT = 16;
    public static final int MAX_SECTIONS = 64;

    public static int metadataSize(int count) {
        if (count < 1 || count > MAX_SECTIONS) throw new IllegalArgumentException("Section count " + count);
        return 24 + 16 * count;
    }

    public static int minRamUnits(int bytes) {
        if (bytes < 0 || bytes > 0xffff * MIN_RAM_UNIT) throw new IllegalArgumentException("RAM bytes " + bytes);
        return Math.ceilDiv(bytes, MIN_RAM_UNIT);
    }
}
