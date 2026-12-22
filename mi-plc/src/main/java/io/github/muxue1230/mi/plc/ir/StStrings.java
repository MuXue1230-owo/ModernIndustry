package io.github.muxue1230.mi.plc.ir;

import io.github.muxue1230.mi.plc.frontend.SourceInfo.Text;
import io.github.muxue1230.mi.plc.ir.MiIr.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.frontend.ParsedProgram.*;
import static io.github.muxue1230.mi.plc.ir.IrCompiler.*;
import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;

/**
 * Bounded ST strings lower to ordinary word loads, stores, branches and calls.
 * Word zero is the length. Positions one through N hold Unicode scalar values.
 * A caller owns all argument and result buffers. No pointer survives a call.
 */
final class StStrings {
    private final Expressions e;
    final Map<String, Array> locals = new LinkedHashMap<>();

    StStrings(Expressions expressions) { e = expressions; }

    Array lookup(Ref ref, boolean write) {
        if (ref.index() != null) return null;
        if (ref.field() == null) {
            String key = upper(ref.name());
            if (e.locals.containsKey(key)) return null;
            var local = locals.get(key);
            if (local != null) return local;
        }
        var text = e.c.texts.get(ref.key());
        if (text != null && write && e.c.readOnly.contains(ref.key())) throw error(e.at, "read_only", ref.key());
        return text;
    }

    void checkIndex(Ref r) {
        if (locals.containsKey(upper(r.name()))) throw error(e.origin(r), "string_index", r.name());
    }

    boolean isText(Expr expr) {
        return switch (expr) {
            case Str ignored -> true;
            case Ref r -> lookup(r, false) != null;
            case UserCallExpr fn -> {
                var result = e.c.definitions.getOrDefault(fn.name(), Map.of()).get(fn.name());
                yield result != null && result.text() != null;
            }
            case Fn f -> switch (f.name()) {
                case "CHR", "CONCAT", "LEFT", "RIGHT", "MID" -> true;
                case "IF", "SEL" -> isText(f.args().get(1)) || isText(f.args().get(2));
                default -> false;
            };
            case Binary b -> b.op().equals("+") && (isText(b.a()) || isText(b.b()));
            default -> false;
        };
    }

    Array buffer(int capacity) {
        var first = e.temp(INT);
        e.frame += 4 * capacity;
        e.peak = Math.max(e.frame, e.peak);
        return new Array(first, 0, capacity + 1);
    }

    private Literal num(int n) { return e.number(n, INT); }
    private Value add(Value a, Value b) { return e.op(ADD, INT, a, b); }
    private Value sub(Value a, Value b) { return e.op(SUB, INT, a, b); }
    private void increment(Slot i) { e.emit(new Compute(ADD, i, i, num(1))); }

    private Slot read(Array a, Value index) {
        var dst = e.temp(INT);
        e.emit(new Load(dst, a, index));
        return dst;
    }

    private Slot length(Array a) {
        // Retained data, debug writes or user firmware can change a length between scans.
        if (a.first().space() != Space.FRAME) e.emit(new Bounds(a.first(), a.count()));
        return a.first();
    }

    private void loop(int label) {
        e.emit(new Boundary(Reason.LOOP));
        e.jump(label);
    }

    Slot address(Array text) {
        Slot addr = e.temp(ADDRESS);
        e.emit(new Address(addr, text.first()));
        return addr;
    }

    /** Copy a value between the private callee frame and a caller-owned argument or result. */
    void transfer(Slot pointer, Array local, boolean input) {
        int mark = e.frame;
        var n = local.first();
        if (input) e.emit(new Indirect(pointer, 4, false, n, null));
        e.emit(new Bounds(n, local.count()));
        var cursor = e.temp(ADDRESS);
        e.assign(cursor, pointer);
        var i = e.temp(INT);
        e.assign(i, num(1));
        int head = e.label(), end = e.label();
        e.place(head);
        e.branch(e.compare(GT, i, n), true, end);
        e.emit(new Compute(ADD, cursor, cursor, num(4)));
        if (input) {
            var ch = e.temp(INT);
            e.emit(new Indirect(cursor, 4, false, ch, null));
            e.emit(new Store(local, i, ch));
        } else e.emit(new Indirect(cursor, 4, false, null, read(local, i)));
        increment(i);
        loop(head);
        e.place(end);
        if (!input) e.emit(new Indirect(pointer, 4, false, null, n));
        e.frame = mark;
    }

