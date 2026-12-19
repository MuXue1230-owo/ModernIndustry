package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.link.BuildException;

import java.util.*;

import static io.github.muxue1230.mi.plc.c.CStorage.ObjectRef;
import static io.github.muxue1230.mi.plc.c.CSyntax.*;
import static io.github.muxue1230.mi.plc.c.CType.*;

/** Freestanding C front end. There is no interpreter: C lowers to the same IR as the PLC languages. */
public final class CCompiler {
    public record Result(MiIr ir, Map<String, String> headers) {}

    final Unit unit;
    final CStorage memory;
    final Map<String, Double> parameters;
    final Map<String, ObjectRef> globals = new LinkedHashMap<>();
    final Map<String, Function> needed = new LinkedHashMap<>();
    final Set<String> assembly;
    private final ArrayDeque<Function> pending = new ArrayDeque<>();
    private final List<MiIr.Routine> routines = new ArrayList<>();
    private final Function entry;
    int operations;

    public static Result compile(Target target, String source, IoCatalog catalog, Map<String, Double> parameters,
                                 Map<String, String> headers) {
        return compile(target, source, catalog, parameters, headers, Set.of());
    }

    public static Result compile(Target target, String source, IoCatalog catalog, Map<String, Double> parameters,
                                 Map<String, String> headers, Set<String> assembly) {
        var all = new LinkedHashMap<>(CHeaders.standard());
        var shared = new TreeMap<String, String>();
        var local = new TreeMap<String, String>();
        headers.forEach((k, v) -> (k.contains(":") ? shared : local).put(k, v));
        var project = CProject.unpack(CHeaders.normalize(source));
        project.local().forEach((path, text) -> {
            String other = local.putIfAbsent(path, text);
            if (other != null && !CHeaders.normalize(other).equals(text)) throw new BuildException("c.duplicate", path);
        });
        all.putAll(CHeaders.combine(shared, local));
        var cpp = new CPreprocessor(target, all);
        try {
            var tokens = cpp.process(project.source());
            Unit unit = new CParser(tokens, cpp.period).parse();
            var digests = new LinkedHashMap<String, String>();
            for (String name : cpp.used) digests.put(name, CHeaders.digest(all.get(name)));
            var compiler = new CCompiler(unit, catalog, parameters, assembly);
            return new Result(compiler.lower(), Collections.unmodifiableMap(digests));
        } catch (StackOverflowError error) {
            throw new BuildException("c.limit", "Nested declarations or expressions");
        }
    }

    private CCompiler(Unit unit, IoCatalog catalog, Map<String, Double> parameters, Set<String> assembly) {
        this.unit = unit;
        this.memory = new CStorage(catalog);
        this.parameters = parameters;
        this.assembly = assembly;
        Function main = unit.functions().get("main"), scan = unit.functions().get("scan");
        if (main != null && main.body() == null) main = null;
        if (scan != null && scan.body() == null) scan = null;
        if (main == null && scan == null) throw new BuildException("c.entry", "void scan(void) / int main(void)");
        entry = main != null ? main : scan;
        if (main != null && scan != null || !entry.params().isEmpty() || entry.variadic()
                || !entry.result().matches(VOID) && (main == null || !entry.result().matches(I32)))
            throw entry.name().error("entry", "void scan(void) / int main(void)");
    }

    private MiIr lower() {
        var globalInit = new CRoutine(this, entry, true);
        for (Decl decl : unit.variables()) {
            if (decl.storage() == Storage.EXTERN && decl.init() == null) continue;
            String name = decl.name().text();
            if (globals.containsKey(name) || unit.functions().containsKey(name) || parameters.containsKey(name))
                throw decl.name().error("duplicate", name);
            var ref = memory.allocate(decl.name(), name, decl.type(), decl.storage() == Storage.RETAIN);
            globals.put(name, ref);
            if (decl.init() != null) globalInit.initialize(ref, decl.init(), true);
        }
        for (Decl decl : unit.variables()) {
            if (decl.storage() == Storage.EXTERN && (!globals.containsKey(decl.name().text())
                    || !globals.get(decl.name().text()).type().matches(decl.type())))
                throw decl.name().error("extern", decl.name().text());
        }
        require(entry);
        // Assembly modules can also call externally visible C definitions.
        if (!assembly.isEmpty()) for (Function fn : unit.functions().values()) {
            if (fn != entry && fn.body() != null && fn.name().at().source().equals("program.c")) require(fn);
        }
        while (!pending.isEmpty()) {
            Function fn = pending.remove();
            routines.add(new CRoutine(this, fn, fn == entry).lower());
        }
        return memory.program(unit.ticks(), routines);
    }

    void require(Function fn) {
        if (fn == entry && !needed.isEmpty()) {
            throw fn.name().error("entry", "Scan entry is not a callable subroutine");
        }
        if (needed.putIfAbsent(fn.name().text(), fn) == null) {
            if (needed.size() > 256) throw fn.name().error("limit", "Functions");
            if (fn.body() != null) pending.add(fn);
            else if (!assembly.contains(fn.name().text())) throw fn.name().error("extern", fn.name().text());
        }
    }
}
