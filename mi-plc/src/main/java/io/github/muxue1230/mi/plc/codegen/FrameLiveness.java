package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar;

import java.util.BitSet;
import java.util.HashMap;

/** Prove when an intermediate 32-bit frame word dies with the immediately following consumer.
 * The same offset can be reused by different statements. Follow both arms and back edges, and
 * treat the return slot as a final read. Addresses, indirect access and frame arrays can alias.
 */
final class FrameLiveness {
    private FrameLiveness() {}

    private static int word(Value value) {
        return value instanceof Slot s && s.space() == Space.FRAME ? s.offset() / 4 : -1;
    }

    private static void read(BitSet live, Value value) {
        int index = word(value);
        if (index >= 0) live.set(index);
    }

    private static void write(BitSet live, Slot slot) {
        if (word(slot) >= 0 && slot.bytes() == 4) live.clear(word(slot));
    }

    private static boolean booleanSlot(Value value) {
        return value instanceof Slot s && s.space() == Space.FRAME && s.type() == Scalar.Type.BOOL && s.bytes() == 4;
    }

    /** Frame offsets may be reused for another type after a complete overwrite. For each
     * Boolean definition, track whether any successor can still read its upper bytes. */
    static BitSet bytePredicates(Routine r) { return analyze(r, true, null); }

    private static boolean consumes(Slot temp, Compute next) {
        if (next.op() == Op.MOVE)
            return temp.equals(next.a()) && next.dst().bytes() == 4 && next.dst().type() == temp.type();
        // A second reference (including a byte or halfword alias) would read stale memory.
        int index = word(temp);
        return temp.equals(next.a()) && word(next.b()) != index || temp.equals(next.b()) && word(next.a()) != index;
    }

    /** Find a private word initialized before any branch, then read and updated in a loop.
     * A complete word can change types after a full overwrite. Partial accesses, escaping
     * addresses, calls, and array aliases conservatively keep the whole frame in memory. */
    static int loopWord(Routine r, BitSet loops) {
        if (loops.isEmpty() || r.result() != null || !r.arguments().isEmpty()) return -1;
        var initialized = new BitSet();
        var seen = new BitSet();
        var updated = new BitSet();
        var reads = new int[r.frameBytes() / 4];
        boolean prefix = true;
        for (int i = 0; i < r.code().size(); i++) {
            var op = r.code().get(i).instruction();
            if (op instanceof Label || op instanceof Jump || op instanceof Boundary) {
                prefix = false;
                continue;
            }
            if (op instanceof Branch br) {
                prefix = false;
                if (word(br.condition()) >= 0 && ((Slot) br.condition()).bytes() != 4) return -1;
                continue;
            }
            if (!(op instanceof Compute c)) return -1;
            for (Value v : new Value[]{c.a(), c.b()}) {
                int index = word(v);
                if (index < 0) continue;
                if (((Slot) v).bytes() != 4 || index >= reads.length) return -1;
                seen.set(index);
                if (loops.get(i)) reads[index]++;
            }
            int index = word(c.dst());
            if (index < 0) continue;
            if (c.dst().bytes() != 4 || index >= reads.length) return -1;
            if (prefix && !seen.get(index)) initialized.set(index);
            seen.set(index);
            if (loops.get(i)) updated.set(index);
        }
        updated.and(initialized);
        int best = -1;
        for (int i = updated.nextSetBit(0); i >= 0; i = updated.nextSetBit(i + 1)) {
            if (reads[i] > (best < 0 ? 1 : reads[best])) best = i;
        }
        return best < 0 ? -1 : best * 4;
    }

    /** Empty on uncertainty. Stop on very large or pathological graphs rather than slowing installation. */
    static BitSet lastConsumers(Routine routine) { return lastConsumers(routine, null); }

    static BitSet lastConsumers(Routine routine, BitSet carried) {
        return analyze(routine, false, carried);
    }

    // A counted loop has two incoming values. Both must be produced in the accumulator
    // immediately before the header or its single unconditional back edge. On either
    // exit from the comparison the private word has no uses after publishing the index.
    private static void carriedCounters(Routine routine, HashMap<Integer, Integer> labels,
                                        BitSet[] in, BitSet last, BitSet carried) {
        var code = routine.code();
        var incoming = new HashMap<Integer, Integer>();
        for (int i = 0; i < code.size(); i++) {
            var op = code.get(i).instruction();
            if (op instanceof Jump j) incoming.merge(j.target(), i, (a, b) -> -1);
            if (op instanceof Branch b) incoming.put(b.target(), -1);
        }
        for (var head : labels.entrySet()) {
            int i = head.getValue(), jump = incoming.getOrDefault(head.getKey(), -1);
            if (i < 1 || jump < i + 6 || !last.get(i + 2) || last.get(i - 1)) continue;
            if (!(code.get(i - 1).instruction() instanceof Compute init) || init.op() != Op.MOVE
                    || !(code.get(i + 1).instruction() instanceof Compute check)
                    || !(code.get(i + 2).instruction() instanceof Branch br)
                    || !(code.get(i + 3).instruction() instanceof Compute save) || save.op() != Op.MOVE
                    || !(code.get(jump - 1).instruction() instanceof Boundary boundary) || boundary.reason() != Reason.LOOP
                    || !(code.get(jump - 2).instruction() instanceof Compute step)
                    || step.op() != Op.ADD && step.op() != Op.SUB) continue;
            Slot index = init.dst();
            int word = word(index);
            if (word < 0 || index.bytes() != 4 || index.type() != Scalar.Type.INT
                    || !index.equals(check.a()) || !index.equals(step.dst())
                    // ST tags a published FOR counter as INDEX. Its full-width bits are unchanged.
                    || !(save.a() instanceof Slot src) || word(src) != word || src.bytes() != 4
                    || src.type() != Scalar.Type.INT && src.type() != Scalar.Type.INDEX
                    || word(check.dst()) == word || save.dst().space() == Space.FRAME
                    || !(check.b() instanceof Literal) || check.op() != Op.GT && check.op() != Op.LT
                    || in[labels.get(br.target())].get(word) || in[i + 4].get(word)) continue;
            carried.set(i - 1);
            carried.set(i + 1);
            carried.set(jump - 2);
        }
    }

