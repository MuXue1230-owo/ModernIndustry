package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;

import java.util.Arrays;

/** 单行解析失败后由外层收集诊断并继续下一行。 */
public final class SyntaxException extends IllegalArgumentException {
    private final PlcDiagnostic diagnostic;

    SyntaxException(String source, int line, int column, String code, Object... arguments) {
        super(code);
        diagnostic = new PlcDiagnostic(source, line, column, code,
                Arrays.stream(arguments).map(String::valueOf).toList());
    }

    public PlcDiagnostic diagnostic() {
        return diagnostic;
    }
}
