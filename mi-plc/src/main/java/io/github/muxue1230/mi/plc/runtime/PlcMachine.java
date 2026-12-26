package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.cpu.Processor.Request;
import io.github.muxue1230.mi.plc.image.*;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.ir.MiIr.Command;
import io.github.muxue1230.mi.plc.ir.MiIr.Slot;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.profile.CpuProfile;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;

import java.util.*;

import static io.github.muxue1230.mi.plc.cpu.Processor.Status.*;

/** A chassis owns a single processor. No world callbacks, source parser or language VM in a scan. */
public final class PlcMachine {
    public record Call(Request request, String command, String instance, Map<String, String> strings,
                       Map<String, Double> numbers) {}
    public record Receipt(Request request, boolean success, int value, Map<String, Double> results) {
        public Receipt {
            Objects.requireNonNull(request);
            results = Map.copyOf(results);
        }
    }
    public record Scan(long number, long profileVersion, long cycles, int budget, int stackPeak, double watts,
                       Map<String, Double> outputs, List<String> reads, Set<String> missing,
                       List<Call> requests, CpuFault fault) {
        public boolean success() { return fault == null; }
    }

    private final Bios bios;
    final Processor cpu;
    final MemoryBus bus;
    final ProgramLayout layout;
    private final ScanIo io;
    private TaskScheduler background;
    private final boolean central;
    private final Map<Integer, Command> commands = new HashMap<>();
    private final List<Call> calls = new ArrayList<>();
    private final String identity;
    private CpuFault fault;
    private CpuProfile priced;
    private SegmentPlan plan;
    private int maxFee = 8;
    private int stackPeak;
    private FaultTrace trace;

    public PlcMachine(Bios bios, CpuProfiles profiles, boolean central) {
        this(bios, central, Binary.digest(Mirm.write(bios.cpu().boot().firmware())));
        price(profiles.profile(cpu.boot().hardware().cpu()));
    }

    private PlcMachine(Bios bios, boolean central, String identity) {
        this.bios = Objects.requireNonNull(bios);
        this.central = central;
        cpu = bios.cpu();
        bus = cpu.bus();
        layout = bios.layout();
        if (layout.contract().target().equals("bios")) throw new IllegalArgumentException("TARGET_MISMATCH bios");
        io = new ScanIo(bus, cpu.boot().metadata());
        background = new TaskScheduler(this);
        for (var command : layout.commands()) commands.put(command.address(), command);
        this.identity = identity;
    }

    public void traceFaults() {
        if (trace == null) trace = new FaultTrace(bios);
    }

    /** Address for source lookup. The processor fault always retains its real PC. */
    public int faultSourcePc() {
        if (fault == null) throw new IllegalStateException("No fault");
        return trace == null ? fault.pc() : trace.locate(fault.pc());
    }

    private void price(CpuProfile profile) {
        if (priced == profile) return;
        var next = SegmentPlan.compile(cpu.boot().firmware(), layout, profile, maxFee);
        next.requireFits(profile.budget(central));
        priced = profile;
        plan = next;
    }

    public void commandCosts(Map<Integer, Integer> costs) {
        int maximum = costs.values().stream().mapToInt(Integer::intValue).max().orElse(8);
        if (maximum != maxFee) {
            var next = SegmentPlan.compile(cpu.boot().firmware(), layout, priced, maximum);
            next.requireFits(priced.budget(central));
            cpu.commandCosts(costs);
            plan = next;
            maxFee = maximum;
        } else cpu.commandCosts(costs);
    }

    /**
     * Detach an execution copy from the committed boundary. The caller may recycle a previously
     * detached instance only after its worker exits. Copying never touches the live world's objects.
     */
    public PlcMachine detached(PlcMachine spare, CpuProfiles profiles) {
        if (fault != null || spare == this) throw new IllegalStateException("No boundary to copy");
        // The first worker inherits the validated identity and plan below, just like a recycled one.
        var dst = spare == null ? new PlcMachine(bios.sibling(), central, identity) : spare;
        if (central != dst.central || !identity.equals(dst.identity)) throw new IllegalArgumentException("Mismatched image");
        if (trace != null) dst.traceFaults();
        dst.bios.copyBoundaryFrom(bios);
        dst.background.copyFrom(background);
        dst.calls.clear();
        dst.io.clearPins();
        dst.io.copySamples(io);
        dst.stackPeak = stackPeak;
        dst.fault = null;
        dst.maxFee = maxFee;
        dst.priced = priced;
        dst.plan = plan;
        var profile = profiles.profile(cpu.boot().hardware().cpu());
        dst.price(profile);
        dst.cpu.prepareScan(profile, profiles.version());
        return dst;
    }

    public int snapshotLimit() { return MachineSnapshot.limit(bus.layout()); }

    public int cycleBudget(int nominal) { return bus.bridge().budget(nominal, layout.scanTicks()); }

