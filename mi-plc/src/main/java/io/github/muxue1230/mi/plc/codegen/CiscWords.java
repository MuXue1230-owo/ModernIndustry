package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;

import java.util.Set;

import static io.github.muxue1230.mi.plc.codegen.CiscPairLoads.*;
import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Test.*;
import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Word.*;

/** 用调用者提供的第一个 4 B 实参槽返回完整结果，累加器同时返回低 W 位。 */
final class CiscWords extends WordAssembly {
    private static final int FRAME = Word.values().length * 4;
    private final int bits, width, arg;
    private final String sp, ax, cx, dx;

    private final boolean paired;
    private final Set<String> entries;

    static String pairedName(String name) { return name + "_regs"; }

    CiscWords(Target target, boolean paired, Set<String> entries) {
        super(target);
        bits = target.bits();
        if (paired && bits != 16) throw new IllegalArgumentException("Register pairs require CISC II");
        this.paired = paired;
        this.entries = entries;
        width = target.busBytes();
        arg = FRAME + target.stackBytes();
        sp = bits == 32 ? "ESP" : "SP";
        ax = register("A");
        cx = register("C");
        dx = register("D");
    }

    private String register(String stem) {
        return (bits == 32 ? "E" : "") + stem + (bits == 8 ? "L" : "X");
    }

    private String addr(int offset) { return "[" + sp + "+" + offset + "]"; }
    private String cell(Word v, int offset) { return addr(v.ordinal() * 4 + offset); }
    private String part(Word v, int value, int offset) {
        if (v != null) return cell(v, offset);
        return Integer.toString((value >>> (8 * offset)) & (-1 >>> (32 - bits)));
    }

    private void load(String value) { emit("MOV " + ax + ", " + value); }
    private void store(String where) { emit("MOV " + where + ", " + ax); }
    private void transfer(int dst, int src) {
        for (int i = 0; i < 4; i += width) {
            load(addr(src + i));
            store(addr(dst + i));
        }
    }

    private void readLeft() {
        emit("MOV AX, [DX]");
        emit("MOV DX, [DX+2]");
    }

    @Override void entry(String symbol) {
        if (!paired) {
            super.entry(symbol);
            return;
        }
        String a = name(symbol, LEFT), b = name(symbol, RIGHT), both = name(symbol, BOTH);
        boolean loadBoth = entries.contains(both), loadRight = entries.contains(b);
        if (entries.contains(a)) {
            super.entry(a);
            readLeft();
            if (loadBoth || loadRight) emit("JMP.S " + pairedName(symbol));
        }
        if (loadBoth) {
            super.entry(both);
            readLeft();
        }
        if (loadRight) super.entry(b);
        if (loadBoth || loadRight) {
            emit("MOV BX, [CX]");
            emit("MOV CX, [CX+2]");
        }
        super.entry(pairedName(symbol));
        if (symbol.equals(SoftFloat.Op.I2F.symbol())) smallInteger();
    }

    // Every unsigned 16-bit magnitude is exactly representable in binary32. Align
    // its leading bit with bit 15, then splice the two bytes across DX:AX. The
    // leading one supplies the last exponent unit. Wide values use the full packer.
    private void smallInteger() {
        String wide = label(), normalize = label(), ready = label(), done = label();
        emit("OR DX, DX");
        emit("JNE " + wide);
        emit("OR AX, AX");
        emit("JE " + done);
        emit("MOV CX, " + ((127 + 15 - 1) << 7));
        emit("CMP AX, 256");
        emit("JAE " + normalize);
        emit("MOV AH, AL");
        emit("XOR AL, AL");
        emit("SUB CX, 1024");
        mark(normalize);
        emit("OR AX, AX");
        emit("JL " + ready);
        emit("ADD AX, AX");
        emit("SUB CX, 128");
        jump(normalize);
        mark(ready);
        emit("MOV DL, AH");
        emit("MOV AH, AL");
        emit("XOR AL, AL");
        emit("ADD DX, CX");
        mark(done);
        emit("RET");
        mark(wide);
    }

    @Override void enter(boolean binary) {
        if (paired) {
            emit("SUB SP, " + FRAME);
            emit("MOV " + cell(A, 0) + ", AX");
            emit("MOV " + cell(A, 2) + ", DX");
            if (binary) {
                emit("MOV " + cell(B, 0) + ", BX");
                emit("MOV " + cell(B, 2) + ", CX");
            }
            return;
        }
        // Mode 0 的 PUSH/POP 步长为 2，SP 只能用作地址基址。
        if (bits == 8) for (int i = 0; i < FRAME; i += 2) emit("PUSH AL");
        else emit("SUB " + sp + ", " + FRAME);
        transfer(A.ordinal() * 4, arg);
        if (binary) transfer(B.ordinal() * 4, arg + 4);
    }

