package io.github.muxue1230.mi.api.plc;

import org.jetbrains.annotations.ApiStatus;

import java.util.List;
import java.util.Objects;

/**
 * 固件编译诊断。source 为空表示主程序，否则为库标识。
 * 行和列从 1 开始，按 Java 字符串的 UTF-16 位置计。endColumn 为同一行的排他上界。
 * 0 表示无法定位。行尾缺记号时使用零宽区间。
 * 参数保持顺序，显示端负责把 code 及参数翻译为本地语言。
 */
@ApiStatus.Experimental
public record PlcDiagnostic(String source, int line, int column, int endColumn, String code, List<String> arguments) {
    public PlcDiagnostic {
        Objects.requireNonNull(source);
        if (line < 0 || column < 0 || endColumn < column) throw new IllegalArgumentException("Invalid source range");
        if (code.isBlank()) throw new IllegalArgumentException("Missing diagnostic code");
        arguments = List.copyOf(arguments);
    }
}
