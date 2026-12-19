package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static io.github.muxue1230.mi.plc.c.CToken.Kind.*;

/** Translation units have a finite, explicit header set. Server compilation never opens a host path. */
final class CPreprocessor {
    private static final Pattern TOKEN = Pattern.compile(
            "[\\p{L}_][\\p{L}\\p{N}_]*|0[xX](?:[pP][+-]|[a-zA-Z_0-9.])*+|(?:\\d|\\.\\d)(?:[eE][+-]|[a-zA-Z_0-9.])*+"
            + "|\"(?:[^\"\\\\]++|\\\\.)*+\"|'(?:[^'\\\\]++|\\\\.)*+'"
            + "|\\.\\.\\.|<<=|>>=|->|\\+\\+|--|&&|\\|\\||<<|>>|##|[!<>=+*/%&|^\\-]=|.");
    private record Macro(List<String> parameters, List<CToken> body) {}
    private record Branch(boolean outer, boolean taken, boolean active, boolean hasElse) {}

    private final Map<String, String> headers;
    private final Map<String, Macro> definitions = new LinkedHashMap<>();
    private final Set<String> once = new HashSet<>();
    private final List<CToken> output = new ArrayList<>();
    final Set<String> used = new LinkedHashSet<>();
    private int bytes, work, includes, expansionDepth;
    int period = 1;

    CPreprocessor(Target target, Map<String, String> headers) {
        this.headers = headers;
        define("__MI_PLC__", 1);
        define("__MI_" + target.isa() + "__", 1);
        define("__MI_BITS__", target.bits());
        define("__MI_FPU__", target.fpu() ? 1 : 0);
        define("__STDC_HOSTED__", 0);
    }

    private void define(String name, int value) {
        definitions.put(name, new Macro(null, List.of(new CToken(NUMBER, Integer.toString(value), Span.UNKNOWN))));
    }

    List<CToken> process(String program) {
        CToken start = new CToken(END, "", new Span("program.c", 1, 1, 1));
        file(start, "program.c", program, 0);
        output.add(new CToken(END, "", output.isEmpty() ? start.at() : output.getLast().at()));
        return output;
    }

