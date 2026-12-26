package io.github.muxue1230.mi.machines.research;

import java.util.List;

/** Complete bounded virtual wiring. The code contains no sample, material, progress or reward. */
public record Prototype(Subject subject, int code) {
    public static final int RULES = 1;

    public enum Subject {
        CELL("high_density_cell", "battery_module", 7, 186624),
        IGBT("igbt_module", "power_valve", 4, 84),
        SPINDLE("five_axis_spindle", "milling_machine", 3, 324),
        CPU("high_speed_processor", "integrated_circuit", 4, 168),
        NETWORK("network_link", "network_card", 4, 216),
        // Append only. The workbench packet and LAB_TEST both depend on this order.
        CASTING("blade_casting", "superalloy_turbine_blade", new int[]{1, 5, 1, 5, 2, 6, 10, 14, 0, 3, 0, 2}),
        POLYMER("rubber_reactor", "synthetic_rubber", new int[]{3, 7, 3, 7, 3, 7, 1, 4, 6, 11, 0, 4}),
        WIRE("wire_stabilization", "superconducting_wire", new int[]{0, 3, 0, 3, 5, 10, 2, 6, 2, 9, 1, 4}),
        RECOVERY("dust_recovery", "eaf_dust", new int[]{4, 8, 1, 4, 2, 5, 0, 1, 1, 4, 0, 2}),
        MEMORY("memory_bus", "ram_3", 4, 4 * 4 * 9 * 5 * 4 * 4);

        public final String id, sample;
        public final int probes, combinations;
        private final int[] ranges;

        /** Pairs of inclusive dial endpoints, in the same order as the two rows on the bench. */
        Subject(String id, String sample, int[] ranges) {
            this.id = id;
            this.sample = sample;
            this.probes = 4;
            this.ranges = ranges;
            int count = 1;
            for (int i = 0; i < ranges.length; i += 2) count *= ranges[i + 1] - ranges[i] + 1;
            this.combinations = count;
        }

        public boolean industrial() { return ranges != null; }

        Subject(String id, String sample, int probes, int combinations) {
            this.id = id;
            this.sample = sample;
            this.probes = probes;
            this.combinations = combinations;
            this.ranges = null;
        }

        public List<Mode> modes() {
            if (this == MEMORY) return List.of(Mode.STANDARD, Mode.BURST, Mode.DENSE);
            if (this == NETWORK) return List.of(Mode.STANDARD, Mode.FAST);
            return this == CPU ? List.of(Mode.STANDARD, Mode.STRESS, Mode.ECO, Mode.STRESS_ECO)
                    : List.of(Mode.STANDARD, Mode.ECO, Mode.FAST);
        }

        public Prototype original() {
            return switch (this) {
                case CELL, IGBT -> new Prototype(this, 0);
                case SPINDLE -> of(this, 1, 1, 0, 0, 1, 1);
                case CPU -> of(this, 0, 2, 0, 0, 0);
                case NETWORK -> of(this, 2, 1, 0, 0, 0);
                case MEMORY -> of(this, 0, 0, 2, 0, 0, 0);
                case CASTING -> dials(3, 3, 5, 10, 0, 0);
                case POLYMER -> dials(6, 6, 5, 1, 6, 0);
                case WIRE -> dials(0, 0, 5, 2, 2, 1);
                case RECOVERY -> dials(4, 1, 5, 0, 1, 0);
            };
        }

        public Prototype dials(int... values) {
            if (!industrial() || values.length != controls()) throw new IllegalArgumentException("Invalid dials");
            int[] digits = values.clone();
            for (int i = 0; i < digits.length; i++) digits[i] -= ranges[2 * i];
            return of(this, digits);
        }

        public int controls() {
            return switch (this) {
                case CASTING, POLYMER, WIRE, RECOVERY -> ranges.length / 2;
                case CELL -> 14; // Six cell types, six taps, two busbars.
                case IGBT -> 4; // Two gaps, common driver, compensation.
                case MEMORY -> 6; // Drive, termination, strobe, skew trim, burst length and parallel banks.
                case SPINDLE -> 6; // Clamps, route, lift, feed for both zones.
                case NETWORK -> 5; // Ingress, FIFO, egress, flow control, radio diversity.
                case CPU -> 5; // Pipeline, interval, queue, backpressure, forwarding.
            };
        }

