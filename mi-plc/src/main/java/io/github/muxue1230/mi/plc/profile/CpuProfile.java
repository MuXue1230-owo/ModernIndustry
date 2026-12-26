package io.github.muxue1230.mi.plc.profile;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.cisc.CiscOp;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.isa.Fee;
import io.github.muxue1230.mi.plc.isa.InstructionSpec;
import io.github.muxue1230.mi.plc.risc.RiscOp;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** 一款 CPU 的不可变周期表。操作码、标志与权限只来自 ISA，数据包仅能改费用、预算和功率。 */
public record CpuProfile(CpuModel model, int plcBudget, int centralBudget, int idleWatts, int fullWatts,
                         Map<Integer, Fee.Price> prices) implements Processor.Schedule {
    public static final int SCHEMA = 2;

    // CISC opcodes extend beyond Integer's small-value cache. Reuse one key per legal opcode
    // while still consulting the current data pack's immutable price map on every instruction.
    private static final Integer[][] CISC_KEYS = new Integer[256][];
    static {
        for (var op : CiscOp.all()) {
            int prefix = op.code() >>> 8;
            if (CISC_KEYS[prefix] == null) CISC_KEYS[prefix] = new Integer[256];
            CISC_KEYS[prefix][op.code() & 255] = op.code();
        }
    }

    private static Integer ciscKey(int code) {
        if (code >= 0 && code <= 0xffff) {
            var table = CISC_KEYS[code >>> 8];
            if (table != null && table[code & 255] != null) return table[code & 255];
        }
        throw new IllegalArgumentException("Invalid CISC opcode " + code);
    }

    public CpuProfile {
        Objects.requireNonNull(model);
        if (plcBudget <= 0) throw new IllegalArgumentException("plc_budget");
        if (centralBudget <= 0) throw new IllegalArgumentException("central_budget");
        if (idleWatts < 0) throw new IllegalArgumentException("idle_watts");
        if (fullWatts < idleWatts) throw new IllegalArgumentException("full_watts");
        prices = Map.copyOf(prices);
        var instructions = model.instructions();
        for (var op : instructions) {
            Fee.Price price = prices.get(op.code());
            if (price == null || op.fee().extraField() == null && price.extra() != 0) {
                throw new IllegalArgumentException("cycles." + Integer.toHexString(op.code()));
            }
        }
        if (prices.size() != instructions.size()) throw new IllegalArgumentException("Unknown opcode in cycles");
    }

    static Map<Integer, Fee.Price> standardPrices(CpuModel model) {
        var prices = new LinkedHashMap<Integer, Fee.Price>();
        for (var op : model.instructions()) prices.put(op.code(), op.fee().standard());
        return prices;
    }

    @Override public boolean immutable() { return true; }

    @Override public long execute(InstructionSpec op, int bits, boolean taken, boolean memory, long count) {
        Target target = model.hardware;
        boolean risc = target.isa() == Target.Isa.RISC;
        if (risc ? !(op instanceof RiscOp) || bits != target.bits()
                : !(op instanceof CiscOp) || bits > target.bits()) {
            throw new IllegalArgumentException("Wrong opcode or mode for " + model.id);
        }
        Integer key = risc ? Integer.valueOf(op.code()) : ciscKey(op.code());
        return op.fee().cycles(prices.get(key), bits, taken, memory, count);
    }

    public int budget(boolean central) { return central ? centralBudget : plcBudget; }

    public double watts(long used, int budget) {
        return watts(used, budget, 0);
    }

    /** Sample the oscillator before executing the scan. Dynamic draw follows activity * f * V².
     * The simulated regulator raises voltage by 2% per 10% over the rated clock. The legacy
     * profile (zero oscillator) retains its data pack load curve, including the idle baseline. */
    public double watts(long used, int nominal, int hz) {
        double duty = nominal > 0 ? Math.clamp((double) used / nominal, 0.0, 1.0) : 0.0;
        double ratio = hz > 0 ? (double) hz / model.ratedHz() : 1.0;
        double voltage = 1.0 + .2 * Math.max(0, ratio - 1.0);
        return idleWatts + (fullWatts - idleWatts) * duty * ratio * voltage * voltage;
    }
}
