package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.plc.Target;

import java.util.Objects;
import java.util.regex.Pattern;

import static io.github.muxue1230.mi.plc.Target.Isa.*;

/** 首版重定位。offset 指向待修改的第一个字节，RISC 指向指令起点。 */
public record Relocation(int offset, Kind kind, String symbol, int addend) {
    public enum Kind {
        R_BRANCH22(RISC, 4), R_LO16(RISC, 4), R_HI16(RISC, 4),
        C_REL8(CISC, 1), C_REL16(CISC, 2), C_ABS16(CISC, 2), C_ABS24(CISC, 3),
        C_IMM16(CISC, 2), C_IMM32(CISC, 4);

        public final Target.Isa isa;
        public final int bytes;
        Kind(Target.Isa isa, int bytes) {
            this.isa = isa;
            this.bytes = bytes;
        }

        public boolean relative() { return this == R_BRANCH22 || this == C_REL8 || this == C_REL16; }
    }

    private static final Pattern NAME = Pattern.compile("[\\p{L}_.$][\\p{L}\\p{N}_.$]*");

    public static boolean validName(String name) { return NAME.matcher(name).matches(); }

    public Relocation {
        Objects.requireNonNull(kind);
        if (offset < 0 || !validName(symbol)) throw new IllegalArgumentException("Invalid relocation " + symbol);
    }

    public Relocation shifted(int delta) { return new Relocation(Math.addExact(offset, delta), kind, symbol, addend); }
}
