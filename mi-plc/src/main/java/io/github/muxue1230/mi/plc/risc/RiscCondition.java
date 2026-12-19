package io.github.muxue1230.mi.plc.risc;

/** 编号是 COND 字段的值。减法 C 置位表示无借位。 */
public enum RiscCondition {
    EQ, NE, CS, CC, MI, PL, VS, VC, HI, LS, GE, LT, GT, LE, AL, NV;

    private static final RiscCondition[] CONDITIONS = values();

    public static RiscCondition fromWord(int word) { return CONDITIONS[word >>> 28]; }

    public boolean test(boolean n, boolean z, boolean c, boolean v) {
        return switch (this) {
            case EQ -> z;
            case NE -> !z;
            case CS -> c;
            case CC -> !c;
            case MI -> n;
            case PL -> !n;
            case VS -> v;
            case VC -> !v;
            case HI -> c && !z;
            case LS -> !c || z;
            case GE -> n == v;
            case LT -> n != v;
            case GT -> !z && n == v;
            case LE -> z || n != v;
            case AL -> true;
            case NV -> false;
        };
    }
}
