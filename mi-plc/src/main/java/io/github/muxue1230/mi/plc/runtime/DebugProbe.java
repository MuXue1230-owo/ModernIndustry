package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.MiIr;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/** A read-only front panel shared by the room and the offline test bench. No arbitrary bus reads. */
public record DebugProbe(List<String> names) {
    public static final int MAX_NAMES = 4, MAX_INPUT = 160;
    private static final Pattern NAME = Pattern.compile(
            "(?:in:|out:)?[\\p{L}_][\\p{L}\\p{N}_]*(?:\\.[\\p{L}_][\\p{L}\\p{N}_]*|\\[-?\\d{1,10}])?");

    public DebugProbe {
        names = List.copyOf(names);
        if (names.size() > MAX_NAMES || new LinkedHashSet<>(names).size() != names.size()
                || String.join(",", names).length() > MAX_INPUT || names.stream().anyMatch(n -> !valid(n)))
            throw new IllegalArgumentException("Expected up to four distinct watch names");
    }

    public static boolean valid(String key) { return key.length() <= 64 && NAME.matcher(key).matches(); }

    public static DebugProbe parse(String input) {
        if (input.length() > MAX_INPUT) throw new IllegalArgumentException("Watch list too long");
        String trimmed = input.strip();
        return new DebugProbe(trimmed.isEmpty() ? List.of() : List.of(trimmed.split("[,，\\s]+", -1)));
    }

    public enum Kind { NUMBER, TEXT, ABSENT, OFFLINE, INVALID }

    public record Reading(Kind kind, String value) {
        public boolean present() { return kind == Kind.NUMBER || kind == Kind.TEXT; }
        public String preview() {
            if (kind != Kind.TEXT) return value;
            String s = value.replaceAll("[\\p{Cc}§]", "�");
            if (s.codePointCount(0, s.length()) > 48) s = s.substring(0, s.offsetByCodePoints(0, 47)) + "…";
            return "“" + s + "”";
        }
    }

    private static Reading number(double d) {
        String text = Math.rint(d) == d && Math.abs(d) <= 0x1.0p53
                ? Long.toString((long) d) : Float.toString((float) d);
        return new Reading(Kind.NUMBER, text);
    }

    /** Input and output names can overlap. Explicit directions always take precedence. */
    public static Reading read(PlcMachine plc, String name) {
        if (!valid(name)) throw new IllegalArgumentException("Invalid watch name");
        try {
            boolean in = name.startsWith("in:"), out = name.startsWith("out:");
            if (!in && !out) {
                var variable = plc.variable(name);
                if (variable != null) return number(plc.inspect(variable));
                if (plc.layout().arrays().containsKey(MiIr.TEXT_PREFIX + name))
                    return new Reading(Kind.TEXT, plc.inspectText(name));
            }
            String key = name.substring(in ? 3 : out ? 4 : 0);
            var cpu = plc.bios().cpu();
            Reading found = null;
            int dot = key.indexOf('.');
            String alias = dot < 0 ? key : IoCatalog.key(key.substring(0, dot), key.substring(dot + 1));
            var points = cpu.boot().metadata().io();
            boolean literal = !alias.equals(key) && points.stream().anyMatch(p ->
                    !(in && p.output() || out && !p.output()) && p.name().equals(key));
            for (var point : points) {
                if (in && point.output() || out && !point.output() || !point.name().equals(literal ? key : alias)) continue;
                if (found != null) return new Reading(Kind.INVALID, "!");
                found = !point.output() && !plc.inputOnline(point.slot()) ? new Reading(Kind.OFFLINE, "∅")
                        : number(ScanIo.number(point.type(), cpu.bus().inspect(point.address(), 4)));
            }
            return found == null ? new Reading(Kind.ABSENT, "—") : found;
        } catch (IllegalArgumentException corrupt) {
            return new Reading(Kind.INVALID, "!");
        }
    }
}
