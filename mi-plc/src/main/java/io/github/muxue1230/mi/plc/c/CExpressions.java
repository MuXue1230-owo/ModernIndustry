package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.c.CSyntax.Call;

import java.util.ArrayList;
import java.util.Set;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.c.CStorage.ObjectRef;
import static io.github.muxue1230.mi.plc.c.CSyntax.*;
import static io.github.muxue1230.mi.plc.c.CType.*;
import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;

/** Expressions lower left to right. Short-circuiting, conditional branches and sizeof preserve C side effects. */
abstract class CExpressions extends CEmitter {
    private static final Set<String> POINTS = Set.of("mi_valid", "mi_read", "mi_read_i32",
            "mi_read_bool", "mi_write", "mi_write_i32", "mi_write_bool");
    private static final Set<String> MAILBOX = Set.of("mi_plc_status", "mi_plc_flash", "mi_plc_start",
            "mi_plc_stop", "mi_spi");
    private static final Set<String> MATH = Set.of("sqrtf", "fabsf", "roundf");

    CExpressions(CCompiler unit) { super(unit); }

    private Function function(Call call) {
        Function f = unit.unit.functions().get(call.at().text());
        if (f == null) throw call.at().error("undeclared", call.at().text());
        if (call.args().size() < f.params().size() || !f.variadic() && call.args().size() != f.params().size())
            throw call.at().error("arity", call.at().text());
        return f;
    }

    private static CType pointee(CToken at, CType type) {
        if (!type.decay().ptr()) throw at.error("type", "Pointer required");
        return type.element();
    }

    private static CType.Field field(Member m, CType aggregate) {
        if (aggregate.kind() != CType.Kind.RECORD) throw m.at().error("type", "Structure or union required");
        var field = aggregate.record().members.get(m.field().text());
        if (field == null) throw m.field().error("member", m.field().text());
        return aggregate.readOnly() ? new CType.Field(field.type().constant(), field.offset()) : field;
    }

    private static CType choice(CToken at, CType a, CType b) {
        if (a.matches(b)) return a;
        if (!a.scalar() || !b.scalar()) throw at.error("type", "Incompatible conditional expressions");
        return CConstants.common(a, b);
    }

    private CType typeOf(Expr e) {
        CToken at = e.at();
        return switch (e) {
            case Num n -> n.type();
            case Name ignored -> unit.parameters.containsKey(at.text()) ? F32 : lookup(at).type();
            case Text t -> U8.constant().array(t.content().length() + 1);
            case Cast cast -> cast.type();
            case Call call -> function(call).result();
            case Choose c -> choice(at, typeOf(c.yes()).decay(), typeOf(c.no()).decay());
            case Index i -> pointee(at, typeOf(i.base()));
            case Member m -> field(m, at.is("->") ? pointee(at, typeOf(m.base())) : typeOf(m.base())).type();
            case Unary u -> switch (at.text()) {
                case "&" -> typeOf(u.child()).pointer();
                case "*" -> pointee(at, typeOf(u.child()));
                case "sizeof", "_Alignof" -> U32;
                case "!" -> I32;
                case "++", "--" -> typeOf(u.child());
                default -> typeOf(u.child()).promote();
            };
            case CSyntax.Binary b -> {
                int rank = CParser.precedence(at.text());
                if (rank == 1) yield typeOf(b.right()).decay();
                if (rank == 2) yield typeOf(b.left());
                if (rank == 4 || rank == 5 || rank == 9 || rank == 10) yield I32;
                CType left = typeOf(b.left()).promote();
                if (rank == 11) yield left;
                CType right = typeOf(b.right()).promote();
                if (left.ptr() && right.ptr() && at.is("-")) yield I32;
                yield CConstants.common(left, right);
            }
        };
    }

    private ObjectRef offset(CToken at, ObjectRef base, CType t, int delta) {
        if (base.base() != null) return base.at(t, delta);
        return new ObjectRef(t, null, delta == 0 ? base.pointer()
                : operation(at, ADD, t.pointer(), base.pointer(), integer(at, delta).value()).value());
    }

    private ObjectRef deref(CToken at, RValue ptr) {
        CType t = pointee(at, ptr.type());
        t.size(at);
        return new ObjectRef(t, null, save(at, ptr).value());
    }

