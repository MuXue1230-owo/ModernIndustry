package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;

/** 单行解析失败后由外层收集诊断并继续下一行。 */
public final class SyntaxException extends IllegalArgumentException {
    private final PlcDiagnostic diagnostic;

    SyntaxException(PlcDiagnostic diagnostic) {
        super(diagnostic.code());
        this.diagnostic = diagnostic;
    }

    public PlcDiagnostic diagnostic() {
        return diagnostic;
    }
}
