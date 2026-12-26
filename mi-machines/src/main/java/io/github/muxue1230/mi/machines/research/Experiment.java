package io.github.muxue1230.mi.machines.research;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static io.github.muxue1230.mi.machines.research.Prototype.Mode;
import static io.github.muxue1230.mi.machines.research.Experiment.Metric.*;

/** Pure integer models shared by the workbench, PLC probes and server-side destructive verification. */
public final class Experiment {
    public enum Metric {
        CAPACITY(true), VOLTAGE(true), MATERIAL(false),
        OVERLAP(false), DELIVERY(true), IMBALANCE(false), DRIVER(false),
        COLLISION(false), DEVIATION(false), TIME(false),
        WRITEBACK(true), FINISH(false), PARTS(false), DROPS(false), TRANSFER(false),
        FILL(true), SPILL(false), UNEVEN(false), PREHEAT(false),
        CONVERSION(true), HOTSPOT(false), RESIDUE(false), DUTY(false),
        CHARGE(true), HEAT_A(false), HEAT_B(false), STABILIZER(false),
        ZINC(true), IMPURITIES(false), PRESSURE(false), ACID(false),
        MARGIN(true), WORDS(true), THERMAL(false), ROUTING(false);

        public final boolean minimum;
        Metric(boolean minimum) { this.minimum = minimum; }
        public boolean passes(int value, int bound) { return minimum ? value >= bound : value <= bound; }
    }

    /** Aggregate acceptance and the earliest failing sample are intentionally kept separate. */
    public record Reading(Metric metric, int value, int bound, int step, int probe, int observed) {
        public boolean pass() { return metric.passes(value, bound); }
    }

    public static final int LIFT = 1, CUT = 2, TURN = 4;
    public static final int STALL = 8, DEPENDENCY = 16, LOST = 32, ISSUED = 64, STORED = 128;
    public static final int FIRST_ID = 16_777_217;

    private final Prototype design;
    private final Mode mode;
    private final List<Reading> readings = new ArrayList<>(4);
    // Each frame has the probe channels followed by two schematic coordinates and event flags.
    private final int[] frames;
    private final int stride;
    private int size;
    private int peak, stalls;

    private Experiment(Prototype design, Mode mode, int max) {
        this.design = design;
        this.mode = mode;
        stride = design.subject().probes + 3;
        frames = new int[stride * max];
    }

    public static Experiment run(Prototype design, Mode mode) {
        if (!design.subject().modes().contains(mode)) throw new IllegalArgumentException("Incompatible lab test");
        return switch (design.subject()) {
            case CELL -> new Experiment(design, mode, 12).cell();
            case IGBT -> new Experiment(design, mode, 80).inverter();
            case SPINDLE -> new Experiment(design, mode, 19).spindle();
            case CPU -> new Experiment(design, mode, 201).processor();
            case NETWORK -> new Experiment(design, mode, 48).network();
            case MEMORY -> new Experiment(design, mode, 16).memory();
            case CASTING, POLYMER, WIRE, RECOVERY -> IndustrialTrials.run(new Experiment(design, mode, 12));
        };
    }

    public Prototype design() { return design; }
    public Mode mode() { return mode; }
    public int length() { return size; }
    public int clock(int frame) { return design.subject() == Prototype.Subject.CPU ? frame : frame + 1; }
    public int peakBuffer() { return peak; }
    public int stalls() { return stalls; }
    public List<Reading> readings() { return List.copyOf(readings); }
    public boolean pass() {
        for (var check : readings) if (!check.pass()) return false;
        return true;
    }
    public Reading failure() {
        return readings.stream().filter(c -> !c.pass()).min(Comparator.comparingInt(Reading::step)).orElse(null);
    }
    public int sample(int step, int probe) {
        if (step < 0 || step >= size || probe < 0 || probe >= stride - 3) throw new IndexOutOfBoundsException();
        return frames[step * stride + probe];
    }
    public int a(int step) { return frames[(step + 1) * stride - 3]; }
    public int b(int step) { return frames[(step + 1) * stride - 2]; }
    public int flags(int step) { return frames[(step + 1) * stride - 1]; }

