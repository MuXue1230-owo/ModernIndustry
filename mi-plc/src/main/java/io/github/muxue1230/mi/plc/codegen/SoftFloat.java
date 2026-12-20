package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.ObjectFile;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

import static io.github.muxue1230.mi.plc.codegen.SoftFloat.Op.*;
import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Test.*;
import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Word.*;
import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Word;

/**
 * 有限 binary32 的软件库生成器。按需把整数例程链接进用户 TEXT。
 * 只在最终打包时舍入一次，最低三位依次表示 guard、round、sticky。
 */
public final class SoftFloat {
    public enum Op {
        FADD(true), FSUB(true), FMUL(true), FDIV(true), FCMP(true),
        FSQRT(false), I2F(false), F2I(false), FROUND(false), FMOD(true);

        public final boolean binary;

        Op(boolean binary) { this.binary = binary; }
        public String symbol() { return "mi_" + name().toLowerCase(Locale.ROOT); }
    }

    private static final int HIDDEN = 1 << 23;
    private static final String PACK = "sf_pack", ZERO = "sf_zero", DONE = "sf_done";
    private static final String INVALID = "sf_invalid", DIV_ZERO = "sf_divzero", RANGE = "sf_range";

    private final WordAssembly w;
    private final EnumSet<Op> ops;

    private SoftFloat(Target target, Set<Op> required, boolean paired, Set<String> entries) {
        ops = EnumSet.copyOf(required);
        if (ops.isEmpty()) throw new IllegalArgumentException("No software operations requested");
        var cpu = new Target(target.isa(), target.bits(), false);
        w = cpu.isa() == Target.Isa.RISC ? new RiscWords(cpu) : new CiscWords(cpu, paired, entries);
    }

    public static ObjectFile object(Target target, Set<Op> required) {
        return object(target, required, false);
    }

    static ObjectFile object(Target target, Set<Op> required, boolean paired) {
        return object(target, required, paired, Set.of());
    }

    static ObjectFile object(Target target, Set<Op> required, boolean paired, Set<String> entries) {
        var library = new SoftFloat(target, required, paired, entries);
        library.generate();
        return Assembler.assemble(library.w.target, "softfloat." + target.isa().sourceExtension, library.w.source());
    }

    private void generate() {
        boolean binary = ops.stream().anyMatch(op -> op.binary && op != FCMP);
        boolean unary = ops.stream().anyMatch(op -> !op.binary && op != I2F);
        boolean realResult = ops.stream().anyMatch(op -> op != F2I && op != FCMP);
        for (Op op : ops) {
            w.entry(op.symbol());
            w.enter(op.binary);
            if (op == I2F) {
                fromInt();
            } else if (op == FCMP) {
                compare();
            } else {
                w.set(P, op.ordinal());
                w.jump(op.binary ? "sf_right" : "sf_left");
            }
        }
        if (binary) {
            w.mark("sf_right");
            unpack(B, T, F, N);
            if (ops.contains(FDIV)) {
                // 与硬件同序，先校验除数并检查正负零。
                w.byteBranch(P, NE, FDIV.ordinal(), "sf_modcheck");
                w.branch(N, EQ, 0, DIV_ZERO);
            }
            w.mark("sf_modcheck");
            if (ops.contains(FMOD)) {
                w.byteBranch(P, NE, FMOD.ordinal(), "sf_left");
                w.branch(N, EQ, 0, DIV_ZERO);
            }
        }
        if (binary || unary) {
            w.mark("sf_left");
            unpack(A, S, E, M);
            for (Op op : ops) {
                if (op == I2F || op == FCMP) continue;
                String next = w.label();
                w.byteBranch(P, NE, op.ordinal(), next);
                switch (op) {
                    case FADD -> w.jump("sf_sum");
                    case FSUB -> {
                        w.set(P, 1);
                        w.byteDifference(T, P, T);
                        w.jump("sf_sum");
                    }
                    case FMUL, FDIV -> w.jump("sf_product");
                    case FMOD -> remainder();
                    case FSQRT -> sqrt();
                    case F2I -> toInt();
                    case FROUND -> round();
                    default -> throw new AssertionError(op);
                }
                w.mark(next);
            }
            w.jump(INVALID);
        }
        if (ops.contains(FADD) || ops.contains(FSUB)) sum();
        if (ops.contains(FMUL) || ops.contains(FDIV)) product();
        if (realResult) pack();
        if (ops.contains(FDIV) || ops.contains(FMOD)) {
            w.mark(DIV_ZERO);
            w.fault(0xf1);
        }
        if (ops.contains(F2I)) {
            w.mark(RANGE);
            w.fault(0xf0);
        }
        w.mark(INVALID);
        w.fault(0xf2);
        w.mark(DONE);
        w.finish();
    }

