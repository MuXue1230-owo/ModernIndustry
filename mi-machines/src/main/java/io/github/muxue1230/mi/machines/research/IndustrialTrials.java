package io.github.muxue1230.mi.machines.research;

import static io.github.muxue1230.mi.machines.research.Experiment.Metric.*;
import static io.github.muxue1230.mi.machines.research.Prototype.Mode;

/** Integer bench models. Every acceptance value is taken from a player-visible probe.
 * A and B carry extra schematic readings, never hidden acceptance conditions. */
final class IndustrialTrials {
    private IndustrialTrials() {}

    static Experiment run(Experiment e) {
        switch (e.design().subject()) {
            case CASTING -> casting(e);
            case POLYMER -> polymer(e);
            case WIRE -> wire(e);
            case RECOVERY -> recovery(e);
            default -> throw new IllegalArgumentException("Not an industrial trial");
        }
        return e;
    }

    /** Only judge throughput and tail residue at shutdown. For a peak, keep the first
     * violating frame for replay even when a later reading is worse. */
    private static void limit(Experiment e, int probe, Experiment.Metric metric, int standard, int eco, int fast) {
        int bound = switch (e.mode()) {
            case STANDARD -> standard;
            case ECO -> eco;
            case FAST -> fast;
            default -> throw new IllegalArgumentException("Not an industrial condition");
        };
        int step = e.length() - 1, value = e.sample(step, probe);
        if (!metric.minimum && metric != RESIDUE) {
            for (int i = 0; i < e.length(); i++) {
                int reading = e.sample(i, probe);
                value = Math.max(value, reading);
                if (!metric.passes(reading, bound) && i < step) step = i;
            }
        }
        e.check(metric, value, bound, step, probe, e.sample(step, probe));
    }

    /** A narrow runner freezes first. The other vents slowly for the first two pours.
     * Each cavity holds 50 units. All rejected melt goes to the spill probe. */
    private static void casting(Experiment e) {
        var p = e.design();
        int early = p.dial(0), late = p.dial(1), change = p.dial(2);
        int flow = p.dial(3), preA = p.dial(4), preB = p.dial(5);
        int a = 0, b = 0, spill = 0, steps = e.mode() == Mode.FAST ? 8 : 10;
        for (int t = 1; t <= steps; t++) {
            int bias = t <= change ? early : late;
            int left = flow / 2 + bias - 3;
            int da = Math.min(50 - a, Math.min(left, t <= 7 + preA ? 8 : 0));
            int db = Math.min(50 - b, Math.min(flow - left, t > 9 + preB ? 0 : t <= 2 ? 4 : 9));
            a += da;
            b += db;
            spill += flow - da - db;
            e.frame(a, b, Math.min(a, b), spill, Math.abs(a - b), 2 * preA + preB + flow - 10);
        }
        limit(e, 0, FILL, 45, 45, 47);
        limit(e, 1, SPILL, 17, 10, 9);
        limit(e, 2, UNEVEN, 18, 12, 12);
        limit(e, 3, PREHEAT, 7, 6, 7);
    }

    /** The last two steps are a drain with extra cooling. Mixing raises conversion
     * capacity. Excess stock adds heat and the booster only starts on a hot inlet. */
    private static void polymer(Experiment e) {
        var p = e.design();
        int early = p.dial(0), late = p.dial(1), change = p.dial(2);
        int rpm = p.dial(3), cooling = p.dial(4), boost = p.dial(5);
        int stock = 0, out = 0, heat = 4, duty = 0, steps = e.mode() == Mode.FAST ? 10 : 12;
        for (int t = 1; t <= steps; t++) {
            boolean drain = t > steps - 2;
            int feed = drain ? 0 : t <= change ? early : late;
            stock += feed;
            int reacted = Math.min(stock, 2 + rpm + (heat >= 10 ? 1 : 0));
            stock -= reacted;
            out += reacted;
            int extra = heat >= 9 ? boost : 0;
            heat = Math.max(0, heat + 2 * reacted + Math.max(0, stock - rpm) - cooling - extra - (drain ? 2 : 0));
            duty += cooling + extra + rpm;
            e.frame(feed, reacted, out, heat, stock, duty);
        }
        limit(e, 0, CONVERSION, 46, 46, 48);
        limit(e, 1, HOTSPOT, 18, 16, 16);
        limit(e, 2, RESIDUE, 1, 0, 0);
        limit(e, 3, DUTY, 157, 139, 152);
    }