    private static BitSet analyze(Routine routine, boolean upperBytes, BitSet carried) {
        var code = routine.code();
        int n = code.size();
        if (n < 2 || routine.frameBytes() < 4 || n > 8192 || (long) routine.frameBytes() * n > 64L * 1024 * 1024)
            return new BitSet();
        var labels = new HashMap<Integer, Integer>();
        var in = new BitSet[n + 1];
        for (int i = 0; i <= n; i++) in[i] = new BitSet();
        read(in[n], routine.result());
        for (int i = 0; i < n; i++) {
            var op = code.get(i).instruction();
            if (op instanceof Label l) labels.put(l.id(), i);
            if (op instanceof Address || op instanceof Indirect || op instanceof TextCopy
                    || op instanceof Store st && word(st.array().first()) >= 0
                    || op instanceof Load ld && word(ld.array().first()) >= 0
                    || op instanceof Block b && (word(b.array().first()) >= 0
                    || b.destination() != null && word(b.destination().first()) >= 0)) return new BitSet();
        }
        var last = new BitSet();
        var full = new BitSet();
        var live = new BitSet();
        for (int pass = 0; pass < 32; pass++) {
            boolean changed = false;
            last.clear();
            full.clear();
            for (int i = n - 1; i >= 0; i--) {
                var op = code.get(i).instruction();
                live.clear();
                if (op instanceof Jump j) live.or(in[labels.get(j.target())]);
                else live.or(in[i + 1]);
                if (op instanceof Branch b) live.or(in[labels.get(b.target())]);
                if (upperBytes && op instanceof Compute def && booleanSlot(def.dst())) {
                    int index = word(def.dst());
                    if (live.get(index)) full.set(index);
                    else last.set(index);
                }
                if (!upperBytes && i > 0 && code.get(i - 1).instruction() instanceof Compute prev
                        && word(prev.dst()) >= 0 && prev.dst().bytes() == 4 && !live.get(word(prev.dst()))) {
                    if (op instanceof Branch b && prev.dst().equals(b.condition())
                            || op instanceof Compute c && consumes(prev.dst(), c)) last.set(i);
                }
                switch (op) {
                    case Compute c -> {
                        write(live, c.dst());
                        // The CISC accumulator can explicitly zero-extend a Boolean. A direct
                        // memory RHS must keep all bytes unless it is a bytewise logical op.
                        if (!upperBytes || !booleanSlot(c.a())) read(live, c.a());
                        if (!upperBytes || !booleanSlot(c.b())
                                || c.op() != Op.AND && c.op() != Op.OR && c.op() != Op.XOR)
                            read(live, c.b());
                    }
                    case Load l -> { write(live, l.dst()); read(live, l.index()); }
                    case Store s -> { read(live, s.index()); read(live, s.value()); }
                    case Bounds b -> read(live, b.index());
                    case Block b -> {
                        write(live, b.dst());
                        read(live, b.start());
                        read(live, b.count());
                        read(live, b.argument());
                    }
                    case Branch b -> {
                        if (!upperBytes || !booleanSlot(b.condition())) read(live, b.condition());
                    }
                    case BiosCall call -> {
                        write(live, call.result());
                        for (var arg : call.arguments()) read(live, arg);
                    }
                    case Invoke call -> {
                        write(live, call.result());
                        for (var arg : call.arguments()) read(live, arg);
                    }
                    case Address ignored -> throw new AssertionError();
                    case TextCopy ignored -> throw new AssertionError();
                    case Indirect ignored -> throw new AssertionError();
                    case Industrial ignored -> {} // Industrial blocks access fixed data addresses.
                    case Label ignored -> {}
                    case Boundary ignored -> {}
                    case Jump ignored -> {}
                }
                if (!in[i].equals(live)) {
                    changed = true;
                    in[i].clear();
                    in[i].or(live);
                }
            }
            if (!changed) {
                last.andNot(full);
                if (carried != null) carriedCounters(routine, labels, in, last, carried);
                return last;
            }
        }
        return new BitSet();
    }
}