    void initialize(Array dst, String literal) {
        int[] chars = literal.codePoints().toArray();
        if (chars.length >= dst.count()) throw error(e.at, "string_overflow", dst.count() - 1);
        for (int i = 0; i < chars.length; i++) {
            if (chars[i] >= 0xd800 && chars[i] <= 0xdfff) throw error(e.at, "string_code");
            e.assign(dst.element(i + 1), num(chars[i]));
        }
        e.assign(dst.first(), num(chars.length));
    }

    void write(Array dst, Expr expr) {
        var previous = e.at;
        e.at = e.origin(expr);
        if (expr instanceof Str s) initialize(dst, s.value());
        else if (expr instanceof UserCallExpr call && isText(call)
                && e.c.definitions.get(call.name()).get(call.name()).text().capacity() <= dst.count() - 1
                && dst.first().space() == Space.FRAME) {
            e.invoke(call, dst);
        } else if (expr instanceof Fn f && (f.name().equals("SEL") || f.name().equals("IF"))) {
            int otherwise = e.label(), end = e.label();
            e.branch(e.value(f.args().getFirst(), BOOL), f.name().equals("SEL"), otherwise);
            write(dst, f.args().get(1));
            e.jump(end);
            e.place(otherwise);
            write(dst, f.args().get(2));
            e.place(end);
        } else copy(dst, evaluate(expr));
        e.at = previous;
    }

    Array snapshot(Expr expr, int capacity) {
        var result = buffer(capacity);
        int mark = e.frame;
        write(result, expr);
        e.frame = mark;
        return result;
    }

    void copy(Array dst, Array src) {
        if (dst.equals(src)) return;
        var length = length(src);
        if (src.count() > dst.count()) e.emit(new Bounds(length, dst.count()));
        move(dst, null, src, null, length);
        e.assign(dst.first(), length);
    }

    /** Loops also serve as preemption points in background tasks. Offsets are zero-based. */
    private void move(Array dst, Value to, Array src, Value from, Value count) {
        e.emit(new TextCopy(dst, to, src, from, count));
    }

    private Array evaluate(Expr expr) {
        var previous = e.at;
        e.at = e.origin(expr);
        Array result = null;
        if (expr instanceof Ref r) result = lookup(r, false);
        else if (expr instanceof Str s) {
            int n = s.value().codePointCount(0, s.value().length());
            if (n > Text.MAX) throw error(e.at, "string_overflow", Text.MAX);
            result = snapshot(expr, n);
        } else if (expr instanceof UserCallExpr call && isText(call)) {
            result = snapshot(call, e.c.definitions.get(call.name()).get(call.name()).text().capacity());
        } else if (expr instanceof Binary b && b.op().equals("+")) {
            result = concat(List.of(b.a(), b.b()));
        } else if (expr instanceof Fn f) {
            result = switch (f.name()) {
                case "CONCAT" -> concat(f.args());
                case "LEFT", "RIGHT", "MID" -> slice(f);
                case "CHR" -> character(f.args().getFirst());
                case "IF", "SEL" -> snapshot(f, Text.MAX);
                default -> null;
            };
        }
        if (result == null) throw error(e.at, "string_required");
        e.at = previous;
        return result;
    }

    /** Read the left operand before any later expression that may call user code. */
    private Array operand(Expr expr, boolean freeze) {
        Array value = evaluate(expr);
        if (!freeze || value.first().space() == Space.FRAME) return value;
        Array saved = buffer(value.count() - 1);
        copy(saved, value);
        return saved;
    }

    private Array concat(List<Expr> args) {
        int lastCall = -1;
        for (int i = 0; i < args.size(); i++) if (e.mayCall(args.get(i))) lastCall = i;
        int capacity = 0;
        var parts = new java.util.ArrayList<Array>();
        for (int i = 0; i < args.size(); i++) {
            Array a = operand(args.get(i), i < lastCall);
            capacity = Math.min(Text.MAX, capacity + a.count() - 1);
            parts.add(a);
        }
        Array result = buffer(capacity);
        e.assign(result.first(), num(0));
        for (Array source : parts) {
            var n = length(source);
            var size = add(result.first(), n);
            e.emit(new Bounds(size, result.count()));
            move(result, result.first(), source, null, n);
            e.assign(result.first(), size);
        }
        return result;
    }

