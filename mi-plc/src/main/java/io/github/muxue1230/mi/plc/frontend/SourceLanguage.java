package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.plc.Target;

import java.util.Locale;

/** The language identifies the source entry point. The chassis and CPU are selected separately. */
public enum SourceLanguage {
    MIXED("mipl", null), LADDER("ld", null), FBD("fbd", null), SFC("sfc", null), ST("st", null),
    BASIC("rules", null), RISC_ASM("mrasm", Target.Isa.RISC), CISC_ASM("mcasm", Target.Isa.CISC), C("c", null);

    private final String extension;
    private final Target.Isa isa;

    SourceLanguage(String extension, Target.Isa isa) {
        this.extension = extension;
        this.isa = isa;
    }

    public String extension() { return extension; }
    public boolean assembly() { return isa != null; }
    public boolean accepts(Target target) { return isa == null || isa == target.isa(); }
    public String isaId() { return isa == null ? "auto" : isa.name().toLowerCase(Locale.ROOT); }
    public String id() { return name().toLowerCase(Locale.ROOT); }

    public static SourceLanguage parse(String text) {
        text = text.strip().replace(' ', '_').replace('-', '_');
        for (var language : values()) {
            if (language.extension.equalsIgnoreCase(text) || language.name().equalsIgnoreCase(text)) return language;
        }
        throw new IllegalArgumentException("Unknown PLC source language: " + text);
    }

    public static SourceLanguage fromFile(String name) {
        return parse(name.substring(name.lastIndexOf('.') + 1));
    }
}
