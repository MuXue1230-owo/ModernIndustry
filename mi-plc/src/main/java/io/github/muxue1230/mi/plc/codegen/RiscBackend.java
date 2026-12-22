package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.ir.MiIr.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.REAL;

/** R0/R1 are operands. R11 is the base of a private stack frame, R8–R10 hold bank bases. */
final class RiscBackend extends AssemblyBackend {
    private int bytes;
    private final boolean lowBank, ioBank, keepBank;
    private int localOffset = -1;
    private String localRegister;
    private final Map<Integer, String> constants = new LinkedHashMap<>();

    RiscBackend(Target target, MiIr ir) {
        super(target);
        lowBank = ir.ramBytes() != 0;
        keepBank = ir.retainBytes() != 0;
        ioBank = !ir.metadata().io().isEmpty();
    }

    // R5 and R6 are preserved by the ABI. Lift literal operands in root loops into
    // these registers once. No mutable variable, including a forced counter, is hoisted.
    private void loopConstants(Routine routine) {
        if (target.bits() != 32) return;
        var starts = new HashMap<Integer, Integer>();
        var loops = new java.util.BitSet();
        var code = routine.code();
        for (int i = 0; i < code.size(); i++) {
            var op = code.get(i).instruction();
            if (op instanceof Label l) starts.put(l.id(), i);
            if (op instanceof Jump j && starts.containsKey(j.target())) loops.set(starts.get(j.target()), i);
            if (op instanceof Branch b && starts.containsKey(b.target())) loops.set(starts.get(b.target()), i);
        }
        // An unused callee-saved bank register can hold an entire unaliased loop word.
        // Keep all published RAM, including the user-visible FOR counter, observable.
        if (closedUnit && (!keepBank || !ioBank)) {
            localOffset = FrameLiveness.loopWord(routine, loops);
            localRegister = keepBank ? "R9" : "R8";
        }
        var uses = new LinkedHashMap<Integer, Integer>();
        for (int i = loops.nextSetBit(0); i >= 0; i = loops.nextSetBit(i + 1)) {
            if (!(code.get(i).instruction() instanceof Compute c) || !nativeInteger(c)) continue;
            if (c.a() instanceof Literal a && a.bits() != 0) uses.merge(a.bits(), 1, Integer::sum);
            if (c.b() instanceof Literal b && b.bits() != 0) uses.merge(b.bits(), 1, Integer::sum);
        }
        uses.entrySet().stream().sorted(Map.Entry.<Integer, Integer>comparingByValue().reversed())
                .limit(2).forEach(e -> {
                    String reg = constants.isEmpty() ? "R5" : "R6";
                    constants.put(e.getKey(), reg);
                    line("MOV " + reg + ", #" + e.getKey());
                });
    }

    private boolean nativeInteger(Compute op) {
        return target.bits() == 32 && op.a().type() != REAL && switch (op.op()) {
            case LT, LE, GT, GE, EQ, NE, ADD, SUB, MUL, DIV, UDIV -> true;
            default -> false;
        };
    }

    @Override void enter(Routine routine, int frame) {
        constants.clear();
        localOffset = -1;
        bytes = frame;
        if (root(routine)) {
            line("MOV R7, #0");
            loopConstants(routine);
            if (keepBank) line("MOV R8, #" + (Region.NVRAM.base + 4096));
            if (ioBank) line("MOV R9, #" + Region.IO_OUT.base);
            if (lowBank) line("MOV R10, #" + (Region.LOW_RAM.base + 4096));
        } else line("PUSH {R4, R11, LR}");
        if (bytes > 0) {
            line("MOV R12, #" + bytes);
            line("SUBA SP, SP, R12");
        }
        line("MOV R11, SP");
        var args = routine.arguments();
        for (int i = 0; i < args.size(); i++) {
            if (i < 4) store(args.get(i), "R" + i);
            else {
                line("LDR R0, " + frame(bytes + 12 + (i - 4) * 4));
                store(args.get(i), "R0");
            }
        }
    }

    @Override void leave(Routine routine) {
        if (routine.result() != null) load("R0", routine.result());
        if (bytes > 0) {
            line("MOV R12, #" + bytes);
            line("ADDA SP, SP, R12");
        }
        line(root(routine) ? "HLT" : "POP {R4, R11, PC}");
    }

