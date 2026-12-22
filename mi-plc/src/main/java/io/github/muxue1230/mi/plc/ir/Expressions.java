package io.github.muxue1230.mi.plc.ir;

import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar.Type;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.frontend.ParsedProgram.*;
import static io.github.muxue1230.mi.plc.ir.IrCompiler.*;
import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;

/** Expressions lower into three-address operations. Branches preserve the lazy arms of IF, SEL and MUX. */
class Expressions {
    final IrCompiler c;
    final StStrings strings = new StStrings(this);
    final ParsedProgram p;
    final List<Line> code = new ArrayList<>();
    final Map<String, Slot> locals = new LinkedHashMap<>();
    Span at = Span.UNKNOWN;
    int frame, peak;
    private int labels;

    Expressions(IrCompiler compiler) { c = compiler; p = compiler.p; }

    final Span origin(Object node) {
        var position = c.source.at(node);
        return position == Span.UNKNOWN ? at : position;
    }

    final void emit(Instruction op) { code.add(new Line(at, op)); }
    final int label() { return ++labels; }
    final void place(int label) { emit(new Label(label)); }
    final void jump(int label) { emit(new Jump(label)); }
    final void branch(Value value, boolean when, int target) {
        var bit = cast(value, BOOL);
        if (bit instanceof Literal literal) {
            if ((literal.bits() != 0) == when) jump(target);
        } else emit(new Branch(bit, when, target));
    }

    final Slot temp(Type type) {
        var slot = new Slot(Space.FRAME, frame, type, 4);
        frame += 4;
        peak = Math.max(frame, peak);
        return slot;
    }

    final Literal number(double n, Type type) { return c.literal(n, type, at); }
    final Literal bit(boolean v) { return new Literal(new Scalar(BOOL, v ? 1 : 0)); }

    final Value freeze(Value value) {
        if (value instanceof Literal) return value;
        Slot tmp = temp(value.type());
        assign(tmp, value);
        return tmp;
    }

    final void assign(Slot dst, Value value) {
        Value v = cast(value, dst.type());
        if (v instanceof Literal literal) c.validateOutput(dst, literal, at);
        if (!dst.equals(v)) emit(new Compute(MOVE, dst, v, null));
    }

    private static boolean opaque(Type t) { return t == ID || t == ORDER_HANDLE || t == ADDRESS; }

    final Value cast(Value value, Type to) {
        Type from = value.type();
        if (to == null || from == to) return value;
        if (to == BOOL) {
            if (value instanceof Literal l) return bit(from == REAL ? l.value().asReal() != 0 : l.bits() != 0);
            return op(TRUTH, BOOL, value, null);
        }
        if (opaque(from) || opaque(to)) throw error(at, "conversion", from, to);
        if (value instanceof Literal l) {
            if (from == REAL) return number(l.value().asReal(), to);
            return number(l.bits(), to);
        }
        if (to == REAL) return op(TO_REAL, REAL, value, null);
        if (from == REAL) {
            if (to != INT) throw error(at, "conversion", from, to);
            c.warnings.add(at.diagnostic("mi.warning.ir.narrow", to));
            return op(TO_INT, to, value, null);
        }
        Slot slot = (Slot) value;
        if (slot.bytes() == 1) return op(MOVE, to, slot, null);
        return new Slot(slot.space(), slot.offset(), to, 4);
    }

    final Value op(Op op, Type result, Value a, Value b) {
        Slot slot = temp(result);
        emit(new Compute(op, slot, a, b));
        return slot;
    }

    final Value compare(Op op, Value a, Value b) {
        if (a.type() != b.type()) throw error(at, "conversion", a.type(), b.type());
        return op(op, BOOL, a, b);
    }