    private Slot clipped(Value n, Value limit) {
        Slot count = e.temp(INT);
        e.assign(count, num(0));
        int end = e.label();
        e.branch(e.compare(LE, n, num(0)), true, end);
        e.assign(count, limit);
        e.branch(e.compare(GE, n, limit), true, end);
        e.assign(count, n);
        e.place(end);
        return count;
    }

    private Array slice(Fn f) {
        var args = f.args();
        boolean mid = f.name().equals("MID");
        var source = operand(args.getFirst(), e.mayCall(args.get(1)) || mid && e.mayCall(args.get(2)));
        var requested = e.freeze(e.index(args.get(1)));
        var n = length(source);
        Array result = buffer(source.count() - 1);
        Value offset = null, available = n;
        int end = e.label();
        if (mid) {
            var start = e.index(args.get(2));
            e.assign(result.first(), num(0));
            e.branch(e.compare(LE, start, num(0)), true, end);
            e.branch(e.compare(GT, start, n), true, end);
            offset = sub(start, num(1));
            available = sub(n, offset);
        }
        Slot count = clipped(requested, available);
        if (f.name().equals("RIGHT")) offset = sub(n, count);
        move(result, null, source, offset, count);
        e.assign(result.first(), count);
        e.place(end);
        return result;
    }

    private Array character(Expr expr) {
        Value code = e.index(expr);
        if (code instanceof Literal n && (n.bits() < 0 || n.bits() > 0x10ffff
                || n.bits() >= 0xd800 && n.bits() <= 0xdfff)) throw error(e.at, "string_code");
        e.emit(new Bounds(code, 0x110000));
        int valid = e.label();
        e.branch(e.compare(LT, code, num(0xd800)), true, valid);
        e.branch(e.compare(GT, code, num(0xdfff)), true, valid);
        e.emit(new Bounds(num(1), 1));
        e.place(valid);
        Array result = buffer(1);
        e.assign(result.element(1), code);
        e.assign(result.first(), num(1));
        return result;
    }

    Value scalar(Fn f) {
        var args = f.args();
        var a = operand(args.getFirst(), args.size() > 1 && e.mayCall(args.get(1)));
        if (f.name().equals("LEN")) return length(a);
        if (f.name().equals("FIND")) return find(a, evaluate(args.get(1)));
        var n = length(a);
        Value i = e.index(args.get(1));
        Slot result = e.temp(INT);
        e.assign(result, num(0));
        int end = e.label();
        e.branch(e.compare(LE, i, num(0)), true, end);
        e.branch(e.compare(GT, i, n), true, end);
        // Even a constant invalid position is a miss, not an out-of-bounds load.
        var pos = e.temp(INT);
        e.assign(pos, i);
        e.emit(new Load(result, a, pos));
        e.place(end);
        return result;
    }

    private Value find(Array haystack, Array needle) {
        var n = length(haystack);
        var m = length(needle);
        Slot result = e.temp(INT), i = e.temp(INT), j = e.temp(INT);
        e.assign(result, num(0));
        e.assign(i, num(0));
        var last = sub(n, m);
        int head = e.label(), test = e.label(), next = e.label(), found = e.label(), end = e.label();
        e.place(head);
        e.branch(e.compare(GT, i, last), true, end);
        e.assign(j, num(1));
        e.place(test);
        e.branch(e.compare(GT, j, m), true, found);
        e.branch(e.compare(NE, read(haystack, add(i, j)), read(needle, j)), true, next);
        increment(j);
        loop(test);
        e.place(next);
        increment(i);
        loop(head);
        e.place(found);
        e.assign(result, add(i, num(1)));
        e.place(end);
        return result;
    }

    Value compare(Binary b, Op op) {
        Array a = operand(b.a(), e.mayCall(b.b())), other = evaluate(b.b());
        var n = length(a);
        var m = length(other);
        Slot i = e.temp(INT), result = e.temp(BOOL);
        int head = e.label(), size = e.label(), end = e.label();
        e.assign(i, num(1));
        e.place(head);
        e.branch(e.compare(GT, i, n), true, size);
        e.branch(e.compare(GT, i, m), true, size);
        var left = read(a, i);
        var right = read(other, i);
        e.assign(result, e.compare(op, left, right));
        e.branch(e.compare(NE, left, right), true, end);
        increment(i);
        loop(head);
        e.place(size);
        e.assign(result, e.compare(op, n, m));
        e.place(end);
        return result;
    }
}
