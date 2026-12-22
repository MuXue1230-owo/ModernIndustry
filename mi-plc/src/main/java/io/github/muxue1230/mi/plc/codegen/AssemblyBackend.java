package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bios.MaskRom;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Section;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.runtime.ProgramLayout;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.ir.Scalar.Type;
import io.github.muxue1230.mi.plc.link.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;

/** Emit ordinary assembler source and pass it through exactly the same assembler as hand-written code. */
abstract class AssemblyBackend {
    final Target target;
    final Set<SoftFloat.Op> floating = EnumSet.noneOf(SoftFloat.Op.class);
    final Set<Op> wide = EnumSet.noneOf(Op.class);
    final Set<RiscAnalog.Block> analogue = EnumSet.noneOf(RiscAnalog.Block.class);
    private final StringBuilder assembly = new StringBuilder();
    private final List<Span> positions = new ArrayList<>();
    private final Map<String, String> symbols = new LinkedHashMap<>();
    private final List<Gate> gates = new ArrayList<>();
    private record Gate(String symbol, Reason reason, Span at) {}
    private Span origin = Span.UNKNOWN;
    private int sequence, scope;
    private int scratch;
    private int stack;
    boolean closedUnit, pairedHelpers, biosTarget;
    final CiscPairLoads pairLoads = new CiscPairLoads();

    AssemblyBackend(Target target) { this.target = target; }

    abstract void enter(Routine routine, int bytes);
    abstract void leave(Routine routine);
    final void compute(Compute op) { compute(op, false); }
    abstract void compute(Compute op, boolean registerOnly);
    abstract void test(Compute op, boolean when, String destination);
    void testAndPublish(Compute op, boolean when, String label, Slot output) {
        throw new AssertionError("No paired counter backend");
    }
    abstract void indexed(Array array, Value index, Slot destination, Value source);
    abstract void industrial(Industrial op);
    abstract void biosCall(BiosCall op);
    abstract void invoke(Invoke call, String label);
    abstract void jump(String label);
    abstract void branch(Value test, boolean when, String destination);
    abstract void faultIndex();
    abstract void address(Address address);
    abstract void indirect(Indirect memory);
    abstract void bounds(Bounds bounds);
    abstract void textCopy(TextCopy copy);
    boolean nativeBlock(Block block, Slot descriptor) { return false; }
    void publish(Block block, Array staged) { throw new AssertionError("No staged COPY backend"); }

    final void line(String line) {
        assembly.append(line).append('\n');
        positions.add(origin);
        for (int i = line.indexOf('\n'); i >= 0; i = line.indexOf('\n', i + 1)) positions.add(origin);
    }

    // A new instruction, label or scheduling gate ends adjacent register forwarding.
    final int position() { return positions.size(); }

    final String fresh() { return "aux_" + sequence++; }
    final void mark(String name) { line(name + ":"); }
    private void export(String name) { line(".global " + name); mark(name); }
    private String label(int id) { return "b" + scope + "_" + id; }
    static boolean root(Routine r) { return r.kind() == Kind.SCAN || r.kind() == Kind.BACKGROUND; }

    final void gate(Reason reason) {
        String name = "gate_" + gates.size();
        gates.add(new Gate(name, reason, origin));
        export(name);
        // Consecutive explicit yields must have distinct resume PCs, even with no intervening code.
        if (reason == Reason.YIELD) line(target.isa() == Target.Isa.RISC ? "NOP" : "MOV AL, AL");
    }

    static Map<String, Integer> runtime(Target target) {
        return target.isa() == Target.Isa.RISC ? MaskRom.code(target).exports() : Map.of();
    }

