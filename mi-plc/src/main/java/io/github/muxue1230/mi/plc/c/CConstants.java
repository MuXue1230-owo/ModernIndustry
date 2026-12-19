package io.github.muxue1230.mi.plc.c;

import java.util.Locale;

import static io.github.muxue1230.mi.plc.c.CSyntax.*;
import static io.github.muxue1230.mi.plc.c.CType.*;

/** Folding observes the same 32-bit data model as the selectors, including unsigned promotion. */
final class CConstants {
    private CConstants() {}

    static Num literal(CToken tok) {
        String s = tok.text().toLowerCase(Locale.ROOT);
        boolean hex = s.startsWith("0x");
        try {
            if (s.contains(".") || (hex ? s.contains("p") : s.contains("e"))) {
                if (s.endsWith("d")) throw tok.error("number", s);
                float f = Float.parseFloat(s);
                if (!Float.isFinite(f)) throw tok.error("range", s);
                return real(tok, f);
            }
            String raw = s.replaceFirst("(?:ul?|lu?)$", "");
            int base = hex ? 16 : s.startsWith("0b") ? 2 : s.startsWith("0") ? 8 : 10;
            long n = Long.parseLong(base == 16 || base == 2 ? raw.substring(2) : raw, base);
            if (n > 0xffffffffL) throw tok.error("range", s);
            return new Num(tok, s.contains("u") || n > Integer.MAX_VALUE ? U32 : I32, (int) n);
        } catch (NumberFormatException ex) {
            throw tok.error("number", s);
        }
    }

    static CType common(CType a, CType b) {
        if (a.real() || b.real()) return F32;
        if (a.ptr()) return a;
        if (b.ptr()) return b;
        return a.promote().unsigned() || b.promote().unsigned() ? U32 : I32;
    }

    static Num real(CToken token, float value) {
        return new Num(token, F32, Float.floatToRawIntBits(value));
    }

    private static float asFloat(Num value) {
        if (value.type().real()) return Float.intBitsToFloat(value.bits());
        return value.type().unsigned() ? Integer.toUnsignedLong(value.bits()) : value.bits();
    }

    static Num cast(CToken at, Num value, CType type) {
        if (type.real()) return real(at, asFloat(value));
        if (type.kind() == Kind.BOOL) return new Num(at, type, truth(value) ? 1 : 0);
        if (!type.scalar()) throw at.error("cast", type.kind().name());
        int n = value.type().real() ? (int) (long) asFloat(value) : value.bits();
        int shift = (4 - type.width()) * 8;
        return new Num(at, type, type.unsigned() ? (n << shift) >>> shift : (n << shift) >> shift);
    }

    static boolean truth(Num n) { return n.type().real() ? asFloat(n) != 0 : n.bits() != 0; }

    static Num unary(CToken op, Num a) {
        return switch (op.text()) {
            case "!" -> Num.integer(op, truth(a) ? 0 : 1);
            case "+" -> cast(op, a, a.type().promote());
            case "-" -> a.type().real() ? real(op, -asFloat(a)) : new Num(op, a.type().promote(), -a.bits());
            case "~" -> {
                if (!a.type().integer()) throw op.error("type", op.text());
                yield new Num(op, a.type().promote(), ~a.bits());
            }
            default -> throw op.error("constant", op.text());
        };
    }

    static Num binary(CToken op, Num a, Num b) {
        String name = op.text();
        if (name.equals("&&")) return Num.integer(op, truth(a) && truth(b) ? 1 : 0);
        if (name.equals("||")) return Num.integer(op, truth(a) || truth(b) ? 1 : 0);
        if (name.equals(",")) return b;
        CType type = common(a.type(), b.type());
        if (type.real()) {
            float x = asFloat(a), y = asFloat(b);
            if (y == 0 && name.equals("/")) throw op.error("zero", name);
            return switch (name) {
                case "+" -> real(op, x + y);
                case "-" -> real(op, x - y);
                case "*" -> real(op, x * y);
                case "/" -> real(op, x / y);
                case "==" -> Num.integer(op, x == y ? 1 : 0);
                case "!=" -> Num.integer(op, x != y ? 1 : 0);
                case ">" -> Num.integer(op, x > y ? 1 : 0);
                case "<" -> Num.integer(op, x < y ? 1 : 0);
                case ">=" -> Num.integer(op, x >= y ? 1 : 0);
                case "<=" -> Num.integer(op, x <= y ? 1 : 0);
                default -> throw op.error("type", name);
            };
        }
        boolean unsigned = type.unsigned() || type.ptr();
        int x = a.bits(), y = b.bits();
        int cmp = unsigned ? Integer.compareUnsigned(x, y) : Integer.compare(x, y);
        if (y == 0 && (name.equals("/") || name.equals("%"))) throw op.error("zero", name);
        return switch (name) {
            case "+" -> new Num(op, type, x + y);
            case "-" -> new Num(op, type, x - y);
            case "*" -> new Num(op, type, x * y);
            case "/" -> new Num(op, type, unsigned ? Integer.divideUnsigned(x, y) : x / y);
            case "%" -> new Num(op, type, unsigned ? Integer.remainderUnsigned(x, y) : x % y);
            case "&" -> new Num(op, type, x & y);
            case "|" -> new Num(op, type, x | y);
            case "^" -> new Num(op, type, x ^ y);
            case "<<" -> new Num(op, a.type().promote(), x << y);
            case ">>" -> new Num(op, a.type().promote(), a.type().promote().unsigned() ? x >>> y : x >> y);
            case "==" -> Num.integer(op, cmp == 0 ? 1 : 0);
            case "!=" -> Num.integer(op, cmp != 0 ? 1 : 0);
            case ">" -> Num.integer(op, cmp > 0 ? 1 : 0);
            case "<" -> Num.integer(op, cmp < 0 ? 1 : 0);
            case ">=" -> Num.integer(op, cmp >= 0 ? 1 : 0);
            case "<=" -> Num.integer(op, cmp <= 0 ? 1 : 0);
            default -> throw op.error("constant", name);
        };
    }

    static Num evaluate(Expr expr) {
        return switch (expr) {
            case Num n -> n;
            case Cast c -> cast(c.at(), evaluate(c.child()), c.type());
            case Unary u -> unary(u.at(), evaluate(u.child()));
            case Binary b -> {
                Num left = evaluate(b.left());
                if (b.at().is("&&") && !truth(left)) yield Num.integer(b.at(), 0);
                if (b.at().is("||") && truth(left)) yield Num.integer(b.at(), 1);
                yield binary(b.at(), left, evaluate(b.right()));
            }
            case Choose c -> evaluate(truth(evaluate(c.condition())) ? c.yes() : c.no());
            default -> throw expr.at().error("constant", expr.at().text());
        };
    }

    static int integer(Expr expr) {
        Num n = evaluate(expr);
        if (!n.type().integer()) throw expr.at().error("integer", expr.at().text());
        return n.bits();
    }
}
