package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.ir.MiIr.*;

import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;

/** CISC II and III. DX:AX carries a complete word on a 16-bit machine. */
final class CiscBackend extends AssemblyBackend {
    private final boolean narrow;
    private final String ax, cx, dx, bp, sp, si;

    CiscBackend(Target target) {
        super(target);
        if (target.bits() == 8) throw issue("codegen.mode", "CISC Mode 0");
        narrow = target.bits() == 16;
        String prefix = narrow ? "" : "E";
        ax = prefix + "AX";
        cx = prefix + "CX";
        dx = prefix + "DX";
        bp = prefix + "BP";
        sp = prefix + "SP";
        si = prefix + "SI";
    }

    @Override void enter(Routine r, int bytes) {
        line("PUSH " + bp);
        if (bytes > 0) line("SUB " + sp + ", " + bytes);
        line("MOV " + bp + ", " + sp);
        for (int i = 0; i < r.arguments().size(); i++) {
            Slot arg = r.arguments().get(i);
            load(new Slot(Space.FRAME, bytes + target.stackBytes() * 2 + i * 4, arg.type(), 4));
            store(arg);
        }
        frameBytes = bytes;
    }

    private int frameBytes;

    @Override void leave(Routine routine) {
        if (routine.result() != null) load(routine.result());
        if (frameBytes != 0) line("ADD " + sp + ", " + frameBytes);
        line("POP " + bp);
        line(root(routine) ? "HLT" : "RET");
    }

    private void push(Value v) {
        load(v);
        if (narrow) line("PUSH DX");
        line("PUSH " + ax);
    }

    @Override void invoke(Invoke call, String symbol) {
        for (int i = call.arguments().size() - 1; i >= 0; i--) push(call.arguments().get(i));
        line("CALL " + symbol);
        if (!call.arguments().isEmpty()) line("ADD " + sp + ", " + (call.arguments().size() * 4));
        if (call.result() != null) store(call.result());
    }

    @Override void biosCall(BiosCall op) {
        var args = op.arguments();
        if (args.size() == 1) {
            load(args.getFirst());
            line("INT " + op.service());
            if (op.result() != null) store(op.result());
            return;
        }
        String bx = narrow ? "BX" : "EBX";
        String done = fresh();
        if (narrow) {
            // A 32-bit C coordinate must not wrap into a valid 16-bit one.
            for (var arg : args) {
                if (arg instanceof Literal l) {
                    if ((l.bits() >>> 16) != 0) {
                        mark(done);
                        return;
                    }
                } else {
                    line("MOV AX, " + part(arg, 2));
                    line("CMP AX, 0");
                    line("JNE " + done);
                }
            }
        }
        line("PUSH " + bx);
        word(ax, part(args.get(0), 0));
        word(cx, part(args.get(1), 0));
        word(dx, part(args.get(2), 0));
        word(bx, part(args.get(3), 0));
        line("INT " + op.service());
        line("POP " + bx);
        mark(done);
    }

    private String address(Slot slot, int delta) {
        int n = slot.offset() + delta;
        if (slot.space() == Space.FRAME) return "[" + bp + "+" + n + "]";
        if (n > target.addressLimit()) throw issue("link.unreachable", Integer.toString(n));
        return "[" + n + "]";
    }

    private String part(Value v, int offset) {
        if (v instanceof Literal l) return Integer.toString(narrow ? l.bits() >>> (8 * offset) & 65535 : l.bits());
        return address((Slot) v, offset);
    }

    private int frameStore = -1;
    private Slot saved;

    private boolean holds(Value v) {
        return position() == frameStore && v.equals(saved);
    }

    private void word(String reg, String operand) {
        // XOR clears the arithmetic flags, but preserves RLO. Never use it inside an ADD/ADC pair.
        if (operand.equals("0")) line("XOR " + reg + ", " + reg);
        else line("MOV " + reg + ", " + operand);
    }

    private void load(Value v) {
        if (holds(v)) return;
        if (v instanceof Slot s && s.bytes() < 4) {
            readSmall(address(s, 0), s.bytes() == 2 && !narrow ? address(s, 1) : null, s.bytes(), s.unsigned() || s.type() == BOOL);
        } else {
            word(ax, part(v, 0));
            if (narrow) word(dx, part(v, 2));
        }
    }