    @Override void biosCall(BiosCall op) {
        for (int i = 0; i < op.arguments().size(); i++) load("R" + i, op.arguments().get(i));
        line("SVC #" + op.service());
        if (op.result() != null) store(op.result(), "R0");
    }

    @Override void invoke(Invoke call, String symbol) {
        var args = call.arguments();
        for (int i = args.size() - 1; i >= 4; i--) {
            load("R0", args.get(i));
            line("PUSH {R0}");
        }
        for (int i = 0; i < Math.min(4, args.size()); i++) load("R" + i, args.get(i));
        line("BL " + symbol);
        if (args.size() > 4) {
            line("MOV R12, #" + ((args.size() - 4) * 4));
            line("ADDA SP, SP, R12");
        }
        if (call.result() != null) store(call.result(), "R0");
    }

    private String frame(int offset) {
        if (offset <= 4095) return "[R11, #" + offset + "]";
        line("MOV R12, #" + offset);
        line("ADDA R12, R11, R12");
        return "[R12]";
    }

    private String address(Slot s) {
        int offset = s.offset();
        if (s.space() == Space.FRAME) return frame(offset);
        if (s.space() == Space.INPUT || s.space() == Space.OUTPUT) {
            return "[R9, #" + (offset - Region.IO_OUT.base) + "]";
        }
        if (s.space() == Space.RETAIN) return "[R8, #" + (offset - Region.NVRAM.base - 4096) + "]";
        if (offset < Region.LOW_RAM.base + 8192) return "[R10, #" + (offset - Region.LOW_RAM.base - 4096) + "]";
        line("MOV R12, #" + offset);
        return "[R12]";
    }

    private int frameStore = -1;
    private Slot saved;
    private String savedRegister;

    private boolean local(Value v) {
        return localOffset >= 0 && v instanceof Slot slot && slot.space() == Space.FRAME && slot.offset() == localOffset;
    }

    private void load(String reg, Value value) {
        if (local(value)) {
            if (!reg.equals(localRegister)) line("MOV " + reg + ", " + localRegister);
            return;
        }
        if (position() == frameStore && reg.equals(savedRegister) && value.equals(saved)) return;
        if (value instanceof Literal l) line("MOV " + reg + ", " + (l.bits() == 0 ? "R7" : constants.getOrDefault(l.bits(), "#" + l.bits())));
        else {
            Slot slot = (Slot) value;
            line(read(slot.bytes(), slot.unsigned() || slot.type() == io.github.muxue1230.mi.plc.ir.Scalar.Type.BOOL) + reg + ", " + address(slot));
        }
    }

    private void store(Slot slot, String reg) { store(slot, reg, false); }

    private void store(Slot slot, String reg, boolean registerOnly) {
        if (local(slot)) {
            if (!reg.equals(localRegister)) line("MOV " + localRegister + ", " + reg);
            return;
        }
        if (!registerOnly) line(write(slot.bytes()) + reg + ", " + address(slot));
        if (slot.space() == Space.FRAME && slot.bytes() == 4) {
            frameStore = position();
            saved = slot;
            savedRegister = reg;
        }
    }

    private static String read(int width, boolean unsigned) {
        return width == 4 ? "LDR " : width == 2 ? unsigned ? "LDRH " : "LDRSH " : unsigned ? "LDRB " : "LDRSB ";
    }

    private static String write(int width) {
        return width == 4 ? "STR " : width == 2 ? "STRH " : "STRB ";
    }

    @Override void address(Address address) {
        Slot s = address.object();
        line("MOV R0, #" + s.offset());
        if (s.space() == Space.FRAME) line("ADDA R0, R11, R0");
        store(address.dst(), "R0");
    }

    private void below(int limit, String label) {
        line("MOV R1, #" + limit);
        if (target.bits() == 32) {
            line("CMP R4, R1");
            line("BCC " + label);
        } else {
            line("MOV R0, R4");
            line("BL mi_ucmp32");
            line("MOV.S R0, R0");
            line("BMI " + label);
        }
    }

    @Override void bounds(Bounds b) {
        load("R4", b.index());
        String ok = fresh();
        below(b.count(), ok);
        faultIndex();
        mark(ok);
    }

