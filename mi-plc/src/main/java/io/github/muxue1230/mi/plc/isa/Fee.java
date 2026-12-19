package io.github.muxue1230.mi.plc.isa;

/** 仅包含执行项。取指、数据、等待、扩展费由各自的发生点计算。 */
public enum Fee {
    ZERO(0), ONE(1), TWO(2), FOUR(4), FIVE(5), SIX(6), EIGHT(8), TWELVE(12), SIXTEEN(16),
    MUL(2), DIV(4), BRANCH(1), EXCHANGE(1), REP(2), ARRAY(2);

    private final int base;
    Fee(int base) { this.base = base; }

    public long cycles(int bits, boolean taken, boolean memory, long count) {
        if (bits != 8 && bits != 16 && bits != 32) throw new IllegalArgumentException("Width " + bits);
        if (count < 0 || count > 0xffffffffL || (this == ARRAY && count > 256)) {
            throw new IllegalArgumentException("Element count " + count);
        }
        return switch (this) {
            case MUL, DIV -> base * bits / 8;
            case BRANCH -> taken ? 2 : 1;
            case EXCHANGE -> memory ? 2 : 1;
            case REP -> 2 + count;
            case ARRAY -> 2 + Math.ceilDiv(count, 2);
            default -> base;
        };
    }

    public String formula() {
        return switch (this) {
            case MUL, DIV -> base + " × W/8";
            case BRANCH -> "1 / 跳转 2";
            case EXCHANGE -> "1 / 内存 2";
            case REP -> "2 + N";
            case ARRAY -> "2 + ceil(N/2)";
            default -> Integer.toString(base);
        };
    }
}
