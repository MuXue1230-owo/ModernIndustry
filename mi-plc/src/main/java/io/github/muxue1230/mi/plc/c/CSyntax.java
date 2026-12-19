package io.github.muxue1230.mi.plc.c;

import java.util.List;
import java.util.Map;

/** Source-level nodes. Selectors never consume these directly. */
final class CSyntax {
    private CSyntax() {}

    enum Storage { AUTO, STATIC, RETAIN, EXTERN, TYPEDEF }
    record Decl(CToken name, CType type, Storage storage, Initializer init) {}
    record Function(CToken name, CType result, List<Decl> params, boolean variadic, Block body) {}
    record Unit(List<Decl> variables, Map<String, Function> functions, int ticks) {}

    sealed interface Statement {
        CToken at();
    }
    record Block(CToken at, List<Statement> statements) implements Statement {}
    record Declarations(CToken at, List<Decl> variables) implements Statement {}
    record Evaluate(CToken at, Expr value) implements Statement {}
    record If(CToken at, Expr test, Statement yes, Statement no) implements Statement {}
    record Loop(CToken at, Statement init, Expr test, Expr step, Statement body, boolean post) implements Statement {}
    record Jump(CToken at, String label) implements Statement {}
    record Return(CToken at, Expr result) implements Statement {}
    record Switch(CToken at, Expr test, Statement body) implements Statement {}
    record Label(CToken at, String name, Integer number, Statement body) implements Statement {}

    sealed interface Initializer { CToken at(); }
    record Group(CToken at, List<Initializer> items) implements Initializer {}
    record Designated(CToken at, String field, int index, Initializer value) implements Initializer {}

    sealed interface Expr extends Initializer {}
    record Num(CToken at, CType type, int bits) implements Expr {
        static Num integer(CToken at, int bits) { return new Num(at, CType.I32, bits); }
    }
    record Name(CToken at) implements Expr {}
    record Text(CToken at, String content) implements Expr {}
    record Unary(CToken at, Expr child, boolean postfix) implements Expr {}
    record Binary(CToken at, Expr left, Expr right) implements Expr {}
    record Choose(CToken at, Expr condition, Expr yes, Expr no) implements Expr {}
    record Cast(CToken at, CType type, Expr child) implements Expr {}
    record Call(CToken at, List<Expr> args) implements Expr {}
    record Index(CToken at, Expr base, Expr offset) implements Expr {}
    record Member(CToken at, Expr base, CToken field) implements Expr {}
}