    @Override void indirect(Indirect m) {
        // Only B-bank firmware has direct C access to the simulated device windows.
        load("R4", m.pointer());
        String ok = fresh(), bad = fresh();
        below(Region.LOW_RAM.base, bad);
        below(Region.NVRAM.end - m.width() + 1, ok);
        if (biosTarget) {
            below(Region.SYS.base, bad);
            below(Region.EXT_1.end - m.width() + 1, ok);
        }
        below(Region.EXT_RAM.base, bad);
        below(Region.EXT_RAM.end - m.width() + 1, ok);
        mark(bad);
        faultIndex();
        mark(ok);
        if (m.dst() == null) {
            load("R0", m.src());
            line(write(m.width()) + "R0, [R4]");
        } else {
            line(read(m.width(), m.unsigned()) + "R0, [R4]");
            store(m.dst(), "R0");
        }
    }

    @Override void jump(String label) { line("B " + label); }

    @Override void branch(Value test, boolean when, String destination) {
        if (test instanceof Literal l) {
            if ((l.bits() != 0) == when) jump(destination);
        } else {
            load("R0", test);
            line("MOV.S R0, R0");
            line((when ? "BNE " : "BEQ ") + destination);
        }
    }

    @Override void faultIndex() { line("SVC #243"); }

    private void textBase(String reg, Array a, Value skip) {
        Slot first = a.first();
        line("MOV " + reg + ", #" + (first.offset() + 4));
        if (first.space() == Space.FRAME) line("ADDA " + reg + ", R11, " + reg);
        if (skip != null) {
            load("R0", skip);
            line("MOV R0, R0, LSL #2");
            line("ADDA " + reg + ", " + reg + ", R0");
        }
    }

    @Override void textCopy(TextCopy copy) {
        // At most 255 characters. The count fits the narrowest ALU.
        String head = fresh(), done = fresh();
        load("R4", copy.count());
        line("MOV.S R0, R4");
        line("BEQ " + done);
        textBase("R2", copy.source(), copy.from());
        textBase("R3", copy.destination(), copy.to());
        line("MOV R1, #4");
        line("MOV R0, #1");
        mark(head);
        gate(Reason.LOOP);
        line("LDR R12, [R2]");
        line("STR R12, [R3]");
        line("SUB.S R4, R4, R0");
        line("BEQ " + done);
        line("ADDA R2, R2, R1");
        line("ADDA R3, R3, R1");
        line("B " + head);
        mark(done);
    }

    @Override void indexed(Array a, Value index, Slot destination, Value source) {
        load("R0", index);
        if (a.lower() != 0) {
            line("MOV R1, #" + a.lower());
            arithmetic(SUB);
        }
        if (Integer.bitCount(a.count()) == 1) {
            line("MOV.S R4, R0, LSR #" + Integer.numberOfTrailingZeros(a.count()));
            line("SVC.NE #243");
            line("MOV R4, R0");
        } else {
            line("MOV R4, R0");
            line("MOV R1, #" + a.count());
            if (target.bits() == 32) {
                line("CMP R0, R1");
                line("SVC.CS #243");
            } else {
                line("BL mi_ucmp32");
                line("MOV.S R0, R0");
                line("SVC.PL #243");
            }
        }
        Slot base = a.first();
        if (base.bytes() == 4) line("MOV R4, R4, LSL #2");
        line("MOV R12, #" + base.offset());
        if (base.space() == Space.FRAME) line("ADDA R12, R11, R12");
        line("ADDA R4, R12, R4");
        if (destination == null) {
            load("R0", source);
            line((base.bytes() == 4 ? "STR " : "STRB ") + "R0, [R4]");
        } else {
            line((base.bytes() == 4 ? "LDR " : "LDRB ") + "R0, [R4]");
            store(destination, "R0");
        }
    }

