package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.core.gui.MiText;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Function;

/** 游戏侧保留 M6 的解析及可翻译提示入口。语法树和诊断位置由离线前端提供。 */
public final class PlcProgram extends ParsedProgram {
    public static final PlcProgram EMPTY = new PlcProgram(ParsedProgram.EMPTY);
    public record Error(int line, String message) {}

    private final List<Error> errors;

    private PlcProgram(ParsedProgram program) {
        super(program);
        errors = program.diagnostics().stream()
                .map(d -> new Error(d.line(), MiText.key(d.code(), d.arguments().toArray())))
                .toList();
    }

    public List<Error> errors() { return errors; }

    public static PlcProgram parse(String source) {
        return new PlcProgram(ParsedProgram.compile(source));
    }

    public static PlcProgram parse(String source, @Nullable Function<String, @Nullable LibrarySource> libResolver) {
        return libResolver == null ? parse(source) : new PlcProgram(ParsedProgram.compile(source, libResolver::apply));
    }
}
