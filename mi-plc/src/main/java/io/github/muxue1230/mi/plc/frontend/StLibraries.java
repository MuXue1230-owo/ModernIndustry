package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram.LibraryResolver;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram.LibrarySource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Bounded, deterministic DFS over snapshots supplied by the game, CLI or editor. No file lookups here. */
final class StLibraries {
    private static final int MAX_MODULES = 64, MAX_DEPTH = 16, MAX_REFERENCES = 256;
    private static final int MAX_CHARS = 8 * ProgramText.MAX_LENGTH;
    private final LibraryResolver resolver;
    private final Map<String, LibrarySource> snapshots = new LinkedHashMap<>();
    private final Set<LibrarySource> visited = new LinkedHashSet<>();
    private final Map<LibrarySource, String> active = new LinkedHashMap<>();
    private int chars, references;
    final List<SourceUnit> units = new ArrayList<>();
    final List<String> missing = new ArrayList<>();
    final Map<String, SourceInfo.Span> missingLocations = new java.util.IdentityHashMap<>();
    final List<PlcDiagnostic> diagnostics = new ArrayList<>();

    StLibraries(LibraryResolver resolver) { this.resolver = resolver; }

    void load(String source) { visit("", source); }

    private void visit(String from, String source) {
        var lines = new ArrayList<Integer>();
        var uses = ProgramText.parse(source, lines).uses();
        for (int i = 0; i < uses.size() && diagnostics.isEmpty(); i++) {
            String name = uses.get(i);
            int line = lines.get(i);
            if (++references > MAX_REFERENCES) {
                error(from, line, "mi.error.st_import_limit", name);
                return;
            }
            if (!snapshots.containsKey(name)) snapshots.put(name, resolver.resolve(name));
            LibrarySource lib = snapshots.get(name);
            if (lib == null || lib.source() == null || lib.source().isBlank()) {
                missing.add(name);
                missingLocations.put(name, new SourceInfo.Span(from, line, 1, 6));
                continue;
            }
            if (active.containsKey(lib)) {
                error(from, line, "mi.error.st_import_cycle", String.join(" -> ", active.values()) + " -> " + name);
                return;
            }
            // A single library ROM can be referenced by the slot, its package name and several exports.
            if (!visited.add(lib)) continue;
            if (visited.size() > MAX_MODULES || active.size() >= MAX_DEPTH || lib.source().length() > MAX_CHARS - chars) {
                error(from, line, "mi.error.st_import_limit", name);
                return;
            }
            chars += lib.source().length();
            active.put(lib, name);
            visit(name, lib.source());
            active.remove(lib);
            units.add(new SourceUnit(name, lib.source(), lib.externalRom()));
        }
    }

    private void error(String source, int line, String code, String arg) {
        diagnostics.add(new PlcDiagnostic(source, line, 1, 6, code, List.of(arg)));
    }
}
