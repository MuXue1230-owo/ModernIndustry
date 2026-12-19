package io.github.muxue1230.mi.plc.ir;

import java.util.Objects;

/**
 * 固件标量的原始位模式。BOOL 占一字节，其他类型占四字节。
 * ID 类值在数据流中保留自己的类型，不能进入浮点运算路径。
 */
public record Scalar(Type type, int bits) {
    public static final int MAX_ADDRESS = 0x00ff_ffff;

    public enum Type {
        BOOL, INT, REAL, ADDRESS, ID, ORDER_HANDLE, INDEX, COUNTER;

        public int bytes() {
            return this == BOOL ? 1 : 4;
        }
    }

    public Scalar {
        Objects.requireNonNull(type, "type");
        switch (type) {
            case BOOL -> {
                if (bits != 0 && bits != 1) throw new IllegalArgumentException("Non-canonical BOOL");
            }
            case ADDRESS -> {
                if (bits < 0 || bits > MAX_ADDRESS) throw new IllegalArgumentException("Address outside 24-bit bus");
            }
            case REAL -> {
                if (!Float.isFinite(Float.intBitsToFloat(bits))) throw new IllegalArgumentException("Non-finite REAL");
            }
            default -> { }
        }
    }

    public static Scalar integer(Type type, long value) {
        if (type == Type.REAL) throw new IllegalArgumentException("Explicit REAL conversion required");
        return new Scalar(type, Math.toIntExact(value));
    }

    public static Scalar real(float value) {
        return new Scalar(Type.REAL, Float.floatToRawIntBits(value));
    }

    public float asReal() {
        if (type != Type.REAL) throw new IllegalStateException("Expected REAL, got " + type);
        return Float.intBitsToFloat(bits);
    }

    /** 地址运算在截断前校验。窄核上同样检查完整物理地址。 */
    public Scalar offset(int delta) {
        if (type != Type.ADDRESS) throw new IllegalStateException("Expected ADDRESS, got " + type);
        return integer(Type.ADDRESS, (long) bits + delta);
    }
}
