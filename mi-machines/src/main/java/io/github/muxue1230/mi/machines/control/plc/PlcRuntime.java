package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.runtime.RetainChip;
import io.github.muxue1230.mi.plc.runtime.RetainedMemory;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.ImageException;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import io.github.muxue1230.mi.plc.runtime.ScanCancellation;

import java.util.*;

import static io.github.muxue1230.mi.plc.image.ImageException.Code.*;

/** One boot of a PLC. No source parser, item stacks or world references on the CPU side. */
public final class PlcRuntime {
    private static final int STARTUP_SCANS = 4;

    private PlcMachine machine, spare;
    private final List<Metadata.Io> points;
    private final Map<String, Double> forces = new LinkedHashMap<>();
    private PlcMachine.Scan last;
    private int workerScans;
    private final List<RetainChip> chips;
    private final RetainedMemory retention;

    private PlcRuntime(PlcMachine machine, List<Metadata.Io> points, List<RetainChip> chips) {
        this.machine = machine;
        this.points = points;
        this.chips = List.copyOf(chips);
        retention = chips.isEmpty() ? null : new RetainedMemory(machine.bios().cpu().boot(), machine.identity(), chips);
    }

    boolean worn() { return retention != null && retention.readOnly(); }
    boolean lowEndurance() { return retention != null && retention.warning(); }
    RetainChip chip(int index) { return chips.get(index); }
    int commitChips(boolean scan, boolean check) {
        if (retention == null || !(scan || check)) return 0;
        var changed = retention.commit(machine.bios().cpu().bus(), scan, check);
        int mask = 0;
        for (int i = changed.nextSetBit(0); i >= 0; i = changed.nextSetBit(i + 1)) mask |= 1 << i;
        return mask;
    }

    static PlcRuntime boot(Hardware hardware, boolean central, CpuProfiles profiles, byte[] image,
                           byte[] committed, String library, byte[] rescue) {
        return boot(hardware, central, profiles, image, committed, library, rescue, List.of(), null, null);
    }

    static PlcRuntime boot(Hardware hardware, boolean central, CpuProfiles profiles, byte[] image,
                           byte[] committed, String library, byte[] rescue, List<RetainChip> chips,
                           PlcExpansionCard first, PlcExpansionCard second) {
        // POST validates the memory map and selects the active ISA. Check the decoded contracts
        // before exposing a CPU or allowing a single guest instruction to execute.
        var options = new Bios.Options(f -> true, f -> true, rescue, first, second);
        var result = Bios.post(hardware, image, committed, new byte[2048], options);
        if (!result.ready()) throw result.failure();
        var bios = result.machine();
        String target = bios.layout().contract().target();
        if (!target.isEmpty() && !target.equals(central ? "central" : "plc")) {
            throw new IllegalArgumentException("TARGET_MISMATCH " + target);
        }
        for (var required : bios.layout().libraries().entrySet()) {
            if (!required.getValue().equals(library)) throw new ImageException(MISSING_LIBRARY, required.getKey());
        }
        var metadata = bios.cpu().boot().metadata();
        validatePoints(metadata.io());
        var machine = new PlcMachine(bios, profiles, central);
        bios.cpu().predecode(profiles, central);
        return new PlcRuntime(machine, metadata.io(), chips);
    }

    static void validatePoints(List<Metadata.Io> points) {
        var catalog = IoCatalog.offline();
        for (var io : points) {
            if (!io.output()) continue;
            String key = io.name();
            int dot = key.indexOf('.');
            if (dot < 0) throw new ImageException(BINDING_MISMATCH, key);
            var point = catalog.resolve(key.substring(0, dot), key.substring(dot + 1));
            if (point == null || !point.write() || !point.map(key, true, io.slot()).equals(io)) {
                throw new ImageException(BINDING_MISMATCH, key);
            }
        }
    }

    public PlcMachine machine() { return machine; }
    public String identity() { return machine.identity(); }
    public int scanTicks() { return machine.layout().scanTicks(); }
    public int ramUsed() { return machine.ramUsed(); }
    public int activeTaskCount() { return machine.activeTasks(); }
    public int lastUsed() { return last == null ? 0 : Math.toIntExact(last.cycles()); }
    double lastWatts(int idle) { return last == null ? idle : last.watts(); }
    public CpuFault fault() { return machine.fault(); }
    public Set<String> missing() { return last == null ? Set.of() : last.missing(); }
    public List<Metadata.Io> points() { return points; }