    void frame(int a, int b, int p0, int p1, int p2, int p3) {
        int offset = size * stride;
        frames[offset] = p0;
        frames[offset + 1] = p1;
        frames[offset + 2] = p2;
        frames[offset + 3] = p3;
        point(a, b, 0);
    }

    void check(Metric key, int value, int bound, int step, int probe, int observed) {
        readings.add(new Reading(key, value, bound, step, probe, observed));
    }

    private void point(int a, int b, int flags) {
        int end = ++size * stride;
        frames[end - 3] = a;
        frames[end - 2] = b;
        frames[end - 1] = flags;
    }

    private static final int[] PULSE = {0, 1, 2, 2, 4, 4, 2, 2, 4, 4, 2, 0};
    private static final int[] SURGE = {0, 1, 2, 2, 4, 5, 5, 4, 5, 5, 2, 0};
    private static final int[] CAP = {12, 15, 9}, OHM = {2, 4, 1}, PRICE = {2, 2, 1};

    /** Voltage and current are stored in half-units. No rounding at a 2.5x transient. */
    private Experiment cell() {
        int[] groups = new int[2], resistance = new int[6];
        int capacity = 0, cost = 2 * (design.get(12) + design.get(13));
        for (int i = 0; i < 6; i++) {
            int kind = design.get(i);
            capacity += CAP[kind];
            cost += PRICE[kind];
            groups[design.get(i + 6)]++;
            resistance[i] = OHM[kind] + i % 3;
        }
        for (int i = 0; i < 6; i++) {
            int line = design.get(i + 6);
            resistance[i] += groups[line] * (2 - design.get(line + 12));
        }
        int low = 200, first = -1, worst = 0;
        for (int load : mode == Mode.FAST ? SURGE : PULSE) {
            int offset = size * stride;
            int min = 200, probe = 1;
            for (int i = 0; i < 6; i++) {
                int volts = 200 - load * resistance[i];
                frames[offset + i + 1] = volts;
                if (volts < min) { min = volts; probe = i + 1; }
            }
            frames[offset] = min;
            low = Math.min(low, min);
            if (first < 0 && min < 160) { first = size; worst = probe; }
            point(load, groups[0], 0);
        }
        check(CAPACITY, capacity, 72, 0, 0, capacity);
        check(VOLTAGE, low, 160, Math.max(0, first), worst, first < 0 ? low : sample(first, worst));
        check(MATERIAL, cost, mode == Mode.ECO ? 10 : 16, 0, 0, cost);
        return this;
    }

    private static final int[][] NOMINAL = {{0, 0}, {-1, 0}, {0, -2}, {1, 1}};
    private static final int[][] TRIMMED = {{0, 0}, {-1, 0}, {0, -1}, {0, 1}};

    private Experiment inverter() {
        boolean trim = design.get(3) == 1;
        int min = 20, maxDiff = 0, overlap = 0, cross = -1, weak = -1, asymmetric = -1;
        int needed = mode == Mode.FAST ? 16 : 14;
        for (int[] shift : trim ? TRIMMED : NOMINAL) {
            int a = design.get(0) + shift[0], b = design.get(1) + shift[1], delivered = 0;
            int gap = Math.abs(a - b);
            if (asymmetric < 0 && gap > 3) asymmetric = size + 10;
            maxDiff = Math.max(maxDiff, gap);
            for (int j = 0; j < 20; j++) {
                int hi = j >= Math.max(0, a) && j < 10 || j >= 20 + a ? 1 : 0;
                int lo = j >= 10 + b ? 1 : 0;
                if ((hi & lo) == 1) {
                    if (cross < 0) cross = size;
                    overlap++;
                }
                delivered += hi ^ lo;
                int offset = size * stride;
                frames[offset] = hi + lo;
                frames[offset + 1] = hi;
                frames[offset + 2] = lo;
                frames[offset + 3] = delivered;
                point(a, b, 0);
            }
            if (weak < 0 && delivered < needed) weak = size - 1;
            min = Math.min(min, delivered);
        }
        check(OVERLAP, overlap, 0, Math.max(0, cross), 0, cross < 0 ? 0 : 2);
        check(DELIVERY, min, needed, Math.max(0, weak), 3, weak < 0 ? min : sample(weak, 3));
        check(IMBALANCE, maxDiff, 3, Math.max(0, asymmetric), 0,
                asymmetric < 0 ? maxDiff : Math.abs(a(asymmetric) - b(asymmetric)));
        if (mode == Mode.ECO) {
            int extra = trim || design.get(2) == 0 && min < 15 ? 1 : 0;
            check(DRIVER, extra, 0, 0, 3, extra);
        }
        return this;
    }

