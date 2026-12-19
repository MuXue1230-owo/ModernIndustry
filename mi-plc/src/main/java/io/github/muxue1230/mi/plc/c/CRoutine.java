package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar;

import java.util.*;

import static io.github.muxue1230.mi.plc.c.CStorage.ObjectRef;
import static io.github.muxue1230.mi.plc.c.CSyntax.*;
import static io.github.muxue1230.mi.plc.c.CType.*;

/** Structured control flow, label resolution, storage duration and object initialization. */
final class CRoutine extends CExpressions {
    private final Function fn;
    private final boolean root;
    private final int exit = label();
    private final Map<String, Integer> labels = new HashMap<>();
    private final Set<String> defined = new HashSet<>();
    private final Map<String, CToken> used = new LinkedHashMap<>();
    private final Deque<Integer> breaks = new ArrayDeque<>(), continues = new ArrayDeque<>();
    private final IdentityHashMap<CSyntax.Label, Integer> cases = new IdentityHashMap<>();
    private Slot result;
    private int staticIndex;

    CRoutine(CCompiler unit, Function fn, boolean root) {
        super(unit);
        this.fn = fn;
        this.root = root;
    }

    Routine lower() {
        var args = new ArrayList<Slot>();
        if (fn.result().object()) {
            result = local(fn.name(), fn.result().pointer()).base();
            args.add(result);
        }
        for (Decl param : fn.params()) {
            boolean byValue = param.type().object();
            var ref = local(param.name(), byValue ? param.type().pointer() : param.type());
            bind(param.name(), byValue ? new ObjectRef(param.type(), null, ref.base()) : ref);
            args.add(ref.base());
        }
        if (fn.variadic()) {
            args.add(hidden("__mi_va_words", U32.pointer()));
            args.add(hidden("__mi_va_count", U32));
        }
        if (!root && fn.result().scalar()) result = local(fn.name(), fn.result()).base();
        for (Statement stmt : fn.body().statements()) lower(stmt);
        used.forEach((name, token) -> {
            if (!defined.contains(name)) throw token.error("undefined_label", name);
        });
        if (result != null && fn.result().scalar()) move(fn.name(), result, new Literal(new Scalar(result.type(), 0)));
        mark(fn.name(), exit);
        return new Routine(root ? "scan" : fn.name().text(), root ? MiIr.Kind.SCAN : MiIr.Kind.FUNCTION,
                args, result, align(peak, 4), code, false);
    }

    private Slot hidden(String id, CType type) {
        var token = new CToken(CToken.Kind.NAME, id, fn.name().at());
        var ref = local(token, type);
        bind(token, ref);
        return ref.base();
    }

    private void bind(CToken name, ObjectRef ref) {
        if (scopes.peek().putIfAbsent(name.text(), ref) != null || unit.parameters.containsKey(name.text()))
            throw name.error("duplicate", name.text());
    }

    private void declare(Decl decl) {
        CToken at = decl.name();
        boolean fixed = decl.storage() != Storage.AUTO;
        ObjectRef ref;
        if (decl.storage() == Storage.EXTERN) {
            ref = unit.globals.get(at.text());
            if (ref == null || !ref.type().matches(decl.type()) || decl.init() != null)
                throw at.error("extern", at.text());
        } else if (fixed) {
            String key = fn.name().text() + "." + at.text() + "." + staticIndex++;
            ref = unit.memory.allocate(at, key, decl.type(), decl.storage() == Storage.RETAIN);
        } else ref = local(at, decl.type());
        bind(at, ref);
        if (decl.init() != null) initialize(ref, decl.init(), fixed);
    }

    private void zero(ObjectRef ref, CToken at) {
        CType type = ref.type();
        int n = type.size(at);
        CType chunk = type.alignment() == 4 ? U32 : type.alignment() == 2 ? U16 : U8;
        for (int i = 0; i < n; i += chunk.width()) move(at, ref.at(chunk, i).base(), integer(at, 0).value());
    }

    void initialize(ObjectRef ref, Initializer init, boolean fixed) {
        CToken at = init.at();
        CType type = ref.type();
        if (type.object() && !fixed && (init instanceof Group || init instanceof Text)) zero(ref, at);
        if (init instanceof Group group) {
            if (type.scalar()) {
                if (group.items().size() != 1) throw at.error("initializer", "One scalar required");
                initialize(ref, group.items().getFirst(), fixed);
                return;
            }
            boolean array = type.kind() == CType.Kind.ARRAY;
            var fields = array ? List.<String>of() : List.copyOf(type.record().members.keySet());
            int i = 0;
            for (var item : group.items()) {
                if (item instanceof Designated d) {
                    if (array != (d.field() == null)) throw d.at().error("initializer", "Designator");
                    i = array ? d.index() : fields.indexOf(d.field());
                    item = d.value();
                }
                if (i < 0 || i >= (array ? type.count() : fields.size())) throw item.at().error("initializer", "Member index");
                ObjectRef part;
                if (array) part = ref.at(type.element(), i * type.element().size(at));
                else {
                    var f = type.record().members.get(fields.get(i));
                    part = ref.at(f.type(), f.offset());
                }
                initialize(part, item, fixed);
                i = !array && type.record().union ? fields.size() : i + 1;
            }
        } else if (init instanceof Text s && type.kind() == CType.Kind.ARRAY) {
            if (type.element().width() != 1 || type.count() < s.content().length())
                throw at.error("initializer", "Byte array too small");
            for (int i = 0; i < s.content().length(); i++) {
                if (s.content().charAt(i) > 255) throw at.error("character", s.content());
                initialize(ref.at(type.element(), i), Num.integer(at, s.content().charAt(i)), fixed);
            }
        } else if (init instanceof Expr e) {
            reset();
            if (!fixed && type.kind() == CType.Kind.RECORD) copy(at, ref, location(e));
            else {
                int before = code.size();
                RValue scalar = convert(at, eval(e), type);
                if (!fixed) write(at, ref, scalar);
                else if (scalar.value() instanceof Literal l && before == code.size()) unit.memory.initialize(ref, l.bits());
                else throw at.error("constant", "Static initializer");
            }
            reset();
        } else throw at.error("initializer", at.text());
    }