    final NativeProgram build(MiIr ir, Map<String, String> libraries, ProgramLayout.Contract contract,
                              List<ObjectFile> modules) {
        // A closed CISC II program can link private helpers using register pairs.
        // Keep the documented stack interface for all mixed or externally linked objects.
        biosTarget = contract.target().equals("bios");
        closedUnit = modules.isEmpty();
        pairedHelpers = closedUnit && target.isa() == Target.Isa.CISC && target.bits() == 16;
        for (var r : ir.routines()) {
            String name = modules.isEmpty() ? "sub_" + symbols.size() : r.name();
            symbols.put(r.name(), r.kind() == Kind.SCAN ? "main" : name);
        }
        for (var module : modules) for (var symbol : module.symbols()) {
            if (symbol.global() && symbol.segment() == ObjectFile.Segment.TEXT)
                symbols.putIfAbsent(symbol.name(), symbol.name());
        }
        for (var r : ir.routines()) routine(r, closedUnit);
        data(ir);
        String source = assembly.toString(), unit = "generated." + target.isa().sourceExtension;
        if (pairedHelpers) source = pairLoads.rewrite(source, positions);
        var object = Assembler.assemble(target, unit, source);
        if (target.isa() == Target.Isa.CISC) {
            String compact = CiscBranches.shorten(source, object);
            if (!compact.equals(source)) {
                source = compact;
                object = Assembler.assemble(target, unit, source);
            }
        }
        var objects = new ArrayList<ObjectFile>();
        objects.add(object);
        objects.addAll(modules);
        int programBytes = objects.stream().mapToInt(o -> o.size(ObjectFile.Segment.TEXT)).sum();
        if (!analogue.isEmpty()) {
            var lib = RiscAnalog.build(target, analogue, ir.scanTicks());
            floating.addAll(lib.required());
            objects.add(lib.object());
        }
        if (!floating.isEmpty()) objects.add(SoftFloat.object(target, floating, pairedHelpers, pairLoads.entries()));
        if (!wide.isEmpty()) objects.add(WideInteger.build(target, wide, pairedHelpers, pairLoads.entries()));
        var script = new LinkScript(0, 0, Region.LOW_RAM.base, 0, 0, stack, 0,
                runtime(target), List.of());
        var linked = Linker.link(objects, "main", script);
        Map<String, Integer> entries = new LinkedHashMap<>();
        symbols.forEach((name, symbol) -> entries.put(name, linked.exports().get(symbol)));
        var checkpoints = gates.stream().map(g -> new ProgramLayout.Gate(
                linked.exports().get(g.symbol), g.reason, g.at)).toList();
        var locations = new ArrayList<LinkedProgram.Location>();
        for (var where : linked.locations()) {
            if (!where.source().equals(unit)) {
                locations.add(where);
                continue;
            }
            var span = positions.get(where.line().number() - 1);
            locations.add(new LinkedProgram.Location(where.address(), where.end(), span.source(),
                    new ObjectFile.Line(where.line().offset(), span.line(), span.column(), span.endColumn())));
        }
        var layout = new ProgramLayout(ir.scanTicks(), programBytes, ir.symbols(),
                ir.arrays(), ir.tasks(), ir.commands(), entries, checkpoints, libraries, contract);
        var raw = extended(ir, linked.firmware());
        var sections = new ArrayList<>(raw.sections());
        if (ir.metadata().fields().stream().anyMatch(f -> f.deadband())) {
            sections.replaceAll(s -> s.type() == Section.Type.RETAIN_INIT
                    ? new Section(s.type(), 1, s.address(), s.size(), s.bytes()) : s);
        }
        sections.addAll(ir.metadata().sections());
        var firmware = layout.attach(Firmware.of(raw.flags(), raw.minRamBytes(), sections), target.isa());
        Mirm.write(firmware);
        var program = new LinkedProgram(target, firmware, linked.exports(), locations, linked.stackBottom());
        return new NativeProgram(program, source, layout, ir);
    }

    /** R0 and (DX:)AX hold the previous result. Both backends can reuse the first
     * operand without a store/reload. Narrow memory operands may need that register
     * for sign extension. Never reorder two visible memory reads. */
    private Compute forward(Slot value, Compute next) {
        if (target.isa() == Target.Isa.RISC && (next.op() == GT || next.op() == LE)) return null;
        if (value.equals(next.a())) {
            return next.b() instanceof Slot s && s.bytes() < 4 ? null : next;
        }
        if (next.a() instanceof Slot s && s.bytes() < 4) return null;
        // A private Boolean used as an accumulator may have only its low byte
        // initialized. Do not turn that read into a full-width memory operand.
        if (target.isa() == Target.Isa.CISC && next.a().type() == BOOL
                && next.op() != AND && next.op() != OR && next.op() != XOR) return null;
        return switch (next.op()) {
            case ADD, MUL, AND, OR, XOR, EQ, NE -> new Compute(next.op(), next.dst(), value, next.a());
            default -> null;
        };
    }

