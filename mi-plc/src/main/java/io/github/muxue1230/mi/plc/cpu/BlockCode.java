package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.cisc.CiscCondition;
import io.github.muxue1230.mi.plc.risc.RiscCondition;
import io.github.muxue1230.mi.plc.runtime.ScanCancellation;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Writer for one stateless subclass. The only backward JVM branch is a
 * host-counted repeat of the entire prefix, with a fixed target and decrement.
 * Class names, templates and descriptors come from the host. Guest data can supply only integer constants.
 * The standalone PLC toolchain requires Java 21 and has no bytecode library dependency.
 */
final class BlockCode {
    static final int MAX_BYTES = 1200;
    private static final String PKG = Processor.class.getPackageName().replace('.', '/') + "/";
    private static final MethodType TYPE = MethodType.methodType(int.class, Processor.class, int[].class, int.class,
            ScanCancellation.class, MemoryBus.RamPort.class);
    // this, Processor, int[], admitted count, token and port, then the promoted locals.
    private static final int REPEATS = 3, TOKEN = 4, RAM = 5, COUNT = 6, FLAGS = 7, SCRATCH = 9, FIRST = 10;
    private static final int CONSTRUCTOR_BYTES = 6;
    private static final int SAVED = FIRST + 16, WORDS = 4;
    private static final int RLO = SAVED + WORDS, LEFT = RLO + 1, RIGHT = LEFT + 1, LOCALS = RIGHT + 1;
    private static final int MAX_STACK = 12;
    // Bit f is set iff flag i is present in the five-bit combination f.
    private static final int[] SINGLE_FLAG = {0xaaaaaaaa, 0xcccccccc, 0xf0f0f0f0, 0xff00ff00, 0xffff0000};
    private final Map<Object, Integer> ids = new HashMap<>();
    private final Bytes pool = new Bytes();
    private final Bytes code = new Bytes();
    private final ArrayList<Integer> exits = new ArrayList<>();
    private final Word[] words = new Word[WORDS];
    private int nextWord, scratch = SCRATCH;
    private int reads, writes;
    private boolean flags, loop, rlo;
    private final int mask;
    private final boolean risc;

    BlockCode(boolean risc) {
        mask = risc ? Arithmetic.NZCV : Arithmetic.SZPCO;
        this.risc = risc;
    }

    private static final class Bytes extends ByteArrayOutputStream {
        void u2(int value) { write(value >>> 8); write(value); }
        void u4(int value) { u2(value >>> 16); u2(value); }
        void emit(int... bytes) { for (int b : bytes) write(b); }
        void patch(int at, int offset) {
            buf[at + 1] = (byte) (offset >>> 8);
            buf[at + 2] = (byte) offset;
        }
        void truncate(int length) { count = length; }
    }

