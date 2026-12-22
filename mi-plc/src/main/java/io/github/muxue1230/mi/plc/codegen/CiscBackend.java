package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.ir.MiIr.*;

import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;

/** CISC II and III. DX:AX carries a complete word on a 16-bit machine. */
final class CiscBackend extends AssemblyBackend {
    private final boolean narrow;
    private final String ax, cx, dx, bp, sp, si, di;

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
        di = prefix + "DI";
    }

    // A signed eight-bit displacement covers a 256-byte window. Keep DI for the
    // densest one if the estimated byte savings pay for its initial MOV. The ABI
    // preserves DI across calls. Frame and pointer operands keep their normal bases.
    private int dataBase = -1;
    private boolean preserveBx, zeroSi;
    private java.util.BitSet bytePredicates;

    private boolean compact(Slot s) {
        return s.space() == Space.FRAME && s.type() == BOOL && s.bytes() == 4 && bytePredicates.get(s.offset() / 4);
    }

    private void countAddress(java.util.Map<Integer, Integer> pages, Value value) {
        if (value instanceof Slot slot && slot.space() != Space.FRAME) {
            int uses = narrow && slot.bytes() == 4 ? 2 : 1;
            pages.merge(slot.offset() & ~255, uses, Integer::sum);
        }
    }

    private void selectBase(Routine r) {
        dataBase = -1;
        if (!root(r)) return;
        var pages = new java.util.LinkedHashMap<Integer, Integer>();
        for (var row : r.code()) {
            if (row.instruction() instanceof Compute c) {
                countAddress(pages, c.a());
                countAddress(pages, c.b());
                countAddress(pages, c.dst());
            } else if (row.instruction() instanceof Load l) {
                countAddress(pages, l.array().first());
            } else if (row.instruction() instanceof Store st) {
                countAddress(pages, st.array().first());
            }
        }
        int saved = 2 + target.busBytes();
        for (var page : pages.entrySet()) {
            int bytes = page.getValue() * (narrow ? 1 : 2);
            if (bytes > saved) {
                dataBase = page.getKey() + 128;
                saved = bytes;
            }
        }
        if (dataBase >= 0) line("MOV " + di + ", " + dataBase);
    }

    @Override void enter(Routine r, int bytes) {
        bytePredicates = closedUnit ? FrameLiveness.bytePredicates(r) : new java.util.BitSet();
        selectBase(r);
        preserveBx = !root(r);
        zeroSi = narrow && root(r) && r.code().stream().filter(row -> row.instruction() instanceof Compute c
                && c.op() == MOVE && c.a() instanceof Literal l && c.dst().bytes() == 4 && c.dst().space() != Space.FRAME
                && ((l.bits() & 65535) == 0 || (l.bits() >>> 16) == 0)).limit(2).count() == 2;
        if (zeroSi) word(si, "0");
        if (bytes > 0 || !root(r)) {
            line("PUSH " + bp);
            if (bytes > 0) line("SUB " + sp + ", " + bytes);
            line("MOV " + bp + ", " + sp);
        }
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
        if (frameBytes != 0) line("LEA " + sp + ", [" + bp + "+" + frameBytes + "]");
        if (frameBytes != 0 || !root(routine)) line("POP " + bp);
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
                    line("OR AX, AX");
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
        int deltaBase = n - dataBase;
        if (dataBase >= 0 && deltaBase >= -128 && deltaBase <= 127)
            return indexedAddress(di, deltaBase);
        return "[" + n + "]";
    }

    private String part(Value v, int offset) {
        if (v instanceof Literal l) return Integer.toString(narrow ? l.bits() >>> (8 * offset) & 65535 : l.bits());
        return address((Slot) v, offset);
    }

    private int frameStore = -1;
    private Slot saved;
    private Slot rlo;
    private int rloAt = -1;

    private boolean holdsRlo(Value v) {
        return position() == rloAt && rlo.equals(v);
    }

    private boolean holds(Value v) {
        return position() == frameStore && v.equals(saved);
    }

    private void word(String reg, String operand) {
        // XOR clears the arithmetic flags, but preserves RLO. Never use it inside an ADD/ADC pair.
        if (operand.equals("0")) line("XOR " + reg + ", " + reg);
        else line("MOV " + reg + ", " + operand);
    }

    // During a straight run of descriptor stores the four volatile words are scratch
    // registers in the scan entry. HW.* changes RLO and descriptor memory only. Labels,
    // calls and every other instruction invalidate this information via position().
    private static final String[] PARTS = {"AX", "DX", "BX", "CX"};
    private final int[] known = new int[PARTS.length];
    private int knownAt = -1, replace;

    private String half(int value) {
        if (value == 0) return si;
        for (int i = 0; i < known.length; i++) if (known[i] == value) return PARTS[i];
        int i = replace;
        replace = (replace + 1) % known.length;
        known[i] = value;
        String reg = PARTS[i];
        // SI holds zero. A positive disp8 needs one fewer byte than MOV r16, imm16.
        if (value <= 127) line("LEA " + reg + ", [SI+" + value + "]");
        else word(reg, Integer.toString(value));
        return reg;
    }

    private boolean storeConstant(Compute c) {
        if (!zeroSi || c.op() != MOVE || !(c.a() instanceof Literal l)
                || c.dst().space() == Space.FRAME || c.dst().bytes() != 4) return false;
        if (position() != knownAt) {
            java.util.Arrays.fill(known, 0);
            replace = 0;
        }
        line("MOV " + address(c.dst(), 0) + ", " + half(l.bits() & 65535));
        line("MOV " + address(c.dst(), 2) + ", " + half(l.bits() >>> 16));
        knownAt = position();
        return true;
    }

    private String high(Value value) {
        return zeroSi && value instanceof Literal l && (l.bits() >>> 16) == 0 ? si : part(value, 2);
    }

    private void load(Value v) {
        if (holdsRlo(v)) {
            materializePredicate();
            return;
        }
        if (holds(v)) return;
        if (v instanceof Slot s && compact(s)) {
            word(ax, "0");
            line("MOV AL, " + address(s, 0));
            if (narrow) word(dx, "0");
        } else if (v instanceof Slot s && s.bytes() < 4) {
            readSmall(address(s, 0), s.bytes() == 2 && !narrow ? address(s, 1) : null, s.bytes(), s.unsigned() || s.type() == BOOL);
        } else {
            word(ax, part(v, 0));
            if (narrow) word(dx, part(v, 2));
        }
    }

    private void store(Slot s) { store(s, false); }

    private void store(Slot s, boolean registerOnly) {
        if (!registerOnly) {
            line("MOV " + address(s, 0) + ", " + (s.bytes() < target.bits() / 8 ? "AL" : ax));
            if (!narrow && s.bytes() == 2) line("MOV " + address(s, 1) + ", AH");
            if (narrow && s.bytes() == 4) line("MOV " + address(s, 2) + ", DX");
        }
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
            line("OR DX, DX");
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
            line("OR DX, DX");
            line("JNE " + bad);
        }
        line("CMP " + ax + ", " + Region.LOW_RAM.base);
        line("JB " + bad);
        line("CMP " + ax + ", " + (Region.NVRAM.end - m.width() + 1));
        line("JB " + ok);
        if (biosTarget) {
            line("CMP " + ax + ", " + Region.SYS.base);
            line("JB " + bad);
            line("CMP " + ax + ", " + (Region.EXT_1.end - m.width() + 1));
            line("JB " + ok);
        }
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
        // A left shift discards just the sign. Both signed zeros must test false.
        if (real) line(narrow ? "ADD DX, DX" : "ADD EAX, EAX");
        if (narrow) line("OR AX, DX");
        else if (!real) line("OR EAX, EAX");
    }

    private void materializePredicate() {
        word(ax, "0");
        if (narrow) word(dx, "0");
        line("RLO.ST AL");
    }

    private boolean predicate(Compute op, boolean registerOnly) {
        if (op.dst().type() != BOOL) return false;
        switch (op.op()) {
            case AND, OR -> {
                if (!(op.b() instanceof Slot b) || b.type() != BOOL || op.a().type() != BOOL) return false;
                if (!holdsRlo(op.a())) {
                    if (!(op.a() instanceof Slot a) || holds(a)) return false;
                    line("RLO.LD " + address(a, 0));
                }
                line("RLO." + op.op() + " " + address(b, 0));
            }
            case TRUTH, NOT, LT, LE, GT, GE, EQ, NE -> {
                String cond = compare(op);
                if (cond != null) line("SETCC " + cond);
            }
            default -> { return false; }
        }
        // Keep the one-bit result through an immediately adjacent private consumer.
        // An unaliased Boolean spill uses a byte. Incoming whole-word uses are
        // zero-extended by load(). A public four-byte result is always canonical.
        if (registerOnly || compact(op.dst())) {
            if (!registerOnly) line("RLO.ST " + address(op.dst(), 0));
            rlo = op.dst();
            rloAt = position();
            frameStore = -1;
        } else if (op.dst().bytes() == 1) {
            line("RLO.ST " + address(op.dst(), 0));
        } else {
            materializePredicate();
            store(op.dst());
        }
        return true;
    }

    private void addend(Value v, boolean add) {
        // INC/DEC preserve carry. A narrow two-word calculation needs the low-half carry.
        if (!narrow && v instanceof Literal l && (l.bits() == 1 || l.bits() == -1)) {
            line(add == (l.bits() == 1) ? "INC EAX" : "DEC EAX");
            return;
        }
        line((add ? "ADD " : "SUB ") + ax + ", " + part(v, 0));
        if (narrow) line((add ? "ADC DX, " : "SBB DX, ") + high(v));
    }

    private void offset(Array array, Value index, boolean check) {
        load(index);
        if (array.lower() != 0) addend(integer(array.lower()), false);
        if (check) {
            String valid = fresh(), fail = fresh();
            if (narrow) {
                line("OR DX, DX");
                line("JNE " + fail);
            }
            line("CMP " + ax + ", " + array.count());
            line("JB " + valid);
            mark(fail);
            faultIndex();
            mark(valid);
        }
    }

    private void scalePointer(Array array) {
        if (array.first().bytes() == 4) {
            line("ADD " + ax + ", " + ax);
            line("ADD " + ax + ", " + ax);
        }
        if (array.first().space() == Space.FRAME) line("ADD " + ax + ", " + bp);
        if (array.first().offset() != 0) line("ADD " + ax + ", " + array.first().offset());
    }

    private void pointer(Array array, Value index) {
        offset(array, index, false);
        scalePointer(array);
    }

    private static String indexedAddress(String base, int delta) {
        return "[" + base + (delta == 0 ? "" : delta > 0 ? "+" + delta : delta) + "]";
    }

    private void textBase(String register, Array a, Value skip) {
        if (skip == null) line("MOV " + ax + ", 0");
        else load(skip);
        scalePointer(a);
        line("ADD " + ax + ", 4");
        line("MOV " + register + ", " + ax);
    }

    @Override void textCopy(TextCopy copy) {
        String head = fresh(), done = fresh();
        line("PUSH " + si);
        textBase(si, copy.source(), copy.from());
        textBase(cx, copy.destination(), copy.to());
        load(copy.count());
        line("MOV " + dx + ", " + ax);
        line("CMP " + dx + ", 0");
        line("JE " + done);
        mark(head);
        gate(Reason.LOOP);
        line("MOV " + ax + ", [" + si + "]");
        line("MOV [" + cx + "], " + ax);
        if (narrow) {
            line("MOV AX, [SI+2]");
            line("MOV [CX+2], AX");
        }
        line("ADD " + si + ", 4");
        line("ADD " + cx + ", 4");
        line("SUB " + dx + ", 1");
        line("JNE " + head);
        mark(done);
        line("POP " + si);
    }

    @Override void indexed(Array array, Value index, Slot destination, Value source) {
        // Validate both halves and the declared lower bound before combining
        // the base, index, scale and displacement in a CISC memory operand.
        offset(array, index, true);
        boolean frame = array.first().space() == Space.FRAME;
        int width = array.first().bytes();
        boolean packed = width == 1;
        int delta = array.first().offset() - (frame ? 0 : dataBase);
        String base;
        if ((frame || dataBase >= 0) && delta >= Short.MIN_VALUE && delta <= Short.MAX_VALUE - 2) {
            base = (frame ? bp : di) + "+" + cx + "*" + width;
        } else {
            scalePointer(array);
            base = cx;
            delta = 0;
        }
        line("MOV " + cx + ", " + ax);
        String low = indexedAddress(base, delta);
        String high = indexedAddress(base, delta + 2);
        if (destination == null) {
            // Signed subword extension uses CX for the shift count.
            boolean saveIndex = source instanceof Slot s && s.type() == INT && s.bytes() < 4 && !s.unsigned();
            if (saveIndex) line("PUSH " + cx);
            load(source);
            if (saveIndex) line("POP " + cx);
            line("MOV " + low + ", " + (packed ? "AL" : ax));
            if (narrow && !packed) line("MOV " + high + ", DX");
        } else {
            if (packed) word(ax, "0");
            line("MOV " + (packed ? "AL" : ax) + ", " + low);
            if (narrow) line(packed ? "XOR DX, DX" : "MOV DX, " + high);
            store(destination);
        }
    }

    @Override void industrial(Industrial op) {
        boolean keep = knownAt == position();
        line("HW." + op.type() + " [" + op.address() + "]");
        if (keep) knownAt = position();
    }

    @Override boolean nativeBlock(Block b, Slot descriptor) {
        if (pairedHelpers && b.op() == BlockOp.SUM && b.array().first().type() == REAL) {
            sumReal(b, descriptor);
            return true;
        }
        // Hardware SUM adds integer lanes. REAL reductions require floating-point instructions.
        if (b.op() != BlockOp.COPY && b.array().first().type() == REAL) return false;
        if (b.op() == BlockOp.SUM && narrow) return false;
        pointer(b.array(), b.start());
        store(descriptor);
        if (b.op() == BlockOp.COPY) {
            pointer(b.destination(), b.argument());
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

    // The complete non-empty range has already been checked. Walk it in order
    // with SI and keep the accumulator in DX:AX even across task suspensions.
    // Starting at +0, an exact sum of binary32 values cannot produce -0 under
    // nearest-even rounding. Skipping a +0 lane is therefore exact. Other lanes,
    // including signed zeros and non-finite inputs, use the normal guest helper.
    private void sumReal(Block b, Slot end) {
        String head = fresh(), add = fresh(), next = fresh();
        if (preserveBx) line("PUSH BX");
        line("PUSH SI");
        pointer(b.array(), b.start());
        line("MOV SI, AX");
        load(b.count());
        line("ADD AX, AX");
        line("ADD AX, AX");
        line("ADD AX, SI");
        line("MOV " + address(end, 0) + ", AX");
        line("XOR AX, AX");
        line("XOR DX, DX");
        mark(head);
        line("MOV BX, [SI]");
        line("MOV CX, [SI+2]");
        line("OR CX, CX");
        line("JNE " + add);
        line("OR BX, BX");
        line("JE " + next);
        mark(add);
        floating.add(SoftFloat.Op.FADD);
        line("CALL " + CiscWords.pairedName(SoftFloat.Op.FADD.symbol()));
        mark(next);
        line("ADD SI, 4");
        line("CMP SI, " + address(end, 0));
        gate(Reason.LOOP);
        line("JNE " + head);
        line("POP SI");
        if (preserveBx) line("POP BX");
        store(b.dst());
    }

    private boolean addressableWord(Value v) {
        return v instanceof Slot slot && slot.bytes() == 4 && slot.type() != BOOL
                && (slot.space() == Space.FRAME || slot.space() == Space.RAM || slot.space() == Space.RETAIN);
    }

    // Only private, statically linked CISC II helpers use this path. DX:AX carries
    // the left operand and result, CX:BX the right. The guest still executes every
    // instruction of the software routine. A user-defined function must preserve BX.
    private void pairedCall(String symbol, Value a, Value b) {
        int first = position();
        load(a);
        String right = addressableWord(b) ? part(b, 0) : null;
        // Do not defer the first read past an observable second memory access.
        String left = position() == first + 2 && addressableWord(a)
                && (b == null || b instanceof Literal || right != null) ? part(a, 0) : null;
        if (b != null) {
            if (preserveBx) line("PUSH BX");
            if (b instanceof Slot slot && slot.bytes() < 4) {
                line("PUSH DX");
                line("PUSH AX");
                load(b);
                line("MOV BX, AX");
                line("MOV CX, DX");
                line("POP AX");
                line("POP DX");
            } else {
                word("BX", part(b, 0));
                word("CX", part(b, 2));
            }
        }
        pairLoads.record(symbol, position(), first, left, right);
        line("CALL " + CiscWords.pairedName(symbol));
        if (b != null && preserveBx) line("POP BX");
    }

    private void software(String symbol, Value a, Value b) {
        if (pairedHelpers) {
            pairedCall(symbol, a, b);
            return;
        }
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
            if (which == SoftFloat.Op.FCMP) line("OR " + ax + ", " + ax);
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
    private String compare(Compute op) { return compare(op, false); }

    private String compare(Compute op, boolean carried) {
        boolean real = op.a().type() == REAL;
        if (op.op() == TRUTH || op.op() == NOT) {
            if (holdsRlo(op.a())) {
                if (op.op() == NOT) {
                    line("RLO.ST AL");
                    line("RLO.LDN AL");
                }
                return null;
            }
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
        if (!carried) load(op.a());
        if (!narrow) {
            line("CMP EAX, " + part(op.b(), 0));
            return type;
        }
        // Preserve full-width equality. For a strict order, the low compare feeds
        // its borrow into the high subtraction; SF xor OF is then the 32-bit sign.
        if (op.op() == EQ || op.op() == NE) {
            if (!(op.b() instanceof Literal l) || (l.bits() & 65535) != 0) line("XOR AX, " + part(op.b(), 0));
            if (!(op.b() instanceof Literal l) || (l.bits() >>> 16) != 0) line("XOR DX, " + part(op.b(), 2));
            line("OR AX, DX");
            return type;
        }
        Value rhs = op.b();
        if ((op.op() == GT || op.op() == LE) && rhs instanceof Literal l && l.bits() != Integer.MAX_VALUE) {
            rhs = integer(l.bits() + 1);
            type = op.op() == GT ? "GE" : "L";
        }
        if (type.equals("L") || type.equals("GE")) {
            if (carried) line("MOV CX, DX");
            line("CMP AX, " + part(rhs, 0));
            line("SBB " + (carried ? "CX" : "DX") + ", " + high(rhs));
            return type;
        }
        // For variable GT/LE, compare high halves as signed and low halves as unsigned.
        String done = fresh();
        line("CMP DX, " + part(op.b(), 2));
        line("SETCC " + type);
        line("JNE " + done);
        line("CMP AX, " + part(op.b(), 0));
        line(op.op() == GT ? "SETCC A" : "SETCC BE");
        mark(done);
        return null;
    }

    @Override void testAndPublish(Compute op, boolean when, String destination, Slot output) {
        // Both predecessors leave the next index in DX:AX. The compare uses CX so that
        // the public store still happens on every successful trip through the header.
        branchOn(compare(op, true), when, destination);
        store(output);
    }

    @Override void test(Compute op, boolean when, String destination) {
        branchOn(compare(op), when, destination);
    }

    private void branchOn(String cond, boolean when, String destination) {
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

    @Override void compute(Compute op, boolean registerOnly) {
        if (!registerOnly && storeConstant(op)) return;
        if (predicate(op, registerOnly)) return;
        boolean real = op.a().type() == REAL;
        switch (op.op()) {
            case MOVE -> load(op.a());
            case TRUTH, NOT, LT, LE, GT, GE, EQ, NE -> {
                String condition = compare(op);
                if (condition != null) line("SETCC " + condition);
                materializePredicate();
            }
            case AND, OR, XOR -> {
                load(op.a());
                String dest = op.b() instanceof Slot s && (s.bytes() == 1 || compact(s)) ? "AL" : ax;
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
                        line(narrow ? "OR DX, DX" : "OR EAX, EAX");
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
            case TO_REAL -> {
                if (narrow && op.a().type() == BOOL) {
                    // binary32 encodes false/true as 0000:0000 and 3f80:0000.
                    load(op.a());
                    line("MOV DX, 16256");
                    line("MUL DX, AX");
                    word("AX", "0");
                } else math(op, SoftFloat.Op.I2F);
            }
            case SQRT -> math(op, SoftFloat.Op.FSQRT);
            case ROUND -> math(op, SoftFloat.Op.FROUND);
        }
        store(op.dst(), registerOnly);
    }
}