    private static final int[] X = {2, 6, 6, 2}, Y = {2, 2, 6, 6};

    private Experiment spindle() {
        int top = 1 + design.get(0), bottom = 5 + design.get(1);
        int elapsed = 0, maximum = 0, collisions = 0, first = -1, deviation = -1;
        int tolerance = mode == Mode.ECO ? 4 : 5;
        int limit = mode == Mode.FAST ? 24 : 30;
        int x = 2, y = 2;
        for (int stage = 0; stage < 4; stage++) {
            int target = design.get(2) == 0 ? stage : (4 - stage) % 4;
            if (stage != 0) {
                int dx = (X[target] - x) / 4, dy = (Y[target] - y) / 4;
                boolean lift = design.get(3) == 1 && dy == 0 && (y == top || y == bottom);
                elapsed += lift ? 4 : 2;
                frames[size * stride + 1] = elapsed;
                point(x, y, TURN | (lift ? LIFT : 0));
                for (int d = 0; d < 4; d++) {
                    x += dx;
                    y += dy;
                    frames[size * stride + 1] = ++elapsed;
                    if (!lift && x == 4 && (y == top || y == bottom)) {
                        if (first < 0) first = size;
                        collisions++;
                        frames[size * stride + 2] = 1;
                    }
                    point(x, y, lift ? LIFT : 0);
                }
                if (lift) elapsed += 2;
            }
            int feed = design.get(y == 2 ? 4 : 5) + 1;
            int error = Math.abs(x - 4) + Math.min(Math.abs(y - top), Math.abs(y - bottom)) + feed;
            elapsed += 4 - feed;
            maximum = Math.max(error, maximum);
            if (deviation < 0 && error > tolerance) deviation = size;
            frames[size * stride] = error;
            frames[size * stride + 1] = elapsed;
            point(x, y, CUT);
        }
        check(COLLISION, collisions, 0, Math.max(0, first), 2, first < 0 ? 0 : 1);
        check(DEVIATION, maximum, tolerance, Math.max(0, deviation), 0,
                deviation < 0 ? maximum : sample(deviation, 0));
        int late = 0;
        while (late < size - 1 && sample(late, 1) <= limit) late++;
        check(TIME, elapsed, limit, late, 1, sample(late, 1));
        return this;
    }

    /** Send 64 KiB through a finite FIFO. Lost KiB never count towards a successful delivery. */
    public int strobe(int t) { return design.dial(2) + ((t >> 1) & 1) * design.dial(3); }

