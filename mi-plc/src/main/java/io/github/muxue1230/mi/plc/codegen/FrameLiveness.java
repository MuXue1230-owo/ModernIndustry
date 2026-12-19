package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.ir.MiIr.*;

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

    /** Empty on uncertainty. Stop on very large or pathological graphs rather than slowing installation. */
    static BitSet lastConsumers(Routine routine) {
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
            if (op instanceof Address || op instanceof Indirect
                    || op instanceof Store st && word(st.array().first()) >= 0
                    || op instanceof Load ld && word(ld.array().first()) >= 0
                    || op instanceof Block b && (word(b.array().first()) >= 0
                    || b.destination() != null && word(b.destination().first()) >= 0)) return new BitSet();
        }
        var last = new BitSet();
        var live = new BitSet();
        for (int pass = 0; pass < 32; pass++) {
            boolean changed = false;
            last.clear();
            for (int i = n - 1; i >= 0; i--) {
                var op = code.get(i).instruction();
                live.clear();
                if (op instanceof Jump j) live.or(in[labels.get(j.target())]);
                else live.or(in[i + 1]);
                if (op instanceof Branch b) live.or(in[labels.get(b.target())]);
                if (i > 0 && code.get(i - 1).instruction() instanceof Compute prev
                        && word(prev.dst()) >= 0 && prev.dst().bytes() == 4 && !live.get(word(prev.dst()))) {
                    if (op instanceof Branch b && prev.dst().equals(b.condition())
                            || op instanceof Compute c && c.op() == Op.MOVE && prev.dst().equals(c.a())
                            && c.dst().bytes() == 4 && c.dst().type() == prev.dst().type()) last.set(i);
                }
                switch (op) {
                    case Compute c -> { write(live, c.dst()); read(live, c.a()); read(live, c.b()); }
                    case Load l -> { write(live, l.dst()); read(live, l.index()); }
                    case Store s -> { read(live, s.index()); read(live, s.value()); }
                    case Bounds b -> read(live, b.index());
                    case Block b -> {
                        write(live, b.dst());
                        read(live, b.start());
                        read(live, b.count());
                        read(live, b.argument());
                    }
                    case Branch b -> read(live, b.condition());
                    case BiosCall call -> {
                        write(live, call.result());
                        for (var arg : call.arguments()) read(live, arg);
                    }
                    case Invoke call -> {
                        write(live, call.result());
                        for (var arg : call.arguments()) read(live, arg);
                    }
                    case Address ignored -> throw new AssertionError();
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
            if (!changed) return last;
        }
        return new BitSet();
    }
}