    private void routine(Routine r, boolean closed) {
        ++scope;
        origin = r.code().isEmpty() ? Span.UNKNOWN : r.code().getFirst().at();
        export(symbols.get(r.name()));
        scratch = r.frameBytes();
        int extra = 0;
        for (Line row : r.code()) {
            if (row.instruction() instanceof Block b) extra = Math.max(extra, b.op() == BlockOp.COPY ? 1056 : 32);
        }
        int bytes = scratch + extra;
        stack = Math.max(stack, bytes + 128);
        if (stack > Region.LOW_RAM.size()) throw issue("codegen.stack", r.name());
        enter(r, bytes);
        var carried = new java.util.BitSet();
        var last = closed ? FrameLiveness.lastConsumers(r, pairedHelpers ? carried : null) : new java.util.BitSet();
        Compute forwarded = null;
        for (int i = 0; i < r.code().size(); i++) {
            Line row = r.code().get(i);
            origin = row.at();
            Instruction instruction = forwarded == null ? row.instruction() : forwarded;
            forwarded = null;
            if (carried.get(i) && instruction instanceof Compute op) {
                if (op.op() == GT || op.op() == LT) {
                    var branch = (Branch) r.code().get(++i).instruction();
                    var publish = (Compute) r.code().get(++i).instruction();
                    testAndPublish(op, branch.when(), label(branch.target()), publish.dst());
                } else compute(op, true);
                continue;
            }
            if (last.get(i + 1) && instruction instanceof Compute op) {
                var next = r.code().get(i + 1).instruction();
                if (next instanceof Compute use) {
                    if (use.op() == MOVE) {
                        compute(new Compute(op.op(), use.dst(), op.a(), op.b()));
                        i++;
                        continue;
                    }
                    forwarded = forward(op.dst(), use);
                    if (forwarded != null) {
                        compute(op, true);
                        continue;
                    }
                }
                if (next instanceof Branch br && switch (op.op()) {
                    case LT, LE, GT, GE, EQ, NE, TRUTH, NOT -> true;
                    default -> false;
                }) {
                    test(op, br.when(), label(br.target()));
                    i++;
                    continue;
                }
            }
            switch (instruction) {
                case Compute op -> compute(op);
                case Address a -> address(a);
                case Indirect memory -> indirect(memory);
                case Bounds b -> bounds(b);
                case Load load -> access(load.array(), load.index(), load.dst(), null);
                case Store store -> access(store.array(), store.index(), null, store.value());
                case Industrial block -> industrial(block);
                case BiosCall call -> biosCall(call);
                case Invoke call -> {
                    String name = symbols.get(call.callee());
                    if (name == null) throw issue("codegen.callee", call.callee());
                    invoke(call, name);
                }
                case Jump j -> jump(label(j.target()));
                case Branch br -> branch(br.condition(), br.when(), label(br.target()));
                case Label l -> mark(label(l.id()));
                case Boundary boundary -> gate(boundary.reason());
                case Block block -> block(block);
                case TextCopy copy -> textCopy(copy);
            }
        }
        leave(r);
    }

    final BuildException issue(String code, String detail) {
        return new BuildException(code, origin.source(), origin.line(), origin.column(), origin.endColumn(), detail);
    }

    private void access(Array a, Value index, Slot dst, Value src) {
        if (index instanceof Literal n) {
            if (Integer.compareUnsigned(n.bits() - a.lower(), a.count()) >= 0) {
                faultIndex();
                return;
            }
            Slot element = a.element(n.bits());
            if (dst == null) move(element, src);
            else move(dst, element);
        } else indexed(a, index, dst, src);
    }

    final void move(Slot dst, Value src) { compute(new Compute(MOVE, dst, src, null)); }
    final Slot work(int word, Type type) { return new Slot(Space.FRAME, scratch + 4 * word, type, 4); }
    static Literal integer(int n) { return new Literal(Scalar.integer(INT, n)); }

    private void reject(Op op, Value a, Value b) {
        Slot test = work(0, BOOL);
        String ok = fresh();
        compute(new Compute(op, test, a, b));
        branch(test, false, ok);
        faultIndex();
        mark(ok);
    }

    private void range(Array a, Value start, Value count) {
        if (start instanceof Literal i && count instanceof Literal n) {
            long delta = (long) i.bits() - a.lower();
            if (delta < 0 || delta + n.bits() > a.count()) faultIndex();
            return;
        }
        reject(LT, start, integer(a.lower()));
        reject(GT, start, integer(a.lower() + a.count() - 1));
        Slot remaining = work(1, INT);
        compute(new Compute(SUB, remaining, start, integer(a.lower())));
        compute(new Compute(SUB, remaining, integer(a.count()), remaining));
        reject(GT, count, remaining);
    }