    /** Sixteen alternating near/far bursts. Bounds are in tap intervals, delivered
     * words, heat units and routing cost. The clock narrows the eye as density
     * increases the flight time of the far bank. No host timing or random outcomes. */
    private Experiment memory() {
        int tier = mode == Mode.STANDARD ? 0 : mode == Mode.BURST ? 1 : 2;
        int target = tier == 0 ? 52 : tier == 1 ? 102 : 148;
        int cooling = 10 + tier * 5, limit = 28 - tier * 3;
        int drive = design.dial(0), termination = design.dial(1);
        int trim = design.dial(3);
        int burst = design.dial(4), banks = design.dial(5);
        int reflections = Math.abs(termination + 1 - drive);
        int parts = 2 * banks + drive + termination + burst + (trim >= 3 ? 1 : 0);
        int heat = 0, hottest = 0, delivered = 0, margin = Integer.MAX_VALUE;
        int eyeStep = -1, heatStep = -1;
        for (int t = 0; t < 16; t++) {
            int far = (t >> 1) & 1;
            boolean turn = t % 5 == 0 || t % 5 == 3;
            boolean toggling = t % 4 == 1 || t % 4 == 2;
            int skew = far * (tier + 1);
            int open = 5 - drive + Math.max(0, tier + 1 - drive) + reflections + skew
                    + (toggling && burst + banks >= 5 ? 1 : 0);
            int close = 10 - tier - reflections + skew - (turn ? 1 : 0) - (toggling && banks == 4 ? 1 : 0);
            int sample = strobe(t);
            int slack = Math.min(sample - open, close - sample);
            int words = (turn && burst > 1 ? burst - 1 : burst) * banks;
            if (slack >= 1) delivered += words;
            else if (eyeStep < 0) eyeStep = t;
            margin = Math.min(margin, slack);
            heat = Math.max(0, heat - cooling) + drive * 2 + termination + banks
                    + (toggling ? burst : 0) + words / 2;
            if (heat > limit && heatStep < 0) heatStep = t;
            hottest = Math.max(hottest, heat);
            frame(open, close, slack, delivered, heat, parts);
        }
        if (eyeStep < 0) eyeStep = size - 1;
        if (heatStep < 0) heatStep = size - 1;
        check(MARGIN, margin, 1, eyeStep, 0, sample(eyeStep, 0));
        check(WORDS, delivered, target, size - 1, 1, delivered);
        check(THERMAL, hottest, limit, heatStep, 2, sample(heatStep, 2));
        check(ROUTING, parts, 10 + tier * 3, 0, 3, parts);
        return this;
    }

    private Experiment network() {
        int ingress = 2 << design.get(0), capacity = 2 * (1 + design.get(1)), speed = 2 << design.get(2);
        boolean flow = design.get(3) != 0, diversity = design.get(4) != 0, radio = mode == Mode.FAST;
        int parts = 2 * design.get(0) + design.get(1) + 2 * design.get(2) + design.get(3) + 3 * design.get(4);
        int pending = 64, buffered = 0, received = 0, dropped = 0, firstLoss = -1;
        int limit = radio ? 18 : 12;
        for (int tick = 1; tick <= 48; tick++) {
            boolean fade = tick >= 3 && tick <= 6 || tick >= 11 && tick <= 14;
            boolean blocked = radio ? fade && !diversity : tick == 5 || tick == 10;
            int offer = Math.min(ingress, pending), accepted = Math.min(offer, capacity - buffered);
            pending -= flow ? accepted : offer;
            buffered += accepted;
            peak = Math.max(peak, buffered);
            int flags = 0;
            if (accepted != offer) {
                if (flow) {
                    stalls++;
                    flags = STALL;
                } else {
                    if (firstLoss < 0) firstLoss = size;
                    dropped += offer - accepted;
                    flags = LOST;
                }
            }
            int sent = blocked ? 0 : Math.min(buffered, radio ? Math.min(4, speed) : speed);
            received += sent;
            buffered -= sent;
            frames[size * stride] = received;
            frames[size * stride + 1] = buffered;
            frames[size * stride + 2] = pending;
            frames[size * stride + 3] = dropped;
            point(accepted, sent, flags);
            if (pending == 0 && buffered == 0) break;
        }
        int step = firstLoss < 0 ? size - 1 : firstLoss;
        check(DROPS, dropped, 0, step, 3, sample(step, 3));
        int late = Math.min(limit, size - 1);
        check(TRANSFER, received == 64 ? size : Integer.MAX_VALUE, limit, late, 0, late + 1);
        check(PARTS, parts, radio ? 10 : 14, 0, 1, parts);
        return this;
    }

