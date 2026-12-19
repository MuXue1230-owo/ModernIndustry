package io.github.muxue1230.mi.plc.c;

import java.util.*;

import static io.github.muxue1230.mi.plc.c.CSyntax.*;
import static io.github.muxue1230.mi.plc.c.CType.*;

/** Declarators and statements for a freestanding MI translation unit. */
final class CParser {
    private static final Set<String> TYPES = Set.of("void", "_Bool", "char", "short", "int", "long", "float",
            "signed", "unsigned", "struct", "union", "enum", "const", "volatile", "restrict", "static",
            "register", "auto", "extern", "typedef", "inline", "__mi_retain", "double");
    private static final Set<String> RESERVED = Set.of("if", "else", "switch", "case", "default", "break",
            "continue", "while", "do", "for", "goto", "return", "sizeof", "_Alignof", "_Static_assert");
    private record Spec(CType type, Storage storage) {}
    private record Declarator(CToken name, CType type) {}
    private record Scope(Map<String, CType> aliases, Map<String, Integer> constants, Map<String, CType> objects,
                         Map<String, RecordType> records) {
        Scope() { this(new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>()); }
    }
    private final ArrayDeque<Scope> scopes = new ArrayDeque<>();
    private final Map<String, Function> functions = new LinkedHashMap<>();
    private final List<CToken> tokens;
    private int pos, period, depth;

    CParser(List<CToken> tokens, int period) {
        this.tokens = tokens;
        this.period = period;
        scopes.push(new Scope());
    }

    static boolean condition(List<CToken> tokens) {
        var parser = new CParser(tokens, 1);
        Expr e = parser.expression(2);
        parser.expect("");
        return CConstants.integer(e) != 0;
    }

    private CToken here() { return tokens.get(pos); }
    private boolean at(String s) { return here().is(s); }
    private CToken next() {
        CToken t = here();
        if (t.kind() != CToken.Kind.END) pos++;
        return t;
    }
    private boolean eat(String s) {
        if (!at(s)) return false;
        next();
        return true;
    }
    private void expect(String s) {
        if (!eat(s)) throw here().error("expected", s.isEmpty() ? "End of expression" : s);
    }
    private CToken ident() {
        CToken id = here();
        if (id.kind() != CToken.Kind.NAME || TYPES.contains(id.text()) || RESERVED.contains(id.text()))
            throw id.error("name", id.text());
        return next();
    }
    private void descend() {
        if (++depth > 112) throw here().error("limit", "Nesting");
    }

    Unit parse() {
        List<Decl> variables = new ArrayList<>();
        while (!at("")) {
            if (eat(";")) continue;
            if (eat("__mi_scan")) {
                expect("(");
                period = CConstants.integer(expression(2));
                expect(")");
                eat(";");
            } else if (at("_Static_assert")) checkAssertion();
            else variables.addAll(declaration(true));
        }
        if (period < 1 || period > 20) throw here().error("scan", "1..20");
        return new Unit(variables, functions, period);
    }

    private void checkAssertion() {
        CToken kw = next();
        expect("(");
        int test = CConstants.integer(expression(2));
        String message = kw.text();
        if (eat(",")) {
            if (here().kind() != CToken.Kind.STRING) throw here().error("expected", "Message");
            message = next().unquote();
        }
        expect(")");
        expect(";");
        if (test == 0) throw kw.error("assert", message);
    }

    private CType alias(String name) {
        for (Scope scope : scopes) {
            if (scope.objects.containsKey(name)) return null;
            if (scope.aliases.containsKey(name)) return scope.aliases.get(name);
        }
        return null;
    }

    private boolean typeStart(CToken token) {
        return TYPES.contains(token.text()) || alias(token.text()) != null;
    }