    private void block(Block b) {
        if (b.count() instanceof Literal n) {
            if (n.bits() < 0 || n.bits() > 256) {
                faultIndex();
                return;
            }
        } else {
            reject(LT, b.count(), integer(0));
            reject(GT, b.count(), integer(256));
        }
        Slot test = work(0, BOOL), i = work(1, INT), index = work(2, INT);
        Slot word = work(3, b.array().first().type());
        boolean copy = b.op() == BlockOp.COPY, find = b.op() == BlockOp.FIND;
        String done = fresh();
        move(b.dst(), find ? integer(-1) : integer(0));
        branch(b.count(), false, done);
        range(b.array(), b.start(), b.count());
        if (copy) range(b.destination(), b.argument(), b.count());
        if (!nativeBlock(b, work(4, INT))) {
            var staged = new Array(work(8, word.type()), 0, 256);
            move(i, integer(0));
            String head = fresh();
            mark(head);
            compute(new Compute(ADD, index, b.start(), i));
            indexed(b.array(), index, word, null);
            if (copy) indexed(staged, i, null, word);
            else if (find) {
                String next = fresh();
                compute(new Compute(EQ, test, word, b.argument()));
                branch(test, false, next);
                move(b.dst(), index);
                jump(done);
                mark(next);
            } else compute(new Compute(ADD, b.dst(), b.dst(), word));
            again(i, test, b.count(), head);
            if (copy) {
                // Destination is untouched until both ranges and the complete source have been read.
                publish(b, staged);
                move(b.dst(), b.count());
            }
        }
        mark(done);
    }

    private void again(Slot i, Slot test, Value count, String head) {
        compute(new Compute(ADD, i, i, integer(1)));
        compute(new Compute(LT, test, i, count));
        gate(Reason.LOOP);
        branch(test, true, head);
    }

    private void data(MiIr ir) {
        int low = ir.ramBytes() > Region.LOW_RAM.size() ? Region.LOW_RAM.size() - 2048 : ir.ramBytes();
        byte[] ram = initial(ir, Region.LOW_RAM, low);
        int data = prefix(ram);
        if (data > 0) bytes(".data", ram, data);
        if (data < low) {
            line(".bss");
            line(".space " + (low - data));
        }
        if (ir.retainBytes() > 0) bytes(".retain", initial(ir, Region.NVRAM, ir.retainBytes()), ir.retainBytes());
    }

    private static int prefix(byte[] bytes) {
        int n = bytes.length;
        while (n > 0 && bytes[n - 1] == 0) n--;
        return (n + 3) & ~3;
    }

    private static byte[] initial(MiIr ir, Region region, int size) {
        byte[] bytes = new byte[size];
        for (var init : ir.initial()) {
            var slot = init.slot();
            if (!region.contains(slot.offset(), slot.bytes())) continue;
            int start = slot.offset() - region.base;
            for (int i = 0; i < slot.bytes(); i++) bytes[start + i] = (byte) (init.bits() >>> (i * 8));
        }
        return bytes;
    }

    private void bytes(String segment, byte[] data, int count) {
        line(segment);
        for (int i = 0; i < count; i += 32) {
            StringBuilder text = new StringBuilder(".byte ");
            for (int j = i; j < Math.min(i + 32, count); j++) {
                if (j != i) text.append(", ");
                text.append(data[j] & 255);
            }
            line(text.toString());
        }
    }

    private Firmware extended(MiIr ir, Firmware fw) {
        if (ir.ramBytes() <= Region.LOW_RAM.size()) return fw;
        if (target.addressLimit() < Region.EXT_RAM.base) throw issue("link.unreachable", "Ext RAM");
        int n = ir.ramBytes() - Region.LOW_RAM.size();
        byte[] ext = initial(ir, Region.EXT_RAM, n);
        int data = prefix(ext);
        List<Section> sections = new ArrayList<>(fw.sections());
        if (data > 0) sections.add(Section.data(Section.Type.DATA_INIT, Region.EXT_RAM.base, Arrays.copyOf(ext, data)));
        if (data < n) sections.add(Section.bss(Region.EXT_RAM.base + data, n - data));
        return Firmware.of(fw.flags(), ir.ramBytes(), sections);
    }
}
