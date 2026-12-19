package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 保留 M6 的去注释结果和程序摘要，同时能把记号映射回原文中的 UTF-16 列。 */
final class SourceUnit {
    record Line(String source, int number, String text, int[] columns) {
        int column(int offset) {
            return columns == null ? offset + 1 : columns[offset];
        }

        SyntaxException error(int start, int end, String code, Object... args) {
            return new SyntaxException(diagnostic(start, end, code, args));
        }

        PlcDiagnostic diagnostic(int start, int end, String code, Object... args) {
            int column = column(start);
            int limit = end > start ? column(end - 1) + 1 : column;
            return new PlcDiagnostic(source, number, column, limit, code,
                    Arrays.stream(args).map(String::valueOf).toList());
        }
    }

    final String stripped;
    final List<Line> lines = new ArrayList<>();
    final boolean external;

    SourceUnit(String source, String raw, boolean external) {
        this.external = external;
        StringBuilder clean = new StringBuilder(raw.length());
        int depth = 0;
        int offset = 0;
        for (String line : raw.split("\n", -1)) {
            if (!lines.isEmpty()) clean.append('\n');
            int[] columns = depth != 0 || line.contains("(*") ? new int[line.length() + 1] : null;
            char quote = 0;
            int length = 0;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (quote == 0 && line.startsWith("(*", i)) {
                    depth++;
                    i++;
                } else if (depth != 0) {
                    if (line.startsWith("*)", i)) {
                        depth--;
                        i++;
                    }
                } else {
                    if (c == '"' || c == '\'') {
                        if (quote == 0) quote = c;
                        else if (quote == c) quote = 0;
                    }
                    if (columns != null && c != '\r') columns[length++] = i + 1;
                    clean.append(c);
                }
            }
            // Windows CRLF 中的 CR 仍参与旧任务摘要，但不交给逐行词法器。
            String text = clean.substring(offset).replace("\r", "");
            if (columns != null) columns[length] = line.endsWith("\r") ? line.length() : line.length() + 1;
            lines.add(new Line(source, lines.size() + 1, ParsedProgram.stripComment(text).stripTrailing(), columns));
            offset = clean.length() + 1;
        }
        stripped = clean.toString();
    }
}
