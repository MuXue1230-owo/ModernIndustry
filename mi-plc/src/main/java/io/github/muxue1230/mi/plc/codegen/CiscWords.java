package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;

import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Test.*;
import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Word.*;

/** 用调用者提供的第一个 4 B 实参槽返回完整结果，累加器同时返回低 W 位。 */
final class CiscWords extends WordAssembly {
    private static final int FRAME = Word.values().length * 4;
    private final int bits, width, arg;
    private final String sp, ax, cx, dx;

    CiscWords(Target target) {
        super(target);
        bits = target.bits();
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

    @Override void enter(boolean binary) {
        // Mode 0 的 PUSH/POP 步长为 2，SP 只能用作地址基址。
        if (bits == 8) for (int i = 0; i < FRAME; i += 2) emit("PUSH AL");
        else emit("SUB " + sp + ", " + FRAME);
        transfer(A.ordinal() * 4, arg);
        if (binary) transfer(B.ordinal() * 4, arg + 4);
    }

    @Override void finish() {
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

    @Override void bitClear(Word src, int index, String label) {
        load(cell(src, 0));
        emit("AND " + ax + ", " + (1 << index));
        emit("JE " + label);
    }

    @Override void lowClear(Word src, int count, String label) {
        load(cell(src, 0));
        if (count > bits) emit("OR " + ax + ", " + cell(src, 1));
        else emit("AND " + ax + ", " + ((1 << count) - 1));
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

    @Override void branch(Word lhs, Test test, Word rhs, int constant, String label) {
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
