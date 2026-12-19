package io.github.muxue1230.mi.plc.isa;

/** 文件内非法指令与取指时总线地址故障分开报告。 */
public final class EncodingException extends IllegalArgumentException {
    public EncodingException(String detail) { super(detail); }
}