    final Slot resolve(Ref r, boolean write) {
        String key = r.key();
        if (strings.lookup(r, false) != null) throw error(origin(r), "string_value", key);
        if (r.field() == null) {
            var local = locals.get(upper(r.name()));
            if (local != null) return local;
            if (c.constants.containsKey(key)) throw error(origin(r), "read_only", key);
        }
        Slot slot = c.symbols.get(key);
        if (slot == null && r.field() != null && c.commands.containsKey(r.name())) {
            slot = c.commandResult(r.name(), r.field(), origin(r));
        }
        if (slot != null) {
            if (write && c.readOnly.contains(key)) throw error(origin(r), "read_only", key);
            return slot;
        }
        if (c.arrays.containsKey(r.name()) || c.bases.containsKey(r.name()) || c.tasks.containsKey(upper(r.name()))) {
            throw error(origin(r), "member", key);
        }
        return c.io(r.name(), r.field(), write, origin(r));
    }

    final Array array(Expr ref) {
        if (ref instanceof Ref r && r.index() == null && r.field() == null) {
            var a = c.arrays.get(r.name());
            if (a != null) return a;
        }
        throw error(origin(ref), "array", ref);
    }

    final Value index(Expr expr) {
        Value v = value(expr, INT);
        if (v.type() == REAL) {
            if (v instanceof Literal l) return number(Math.rint(l.value().asReal()), INT);
            return op(TO_INT, INT, op(ROUND, REAL, v, null), null);
        }
        return cast(v, INT);
    }

    final Value value(Expr expr) { return value(expr, null); }

    final Value value(Expr expr, Type expected) {
        Span previous = at;
        at = origin(expr);
        Value v = switch (expr) {
            case Num n -> literal(n.value(), expected);
            case Str ignored -> throw error(at, "string_value", "STRING");
            case Ref r -> read(r);
            case Unary u -> unary(u, expected);
            case Binary b -> binary(b, expected);
            case Fn function -> builtin(function, expected);
            case UserCallExpr call -> invoke(call);
        };
        at = previous;
        return v;
    }

    private Value literal(double n, Type expected) {
        if (expected == BOOL && (n == 0 || n == 1)) return bit(n == 1);
        return number(n, expected == null || expected == BOOL || n != Math.rint(n) ? REAL : expected);
    }

    private Value read(Ref r) {
        if (r.index() != null) {
            strings.checkIndex(r);
            var array = c.arrays.get(r.name());
            Slot result = temp(array.first().type());
            emit(new Load(result, array, index(r.index())));
            return result;
        }
        if (r.field() == null && !locals.containsKey(upper(r.name()))) {
            Literal constant = c.constants.get(r.name());
            if (constant != null) return constant;
        }
        var slot = resolve(r, false);
        if ("ET".equals(r.field()) && c.builtins.containsKey(r.name())) {
            return op(DIV, REAL, cast(slot, REAL), number(1000, REAL));
        }
        return slot;
    }

    private Value unary(Unary u, Type expected) {
        if (u.op().equals("NOT")) return op(NOT, BOOL, cast(value(u.e(), BOOL), BOOL), null);
        if (u.e() instanceof Num n) return literal(-n.value(), expected);
        Value a = value(u.e(), expected);
        Type type = a.type() == REAL ? REAL : INT;
        return op(NEG, type, cast(a, type), null);
    }

    private static boolean integralLiteral(Expr e) {
        if (e instanceof Unary u && u.op().equals("-")) e = u.e();
        return e instanceof Num n && n.value() == Math.rint(n.value());
    }

    private Value binary(Binary b, Type expected) {
        Op op = switch (b.op()) {
            case "+" -> ADD; case "-" -> SUB; case "*" -> MUL; case "/" -> DIV; case "%" -> MOD;
            case "=" -> EQ; case "<>" -> NE; case "<" -> LT; case "<=" -> LE; case ">" -> GT; case ">=" -> GE;
            case "AND" -> AND; case "OR" -> OR; case "XOR" -> XOR;
            default -> throw error(at, "operator", b.op());
        };
        boolean logic = op == AND || op == OR || op == XOR;
        boolean comparison = switch (op) { case EQ, NE, LT, LE, GT, GE -> true; default -> false; };
        if (comparison && (strings.isText(b.a()) || strings.isText(b.b()))) return strings.compare(b, op);
        Type hint = logic ? BOOL : comparison || expected == BOOL ? null : expected;
        // Delay choosing the type of an integer literal on the left, especially near 2^24.
        boolean literalFirst = integralLiteral(b.a()) && !integralLiteral(b.b());
        Value a = literalFirst ? null : value(b.a(), hint);
        if (a instanceof Slot && mayCall(b.b())) a = freeze(a);
        Value right = value(b.b(), a == null || logic ? hint : a.type());
        if (literalFirst) a = value(b.a(), right.type());
        if (logic) return op(op, BOOL, cast(a, BOOL), cast(right, BOOL));
        if (opaque(a.type()) || opaque(right.type())) {
            if (!comparison || a.type() != right.type()) throw error(at, "conversion", a.type(), right.type());
            return compare(op, a, right);
        }
        Type type = a.type() == REAL || right.type() == REAL ? REAL : INT;
        return op(op, comparison ? BOOL : type, cast(a, type), cast(right, type));
    }

