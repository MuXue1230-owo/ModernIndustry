package io.github.muxue1230.mi.plc;

import java.util.Objects;

/** 单个 TEXT 段的能力需求。FAT 是两段的封装，不作为可执行架构。 */
public record Target(Isa isa, int bits, boolean fpu) {
    public enum Isa {
        RISC(1, "mrasm", "mrobj"),
        CISC(2, "mcasm", "mcobj");

        public final int id;
        public final String sourceExtension;
        public final String objectExtension;

        Isa(int id, String sourceExtension, String objectExtension) {
            this.id = id;
            this.sourceExtension = sourceExtension;
            this.objectExtension = objectExtension;
        }

        public static Isa fromId(int id) {
            return switch (id) {
                case 1 -> RISC;
                case 2 -> CISC;
                default -> throw new IllegalArgumentException("Invalid ISA " + id);
            };
        }
    }

    public Target {
        Objects.requireNonNull(isa);
        if (bits != 8 && bits != 16 && bits != 32) throw new IllegalArgumentException("Unsupported width " + bits);
    }

    public int textFlags() {
        return switch (bits) {
            case 8 -> 2;
            case 16 -> 4;
            default -> 6;
        } | (fpu ? 8 : 0);
    }

    public static Target fromTextFlags(Isa isa, int flags) {
        if ((flags & ~0x0e) != 0 || (flags & 6) == 0) {
            throw new IllegalArgumentException("Invalid TEXT flags " + flags);
        }
        return new Target(isa, 4 << ((flags & 6) >>> 1), (flags & 8) != 0);
    }

    public int busBytes() { return bits / 8; }
    public int stackBytes() { return isa == Isa.RISC || bits == 32 ? 4 : 2; }
    public int addressLimit() { return isa == Isa.CISC && bits < 32 ? 0xffff : 0xffffff; }

    public boolean runsOn(Target cpu) {
        if (isa != cpu.isa || (fpu && !cpu.fpu)) return false;
        // RISC 无模式切换，增大位宽会改变回绕结果。
        return isa == Isa.RISC ? bits == cpu.bits : bits <= cpu.bits;
    }
}