    @Override void finish() {
        if (paired) {
            emit("MOV AX, " + cell(A, 0));
            emit("MOV DX, " + cell(A, 2));
            emit("ADD SP, " + FRAME);
            emit("RET");
            return;
        }
        transfer(arg, A.ordinal() * 4);
        if (bits != 32) load(addr(arg));
        if (bits == 8) for (int i = 0; i < FRAME; i += 2) emit("POP CL");
        else emit("ADD " + sp + ", " + FRAME);
        emit("RET");
    }

    @Override void jump(String label) { emit("JMP " + label); }
    @Override void fault(int service) { emit("INT " + service); }

    @Override void set(Word dst, int value) {
        String last = null;
        for (int i = 0; i < 4; i += width) {
            String next = part(null, value, i);
            if (!next.equals(last)) load(next);
            store(cell(dst, i));
            last = next;
        }
    }

    @Override void copy(Word dst, Word src) { transfer(dst.ordinal() * 4, src.ordinal() * 4); }

    @Override void shift(Word dst, Word src, int left) {
        if (left == 1) {
            for (int i = 0; i < 4; i += width) {
                load(cell(src, i));
                emit((i == 0 ? "ADD " : "ADC ") + ax + ", " + ax);
                store(cell(dst, i));
            }
            return;
        }
        // 原地移位要从最先被移出的那一端写，避免覆盖下一个字的输入。
        int step = left > 0 ? -width : width;
        int n = Math.abs(left) % bits;
        for (int i = left > 0 ? 4 - width : 0; i >= 0 && i < 4; i += step) {
            int j = i - left / bits * width;
            if (j < 0 || j >= 4) load("0");
            else {
                load(cell(src, j));
                if (n != 0) {
                    emit("MOV " + cx + ", " + n);
                    emit((left > 0 ? "SHL " : "SHR ") + ax + ", " + cx);
                    int adjacent = j + step;
                    if (adjacent >= 0 && adjacent < 4) {
                        emit("MOV " + dx + ", " + cell(src, adjacent));
                        emit("MOV " + cx + ", " + (bits - n));
                        emit((left > 0 ? "SHR " : "SHL ") + dx + ", " + cx);
                        emit("OR " + ax + ", " + dx);
                    }
                }
            }
            store(cell(dst, i));
        }
    }

    @Override void low(Word dst, Word src, int mask) {
        load(cell(src, 0));
        emit("AND " + ax + ", " + mask);
        store(cell(dst, 0));
        if (bits != 32) load("0");
        for (int i = width; i < 4; i += width) store(cell(dst, i));
    }

    @Override void fraction(Word dst, Word raw) {
        // Little endian. Copy whole low lanes, mask the partial lane and zero any remainder.
        int top = 23 / bits * width;
        for (int i = 0; i <= top; i += width) {
            load(cell(raw, i));
            if (i == top) emit("AND " + ax + ", " + part(null, 0x7fffff, i));
            store(cell(dst, i));
        }
        if (bits == 8) {
            load("0");
            store(cell(dst, 3));
        }
    }

    @Override void hidden(Word fraction) {
        int offset = 23 / bits * width;
        load(cell(fraction, offset));
        emit("OR " + ax + ", " + part(null, 1 << 23, offset));
        store(cell(fraction, offset));
    }

    @Override void packFloat() {
        if (bits == 8) {
            super.packFloat();
            return;
        }
        // Both exponent and sign fit the high lane. The low lane is unchanged.
        int top = 4 - width;
        if (top > 0) {
            load(cell(M, 0));
            store(cell(A, 0));
        }
        String sign = label();
        load(cell(M, top));
        emit("CMP " + ax + ", " + part(null, 1 << 23, top));
        emit("JB " + sign); // Rounded subnormal has exponent zero.
        emit("AND " + ax + ", " + part(null, 0x7fffff, top));
        insertBits(E, bits - 9);
        mark(sign);
        insertBits(S, bits - 1);
        store(cell(A, top));
    }

