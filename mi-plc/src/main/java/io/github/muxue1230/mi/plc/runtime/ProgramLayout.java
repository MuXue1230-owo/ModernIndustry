package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.image.*;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar.Type;

import java.util.*;

import static io.github.muxue1230.mi.plc.image.ImageException.Code.*;

/**
 * Read-only runtime ABI. Only typed locations, entry points and interface contracts survive linking.
 * A plain assembly image needs no directory. Embedded directories are covered by the MIRM CRC.
 */
public record ProgramLayout(int scanTicks, int programBytes, Map<String, Slot> symbols,
                            Map<String, Array> arrays, List<Task> tasks, List<Command> commands,
                            Map<String, Integer> entries, List<Gate> gates, Map<String, String> libraries,
                            Contract contract) {
    public record Gate(int pc, Reason reason, Span at) {}

    /** Device types are checked after local binding, even for source-free ROMs. No labels or authority here. */
    public record Contract(String target, Map<String, String> bindings, String license) {
        public static final Contract EMPTY = new Contract("", Map.of(), "");

        public Contract {
            target = target.toLowerCase(Locale.ROOT);
            if (!(target.isEmpty() || target.equals("plc") || target.equals("central") || target.equals("basic")
                    || target.equals("bios"))) {
                throw invalid("Target " + target);
            }
            bindings = ordered(bindings);
            for (var entry : bindings.entrySet()) {
                if (entry.getKey().isBlank() || entry.getValue().isBlank()) throw invalid("Empty device type or alias");
            }
        }
    }

    public ProgramLayout withContract(Contract value) {
        return new ProgramLayout(scanTicks, programBytes, symbols, arrays, tasks, commands, entries, gates, libraries, value);
    }

    public ProgramLayout {
        Objects.requireNonNull(contract);
        if (scanTicks < 1 || scanTicks > 20 || programBytes <= 0) throw invalid("Scan period or code size");
        symbols = ordered(symbols);
        arrays = ordered(arrays);
        tasks = List.copyOf(tasks);
        commands = List.copyOf(commands);
        entries = ordered(entries);
        gates = List.copyOf(gates);
        libraries = ordered(libraries);
    }

    private static <T> Map<String, T> ordered(Map<String, T> values) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    static ImageException invalid(String detail) { return new ImageException(INVALID_FORMAT, "PLC layout " + detail); }

    public static ProgramLayout read(Loader.Boot boot) {
        var layout = read(boot.firmware(), boot.target().isa(), boot.metadata());
        if (layout.tasks.size() > boot.hardware().taskLimit()) {
            throw new ImageException(POST_06_RAM_INSUFFICIENT, "Background task count " + layout.tasks.size());
        }
        return layout;
    }

    public static ProgramLayout read(Firmware fw, Target.Isa isa, Metadata meta) {
        var text = fw.text(isa);
        if (text == null) throw new ImageException(POST_04_ARCH_MISMATCH, isa.toString());
        ProgramLayout selected = null;
        for (var section : fw.sections()) {
            if (!LayoutCodec.directory(section)) continue;
            var entry = LayoutCodec.decode(section.bytes());
            if (fw.text(entry.isa()) == null) throw invalid("ISA");
            if (isa == entry.isa()) {
                if (selected != null) throw invalid("Duplicate directory");
                selected = entry.layout();
            }
        }
        if (selected == null) return new ProgramLayout(4, text.size(), Map.of(), Map.of(), List.of(), List.of(),
                Map.of("scan", text.address()), List.of(), Map.of(), Contract.EMPTY);
        selected.validate(fw, text, meta);
        return selected;
    }

    public Firmware attach(Firmware fw, Target.Isa isa) {
        byte[] payload = LayoutCodec.encode(isa, this);
        int end = Region.USER_ROM.base;
        for (Section s : fw.sections()) {
            if (s.type().text() || s.type() == Section.Type.RODATA) end = Math.max(end, s.end());
        }
        int start = (end + 3) & ~3;
        if (start < Region.USER_ROM.end && !Region.USER_ROM.contains(start, payload.length)) start = Region.EXT_ROM.base;
        if (start == Region.USER_ROM.end) start = Region.EXT_ROM.base;
        var sections = new ArrayList<>(fw.sections());
        sections.add(Section.data(Section.Type.RODATA, start, payload));
        return Firmware.of(fw.flags(), fw.minRamBytes(), sections);
    }

    public static Firmware withoutDirectory(Firmware fw) {
        return Firmware.of(fw.flags(), fw.minRamBytes(), fw.sections().stream()
                .filter(s -> !LayoutCodec.directory(s)).toList());
    }

    private void validate(Firmware fw, Section text, Metadata meta) {
        if (programBytes > text.size() || !Objects.equals(entries.get("scan"), text.address())) throw invalid("Entry");
        var starts = new BitSet(programBytes);
        byte[] code = text.bytes();
        for (int pos = 0; pos < programBytes;) {
            starts.set(pos);
            pos += text.target().isa() == Target.Isa.RISC ? 4 : CiscInstruction.decode(text.target(), code, pos).length();
            if (pos > programBytes) throw invalid("Truncated instruction");
        }
        for (int pc : entries.values()) requireCode(starts, text, pc);
        int prev = -1;
        for (var g : gates) {
            requireCode(starts, text, g.pc);
            if (prev > g.pc || g.at.line() < 1 || g.at.column() < 1 || g.at.endColumn() < g.at.column()) {
                throw invalid("Checkpoint");
            }
            prev = g.pc;
        }
        var memory = new BitSet(Region.EXT_RAM.end);
        for (var s : fw.sections()) {
            if (s.type().ram() || s.type() == Section.Type.RETAIN_INIT) memory.set(s.address(), s.end());
        }
        symbols.values().forEach(s -> storage(memory, s, 1));
        arrays.forEach((name, array) -> {
            if (symbols.containsKey(name) || (long) array.lower() + array.count() > (long) Integer.MAX_VALUE + 1) {
                throw invalid("Array " + name);
            }
            storage(memory, array.first(), array.count());
        });
        var names = new HashSet<String>();
        for (var t : tasks) {
            if (!names.add(t.name()) || !entries.containsKey(t.routine()) || t.timeout() < 0) throw invalid(t.name());
            if (t.trigger() != null) status(t, ".$TRIGGER", t.trigger(), Type.BOOL);
            status(t, ".$CONTROL", t.control(), Type.INT);
            status(t, ".BUSY", t.busy(), Type.BOOL);
            status(t, ".DONE", t.done(), Type.BOOL);
            status(t, ".SCANS", t.scans(), Type.COUNTER);
            status(t, ".FAULT", t.fault(), Type.BOOL);
        }
        Set<Integer> instances = new HashSet<>();
        Set<Metadata.Mailbox> mailboxes = Set.copyOf(meta.mailboxes());
        for (var c : commands) {
            if (!instances.add(c.address()) || !names.add(c.instance())
                    || !mailboxes.contains(new Metadata.Mailbox(c.name(), c.id()))) throw invalid(c.name());
            storage(memory, new Slot(Space.RAM, c.address(), Type.INT, 4), 7);
            c.inputs().values().forEach(s -> storage(memory, s, 1));
            c.outputs().values().forEach(s -> storage(memory, s, 1));
        }
    }

    private static void requireCode(BitSet starts, Section text, int pc) {
        if (pc < text.address() || !starts.get(pc - text.address())) throw invalid("PC " + pc);
    }

    private void status(Task t, String field, Slot slot, Type type) {
        if (slot.type() != type || slot.space() != Space.RAM || !slot.equals(symbols.get(t.name() + field))) {
            throw invalid(t.name() + field);
        }
    }

    private static void storage(BitSet memory, Slot s, int count) {
        int n = s.offset();
        if (count <= 0 || count > Region.EXT_RAM.size() || n >= Region.EXT_RAM.end) throw invalid("Slot");
        int bytes = s.bytes() * count;
        boolean allowed = switch (s.space()) {
            case RAM -> Region.LOW_RAM.contains(n, bytes) || Region.EXT_RAM.contains(n, bytes);
            case RETAIN -> Region.NVRAM.contains(n, bytes);
            default -> false;
        };
        if (!allowed || memory.nextClearBit(n) < n + bytes) throw invalid("Slot " + n);
    }
}
