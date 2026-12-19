package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar;

import java.util.*;

import static io.github.muxue1230.mi.plc.c.CStorage.ObjectRef;
import static io.github.muxue1230.mi.plc.c.CSyntax.Num;
import static io.github.muxue1230.mi.plc.c.CType.*;
import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;

/** Register-independent frame allocator and scalar conversions for a single C routine. */
abstract class CEmitter {
    record RValue(CType type, Value value) {
        Num literal(CToken at) { return value instanceof Literal l ? new Num(at, type, l.bits()) : null; }
    }

    final CCompiler unit;
    final List<Line> code = new ArrayList<>();
    final Deque<Map<String, ObjectRef>> scopes = new ArrayDeque<>();
    int locals, scratch, peak;
    private int labels;

    CEmitter(CCompiler unit) {
        this.unit = unit;
        scopes.push(unit.globals);
        scopes.push(new LinkedHashMap<>());
    }

    ObjectRef lookup(CToken name) {
        for (var scope : scopes) {
            ObjectRef ref = scope.get(name.text());
            if (ref != null) return ref;
        }
        throw name.error("undeclared", name.text());
    }

    ObjectRef local(CToken name, CType type) {
        int offset = align(locals, type.alignment());
        locals = offset + type.size(name);
        if (locals > 16000) throw name.error("limit", "Stack frame");
        reset();
        return ObjectRef.direct(type, Space.FRAME, offset);
    }

    void reset() {
        scratch = align(locals, 4);
        peak = Math.max(peak, scratch);
    }

    ObjectRef buffer(CToken at, CType type) {
        var ref = ObjectRef.direct(type, Space.FRAME, scratch);
        scratch += align(type.size(at), 4);
        if (scratch > 16000) throw at.error("limit", "Stack frame");
        peak = Math.max(peak, scratch);
        return ref;
    }

    Slot temp(CType t) {
        Slot slot = new Slot(Space.FRAME, scratch, t.storage(), 4, t.unsigned());
        scratch += 4;
        peak = Math.max(peak, scratch);
        return slot;
    }

    int label() { return ++labels; }
    void mark(CToken at, int label) { emit(at, new MiIr.Label(label)); }
    void jump(CToken at, int label) { emit(at, new MiIr.Jump(label)); }

    void emit(CToken at, Instruction step) {
        if (++unit.operations > 32768 || peak > 16000) throw at.error("limit", "IR or frame size");
        code.add(new Line(at.at(), step));
    }

    RValue immediate(Num n) {
        if (n.type().ptr() && Integer.compareUnsigned(n.bits(), Scalar.MAX_ADDRESS) > 0)
            throw n.at().error("address", Integer.toUnsignedString(n.bits()));
        if (n.type().real() && !Float.isFinite(Float.intBitsToFloat(n.bits())))
            throw n.at().error("range", n.at().text());
        return new RValue(n.type(), new Literal(new Scalar(n.type().storage(), n.bits())));
    }

    RValue integer(CToken at, int value) { return immediate(Num.integer(at, value)); }

    void move(CToken at, Slot dst, Value source) {
        if (source == null) throw at.error("type", "Void expression");
        if (!dst.equals(source)) emit(at, new Compute(MOVE, dst, source, null));
    }

    RValue operation(CToken at, Op op, CType type, Value a, Value b) {
        if (a == null) throw at.error("type", "Void expression");
        Slot dst = temp(type);
        emit(at, new Compute(op, dst, a, b));
        return new RValue(type, dst);
    }

    /** Capture before a later subexpression can modify the original object. ABI values occupy four bytes. */
    RValue save(CToken at, RValue value) {
        if (value.value instanceof Slot s && (s.space() != Space.FRAME || s.offset() < locals || s.bytes() < 4))
            return operation(at, MOVE, value.type, s, null);
        return value;
    }

    RValue wide(CToken at, RValue v) {
        if (v.value instanceof Slot s && s.bytes() < 4) return save(at, v);
        return v;
    }

    RValue address(CToken at, ObjectRef ref) {
        CType type = ref.type().pointer();
        if (ref.pointer() != null) return new RValue(type, ref.pointer());
        Slot base = ref.base();
        if (base.space() != Space.FRAME) return immediate(new Num(at, type, base.offset()));
        Slot out = temp(type);
        emit(at, new Address(out, base));
        return new RValue(type, out);
    }

