package io.github.muxue1230.mi.api.plc;

import org.jetbrains.annotations.ApiStatus;

import java.util.*;

/** Portable description of a mailbox service. The instruction fee is separate from the world's scan budget. */
@ApiStatus.Experimental
public record PlcCall(int cycles, Effect effect, Map<String, Argument> arguments, boolean variadic) {
    public enum Effect { READ, SET, TRANSACTION }
    public enum Type { NUMBER, TEXT, ITEM }
    public record Argument(Type type, boolean required) {
        public Argument { Objects.requireNonNull(type); }
    }

    /** Legacy extensions declare no shape. Treat them conservatively as non-idempotent. */
    public static final PlcCall LEGACY = new PlcCall(8, Effect.TRANSACTION, Map.of(), true);

    public PlcCall {
        Objects.requireNonNull(effect);
        if (cycles < 0) throw new IllegalArgumentException("Negative PLC fee");
        var normalized = new LinkedHashMap<String, Argument>();
        arguments.forEach((name, spec) -> {
            if (name.isBlank() || normalized.putIfAbsent(name.toUpperCase(Locale.ROOT), spec) != null) {
                throw new IllegalArgumentException("Invalid argument " + name);
            }
        });
        arguments = Map.copyOf(normalized);
    }

    public static PlcCall of(int cycles, Effect effect, Map<String, Type> required, Map<String, Type> optional) {
        var args = new LinkedHashMap<String, Argument>();
        required.forEach((name, type) -> args.put(name, new Argument(type, true)));
        optional.forEach((name, type) -> {
            if (args.putIfAbsent(name, new Argument(type, false)) != null) {
                throw new IllegalArgumentException("Repeated argument " + name);
            }
        });
        return new PlcCall(cycles, effect, args, false);
    }

    /** ITEM accepts a string registry name or a numeric handle. No world access occurs during validation. */
    public boolean accepts(Set<String> text, Set<String> numbers) {
        var provided = new HashSet<String>();
        for (String name : text) if (!accept(name, Type.TEXT, provided)) return false;
        for (String name : numbers) if (!accept(name, Type.NUMBER, provided)) return false;
        for (var entry : arguments.entrySet()) {
            if (entry.getValue().required && !provided.contains(entry.getKey())) return false;
        }
        return true;
    }

    private boolean accept(String raw, Type actual, Set<String> provided) {
        String name = raw.toUpperCase(Locale.ROOT);
        if (name.isBlank() || !provided.add(name)) return false;
        var spec = arguments.get(name);
        return spec == null ? variadic : spec.type == Type.ITEM || spec.type == actual;
    }
}
