package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;

import java.util.List;

/** 供命令行、编辑器和游戏共用的汇编/链接错误。 */
public final class BuildException extends IllegalArgumentException {
    public final PlcDiagnostic diagnostic;

    public BuildException(String code, String source, int line, int start, int end, String... args) {
        super(code + " " + source + " " + line + " " + String.join(" ", args));
        diagnostic = new PlcDiagnostic(source, line, start, end, code, List.of(args));
    }

    public BuildException(String code, String... args) { this(code, "", 0, 0, 0, args); }
}