    public Map<String, Double> memory() {
        var values = new LinkedHashMap<String, Double>();
        machine.layout().symbols().forEach((key, s) -> values.put(key, machine.inspect(s)));
        return Collections.unmodifiableMap(values);
    }

    public double readArrayValue(String name, int index) {
        return machine.inspect(name + "[" + index + "]");
    }

    public boolean preset(String key, double value) { return machine.preset(key, value); }
    public Map<String, Double> forced() { return Collections.unmodifiableMap(forces); }
    public void releaseAll() { forces.clear(); }
    public boolean release(String name) { return forces.remove(canonical(name)) != null; }

    private String canonical(String name) {
        for (var io : points) if (io.name().equalsIgnoreCase(name)) return io.name();
        return name;
    }

    public boolean force(String name, double value) {
        if (name == null || name.isBlank() || !Double.isFinite(value)) return false;
        String key = canonical(name.strip());
        for (var point : points) {
            if (!point.name().equals(key)) continue;
            boolean real = point.type() == io.github.muxue1230.mi.plc.ir.Scalar.Type.REAL;
            int bits = real ? Float.floatToIntBits((float) value) : (int) value;
            if ((!real && bits != value) || !point.accepts(bits)) return false;
            forces.put(key, value);
            return true;
        }
        if (!machine.preset(key, value)) return false;
        forces.put(key, value);
        return true;
    }

    /** A worker receives only this value and its own CPU. Retention chips and the host stay on the main thread. */
    record Work(PlcMachine cpu, long tick, Map<String, Double> inputs, CpuProfiles profiles, int budget,
                List<PlcMachine.Receipt> receipts, Map<String, Double> forces)
            implements io.github.muxue1230.mi.plc.runtime.ScanBatch.Operation<PlcMachine.Scan> {
        @Override public PlcMachine.Scan run(java.util.function.BooleanSupplier cancelled) {
            cpu.bios().cpu().cancellation(cancelled);
            try {
                cpu.forces(forces);
                return cpu.scan(tick, inputs, profiles, budget, receipts);
            } finally {
                cpu.bios().cpu().cancellation(ScanCancellation.NONE);
            }
        }
    }

    Work prepare(long tick, Map<String, Double> inputs, CpuProfiles profiles, int budget,
                 List<PlcMachine.Receipt> receipts) {
        var next = machine.detached(spare, profiles);
        spare = null;
        return new Work(next, tick, inputs.isEmpty() ? Map.of() : Map.copyOf(inputs), profiles, budget,
                receipts.isEmpty() ? List.of() : List.copyOf(receipts), forces.isEmpty() ? Map.of() : Map.copyOf(forces));
    }

    /** The host accepts the scan and checks bindings before taking ownership of the FIFO. */
    List<Bios.Event> takeEvents() {
        var bios = machine.bios();
        if (!bios.hasEvents()) return List.of();
        var events = bios.drainEvents();
        return last != null && last.success() ? events : List.of();
    }

    // Host-only. Restoring guest scan numbers must not skip a fresh JVM's warm-up.
    // The first estimate comes from image size, so only group measured scans.
    String warmingImage() {
        return workerScans > 0 && workerScans < STARTUP_SCANS ? identity() : null;
    }

    /** The first estimate comes from the image size. Never treat it as measured work. */
    boolean measured() { return workerScans > 0 && last != null && last.success(); }

    int estimate(int budget) {
        // Cold estimate uses the executable text. Subsequent estimates use measured logical time.
        // The short scan that selects a new clock says nothing about its
        // first full workload. Reserve worker capacity for the new budget.
        if (measured() && last.budget() != budget) return budget;
        int ticks = last == null ? machine.layout().programBytes() : lastUsed();
        return Math.min(budget, Math.max(1, ticks));
    }

    void accept(Work work, PlcMachine.Scan result) {
        if (work.cpu == machine || !work.cpu.identity().equals(machine.identity())) {
            throw new IllegalStateException("Unexpected PLC scan result");
        }
        work.cpu.bios().cpu().bus().bridge().mergeScanout(machine.bios().cpu().bus().bridge());
        spare = machine;
        machine = work.cpu;
        last = result;
        if (workerScans < STARTUP_SCANS) workerScans++;
    }

    PlcMachine.Scan scan(long tick, Map<String, Double> inputs, CpuProfiles profiles, int budget,
                         List<PlcMachine.Receipt> replies) {
        machine.forces(forces);
        last = machine.scan(tick, inputs, profiles, budget, replies);
        takeEvents();
        return last;
    }
}
