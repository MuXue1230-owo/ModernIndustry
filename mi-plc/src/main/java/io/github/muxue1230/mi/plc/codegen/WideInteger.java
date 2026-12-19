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

    static ObjectFile build(Target target, Set<Op> required) {
        WordAssembly w = target.isa() == Target.Isa.RISC ? new RiscWords(target) : new CiscWords(target);
        for (var op : EnumSet.copyOf(required)) {
            w.entry(symbol(op));
            w.enter(true);
            switch (op) {
                case MUL -> product(w);
                case DIV, MOD -> divide(w, op == Op.MOD);
                default -> throw new IllegalArgumentException(op.name());
            }
            w.finish();
        }
        return Assembler.assemble(target, "wide." + target.isa().sourceExtension, w.source());
    }

    private static void product(WordAssembly w) {
        String loop = w.label(), next = w.label();
        w.set(M, 0);
        w.set(P, 32);
        w.mark(loop);
        w.odd(B, false, next);
        w.add(M, A);
        w.mark(next);
        w.shift(A, A, 1);
        w.shift(B, B, -1);
        w.countDown(P, loop);
        w.copy(A, M);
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

    private static void divide(WordAssembly w, boolean mod) {
        String ok = w.label(), loop = w.label(), zero = w.label(), skip = w.label(), finish = w.label();
        w.branch(B, NE, 0, ok);
        w.fault(0xf1);
        w.mark(ok);
        magnitude(w, A, S);
        magnitude(w, B, T);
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
        if (mod) {
            w.copy(A, M);
            w.branch(S, EQ, 0, finish);
        } else w.branch(S, EQ, T, finish);
        w.set(N, 0);
        w.sub(N, A);
        w.copy(A, N);
        w.mark(finish);
    }
}
