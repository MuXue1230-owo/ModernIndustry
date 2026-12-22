package io.github.muxue1230.mi.plc.ir;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.frontend.LegacyNumbers;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceInfo;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Declaration;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar.Type;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static io.github.muxue1230.mi.plc.frontend.ParsedProgram.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;

/** Declaration pass, deterministic data layout and shared diagnostics for the two backends. */
public final class IrCompiler {
    public static final class Failure extends IllegalArgumentException {
        private final List<PlcDiagnostic> diagnostics;

        Failure(List<PlcDiagnostic> diagnostics) {
            super(diagnostics.toString());
            this.diagnostics = List.copyOf(diagnostics);
        }

        public List<PlcDiagnostic> diagnostics() { return diagnostics; }
    }

    public static MiIr compile(String source) {
        return compile(ParsedProgram.compile(source), IoCatalog.offline(), ProgramText.parse(source).resolveParams(Map.of()));
    }

    public static MiIr basic(String source, int ticks, IoCatalog catalog) {
        return compile(ParsedProgram.basic(source, ticks), catalog, Map.of());
    }

    public static MiIr compile(ParsedProgram program, IoCatalog catalog, Map<String, Double> parameters) {
        if (!program.unresolvedUses().isEmpty()) {
            String name = program.unresolvedUses().getFirst();
            throw error(program.sourceInfo().at(name), "missing_library", name);
        }
        if (!program.diagnostics().isEmpty()) throw new Failure(program.diagnostics());
        return new IrCompiler(program, catalog).lower(parameters);
    }

    static Failure error(Span at, String key, Object... args) {
        return new Failure(List.of(at.diagnostic("mi.error.ir." + key, args)));
    }

    static String upper(String text) { return text.toUpperCase(Locale.ROOT); }

    static Type type(Declaration declaration) {
        try {
            return Type.valueOf(upper(declaration.type()));
        } catch (IllegalArgumentException bad) {
            throw error(declaration.span(), "type", declaration.name(), declaration.type());
        }
    }

    static int aligned(int bytes) { return (bytes + 3) & ~3; }

    final ParsedProgram p;
    final SourceInfo source;
    final Map<String, Slot> symbols = new LinkedHashMap<>();
    final Map<String, Array> arrays = new LinkedHashMap<>();
    final Map<String, Array> texts = new LinkedHashMap<>();
    final Map<String, Literal> constants = new LinkedHashMap<>();
    final Map<String, Map<String, Declaration>> definitions = new LinkedHashMap<>();
    final Map<String, BlockLayout> builtins = new LinkedHashMap<>();
    final Map<String, Slot> bases = new LinkedHashMap<>();
    final Map<String, String> instances = new LinkedHashMap<>();
    final Map<String, Task> tasks = new LinkedHashMap<>();
    final Set<String> readOnly = new LinkedHashSet<>();
    final Map<String, CommandBuilder> commands = new LinkedHashMap<>();
    final Map<String, Integer> mailboxIds = new LinkedHashMap<>();
    final List<PlcDiagnostic> warnings = new ArrayList<>();
    private final List<Initial> initial = new ArrayList<>();
    private final Map<String, Metadata.Io> inputs = new LinkedHashMap<>(), outputs = new LinkedHashMap<>();
    private final List<Metadata.Field> fields = new ArrayList<>();
    private final IoCatalog catalog;
    private final Set<String> retained = new LinkedHashSet<>();
    private final Set<String> loopIndices = new LinkedHashSet<>();
    private int ram, nvram;

    static final class CommandBuilder {
        final String instance;
        final Map<String, String> strings = new LinkedHashMap<>();
        final Map<String, Slot> inputs = new LinkedHashMap<>(), outputs = new LinkedHashMap<>();
        String name;
        int id;
        CommandBuilder(String instance) { this.instance = instance; }
        Command finish(int address) {
            return new Command(instance, name, id, address, strings, inputs, outputs);
        }
    }

    private IrCompiler(ParsedProgram program, IoCatalog catalog) {
        p = program;
        source = program.sourceInfo();
        this.catalog = catalog;
    }