    private Spec spec() {
        CToken start = here();
        CType type = null;
        Storage storage = Storage.AUTO;
        boolean constant = false, signed = false, unsigned = false, small = false, wide = false, integer = false;
        while (true) {
            switch (here().text()) {
                case "register", "auto", "volatile", "inline", "restrict" -> next();
                case "const" -> { constant = true; next(); }
                case "typedef", "extern", "static", "__mi_retain" -> {
                    Storage s = switch (next().text()) {
                        case "typedef" -> Storage.TYPEDEF;
                        case "extern" -> Storage.EXTERN;
                        case "static" -> Storage.STATIC;
                        default -> Storage.RETAIN;
                    };
                    if (storage == Storage.STATIC && s == Storage.RETAIN
                            || storage == Storage.RETAIN && s == Storage.STATIC) storage = Storage.RETAIN;
                    else if (storage != Storage.AUTO) throw start.error("storage", s.name());
                    else storage = s;
                }
                case "unsigned" -> { unsigned = true; next(); }
                case "signed" -> { signed = true; next(); }
                case "int" -> {
                    if (integer) throw here().error("type", "int");
                    integer = true;
                    next();
                }
                case "short" -> { small = true; next(); }
                case "long" -> {
                    if (wide) throw here().error("unsupported", "long long");
                    wide = true;
                    next();
                }
                case "double" -> throw here().error("unsupported", "Use float (binary32)");
                case "void", "_Bool", "char", "float", "struct", "union", "enum" -> {
                    if (type != null) throw here().error("type", here().text());
                    CToken kw = next();
                    type = switch (kw.text()) {
                        case "void" -> VOID;
                        case "char" -> U8;
                        case "_Bool" -> BOOL;
                        case "float" -> F32;
                        case "struct", "union" -> recordSpec(kw);
                        default -> enumSpec(kw);
                    };
                }
                default -> {
                    if (type == null && !integer && !unsigned && !signed && !wide && !small) {
                        type = alias(here().text());
                        if (type == null) throw here().error("type", here().text());
                        next();
                        continue;
                    }
                    if (unsigned && signed || small && wide || type != null && (integer || small || wide
                            || type != U8 && (unsigned || signed))) throw start.error("type", start.text());
                    if (type == null) type = small ? unsigned ? U16 : I16 : unsigned ? U32 : I32;
                    if (type == U8 && signed) type = I8;
                    return new Spec(constant ? type.constant() : type, storage);
                }
            }
        }
    }

    private CType recordSpec(CToken kw) {
        String name = here().kind() == CToken.Kind.NAME ? ident().text() : "";
        boolean union = kw.is("union");
        RecordType rec = null;
        if (!name.isEmpty()) for (Scope scope : scopes) {
            rec = scope.records.get(name);
            if (rec != null || at("{")) break;
        }
        if (rec == null) {
            rec = new RecordType(name, union);
            if (!name.isEmpty()) scopes.peek().records.put(name, rec);
        }
        if (rec.union != union) throw kw.error("type", name);
        if (eat("{")) {
            if (rec.complete) throw kw.error("duplicate", name);
            descend();
            while (!eat("}")) {
                Spec field = spec();
                if (field.storage != Storage.AUTO) throw here().error("storage", field.storage.name());
                do {
                    Declarator member = declarator(field.type, false);
                    rec.add(member.name, member.type);
                } while (eat(","));
                expect(";");
            }
            rec.finish(kw);
            depth--;
        } else if (name.isEmpty()) throw kw.error("expected", "{");
        return aggregate(rec);
    }

    private CType enumSpec(CToken kw) {
        boolean named = here().kind() == CToken.Kind.NAME;
        if (named) ident();
        if (eat("{")) {
            int n = 0;
            do {
                CToken id = ident();
                if (eat("=")) n = CConstants.integer(expression(2));
                if (scopes.peek().constants.putIfAbsent(id.text(), n++) != null) throw id.error("duplicate", id.text());
            } while (eat(",") && !at("}"));
            expect("}");
        } else if (!named) throw kw.error("expected", "{");
        return I32;
    }

    private Declarator declarator(CType type, boolean optional) {
        int stars = 0;
        while (eat("*")) {
            if (++stars > 32) throw here().error("limit", "Pointer depth");
            type = type.pointer();
            while (at("const") || at("volatile") || at("restrict")) if (next().is("const")) type = type.constant();
        }
        boolean indirect = at("(") && tokens.get(pos + 1).is("*");
        if (indirect) { next(); next(); }
        CToken name = optional && here().kind() != CToken.Kind.NAME
                ? new CToken(CToken.Kind.NAME, "", here().at()) : ident();
        if (indirect) expect(")");
        if (at("[")) {
            var dims = new ArrayList<Integer>();
            while (eat("[")) {
                while (eat("static") || eat("const") || eat("restrict")) { /* array parameter */ }
                boolean omitted = at("]");
                int count = omitted ? 0 : CConstants.integer(expression(2));
                if (count < 0 || count == 0 && (!omitted || !dims.isEmpty()) || dims.size() >= 12)
                    throw name.error("size", name.text());
                dims.add(count);
                expect("]");
            }
            for (int i = dims.size() - 1; i >= 0; i--) type = type.array(dims.get(i));
        }
        if (indirect) {
            if (at("(")) throw name.error("unsupported", "Function pointer");
            type = type.pointer();
        }
        return new Declarator(name, type);
    }

