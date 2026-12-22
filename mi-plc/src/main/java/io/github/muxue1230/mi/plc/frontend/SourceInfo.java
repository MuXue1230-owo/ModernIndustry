package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;

/** Source-only information. Equal record values at two locations are different syntax nodes. */
public final class SourceInfo {
    public enum Role { GLOBAL, INPUT, OUTPUT, LOCAL, RESULT }

    public record Span(String source, int line, int column, int endColumn) {
        public static final Span UNKNOWN = new Span("", 1, 1, 1);

        public PlcDiagnostic diagnostic(String code, Object... arguments) {
            return new PlcDiagnostic(source, line, column, endColumn, code,
                    Arrays.stream(arguments).map(String::valueOf).toList());
        }
    }

    /** Empty owner denotes program scope. Names and type spellings are kept for diagnostics. */
    public record Declaration(String owner, Role role, String name, String type, ParsedProgram.ArrayDecl bounds,
                              double initial, boolean retain, Span span, Text text) {
        public Declaration(String owner, Role role, String name, String type, ParsedProgram.ArrayDecl bounds,
                           double initial, boolean retain, Span span) {
            this(owner, role, name, type, bounds, initial, retain, span, null);
        }
    }

    /** One length word followed by at most capacity Unicode scalar values. */
    public record Text(int capacity, String initial) {
        public static final int DEFAULT = 32, MAX = 255;
        public int bytes() { return 4 * (capacity + 1); }
    }

    static final SourceInfo EMPTY = new SourceInfo(List.of(), new IdentityHashMap<>());
    private final List<Declaration> declarations;
    private final IdentityHashMap<Object, Span> locations;

    SourceInfo(List<Declaration> declarations, IdentityHashMap<Object, Span> locations) {
        this.declarations = List.copyOf(declarations);
        this.locations = new IdentityHashMap<>(locations);
    }

    public List<Declaration> declarations() { return declarations; }

    public Span at(Object node) { return locations.getOrDefault(node, Span.UNKNOWN); }
}