    /** An acyclic publish tail keeps the destination atomic across task resumptions. */
    @Override void publish(Block block, Array staged) {
        var dest = block.destination();
        load("R0", block.argument());
        if (dest.lower() != 0) {
            line("MOV R1, #" + dest.lower());
            arithmetic(SUB);
        }
        int width = dest.first().bytes();
        if (width == 4) line("MOV R0, R0, LSL #2");
        line("MOV R3, #" + dest.first().offset());
        line("ADDA R3, R3, R0");
        line("MOV R2, #" + staged.first().offset());
        line("ADDA R2, R11, R2");
        if (block.count() instanceof Literal count) {
            chunk(Math.clamp(count.bits(), 0, 256), width, false);
            return;
        }
        // Zero was handled at entry. N-1 now fits even on an 8-bit ALU.
        load("R0", block.count());
        line("MOV R1, #1");
        line("SUB R0, R0, R1");
        chunk(1, width, true);
        int max = Math.min(256, Math.min(block.array().count(), dest.count()));
        for (int bit = 7; bit >= 0; bit--) {
            if ((1 << bit) >= max) continue;
            String skip = fresh();
            line("MOV.S R1, R0, LSL #" + (31 - bit));
            line("BPL " + skip);
            chunk(1 << bit, width, bit != 0);
            mark(skip);
        }
    }

    private void chunk(int count, int width, boolean advance) {
        for (int i = 0; i < count; i++) {
            line("LDR R1, [R2, #" + (i * 4) + "]");
            line((width == 4 ? "STR" : "STRB") + " R1, [R3, #" + (i * width) + "]");
        }
        if (advance) {
            line("MOV R1, #" + (count * 4));
            line("ADDA R2, R2, R1");
            if (width != 4) line("MOV R1, #" + (count * width));
            line("ADDA R3, R3, R1");
        }
    }

    private void floating(SoftFloat.Op op) { line(RiscFloat.instruction(target, op, floating)); }

    @Override void industrial(Industrial op) {
        line("MOV R0, #" + op.address());
        switch (op.type()) {
            case "PID", "RAMP", "AVG", "SCALE" -> analogue.add(RiscAnalog.Block.valueOf(op.type()));
            default -> { }
        }
        line("BL mi_" + op.type().toLowerCase(Locale.ROOT));
    }

    private void arithmetic(Op op) {
        if (target.bits() == 32) {
            if (op == MOD || op == UMOD) {
                line((op == MOD ? "SDIV" : "UDIV") + " R2, R0, R1");
                line("MUL R2, R2, R1");
                line("SUB R0, R0, R2");
            } else line((op == DIV ? "SDIV" : op.name()) + " R0, R0, R1");
        } else if (op == ADD || op == SUB) {
            line(op == ADD ? "BL mi_add32" : "BL mi_sub32");
        } else {
            wide.add(op);
            line("BL " + WideInteger.symbol(op));
        }
    }

    private void logic(Compute op) {
        String mnemonic = switch (op.op()) {
            case AND -> "AND";
            case OR -> "ORR";
            default -> "EOR";
        };
        if (target.bits() == 32 || op.dst().type() == io.github.muxue1230.mi.plc.ir.Scalar.Type.BOOL) {
            line(mnemonic + " R0, R0, R1");
            return;
        }
        // Narrow ALUs operate one lane at a time. MOV shifts the full register container.
        line("PUSH {R0}");
        for (int lane = 0; lane < 32; lane += target.bits()) {
            line(mnemonic + " R2, R0, R1");
            line(write(target.busBytes()) + "R2, [SP, #" + lane / 8 + "]");
            if (lane + target.bits() < 32) {
                line("MOV R0, R0, LSR #" + target.bits());
                line("MOV R1, R1, LSR #" + target.bits());
            }
        }
        line("POP {R0}");
    }

    private void shift(Compute op) {
        String kind = switch (op.op()) { case SHL -> "LSL"; case SAR -> "ASR"; default -> "LSR"; };
        if (op.b() instanceof Literal l && l.bits() >= 0 && l.bits() < 32) {
            if (l.bits() != 0) line("MOV R0, R0, " + kind + " #" + l.bits());
        } else if (target.bits() == 32) {
            line("MOV.S R2, R1, LSR #5");
            line("SVC.NE #243");
            line(kind + " R0, R0, R1");
        } else {
            wide.add(op.op());
            line("BL " + WideInteger.symbol(op.op()));
        }
    }

    private void predicate(String condition) {
        line("MOV R0, R7");
        line("MOVW." + condition + " R0, #1");
    }

