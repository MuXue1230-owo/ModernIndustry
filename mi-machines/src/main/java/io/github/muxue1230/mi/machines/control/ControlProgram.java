package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.core.gui.MiText;
import io.github.muxue1230.mi.plc.frontend.BasicProgram;

/** Localized diagnostics for the BASIC rule editor. */
public final class ControlProgram extends BasicProgram {
    public static final ControlProgram EMPTY = parse("");

    private ControlProgram(BasicProgram parsed) {
        super(parsed, d -> MiText.key(d.code(), d.arguments().toArray()));
    }

    public static ControlProgram parse(String source) {
        return new ControlProgram(BasicProgram.parse(source));
    }
}
