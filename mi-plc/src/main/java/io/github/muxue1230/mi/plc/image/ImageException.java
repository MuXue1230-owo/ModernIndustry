package io.github.muxue1230.mi.plc.image;

/** 装载失败的稳定分类。offset 为介质内字节偏移，没有对应字段时为 -1。 */
public final class ImageException extends IllegalArgumentException {
    public enum Code {
        POST_01_NO_CPU, POST_02_NO_RAM, POST_03_NO_ROM, POST_04_ARCH_MISMATCH,
        POST_05_BIT_UNSUPPORTED, POST_06_RAM_INSUFFICIENT, POST_07_CRC_FAIL,
        POST_08_RETAIN_INSUFFICIENT, INVALID_HARDWARE, INVALID_FORMAT, UNMARKED_IMAGE,
        ROM_INSUFFICIENT, INVALID_RANGE, BINDING_MISMATCH, MISSING_LIBRARY
    }

    public final Code code;
    public final int offset;

    public ImageException(Code code, int offset, String detail) {
        super(code + (offset >= 0 ? " at 0x" + Integer.toHexString(offset) : "") + " " + detail);
        this.code = code;
        this.offset = offset;
    }

    public ImageException(Code code, String detail) { this(code, -1, detail); }
}