    private ObjectRef index(Index i) {
        CToken at = i.at();
        CType container = typeOf(i.base());
        CType element = pointee(at, container);
        int size = element.size(at);
        boolean array = container.kind() == CType.Kind.ARRAY;
        if (array && container.readOnly()) element = element.constant();
        ObjectRef base = array ? location(i.base()) : deref(at, eval(i.base()));
        RValue n = eval(i.offset());
        if (!n.type().integer()) throw at.error("integer", "Index");
        n = convert(at, n, I32);
        if (n.value() instanceof Literal l) {
            if (array && Integer.compareUnsigned(l.bits(), container.count()) >= 0)
                throw at.error("index", Integer.toString(l.bits()));
            return offset(at, base, element, l.bits() * size);
        }
        if (array) emit(at, new Bounds(n.value(), container.count()));
        RValue pos = size == 1 ? n : operation(at, MUL, I32, n.value(), integer(at, size).value());
        Value ptr = address(at, base).value();
        return new ObjectRef(element, null, operation(at, ADD, element.pointer(), ptr, pos.value()).value());
    }

    ObjectRef location(Expr e) {
        CToken token = e.at();
        return switch (e) {
            case Name n -> lookup(n.at());
            case Call c when function(c).result().object() -> {
                RValue ref = call(c);
                yield new ObjectRef(ref.type(), null, ref.value());
            }
            case Text t -> unit.memory.string(t);
            case Unary u when token.is("*") -> deref(token, eval(u.child()));
            case Member m -> {
                ObjectRef base = token.is("->") ? deref(token, eval(m.base())) : location(m.base());
                var f = field(m, base.type());
                yield offset(token, base, f.type(), f.offset());
            }
            case Index i -> index(i);
            default -> throw token.error("lvalue", token.text());
        };
    }

    RValue eval(Expr e) {
        var at = e.at();
        return switch (e) {
            case Num n -> immediate(n);
            case Name n when unit.parameters.containsKey(at.text()) ->
                immediate(CConstants.real(at, unit.parameters.get(at.text()).floatValue()));
            case Name n -> read(at, lookup(at));
            case Text t -> read(at, unit.memory.string(t));
            case Member m -> read(at, location(m));
            case Index i -> read(at, index(i));
            case Cast c -> convert(at, eval(c.child()), c.type(), true);
            case Unary u -> unary(u);
            case CSyntax.Binary b -> binary(b);
            case Choose c -> conditional(c);
            case Call call -> call(call);
        };
    }

    private RValue unary(Unary expr) {
        var at = expr.at();
        var e = expr.child();
        switch (at.text()) {
            case "sizeof", "_Alignof" -> {
                var t = typeOf(e);
                return immediate(new Num(at, U32, at.is("sizeof") ? t.size(at) : t.alignment()));
            }
            case "&" -> { return address(at, location(e)); }
            case "*" -> { return read(at, location(expr)); }
            case "++", "--" -> {
                var ref = mutable(e);
                RValue prior = save(at, read(at, ref));
                RValue next = arithmetic(operator(at, at.is("++") ? "+" : "-"), prior, integer(at, 1));
                RValue assigned = convert(at, next, ref.type());
                write(at, ref, assigned);
                return expr.postfix() ? prior : assigned;
            }
        }
        var v = eval(e);
        if (!v.type().scalar() || v.type().ptr() && !at.is("!") || at.is("~") && !v.type().integer())
            throw at.error("type", at.text());
        if (v.value() instanceof Literal) return immediate(CConstants.unary(at, v.literal(at)));
        if (at.is("!")) return operation(at, NOT, I32, v.value(), null);
        v = convert(at, v, v.type().promote());
        return switch (at.text()) {
            case "+" -> v;
            case "-" -> operation(at, NEG, v.type(), v.value(), null);
            case "~" -> operation(at, XOR, v.type(), v.value(), integer(at, -1).value());
            default -> throw at.error("operator", at.text());
        };
    }

    private static CToken operator(CToken at, String op) { return new CToken(CToken.Kind.PUNCT, op, at.at()); }

    private ObjectRef mutable(Expr e) {
        ObjectRef ref = location(e);
        if (ref.type().readOnly() || ref.type().kind() == CType.Kind.ARRAY)
            throw e.at().error("readonly", e.at().text());
        return ref;
    }

