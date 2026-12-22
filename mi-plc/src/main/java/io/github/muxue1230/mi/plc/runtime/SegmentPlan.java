package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bios.MaskRom;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscForm;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.cpu.FunctionBlocks;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.ir.MiIr.Reason;
import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.profile.CpuProfile;
import io.github.muxue1230.mi.plc.risc.RiscCondition;
import io.github.muxue1230.mi.plc.risc.RiscOp;
import io.github.muxue1230.mi.plc.risc.RiscWord;

import java.util.*;

import static io.github.muxue1230.mi.plc.runtime.ProgramLayout.invalid;

/**
 * Final scheduling pass over actual linked instructions. Stops at a back edge, explicit yield or
 * call boundary, including calls inside linked arithmetic routines. Removing the edges into these
 * checkpoints leaves a DAG. A reverse traversal computes a bound for every possible segment start.
 */
public final class SegmentPlan {
    public record Segment(int pc, long maximum, boolean yield, Span source) {}

    private final int[] entries;
    private final List<Segment> segments;

    private SegmentPlan(Map<Integer, Segment> plan) {
        segments = plan.values().stream().sorted(Comparator.comparingInt(Segment::pc)).toList();
        entries = segments.stream().mapToInt(Segment::pc).toArray();
    }

    // One unboxed lookup gives both the current admission rule and the next
    // address a fall-through block must not cross, even for a zero-cost YIELD.
    int locate(int pc) { return Arrays.binarySearch(entries, pc); }
    Segment segment(int index) { return index < 0 ? null : segments.get(index); }
    int fence(int index) {
        int next = index < 0 ? ~index : index + 1;
        return next < entries.length ? entries[next] : Integer.MAX_VALUE;
    }
    public Segment at(int pc) { return segment(locate(pc)); }
    public Collection<Segment> all() { return segments; }

    public static SegmentPlan compile(Firmware fw, ProgramLayout layout, CpuProfile profile, int maxCommandCost) {
        if (layout.tasks().isEmpty()) return new SegmentPlan(Map.of());
        return new Compiler(fw, layout, profile, maxCommandCost).compile();
    }

    /** Plan a finite job at the linked entry point using the same bounds as background tasks. */
    static SegmentPlan forEntry(Firmware firmware, ProgramLayout layout, CpuProfile profile, int entry) {
        return new Compiler(firmware, layout, profile, 8).compile(entry);
    }

    public void requireFits(long budget) {
        var first = all().stream().filter(s -> s.maximum > budget).min(Comparator.comparingInt(Segment::pc));
        if (first.isPresent()) {
            var s = first.get();
            Span p = s.source;
            throw new BuildException("task.segment_budget", p.source(), p.line(), p.column(), p.endColumn(),
                    Integer.toHexString(s.pc), Long.toString(s.maximum), Long.toString(budget));
        }
    }

    private record Node(long cycles, int next, int branch, boolean call, boolean mailbox) {}

    private static final class Compiler {
        private final CpuProfile profile;
        private final ProgramLayout layout;
        private final Target target;
        private final int base, bus, command;
        private final byte[] text, mask;
        private final TreeMap<Integer, Span> lines = new TreeMap<>();
        private final Set<Integer> gates = new HashSet<>(), yields = new HashSet<>();
        private final Map<Integer, Node> graph = new LinkedHashMap<>();

        Compiler(Firmware fw, ProgramLayout layout, CpuProfile profile, int command) {
            this.profile = profile;
            this.layout = layout;
            var section = fw.text(profile.model().hardware.isa());
            target = section.target();
            base = section.address();
            text = section.bytes();
            bus = target.busBytes();
            mask = target.isa() == Target.Isa.RISC ? MaskRom.code(target).code() : null;
            this.command = Math.max(8, command);
        }

        SegmentPlan compile() { return compile(-1); }

        SegmentPlan compile(int entryPoint) {
            for (var gate : layout.gates()) {
                gates.add(gate.pc());
                if (gate.reason() == Reason.YIELD) yields.add(gate.pc());
                lines.put(gate.pc(), gate.at());
            }
            ArrayDeque<Integer> pending = new ArrayDeque<>();
            if (entryPoint >= 0) {
                gates.add(entryPoint);
                pending.add(entryPoint);
            }
            for (var task : layout.tasks()) {
                int entry = layout.entries().get(task.routine());
                gates.add(entry);
                pending.add(entry);
            }
            while (!pending.isEmpty()) {
                int pc = pending.removeFirst();
                if (graph.containsKey(pc)) continue;
                var n = mask == null ? cisc(pc) : risc(pc);
                graph.put(pc, n);
                if (n.branch >= 0) {
                    pending.add(n.branch);
                    if (n.branch <= pc) gates.add(pc);
                }
                if (n.next >= 0) pending.add(n.next);
                if (n.call || n.mailbox) {
                    gates.add(pc);
                    gates.add(n.next);
                }
            }
            // Non-recursive so long straight-line sections produce a diagnostic instead of a host stack overflow.
            Map<Integer, List<Integer>> parents = new HashMap<>();
            Map<Integer, Integer> outgoing = new HashMap<>();
            Map<Integer, Long> costs = new HashMap<>();
            graph.forEach((pc, n) -> {
                int count = 0;
                for (int child : new int[]{n.next, n.branch}) {
                    if (child < 0 || gates.contains(child)) continue;
                    parents.computeIfAbsent(child, k -> new ArrayList<>()).add(pc);
                    count++;
                }
                if (count == 0) pending.add(pc);
                outgoing.put(pc, count);
                costs.put(pc, n.cycles);
            });
            Map<Integer, Segment> result = new HashMap<>();
            int visited = 0;
            while (!pending.isEmpty()) {
                int pc = pending.removeFirst();
                visited++;
                long limit = costs.get(pc);
                if (gates.contains(pc)) {
                    var line = lines.floorEntry(pc);
                    if (line == null) line = lines.ceilingEntry(pc);
                    result.put(pc, new Segment(pc, limit, yields.contains(pc), line == null ? Span.UNKNOWN : line.getValue()));
                }
                for (int parent : parents.getOrDefault(pc, List.of())) {
                    costs.merge(parent, Math.addExact(graph.get(parent).cycles, limit), Math::max);
                    if (outgoing.merge(parent, -1, Integer::sum) == 0) pending.add(parent);
                }
            }
            if (visited != graph.size()) throw invalid("Unbounded segment");
            return new SegmentPlan(result);
        }