        public int options(int index) {
            if (index < 0 || index >= controls()) throw new IllegalArgumentException("Control index");
            return switch (this) {
                case CASTING, POLYMER, WIRE, RECOVERY -> ranges[2 * index + 1] - ranges[2 * index] + 1;
                case CELL -> index < 6 ? 3 : 2;
                case IGBT -> index < 2 ? 6 : 2;
                case SPINDLE -> index == 2 || index == 3 ? 2 : 3;
                case NETWORK -> index == 1 ? 6 : index < 3 ? 3 : 2;
                case CPU -> index == 1 ? 3 : index == 2 ? 7 : 2;
                case MEMORY -> index == 2 ? 9 : index == 3 ? 5 : 4;
            };
        }
    }

    public enum Mode {
        STANDARD("", 1), ECO("_eco", 3), FAST("_fast", 3), STRESS("_3", 1), STRESS_ECO("_3_eco", 3),
        BURST("_8", 2), DENSE("_64", 3);

        public final String suffix;
        public final int sets;
        Mode(String suffix, int sets) { this.suffix = suffix; this.sets = sets; }
        public boolean pressure() { return this == STRESS || this == STRESS_ECO; }
        public boolean economy() { return this == ECO || this == STRESS_ECO; }
        public int bit() { return 1 << ordinal(); }
        public int prerequisite() {
            return switch (this) {
                case STANDARD -> 0;
                case STRESS_ECO -> STRESS.bit();
                case DENSE -> BURST.bit();
                default -> STANDARD.bit();
            };
        }
    }

    public Prototype {
        if (code < 0 || code >= subject.combinations) throw new IllegalArgumentException("Invalid prototype");
    }

    public static Prototype of(Subject subject, int... controls) {
        if (controls.length != subject.controls()) throw new IllegalArgumentException("Wrong control count");
        int code = 0;
        for (int i = controls.length - 1; i >= 0; i--) {
            int radix = subject.options(i);
            if (controls[i] < 0 || controls[i] >= radix) throw new IllegalArgumentException("Invalid control");
            code = code * radix + controls[i];
        }
        if (subject == Subject.IGBT) {
            int pair = controls[2] == 1 ? controls[0] : 6 + controls[0] * 6 + controls[1];
            code = 42 * controls[3] + pair;
        }
        return new Prototype(subject, code);
    }

    /** Physical setting shown to the player. Saved designs still use zero-based digits. */
    public int dial(int index) {
        if (subject == Subject.MEMORY) return get(index) + (index == 1 || index == 3 ? 0 : 1);
        return get(index) + (subject.industrial() ? subject.ranges[2 * index] : 0);
    }

    public int get(int index) {
        int radix = subject.options(index);
        if (subject == Subject.IGBT) {
            int pair = code % 42;
            return switch (index) {
                case 0 -> pair < 6 ? pair : (pair - 6) / 6;
                case 1 -> pair % 6;
                case 2 -> pair < 6 ? 1 : 0;
                default -> code / 42;
            };
        }
        int n = code;
        for (int i = 0; i < index; i++) n /= subject.options(i);
        return n % radix;
    }

    public Prototype with(int index, int value) {
        int[] controls = new int[subject.controls()];
        for (int i = 0; i < controls.length; i++) controls[i] = get(i);
        if (subject == Subject.IGBT && index == 1 && get(2) == 1) index = 0;
        if (index < 0 || index >= controls.length) throw new IllegalArgumentException("Control index");
        controls[index] = value;
        return of(subject, controls);
    }

    public Prototype cycle(int index, int by) {
        return with(index, Math.floorMod(get(index) + by, subject.options(index)));
    }

    public String share() { return "MI-LAB" + RULES + "/" + subject.id + "/" + code; }

    public static Prototype parse(String text) {
        if (text.length() > 80) throw new IllegalArgumentException("Invalid prototype");
        var parts = text.strip().split("/", -1);
        if (parts.length == 3 && parts[0].equals("MI-LAB" + RULES)) {
            for (Subject s : Subject.values()) if (s.id.equals(parts[1])) return new Prototype(s, Integer.parseInt(parts[2]));
        }
        throw new IllegalArgumentException("Invalid prototype");
    }
}