    public byte[] save() {
        if (fault != null) throw new IllegalStateException("Faulted scan is not a committed boundary");
        return MachineSnapshot.write(this, background, central);
    }

    /** A bad save, including a bad record at the tail, leaves this machine unchanged. */
    public void restore(byte[] bytes) {
        if (fault != null) throw new IllegalStateException("POST required");
        var before = bios.save();
        var next = new TaskScheduler(this);
        try {
            stackPeak = MachineSnapshot.read(this, next, central, bytes);
            background = next;
        } catch (RuntimeException ex) {
            bios.restore(before);
            throw new IllegalArgumentException("Rejected machine state", ex);
        }
    }

    public Bios bios() { return bios; }
    public ProgramLayout layout() { return layout; }
    public String identity() { return identity; }
    public SegmentPlan segments() { return plan; }
    public CpuFault fault() { return fault; }
    public int activeTasks() { return background.active(); }
    public int stackPeak() { return stackPeak; }
    public int ramUsed() {
        int declared = cpu.boot().firmware().sections().stream().filter(s -> s.type().ram()).mapToInt(Section::size).sum();
        return declared + stackPeak + background.savedBytes();
    }

    boolean inputOnline(int slot) { return io.online(slot); }
    public Map<String, Double> safeOutputs() { return io.safe(); }

    public double inspect(Slot s) {
        int value = bus.inspect(s.offset(), s.bytes());
        if (s.unsigned()) return Integer.toUnsignedLong(value);
        if (s.type() == Scalar.Type.INT && s.bytes() < 4)
            return s.bytes() == 1 ? (byte) value : (short) value;
        return ScanIo.number(s.type(), value);
    }

    private static int encode(Slot s, double value) {
        if (s.unsigned() || s.bytes() < 4 && s.type() == Scalar.Type.INT) {
            long span = 1L << (s.bytes() * 8);
            long min = s.unsigned() ? 0 : -(span / 2);
            if (!Double.isFinite(value) || value != Math.rint(value) || value < min || value >= min + span)
                throw new IllegalArgumentException("Value does not fit the declared integer");
            return (int) (long) value;
        }
        return ScanIo.encode(s.type(), value);
    }

    /** Debugger access is restricted to named variables and declared array elements. */
    Slot variable(String name) {
        var result = layout.symbols().get(name);
        if (result != null || !name.endsWith("]")) return result;
        int start = name.lastIndexOf('[');
        if (start < 1) return null;
        var array = layout.arrays().get(name.substring(0, start));
        if (array == null) return null;
        try {
            return array.element(Integer.parseInt(name.substring(start + 1, name.length() - 1)));
        } catch (NumberFormatException | IndexOutOfBoundsException ignored) {
            return null;
        }
    }

    /** Read the exact live contents of a named ST string, including embedded zeroes. */
    public String inspectText(String name) {
        var a = layout.arrays().get(MiIr.TEXT_PREFIX + name);
        if (a == null || a.first().type() != Scalar.Type.INT || a.first().bytes() != 4
                || a.lower() != 0 || a.count() < 2 || a.count() > 256) {
            throw new IllegalArgumentException("Unknown STRING " + name);
        }
        int n = bus.inspect(a.first().offset(), 4);
        if (n < 0 || n >= a.count()) throw new IllegalArgumentException("Corrupt STRING length " + name);
        var value = new StringBuilder(n);
        for (int i = 1; i <= n; i++) {
            int ch = bus.inspect(a.element(i).offset(), 4);
            if (!Character.isValidCodePoint(ch) || ch >= 0xd800 && ch <= 0xdfff)
                throw new IllegalArgumentException("Corrupt STRING code point " + name);
            value.appendCodePoint(ch);
        }
        return value.toString();
    }

    /** Bounded preview for the chassis. Never let corrupt guest data break the UI. */
    public Map<String, String> textPreview(int limit) {
        var result = new LinkedHashMap<String, String>();
        for (String key : layout.arrays().keySet()) {
            if (result.size() >= limit) break;
            if (!key.startsWith(MiIr.TEXT_PREFIX)) continue;
            String name = key.substring(MiIr.TEXT_PREFIX.length());
            try {
                result.put(name, inspectText(name));
            } catch (IllegalArgumentException damaged) {
                result.put(name, "�");
            }
        }
        return result;
    }

    public boolean preset(String name, double value) {
        var slot = variable(name);
        if (slot == null) return false;
        supply(slot, value);
        return true;
    }

    public double inspect(String name) {
        var slot = variable(name);
        if (slot == null) throw new IllegalArgumentException("Unknown symbol " + name);
        return inspect(slot);
    }

    /** Host sets the complete list before a scan. The list is separate from machine checkpoints. */
    public void forces(Map<String, Double> values) {
        io.clearPins();
        if (values.isEmpty()) return;
        for (var entry : values.entrySet()) {
            var slot = variable(entry.getKey());
            if (slot != null) io.pin(slot.offset(), slot.bytes(), encode(slot, entry.getValue()));
        }
    }