    /** 指数保留偏置。零与次正规数都用有效指数 1，没有隐含的首位。 */
    private void unpack(Word raw, Word sign, Word exp, Word mantissa) {
        w.shift(sign, raw, -31);
        w.shift(exp, raw, 1);
        w.shift(exp, exp, -24);
        w.byteBranch(exp, EQ, 255, INVALID);
        w.fraction(mantissa, raw);
        String normal = w.label(), done = w.label();
        w.byteBranch(exp, NE, 0, normal);
        w.set(exp, 1);
        w.jump(done);
        w.mark(normal);
        w.hidden(mantissa);
        w.mark(done);
    }

    /** 直接在尾数上做长除。商可能超过 i32，甚至超过最大有限浮点值。 */
    private void remainder() {
        String align = w.label(), reduce = w.label(), shift = w.label(), end = w.label();
        w.byteBranch(E, LT, F, DONE);
        // 次正规除数最多左移 23 位。之后的每轮相减前都有 0 <= M < 2N。
        w.mark(align);
        w.branch(N, HS, HIDDEN, reduce);
        w.shift(N, N, 1);
        w.add(F, -1);
        w.jump(align);
        w.mark(reduce);
        w.branch(M, LO, N, shift);
        w.sub(M, N);
        w.mark(shift);
        w.branch(M, EQ, 0, ZERO);
        w.branch(E, EQ, F, end);
        w.shift(M, M, 1);
        w.add(E, -1);
        w.jump(reduce);
        w.mark(end);
        w.shift(M, M, 3);
        w.jump(PACK);
    }

    /** Finite binary32 magnitudes sort in unsigned bit order, including subnormals.
     * Validate the exponents before using that ordering. Both signed zeros compare equal. */
    private void compare() {
        String signs = w.label(), less = w.label(), greater = w.label(), equal = w.label();
        String positive = w.label(), negative = w.label();
        w.shift(M, A, 1);
        w.shift(N, B, 1);
        w.shift(E, M, -24);
        w.shift(F, N, -24);
        w.byteBranch(E, EQ, 255, INVALID);
        w.byteBranch(F, EQ, 255, INVALID);
        w.branch(M, NE, 0, signs);
        w.branch(N, EQ, 0, equal);
        w.mark(signs);
        w.shift(S, A, -31);
        w.shift(T, B, -31);
        w.byteBranch(S, NE, T, greater);
        w.order(M, N, less, greater);
        w.mark(equal);
        w.set(A, 0);
        w.jump(DONE);
        w.mark(less);
        w.byteBranch(S, EQ, 0, negative);
        w.jump(positive);
        w.mark(greater);
        w.byteBranch(S, NE, 0, negative);
        w.mark(positive);
        w.set(A, 1);
        w.jump(DONE);
        w.mark(negative);
        w.set(A, -1);
        w.jump(DONE);
    }

    private void swap(Word x, Word y) {
        w.copy(P, x);
        w.copy(x, y);
        w.copy(y, P);
    }

    private void sum() {
        w.mark("sf_sum");
        // Both operands are already known finite. Preserve -0 only if both
        // effective signs are negative. Subtraction has reversed T, not B.
        String left = w.label();
        w.branch(M, NE, 0, left);
        w.branch(N, NE, 0, "sf_right_only");
        w.byteBranch(S, EQ, T, ZERO);
        w.set(S, 0);
        w.jump(ZERO);
        w.mark("sf_right_only");
        w.copy(A, B);
        if (ops.contains(FSUB)) {
            w.shift(S, B, -31);
            w.byteBranch(S, EQ, T, DONE);
            w.add(A, Integer.MIN_VALUE);
        }
        w.jump(DONE);
        w.mark(left);
        w.branch(N, EQ, 0, DONE);
        String exchange = w.label(), aligned = w.label(), minus = w.label();
        w.byteBranch(E, LT, F, exchange);
        w.byteBranch(F, LT, E, aligned);
        w.branch(M, HS, N, aligned); // Both significands fit in 24 bits.
        w.mark(exchange);
        swap(E, F);
        swap(M, N);
        swap(S, T);
        w.mark(aligned);
        w.shift(M, M, 3);
        w.shift(N, N, 3);
        w.byteDifference(P, E, F);
        shiftRightJam(N);
        w.byteBranch(S, NE, T, minus);
        w.add(M, N);
        w.jump(PACK);
        w.mark(minus);
        w.sub(M, N);
        w.branch(M, NE, 0, PACK);
        w.set(S, 0);
        w.jump(ZERO);
    }

    private void normalize(Word fraction, Word exponent) {
        String loop = w.label(), end = w.label();
        w.mark(loop);
        w.branch(fraction, HS, HIDDEN, end);
        w.shift(fraction, fraction, 1);
        w.add(exponent, -1);
        w.jump(loop);
        w.mark(end);
    }