    private String comparison(Compute op) {
        boolean real = op.a().type() == REAL;
        if (op.op() == TRUTH || op.op() == NOT) {
            line("MOV.S R0, R0" + (real ? ", LSL #1" : ""));
            return op.op() == NOT ? "EQ" : "NE";
        }
        if (real) floating(SoftFloat.Op.FCMP);
        else if (target.bits() == 32) {
            boolean reverse = op.op() == GT || op.op() == LE;
            binary("CMP ", reverse ? op.b() : op.a(), reverse ? op.a() : op.b());
        } else {
            line("BL mi_cmp32");
            line("MOV.S R0, R0");
        }
        boolean signOnly = real || target.bits() != 32;
        return switch (op.op()) {
            case EQ, NE -> op.op().name();
            case LT, GT -> signOnly ? "MI" : "LT";
            default -> signOnly ? "PL" : "GE";
        };
    }

    @Override void test(Compute op, boolean when, String destination) {
        operands(op);
        String condition = comparison(op);
        if (!when) condition = switch (condition) {
            case "EQ" -> "NE"; case "NE" -> "EQ";
            case "MI" -> "PL"; case "PL" -> "MI";
            case "LT" -> "GE"; case "GE" -> "LT";
            default -> throw new AssertionError(condition);
        };
        line("B" + condition + " " + destination);
    }

    private String operand(String scratch, Value value) {
        if (local(value)) return localRegister;
        if (value instanceof Literal literal) {
            if (literal.bits() == 0) return "R7";
            String register = constants.get(literal.bits());
            if (register != null) return register;
        }
        load(scratch, value);
        return scratch;
    }

    private void binary(String mnemonic, Value a, Value b) {
        String left = operand("R0", a);
        String right = operand("R1", b);
        line(mnemonic + left + ", " + right);
    }

    private void operands(Compute op) {
        if (nativeInteger(op)) return;
        boolean reverse = op.op() == GT || op.op() == LE;
        load("R0", reverse ? op.b() : op.a());
        if (op.b() != null) load("R1", reverse ? op.a() : op.b());
    }

    @Override void compute(Compute op, boolean registerOnly) {
        if (!registerOnly && op.op() == MOVE && local(op.a())) {
            store(op.dst(), localRegister);
            return;
        }
        if (local(op.dst()) && op.op() == MOVE) {
            load(localRegister, op.a());
            return;
        }
        boolean real = op.a().type() == REAL;
        operands(op);
        switch (op.op()) {
            case MOVE -> { }
            case TRUTH, NOT, LT, LE, GT, GE, EQ, NE -> predicate(comparison(op));
            case AND, OR, XOR -> logic(op);
            case SHL, SHR, SAR -> shift(op);
            case ADD, SUB, MUL, DIV, MOD, UDIV, UMOD -> {
                if (real) floating(SoftFloat.Op.valueOf("F" + op.op()));
                else if (nativeInteger(op)) {
                    String mnemonic = op.op() == DIV ? "SDIV" : op.op().name();
                    if (local(op.dst())) {
                        binary(mnemonic + " " + localRegister + ", ", op.a(), op.b());
                        return;
                    }
                    binary(mnemonic + " R0, ", op.a(), op.b());
                } else arithmetic(op.op());
            }
            case NEG, ABS -> {
                if (real) {
                    if (op.op() == ABS) {
                        line("MOV R0, R0, LSL #1");
                        line("MOV R0, R0, LSR #1");
                    } else {
                        // A rotate exposes the sign bit. A narrow EOR would lose the other bytes.
                        line("MOV R0, R0, ROR #31");
                        line("PUSH {R0}");
                        line("MOV R1, #1");
                        line("EOR R0, R0, R1");
                        line("STRB R0, [SP]");
                        line("POP {R0}");
                        line("MOV R0, R0, ROR #1");
                    }
                } else {
                    String done = fresh();
                    if (op.op() == ABS) {
                        line("MOV.S R0, R0");
                        line("BPL " + done);
                    }
                    line("MOV R1, R0");
                    line("MOV R0, R7");
                    arithmetic(SUB);
                    if (op.op() == ABS) mark(done);
                }
            }
            case TO_INT -> floating(SoftFloat.Op.F2I);
            case TO_REAL -> floating(SoftFloat.Op.I2F);
            case SQRT -> floating(SoftFloat.Op.FSQRT);
            case ROUND -> floating(SoftFloat.Op.FROUND);
        }
        store(op.dst(), "R0", registerOnly);
    }
}
