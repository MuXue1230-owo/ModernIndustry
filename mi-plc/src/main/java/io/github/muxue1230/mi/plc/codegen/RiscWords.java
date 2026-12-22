package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;

import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Test.*;

/** R4–R12 存放完整的字。窄核的进位和比较使用 Mask ROM，MOV 总是移动完整容器。 */
final class RiscWords extends WordAssembly {
    private static final String SAVED = "{R4, R5, R6, R7, R8, R9, R10, R11, ";

    RiscWords(Target target) { super(target); }

    private static String reg(Word v) { return "R" + (4 + v.ordinal()); }

    @Override void enter(boolean binary) {
        emit("PUSH " + SAVED + "LR}");
        emit("MOV R4, R0");
        if (binary) emit("MOV R5, R1");
    }

    @Override void finish() {
        emit("MOV R0, R4");
        emit("POP " + SAVED + "PC}");
    }

    @Override void jump(String label) { emit("B " + label); }
    @Override void fault(int service) { emit("SVC #" + service); }
    @Override void set(Word dst, int value) { emit("MOV " + reg(dst) + ", #" + value); }
    @Override void copy(Word dst, Word src) { emit("MOV " + reg(dst) + ", " + reg(src)); }

    @Override void shift(Word dst, Word src, int left) {
        emit("MOV " + reg(dst) + ", " + reg(src) + (left < 0 ? ", LSR #" : ", LSL #") + Math.abs(left));
    }

    @Override void low(Word dst, Word src, int mask) {
        emit("MOV R0, #" + mask);
        emit("AND " + reg(dst) + ", " + reg(src) + ", R0");
    }

    @Override void hidden(Word fraction) {
        if (target.bits() == 32) {
            super.hidden(fraction);
            return;
        }
        // A 23-bit fraction plus the implicit bit fits the 24-bit adder exactly.
        emit("MOV R0, #8388608");
        emit("ADDA " + reg(fraction) + ", " + reg(fraction) + ", R0");
    }

    @Override void packFloat() {
        if (target.bits() == 32) {
            super.packFloat();
            return;
        }
        String mantissa = reg(Word.M), exponent = reg(Word.E), sign = reg(Word.S);
        emit("MOV.S R0, " + mantissa + ", LSR #23");
        emit("MOVW.EQ " + exponent + ", #0"); // rounded subnormal
        emit("PUSH {" + mantissa + "}");
        emit("MOV R0, " + mantissa + ", LSR #16");
        emit("MOVW R1, #127");
        emit("AND R0, R0, R1");
        emit("ORR R0, R0, " + exponent + ", LSL #7");
        if (target.bits() == 16) {
            emit("ORR R0, R0, " + sign + ", LSL #15");
            emit("STRH R0, [SP, #2]");
        } else {
            emit("STRB R0, [SP, #2]");
            emit("MOV R0, " + exponent + ", LSR #1");
            emit("ORR R0, R0, " + sign + ", LSL #7");
            emit("STRB R0, [SP, #3]");
        }
        emit("POP {" + reg(Word.A) + "}");
    }

    @Override void odd(Word src, boolean expected, String label) {
        emit("MOV.S R0, " + reg(src) + ", LSL #31");
        emit((expected ? "BNE " : "BEQ ") + label);
    }

    @Override void countDown(Word counter, String loop) {
        emit("MOVW R0, #1");
        if (target.bits() == 32) emit("MOVT R0, #0");
        emit("SUB.S " + reg(counter) + ", " + reg(counter) + ", R0");
        emit("BNE " + loop);
    }

    @Override void byteDifference(Word dst, Word lhs, Word rhs) {
        emit("SUB " + reg(dst) + ", " + reg(lhs) + ", " + reg(rhs));
    }

    /** Two unsigned 12-bit factors have a product below 2^24. */
    void smallProduct(String done) {
        String wide = label(), loop = label(), skip = label();
        branch(Word.A, HS, 4096, wide);
        branch(Word.B, HS, 4096, wide);
        set(Word.M, 0);
        mark(loop);
        odd(Word.B, false, skip);
        emit("ADDA R10, R10, R4");
        mark(skip);
        shift(Word.A, Word.A, 1);
        shift(Word.B, Word.B, -1);
        branch(Word.B, NE, 0, loop);
        copy(Word.A, Word.M);
        jump(done);
        mark(wide);
    }

    /**
     * RISC I, A >>> 8 = M < B < 2^23. Each partial remainder is below 2B,
     * so the 24-bit address adder is exact. Only the quotient uses the byte
     * ALU. Keep S and T intact for the signed epilogue.
     */
    void divideByteQuotient(boolean remainder) {
        String loop = label(), zero = label(), skip = label();
        set(Word.N, 0);
        set(Word.P, 8);
        mark(loop);
        shift(Word.M, Word.M, 1);
        bitClear(Word.A, 7, zero);
        emit("MOV R1, #1");
        emit("ADDA R10, R10, R1");
        mark(zero);
        shift(Word.A, Word.A, 1);
        shift(Word.N, Word.N, 1);
        unsignedPair(Word.M, Word.B);
        emit("BCC " + skip);
        emit("SUBA R10, R10, R5");
        emit("MOV R1, #1");
        emit("ADD R11, R11, R1");
        mark(skip);
        countDown(Word.P, loop);
        copy(Word.A, remainder ? Word.M : Word.N);
    }

