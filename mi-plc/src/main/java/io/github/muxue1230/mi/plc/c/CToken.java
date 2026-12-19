package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.link.BuildException;

/** Spelling stays separate from the expansion location used for source maps. */
record CToken(Kind kind, String text, Span at) {
    enum Kind { NAME, NUMBER, CHARACTER, STRING, PUNCT, END }
    boolean is(String value) { return text.equals(value); }

    CToken relocate(CToken origin) { return new CToken(kind, text, origin.at); }
    CToken integer(int n) { return new CToken(Kind.NUMBER, Integer.toString(n), at); }

    BuildException error(String code, String detail) {
        return new BuildException("c." + code, at.source(), at.line(), at.column(), at.endColumn(), detail);
    }

    String unquote() {
        StringBuilder out = new StringBuilder();
        for (int i = 1; i < text.length() - 1; i++) {
            char ch = text.charAt(i);
            if (ch == '\\') {
                char code = text.charAt(++i);
                if (code == 'x' || code >= '0' && code <= '7') {
                    int base = code == 'x' ? 16 : 8;
                    if (base == 16) i++;
                    int n = 0, start = i;
                    while (i < text.length() - 1 && (base == 16 || i - start < 3)) {
                        int digit = Character.digit(text.charAt(i), base);
                        if (digit < 0) break;
                        if ((n = n * base + digit) > 255) throw error("escape", text);
                        i++;
                    }
                    if (i == start) throw error("escape", text);
                    i--;
                    ch = (char) n;
                } else ch = switch (code) {
                    case 'a' -> 7;
                    case 'b' -> '\b';
                    case 'f' -> '\f';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    case 't' -> '\t';
                    case 'v' -> 11;
                    case '\'', '"', '?', '\\' -> code;
                    default -> throw error("escape", text);
                };
            }
            out.append(ch);
        }
        return out.toString();
    }
}