    Literal literal(double value, Type type, Span at) {
        var parsed = LegacyNumbers.convert(value, type);
        if (!parsed.accepted()) throw error(at, "literal", value, type, parsed.issue());
        if (parsed.issue() == LegacyNumbers.Issue.PRECISION_LOSS) {
            warnings.add(at.diagnostic("mi.warning.ir.precision", value, (double) parsed.value().asReal()));
        }
        return new Literal(parsed.value());
    }

    private MiIr lower(Map<String, Double> parameters) {
        parameters.forEach((name, value) -> constants.put(name, literal(value, REAL, Span.UNKNOWN)));
        declarations();
        List<Routine> routines = new ArrayList<>();
        routines.add(new Lowering(this).main());
        for (var e : p.functions().entrySet()) routines.add(new Lowering(this).function(e.getKey(), e.getValue()));
        for (var e : instances.entrySet()) {
            routines.add(new Lowering(this).instance(e.getKey(), p.functionBlocks().get(e.getValue())));
        }
        for (var task : p.tasks()) routines.add(new Lowering(this).task(task));
        List<Metadata.Io> io = new ArrayList<>(inputs.values());
        io.addAll(outputs.values());
        List<Metadata.Mailbox> boxes = new ArrayList<>();
        mailboxIds.forEach((name, id) -> boxes.add(new Metadata.Mailbox(name, id)));
        List<Command> calls = new ArrayList<>();
        for (var c : commands.values()) {
            if (c.name == null) throw error(Span.UNKNOWN, "command", c.instance);
            calls.add(c.finish(bases.get(c.instance).offset()));
        }
        // Reserve a non-identifier prefix for the debugger. Older layouts remain byte-for-byte readable.
        texts.forEach((name, array) -> arrays.put(MiIr.TEXT_PREFIX + name, array));
        return new MiIr(p.scanTicks(), routines, List.copyOf(tasks.values()), calls, symbols, arrays, initial,
                aligned(ram), aligned(nvram), new Metadata(io, boxes, fields, List.of()), warnings);
    }

    private void declarations() {
        for (var decl : source.declarations()) {
            String name = decl.owner().isEmpty() ? decl.name() : upper(decl.name());
            var group = definitions.computeIfAbsent(decl.owner(), key -> new LinkedHashMap<>());
            if (group.putIfAbsent(name, decl) != null) throw error(decl.span(), "duplicate", name);
            if (decl.retain()) {
                if (!decl.owner().isEmpty()) throw error(decl.span(), "retain_instance", name);
                retained.add(name);
            }
            if (!decl.owner().isEmpty() && decl.bounds() != null) throw error(decl.span(), "local_array", name);
        }
        instances.putAll(p.fbInstances());
        for (var n : p.networks()) collect(n.stmt());
        for (var s : p.steps()) s.actions().forEach(this::collect);
        for (var t : p.tasks()) t.body().forEach(this::collect);
        for (var d : definitions.getOrDefault("", Map.of()).values()) {
            String name = d.name(), declared = upper(d.type());
            if (constants.containsKey(name)) throw error(d.span(), "duplicate", name);
            if (instances.containsKey(name)) {
                if (!declared.equals(instances.get(name))) throw error(d.span(), "duplicate", name);
            } else if (FB_TYPES.containsKey(declared)) {
                recordBuiltin(name, declared, d.span());
            } else {
                if (builtins.containsKey(name)) throw error(d.span(), "duplicate", name);
                if (d.text() != null) {
                    var slot = allocate(name, INT, d.text().bytes(), textLayout(d), d.span());
                    text(name, d, slot);
                } else if (d.bounds() != null) array(name, type(d), d.bounds(), d.span());
                else global(name, type(d), d.initial(), d.span());
            }
        }
        p.arrays().forEach((name, bounds) -> {
            if (texts.containsKey(name)) throw error(definitions.get("").get(name).span(), "string_index", name);
            if (!arrays.containsKey(name)) array(name, REAL, bounds, Span.UNKNOWN);
        });
        instances.forEach(this::userInstance);
        builtins.forEach(this::builtin);
        for (Step s : p.steps()) {
            status(s.name() + ".X", BOOL, s.initial() ? 1 : 0, source.at(s));
            status(s.name() + ".T", REAL, 0, source.at(s));
        }
        for (TaskDef t : p.tasks()) {
            String name = t.name();
            Span at = source.at(t);
            tasks.put(upper(name), new Task(name, "task:" + name, t.continuous(), t.timeoutScans(),
                    t.trigger() == null ? null : status(name + ".$TRIGGER", BOOL, 0, at),
                    status(name + ".$CONTROL", INT, 0, at), status(name + ".BUSY", BOOL, 0, at),
                    status(name + ".DONE", BOOL, 0, at), status(name + ".SCANS", COUNTER, 0, at),
                    status(name + ".FAULT", BOOL, 0, at)));
        }
        for (String name : p.written()) {
            if (symbols.containsKey(name) || arrays.containsKey(name) || texts.containsKey(name) || bases.containsKey(name)
                    || tasks.containsKey(upper(name)) || constants.containsKey(name)) continue;
            global(name, loopIndices.contains(name) ? INDEX : REAL, 0, Span.UNKNOWN);
        }
    }