    private void file(CToken at, String name, String text, int depth) {
        if (once.contains(name)) return;
        if (depth > 16 || ++includes > 128 || (bytes += text.length()) > 262144)
            throw at.error("limit", "Include or source too large");
        var branches = new ArrayDeque<Branch>();
        var pending = new ArrayList<CToken>();
        boolean comment = false;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            int line = i + 1;
            String raw = lines[i];
            if (raw.endsWith("\\")) {
                var joined = new StringBuilder();
                while (raw.endsWith("\\") && i + 1 < lines.length) {
                    joined.append(raw, 0, raw.length() - 1);
                    raw = lines[++i];
                }
                raw = joined.append(raw).toString();
            }
            if (!comment && (raw.stripLeading().startsWith("#!") || raw.stripLeading().startsWith("#@"))) continue;
            List<CToken> tokens = new ArrayList<>();
            Matcher matcher = TOKEN.matcher(raw);
            for (int j = 0; j < raw.length();) {
                if (comment) {
                    int stop = raw.indexOf("*/", j);
                    if (stop < 0) break;
                    j = stop + 2;
                    comment = false;
                } else if (Character.isWhitespace(raw.charAt(j))) j++;
                else if (raw.startsWith("//", j)) break;
                else if (raw.startsWith("/*", j)) {
                    j += 2;
                    comment = true;
                } else {
                    if (!matcher.region(j, raw.length()).lookingAt()) throw at.error("token", raw);
                    String word = matcher.group();
                    char ch = word.charAt(0);
                    var kind = ch == '"' ? STRING : ch == '\'' ? CHARACTER : ch == '_' || Character.isLetter(ch) ? NAME
                            : Character.isDigit(ch) || ch == '.' && word.length() > 1 && !word.equals("...") ? NUMBER : PUNCT;
                    var t = new CToken(kind, word, new Span(name, line, j + 1, j + word.length() + 1));
                    if ((kind == STRING || kind == CHARACTER) && word.length() < 2) throw t.error("literal", "Unclosed literal");
                    tokens.add(t);
                    if (tokens.size() + pending.size() > 65536) throw t.error("limit", "Too many tokens");
                    j += word.length();
                }
            }
            if (tokens.isEmpty()) continue;
            boolean active = branches.isEmpty() || branches.peek().active;
            if (!tokens.getFirst().is("#")) {
                if (active) pending.addAll(tokens);
                continue;
            }
            expand(pending, output, Set.of());
            pending.clear();
            if (tokens.size() < 2) continue;
            CToken op = tokens.get(1);
            var args = tokens.subList(2, tokens.size());
            switch (op.text()) {
                case "if", "ifdef", "ifndef" -> {
                    if (args.isEmpty()) throw op.error("directive", op.text());
                    boolean value = active && (op.is("if") ? condition(args, op)
                            : definitions.containsKey(args.getFirst().text()) != op.is("ifndef"));
                    branches.push(new Branch(active, value, value, false));
                }
                case "else", "elif" -> {
                    if (branches.isEmpty() || branches.peek().hasElse) throw op.error("directive", op.text());
                    var b = branches.pop();
                    boolean pass = b.outer && !b.taken && (op.is("else") || condition(args, op));
                    branches.push(new Branch(b.outer, b.taken || pass, pass, op.is("else")));
                }
                case "endif" -> {
                    if (branches.isEmpty()) throw op.error("directive", op.text());
                    branches.pop();
                }
                default -> { if (active) directive(op, args, depth); }
            }
        }
        if (!branches.isEmpty() || comment) throw new CToken(END, "", new Span(name, lines.length, 1, 1))
                .error("directive", comment ? "Unclosed comment" : "Missing #endif");
        expand(pending, output, Set.of());
    }

    private void directive(CToken op, List<CToken> args, int depth) {
        if (args.isEmpty()) throw op.error("directive", op.text());
        CToken first = args.getFirst();
        switch (op.text()) {
            case "include" -> {
                if (first.kind() == NAME) {
                    var expanded = new ArrayList<CToken>();
                    expand(args, expanded, Set.of());
                    if (expanded.isEmpty()) throw first.error("include", first.text());
                    args = expanded;
                    first = expanded.getFirst();
                }
                String name;
                if (args.size() == 1 && first.kind() == STRING) name = first.text().substring(1, first.text().length() - 1);
                else if (args.size() > 2 && first.is("<") && args.getLast().is(">")) {
                    var n = new StringBuilder();
                    for (var word : args.subList(1, args.size() - 1)) n.append(word.text());
                    name = n.toString();
                } else throw first.error("include", first.text());
                String path = CHeaders.resolve(headers, first.at().source(), name, first.kind() == STRING);
                String source = path == null ? null : headers.get(path);
                if (source == null) throw first.error("include", name);
                name = path;
                used.add(name);
                file(first, name, source, depth + 1);
            }
            case "define" -> {
                if (first.kind() != NAME) throw first.error("macro", first.text());
                List<String> parameters = null;
                int index = 1;
                if (args.size() > 1 && args.get(1).is("(") && args.get(1).at().column() == first.at().endColumn()) {
                    parameters = new ArrayList<>();
                    index = 2;
                    while (index < args.size() && !args.get(index).is(")")) {
                        if (!parameters.isEmpty() && !args.get(index++).is(",")) throw first.error("macro", first.text());
                        if (index >= args.size() || args.get(index).kind() != NAME || parameters.size() >= 32
                                || parameters.contains(args.get(index).text())) throw first.error("macro", first.text());
                        parameters.add(args.get(index++).text());
                    }
                    if (index++ >= args.size()) throw first.error("macro", first.text());
                }
                definitions.put(first.text(), new Macro(parameters, List.copyOf(args.subList(index, args.size()))));
            }
            case "undef" -> definitions.remove(first.text());
            case "error" -> throw first.error("error", args.stream().map(CToken::text).collect(java.util.stream.Collectors.joining(" ")));
            case "pragma" -> {
                if (first.is("once")) once.add(first.at().source());
                else if (args.size() == 3 && first.is("mi") && args.get(1).is("scan")) {
                    try { period = Integer.parseInt(args.getLast().text()); }
                    catch (NumberFormatException ex) { throw first.error("scan", args.getLast().text()); }
                } else throw first.error("pragma", first.text());
            }
            default -> throw op.error("directive", op.text());
        }
    }

    private boolean condition(List<CToken> input, CToken op) {
        var list = new ArrayList<CToken>();
        for (int i = 0; i < input.size(); i++) {
            CToken name = input.get(i);
            if (!name.is("defined")) {
                list.add(name);
                continue;
            }
            boolean paren = i + 1 < input.size() && input.get(i + 1).is("(");
            if (paren) i++;
            if (++i >= input.size() || input.get(i).kind() != NAME) throw name.error("macro", "defined");
            list.add(name.integer(definitions.containsKey(input.get(i).text()) ? 1 : 0));
            if (paren && (++i >= input.size() || !input.get(i).is(")"))) throw name.error("expected", ")");
        }
        var expanded = new ArrayList<CToken>();
        expand(list, expanded, Set.of());
        expanded.replaceAll(t -> t.kind() == NAME ? t.integer(0) : t);
        expanded.add(new CToken(END, "", op.at()));
        return CParser.condition(expanded);
    }

    private static CToken stringify(List<CToken> arg, CToken word) {
        var text = new StringBuilder("\"");
        CToken previous = null;
        for (CToken t : arg) {
            if (previous != null && (t.at().line() != previous.at().line() ||
                    t.at().column() > previous.at().endColumn())) text.append(' ');
            text.append(t.text().replace("\\", "\\\\").replace("\"", "\\\""));
            previous = t;
        }
        return new CToken(STRING, text.append('"').toString(), word.at());
    }

    private static CToken paste(CToken a, CToken b, CToken origin) {
        String text = a.text() + b.text();
        if (text.length() > 4096 || !TOKEN.matcher(text).matches()) throw origin.error("paste", text);
        char first = text.charAt(0);
        var kind = Character.isDigit(first) ? NUMBER : first == '_' || Character.isLetter(first) ? NAME : PUNCT;
        return new CToken(kind, text, origin.at());
    }

    private List<CToken> substitute(Macro macro, CToken word, Map<String, List<CToken>> actual,
                                    Map<String, List<CToken>> raw) {
        var result = new ArrayList<CToken>();
        boolean paste = false;
        for (int i = 0; i < macro.body.size(); i++) {
            CToken token = macro.body.get(i);
            if (token.is("##")) {
                if (paste || i == 0 || i == macro.body.size() - 1) throw word.error("paste", word.text());
                paste = true;
                continue;
            }
            List<CToken> replacement;
            if (token.is("#") && macro.parameters != null) {
                if (++i == macro.body.size()) throw word.error("macro", word.text());
                var arg = raw.get(macro.body.get(i).text());
                if (arg == null) throw word.error("macro", word.text());
                if ((work += arg.size()) > 160000) throw word.error("limit", "Macro stringification");
                var text = stringify(arg, word);
                if ((work += text.text().length()) > 160000) throw word.error("limit", "Macro stringification");
                replacement = List.of(text);
            } else {
                boolean plain = paste || i + 1 < macro.body.size() && macro.body.get(i + 1).is("##");
                replacement = (plain ? raw : actual).get(token.text());
                if (replacement == null) replacement = List.of(token.relocate(word));
            }
            if ((work += replacement.size()) > 160000 || result.size() + replacement.size() > 65536)
                throw word.error("limit", "Macro body");
            if (paste && !result.isEmpty() && !replacement.isEmpty()) {
                result.add(paste(result.removeLast(), replacement.getFirst(), word));
                result.addAll(replacement.subList(1, replacement.size()));
            } else result.addAll(replacement);
            paste = false;
        }
        return result;
    }

    private void expand(List<CToken> tokens, List<CToken> into, Set<String> disabled) {
        if (++expansionDepth > 48 && !tokens.isEmpty()) throw tokens.getFirst().error("limit", "Nested macros");
        for (int i = 0; i < tokens.size(); i++) {
            var word = tokens.get(i);
            if (disabled.size() > 48 || ++work > 160000 || into.size() >= 65536) throw word.error("limit", "Macro expansion");
            Macro macro = definitions.get(word.text());
            if (macro == null || disabled.contains(word.text()) || macro.parameters != null
                    && (i + 1 == tokens.size() || !tokens.get(i + 1).is("("))) {
                into.add(word);
                continue;
            }
            var next = new HashSet<>(disabled);
            next.add(word.text());
            var actual = new HashMap<String, List<CToken>>();
            var raw = new HashMap<String, List<CToken>>();
            if (macro.parameters != null) {
                int start = i + 2, level = 0;
                for (i = start; i < tokens.size(); i++) {
                    CToken tok = tokens.get(i);
                    if (level == 0 && (tok.is(",") || tok.is(")"))) {
                        if (start != i || !macro.parameters.isEmpty()) {
                            if (actual.size() >= macro.parameters.size()) throw word.error("arity", word.text());
                            raw.put(macro.parameters.get(actual.size()), tokens.subList(start, i));
                            var arg = new ArrayList<CToken>();
                            expand(tokens.subList(start, i), arg, disabled);
                            actual.put(macro.parameters.get(actual.size()), arg);
                        }
                        start = i + 1;
                        if (tok.is(")")) break;
                    } else if (tok.is("(")) level++;
                    else if (tok.is(")")) level--;
                }
                if (i == tokens.size() || actual.size() != macro.parameters.size()) throw word.error("arity", word.text());
            }
            expand(substitute(macro, word, actual, raw), into, next);
        }
        expansionDepth--;
    }
}