    @Override void divideLow(boolean remainder) {
        if (remainder) {
            emit("UDIV R0, R4, R5");
            emit("MUL R0, R0, R5");
            emit("SUB R4, R4, R0");
        } else emit("UDIV R4, R4, R5");
    }

    @Override void bitClear(Word src, int index, String label) {
        emit("MOV.S R0, " + reg(src) + ", LSL #" + (31 - index));
        emit("BPL " + label);
    }

    @Override void lowClear(Word src, int count, String label) {
        emit("MOV.S R0, " + reg(src) + ", LSL #" + (32 - count));
        emit("BEQ " + label);
    }

    private String operand(Word src, int constant) {
        if (src != null) return reg(src);
        emit("MOV R1, #" + constant);
        return "R1";
    }

    @Override void math(Word dst, boolean add, Word src, int constant) {
        String right = operand(src, constant);
        String left = reg(dst);
        if (target.bits() == 32) {
            emit((add ? "ADD " : "SUB ") + left + ", " + left + ", " + right);
        } else if (target.bits() == 16 && (dst == Word.E || dst == Word.F)) {
            // E and F only hold binary32 exponents during arithmetic. Even
            // after normalization and combining operands they fit signed 16.
            emit((add ? "ADD " : "SUB ") + left + ", " + left + ", " + right);
            emit("MOV " + left + ", " + left + ", LSL #16");
            emit("MOV " + left + ", " + left + ", ASR #16");
        } else {
            emit("MOV R0, " + left);
            if (src != null) emit("MOV R1, " + right);
            emit(add ? "BL mi_add32" : "BL mi_sub32");
            emit("MOV " + left + ", R0");
        }
    }

    @Override void byteBranch(Word lhs, Test test, Word rhs, int constant, String label) {
        if (rhs == null && constant == 0) {
            branch(lhs, test, rhs, constant, label);
            return;
        }
        emit("CMP " + reg(lhs) + ", " + operand(rhs, constant));
        emit(switch (test) {
            case EQ -> "BEQ ";
            case NE -> "BNE ";
            case LT, LO -> "BCC ";
            case GE, HS -> "BCS ";
        } + label);
    }

    // A conditional compare keeps the flags of the first differing lane.
    private void unsignedPair(Word lhs, Word rhs) {
        int bits = target.bits();
        for (int shift = 32 - bits; shift > 0; shift -= bits) {
            emit("MOV R0, " + reg(lhs) + ", LSR #" + shift);
            emit("MOV R1, " + reg(rhs) + ", LSR #" + shift);
            emit(shift == 32 - bits ? "CMP R0, R1" : "CMP.EQ R0, R1");
        }
        emit((bits == 32 ? "CMP " : "CMP.EQ ") + reg(lhs) + ", " + reg(rhs));
    }

    @Override void order(Word lhs, Word rhs, String less, String greater) {
        unsignedPair(lhs, rhs);
        emit("BCC " + less);
        emit("BHI " + greater);
    }

    @Override void branch(Word lhs, Test test, Word rhs, int constant, String label) {
        if (target.bits() == 16 && rhs != null && (test == LO || test == HS || test == EQ || test == NE)) {
            unsignedPair(lhs, rhs);
            emit("B" + (test == LO ? "CC" : test == HS ? "CS" : test.name()) + " " + label);
            return;
        }
        if (rhs == null && constant == 0 && test != LO && test != HS) {
            emit("MOV.S R0, " + reg(lhs));
        } else if (rhs == null && (test == LO || test == HS) && Integer.bitCount(constant) == 1) {
            emit("MOV.S R0, " + reg(lhs) + ", LSR #" + Integer.numberOfTrailingZeros(constant));
            emit((test == LO ? "BEQ " : "BNE ") + label);
            return;
        } else {
            String right = operand(rhs, constant);
            if (target.bits() == 32 || target.bits() == 16 && (lhs == Word.E || lhs == Word.F)
                    && (rhs == null && (short) constant == constant || rhs == Word.E || rhs == Word.F)) {
                emit("CMP " + reg(lhs) + ", " + right);
                String cond = switch (test) {
                    case LO -> "CC";
                    case HS -> "CS";
                    default -> test.name();
                };
                emit("B" + cond + " " + label);
                return;
            }
            emit("MOV R0, " + reg(lhs));
            if (rhs != null) emit("MOV R1, " + right);
            emit(test == LO || test == HS ? "BL mi_ucmp32" : "BL mi_cmp32");
            emit("MOV.S R0, R0");
        }
        // 比较例程返回 -1、0、+1，MOV.S 不写溢出标志。
        emit(switch (test) {
            case EQ -> "BEQ ";
            case NE -> "BNE ";
            case LT, LO -> "BMI ";
            case GE, HS -> "BPL ";
        } + label);
    }
}
