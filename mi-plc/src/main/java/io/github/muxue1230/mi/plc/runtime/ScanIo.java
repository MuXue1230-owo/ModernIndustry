package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.Scalar;

import java.util.*;

import static io.github.muxue1230.mi.plc.bus.Region.IO_IN;
import static io.github.muxue1230.mi.plc.bus.Region.IO_OUT;

/** A scan reads a frozen input table. Unreached branches cannot raise a missing-input alarm. */
final class ScanIo implements MemoryBus.Observer {
    private final MemoryBus bus;
    private final Metadata.Io[] inputs = new Metadata.Io[512], outputs = new Metadata.Io[512];
    private final BitSet offline = new BitSet(512);
    private boolean sampled;
    private final Set<String> missing = new LinkedHashSet<>();
    private final List<String> reads = new ArrayList<>();
    private final Set<Metadata.Io> dirty = new LinkedHashSet<>();
    private final List<Metadata.Io> points;
    private final Map<String, Double> safe;

    // A force pins the bytes after each guest write, including split stores on narrow CPUs.
    private final Map<Integer, Integer> pins = new HashMap<>();

    @Override public boolean observesRam() { return !pins.isEmpty(); }

    void pin(int address, int bytes, int value) {
        bus.supply(address, bytes, value);
        if (points.isEmpty() && pins.isEmpty()) bus.bindScanIo(this);
        for (int i = 0; i < bytes; i++) pins.put(address + i, value >>> (8 * i) & 255);
    }

    void clearPins() {
        if (points.isEmpty() && !pins.isEmpty()) bus.bindScanIo(null);
        pins.clear();
    }

    ScanIo(MemoryBus bus, Metadata metadata) {
        this.bus = bus;
        points = metadata.io();
        var defaults = new LinkedHashMap<String, Double>();
        for (var point : points) {
            (point.output() ? outputs : inputs)[point.slot()] = point;
            if (point.output()) defaults.put(point.name(), number(point.type(), point.safe()));
        }
        safe = Collections.unmodifiableMap(defaults);
        if (!points.isEmpty()) bus.bindScanIo(this);
    }

    static double number(Scalar.Type type, int bits) {
        var value = new Scalar(type, bits);
        return type == Scalar.Type.REAL ? (double) value.asReal() : bits;
    }

    static int encode(Scalar.Type type, double value) {
        if (type == Scalar.Type.REAL) return Scalar.real((float) value).bits();
        int bits = (int) value;
        if (value != bits) throw new IllegalArgumentException("Expected a 32-bit integer");
        return new Scalar(type, bits).bits();
    }

    boolean online(int slot) { return sampled && !offline.get(slot); }

    void copySamples(ScanIo from) {
        sampled = from.sampled;
        offline.clear();
        offline.or(from.offline);
    }

    void begin(Map<String, Double> values) {
        sampled = false;
        reads.clear();
        offline.clear();
        missing.clear();
        dirty.clear();
        for (Metadata.Io point : points) {
            if (point.output()) continue;
            String input = point.sampleName();
            Double value = values.get(input);
            int bits = 0;
            if (value == null || !Double.isFinite(value)) {
                offline.set(point.slot());
            } else {
                bits = point.validity() ? 1 : encode(point.type(), value);
                if (!point.accepts(bits)) throw new IllegalArgumentException("Input out of range " + point.name());
            }
            bus.supply(point.address(), 4, bits);
        }
        sampled = true;
    }

    @Override public void transferred(int pc, MemoryBus.Access access, int address, int width, int value) {
        if (!pins.isEmpty() && access == MemoryBus.Access.WRITE) {
            for (int i = 0; i < width; i++) {
                var fixed = pins.get(address + i);
                if (fixed != null) bus.supply(address + i, 1, fixed);
            }
        }
        boolean read = access == MemoryBus.Access.READ;
        int offset = address - (read ? IO_IN.base : IO_OUT.base);
        if (offset < 0 || offset >= IO_IN.size()) return;
        for (int slot = offset >>> 2; slot <= (offset + width - 1) >>> 2; slot++) {
            var point = (read ? inputs : outputs)[slot];
            if (point == null) continue; // Raw assembly may address unbound slots. Never publish them.
            if (read) {
                if (offline.get(slot)) missing.add(point.sampleName());
                if (point.validity()) continue;
                // A 16-bit CPU loads the low and high halves separately.
                if (address <= point.address() && reads.size() < 8192) reads.add(point.name());
            } else if (access == MemoryBus.Access.WRITE) dirty.add(point);
        }
    }

    Map<String, Double> finish() {
        if (dirty.isEmpty()) return Map.of();
        var result = new LinkedHashMap<String, Double>();
        for (var point : dirty) {
            int bits = bus.inspect(point.address(), 4);
            if (!point.accepts(bits)) throw new IllegalArgumentException("Output out of range " + point.name());
            result.put(point.name(), number(point.type(), bits));
        }
        return Collections.unmodifiableMap(result);
    }

    Map<String, Double> reset() {
        for (var point : points) if (point.output()) bus.supply(point.address(), 4, point.safe());
        return safe;
    }
    Map<String, Double> safe() { return safe; }
    Set<String> missing() { return missing.isEmpty() ? Set.of() : Set.copyOf(missing); }
    List<String> reads() { return reads.isEmpty() ? List.of() : List.copyOf(reads); }
}