    private void store(Slot s) {
        line("MOV " + address(s, 0) + ", " + (s.bytes() < target.bits() / 8 ? "AL" : ax));
        if (!narrow && s.bytes() == 2) line("MOV " + address(s, 1) + ", AH");
        if (narrow && s.bytes() == 4) line("MOV " + address(s, 2) + ", DX");
        if (s.space() == Space.FRAME && s.bytes() == 4) {
            saved = s;
            frameStore = position();
        }
    }

    private void readSmall(String memory, String highByte, int width, boolean unsigned) {
        line("MOV " + ax + ", 0");
        line("MOV " + (width == 1 || highByte != null ? "AL" : ax) + ", " + memory);
        if (highByte != null) line("MOV AH, " + highByte);
        if (unsigned) {
            if (narrow) line("MOV DX, 0");
            return;
        }
        int shift = target.bits() - width * 8;
        if (shift > 0) {
            line("MOV " + cx + ", " + shift);
            line("SHL " + ax + ", " + cx);
            line("SAR " + ax + ", " + cx);
        }
        if (narrow) {
            line("MOV DX, AX");
            line("MOV CX, 15");
            line("SAR DX, CX");
        }
    }

    @Override void address(Address address) {
        var slot = address.object();
        if (slot.offset() > target.addressLimit()) throw issue("link.unreachable", Integer.toString(slot.offset()));
        line("MOV " + ax + ", " + slot.offset());
        if (slot.space() == Space.FRAME) line("ADD " + ax + ", " + bp);
        if (narrow) line("MOV DX, 0");
        store(address.dst());
    }

    @Override void bounds(Bounds b) {
        load(b.index());
        String fail = fresh(), valid = fresh();
        if (narrow) {
            line("CMP DX, 0");
            line("JNE " + fail);
        }
        line("CMP " + ax + ", " + b.count());
        line("JB " + valid);
        mark(fail);
        faultIndex();
        mark(valid);
    }

    @Override void indirect(Indirect m) {
        load(m.pointer());
        String ok = fresh(), bad = fresh();
        if (narrow) {
            line("CMP DX, 0");
            line("JNE " + bad);
        }
        line("CMP " + ax + ", " + Region.LOW_RAM.base);
        line("JB " + bad);
        line("CMP " + ax + ", " + (Region.NVRAM.end - m.width() + 1));
        line("JB " + ok);
        if (!narrow) {
            line("CMP EAX, " + Region.EXT_RAM.base);
            line("JB " + bad);
            line("CMP EAX, " + (Region.EXT_RAM.end - m.width() + 1));
            line("JB " + ok);
        }
        mark(bad);
        faultIndex();
        mark(ok);
        if (m.dst() == null) {
            line("PUSH " + ax);
            load(m.src());
            line("POP " + cx);
            line("MOV [" + cx + "], " + (m.width() < target.bits() / 8 ? "AL" : ax));
            if (!narrow && m.width() == 2) line("MOV [ECX+1], AH");
            if (narrow && m.width() == 4) line("MOV [CX+2], DX");
        } else {
            line("MOV " + cx + ", " + ax);
            if (m.width() != 4) readSmall("[" + cx + "]", !narrow && m.width() == 2 ? "[ECX+1]" : null, m.width(), m.unsigned());
            else {
                line("MOV " + ax + ", [" + cx + "]");
                if (narrow) line("MOV DX, [CX+2]");
            }
            store(m.dst());
        }
    }

    @Override void jump(String label) { line("JMP " + label); }
    @Override void faultIndex() { line("INT 243"); }

    @Override void branch(Value test, boolean when, String destination) {
        if (test instanceof Literal l) {
            if ((l.bits() != 0) == when) jump(destination);
            return;
        }
        if (test.type() == BOOL) {
            line("RLO.LD " + address((Slot) test, 0));
            line((when ? "JR " : "JNR ") + destination);
        } else {
            load(test);
            zero(false);
            line((when ? "JNE " : "JE ") + destination);
        }
    }

    private void zero(boolean real) {
        if (real) line(narrow ? "AND DX, 32767" : "AND EAX, 2147483647");
        line(narrow ? "OR AX, DX" : "CMP EAX, 0");
    }

    private void predicate(String condition) {
        if (condition != null) line("SETCC " + condition);
        word(ax, "0");
        if (narrow) word(dx, "0");
        line("RLO.ST AL");
    }

    private void addend(Value v, boolean add) {
        line((add ? "ADD " : "SUB ") + ax + ", " + part(v, 0));
        if (narrow) line((add ? "ADC DX, " : "SBB DX, ") + part(v, 2));
    }

