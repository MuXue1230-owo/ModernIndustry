package io.github.muxue1230.mi.plc.isa;

/** 仅包含执行项。取指、数据、等待、扩展费由各自的发生点计算。 */
public enum Fee {
    ZERO(0), ONE(1), TWO(2), FOUR(4), FIVE(5), SIX(6), EIGHT(8), TWELVE(12), SIXTEEN(16),
    MUL(2), DIV(4), BRANCH(1, 2), EXCHANGE(1, 2), REP(2, 1), ARRAY(2, 1);

    public record Price(int base, int extra) {
        public Price {
            if (base < 0 || extra < 0) throw new IllegalArgumentException("Negative execution fee");
        }
    }

    private final Price standard;
    Fee(int base) { this(base, 0); }
    Fee(int base, int extra) { standard = new Price(base, extra); }
    public Price standard() { return standard; }

    public String extraField() {
        return switch (this) {
            case BRANCH -> "taken";
            case EXCHANGE -> "memory";
            case REP -> "per_element";
            case ARRAY -> "per_pair";
            default -> null;
        };
    }

    public long cycles(int bits, boolean taken, boolean memory, long count) {
        return cycles(standard, bits, taken, memory, count);
    }

    public long cycles(Price price, int bits, boolean taken, boolean memory, long count) {
        if (bits != 8 && bits != 16 && bits != 32) throw new IllegalArgumentException("Width " + bits);
        if (count < 0 || count > 0xffffffffL || (this == ARRAY && count > 256)) {
            throw new IllegalArgumentException("Element count " + count);
        }
        return switch (this) {
            case MUL, DIV -> (long) price.base * bits / 8;
            case BRANCH -> taken ? price.extra : price.base;
            case EXCHANGE -> memory ? price.extra : price.base;
            case REP -> price.base + price.extra * count;
            case ARRAY -> price.base + price.extra * Math.ceilDiv(count, 2);
            default -> price.base;
        };
    }

    public String formula() {
        int base = standard.base;
        return switch (this) {
            case MUL, DIV -> base + " × W/8";
            case BRANCH -> base + " / 跳转 " + standard.extra;
            case EXCHANGE -> base + " / 内存 " + standard.extra;
            case REP -> base + " + N";
            case ARRAY -> base + " + ceil(N/2)";
            default -> Integer.toString(base);
        };
    }
}