    final boolean mayCall(Expr e) {
        return switch (e) {
            case UserCallExpr ignored -> true;
            case Fn f -> f.name().equals("ARR_COPY") || f.args().stream().anyMatch(this::mayCall);
            case Binary b -> mayCall(b.a()) || mayCall(b.b());
            case Unary u -> mayCall(u.e());
            case Ref r -> r.index() != null && mayCall(r.index());
            default -> false;
        };
    }

    private Value builtin(Fn fn, Type expected) {
        var args = fn.args();
        return switch (fn.name()) {
            case "IF", "SEL" -> {
                boolean sel = fn.name().equals("SEL");
                int otherwise = label(), end = label();
                branch(value(args.getFirst(), BOOL), sel, otherwise);
                Value first = value(args.get(1), expected);
                Slot result = temp(expected != null ? expected : first.type());
                assign(result, first);
                jump(end);
                place(otherwise);
                assign(result, value(args.get(2), result.type()));
                place(end);
                yield result;
            }
            case "MUX" -> {
                Value key = freeze(cast(value(args.getFirst(), INT), INT));
                Slot result = temp(expected == null ? REAL : expected);
                int end = label();
                for (int k = 1; k < args.size(); k++) {
                    int next = label();
                    branch(compare(EQ, key, number(k - 1, INT)), false, next);
                    assign(result, value(args.get(k), result.type()));
                    jump(end);
                    place(next);
                }
                assign(result, number(0, result.type()));
                place(end);
                yield result;
            }
            case "LEN", "FIND", "CODE_AT" -> strings.scalar(fn);
            case "CHR", "MID", "CONCAT", "LEFT", "RIGHT" -> throw error(at, "string_value", fn.name());
            case "INT_TO_REAL" -> cast(value(args.getFirst(), INT), REAL);
            case "REAL_TO_INT" -> op(TO_INT, INT, op(ROUND, REAL, cast(value(args.getFirst(), REAL), REAL), null), null);
            case "ABS" -> {
                Value x = value(args.getFirst(), expected);
                Type t = x.type() == REAL ? REAL : INT;
                yield op(ABS, t, cast(x, t), null);
            }
            case "SQRT", "ROUND", "FLOOR", "CEIL" -> {
                Value x = cast(value(args.getFirst(), REAL), REAL);
                yield switch (fn.name()) {
                    case "SQRT" -> op(SQRT, REAL, x, null);
                    case "ROUND" -> op(ROUND, REAL, x, null);
                    default -> {
                        // A binary32 with a fractional part is small enough for exact +/-1 here.
                        boolean floor = fn.name().equals("FLOOR");
                        Slot rounded = (Slot) op(ROUND, REAL, x, null);
                        int end = label();
                        branch(compare(floor ? GT : LT, rounded, x), false, end);
                        emit(new Compute(floor ? SUB : ADD, rounded, rounded, number(1, REAL)));
                        place(end);
                        yield rounded;
                    }
                };
            }
            case "MIN", "MAX", "LIMIT" -> {
                Value first = value(args.getFirst(), expected);
                Type t = first.type() == REAL ? REAL : INT;
                Slot result = temp(t);
                if ("LIMIT".equals(fn.name())) {
                    Value lo = freeze(cast(first, t));
                    Value hi = freeze(cast(value(args.get(2), t), t));
                    assign(result, value(args.get(1), t));
                    extremum(result, hi, LT);
                    extremum(result, lo, GT);
                } else {
                    assign(result, first);
                    for (int i = 1; i < args.size(); i++) {
                        extremum(result, cast(value(args.get(i), t), t), fn.name().equals("MAX") ? GT : LT);
                    }
                }
                yield result;
            }
            case "SCALE" -> {
                String id = "$scale" + c.bases.size();
                var base = c.scratch(id, BlockLayout.SCALE.bytes, at);
                int i = 0;
                for (var pin : BlockLayout.SCALE.pins) {
                    if (pin.input()) assign(pin.slot(base), value(args.get(i++), REAL));
                }
                emit(new Industrial("SCALE", base.offset()));
                yield BlockLayout.SCALE.pins.getLast().slot(base);
            }
            case "ARR_SUM", "ARR_FIND", "ARR_COPY" -> arrayOperation(fn);
            default -> throw error(at, "function", fn.name());
        };
    }

