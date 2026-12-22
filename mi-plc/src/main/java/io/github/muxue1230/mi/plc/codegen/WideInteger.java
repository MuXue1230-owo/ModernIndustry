package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.ir.MiIr.Op;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.ObjectFile;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Test.*;
import static io.github.muxue1230.mi.plc.codegen.WordAssembly.Word.*;

/** Low 32 bits of a product and signed quotient/remainder on 8/16-bit ALUs. */
final class WideInteger {
    private WideInteger() {}

    static String symbol(Op op) { return "mi_i32_" + op.name().toLowerCase(Locale.ROOT); }

    static ObjectFile build(Target target, Set<Op> required, boolean paired, Set<String> entries) {
        WordAssembly w = target.isa() == Target.Isa.RISC ? new RiscWords(target) : new CiscWords(target, paired, entries);
        for (var op : EnumSet.copyOf(required)) {
            w.entry(symbol(op));
            w.enter(true);
            switch (op) {
                case MUL -> product(w);
                case DIV, MOD, UDIV, UMOD -> divide(w, op == Op.MOD || op == Op.UMOD, op == Op.DIV || op == Op.MOD);
                case SHL, SHR, SAR -> shift(w, op);
                default -> throw new IllegalArgumentException(op.name());
            }
            w.finish();
        }
        return Assembler.assemble(target, "wide." + target.isa().sourceExtension, w.source());
    }

    private static void product(WordAssembly w) {
        String loop = w.label(), next = w.label(), done = w.label();
        if (w.target.bits() == 8 && w instanceof RiscWords risc) risc.smallProduct(done);
        w.set(M, 0);
        w.mark(loop);
        w.odd(B, false, next);
        w.add(M, A);
        w.mark(next);
        w.shift(A, A, 1);
        w.shift(B, B, -1);
        // A logical shift clears even a negative multiplier within 32 iterations.
        w.branch(B, NE, 0, loop);
        w.copy(A, M);
        w.mark(done);
    }

    private static void magnitude(WordAssembly w, WordAssembly.Word x, WordAssembly.Word sign) {
        String nonnegative = w.label();
        w.set(sign, 0);
        w.branch(x, GE, 0, nonnegative);
        w.set(sign, 1);
        w.set(N, 0);
        w.sub(N, x);
        w.copy(x, N);
        w.mark(nonnegative);
    }

    private static void shift(WordAssembly w, Op op) {
        String ok = w.label(), loop = w.label(), end = w.label();
        w.branch(B, LO, 32, ok);
        w.fault(0xf3);
        w.mark(ok);
        w.branch(B, EQ, 0, end);
        w.mark(loop);
        if (op == Op.SAR) {
            String positive = w.label();
            w.copy(M, A);
            w.shift(A, A, -1);
            w.branch(M, GE, 0, positive);
            w.add(A, Integer.MIN_VALUE);
            w.mark(positive);
        } else w.shift(A, A, op == Op.SHL ? 1 : -1);
        w.countDown(B, loop);
        w.mark(end);
    }

    private static void divide(WordAssembly w, boolean mod, boolean signed) {
        String ok = w.label(), loop = w.label(), zero = w.label(), skip = w.label(), finish = w.label();
        w.branch(B, NE, 0, ok);
        w.fault(0xf1);
        w.mark(ok);
        if (signed) {
            magnitude(w, A, S);
            magnitude(w, B, T);
        }
        // Compare the full unsigned magnitudes before the native-width UDIV.
        // A narrow zero in the low half of a nonzero divisor must not trap.
        String wide = w.label(), smaller = w.label(), sign = w.label();
        int limit = 1 << w.target.bits();
        w.branch(A, HS, limit, wide);
        w.branch(B, HS, limit, smaller);
        w.divideLow(mod);
        w.jump(sign);
        w.mark(wide);
        w.branch(A, LO, B, smaller);
        // Skip leading zero quotient digits. If A >>> n < B then the high
        // 32-n bits of A are already the partial remainder. Feed only the
        // low n bits into the same restoring loop, even on an 8-bit ALU.
        for (int n = w.target.bits(); n < 32; n *= 2) {
            String next = w.label();
            w.shift(M, A, -n);
            w.branch(M, HS, B, next);
            if (n == 8 && w instanceof RiscWords risc) {
                String generic = w.label();
                w.branch(B, HS, 1 << 23, generic);
                risc.divideByteQuotient(mod);
                w.jump(sign);
                w.mark(generic);
            }
            w.shift(A, A, 32 - n);
            w.set(P, n);
            w.jump(loop);
            w.mark(next);
        }
        w.set(M, 0);
        w.set(P, 32);
        w.mark(loop);
        w.shift(M, M, 1);
        w.branch(A, GE, 0, zero);
        w.add(M, 1);
        w.mark(zero);
        w.shift(A, A, 1);
        w.branch(M, LO, B, skip);
        w.sub(M, B);
        w.add(A, 1);
        w.mark(skip);
        w.countDown(P, loop);
        if (mod) w.copy(A, M);
        w.jump(sign);
        w.mark(smaller);
        if (!mod) w.set(A, 0);
        w.mark(sign);
        if (!signed) return;
        if (mod) w.branch(S, EQ, 0, finish);
        else w.byteBranch(S, EQ, T, finish);
        w.set(N, 0);
        w.sub(N, A);
        w.copy(A, N);
        w.mark(finish);
    }
}