    private int utf(String s) {
        Integer previous = ids.get(s);
        if (previous != null) return previous;
        int id = ids.size() + 1;
        ids.put(s, id);
        pool.write(1);
        try {
            new DataOutputStream(pool).writeUTF(s);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return id;
    }

    private record Entry(int tag, int left, int right) {}

    private int entry(int tag, int left, int right) {
        var key = new Entry(tag, left, right);
        Integer previous = ids.get(key);
        if (previous != null) return previous;
        int id = ids.size() + 1;
        ids.put(key, id);
        pool.write(tag);
        pool.u2(left);
        if (tag != 7) pool.u2(right);
        return id;
    }

    private int clazz(String name) { return entry(7, utf(name), 0); }
    private int method(String owner, String name, String desc) {
        return entry(10, clazz(PKG + owner), entry(12, utf(name), utf(desc)));
    }

    void number(int value) {
        if (value >= -1 && value <= 5) code.write(3 + value);
        else if (value == (byte) value) code.emit(0x10, value);
        else if (value == (short) value) { code.write(0x11); code.u2(value); }
        else { code.write(0x13); code.u2(entry(3, value >>> 16, value & 65535)); }
    }

    void cpu() { code.write(0x2b); }
    void call(String name, String descriptor) {
        code.write(0xb6);
        code.u2(method("Processor", name, descriptor));
    }
    private void invoke(Class<?> owner, String name, String descriptor) {
        code.write(0xb6);
        code.u2(entry(10, clazz(owner.getName().replace('.', '/')), entry(12, utf(name), utf(descriptor))));
    }

    void guardFrame(int count, boolean push) {
        code.emit(0x19, RAM);
        read(13);
        if (push) { number(count * 4); sub(); }
        number(count);
        invoke(MemoryBus.RamPort.class, "containsWords", "(II)Z");
        guard();
    }

    void loadWord() {
        code.emit(0x19, RAM);
        scratch();
        invoke(MemoryBus.RamPort.class, "readWord", "(I)J");
    }

    void storeWord(int register) {
        code.emit(0x19, RAM);
        scratch();
        read(register);
        invoke(MemoryBus.RamPort.class, "writeWord", "(II)Z");
    }

    void arithmetic(String name, String descriptor) {
        code.write(0xb8);
        code.u2(method("Arithmetic", name, descriptor));
    }

    // A successful plain-RAM load or store can feed later identical reads in this
    // straight-line prefix. Never delay a store or reuse a PC-relative address.
    // A write through a different base can alias every saved byte.
    private record Word(int base, int offset, int width) {
        boolean aliases(int otherBase, int start, int bytes) {
            return base != otherBase || start < (long) offset + width && offset < (long) start + bytes;
        }
    }

    void forgetWords() { java.util.Arrays.fill(words, null); }

    void rememberStore(int register, int base, int offset, int width) {
        for (int i = 0; i < words.length; i++) {
            var w = words[i];
            if (w != null && w.aliases(base, offset, width)) words[i] = null;
        }
        if (base == 15) return;
        read(register);
        narrow(width * 8);
        code.emit(0x36, saveWord(base, offset, width));
    }

    private int saveWord(int base, int offset, int width) {
        int slot = nextWord++ % WORDS;
        words[slot] = new Word(base, offset, width);
        return SAVED + slot;
    }

    boolean forward(int base, int offset, int width) {
        for (int i = 0; i < words.length; i++) {
            var w = words[i];
            if (w != null && w.base == base && w.offset == offset && w.width == width) {
                scratch = SAVED + i;
                return true;
            }
        }
        return false;
    }

    void read(int r) {
        reads |= 1 << r;
        code.emit(0x15, FIRST + r);
    }
    void write(int r) {
        for (int i = 0; i < words.length; i++)
            if (words[i] != null && words[i].base == r) words[i] = null;
        writes |= 1 << r;
        code.emit(0x36, FIRST + r);
    }
    // An address or floating-point temporary must not clobber a reusable load.
    void scratch() { code.emit(0x15, scratch); }
    void saveScratch() { scratch = SCRATCH; code.emit(0x36, scratch); }
    void add() { code.write(0x60); }
    void sub() { code.write(0x64); }
    void multiply() { code.write(0x68); }

    void asFloat() { floatMethod("intBitsToFloat", "(I)F"); }
    void floatBits() { floatMethod("floatToRawIntBits", "(F)I"); }
    private void floatMethod(String name, String descriptor) {
        code.write(0xb8);
        code.u2(entry(10, clazz("java/lang/Float"), entry(12, utf(name), utf(descriptor))));
    }
    void convertInt() { code.write(0x86); }
    void floatAdd() { code.write(0x62); }
    void floatSubtract() { code.write(0x66); }
    void floatMultiply() { code.write(0x6a); }

    // Spill to the scratch slot so the side exit has an empty JVM operand stack.
    void guardFiniteBits() {
        saveScratch();
        scratch();
        number(0x7f800000);
        and();
        number(0x7f800000);
        xor();
        guard();
        scratch();
    }
    void and() { code.write(0x7e); }
    void or() { code.write(0x80); }
    void xor() { code.write(0x82); }
    void shl() { code.write(0x78); }
    void shr() { code.write(0x7c); }
    void narrow(int bits) { if (bits != 32) { number(Arithmetic.low(-1, bits)); and(); } }

    // Hold the last ALU result and lazy condition codes together. Only materialize
    // the carry on a dependent instruction and merge the flag field at the exit.
    void previous() { flags = true; code.emit(0x16, FLAGS); }
    void carry() {
        previous();
        number(34);
        code.emit(0x7d, 0x88, 0x04, 0x7e);
    }
    void result(boolean keepValue) {
        flags = true;
        if (keepValue) code.write(0x5c);
        code.emit(0x37, FLAGS);
        if (keepValue) code.write(0x88);
    }

    private void exitIf(int opcode) {
        exits.add(code.size());
        code.emit(opcode, 0, 0);
    }
    void guard() { exitIf(0x99); }

    void checkedInt() {
        saveScratch();
        scratch();
        exitIf(0x9b); // iflt
        scratch();
    }

    void compareFloats() {
        number(risc ? 1 : 0);
        arithmetic("tryCompare", "(IIZ)I");
        checkedInt();
        code.emit(0x85, 0x10, 32, 0x79); // place NZCV in the upper word
        result(false);
    }

    void guardRead(int base, int offset, int width) {
        code.emit(0x5c, 0x88); // dup2, l2i
        scratch = base == 15 ? SCRATCH : saveWord(base, offset, width);
        code.emit(0x36, scratch);
        code.emit(0x09, 0x94); // lconst_0, lcmp
        exitIf(0x9b);         // iflt, empty stack on both paths
    }

    static boolean taken(long result, int instruction) {
        int flags = Arithmetic.flags(result);
        return RiscCondition.fromWord(instruction).test((flags & Arithmetic.N) != 0, (flags & Arithmetic.Z) != 0,
                (flags & Arithmetic.C) != 0, (flags & Arithmetic.V) != 0);
    }

    static boolean ciscTaken(long result, int condition) {
        int flags = Arithmetic.flags(result);
        return CiscCondition.of(condition).test((flags & Arithmetic.N) != 0, (flags & Arithmetic.Z) != 0,
                (flags & Arithmetic.P) != 0, (flags & Arithmetic.C) != 0, (flags & Arithmetic.V) != 0);
    }

    private void predicate(int instruction) {
        // Exactly five low flag bits feed any predicate. Compile its truth table
        // once and select the live bit with iushr (the JVM masks int shifts by 31).
        int table = 0;
        for (int f = 0; f < 32; f++) {
            long flags = (long) f << 32;
            if (risc ? taken(flags, instruction) : ciscTaken(flags, instruction)) table |= 1 << f;
        }
        // A single flag needs no data-dependent shift. This also lets the
        // host drop dead parity/overflow computations before a later flag write.
        for (int i = 0; i < SINGLE_FLAG.length; i++) {
            int ones = SINGLE_FLAG[i];
            if (table == ones || table == ~ones) {
                previous();
                number(32 + i);
                code.emit(0x7d, 0x88, 0x04, 0x7e);
                if (table != ones) { number(1); xor(); }
                return;
            }
        }
        number(table);
        previous();
        number(32);
        code.emit(0x7d, 0x88, 0x7c, 0x04, 0x7e); // lushr, l2i, iushr, iconst_1, iand
    }

    void requireFallthrough(int instruction) {
        predicate(instruction);
        exitIf(0x9a);
    }

    /** For a one-cycle predicated move, skip only the write, not retirement.
     * For split prices the inactive case exits before the operation. */
    int beginMove(int instruction, boolean fixedPrice) {
        predicate(instruction);
        if (!fixedPrice) {
            guard();
            return -1;
        }
        int skip = code.size();
        code.emit(0x99, 0, 0); // ifeq
        return skip;
    }

    void endMove(int skip) {
        if (skip >= 0) code.patch(skip, code.size() - skip);
    }

    // Preserve CMP operands for one adjacent SETCC. CMP still produces the
    // architectural flags on every exit, including faults after SETCC.
    void compareInputs() {
        code.emit(0x5c, 0x36, RIGHT, 0x36, LEFT); // dup2, istore, istore
    }

    void setCondition(int condition, boolean afterCompare) {
        int branch = !afterCompare ? 0 : switch (CiscCondition.of(condition)) {
            case E -> 0x9f;
            case NE -> 0xa0;
            case L -> 0xa1;
            case GE -> 0xa2;
            case G -> 0xa3;
            case LE -> 0xa4;
            default -> 0;
        };
        if (branch == 0) predicate(condition);
        else {
            code.emit(0x15, LEFT, 0x15, RIGHT);
            // if_icmp* true; iconst_0; goto done; true: iconst_1
            code.emit(branch, 0, 7, 0x03, 0xa7, 0, 4, 0x04);
        }
        writeRlo();
    }

    private void writeRlo() {
        rlo = true;
        code.emit(0x36, RLO);
    }

    void readRlo() {
        rlo = true;
        code.emit(0x15, RLO);
    }

    void requireRloFallthrough(boolean jumpIfSet) {
        readRlo();
        exitIf(jumpIfSet ? 0x9a : 0x99);
    }

    void bitLogic(int op, int register) {
        if (register < 0) scratch();
        else {
            read(register & 3);
            if (register >= 4) { number(8); shr(); }
        }
        number(1);
        and();
        if ((op & 1) != 0) { number(1); xor(); }
        if ((op & 6) == 2) { readRlo(); and(); }
        if ((op & 6) == 4) { readRlo(); or(); }
        writeRlo();
    }

    void storeRlo(int register) {
        int dest = register & 3;
        int shift = register < 4 ? 0 : 8;
        read(dest);
        number(~(255 << shift));
        and();
        readRlo();
        if (shift != 0) {
            number(shift);
            shl();
        }
        or();
        write(dest);
    }

    record Mark(int offset, int reads, int writes, boolean flags, boolean rlo, int guards) {}

    Mark start() {
        var m = new Mark(code.size(), reads, writes, flags, rlo, exits.size());
        // One cancellation poll per bounded straight-line block. A counted
        // repeat jumps back through this guard on every iteration (<= 64
        // instructions). Arbitrary observers remain on the interpreter.
        if (code.size() == 0) {
            code.emit(0x19, TOKEN);
            invoke(ScanCancellation.class, "getAsBoolean", "()Z");
            exitIf(0x9a);
        }
        return m;
    }

    // The compiler stops at a rejected instruction. No later instruction reads scratch or forwarding facts.
    void rollback(Mark m) {
        code.truncate(m.offset);
        reads = m.reads;
        writes = m.writes;
        flags = m.flags;
        rlo = m.rlo;
        while (exits.size() > m.guards) exits.removeLast();
    }

    boolean finishInstruction(boolean selfEdge) {
        code.emit(0x84, COUNT, 1);
        loop = selfEdge;
        if (length() <= MAX_BYTES) return true;
        loop = false;
        return false;
    }

    // Same prologue and epilogue for every exit, including cancellation before
    // the first store. All promoted destinations therefore need their old values.
    int length() {
        return CONSTRUCTOR_BYTES + 6 + (loop ? 7 : 0) + 6 * Integer.bitCount(reads | writes) + 6 * Integer.bitCount(writes)
                + (flags ? 10 + 12 : 0) + (rlo ? 6 + 10 : 0) + code.size();
    }

    private byte[] body() {
        var out = new Bytes();
        out.emit(0x03, 0x36, COUNT); // completed = 0
        for (int r = 0; r < 16; r++) {
            if (((reads | writes) & (1 << r)) != 0)
                out.emit(0x2c, 0x10, r, 0x2e, 0x36, FIRST + r);
        }
        if (flags) {
            out.emit(0x2b, 0xb6);
            out.u2(method("Processor", "flags", "()I"));
            out.emit(0x85, 0x10, 32, 0x79, 0x37, FLAGS);
        }
        if (rlo) {
            out.emit(0x2b, 0xb6);
            out.u2(method("Processor", "rlo", "()Z"));
            out.emit(0x36, RLO);
        }
        int end = code.size() + (loop ? 7 : 0);
        for (int exit : exits) code.patch(exit, end - exit);
        out.writeBytes(code.toByteArray());
        if (loop) {
            // The only backward host edge. Jump to the first guest instruction,
            // keeping promoted state. All guards skip this trailer and commit.
            out.emit(0x84, REPEATS, -1, 0x1d, 0x9d); // --admitted; iload_3; ifgt
            out.u2(-(code.size() + 4));
        }
        for (int r = 0; r < 16; r++) {
            if ((writes & (1 << r)) != 0)
                out.emit(0x2c, 0x10, r, 0x15, FIRST + r, 0x4f);
        }
        if (flags) {
            out.emit(0x2b, 0x10, mask, 0x16, FLAGS, 0x10, 32, 0x7d, 0x88, 0xb6);
            out.u2(method("Processor", "flags", "(II)V"));
        }
        if (rlo) {
            // flags(RLO, bit << 5)
            out.emit(0x2b, 0x10, Arithmetic.RLO, 0x15, RLO, 0x08, 0x78, 0xb6);
            out.u2(method("Processor", "flags", "(II)V"));
        }
        out.emit(0x15, COUNT, 0xac);
        if (out.size() + CONSTRUCTOR_BYTES != length() || length() > MAX_BYTES) throw new AssertionError("Block size " + out.size());
        return out.toByteArray();
    }

    private byte[] file() {
        byte[] body = body();
        int name = clazz(PKG + "PlcHotBlock"), parent = clazz(PKG + "HotBlock");
        int init = utf("<init>");
        String descriptor = MethodType.methodType(void.class, HotBlock.Layout.class).descriptorString();
        int ctor = utf(descriptor), superCtor = method("HotBlock", "<init>", descriptor);
        int run = utf("run"), signature = utf(TYPE.descriptorString()), attribute = utf("Code");
        var file = new Bytes();
        file.u4(0xcafebabe);
        // Version 49 uses the JVM's type-inference verifier. No stack map attributes are needed.
        file.u2(0);
        file.u2(49);
        file.u2(ids.size() + 1);
        file.writeBytes(pool.toByteArray());
        file.u2(0x0030); // final, super
        file.u2(name);
        file.u2(parent);
        file.u2(0);
        file.u2(0);
        file.u2(2);
        // <init>(Layout layout) { super(layout); }
        var constructor = new Bytes();
        constructor.emit(0x2a, 0x2b, 0xb7);
        constructor.u2(superCtor);
        constructor.write(0xb1);
        if (constructor.size() != CONSTRUCTOR_BYTES) throw new AssertionError("Invalid block constructor");
        writeMethod(file, init, ctor, attribute, 2, 2, constructor.toByteArray());
        writeMethod(file, run, signature, attribute, MAX_STACK, LOCALS, body);
        file.u2(0); // class attributes
        return file.toByteArray();
    }

    private static void writeMethod(Bytes file, int name, int descriptor, int codeAttribute,
                                    int stack, int locals, byte[] body) {
        file.u2(0x0001); // public
        file.u2(name);
        file.u2(descriptor);
        file.u2(1);
        file.u2(codeAttribute);
        file.u4(body.length + 12);
        file.u2(stack);
        file.u2(locals);
        file.u4(body.length);
        file.writeBytes(body);
        file.u2(0); // exception table
        file.u2(0); // code attributes
    }

    HotBlock define(HotBlock.Layout layout) throws ReflectiveOperationException {
        var lookup = MethodHandles.lookup().defineHiddenClassWithClassData(file(), layout, true);
        return lookup.lookupClass().asSubclass(HotBlock.class).getDeclaredConstructor(HotBlock.Layout.class)
                .newInstance(MethodHandles.classData(lookup, "_", HotBlock.Layout.class));
    }
}