    private List<Decl> declaration(boolean top) {
        Spec base = spec();
        if (eat(";")) return List.of();
        var result = new ArrayList<Decl>();
        do {
            Declarator d = declarator(base.type, false);
            if (top && result.isEmpty() && eat("(")) {
                function(d);
                return List.of();
            }
            String id = d.name.text();
            if (base.storage == Storage.TYPEDEF) {
                CType old = scopes.peek().aliases.putIfAbsent(id, d.type);
                if (old != null && !old.matches(d.type)) throw d.name.error("duplicate", id);
                continue;
            }
            CType type = d.type;
            Initializer init = eat("=") ? initializer() : null;
            if (type.kind() == Kind.ARRAY && type.count() == 0) {
                int n = 0;
                if (init instanceof Text t) n = t.content().length() + 1;
                else if (init instanceof Group group) {
                    int index = 0;
                    for (Initializer item : group.items()) {
                        if (item instanceof Designated des) index = des.index();
                        n = Math.max(n, ++index);
                    }
                }
                if (n == 0 && base.storage != Storage.EXTERN) throw d.name.error("size", id);
                type = type.element().array(n);
            }
            scopes.peek().objects.put(id, type);
            result.add(new Decl(d.name, type, base.storage, init));
        } while (eat(","));
        expect(";");
        return result;
    }

    private void function(Declarator d) {
        List<Decl> parameters = new ArrayList<>();
        boolean variadic = false;
        if (at("void") && tokens.get(pos + 1).is(")")) next();
        else if (!at(")")) do {
            if (!parameters.isEmpty() && eat("...")) { variadic = true; break; }
            Declarator arg = declarator(spec().type, true);
            if (parameters.size() >= 32) throw arg.name.error("limit", "Function parameters");
            if (arg.type.matches(VOID)) throw arg.name.error("type", "Void parameter");
            parameters.add(new Decl(arg.name, arg.type.decay(), Storage.AUTO, null));
        } while (eat(","));
        expect(")");
        if (d.type.kind() == Kind.ARRAY) throw d.name.error("type", "Array return type");
        Block body = null;
        if (!eat(";")) {
            scopes.push(new Scope());
            for (Decl param : parameters) {
                if (param.name().is("")) throw param.name().error("name", "Parameter");
                scopes.peek().objects.put(param.name().text(), param.type());
            }
            body = block();
            scopes.pop();
        }
        String name = d.name.text();
        Function old = functions.get(name);
        if (old != null) {
            if (body != null && old.body() != null || !old.result().matches(d.type)
                    || old.params().size() != parameters.size() || old.variadic() != variadic)
                throw d.name.error("duplicate", name);
            for (int i = 0; i < parameters.size(); i++) {
                if (!old.params().get(i).type().matches(parameters.get(i).type())) throw d.name.error("type", name);
            }
            if (body == null) return;
        }
        functions.put(name, new Function(d.name, d.type, parameters, variadic, body));
    }

    private Initializer initializer() {
        if (!at("{")) return expression(2);
        descend();
        CToken at = next();
        var items = new ArrayList<Initializer>();
        while (!eat("}")) {
            CToken where = here();
            String field = null;
            int index = -1;
            if (eat(".")) {
                field = ident().text();
                expect("=");
            } else if (eat("[")) {
                index = CConstants.integer(expression(2));
                if (index < 0) throw where.error("index", Integer.toString(index));
                expect("]");
                expect("=");
            }
            Initializer item = initializer();
            if (field != null || index >= 0) item = new Designated(where, field, index, item);
            items.add(item);
            if (!eat(",")) { expect("}"); break; }
        }
        depth--;
        return new Group(at, items);
    }

    private Block block() {
        CToken brace = here();
        expect("{");
        scopes.push(new Scope());
        List<Statement> statements = new ArrayList<>();
        while (!eat("}")) statements.add(statement());
        scopes.pop();
        return new Block(brace, statements);
    }

    private Expr enclosed() {
        expect("(");
        Expr value = expression(1);
        expect(")");
        return value;
    }

    private Statement statement() {
        descend();
        CToken token = here();
        Statement result = switch (token.text()) {
            case "{" -> block();
            case "if" -> {
                next();
                yield new If(token, enclosed(), statement(), eat("else") ? statement() : null);
            }
            case "while" -> { next(); yield new Loop(token, null, enclosed(), null, statement(), false); }
            case "do" -> {
                next();
                Statement body = statement();
                expect("while");
                Expr test = enclosed();
                expect(";");
                yield new Loop(token, null, test, null, body, true);
            }
            case "for" -> {
                next();
                expect("(");
                scopes.push(new Scope());
                Statement init = simple();
                Expr test = at(";") ? null : expression(1);
                expect(";");
                Expr step = at(")") ? null : expression(1);
                expect(")");
                Statement body = statement();
                scopes.pop();
                yield new Loop(token, init, test, step, body, false);
            }
            case "break", "continue", "goto" -> {
                next();
                String label = token.is("goto") ? ident().text() : token.text();
                expect(";");
                yield new Jump(token, label);
            }
            case "return" -> {
                next();
                Expr value = at(";") ? null : expression(1);
                expect(";");
                yield new Return(token, value);
            }
            case "switch" -> { next(); yield new Switch(token, enclosed(), statement()); }
            case "case", "default" -> {
                next();
                Integer value = token.is("case") ? CConstants.integer(expression(2)) : null;
                expect(":");
                yield new Label(token, token.text(), value, statement());
            }
            case "_Static_assert" -> { checkAssertion(); yield new Evaluate(token, null); }
            default -> {
                if (token.kind() == CToken.Kind.NAME && tokens.get(pos + 1).is(":")) {
                    ident();
                    next();
                    yield new Label(token, token.text(), null, statement());
                }
                yield simple();
            }
        };
        depth--;
        return result;
    }