    private RValue binary(CSyntax.Binary expr) {
        CToken at = expr.at();
        int prec = CParser.precedence(at.text());
        if (prec == 1) { eval(expr.left()); return eval(expr.right()); }
        if (prec == 2) {
            var dst = mutable(expr.left());
            if (dst.type().kind() == CType.Kind.RECORD && at.is("=")) {
                copy(at, dst, location(expr.right()));
                return new RValue(VOID, null);
            }
            RValue result;
            if (at.is("=")) result = eval(expr.right());
            else {
                RValue left = save(at, read(at, dst));
                result = arithmetic(operator(at, at.text().substring(0, at.text().length() - 1)), left, eval(expr.right()));
            }
            result = convert(at, result, dst.type());
            write(at, dst, result);
            return result;
        }
        if (prec == 4 || prec == 5) {
            boolean or = at.is("||");
            RValue left = truth(at, eval(expr.left()));
            if (left.value() instanceof Literal l) {
                if ((l.bits() != 0) == or) return integer(at, l.bits());
                return convert(at, truth(at, eval(expr.right())), I32);
            }
            Slot result = temp(I32);
            int done = label();
            move(at, result, left.value());
            emit(at, new Branch(result, or, done));
            move(at, result, truth(at, eval(expr.right())).value());
            mark(at, done);
            return new RValue(I32, result);
        }
        RValue left = save(at, eval(expr.left()));
        return arithmetic(at, left, eval(expr.right()));
    }

    void copy(CToken at, ObjectRef dst, ObjectRef src) {
        if (!dst.type().matches(src.type())) throw at.error("type", "Different aggregate types");
        int bytes = dst.type().size(at);
        if (bytes > 1024) throw at.error("limit", "Aggregate assignment");
        CType chunk = dst.type().alignment() == 4 ? U32 : dst.type().alignment() == 2 ? U16 : U8;
        for (int i = 0; i < bytes; i += chunk.width())
            write(at, offset(at, dst, chunk, i), read(at, offset(at, src, chunk, i)));
    }

    private RValue conditional(Choose c) {
        CToken at = c.at();
        CType t = typeOf(c);
        RValue test = truth(at, eval(c.condition()));
        if (test.value() instanceof Literal l) return convert(at, eval(l.bits() != 0 ? c.yes() : c.no()), t, true);
        Slot result = t.matches(VOID) ? null : temp(t);
        int no = label(), done = label();
        emit(at, new Branch(test.value(), false, no));
        RValue yes = eval(c.yes());
        if (result != null) move(at, result, convert(at, yes, t).value());
        jump(at, done);
        mark(at, no);
        RValue other = eval(c.no());
        if (result != null) move(at, result, convert(at, other, t).value());
        mark(at, done);
        return new RValue(t, result);
    }

    private RValue pointerMath(CToken at, RValue a, RValue b) {
        if (at.is("+") && !a.type().ptr()) return pointerMath(at, b, a);
        if (!a.type().ptr()) throw at.error("type", "Expected pointer");
        int size = a.type().element().size(at);
        if (b.type().ptr()) {
            if (!at.is("-") || !a.type().matches(b.type())) throw at.error("type", "Pointer difference");
            var bytes = operation(at, SUB, I32, a.value(), b.value());
            return size == 1 ? bytes : operation(at, DIV, I32, bytes.value(), integer(at, size).value());
        }
        if (!b.type().integer()) throw at.error("integer", "Pointer offset");
        b = convert(at, b, I32);
        if (b.value() instanceof Literal l) {
            b = integer(at, l.bits() * size);
            if (a.value() instanceof Literal) return immediate(CConstants.binary(at, a.literal(at), b.literal(at)));
        } else if (size > 1) b = operation(at, MUL, I32, b.value(), integer(at, size).value());
        return operation(at, at.is("+") ? ADD : SUB, a.type(), a.value(), b.value());
    }

    private RValue biased(CToken at, RValue v) {
        if (v.value() instanceof Literal l) return integer(at, l.bits() ^ Integer.MIN_VALUE);
        return operation(at, XOR, I32, v.value(), integer(at, Integer.MIN_VALUE).value());
    }