    private void product() {
        w.mark("sf_product");
        String same = w.label(), sign = w.label();
        w.byteBranch(S, EQ, T, same);
        w.set(S, 1);
        w.jump(sign);
        w.mark(same);
        w.set(S, 0);
        w.mark(sign);
        w.branch(M, EQ, 0, ZERO);
        w.branch(N, EQ, 0, ZERO);
        normalize(M, E);
        normalize(N, F);
        if (ops.contains(FDIV) && ops.contains(FMUL)) w.byteBranch(P, EQ, FDIV.ordinal(), "sf_div");
        if (ops.contains(FMUL)) multiply();
        if (ops.contains(FDIV)) divide();
    }

    /** 24 × 24 位的乘积保留高 28 位。低 20 位逐步移出，先收集粘滞位再合并。 */
    private void multiply() {
        w.add(E, F);
        w.add(E, -127);
        // If either significand has 20 trailing zeros, the first 20
        // shift/add steps leave the accumulator and sticky bit exactly zero.
        // Put that operand on the multiplier side and skip those steps.
        String swap = w.label(), shortPath = w.label(), high = w.label();
        w.set(P, 0);
        w.set(T, 0);
        w.lowClear(N, 20, shortPath);
        w.lowClear(M, 20, swap);
        for (int part = 0; part < 2; part++) {
            if (part == 1) {
                w.jump(high);
                w.mark(swap);
                swap(M, N);
                w.set(P, 0);
                w.mark(shortPath);
                w.shift(N, N, -20);
                w.byteBranch(N, NE, 8, high);
                w.shift(M, M, 3);
                w.jump(PACK);
                w.mark(high);
            }
            String loop = w.label(), skip = w.label(), even = w.label();
            w.set(A, part == 0 ? 20 : 4);
            w.mark(loop);
            w.odd(N, false, skip);
            w.add(P, M);
            w.mark(skip);
            w.shift(N, N, -1);
            if (part == 0) {
                w.odd(P, false, even);
                w.set(T, 1);
                w.mark(even);
                w.shift(P, P, -1);
            } else w.shift(M, M, 1);
            w.countDown(A, loop);
        }
        jam(P, T);
        w.copy(M, P);
        w.jump(PACK);
    }

    /** 先把商规范到 [1,2)，再用恢复除法产生含三位额外精度的商。 */
    private void divide() {
        w.mark("sf_div");
        w.sub(E, F);
        w.add(E, 127);
        String general = w.label(), exact = w.label();
        w.branch(N, EQ, HIDDEN, exact);
        w.branch(M, NE, N, general);
        w.set(M, HIDDEN);
        w.mark(exact);
        w.shift(M, M, 3);
        w.jump(PACK);
        w.mark(general);
        String start = w.label(), loop = w.label(), next = w.label();
        w.branch(M, GE, N, start);
        w.shift(M, M, 1);
        w.add(E, -1);
        w.mark(start);
        w.set(P, 0);
        w.set(A, 27);
        w.mark(loop);
        w.shift(P, P, 1);
        w.branch(M, LT, N, next);
        w.sub(M, N);
        w.add(P, 1);
        w.mark(next);
        w.shift(M, M, 1);
        w.countDown(A, loop);
        jam(P, M);
        w.copy(M, P);
        w.jump(PACK);
    }

    /** 每次取入两位，开出一位。M 后面补零，等效于对 54 位被开方数逐对取位。 */
    private void sqrt() {
        w.branch(M, EQ, 0, ZERO);
        w.byteBranch(S, NE, 0, INVALID);
        normalize(M, E);
        String start = w.label(), loop = w.label(), next = w.label();
        w.odd(E, true, start);
        w.shift(M, M, 1);
        w.mark(start);
        w.add(E, 127);
        w.shift(E, E, -1);
        w.shift(M, M, 7);
        w.set(N, 0);
        w.set(P, 0);
        w.set(A, 27);
        w.mark(loop);
        w.shift(N, N, 2);
        w.shift(B, M, -30);
        w.add(N, B);
        w.shift(M, M, 2);
        w.shift(B, P, 2);
        w.add(B, 1);
        w.shift(P, P, 1);
        w.branch(N, LT, B, next);
        w.sub(N, B);
        w.add(P, 1);
        w.mark(next);
        w.countDown(A, loop);
        jam(P, N);
        w.copy(M, P);
        w.jump(PACK);
    }

    private void fromInt() {
        w.shift(S, A, -31);
        w.set(E, 153);
        w.copy(M, A);
        w.byteBranch(S, EQ, 0, PACK);
        // INT_MIN 的绝对值恰好是无符号 0x80000000。
        w.set(M, 0);
        w.sub(M, A);
        w.jump(PACK);
    }