    private void pointer(Array array, Value index, boolean check) {
        load(index);
        if (array.lower() != 0) addend(integer(array.lower()), false);
        if (check) {
            String valid = fresh(), fail = fresh();
            if (narrow) {
                line("CMP DX, 0");
                line("JNE " + fail);
            }
            line("CMP " + ax + ", " + array.count());
            line("JB " + valid);
            mark(fail);
            faultIndex();
            mark(valid);
        }
        if (array.first().bytes() == 4) {
            line("ADD " + ax + ", " + ax);
            line("ADD " + ax + ", " + ax);
        }
        if (array.first().space() == Space.FRAME) line("ADD " + ax + ", " + bp);
        if (array.first().offset() != 0) line("ADD " + ax + ", " + array.first().offset());
    }

    @Override void indexed(Array array, Value index, Slot destination, Value source) {
        pointer(array, index, true);
        line("MOV " + cx + ", " + ax);
        boolean packed = array.first().bytes() == 1;
        if (destination == null) {
            load(source);
            line("MOV [" + cx + "], " + (packed ? "AL" : ax));
            if (narrow && !packed) line("MOV [CX+2], DX");
        } else {
            if (packed) line("MOV " + ax + ", 0");
            line("MOV " + (packed ? "AL" : ax) + ", [" + cx + "]");
            if (narrow) line(packed ? "MOV DX, 0" : "MOV DX, [CX+2]");
            store(destination);
        }
    }

    @Override void industrial(Industrial op) {
        line("HW." + op.type() + " [" + op.address() + "]");
    }

    @Override boolean nativeBlock(Block b, Slot descriptor) {
        // Hardware SUM adds integer lanes. REAL reductions require floating-point instructions.
        if (b.op() != BlockOp.COPY && b.array().first().type() == REAL) return false;
        if (b.op() == BlockOp.SUM && narrow) return false;
        pointer(b.array(), b.start(), false);
        store(descriptor);
        if (b.op() == BlockOp.COPY) {
            pointer(b.destination(), b.argument(), false);
            store(descriptor.plus(4));
        } else move(descriptor.plus(4), b.argument() == null ? integer(0) : b.argument());
        move(descriptor.plus(8), b.count());
        move(descriptor.plus(12), integer(b.array().first().bytes()));
        line("PUSH " + si);
        line("LEA " + si + ", " + address(descriptor, 0));
        line("ARR_" + b.op());
        line("POP " + si);
        if (b.op() == BlockOp.COPY) load(b.count());
        if (b.op() == BlockOp.FIND) {
            String found = fresh(), save = fresh();
            line("CMP " + ax + ", " + (narrow ? "65535" : "-1"));
            line("JNE " + found);
            if (narrow) line("MOV DX, 65535");
            jump(save);
            mark(found);
            if (narrow) line("MOV DX, 0");
            addend(b.start(), true);
            mark(save);
        }
        store(b.dst());
        return true;
    }

    private void software(String symbol, Value a, Value b) {
        if (b != null && holds(a) && (!(b instanceof Slot s) || s.bytes() == 4)) {
            // DX:AX already holds the left operand. Build the right operand on the stack via CX.
            if (narrow) {
                word(cx, part(b, 2));
                line("PUSH CX");
            }
            word(cx, part(b, 0));
            line("PUSH " + cx);
            if (narrow) line("PUSH DX");
            line("PUSH " + ax);
        } else {
            if (b != null) push(b);
            push(a);
        }
        line("CALL " + symbol);
        line("POP " + ax);
        if (narrow) line("POP DX");
        if (b != null) line("ADD " + sp + ", 4");
    }

    private void math(Compute op, SoftFloat.Op which) {
        if (!target.fpu() || which == SoftFloat.Op.FMOD) {
            floating.add(which);
            software(which.symbol(), op.a(), op.b());
            if (which == SoftFloat.Op.FCMP) line("CMP " + ax + ", 0");
        } else {
            load(op.a());
            String rhs = ax;
            if (op.b() != null) {
                if (op.b() instanceof Literal) {
                    line("MOV " + cx + ", " + part(op.b(), 0));
                    rhs = cx;
                } else rhs = part(op.b(), 0);
            }
            line(which.name() + " " + ax + ", " + rhs);
        }
    }

