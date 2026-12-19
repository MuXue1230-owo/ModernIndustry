package io.github.muxue1230.mi.plc.image;

import io.github.muxue1230.mi.plc.Target;

import java.util.Arrays;
import java.util.Objects;

/** MIRM 段。地址是物理目标，文件偏移由打包器计算。BSS 只声明长度。 */
public record Section(Type type, int flags, int address, int size, byte[] bytes) {
    public enum Type {
        TEXT_RISC(1), TEXT_CISC(2), RODATA(3), DATA_INIT(4), BSS(5), RETAIN_INIT(6),
        IO_MAP(7), MBOX_SYMTAB(8), RETAIN_SYMTAB(9), DEBUG_PROBES(10);

        public final int id;

        Type(int id) { this.id = id; }

        public static Type fromId(int id) {
            for (Type type : values()) if (type.id == id) return type;
            throw new IllegalArgumentException("Unknown section type " + id);
        }

        public boolean text() { return this == TEXT_RISC || this == TEXT_CISC; }
        public boolean metadata() { return id >= 7; }
        public boolean ram() { return this == DATA_INIT || this == BSS; }
    }

    public Section {
        Objects.requireNonNull(type);
        if (size <= 0 || size > 0x1000000 || address < 0 || address > 0xffffff
                || (type.metadata() && address != 0)
                || bytes.length != (type == Type.BSS ? 0 : size)) {
            throw new IllegalArgumentException("Invalid " + type + " size or address");
        }
        if (type.text()) Target.fromTextFlags(Target.Isa.fromId(type.id), flags);
        else if ((flags & ~1) != 0) throw new IllegalArgumentException("Invalid " + type + " flags");
        bytes = bytes.clone();
    }

    public static Section text(Target target, int address, byte[] payload) {
        return new Section(Type.fromId(target.isa().id), target.textFlags(), address, payload.length, payload);
    }

    public static Section data(Type type, int address, byte[] payload) {
        return new Section(type, 0, address, payload.length, payload);
    }

    public static Section bss(int address, int size) {
        return new Section(Type.BSS, 0, address, size, new byte[0]);
    }

    public int end() { return address + size; }
    public int payloadSize() { return bytes.length; }

    public Target target() {
        if (!type.text()) throw new IllegalStateException("Not a TEXT section");
        return Target.fromTextFlags(Target.Isa.fromId(type.id), flags);
    }

    @Override public byte[] bytes() { return bytes.clone(); }

    @Override public boolean equals(Object other) {
        return other instanceof Section s && type == s.type && flags == s.flags
                && address == s.address && size == s.size && Arrays.equals(bytes, s.bytes);
    }

    @Override public int hashCode() {
        return 31 * Objects.hash(type, flags, address, size) + Arrays.hashCode(bytes);
    }
}