    private Statement simple() {
        CToken token = here();
        if (typeStart(token)) return new Declarations(token, declaration(false));
        Expr e = at(";") ? null : expression(1);
        expect(";");
        return new Evaluate(token, e);
    }

    static int precedence(String op) {
        return switch (op) {
            case "," -> 1;
            case "=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=", ">>=" -> 2;
            case "?" -> 3;
            case "||" -> 4;
            case "&&" -> 5;
            case "|" -> 6;
            case "^" -> 7;
            case "&" -> 8;
            case "==", "!=" -> 9;
            case "<", ">", "<=", ">=" -> 10;
            case "<<", ">>" -> 11;
            case "+", "-" -> 12;
            case "*", "/", "%" -> 13;
            default -> 0;
        };
    }

    private Expr expression(int minimum) {
        descend();
        Expr e = prefix();
        int count = 0;
        for (;;) {
            int level = precedence(here().text());
            if (level < minimum) break;
            CToken op = next();
            if (++count > 128) throw op.error("limit", "Expression length");
            if (op.is("?")) {
                Expr yes = expression(1);
                expect(":");
                e = new Choose(op, e, yes, expression(3));
            } else e = new Binary(op, e, expression(level == 2 ? 2 : level + 1));
        }
        depth--;
        return e;
    }

    private Expr prefix() {
        CToken t = here();
        switch (t.text()) {
            case "+", "-", "!", "~", "*", "&", "++", "--" -> {
                next();
                return new Unary(t, expression(14), false);
            }
            case "sizeof", "_Alignof" -> {
                next();
                if (at("(") && typeStart(tokens.get(pos + 1))) {
                    next();
                    CType type = declarator(spec().type, true).type;
                    expect(")");
                    return new Num(t, U32, t.is("sizeof") ? type.size(t) : type.alignment());
                }
                Expr operand = expression(14);
                if (operand instanceof Name name) {
                    for (Scope scope : scopes) {
                        CType type = scope.objects.get(name.at().text());
                        if (type != null) return new Num(t, U32, t.is("sizeof") ? type.size(t) : type.alignment());
                    }
                }
                return new Unary(t, operand, false);
            }
        }
        Expr expr;
        if (at("(") && typeStart(tokens.get(pos + 1))) {
            next();
            CType cast = declarator(spec().type, true).type;
            expect(")");
            return new Cast(t, cast, expression(14));
        } else if (at("(")) expr = enclosed();
        else if (t.kind() == CToken.Kind.NUMBER) expr = CConstants.literal(next());
        else if (t.kind() == CToken.Kind.CHARACTER) {
            String c = next().unquote();
            if (c.length() != 1 || c.charAt(0) > 255) throw t.error("character", c);
            expr = Num.integer(t, c.charAt(0));
        } else if (t.kind() == CToken.Kind.STRING) {
            var s = new StringBuilder();
            do { s.append(next().unquote()); } while (here().kind() == CToken.Kind.STRING);
            expr = new Text(t, s.toString());
        } else {
            expr = new Name(ident());
            for (Scope scope : scopes) {
                if (scope.objects.containsKey(t.text())) break;
                if (scope.constants.containsKey(t.text())) {
                    expr = Num.integer(t, scope.constants.get(t.text()));
                    break;
                }
            }
        }
        int suffixes = 0;
        while (true) {
            if (++suffixes > 64) throw here().error("limit", "Postfix length");
            CToken token = here();
            if (eat("(")) {
                if (!(expr instanceof Name fn)) throw token.error("unsupported", "Indirect call");
                List<Expr> args = new ArrayList<>();
                if (!at(")")) do {
                    if (args.size() >= 32) throw token.error("limit", "Arguments");
                    args.add(expression(2));
                } while (eat(","));
                expect(")");
                expr = new Call(fn.at(), args);
            } else if (eat("[")) {
                expr = new Index(token, expr, expression(1));
                expect("]");
            } else if (eat(".") || eat("->")) expr = new Member(token, expr, ident());
            else if (eat("++") || eat("--")) expr = new Unary(token, expr, true);
            else return expr;
        }
    }
}
