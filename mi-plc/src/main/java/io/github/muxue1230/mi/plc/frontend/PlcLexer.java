package io.github.muxue1230.mi.plc.frontend;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** PLC 程序的词法分析：一行一行切成记号。 */
public final class PlcLexer {
    public enum Kind { NUM, ID, STR, SYM, END }

    public record Token(Kind kind, String text, double num, int col, int end) {
        public boolean is(String s) {
            return (kind == Kind.SYM || kind == Kind.ID) && text.equalsIgnoreCase(s);
        }

        public boolean sym(String s) {
            return kind == Kind.SYM && text.equals(s);
        }

        @Override
        public String toString() {
            return kind == Kind.END ? "⏎" : text;
        }
    }

    private PlcLexer() {}

    public static List<Token> lex(String line) {
        return lex("", 1, line);
    }

    public static List<Token> lex(String source, int lineNumber, String line) {
        return lex(new SourceUnit.Line(source, lineNumber, line, null));
    }

    static List<Token> lex(SourceUnit.Line input) {
        String line = input.text();
        List<Token> out = new ArrayList<>();
        int i = 0, n = line.length();
        while (i < n) {
            char c = line.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            int start = i;
            if (Character.isDigit(c) || (c == '.' && i + 1 < n && Character.isDigit(line.charAt(i + 1)))) {
                while (i < n && (Character.isDigit(line.charAt(i)) || line.charAt(i) == '_'
                        || line.charAt(i) == '.' && !(i + 1 < n && line.charAt(i + 1) == '.'))) i++;
                double v;
                try {
                    v = Double.parseDouble(line.substring(start, i).replace("_", ""));
                } catch (NumberFormatException e) {
                    throw input.error(start, i, "mi.error.expected_number", line.substring(start, i));
                }
                // 时间字面量：500ms、5s、2m、1h → 秒
                int j = i;
                while (j < n && Character.isLetter(line.charAt(j))) j++;
                String unit = line.substring(i, j).toLowerCase(Locale.ROOT);
                switch (unit) {
                    case "ms" -> { v /= 1000; i = j; }
                    case "s" -> i = j;
                    case "m", "min" -> { v *= 60; i = j; }
                    case "h" -> { v *= 3600; i = j; }
                    case "t", "tick", "ticks" -> { v /= 20; i = j; }
                    case "" -> {}
                    default -> throw input.error(start, j, "mi.error.unknown_unit", line.substring(start, j));
                }
                out.add(new Token(Kind.NUM, line.substring(start, i), v, start, i));
                continue;
            }
            if (Character.isLetter(c) || c == '_') {
                while (i < n && (Character.isLetterOrDigit(line.charAt(i)) || line.charAt(i) == '_')) i++;
                out.add(new Token(Kind.ID, line.substring(start, i), 0, start, i));
                continue;
            }
            if (c == '"' || c == '\'') {
                StringBuilder value = new StringBuilder();
                i++;
                while (true) {
                    if (i == n) throw input.error(start, n, "mi.error.unclosed_string");
                    char ch = line.charAt(i++);
                    if (ch == c) {
                        if (i == n || line.charAt(i) != c) break;
                        i++; // doubled matching delimiter
                    }
                    value.append(ch);
                }
                out.add(new Token(Kind.STR, value.toString(), 0, start, i));
                continue;
            }
            if (c == '-') {
                int j = i;
                while (j < n && line.charAt(j) == '-') j++;
                if (j < n && line.charAt(j) == '>') {
                    out.add(new Token(Kind.SYM, "->", 0, start, j + 1));
                    i = j + 1;
                    continue;
                }
                if (j - i >= 2) { // 梯形图里的连线 ----
                    i = j;
                    continue;
                }
            }
            String two = i + 1 < n ? line.substring(i, i + 2) : "";
            if (two.equals(":=") || two.equals("..") || two.equals("<>") || two.equals("<=") || two.equals(">=") || two.equals("!=") || two.equals("==")) {
                out.add(new Token(Kind.SYM, two.equals("!=") ? "<>" : two.equals("==") ? "=" : two, 0, start, i + 2));
                i += 2;
                continue;
            }
            if ("[](){}|,;+-*/%<>=.：；（）".indexOf(c) >= 0) {
                String s = switch (c) {
                    case '：' -> ":";
                    case '；' -> ";";
                    case '（' -> "(";
                    case '）' -> ")";
                    default -> String.valueOf(c);
                };
                out.add(new Token(Kind.SYM, s, 0, start, i + 1));
                i++;
                continue;
            }
            if (c == ':') {
                out.add(new Token(Kind.SYM, ":", 0, start, i + 1));
                i++;
                continue;
            }
            throw input.error(start, start + 1, "mi.error.unknown_char", c);
        }
        out.add(new Token(Kind.END, "", 0, n, n));
        return out;
    }
}
