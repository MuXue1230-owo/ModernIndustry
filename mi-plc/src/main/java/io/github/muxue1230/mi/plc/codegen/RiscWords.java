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

    @Override void branch(Word lhs, Test test, Word rhs, int constant, String label) {
        if (rhs == null && constant == 0 && test != LO && test != HS) {
            emit("MOV.S R0, " + reg(lhs));
        } else if (rhs == null && (test == LO || test == HS) && Integer.bitCount(constant) == 1) {
            emit("MOV.S R0, " + reg(lhs) + ", LSR #" + Integer.numberOfTrailingZeros(constant));
            emit((test == LO ? "BEQ " : "BNE ") + label);
            return;
        } else {
            String right = operand(rhs, constant);
            if (target.bits() == 32) {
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
