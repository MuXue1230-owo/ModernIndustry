package io.github.muxue1230.mi.plc.ir;

import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.Scalar.Type;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;

/** Host-independent snapshot of bound devices. Unknown writes never acquire permissions from source text. */
public final class IoCatalog {
    public record Point(Type type, boolean read, boolean write, int min, int max, int safe) {
        public Point {
            if (!read && !write) throw new IllegalArgumentException("Inaccessible control point");
            new Metadata.Io("point", 0, write, type, min, max, safe);
        }

        public static Point input(Type type) {
            return switch (type) {
                case BOOL -> new Point(type, true, false, 0, 1, 0);
                case REAL -> range(-Float.MAX_VALUE, Float.MAX_VALUE, 0, false);
                case ADDRESS -> new Point(type, true, false, 0, Scalar.MAX_ADDRESS, 0);
                default -> new Point(type, true, false, Integer.MIN_VALUE, Integer.MAX_VALUE, 0);
            };
        }

        public static Point range(float min, float max, float safe, boolean write) {
            return new Point(REAL, true, write, Float.floatToIntBits(min), Float.floatToIntBits(max),
                    Float.floatToIntBits(safe));
        }

        public Metadata.Io map(String key, boolean output, int slot) {
            if (output ? !write : !read) throw new IllegalArgumentException("Invalid direction: " + key);
            return new Metadata.Io(key, slot, output, type, min, max, output ? safe : 0);
        }
    }

    private final Map<String, Point> points;
    private final boolean defaults;

    private IoCatalog(Map<String, Point> points, boolean defaults) {
        this.points = Map.copyOf(points);
        this.defaults = defaults;
    }

    public static Builder builder() { return new Builder(); }

    /** Offline migration and examples use a finite vocabulary of known actuator fields. */
    public static IoCatalog offline() { return new IoCatalog(Map.of(), true); }

    public static final class Builder {
        private final Map<String, Point> points = new LinkedHashMap<>();

        public Builder add(String label, String field, Point point) {
            String key = key(label, field);
            if (point.write && feedback(field)) throw new IllegalArgumentException("Read-only mode feedback");
            if (points.putIfAbsent(key, point) != null) throw new IllegalArgumentException("Duplicate point: " + key);
            return this;
        }

        public IoCatalog snapshot() { return new IoCatalog(points, false); }
    }

    public static String key(String label, String field) {
        Objects.requireNonNull(label);
        return field == null || field.isEmpty() ? label : label + "." + field.toUpperCase(Locale.ROOT);
    }

    private static boolean feedback(String field) {
        return field != null && (field.equalsIgnoreCase("AUTO") || field.toUpperCase(Locale.ROOT).endsWith(".AUTO"));
    }

    public Point resolve(String label, String field) {
        if ("$VALID".equals(field)) return Point.input(BOOL);
        var point = points.get(key(label, field));
        if (point != null || !defaults) return point;
        String k = field == null ? "" : field.toUpperCase(Locale.ROOT);
        if (feedback(k)) return Point.input(BOOL);
        if (k.endsWith(".REPLACE")) return new Point(BOOL, true, true, 0, 1, 0);
        return switch (k) {
            case "RUN", "CLOSE", "INVERTING" -> new Point(BOOL, true, true, 0, 1, 0);
            case "DIVERT" -> new Point(INT, true, true, 0, 2, 0);
            case "RATIO", "SETTING", "ROLL" -> new Point(INT, true, true, 0, 3, 0);
            case "FILTER" -> new Point(ID, true, true, 0, Integer.MAX_VALUE, 0);
            case "X0", "X1", "Z0", "Z1" -> new Point(INT, true, true, -16, 16, 0);
            case "YMIN", "YMAX" -> new Point(INT, true, true, Integer.MIN_VALUE, Integer.MAX_VALUE, 0);
            case "MODE" -> new Point(INT, true, true, 0, 1, 0);
            case "LAB_TEST" -> new Point(INT, true, true, 0, 30, 0);
            case "LAB_PASS" -> Point.input(BOOL);
            case "LAB_RUN", "LAB_STEP", "LAB_PROBE", "LAB_VALUE", "LAB_METRIC" -> Point.input(INT);
            case "SP", "COIL_SP", "TOWER_SP", "SETPOINT_RPM", "EXCITATION", "OVERSPEED",
                 "FREQUENCY", "PHASE_OFFSET", "RELIEF", "PRESSURE" ->
                    Point.range(-Float.MAX_VALUE, Float.MAX_VALUE, 0, true);
            case "HEAT", "COIL_HEAT", "OPEN", "FUEL" -> Point.range(-1, 100, 0, true);
            case "SPEED" -> Point.range(0, 100, 0, true);
            case "SIGNAL" -> new Point(INT, true, true, 0, 15, 0);
            case "QUOTA" -> new Point(INT, true, true, -1, Integer.MAX_VALUE, 0);
            case "RECIPE" -> new Point(INT, true, true, 0, Integer.MAX_VALUE, 0);
            default -> Point.input(REAL);
        };
    }
}
