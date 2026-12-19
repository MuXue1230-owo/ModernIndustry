package io.github.muxue1230.mi.plc.link;

import java.util.List;

/** 一行汇编展开的目标代码及尚未确定的符号引用。 */
public record Encoding(byte[] bytes, List<Relocation> relocations) {
    public Encoding {
        bytes = bytes.clone();
        relocations = List.copyOf(relocations);
        for (Relocation r : relocations) {
            if (r.offset() > bytes.length - r.kind().bytes) throw new IllegalArgumentException("Relocation outside line");
        }
    }

    public Encoding(byte[] bytes) { this(bytes, List.of()); }

    @Override public byte[] bytes() { return bytes.clone(); }
}