    private void extremum(Slot current, Value candidate, Op condition) {
        int done = label();
        branch(compare(condition, candidate, current), false, done);
        assign(current, candidate);
        place(done);
    }

    private Value arrayOperation(Fn fn) {
        BlockOp operation = BlockOp.valueOf(fn.name().substring(4));
        List<Expr> a = fn.args();
        boolean copy = operation == BlockOp.COPY;
        Array dest = copy ? array(a.getFirst()) : null;
        Array source = array(a.get(copy ? 2 : 0));
        Type element = source.first().type();
        if (copy && dest.first().type() != element) throw error(at, "array_type", fn.name());
        if (operation == BlockOp.SUM && opaque(element)) throw error(at, "array_type", fn.name());
        Value arg = copy ? freeze(index(a.get(1))) : null;
        Value start = freeze(index(a.get(copy ? 3 : 1)));
        Value count = freeze(index(a.get(copy ? 4 : 2)));
        if (operation == BlockOp.FIND) arg = cast(value(a.get(3), element), element);
        Slot result = temp(switch (operation) {
            case COPY -> COUNTER;
            case FIND -> INDEX;
            case SUM -> element == REAL ? REAL : INT;
        });
        emit(new Block(operation, result, source, start, count, dest, arg));
        return result;
    }

    private Value invoke(UserCallExpr call) {
        if (strings.isText(call)) throw error(at, "string_value", call.name());
        return invoke(call, null);
    }

    final Slot invoke(UserCallExpr call, Array destination) {
        var function = p.functions().get(call.name());
        if (function == null) throw error(at, "function", call.name());
        var types = c.definitions.get(call.name());
        var args = new ArrayList<Value>();
        checkArguments(function.inputs(), call.positionalArgs(), call.namedArgs());
        if (destination != null) args.add(strings.address(destination));
        for (int i = 0; i < function.inputs().size(); i++) {
            String key = upper(function.inputs().get(i));
            var input = types.get(key);
            var actual = argument(key, i, call.positionalArgs(), call.namedArgs());
            if (input.text() != null) {
                var text = actual == null ? new Str(input.text().initial()) : actual;
                args.add(strings.address(strings.snapshot(text, input.text().capacity())));
            } else {
                Type t = type(input);
                args.add(actual == null ? number(input.initial(), t) : freeze(cast(value(actual, t), t)));
            }
        }
        Slot result = destination == null ? temp(type(types.get(call.name()))) : null;
        call("fn:" + call.name(), args, result);
        return result;
    }

    final void checkArguments(List<String> formal, List<Expr> positional, Map<String, Expr> named) {
        if (positional.size() > formal.size()) throw error(at, "arguments", formal.size());
        for (String name : named.keySet()) {
            int i = 0;
            while (i < formal.size() && !formal.get(i).equalsIgnoreCase(name)) i++;
            if (i == formal.size() || i < positional.size()) throw error(at, "argument", name);
        }
    }

    final Expr argument(String key, int i, List<Expr> positional, Map<String, Expr> named) {
        return i < positional.size() ? positional.get(i) : named.get(key);
    }

    final void call(String callee, List<Value> args, Slot result) {
        emit(new Boundary(Reason.CALL));
        emit(new Invoke(callee, args, result));
        emit(new Boundary(Reason.RETURN));
    }
}