    private void toInt() {
        String small = w.label(), right = w.label(), left = w.label(), signed = w.label();
        w.byteBranch(E, LT, 127, small);
        w.byteBranch(E, LT, 158, right);
        w.byteBranch(E, NE, 158, RANGE);
        w.byteBranch(S, EQ, 0, RANGE);
        w.branch(M, NE, HIDDEN, RANGE);
        w.mark(right);
        w.byteBranch(E, GE, 150, left);
        w.set(P, 150);
        w.byteDifference(P, P, E);
        shiftByCount(M, false, false);
        w.jump(signed);
        w.mark(left);
        w.copy(P, E);
        w.add(P, -150);
        shiftByCount(M, true, false);
        w.mark(signed);
        w.copy(A, M);
        w.byteBranch(S, EQ, 0, DONE);
        w.set(A, 0);
        w.sub(A, M);
        w.jump(DONE);
        w.mark(small);
        w.set(A, 0);
        w.jump(DONE);
    }

    private void round() {
        w.byteBranch(E, GE, 150, DONE);
        w.byteBranch(E, LT, 126, ZERO);
        w.shift(M, M, 3);
        w.set(P, 150);
        w.byteDifference(P, P, E);
        // E is in 126..149, so the shift count is always in 1..24.
        shiftByCount(M, false, true);
        nearestEven();
        w.set(E, 153);
        w.jump(PACK);
    }

    private void jam(Word value, Word lost) {
        String done = w.label();
        w.branch(lost, EQ, 0, done);
        w.odd(value, true, done);
        w.add(value, 1);
        w.mark(done);
    }

    /** P 的每个置位位对应一次移位。最多五级，避免指数相差 26 时循环 26 次。 */
    private void shiftByCount(Word value, boolean left, boolean sticky) {
        if (sticky) w.set(A, 0);
        for (int bit = left ? 3 : 4; bit >= 0; bit--) {
            String skip = w.label();
            w.bitClear(P, bit, skip);
            int amount = 1 << bit;
            if (sticky) {
                String exact = w.label();
                w.lowClear(value, amount, exact);
                w.set(A, 1);
                w.mark(exact);
            }
            w.shift(value, value, left ? amount : -amount);
            w.mark(skip);
        }
        if (sticky) jam(value, A);
    }

    /** 非负的 27 位数右移 P 位。移出范围只需判断原数是否非零。破坏 A、P。 */
    private void shiftRightJam(Word value) {
        String done = w.label(), shortShift = w.label();
        w.byteBranch(P, EQ, 0, done);
        w.branch(value, EQ, 0, done);
        w.byteBranch(P, LT, 27, shortShift);
        w.set(value, 1);
        w.jump(done);
        w.mark(shortShift);
        shiftByCount(value, false, true);
        w.mark(done);
    }

    private void nearestEven() {
        String up = w.label(), done = w.label();
        w.low(P, M, 7);
        w.shift(M, M, -3);
        w.byteBranch(P, LT, 4, done);
        w.byteBranch(P, NE, 4, up);
        w.odd(M, false, done);
        w.mark(up);
        w.add(M, 1);
        w.mark(done);
    }

    /** M 的隐含位目标位置为 bit26，E 为带偏置的有符号指数，S 为符号。 */
    private void pack() {
        String shrink = w.label(), grow = w.label(), tiny = w.label(), round = w.label();
        String exponent = w.label();
        w.mark(PACK);
        w.branch(M, EQ, 0, ZERO);
        w.mark(shrink);
        w.branch(M, LO, HIDDEN << 4, grow);
        w.low(A, M, 1);
        w.shift(M, M, -1);
        jam(M, A);
        w.add(E, 1);
        w.jump(shrink);
        w.mark(grow);
        w.branch(E, LT, 2, tiny);
        w.branch(M, HS, HIDDEN << 3, round);
        for (int n = 16; n > 0; n >>= 1) {
            String skip = w.label();
            w.branch(M, HS, 1 << (27 - n), skip);
            w.branch(E, LT, n + 1, skip);
            w.shift(M, M, n);
            w.add(E, -n);
            w.mark(skip);
        }
        w.jump(round);
        w.mark(tiny);
        w.set(P, 1);
        w.sub(P, E);
        shiftRightJam(M);
        w.set(E, 1);
        w.mark(round);
        nearestEven();
        w.branch(M, LO, HIDDEN << 1, exponent);
        w.shift(M, M, -1);
        w.add(E, 1);
        w.mark(exponent);
        w.branch(E, GE, 255, INVALID);
        w.packFloat();
        w.jump(DONE);
        w.mark(ZERO);
        w.shift(A, S, 31);
        w.jump(DONE);
    }
}