    public double symbol(String name) {
        var slot = layout.symbols().get(name);
        if (slot == null) throw new IllegalArgumentException("Unknown symbol " + name);
        return inspect(slot);
    }

    void supply(Slot s, double value) { bus.supply(s.offset(), s.bytes(), encode(s, value)); }
    void peak() { stackPeak = Math.max(stackPeak, cpu.stackUsed()); }

    public Scan scan(long tick, Map<String, Double> inputs, CpuProfiles profiles) {
        return scan(tick, inputs, profiles, 0, List.of());
    }

    /** Zero selects the SKU budget. A host may apply a thermal limit or run a measured offline test. */
    public Scan scan(long tick, Map<String, Double> inputs, CpuProfiles profiles, int limit, List<Receipt> receipts) {
        if (fault != null) throw new IllegalStateException("Reset required");
        if (limit < 0) throw new IllegalArgumentException("Negative budget");
        var profile = profiles.profile(cpu.boot().hardware().cpu());
        price(profile);
        int clock = bus.bridge().clock();
        int nominal = cycleBudget(profile.budget(central));
        int budget = limit > 0 ? limit : nominal;
        if (trace != null) trace.clear();
        long start = cpu.ticks();
        calls.clear();
        io.begin(inputs);
        bios.beginScan(cpu.scan() + 1, tick, layout.scanTicks() * 50, profiles);
        if (cpu.status() == HALTED) cpu.restartScan();
        if (accept(receipts)) {
            cpu.run(budget);
            peak();
            collect();
        }
        if (cpu.fault() == null && !layout.tasks().isEmpty()) {
            background.run(start + budget, receipts);
        }
        fault = cpu.fault();
        Map<String, Double> outputs = null;
        if (fault == null) {
            try {
                outputs = io.finish();
            } catch (IllegalArgumentException ex) {
                fault = new CpuFault(CpuFault.Code.FAULT_CONVERSION, cpu.pc(), -1, 0);
            }
        }
        if (fault != null) {
            outputs = io.reset();
            calls.clear();
        }
        long used = cpu.ticks() - start;
        return new Scan(cpu.scan(), profiles.version(), used, budget, stackPeak, profile.watts(used, clock == 0 ? budget : nominal, clock),
                outputs, io.reads(), io.missing(), calls.isEmpty() ? List.of() : List.copyOf(calls), fault);
    }

    boolean accept(List<Receipt> receipts) {
        Request waiting = cpu.request();
        if (waiting == null) return true;
        for (var receipt : receipts) {
            if (!waiting.equals(receipt.request())) continue;
            var spec = commands.get(waiting.instance());
            if (spec != null) {
                for (var e : spec.outputs().entrySet()) { // validate the entire reply before committing it
                    double n = replyValue(receipt, e.getKey());
                    ScanIo.encode(e.getValue().type(), n);
                }
            }
            if (!cpu.complete(waiting, receipt.success(), receipt.value())) return false;
            if (spec != null) spec.outputs().forEach((key, slot) -> supply(slot, replyValue(receipt, key)));
            return true;
        }
        return false;
    }

    private static double replyValue(Receipt receipt, String key) {
        return switch (key) {
            case "BUSY" -> 0;
            case "ERR" -> receipt.success() ? 0 : 1;
            case "OK" -> receipt.results().getOrDefault(key, receipt.success() ? 1d : 0d);
            default -> receipt.results().getOrDefault(key, 0d);
        };
    }

    /** Match saved replies against the periodic CPU and every suspended background task. */
    public Set<Request> waiting() {
        var pending = new LinkedHashSet<Request>();
        if (cpu.request() != null) pending.add(cpu.request());
        background.waiting(pending);
        return Collections.unmodifiableSet(pending);
    }

    void collect() {
        var r = cpu.request();
        if (r == null || r.scan() != cpu.scan()) return;
        var spec = commands.get(r.instance());
        if (spec != null && spec.outputs().containsKey("BUSY")) supply(spec.outputs().get("BUSY"), 1);
        calls.add(describe(r));
    }

    public Call describe(Request r) {
        var spec = commands.get(r.instance());
        if (spec != null && spec.id() == r.command()) {
            var args = new LinkedHashMap<String, Double>();
            spec.inputs().forEach((key, slot) -> args.put(key, inspect(slot)));
            return new Call(r, spec.name(), spec.instance(), spec.strings(), Collections.unmodifiableMap(args));
        } else {
            String name = cpu.boot().metadata().mailboxes().stream().filter(m -> m.id() == r.command())
                    .findFirst().orElseThrow().name();
            return new Call(r, name, "@" + r.instance(), Map.of(),
                    Map.of("ARG0", (double) r.arg0(), "ARG1", (double) r.arg1()));
        }
    }
}