    RValue arithmetic(CToken at, RValue a, RValue b) {
        int rank = CParser.precedence(at.text());
        boolean compare = rank == 9 || rank == 10;
        if (!a.type().scalar() || !b.type().scalar()) throw at.error("type", "Scalar operands required");
        boolean pointers = a.type().ptr() || b.type().ptr();
        if (pointers && rank == 12) return pointerMath(at, a, b);
        if (pointers && !compare) throw at.error("type", "Pointer operator");
        CType t = CConstants.common(a.type(), b.type());
        if (t.real() && (rank < 9 || rank == 11 || at.is("%") || pointers)) throw at.error("type", at.text());
        if (rank == 11) {
            t = a.type().promote();
            a = convert(at, a, t);
            b = convert(at, b, I32);
            if (b.value() instanceof Literal l && Integer.compareUnsigned(l.bits(), 32) >= 0)
                throw at.error("shift", Integer.toString(l.bits()));
        } else {
            a = convert(at, a, t);
            b = convert(at, b, t);
        }
        if (a.value() instanceof Literal && b.value() instanceof Literal)
            return immediate(CConstants.binary(at, a.literal(at), b.literal(at)));
        if (rank == 10 && (t.unsigned() || t.ptr())) {
            a = biased(at, a);
            b = biased(at, b);
        }
        Op op = switch (at.text()) {
            case "+" -> ADD;
            case "-" -> SUB;
            case "*" -> MUL;
            case "/" -> t.unsigned() ? UDIV : DIV;
            case "%" -> t.unsigned() ? UMOD : MOD;
            case "|" -> OR;
            case "&" -> AND;
            case "^" -> XOR;
            case "<<" -> SHL;
            case ">>" -> t.unsigned() ? SHR : SAR;
            case "<" -> LT;
            case "<=" -> LE;
            case ">" -> GT;
            case ">=" -> GE;
            case "==" -> EQ;
            case "!=" -> NE;
            default -> throw at.error("operator", at.text());
        };
        return operation(at, op, compare ? I32 : t, a.value(), wide(at, b).value());
    }

    private RValue call(Call call) {
        CToken at = call.at();
        Function fn = function(call);
        if (fn.body() == null && fn.name().at().source().equals("miplcstd.h")) {
            if (POINTS.contains(at.text())) return point(call, fn);
            if (MAILBOX.contains(at.text())) return mailbox(call, fn);
            if (at.is("mi_scan_ticks")) return integer(at, unit.unit.ticks());
            int service = switch (at.text()) {
                case "mi_bios_info" -> BoardBios.INFO;
                case "mi_bios_main" -> BoardBios.READ_MAIN;
                case "mi_bios_lib" -> BoardBios.READ_LIB;
                case "mi_bios_keep_address" -> BoardBios.KEEP_ADDRESS;
                case "mi_bios_keep_bytes" -> BoardBios.KEEP_BYTES;
                case "mi_bios_rescue" -> 0x13;
                case "mi_bios_hold" -> BoardBios.DECISION;
                case "mi_bios_input_enable" -> BoardBios.INPUT_ENABLE;
                case "mi_bios_input_reply" -> BoardBios.INPUT_REPLY;
                default -> 0;
            };
            if (service != 0) {
                var arg = call.args().getFirst();
                var value = convert(arg.at(), eval(arg), I32).value();
                Slot dst = service == BoardBios.DECISION || service == BoardBios.INPUT_REPLY ? null : temp(I32);
                emit(at, new BiosCall(service, java.util.List.of(value), dst));
                return new RValue(dst == null ? VOID : I32, dst);
            }
            if (at.is("mi_print")) {
                if (!(call.args().getFirst() instanceof Text text)) throw at.error("type", "Expected a string literal");
                byte[] bytes = text.content().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                if (bytes.length > 256) throw at.error("type", "Terminal literal exceeds 256 bytes");
                for (byte b : bytes) emit(at, new BiosCall(BiosDisplay.TTY, java.util.List.of(integer(at, b & 255).value()), null));
                return new RValue(VOID, null);
            }
            if (at.is("mi_putc") || at.is("mi_bios_video") || at.is("mi_pixel") || at.is("mi_hline")) {
                var values = new ArrayList<Value>();
                for (int i = 0; i < call.args().size(); i++) {
                    var arg = call.args().get(i);
                    values.add(save(at, convert(arg.at(), eval(arg), fn.params().get(i).type())).value());
                }
                if (at.is("mi_pixel") || at.is("mi_hline")) {
                    // Light/erase are consecutive service codes. No extra C frame on small CPUs.
                    Value lit = values.removeLast();
                    int erase = at.is("mi_pixel") ? 4 : 6;
                    Value cmd = lit instanceof Literal flag ? integer(at, erase - flag.bits()).value()
                            : operation(at, SUB, I32, integer(at, erase).value(), lit).value();
                    values.addFirst(cmd);
                    if (at.is("mi_pixel")) values.add(integer(at, 0).value());
                }
                emit(at, new BiosCall(at.is("mi_putc") ? BiosDisplay.TTY : BiosDisplay.VIDEO, values, null));
                return new RValue(VOID, null);
            }
        }
        if (fn.body() == null && fn.name().at().source().equals("math.h") && MATH.contains(at.text())) {
            RValue operand = convert(at, eval(call.args().getFirst()), F32);
            Op op = at.is("sqrtf") ? SQRT : at.is("fabsf") ? ABS : ROUND;
            return operation(at, op, F32, operand.value(), null);
        }
        unit.require(fn);
        var args = new ArrayList<Value>();
        if (fn.result().object()) args.add(address(at, buffer(at, fn.result())).value());
        int fixed = fn.params().size();
        for (int i = 0; i < fixed; i++) {
            var expr = call.args().get(i);
            CType type = fn.params().get(i).type();
            if (type.object()) {
                ObjectRef ref = buffer(at, type);
                copy(at, ref, location(expr));
                args.add(address(at, ref).value());
            } else {
                var value = convert(expr.at(), eval(expr), type);
                args.add(save(at, value).value());
            }
        }
        if (fn.variadic()) {
            int count = call.args().size() - fixed;
            var words = buffer(at, U32.array(Math.max(1, count)));
            for (int i = 0; i < count; i++) {
                Expr expr = call.args().get(fixed + i);
                RValue word = eval(expr);
                if (!word.type().scalar()) throw expr.at().error("type", "Scalar variadic argument");
                move(at, words.at(U32, i * 4).base(), convert(at, word, word.type().promote()).value());
            }
            args.add(address(at, words).value());
            args.add(integer(at, count).value());
        }
        Slot result = fn.result().scalar() ? temp(fn.result()) : null;
        emit(at, new Boundary(Reason.CALL));
        emit(at, new Invoke(at.text(), args, result));
        emit(at, new Boundary(Reason.RETURN));
        return new RValue(fn.result(), fn.result().object() ? args.getFirst() : result);
    }

