package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.plc.ir.Scalar;

import java.util.Objects;

/** 离线迁移预检。调用方保留源值和字段位置，拒绝项不能作为默认零写回。 */
public final class LegacyNumbers {
    private LegacyNumbers() {}

    public enum Issue { EXACT, PRECISION_LOSS, NON_FINITE, OUT_OF_RANGE, NARROWING }

    public record Result(Scalar value, Issue issue) {
        public Result {
            Objects.requireNonNull(issue);
            if ((issue == Issue.EXACT || issue == Issue.PRECISION_LOSS) != (value != null)) {
                throw new IllegalArgumentException("Invalid conversion result");
            }
        }

        public boolean accepted() { return value != null; }
    }

    public static Result untyped(double source) {
        return convert(source, Scalar.Type.REAL);
    }

    /** 只有源格式或设备模式明确声明的整数、索引、句柄才能直接按整数导入。 */
    public static Result convert(double source, Scalar.Type target) {
        Objects.requireNonNull(target);
        if (!Double.isFinite(source)) return new Result(null, Issue.NON_FINITE);
        if (target == Scalar.Type.REAL) {
            float rounded = (float) source;
            if (!Float.isFinite(rounded)) return new Result(null, Issue.OUT_OF_RANGE);
            return new Result(Scalar.real(rounded), rounded == source ? Issue.EXACT : Issue.PRECISION_LOSS);
        }
        if (source != Math.rint(source)) return new Result(null, Issue.NARROWING);
        if (source < Integer.MIN_VALUE || source > Integer.MAX_VALUE) return new Result(null, Issue.OUT_OF_RANGE);
        int value = (int) source;
        if (target == Scalar.Type.BOOL && value != 0 && value != 1) return new Result(null, Issue.NARROWING);
        if (target == Scalar.Type.ADDRESS && (value < 0 || value > Scalar.MAX_ADDRESS)) {
            return new Result(null, Issue.OUT_OF_RANGE);
        }
        return new Result(Scalar.integer(target, value), Issue.EXACT);
    }
}