    private void lower(Statement stmt) {
        if (stmt == null) return;
        reset();
        var at = stmt.at();
        switch (stmt) {
            case CSyntax.Block block -> {
                int saved = locals;
                scopes.push(new LinkedHashMap<>());
                for (Statement s : block.statements()) lower(s);
                scopes.pop();
                locals = saved;
            }
            case Declarations d -> d.variables().forEach(this::declare);
            case Evaluate expr -> { if (expr.value() != null) eval(expr.value()); }
            case If check -> {
                int other = label(), done = label();
                emit(at, new Branch(truth(at, eval(check.test())).value(), false, other));
                lower(check.yes());
                if (check.no() != null) jump(at, done);
                mark(at, other);
                lower(check.no());
                if (check.no() != null) mark(at, done);
            }
            case Loop loop -> {
                int saved = locals;
                scopes.push(new LinkedHashMap<>());
                int body = label(), step = label(), done = label();
                breaks.push(done);
                continues.push(step);
                lower(loop.init());
                reset();
                mark(at, body);
                emit(at, new Boundary(Reason.LOOP));
                if (!loop.post() && loop.test() != null)
                    emit(at, new Branch(truth(at, eval(loop.test())).value(), false, done));
                lower(loop.body());
                mark(at, step);
                reset();
                if (loop.step() != null) eval(loop.step());
                if (loop.post()) emit(at, new Branch(truth(at, eval(loop.test())).value(), true, body));
                else jump(at, body);
                mark(at, done);
                continues.pop();
                breaks.pop();
                scopes.pop();
                locals = saved;
            }
            case CSyntax.Jump j -> {
                if (at.is("goto")) {
                    used.put(j.label(), at);
                    emit(at, new Boundary(Reason.LOOP));
                    jump(at, labels.computeIfAbsent(j.label(), k -> label()));
                } else {
                    var stack = at.is("break") ? breaks : continues;
                    if (stack.isEmpty()) throw at.error("control", at.text());
                    jump(at, stack.peek());
                }
            }
            case Return r -> {
                if (r.result() != null && fn.result().object()) {
                    copy(at, new ObjectRef(fn.result(), null, result), location(r.result()));
                } else if (r.result() != null) {
                    RValue returned = eval(r.result());
                    if (!fn.result().matches(VOID) || !returned.type().matches(VOID)) {
                        RValue value = convert(at, returned, fn.result());
                        if (result != null) move(at, result, value.value());
                    }
                } else if (!fn.result().matches(VOID)) throw at.error("return", fn.name().text());
                jump(at, exit);
            }
            case Switch sw -> dispatch(sw);
            case CSyntax.Label l -> {
                if (at.is("case") || at.is("default")) {
                    if (!cases.containsKey(l)) throw at.error("control", at.text());
                    mark(at, cases.get(l));
                } else {
                    if (!defined.add(l.name())) throw at.error("duplicate", l.name());
                    mark(at, labels.computeIfAbsent(l.name(), k -> label()));
                }
                lower(l.body());
            }
        }
        reset();
    }

    private void collect(Statement stmt, Map<Integer, Integer> branches) {
        if (stmt == null) return;
        switch (stmt) {
            case CSyntax.Label l -> {
                if (l.at().is("case") || l.at().is("default")) {
                    int id = label();
                    if (branches.putIfAbsent(l.number(), id) != null) throw l.at().error("duplicate", l.name());
                    cases.put(l, id);
                }
                collect(l.body(), branches);
            }
            case CSyntax.Block block -> block.statements().forEach(s -> collect(s, branches));
            case Loop loop -> collect(loop.body(), branches);
            case If c -> { collect(c.yes(), branches); collect(c.no(), branches); }
            default -> { /* Do not descend into nested switches. */ }
        }
    }

    private void dispatch(Switch sw) {
        var at = sw.at();
        var branches = new LinkedHashMap<Integer, Integer>();
        collect(sw.body(), branches);
        var value = eval(sw.test());
        if (!value.type().integer()) throw at.error("integer", "switch");
        var n = convert(at, value, I32);
        int done = label();
        int mark = scratch;
        for (var entry : branches.entrySet()) {
            if (entry.getKey() == null) continue;
            scratch = mark;
            var equal = operation(at, Op.EQ, BOOL, n.value(), integer(at, entry.getKey()).value());
            emit(at, new Branch(equal.value(), true, entry.getValue()));
        }
        jump(at, branches.getOrDefault(null, done));
        breaks.push(done);
        lower(sw.body());
        breaks.pop();
        mark(at, done);
    }
}