    private void collect(Stmt stmt) {
        switch (stmt) {
            case FbCall f -> recordBuiltin(f.instance(), f.type(), source.at(f));
            case UserFbCall u -> {
                String prev = instances.putIfAbsent(u.instance(), u.fbType());
                if (prev != null && !prev.equals(u.fbType())) throw error(source.at(u), "duplicate", u.instance());
            }
            case For f -> {
                loopIndices.add(f.variable().name());
                f.body().forEach(this::collect);
            }
            case While w -> w.body().forEach(this::collect);
            case Repeat r -> r.body().forEach(this::collect);
            case If branch -> {
                branch.bodies().forEach(body -> body.forEach(this::collect));
                branch.otherwise().forEach(this::collect);
            }
            case Case c -> {
                c.arms().forEach(arm -> arm.body().forEach(this::collect));
                c.otherwise().forEach(this::collect);
            }
            case Rung r -> r.outputs().forEach(out -> {
                if (out.fb() != null) collect(out.fb());
                if (out.userFb() != null) collect(out.userFb());
            });
            default -> { }
        }
    }

    private void recordBuiltin(String name, String type, Span at) {
        BlockLayout layout = BlockLayout.valueOf(type);
        var prev = builtins.putIfAbsent(name, layout);
        if (prev != null && prev != layout || instances.containsKey(name)) throw error(at, "duplicate", name);
    }

    private Slot allocate(String name, Type type, int bytes, String layout, Span at) {
        int alignment = type.bytes() - 1;
        if (retained.contains(name)) {
            int start = (nvram + alignment) & ~alignment;
            if (bytes > Region.NVRAM.size() - start) throw error(at, "retain_capacity", name, bytes);
            nvram = start + bytes;
            fields.add(new Metadata.Field(name, layout, start, bytes, 1, layout.equals("REAL")));
            return new Slot(Space.RETAIN, Region.NVRAM.base + start, type, type.bytes());
        }
        int start = (ram + alignment) & ~alignment;
        // Keep each allocation contiguous. The low bank reserves space at its top for stack frames.
        if (start + bytes > Region.LOW_RAM.size() - 2048) start = Math.max(start, Region.LOW_RAM.size());
        if (start + bytes > Region.LOW_RAM.size() + Region.EXT_RAM.size()) throw error(at, "ram_capacity", name, bytes);
        ram = start + bytes;
        int base = start < Region.LOW_RAM.size() ? Region.LOW_RAM.base : Region.EXT_RAM.base - Region.LOW_RAM.size();
        return new Slot(Space.RAM, base + start, type, type.bytes());
    }

    Slot scratch(String id, int bytes, Span at) {
        Slot slot = allocate(id, INT, bytes, "INTERNAL", at);
        bases.put(id, slot);
        return slot;
    }

    private void define(String key, Slot slot, Span at) {
        if (symbols.putIfAbsent(key, slot) != null || arrays.containsKey(key)) throw error(at, "duplicate", key);
    }

    private void init(Slot slot, double value, Span at) {
        int bits = literal(value, slot.type(), at).bits();
        if (bits != 0) initial.add(new Initial(slot, bits));
    }

    Slot global(String name, Type type, double value, Span at) {
        Slot slot = allocate(name, type, type.bytes(), type.name(), at);
        define(name, slot, at);
        init(slot, value, at);
        return slot;
    }

    private Slot status(String name, Type type, double value, Span at) {
        readOnly.add(name);
        return global(name, type, value, at);
    }