        private int transfer(int bytes) { return Math.ceilDiv(bytes, bus); }

        private Node risc(int pc) {
            boolean builtin = Region.MASK_ROM.contains(pc, 4);
            int i = pc - (builtin ? Region.MASK_ROM.base : base);
            var code = builtin ? mask : text;
            if (i < 0 || i > code.length - 4 || (i & 3) != 0) throw invalid("RISC path " + pc);
            var w = RiscWord.decode(code, i);
            var op = w.op();
            boolean conditional = w.condition() != RiscCondition.AL;
            long exec = profile.execute(op, target.bits(), true, false, 0);
            long cost = transfer(4) + (conditional ? Math.max(1, exec) : exec);
            int next = pc + 4, branch = -1;
            boolean call = op == RiscOp.BL, mailbox = false;
            switch (op) {
                case B, BL -> {
                    branch = Math.toIntExact(w.branchAddress(pc));
                    if (branch < 0) throw invalid("RISC branch");
                    if (!conditional && !call) next = -1;
                }
                case MOV -> {
                    if (w.rd() == 15) {
                        if (w.rm() != 14 || w.shiftCount() != 0) throw invalid("Indirect task jump");
                        if (!conditional) next = -1;
                    }
                }
                case PUSH, POP -> {
                    cost += (long) Integer.bitCount(w.regList()) * transfer(4);
                    if (op == RiscOp.POP && (w.regList() & 0x8000) != 0 && !conditional) next = -1;
                }
                case LDRB, LDRSB, STRB -> cost++;
                case LDRH, LDRSH, STRH -> cost += transfer(2) + 1;
                case LDR, STR -> cost += transfer(4) + 1;
                case SVC -> {
                    if (w.immediate() == 0x21) {
                        mailbox = true;
                        cost += 14L * transfer(4) + command;
                    } else if (w.immediate() >= 0xf0 && !conditional) next = -1;
                }
                case HLT, TRAP -> { if (!conditional) next = -1; }
                default -> { }
            }
            return new Node(cost, next, branch, call, mailbox);
        }

        private Node cisc(int pc) {
            if (pc < base || pc >= base + text.length) throw invalid("CISC path " + pc);
            var ins = CiscInstruction.decode(target, text, pc - base);
            var op = ins.op();
            int code = op.code(), next = pc + ins.length(), branch = -1;
            boolean call = code == 0xc4, mailbox = code == 0x0f9c;
            boolean array = code >= 0x61 && code <= 0x63;
            int max = array ? 256 : 0;
            if (code == 0xc5 || code == 0xc8 || code == 0xf3a5 || code == 0xf3ab) {
                throw invalid("Unbounded task instruction");
            }
            long cost = transfer(ins.length()) + Math.max(
                    profile.execute(op, target.bits(), true, ins.memory() || array, max),
                    profile.execute(op, target.bits(), false, ins.memory() || array, max));
            if (op.form().relative()) {
                branch = Math.toIntExact(ins.branchAddress(pc));
                if (branch < 0) throw invalid("CISC branch");
                if (code == 0xc6 || code == 0xc7) next = -1;
            }
            if (code == 0xc2 || code == 0xc3 || code == 0xf4 || code == 0xcc ||
                    (code == 0xca || code == 0xcd) && ins.immediate() >= 0xf0) next = -1;
            if (call || code == 0xc2 || code == 0xc3 || code >= 0x50 && code <= 0x5f ||
                    code == 0x0f89 || code == 0x0f8a) cost += transfer(target.stackBytes());
            if (array) {
                cost += 4L * (transfer(4) + 1) + (code == 0x63 ? 512L : 256L) * (transfer(4) + 1);
            } else if (op.form() == CiscForm.FB) {
                cost += 2L * FunctionBlocks.words(code) * transfer(4) + (mailbox ? command : 0);
            } else if (ins.memory() && code != 0x8c) {
                int width = ins.operandBits() / 8;
                // One read and one write even for a potential read-modify-write on an unaligned operand.
                cost += 2L * (transfer(width) + (width > 1 ? 1 : 0));
            }
            return new Node(cost, next, branch, call, mailbox);
        }
    }
}
