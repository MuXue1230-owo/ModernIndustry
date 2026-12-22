package io.github.muxue1230.mi.plc.ir;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.Scalar.Type;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Typed compiler input to both instruction selectors. Never written to a chip or interpreted. */
public record MiIr(int scanTicks, List<Routine> routines, List<Task> tasks, List<Command> commands,
                   Map<String, Slot> symbols,
                   Map<String, Array> arrays, List<Initial> initial, int ramBytes, int retainBytes,
                   Metadata metadata, List<PlcDiagnostic> warnings) {
    public MiIr {
        routines = List.copyOf(routines);
        tasks = List.copyOf(tasks);
        commands = List.copyOf(commands);
        symbols = Collections.unmodifiableMap(new LinkedHashMap<>(symbols));
        arrays = Collections.unmodifiableMap(new LinkedHashMap<>(arrays));
        initial = List.copyOf(initial);
        warnings = List.copyOf(warnings);
    }

    /** Debug layout array 0 is the length, 1..N hold Unicode code points. */
    public static final String TEXT_PREFIX = "$str:";

    public enum Space { RAM, RETAIN, INPUT, OUTPUT, FRAME }
    public enum Kind { SCAN, FUNCTION, INSTANCE, BACKGROUND }

    public sealed interface Value permits Slot, Literal {
        Type type();
    }

    public record Literal(Scalar value) implements Value {
        @Override public Type type() { return value.type(); }
        public int bits() { return value.bits(); }
    }

    /** Absolute guest address except for FRAME, which is relative to the current private frame. */
    public record Slot(Space space, int offset, Type type, int bytes, boolean unsigned) implements Value {
        public Slot(Space space, int offset, Type type, int bytes) { this(space, offset, type, bytes, false); }
        public Slot {
            Objects.requireNonNull(space);
            Objects.requireNonNull(type);
            boolean narrow = type == Type.INT && (bytes == 1 || bytes == 2);
            if (offset < 0 || (unsigned && type != Type.INT) || (!narrow && bytes != type.bytes() && bytes != 4)
                    || (offset & (bytes - 1)) != 0) {
                throw new IllegalArgumentException("Invalid slot");
            }
        }

        public Slot plus(int delta) { return new Slot(space, Math.addExact(offset, delta), type, bytes, unsigned); }
    }

    public record Initial(Slot slot, int bits) {}
    public record Array(Slot first, int lower, int count) {
        public Slot element(int index) {
            int offset = index - lower;
            if (Integer.compareUnsigned(offset, count) >= 0) throw new IndexOutOfBoundsException(index);
            return first.plus(offset * first.bytes());
        }
    }

    public record Routine(String name, Kind kind, List<Slot> arguments, Slot result, int frameBytes,
                          List<Line> code, boolean external) {
        public Routine {
            arguments = List.copyOf(arguments);
            code = List.copyOf(code);
        }
    }

    public record Command(String instance, String name, int id, int address, Map<String, String> strings,
                          Map<String, Slot> inputs, Map<String, Slot> outputs) {
        public Command {
            strings = Collections.unmodifiableMap(new LinkedHashMap<>(strings));
            inputs = Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
            outputs = Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
        }
    }

    public record Task(String name, String routine, boolean continuous, int timeout, Slot trigger,
                       Slot control, Slot busy, Slot done, Slot scans, Slot fault) {}

    public record Line(Span at, Instruction instruction) {}

    public enum Op {
        MOVE, TRUTH, TO_INT, TO_REAL, NEG, NOT, ABS, SQRT, ROUND,
        ADD, SUB, MUL, DIV, MOD, AND, OR, XOR, EQ, NE, LT, LE, GT, GE,
        UDIV, UMOD, SHL, SHR, SAR
    }

    public sealed interface Instruction permits Compute, Load, Store, Block, TextCopy, Industrial, Invoke,
            Label, Jump, Branch, Boundary, Address, Indirect, Bounds, BiosCall {}

    /** For unary operations b is null. Slots holding a predicate contain canonical 0 or 1. */
    public record Compute(Op op, Slot dst, Value a, Value b) implements Instruction {}
    public record Load(Slot dst, Array array, Value index) implements Instruction {}
    public record Address(Slot dst, Slot object) implements Instruction {}
    /** A guest data address, never a host pointer. Exactly one side is present. */
    public record Indirect(Value pointer, int width, boolean unsigned, Slot dst, Value src) implements Instruction {
        public Indirect {
            if ((dst == null) == (src == null) || (width != 1 && width != 2 && width != 4))
                throw new IllegalArgumentException("Invalid indirect operation");
        }
    }
    public record Bounds(Value index, int count) implements Instruction {}
    public record Store(Array array, Value index, Value value) implements Instruction {}

    /** Compiler-proved disjoint string slices. Both offsets exclude the length word.
     * The producer bounds the offsets and count to their buffers before entering this loop. */
    public record TextCopy(Array destination, Value to, Array source, Value from, Value count) implements Instruction {}

    public enum BlockOp { SUM, FIND, COPY }
    public record Block(BlockOp op, Slot dst, Array array, Value start, Value count, Array destination,
                        Value argument) implements Instruction {}

    public record Industrial(String type, int address) implements Instruction {}
    /** Fixed service number, scalar argument or four video arguments, optional return value. */
    public record BiosCall(int service, List<Value> arguments, Slot result) implements Instruction {
        public BiosCall {
            arguments = List.copyOf(arguments);
            if (arguments.size() != (service == 0x12 ? 4 : 1)) throw new IllegalArgumentException("BIOS arguments");
        }
    }
    public record Invoke(String callee, List<Value> arguments, Slot result) implements Instruction {
        public Invoke { arguments = List.copyOf(arguments); }
    }
    public record Label(int id) implements Instruction {}
    public record Jump(int target) implements Instruction {}
    public record Branch(Value condition, boolean when, int target) implements Instruction {}
    public enum Reason { LOOP, CALL, RETURN, YIELD }
    public record Boundary(Reason reason) implements Instruction {}
}
