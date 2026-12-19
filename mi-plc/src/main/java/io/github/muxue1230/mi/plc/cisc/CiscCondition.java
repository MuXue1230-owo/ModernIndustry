package io.github.muxue1230.mi.plc.cisc;

/** Jcc 与 SETcc 共用。减法后 C 为借位标志。 */
public enum CiscCondition {
    O, NO, B, AE, E, NE, BE, A, S, NS, P, NP, L, GE, LE, G;

    private static final CiscCondition[] CODES = values();
    public static CiscCondition of(int code) { return CODES[code]; }

    public boolean test(boolean s, boolean z, boolean p, boolean c, boolean o) {
        return switch (this) {
            case O -> o;
            case NO -> !o;
            case B -> c;
            case AE -> !c;
            case E -> z;
            case NE -> !z;
            case BE -> c || z;
            case A -> !c && !z;
            case S -> s;
            case NS -> !s;
            case P -> p;
            case NP -> !p;
            case L -> s != o;
            case GE -> s == o;
            case LE -> z || s != o;
            case G -> !z && s == o;
        };
    }
}