    private void array(String name, Type type, ArrayDecl bounds, Span at) {
        if (symbols.containsKey(name) || bases.containsKey(name)) throw error(at, "duplicate", name);
        var first = allocate(name, type, type.bytes() * bounds.size(),
                "ARRAY[" + bounds.lo() + ".." + bounds.hi() + "] OF " + type, at);
        arrays.put(name, new Array(first, bounds.lo(), bounds.size()));
    }

    private static String textLayout(Declaration d) { return "STRING[" + d.text().capacity() + "]"; }

    private void text(String name, Declaration d, Slot base) {
        texts.put(name, new Array(base, 0, 1 + d.text().capacity()));
        int[] initial = d.text().initial().codePoints().toArray();
        init(base, initial.length, d.span());
        for (int i = 0; i < initial.length; i++) init(base.plus(4 + i * 4), initial[i], d.span());
    }

    private void userInstance(String name, String key) {
        var def = p.functionBlocks().get(key);
        if (def == null) throw error(Span.UNKNOWN, "instance", name, key);
        var members = definitions.getOrDefault(key, Map.of());
        StringBuilder layout = new StringBuilder("FB:").append(key);
        int bytes = 0;
        for (var e : members.entrySet()) {
            var d = e.getValue();
            layout.append('/').append(e.getKey()).append(':').append(d.text() == null ? type(d).name() : textLayout(d));
            bytes += d.text() == null ? 4 : d.text().bytes();
        }
        var base = allocate(name, INT, Math.max(4, bytes), layout.toString(), Span.UNKNOWN);
        bases.put(name, base);
        int offset = 0;
        for (var e : members.entrySet()) {
            var d = e.getValue();
            String field = name + "." + e.getKey();
            if (d.text() != null) {
                text(field, d, base.plus(offset));
                offset += d.text().bytes();
            } else {
                var slot = new Slot(base.space(), base.offset() + offset, type(d), 4);
                define(field, slot, d.span());
                init(slot, d.initial(), d.span());
                offset += 4;
            }
            readOnly.add(field);
        }
    }

    private void builtin(String name, BlockLayout layout) {
        if (layout == BlockLayout.CALL) {
            if (retained.contains(name)) throw error(Span.UNKNOWN, "retain_request", name);
            commands.put(name, new CommandBuilder(name));
        }
        var base = allocate(name, INT, layout.bytes, "HW:" + layout.name(), Span.UNKNOWN);
        bases.put(name, base);
        for (var pin : layout.pins) {
            String field = name + "." + pin.name();
            Slot slot = pin.slot(base);
            define(field, slot, Span.UNKNOWN);
            readOnly.add(field);
            if (pin.name().equals(layout.primary)) {
                define(name, slot, Span.UNKNOWN);
                readOnly.add(name);
            }
        }
    }

    Slot commandResult(String name, String field, Span at) {
        var c = commands.get(name);
        return c.outputs.computeIfAbsent(field, key -> status(name + "." + field, switch (field) {
            case "BUSY", "ERR", "FOUND", "OK" -> BOOL;
            case "ID", "ITEM", "FLUID", "RECIPE" -> ID;
            case "ORDER", "HANDLE" -> ORDER_HANDLE;
            case "INDEX" -> INDEX;
            case "COUNT" -> COUNTER;
            default -> REAL;
        }, 0, at));
    }

    Slot io(String name, String field, boolean write, Span at) {
        String key = IoCatalog.key(name, field);
        var table = write ? outputs : inputs;
        var entry = table.get(key);
        if (entry == null) {
            var point = catalog.resolve(name, field);
            if (point == null) throw error(at, "unknown_io", key);
            if (write && !point.write()) throw error(at, "read_only", key);
            if (!write && !point.read()) throw error(at, "write_only", key);
            if (table.size() >= 512) throw error(at, "io_capacity", key);
            entry = point.map(key, write, table.size());
            table.put(key, entry);
        }
        return new Slot(write ? Space.OUTPUT : Space.INPUT, entry.address(), entry.type(), 4);
    }

    void validateOutput(Slot slot, Literal literal, Span at) {
        if (slot.space() != Space.OUTPUT) return;
        for (var point : outputs.values()) {
            if (point.address() == slot.offset() && !point.accepts(literal.bits())) {
                throw error(at, "output_range", point.name(), literal.bits());
            }
        }
    }
}