    private static final int[] PULSE = {4, 4, 7, 9, 8, 5, 4, 7, 10, 9, 6, 4};
    private static final int[] SURGE = {5, 8, 10, 10, 8, 6, 8, 9, 11, 10, 8, 5};

    /** Staggered hot spots share one coolant loop. Bypassing a pulse reduces both
     * delivered charge and resistive heating, which grows quadratically. */
    private static void wire(Experiment e) {
        var p = e.design();
        int a = p.dial(0), b = p.dial(1), flow = p.dial(2), coolingA = Math.min(flow, p.dial(3));
        int start = p.dial(4), length = p.dial(5);
        int heatA = 0, heatB = 0, delivered = 0;
        int[] pulses = e.mode() == Mode.FAST ? SURGE : PULSE;
        for (int t = 1; t <= pulses.length; t++) {
            int pulse = pulses[t - 1];
            int current = pulse - (t >= start && t < start + length ? 3 : 0);
            int loss = current * current + 9;
            heatA = Math.max(0, heatA + loss / (7 + 3 * a) + (t >= 3 && t <= 5 ? 2 : 0) - coolingA);
            heatB = Math.max(0, heatB + loss / (7 + 3 * b) + (t >= 8 && t <= 10 ? 2 : 0) - (flow - coolingA));
            delivered += current;
            e.frame(pulse, current, delivered, heatA, heatB, 2 * (a + b) + flow);
        }
        limit(e, 0, CHARGE, 70, 71, 87);
        limit(e, 1, HEAT_A, 15, 13, 14);
        limit(e, 2, HEAT_B, 15, 13, 14);
        limit(e, 3, STABILIZER, 19, 16, 21);
    }

    private static final int[] DUST = {5, 6, 8, 5, 7, 5, 8, 6, 6, 7, 5, 8};
    private static final int[] HEAVY = {7, 8, 10, 9, 7, 8, 10, 9, 9, 8};

    /** Recirculation saves acid but carries fines. A fine mesh loads quickly.
     * Rinsing frees the filter at the cost of acid and a unit of recovered zinc. */
    private static void recovery(Experiment e) {
        var p = e.design();
        int dose = p.dial(0), mesh = p.dial(1), period = p.dial(2);
        int phase = p.dial(3), wash = p.dial(4), recycle = p.dial(5);
        int zinc = 0, leak = 0, pressure = 0, acid = 0;
        int[] stream = e.mode() == Mode.FAST ? HEAVY : DUST;
        for (int i = 0; i < stream.length; i++) {
            int dust = stream[i];
            boolean rinse = (i + phase) % period == 0;
            if (rinse) {
                pressure = Math.max(0, pressure - 4 * wash);
                acid += wash;
            }
            int dissolved = Math.min(dust, dose + recycle);
            acid += dose - recycle;
            int dirt = dust - dissolved + recycle + (dust >= 8 ? 1 : 0);
            int caught = Math.min(dirt, mesh);
            leak += dirt - caught;
            pressure += caught + mesh - 1;
            zinc += dissolved - (rinse ? 1 : 0);
            e.frame(dust, rinse ? wash : 0, zinc, leak, pressure, acid);
        }
        limit(e, 0, ZINC, 64, 65, 68);
        limit(e, 1, IMPURITIES, 2, 2, 2);
        limit(e, 2, PRESSURE, 12, 12, 12);
        limit(e, 3, ACID, 87, 76, 84);
    }
}