    private void insertBits(Word value, int shift) {
        emit("MOV " + dx + ", " + cell(value, 0));
        emit("MOV " + cx + ", " + shift);
        emit("SHL " + dx + ", " + cx);
        emit("OR " + ax + ", " + dx);
    }

    @Override void odd(Word src, boolean expected, String label) {
        load(cell(src, 0));
        emit("AND " + ax + ", 1");
        emit((expected ? "JNE " : "JE ") + label);
    }

    @Override void countDown(Word counter, String loop) {
        load(cell(counter, 0));
        emit("DEC " + ax);
        store(cell(counter, 0));
        emit("JNE " + loop);
    }

    @Override void byteDifference(Word dst, Word lhs, Word rhs) {
        load(cell(lhs, 0));
        emit("SUB " + ax + ", " + cell(rhs, 0));
        store(cell(dst, 0));
        if (dst != lhs && dst != rhs && bits < 32) {
            load("0");
            for (int i = width; i < 4; i += width) store(cell(dst, i));
        }
    }

    @Override void divideLow(boolean remainder) {
        load(cell(A, 0));
        emit("UDIV " + ax + ", " + cell(B, 0));
        if (remainder) {
            emit("MUL " + ax + ", " + cell(B, 0));
            emit("SUB " + cell(A, 0) + ", " + ax);
        } else store(cell(A, 0));
    }

    @Override void bitClear(Word src, int index, String label) {
        load(cell(src, 0));
        emit("AND " + ax + ", " + (1 << index));
        emit("JE " + label);
    }

    @Override void lowClear(Word src, int count, String label) {
        int top = (count - 1) / bits * width;
        load(cell(src, top));
        int used = count - top * 8;
        if (used < bits || top == 0) emit("AND " + ax + ", " + (-1 >>> (32 - used)));
        for (int i = top - width; i >= 0; i -= width) emit("OR " + ax + ", " + cell(src, i));
        emit("JE " + label);
    }

    @Override void math(Word dst, boolean add, Word src, int constant) {
        for (int i = 0; i < 4; i += width) {
            String op = i == 0 ? (add ? "ADD" : "SUB") : (add ? "ADC" : "SBB");
            load(cell(dst, i));
            emit(op + " " + ax + ", " + part(src, constant, i));
            store(cell(dst, i));
        }
    }

    @Override void byteBranch(Word lhs, Test test, Word rhs, int constant, String label) {
        load(cell(lhs, 0));
        emit("CMP " + ax + ", " + part(rhs, constant, 0));
        emit(switch (test) {
            case EQ -> "JE ";
            case NE -> "JNE ";
            case LT, LO -> "JB ";
            case GE, HS -> "JAE ";
        } + label);
    }

    @Override void order(Word lhs, Word rhs, String less, String greater) {
        for (int i = 4 - width; i >= 0; i -= width) {
            load(cell(lhs, i));
            emit("CMP " + ax + ", " + cell(rhs, i));
            emit("JB " + less);
            emit("JA " + greater);
        }
    }

    @Override void branch(Word lhs, Test test, Word rhs, int constant, String label) {
        if (rhs == null && bits < 32 && (constant << bits) == 0 && test != EQ && test != NE) {
            // All lower words of the threshold are zero. A tie at the top
            // can never make the unsigned lower part less than zero.
            load(cell(lhs, 4 - width));
            emit("CMP " + ax + ", " + part(null, constant, 4 - width));
            emit(switch (test) {
                case LT -> "JL ";
                case GE -> "JGE ";
                case LO -> "JB ";
                case HS -> "JAE ";
                default -> throw new AssertionError(test);
            } + label);
            return;
        }
        String done = label();
        boolean less = test == LT || test == LO;
        for (int i = 4 - width; i >= 0; i -= width) {
            load(cell(lhs, i));
            emit("CMP " + ax + ", " + part(rhs, constant, i));
            if (test == EQ || test == NE) {
                if (i == 0 && test == EQ) emit("JE " + label);
                else emit("JNE " + (test == EQ ? done : label));
            } else {
                boolean signed = i == 4 - width && (test == LT || test == GE);
                if (i == 0) {
                    String cond = signed ? (less ? "JL " : "JGE ") : (less ? "JB " : "JAE ");
                    emit(cond + label);
                } else {
                    emit((signed ? "JL " : "JB ") + (less ? label : done));
                    emit((signed ? "JG " : "JA ") + (less ? done : label));
                }
            }
        }
        if (width < 4 && test != NE) mark(done);
    }
}