    private Experiment processor() {
        boolean pressure = mode.pressure();
        boolean serial = design.get(0) == 0, guard = design.get(3) == 1, forward = design.get(4) == 1;
        int interval = design.get(1) + 1, depth = design.get(2), count = pressure ? 16 : 8;
        int limit = pressure ? 50 : mode == Mode.ECO ? 24 : 30;
        int maxCost = pressure ? (mode.economy() ? 10 : 11) : mode.economy() ? 6 : 9;
        int cost = (serial ? 1 : 3) + 4 - interval + depth + (guard ? 1 : 0) + (forward ? 1 : 0);

        // Orders stay exact even beyond the last consecutive integer representable by binary32.
        int[] ready = new int[count], buffer = new int[count];
        boolean[] complete = new boolean[count];
        int issued = 0, head = 0, read = 0, tail = 0, stored = 0, lost = 0, next = 0;
        int writing = -1, remaining = 0, firstLoss = -1, last = 0;
        boolean ordered = true;
        for (int tick = 0; tick <= 200; tick++) {
            boolean blocked = pressure && (tick >= 9 && tick < 13 || tick >= 23 && tick < 25);
            int flags = 0, event = 0;
            // Write back, drain the queue, capture one result, then issue. Freeze a blocked port mid-write.
            if (writing >= 0 && !blocked && --remaining == 0) {
                flags |= STORED;
                event = FIRST_ID + writing;
                ordered &= !complete[writing] && event == FIRST_ID + stored;
                complete[writing] = true;
                stored++;
                writing = -1;
                last = tick;
            }
            if (!blocked && writing < 0 && tail > read) {
                writing = buffer[read++];
                remaining = 2;
            }
            if (head < issued && ready[head] <= tick) {
                if (!blocked && writing < 0) {
                    writing = head++;
                    remaining = 2;
                } else if (tail - read < depth) {
                    buffer[tail++] = head++;
                } else if (guard) {
                    flags |= STALL;
                    stalls++;
                } else {
                    if (firstLoss < 0) firstLoss = tick;
                    flags |= LOST;
                    event = FIRST_ID + head++;
                    lost++;
                }
            }
            int arrival = pressure ? issued + (issued >= 8 ? 3 : 0) : 2 * issued;
            if (issued < count && arrival <= tick && tick >= next) {
                boolean waiting = pressure && issued % 4 == 3
                        && (forward ? ready[issued - 1] > tick : !complete[issued - 1]);
                if (waiting) {
                    flags |= DEPENDENCY;
                    stalls++;
                } else if ((head == issued || ready[head] > tick)
                        && (!serial || head == issued && tail == read && writing < 0)) {
                    flags |= ISSUED;
                    ready[issued++] = tick + 6;
                    next = tick + interval;
                }
            }
            peak = Math.max(peak, tail - read);
            frames[size * stride] = stored;
            frames[size * stride + 1] = tail - read;
            frames[size * stride + 2] = issued - head;
            frames[size * stride + 3] = blocked ? 1 : 0;
            point(issued, event, flags);
            if (stored + lost == count || head == issued && read == tail && writing < 0
                    && issued < count && arrival <= tick && lost != 0 && tick >= next) break;
        }
        boolean finished = ordered && stored == count;
        check(WRITEBACK, ordered ? stored : -1, count, firstLoss < 0 ? size - 1 : firstLoss, 1,
                firstLoss < 0 ? stored : b(firstLoss));
        int late = Math.min(size - 1, limit + 1);
        check(FINISH, finished ? last : Integer.MAX_VALUE, limit, late, 0, finished ? late : -1);
        check(PARTS, cost, maxCost, 0, 2, cost);
        return this;
    }
}