    private RValue mailbox(Call call, Function fn) {
        CToken at = call.at();
        var result = unit.memory.allocate(at, null, fn.result(), false);
        Map<String, String> strings = Map.of();
        List<String> params = List.of();
        if (at.is("mi_spi")) params = List.of("SLOT", "FRAME");
        else {
            if (!(call.args().getFirst() instanceof Text device) || device.content().isBlank())
                throw at.error("type", "Expected a station label string literal");
            strings = Map.of("DEVICE", device.content());
        }
        var box = unit.memory.mailbox(at, "mi:" + at.text().substring(3), strings, params, result);
        for (int i = 0; i < params.size(); i++) {
            var arg = call.args().get(i);
            move(at, box.inputs().get(params.get(i)), convert(arg.at(), eval(arg), I32).value());
        }
        var base = CStorage.slot(I32, Space.RAM, box.address());
        move(at, base, integer(at, 1).value());
        move(at, base.plus(8), integer(at, box.id()).value());
        move(at, base.plus(12), integer(at, box.address()).value());
        move(at, base.plus(16), integer(at, params.size()).value());
        emit(at, new Boundary(Reason.CALL));
        emit(at, new Industrial("MBOX", box.address()));
        emit(at, new Boundary(Reason.RETURN));
        return new RValue(fn.result(), address(at, result).value());
    }

    private RValue point(Call call, Function fn) {
        CToken at = call.at();
        if (!(call.args().getFirst() instanceof Text point)) throw at.error("point", "Expected a point string literal");
        boolean write = at.text().startsWith("mi_write");
        var metadata = unit.memory.io(point.at(), point.content(), write, at.is("mi_valid"));
        Slot slot = new Slot(write ? Space.OUTPUT : Space.INPUT, metadata.address(), metadata.type(), 4);
        CType actual = switch (metadata.type()) {
            case REAL -> F32;
            case BOOL -> BOOL;
            default -> I32;
        };
        if (!write) return convert(at, new RValue(actual, slot), fn.result());
        var argument = call.args().get(1);
        RValue input = convert(argument.at(), eval(argument), fn.params().get(1).type());
        RValue assigned = convert(at, input, actual);
        if (assigned.value() instanceof Literal l && !metadata.accepts(l.bits()))
            throw argument.at().error("output_range", metadata.name());
        move(at, slot, assigned.value());
        return new RValue(VOID, null);
    }
}