    RValue read(CToken at, ObjectRef ref) {
        CType t = ref.type();
        if (t.kind() == CType.Kind.ARRAY) return new RValue(t.decay(), address(at, ref).value);
        if (!t.scalar()) throw at.error("type", "Scalar expression required");
        if (ref.base() != null) return new RValue(t, ref.base());
        Slot dst = temp(t);
        emit(at, new Indirect(ref.pointer(), t.width(), t.unsigned() || t.kind() == CType.Kind.BOOL, dst, null));
        return new RValue(t, dst);
    }

    void write(CToken at, ObjectRef ref, RValue v) {
        if (ref.base() != null) move(at, ref.base(), v.value);
        else emit(at, new Indirect(ref.pointer(), ref.type().width(), ref.type().unsigned(), null, v.value));
    }

    RValue truth(CToken at, RValue v) {
        if (!v.type.scalar()) throw at.error("type", "Scalar condition required");
        if (v.type.kind() == CType.Kind.BOOL) return v;
        if (v.value instanceof Literal) return immediate(CConstants.cast(at, v.literal(at), BOOL));
        return operation(at, TRUTH, BOOL, v.value, null);
    }

    RValue convert(CToken at, RValue value, CType to) { return convert(at, value, to, false); }

    RValue convert(CToken at, RValue value, CType to, boolean explicit) {
        if (explicit && to.kind() == CType.Kind.VOID) return new RValue(VOID, null);
        CType from = value.type;
        if (!from.scalar() || !to.scalar()) throw at.error("type", from.kind() + " -> " + to.kind());
        if (to.kind() == CType.Kind.BOOL) return truth(at, value);
        Num constant = value.literal(at);
        if (from.ptr() || to.ptr()) {
            if (to.real() || from.real()) throw at.error("cast", "Floating point and pointer");
            if (!explicit) {
                boolean nullPointer = to.ptr() && constant != null && constant.bits() == 0;
                boolean compatible = to.ptr() && from.ptr()
                        && (to.element().matches(from.element()) || to.element().kind() == CType.Kind.VOID
                            || from.element().kind() == CType.Kind.VOID)
                        && (!from.element().readOnly() || to.element().readOnly());
                if (!nullPointer && !compatible) throw at.error("cast", "Incompatible pointer types");
            }
        }
        if (from.matches(to)) return value;
        if (constant != null) return immediate(CConstants.cast(at, constant, to));
        if (to.real()) {
            if (from.promote().unsigned()) return unsignedFloat(at, value);
            return operation(at, TO_REAL, F32, value.value, null);
        }
        if (from.real()) value = to.matches(U32) ? unsignedInteger(at, value)
                : operation(at, TO_INT, I32, value.value, null);
        if (to.width() < 4) {
            // Store and load through a natural-width slot to truncate and re-extend correctly on all CPUs.
            Slot location = temp(to);
            Slot narrow = new Slot(Space.FRAME, location.offset(), to.storage(), to.width(), to.unsigned());
            move(at, narrow, value.value);
            return operation(at, MOVE, to, narrow, null);
        }
        if (from.width() < 4 || value.value.type() != to.storage()) return operation(at, MOVE, to, value.value, null);
        return new RValue(to, value.value);
    }

    // The FPU conversion is signed. For the high half, halve with a sticky bit, convert, and double.
    private RValue unsignedFloat(CToken at, RValue v) {
        Slot dst = temp(F32);
        int high = label(), done = label();
        var negative = operation(at, LT, BOOL, v.value, integer(at, 0).value);
        emit(at, new Branch(negative.value, true, high));
        emit(at, new Compute(TO_REAL, dst, v.value, null));
        jump(at, done);
        mark(at, high);
        Value one = integer(at, 1).value;
        RValue half = operation(at, SHR, U32, v.value, one), sticky = operation(at, AND, U32, v.value, one);
        RValue rounded = operation(at, OR, U32, half.value, sticky.value);
        emit(at, new Compute(TO_REAL, dst, rounded.value, null));
        emit(at, new Compute(ADD, dst, dst, dst));
        mark(at, done);
        return new RValue(F32, dst);
    }

    private RValue unsignedInteger(CToken at, RValue v) {
        Slot dst = temp(U32);
        int high = label(), done = label();
        Value pivot = new Literal(Scalar.real(0x1.0p31f));
        var large = operation(at, GE, BOOL, v.value, pivot);
        emit(at, new Branch(large.value, true, high));
        emit(at, new Compute(TO_INT, dst, v.value, null));
        jump(at, done);
        mark(at, high);
        var shifted = operation(at, SUB, F32, v.value, pivot);
        emit(at, new Compute(TO_INT, dst, shifted.value, null));
        emit(at, new Compute(XOR, dst, dst, integer(at, Integer.MIN_VALUE).value));
        mark(at, done);
        return new RValue(U32, dst);
    }
}