    /** A narrow two-word comparison leaves its result in the RLO. Other cases leave flags. */
    private String compare(Compute op) {
        boolean real = op.a().type() == REAL;
        if (op.op() == TRUTH || op.op() == NOT) {
            load(op.a());
            zero(real);
            return op.op() == NOT ? "E" : "NE";
        }
        String type = switch (op.op()) {
            case EQ -> "E"; case NE -> "NE";
            case LT -> "L"; case LE -> "LE"; case GT -> "G"; case GE -> "GE";
            default -> throw new AssertionError();
        };
        if (real) {
            math(op, SoftFloat.Op.FCMP);
            return type;
        }
        load(op.a());
        if (!narrow) {
            line("CMP EAX, " + part(op.b(), 0));
            return type;
        }
        // Compare high halves as signed, then low halves as unsigned if equal.
        String done = fresh();
        line("CMP DX, " + part(op.b(), 2));
        line("SETCC " + type);
        line("JNE " + done);
        line("CMP AX, " + part(op.b(), 0));
        line("SETCC " + switch (op.op()) {
            case LT -> "B"; case LE -> "BE"; case GT -> "A"; case GE -> "AE";
            default -> type;
        });
        mark(done);
        return null;
    }

    @Override void test(Compute op, boolean when, String destination) {
        String cond = compare(op);
        if (cond == null) {
            line((when ? "JR " : "JNR ") + destination);
            return;
        }
        if (!when) cond = switch (cond) {
            case "E" -> "NE"; case "NE" -> "E";
            case "L" -> "GE"; case "GE" -> "L";
            case "G" -> "LE"; case "LE" -> "G";
            default -> throw new AssertionError(cond);
        };
        line("J" + cond + " " + destination);
    }

    private void product(Compute op) {
        if (narrow) {
            wide.add(op.op());
            software(WideInteger.symbol(op.op()), op.a(), op.b());
            return;
        }
        load(op.a());
        line("MOV ECX, " + part(op.b(), 0));
        boolean remainder = op.op() == MOD || op.op() == UMOD;
        if (remainder) line("MOV EDX, EAX");
        line((op.op() == MUL ? "MUL" : op.op() == DIV || op.op() == MOD ? "SDIV" : "UDIV") + " EAX, ECX");
        if (remainder) {
            line("MUL EAX, ECX");
            line("SUB EDX, EAX");
            line("MOV EAX, EDX");
        }
    }

    @Override void compute(Compute op) {
        boolean real = op.a().type() == REAL;
        switch (op.op()) {
            case MOVE -> load(op.a());
            case TRUTH, NOT, LT, LE, GT, GE, EQ, NE -> predicate(compare(op));
            case AND, OR, XOR -> {
                load(op.a());
                String dest = op.b() instanceof Slot s && s.bytes() == 1 ? "AL" : ax;
                line(op.op().name() + " " + dest + ", " + part(op.b(), 0));
                if (narrow && op.dst().type() != BOOL) line(op.op().name() + " DX, " + part(op.b(), 2));
            }
            case NEG, ABS -> {
                load(op.a());
                if (real) {
                    if (op.op() == ABS) line(narrow ? "AND DX, 32767" : "AND EAX, 2147483647");
                    else line(narrow ? "XOR DX, 32768" : "XOR EAX, -2147483648");
                } else {
                    String done = fresh();
                    if (op.op() == ABS) {
                        line("CMP " + (narrow ? dx : ax) + ", 0");
                        line("JGE " + done);
                    }
                    line("XOR " + ax + ", " + (narrow ? 65535 : -1));
                    if (narrow) line("XOR DX, 65535");
                    addend(integer(1), true);
                    if (op.op() == ABS) mark(done);
                }
            }
            case SHL, SHR, SAR -> {
                if (narrow) product(op);
                else {
                    load(op.a());
                    line("MOV ECX, " + part(op.b(), 0));
                    String valid = fresh();
                    line("CMP ECX, 32");
                    line("JB " + valid);
                    faultIndex();
                    mark(valid);
                    line(op.op().name() + " EAX, ECX");
                }
            }
            case ADD, SUB, MUL, DIV, MOD, UDIV, UMOD -> {
                if (real) math(op, SoftFloat.Op.valueOf("F" + op.op()));
                else if (op.op() == ADD || op.op() == SUB) {
                    load(op.a());
                    addend(op.b(), op.op() == ADD);
                } else product(op);
            }
            case TO_INT -> math(op, SoftFloat.Op.F2I);
            case TO_REAL -> math(op, SoftFloat.Op.I2F);
            case SQRT -> math(op, SoftFloat.Op.FSQRT);
            case ROUND -> math(op, SoftFloat.Op.FROUND);
        }
        store(op.dst());
    }
}
