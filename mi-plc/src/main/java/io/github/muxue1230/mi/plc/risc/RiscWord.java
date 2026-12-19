package io.github.muxue1230.mi.plc.risc;

import io.github.muxue1230.mi.plc.isa.EncodingException;

import java.util.StringJoiner;

/** 单个经完整字段校验的定长指令。偏移量均按本字段的单位返回。 */
public record RiscWord(int word) {
    public enum Shift { LSL, LSR, ASR, ROR }
    private static final Shift[] SHIFTS = Shift.values();

    public RiscWord { RiscOp.fromWord(word).form.validate(word); }

    public static RiscWord decode(byte[] bytes, int offset) {
        if (offset < 0 || offset > bytes.length - 4) throw new EncodingException("Truncated RISC word");
        return new RiscWord((bytes[offset] & 255) | (bytes[offset + 1] & 255) << 8
                | (bytes[offset + 2] & 255) << 16 | bytes[offset + 3] << 24);
    }

    public byte[] bytes() {
        return new byte[]{(byte) word, (byte) (word >>> 8), (byte) (word >>> 16), (byte) (word >>> 24)};
    }

    public RiscOp op() { return RiscOp.fromWord(word); }
    public RiscCondition condition() { return RiscCondition.fromWord(word); }
    public boolean setFlags() { return (word & 1 << 21) != 0 && (op().form.optionalFlags() || op().form == RiscForm.COMPARE); }
    public int rd() { return word >>> (op().form == RiscForm.HALF ? 18 : 17) & 15; }
    public int rn() { return word >>> (op().form == RiscForm.STACK ? 18 : 13) & 15; }
    public int rm() { return word >>> 9 & 15; }
    public Shift shift() { return SHIFTS[word >>> 7 & 3]; }
    public int shiftCount() { return word >>> 2 & 31; }
    public int regList() { return word >>> 1 & 0xffff; }

    public int immediate() {
        return switch (op().form) {
            case MEMORY -> word << 19 >> 19;
            case ID -> word & 0x1fff;
            case HALF -> word >>> 2 & 0xffff;
            case RELATIVE -> word << 10 >> 10;
            default -> throw new IllegalStateException("No immediate");
        };
    }

    public long branchAddress(int pc) {
        if (op().form != RiscForm.RELATIVE) throw new IllegalStateException("Not relative");
        return (long) pc + 4 + 4L * immediate();
    }

    public static String registerName(int reg) {
        return switch (reg) {
            case 13 -> "SP";
            case 14 -> "LR";
            case 15 -> "PC";
            default -> "R" + reg;
        };
    }

    public String assembly() {
        var form = op().form;
        String mnemonic = op().name() + (condition() == RiscCondition.AL ? "" : "." + condition())
                + (form.optionalFlags() && setFlags() ? ".S" : "");
        String d = registerName(rd()), n = registerName(rn()), m = registerName(rm());
        String shift = (word & 0x1fc) == 0 ? "" : ", " + shift() + " #" + shiftCount();
        return mnemonic + switch (form) {
            case NONE -> "";
            case MOVE -> " " + d + ", " + m + shift;
            case ALU -> " " + d + ", " + n + ", " + m + shift;
            case COMPARE -> " " + n + ", " + m + shift;
            case INTEGER, THREE -> " " + d + ", " + n + ", " + m;
            case TWO -> " " + d + ", " + m;
            case TEST -> " " + n + ", " + m;
            case MEMORY -> " " + d + ", [" + n + ", #" + immediate() + "]";
            case ID, RELATIVE -> " #" + immediate();
            case HALF -> " " + d + ", #" + immediate();
            case STACK -> {
                var names = new StringJoiner(", ", " {", "}");
                for (int r = 0; r < 16; r++) if ((regList() & (1 << r)) != 0) names.add(registerName(r));
                yield names.toString();
            }
        };
    }
}
