package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;
import io.github.muxue1230.mi.plc.frontend.PlcLexer.Kind;
import io.github.muxue1230.mi.plc.frontend.PlcLexer.Token;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 可编程控制器的程序（主规格 5.4）：同一份文本里可以混写梯形图（LD）、功能块图（FBD）和顺序功能图（SFC），一行一个网络。
 * <pre>
 * SCAN 4                                  # 扫描周期（tick，1–20），默认 4
 * VAR 设定温度 := 300                      # 变量初值（可选）
 *
 * # 梯形图：触点串联直接写，并联用 ( … | … )；-> 后面是线圈和功能块
 * ([启动] | [运行]) [/停止] [/故障.Q] -> (运行) (泵.run)
 * [罐.level &lt; 1000] -> {TON 补水延时 PT := 5s}
 * [补水延时.Q] -> (S 补水) (进水阀.open := 100)
 *
 * # 功能块图：目标 := 表达式 / 功能块
 * 温控 := PID(PV := 锅炉, SP := 设定温度, KP := 2, KI := 0.1)
 * 燃料阀.open := 温控.OUT
 * 故障 := ALARM(IN := 锅炉 > 450, ACK := 复位按钮)
 *
 * # 顺序功能图：STEP 名字 [INITIAL] : 动作; 动作      TRANS 源 -> 目标 : 条件
 * STEP 进料 INITIAL : 进料阀.open := 100
 * STEP 加热 : 加热器.run := 1
 * TRANS 进料 -> 加热 : 罐.level >= 8000
 * TRANS 加热 -> 进料 : 加热.T >= 30s
 * </pre>
 * 名字是数据网络上设备的标签（读设备读数、写 .run / .open / .recipe），或者 PLC 自己的变量；功能块实例的输出用「实例.输出」读。
 */
public class ParsedProgram {
    public static final int MAX_INSTRUCTIONS = 256;
    /** 工厂中控（T6）的指令上限。 */
    public static final int MAX_INSTRUCTIONS_CENTRAL = 1024;
    public static final int DEFAULT_SCAN = 4;

    // ---------------- 表达式 ----------------

    public sealed interface Expr permits Num, Str, Ref, Unary, Binary, Fn, UserCallExpr {}

    public record Num(double value) implements Expr {}

    public record Str(String value) implements Expr {}

    /** 自定义函数调用表达式（M5c）：支持位置参数与命名参数。 */
    public record UserCallExpr(String name, List<Expr> positionalArgs, Map<String, Expr> namedArgs) implements Expr {}

    /** 数组下标范围 0 … ARRAY_SIZE-1（每个数组最多 64 个元素，只存在 PLC 内存里）。 */
    public static final int ARRAY_SIZE = 64;

    /**
     * 名字引用；field 为空表示读主值。index 不为空时是数组元素 {@code 名字[下标]}：
     * 数组只在 PLC 内存里，不用声明，下标运行时取整，越界会停机报故障。
     */
    public record Ref(String name, String field, Expr index) implements Expr {
        public Ref(String name, String field) {
            this(name, field, null);
        }

        /** 静态的名字，数组元素显示成 名字[下标表达式]。 */
        public String key() {
            if (index != null) return name + "[" + Parser.label(index) + "]";
            return field == null ? name : name + "." + field;
        }

        @Override
        public String toString() {
            return key();
        }
    }

    public record Unary(String op, Expr e) implements Expr {}

    public record Binary(String op, Expr a, Expr b) implements Expr {}

    /** 内建函数（MIN、MAX、LIMIT……）。 */
    public record Fn(String name, List<Expr> args) implements Expr {}

    public record Arg(String name, Expr value) {}

    // ---------------- 语句 ----------------

    public sealed interface Stmt permits Assign, Act, FbCall, UserFbCall, Rung, If, Case, For, While, Repeat, Exit, Return, Yield, TaskCtrl {}

    /** 后台任务主动让出本扫描剩余预算（M5d）；周期任务中为空操作。 */
    public record Yield() implements Stmt {}

    /** 启停后台任务：START(任务) / STOP(任务)（M5d）。 */
    public record TaskCtrl(String verb, String taskName) implements Stmt {}

    /** 跨扫描后台任务定义（M5d，规格 §3.6.4）。 */
    public record TaskDef(String name, boolean continuous, Expr trigger, int timeoutScans,
                          List<Stmt> body, int bodyCost) {}

    /** 自定义功能块调用语句（M5c）：ST {@code inst(pv := ...)} / FBD {@code inst := MyFb(...)} / 梯形图 {@code {MyFb inst ...}}。 */
    public record UserFbCall(String instance, String fbType, List<Expr> positionalArgs, Map<String, Expr> namedArgs) implements Stmt {}

    /** 自定义函数定义（M5c）：局部栈帧、不跨调用保留。 */
    public record FuncDef(String name, List<String> inputs, List<String> locals, Map<String, Double> initialLocals,
                          List<Stmt> body, int bodyCost, boolean externalRom) {}

    /** 自定义功能块定义（M5c）：有状态实例，字段常驻 RAM。 */
    public record FbDef(String name, List<String> inputs, List<String> outputs, List<String> stateVars,
                        Map<String, Double> initialStates, List<Stmt> body, int bodyCost, boolean externalRom) {
        public int fieldCount() {
            return inputs.size() + outputs.size() + stateVars.size();
        }
    }

    /** {@code #@use} 解析结果：source 为库源码，externalRom 为真表示来自中控库 ROM（不重复计入主 ROM 容量，D32）。 */
    public record LibrarySource(String source, boolean externalRom) {}

    /** The external ROM can be selected by slot, package name or exported symbol. */
    public static boolean matchesLibrary(String source, String reference) {
        if (source.isEmpty() || reference == null || reference.isBlank()) return false;
        String ref = reference.strip();
        if (ref.equalsIgnoreCase("rom") || ref.equalsIgnoreCase("lib") || ref.equalsIgnoreCase("library")) return true;
        String name = ProgramText.parse(source).name();
        String prefix = ref.contains("/") ? ref.substring(0, ref.indexOf('/')) : ref;
        if (!name.isEmpty() && (ref.equalsIgnoreCase(name) || prefix.equalsIgnoreCase(name))) return true;
        String symbol = ref.substring(ref.lastIndexOf('/') + 1);
        if (symbol.isEmpty()) return false;
        for (String raw : source.lines().toList()) {
            String[] parts = stripComment(raw).strip().split("\\s+");
            if (parts.length >= 2 && (parts[0].equalsIgnoreCase("FUNCTION") || parts[0].equalsIgnoreCase("FUNCTION_BLOCK"))
                    && parts[1].replace(":", "").replace(";", "").equalsIgnoreCase(symbol)) return true;
        }
        return false;
    }

    // ---- 结构化文本（ST）：跨行的块语句 ----

    /** IF … THEN … ELSIF … ELSE … END_IF：conditions 与 bodies 一一对应。 */
    public record If(List<Expr> conditions, List<List<Stmt>> bodies, List<Stmt> otherwise) implements Stmt {}

    public record Range(double lo, double hi) {}

    public record CaseArm(List<Range> labels, List<Stmt> body) {}

    /** CASE 选择 OF 1: … 2..5, 8: … ELSE … END_CASE（选择值取整后比较）。 */
    public record Case(Expr selector, List<CaseArm> arms, List<Stmt> otherwise) implements Stmt {}

    /** FOR 变量 := 起 TO 止 [BY 步长] DO … END_FOR；bodyCost 是循环体每轮的指令数（运行时按轮计入预算）。 */
    public record For(Ref variable, Expr from, Expr to, Expr by, List<Stmt> body, int bodyCost) implements Stmt {}

    public record While(Expr condition, List<Stmt> body, int bodyCost) implements Stmt {}

    public record Repeat(List<Stmt> body, Expr until, int bodyCost) implements Stmt {}

    /** 跳出最内层循环。 */
    public record Exit() implements Stmt {}
    /** A bare RETURN keeps the current result. Only functions may supply an expression. */
    public record Return(Expr value) implements Stmt {}

    public enum AssignKind { NORMAL, SET, RESET }

    public record Assign(Ref target, Expr value, AssignKind kind) implements Stmt {}

    /** 设备动作：START / STOP / VALVE / SIGNAL / RECIPE。 */
    public record Act(String verb, String target, Expr value) implements Stmt {}

    /** 功能块调用：实例名、类型、参数（按名字）。 */
    public record FbCall(String instance, String type, Map<String, Expr> args) implements Stmt {}

    /** 梯形图的一级（rung）：条件 + 输出。 */
    public record Rung(Contact condition, List<Out> outputs) implements Stmt {}

    public sealed interface Contact permits Series, Parallel, Element {}

    public record Series(List<Contact> items) implements Contact {}

    public record Parallel(List<Contact> branches) implements Contact {}

    /**
     * 一个触点。kind：NO 常开、NC 常闭、P 上升沿、N 下降沿；edgeKey 是沿触点记住上次状态的内部变量名。
     */
    public record Element(String kind, Expr expr, String label, String edgeKey) implements Contact {}

    /** 梯形图输出。kind：COIL、NCOIL、SET、RESET、MOVE（条件成立时赋值）、ACT（动作）、FB（内置功能块）、USER_FB（自定义功能块）。 */
    public record Out(String kind, Ref target, Expr value, Act act, FbCall fb,
                      UserFbCall userFb) {
        public Out(String kind, Ref target, Expr value, Act act, FbCall fb) {
            this(kind, target, value, act, fb, null);
        }
    }

    // ---------------- 顺序功能图 ----------------

    public record Step(String name, boolean initial, List<Stmt> actions) {}

    public record Transition(String from, String to, Expr condition) {}

    /** 一个网络：一条语句（含它在源码里的行号，图形显示用）。 */
    public record Network(int line, Stmt stmt) {}

    /** 声明式数组规格（规格 §3.6.5 / D25）：lo..hi 闭区间，占 hi - lo + 1 格 RAM。 */
    public record ArrayDecl(int lo, int hi) {
        public int size() { return hi - lo + 1; }
    }

    private final List<Network> networks;
    private final List<Step> steps;
    private final List<Transition> transitions;
    private final Map<String, Double> initial;
    private final Set<String> written;
    private final Map<String, ArrayDecl> arrays;
    private final Map<String, FuncDef> functions;
    private final Map<String, FbDef> functionBlocks;
    private final Map<String, String> fbInstances;
    private final List<TaskDef> tasks;
    private final List<String> unresolvedUses;
    private final boolean usesExternalRom;
    private final String programHash;
    private final int staticRamCells;
    private final List<PlcDiagnostic> diagnostics;
    private final int scanTicks;
    private final int cost;
    private final int mainCost;
    private final SourceInfo sourceInfo;

    // 编译器按声明顺序分配子程序入口和静态槽。Map.copyOf 不保证遍历顺序。
    private static <K, V> Map<K, V> freeze(Map<K, V> entries) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    }

    private ParsedProgram(List<Network> networks, List<Step> steps, List<Transition> transitions, Map<String, Double> initial,
                       Set<String> written, Map<String, ArrayDecl> arrays,
                       Map<String, FuncDef> functions, Map<String, FbDef> functionBlocks, Map<String, String> fbInstances,
                       List<TaskDef> tasks, List<String> unresolvedUses, boolean usesExternalRom, String programHash,
                       int staticRamCells, List<PlcDiagnostic> diagnostics, int scanTicks, int cost, int mainCost, SourceInfo sourceInfo) {
        this.networks = List.copyOf(networks);
        this.steps = List.copyOf(steps);
        this.transitions = List.copyOf(transitions);
        this.initial = freeze(initial);
        this.written = Collections.unmodifiableSet(new LinkedHashSet<>(written));
        this.arrays = freeze(arrays);
        this.functions = freeze(functions);
        this.functionBlocks = freeze(functionBlocks);
        this.fbInstances = freeze(fbInstances);
        this.tasks = List.copyOf(tasks);
        this.unresolvedUses = List.copyOf(unresolvedUses);
        this.usesExternalRom = usesExternalRom;
        this.programHash = programHash;
        this.staticRamCells = staticRamCells;
        this.diagnostics = List.copyOf(diagnostics);
        this.scanTicks = scanTicks;
        this.cost = cost;
        this.mainCost = mainCost;
        this.sourceInfo = sourceInfo;
    }

    /** 供游戏侧适配旧入口。各表在构造时已冻结。 */
    protected ParsedProgram(ParsedProgram program) {
        this(program.networks, program.steps, program.transitions, program.initial, program.written,
                program.arrays, program.functions, program.functionBlocks, program.fbInstances, program.tasks,
                program.unresolvedUses, program.usesExternalRom, program.programHash, program.staticRamCells,
                program.diagnostics, program.scanTicks, program.cost, program.mainCost, program.sourceInfo);
    }

    public static final ParsedProgram EMPTY = new ParsedProgram(List.of(), List.of(), List.of(), Map.of(), Set.of(), Map.of(),
            Map.of(), Map.of(), Map.of(), List.of(), List.of(), false, "0", 0, List.of(), DEFAULT_SCAN, 0, 0, SourceInfo.EMPTY);

    public SourceInfo sourceInfo() { return sourceInfo; }
    public List<Network> networks() { return networks; }
    public List<Step> steps() { return steps; }
    public List<Transition> transitions() { return transitions; }
    public Map<String, Double> initialValues() { return initial; }
    /** 程序里写过的名字（PLC 自己的变量、功能块实例、步）：读它们不去找设备。 */
    public Set<String> written() { return written; }
    /** 所有数组（含声明式数组与未声明但访问过的 64 格老式数组）。 */
    public Map<String, ArrayDecl> arrays() { return arrays; }
    /** 自定义函数定义表（按规范大写名索引）。 */
    public Map<String, FuncDef> functions() { return functions; }
    /** 自定义功能块定义表（按规范大写名索引）。 */
    public Map<String, FbDef> functionBlocks() { return functionBlocks; }
    /** 已声明的自定义功能块实例：实例名 → 功能块类型名（大写）。 */
    public Map<String, String> fbInstances() { return fbInstances; }
    /** 跨扫描后台任务定义列表（M5d）。 */
    public List<TaskDef> tasks() { return tasks; }
    /** 未解析到的 {@code #@use} 引用列表（用于区分缺少库 ROM 的硬件故障）。 */
    public List<String> unresolvedUses() { return unresolvedUses; }
    /** 是否引用了中控库 ROM 里的定义。 */
    public boolean usesExternalRom() { return usesExternalRom; }
    /** 源码稳定哈希（程序修改时用于复位挂起中的后台任务）。 */
    public String programHash() { return programHash; }
    /** 静态占用的 RAM 格数（标量变量 + 全部数组元素 + 功能块实例字段）。 */
    public int staticRamCells() { return staticRamCells; }
    public List<PlcDiagnostic> diagnostics() { return diagnostics; }
    public int scanTicks() { return scanTicks; }
    /** 占用主 ROM 的指令数（顶层代码 + 本程序和程序库内联的函数/功能块定义 + 后台任务体，不含中控库 ROM）。 */
    public int cost() { return cost; }
    /** 顶层周期任务基础扫描指令数（不含函数/功能块/后台任务定义体）。 */
    public int mainCost() { return mainCost; }
    public boolean isEmpty() { return networks.isEmpty() && steps.isEmpty() && functions.isEmpty() && functionBlocks.isEmpty() && tasks.isEmpty(); }

    // ---------------- 功能块与函数表 ----------------

    /** 功能块类型 → 能流接的主输入（梯形图里写成 {类型 实例 …} 时）。 */
    public static final Map<String, String> FB_TYPES = Map.ofEntries(
            Map.entry("TON", "IN"), Map.entry("TOF", "IN"), Map.entry("TP", "IN"),
            Map.entry("CTU", "CU"), Map.entry("CTD", "CD"), Map.entry("CTUD", "CU"),
            Map.entry("R_TRIG", "CLK"), Map.entry("F_TRIG", "CLK"), Map.entry("SR", "S1"), Map.entry("RS", "S"),
            Map.entry("PID", "EN"), Map.entry("ALARM", "IN"), Map.entry("RAMP", "EN"), Map.entry("AVG", "EN"),
            Map.entry("CALL", "EN"));

    /** 内建函数 → 参数个数（-1 不限，至少 1）。 */
    public static final Map<String, Integer> FUNCTIONS = Map.ofEntries(
            Map.entry("MIN", -1), Map.entry("MAX", -1), Map.entry("LIMIT", 3), Map.entry("ABS", 1), Map.entry("SQRT", 1),
            Map.entry("SEL", 3), Map.entry("MUX", -1), Map.entry("ROUND", 1), Map.entry("FLOOR", 1), Map.entry("CEIL", 1),
            Map.entry("IF", 3), Map.entry("SCALE", 5),
            Map.entry("LEN", 1), Map.entry("CONCAT", -1), Map.entry("LEFT", 2), Map.entry("RIGHT", 2),
            Map.entry("MID", 3), Map.entry("FIND", 2), Map.entry("CODE_AT", 2), Map.entry("CHR", 1),
            Map.entry("REAL_TO_INT", 1), Map.entry("INT_TO_REAL", 1),
            Map.entry("ARR_SUM", 3), Map.entry("ARR_FIND", 4), Map.entry("ARR_COPY", 5));

    // ---------------- 解析 ----------------

    @FunctionalInterface
    public interface LibraryResolver {
        /** 返回该次编译使用的只读源码快照。缺库返回 null。 */
        LibrarySource resolve(String name);
    }

    public static ParsedProgram compile(String source) {
        return compile(source, ref -> null);
    }

    public static ParsedProgram compile(String source, LibraryResolver resolver) {
        String raw = source == null ? "" : source;
        SourceUnit main = new SourceUnit("", raw, false);
        var imports = new StLibraries(resolver);
        imports.load(raw);
        var libraries = imports.units;
        boolean external = libraries.stream().anyMatch(lib -> lib.external);
        Builder b = new Builder(imports.missing, external, hash64(main.stripped));
        b.diagnostics.addAll(imports.diagnostics);
        b.locations.putAll(imports.missingLocations);
        // 预扫所有函数名，支持前向调用。库仅导入函数与功能块。
        libraries.forEach(b::prescanDefs);
        b.prescanDefs(main);
        for (SourceUnit lib : libraries) b.parseSource(lib, true);
        b.parseSource(main, false);
        return b.build();
    }

    /** Directly adapt the basic controller's left-associative rules, keeping the original line numbers. */
    public static ParsedProgram basic(String source, int ticks) {
        if (ticks < 1 || ticks > 20) throw new IllegalArgumentException("scan period");
        var basic = BasicProgram.parse(source);
        var builder = new Builder(List.of(), false, hash64(source));
        builder.scan = ticks;
        builder.diagnostics.addAll(basic.diagnostics());
        for (var rule : basic.rules()) {
            Expr result = null;
            var guards = new ArrayList<Expr>();
            var skip = new ArrayList<List<Stmt>>();
            for (var clause : rule.condition()) {
                var term = clause.term();
                int dot = term.sensor().indexOf('.');
                Ref ref = dot <= 0 ? new Ref(term.sensor(), null)
                        : new Ref(term.sensor().substring(0, dot), term.sensor().substring(dot + 1).toUpperCase(Locale.ROOT));
                // An absent sensor skips this rule, including ELSE. Independent rules still run.
                String key = ref.field() == null ? ref.name() : ref.name() + "." + ref.field();
                guards.add(new Unary("NOT", new Ref(key, "$VALID")));
                skip.add(List.of());
                Expr test = new Binary(term.op() == BasicProgram.Op.NE ? "<>" : term.op().symbol,
                        ref, new Num(term.value()));
                result = result == null ? test : new Binary(clause.and() ? "AND" : "OR", result, test);
            }
            var conditional = new If(List.of(result), List.of(rule.then().stream().map(ParsedProgram::basicAction).toList()),
                    rule.otherwise().stream().map(ParsedProgram::basicAction).toList());
            var guarded = new If(List.copyOf(guards), List.copyOf(skip), List.of(conditional));
            builder.locations.put(guarded, basic.at(rule.line()));
            builder.locations.put(conditional, basic.at(rule.line()));
            builder.networks.add(new Network(rule.line(), guarded));
        }
        return builder.build();
    }

    private static Stmt basicAction(BasicProgram.Action action) {
        if (action.verb() == BasicProgram.Verb.REPLACE) {
            return new Assign(new Ref(action.target(), action.arg().toUpperCase(Locale.ROOT) + ".REPLACE"),
                    new Num(1), AssignKind.NORMAL);
        }
        return new Act(action.verb().name(), action.target(), new Num(action.value()));
    }

    private static String hash64(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return Long.toHexString(h);
    }

    public static String stripComment(String line) {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
                continue;
            }
            if (c == '"' || c == '\'') quote = c;
            if (c == '#' || (c == '/' && i + 1 < line.length() && line.charAt(i + 1) == '/')) return line.substring(0, i);
        }
        return line;
    }

    private static final class Builder {
        final List<Network> networks = new ArrayList<>();
        final List<Step> steps = new ArrayList<>();
        final List<Transition> transitions = new ArrayList<>();
        final Map<String, Double> initial = new LinkedHashMap<>();
        final Set<String> written = new LinkedHashSet<>();
        final Map<String, ArrayDecl> declaredArrays = new LinkedHashMap<>();
        final Set<String> accessedArrays = new LinkedHashSet<>();
        final Set<String> knownFunctions = new LinkedHashSet<>();
        final Set<String> knownFbs = new LinkedHashSet<>();
        final Map<String, FuncDef> functions = new LinkedHashMap<>();
        final Map<String, FbDef> functionBlocks = new LinkedHashMap<>();
        final Map<String, String> fbInstances = new LinkedHashMap<>();
        final List<TaskDef> tasks = new ArrayList<>();
        final List<String> unresolvedUses;
        final boolean usesExternalRom;
        final String programHash;
        final List<PlcDiagnostic> diagnostics = new ArrayList<>();
        boolean inVarBlock;
        String varSection = "VAR"; // VAR / VAR_INPUT / VAR_OUTPUT
        int scan = DEFAULT_SCAN;
        int edges;
        int cost;
        int mainCost;
        boolean parsingDefsOnly;
        boolean currentExternalRom;

        /** 当前正在解析的 FUNCTION 或 FUNCTION_BLOCK 定义；null 表示不在其中。 */
        DefBuilder activeDef;
        /** 当前正在解析的 TASK 后台任务定义；null 表示不在其中。 */
        TaskBuilder activeTask;

        static final class TaskBuilder {
            final String name;
            final boolean continuous;
            final Expr trigger;
            final int timeoutScans;
            final int line;
            final int startCost;
            final List<Stmt> body = new ArrayList<>();

            TaskBuilder(String name, boolean continuous, Expr trigger, int timeoutScans, int line, int startCost) {
                this.name = name;
                this.continuous = continuous;
                this.trigger = trigger;
                this.timeoutScans = timeoutScans;
                this.line = line;
                this.startCost = startCost;
            }
        }

        static final class DefBuilder {
            final boolean isFb;
            final String name;
            final String key;
            final int line;
            final int startCost;
            final boolean externalRom;
            final List<String> inputs = new ArrayList<>();
            final List<String> outputs = new ArrayList<>();
            final List<String> locals = new ArrayList<>();
            final Map<String, Double> inits = new LinkedHashMap<>();
            final List<Stmt> body = new ArrayList<>();

            DefBuilder(boolean isFb, String name, int line, int startCost, boolean externalRom) {
                this.isFb = isFb;
                this.name = name;
                this.key = name.toUpperCase(Locale.ROOT);
                this.line = line;
                this.startCost = startCost;
                this.externalRom = externalRom;
            }
        }

        Builder(List<String> unresolvedUses, boolean usesExternalRom, String programHash) {
            this.unresolvedUses = unresolvedUses;
            this.usesExternalRom = usesExternalRom;
            this.programHash = programHash;
        }

        private final Set<String> declaredRoutines = new LinkedHashSet<>();

        void prescanDefs(SourceUnit unit) {
            for (SourceUnit.Line line : unit.lines) {
                if (line.text().isEmpty()) continue;
                try {
                    List<Token> toks = PlcLexer.lex(line);
                    if (toks.size() >= 2 && toks.get(0).kind() == Kind.ID && toks.get(1).kind() == Kind.ID) {
                        String kw = toks.get(0).text().toUpperCase(Locale.ROOT);
                        String nm = toks.get(1).text().toUpperCase(Locale.ROOT);
                        if ((kw.equals("FUNCTION") || kw.equals("FUNCTION_BLOCK")) && !declaredRoutines.add(nm)) {
                            Token token = toks.get(1);
                            diagnostics.add(line.diagnostic(token.col(), token.end(), "mi.error.st_duplicate_routine", token.text()));
                        }
                        if (kw.equals("FUNCTION")) knownFunctions.add(nm);
                        else if (kw.equals("FUNCTION_BLOCK")) knownFbs.add(nm);
                    }
                } catch (IllegalArgumentException ignored) {}
            }
        }

        private SourceUnit.Line currentLine;
        private Token statementStart;
        private int varStart;
        private SourceInfo.Span taskStart;
        private boolean retain;
        private final List<SourceInfo.Declaration> declarations = new ArrayList<>();
        private final IdentityHashMap<Object, SourceInfo.Span> locations = new IdentityHashMap<>();

        private SourceInfo.Span span(Token start, Token last) {
            int column = currentLine.column(start.col());
            int end = last.end() > start.col() ? currentLine.column(last.end() - 1) + 1 : column;
            return new SourceInfo.Span(currentLine.source(), currentLine.number(), column, end);
        }

        private void declare(Token name, String type, ArrayDecl bounds, double initial) {
            declare(name, type, bounds, initial, null);
        }

        private void declare(Token name, String type, ArrayDecl bounds, double initial, SourceInfo.Text text) {
            SourceInfo.Role role = activeDef == null ? SourceInfo.Role.GLOBAL : switch (varSection) {
                case "VAR_INPUT" -> SourceInfo.Role.INPUT;
                case "VAR_OUTPUT" -> SourceInfo.Role.OUTPUT;
                default -> SourceInfo.Role.LOCAL;
            };
            declarations.add(new SourceInfo.Declaration(activeDef == null ? "" : activeDef.key, role,
                    name.text(), type, bounds, initial, retain, span(name, name), text));
        }

        private void varHeader(Parser p) {
            Token header = p.next();
            retain = header.is("VAR_RETAIN");
            if (header.is("VAR") && p.peek().is("RETAIN") && !p.peek(1).sym(":=")
                    && !p.peek(1).sym(":") && !p.peek(1).sym(",")) {
                p.next();
                retain = true;
            }
            varSection = retain ? "VAR" : header.text().toUpperCase(Locale.ROOT);
        }

        private record StepRef(String name, SourceUnit.Line line, Token token, String code) {}
        private final List<StepRef> stepRefs = new ArrayList<>();
        private SourceUnit.Line firstStep;

        void parseSource(SourceUnit unit, boolean defsOnly) {
            parsingDefsOnly = defsOnly;
            currentExternalRom = unit.external;
            for (SourceUnit.Line line : unit.lines) {
                if (line.text().isEmpty()) continue;
                currentLine = line;
                try {
                    line(line.number(), new Parser(PlcLexer.lex(line), this));
                } catch (SyntaxException e) {
                    diagnostics.add(e.diagnostic());
                }
            }
            // 一个损坏的库不能把未闭合的块带进另一个库或主程序。
            for (Frame f : blocks) report(unit, f.line, "mi.error.st_unclosed", f.kind, f.endWord());
            blocks.clear();
            if (activeDef != null) {
                String kind = activeDef.isFb ? "FUNCTION_BLOCK" : "FUNCTION";
                report(unit, activeDef.line, "mi.error.st_unclosed", kind, "END_" + kind);
                activeDef = null;
            }
            if (activeTask != null) {
                report(unit, activeTask.line, "mi.error.st_unclosed", "TASK", "END_TASK");
                activeTask = null;
            }
            if (inVarBlock) report(unit, varStart, "mi.error.st_unclosed", "VAR", "END_VAR");
            inVarBlock = false;
        }

        private void report(SourceUnit unit, int number, String code, String... args) {
            SourceUnit.Line line = unit.lines.get(number - 1);
            int start = line.text().length() - line.text().stripLeading().length();
            diagnostics.add(new PlcDiagnostic(line.source(), number, line.column(start),
                    line.column(line.text().length()), code, List.of(args)));
        }

        /** 还没写完的 ST 块（IF / CASE / FOR / WHILE / REPEAT），最内层在栈顶。 */
        final java.util.ArrayDeque<Frame> blocks = new java.util.ArrayDeque<>();

        void line(int no, Parser p) {
            Token t = p.peek();
            statementStart = t;
            if (inVarBlock) {
                parseVarDecls(p);
                return;
            }
            if (t.is("FUNCTION") && activeDef == null && blocks.isEmpty()) {
                p.next();
                String name = p.ident();
                String returns = p.accept(":") ? p.ident() : "REAL";
                SourceInfo.Text text = p.textType(returns, false);
                p.accept(";");
                p.end();
                activeDef = new DefBuilder(false, name, no, cost, currentExternalRom);
                declarations.add(new SourceInfo.Declaration(activeDef.key, SourceInfo.Role.RESULT, name,
                        returns, null, 0, false, span(p.t.get(1), p.t.get(1)), text));
                knownFunctions.add(activeDef.key);
                return;
            }
            if (t.is("FUNCTION_BLOCK") && activeDef == null && blocks.isEmpty()) {
                p.next();
                String name = p.ident();
                p.accept(";");
                p.end();
                activeDef = new DefBuilder(true, name, no, cost, currentExternalRom);
                knownFbs.add(activeDef.key);
                return;
            }
            if (t.is("END_FUNCTION") && activeDef != null && !activeDef.isFb) {
                p.next();
                p.accept(";");
                p.end();
                if (!blocks.isEmpty()) throw err("mi.error.st_unclosed", blocks.peek().kind, blocks.peek().endWord());
                int defCost = Math.max(1, cost - activeDef.startCost);
                if (activeDef.externalRom) cost = activeDef.startCost; // 库 ROM 不占主 ROM 容量（D32）
                functions.put(activeDef.key, new FuncDef(activeDef.name, List.copyOf(activeDef.inputs),
                        List.copyOf(activeDef.locals), freeze(activeDef.inits), List.copyOf(activeDef.body), defCost, activeDef.externalRom));
                activeDef = null;
                return;
            }
            if (t.is("END_FUNCTION_BLOCK") && activeDef != null && activeDef.isFb) {
                p.next();
                p.accept(";");
                p.end();
                if (!blocks.isEmpty()) throw err("mi.error.st_unclosed", blocks.peek().kind, blocks.peek().endWord());
                int defCost = Math.max(1, cost - activeDef.startCost);
                if (activeDef.externalRom) cost = activeDef.startCost; // 库 ROM 不占主 ROM 容量（D32）
                functionBlocks.put(activeDef.key, new FbDef(activeDef.name, List.copyOf(activeDef.inputs),
                        List.copyOf(activeDef.outputs), List.copyOf(activeDef.locals), freeze(activeDef.inits),
                        List.copyOf(activeDef.body), defCost, activeDef.externalRom));
                activeDef = null;
                return;
            }
            if (t.is("TASK") && activeDef == null && activeTask == null && blocks.isEmpty() && !parsingDefsOnly) {
                p.next();
                String name = p.ident();
                p.expect(":");
                p.expectWord("BACKGROUND");
                boolean continuous = false;
                Expr trigger = null;
                int timeout = 0;
                while (p.peek().kind() != Kind.END && !p.peek().sym(";")) {
                    if (p.acceptWord("CONTINUOUS")) {
                        continuous = true;
                    } else if (p.acceptWord("ON")) {
                        trigger = p.expr();
                    } else if (p.acceptWord("TIMEOUT")) {
                        p.expect(":=");
                        timeout = Math.max(1, (int) Math.round(p.number()));
                    } else {
                        throw error(p.peek(), "mi.error.st_unexpected", p.peek());
                    }
                }
                p.accept(";");
                p.end();
                for (TaskDef existing : tasks) {
                    if (existing.name().equalsIgnoreCase(name)) throw error(p.t.get(1), "mi.error.duplicate_task", name);
                }
                written.add(name);
                taskStart = span(p.t.get(1), p.t.get(1));
                activeTask = new TaskBuilder(name, continuous, trigger, timeout, no, cost);
                return;
            }
            if (t.is("END_TASK") && activeTask != null) {
                p.next();
                p.accept(";");
                p.end();
                if (!blocks.isEmpty()) throw err("mi.error.st_unclosed", blocks.peek().kind, blocks.peek().endWord());
                int bodyCost = Math.max(1, cost - activeTask.startCost);
                tasks.add(new TaskDef(activeTask.name, activeTask.continuous, activeTask.trigger, activeTask.timeoutScans,
                        List.copyOf(activeTask.body), bodyCost));
                locations.put(tasks.getLast(), taskStart);
                activeTask = null;
                return;
            }
            if (parsingDefsOnly && activeDef == null) {
                // 库源码里在定义块之外的语句忽略（如 SCAN 或注释头）
                return;
            }
            if (activeDef != null && (t.is("VAR_INPUT") || t.is("VAR_OUTPUT") || t.is("VAR") || t.is("VAR_RETAIN")) && blocks.isEmpty()) {
                varHeader(p);
                varStart = no;
                inVarBlock = true;
                if (p.peek().kind() != Kind.END) parseVarDecls(p);
                return;
            }
            if (!blocks.isEmpty() || structuredLine(p)) {
                int before = cost;
                st(no, p);
                if (activeDef == null && activeTask == null) mainCost += (cost - before);
            } else if (activeDef != null) {
                do {
                    if (p.peek().kind() == Kind.END) break;
                    activeDef.body.add(p.statement(false));
                    cost += 1;
                } while (p.accept(";"));
                p.end();
            } else if (activeTask != null) {
                do {
                    if (p.peek().kind() == Kind.END) break;
                    activeTask.body.add(p.statement(false));
                    cost += 1;
                } while (p.accept(";"));
                p.end();
            } else if (t.is("SCAN")) {
                p.next();
                double v = p.number();
                p.end();
                if (v < 1 || v > 20) throw error(p.t.get(1), "mi.error.scan_range");
                scan = (int) v;
            } else if (t.is("VAR") || t.is("VAR_RETAIN")) {
                varHeader(p);
                if (p.peek().kind() == Kind.END) {
                    varStart = no;
                    inVarBlock = true;
                    return;
                }
                // 识别 IEC 风格 VAR x : TYPE ... END_VAR（单行或多行）与旧单行 VAR a := 1, b := 2
                if (looksLikeTypedVar(p)) {
                    varStart = no;
                    inVarBlock = true;
                    parseVarDecls(p);
                    return;
                }
                do {
                    Token id = p.peek();
                    String name = p.ident();
                    double v = 0;
                    if (p.accept(":=")) v = p.signedNumber();
                    declare(id, "REAL", null, v);
                    initial.put(name, v);
                    written.add(name);
                } while (p.accept(","));
                p.end();
            } else if (t.is("STEP")) {
                int before = cost;
                p.next();
                String name = p.ident();
                boolean init = p.acceptWord("INITIAL") || p.acceptWord("INIT");
                List<Stmt> actions = new ArrayList<>();
                if (p.accept(":")) {
                    do {
                        if (p.peek().kind() == Kind.END) break;
                        actions.add(p.statement(true));
                    } while (p.accept(";"));
                }
                p.end();
                for (Step s : steps) if (s.name().equals(name)) throw error(p.t.get(1), "mi.error.duplicate_step", name);
                if (steps.isEmpty()) firstStep = currentLine;
                steps.add(p.mark(t, new Step(name, init, List.copyOf(actions))));
                written.add(name);
                cost += 2;
                mainCost += (cost - before);
            } else if (t.is("TRANS")) {
                int before = cost;
                p.next();
                String from = p.ident();
                p.expect("->");
                String to = p.ident();
                p.expect(":");
                Expr c = p.expr();
                p.end();
                stepRefs.add(new StepRef(from, currentLine, p.t.get(1), "mi.error.no_from_step"));
                stepRefs.add(new StepRef(to, currentLine, p.t.get(3), "mi.error.no_to_step"));
                transitions.add(p.mark(t, new Transition(from, to, c)));
                cost += 1;
                mainCost += (cost - before);
            } else if (t.sym("[") || t.sym("(")) {
                int before = cost;
                networks.add(new Network(no, p.rung()));
                p.end();
                cost += 1;
                mainCost += (cost - before);
            } else {
                int before = cost;
                do {
                    if (p.peek().kind() == Kind.END) break;
                    networks.add(new Network(no, p.statement(false)));
                    cost += 1;
                } while (p.accept(";"));
                p.end();
                mainCost += (cost - before);
            }
        }

        // ---- 结构化文本 ----

        static final Set<String> ST_OPENERS = Set.of("IF", "CASE", "FOR", "WHILE", "REPEAT",
                "ELSIF", "ELSE", "END_IF", "END_CASE", "END_FOR", "END_WHILE", "UNTIL", "END_REPEAT", "EXIT", "RETURN", "YIELD");

        /** A block may start after an ordinary assignment on the same ST line. */
        private static boolean structuredLine(Parser p) {
            Token first = p.peek();
            if (first.kind() != Kind.ID || first.is("VAR") || first.is("VAR_RETAIN")
                    || first.is("STEP") || first.is("TRANS")) return false;
            for (int i = 0; i < p.t.size(); i++) {
                if (i > 0 && !p.t.get(i - 1).sym(";")) continue;
                Token token = p.t.get(i);
                if (token.kind() == Kind.ID && ST_OPENERS.contains(token.text().toUpperCase(Locale.ROOT))) return true;
            }
            return false;
        }

        /** 一个没写完的块；current 指向正在往里写语句的那一段。 */
        final class Frame {
            final SourceInfo.Span start = span(statementStart, statementStart);
            final String kind;
            final int line;
            final int startCost;
            final List<Expr> conditions = new ArrayList<>();
            final List<List<Stmt>> bodies = new ArrayList<>();
            final List<CaseArm> arms = new ArrayList<>();
            List<Stmt> otherwise;
            List<Stmt> current;
            Expr expr;
            Ref variable;
            Expr from, to, by, until;

            Frame(String kind, int line, int startCost) {
                this.kind = kind;
                this.line = line;
                this.startCost = startCost;
            }

            boolean loop() {
                return kind.equals("FOR") || kind.equals("WHILE") || kind.equals("REPEAT");
            }

            String endWord() {
                return "END_" + kind;
            }
        }

        private SyntaxException err(String key, Object... args) {
            return error(statementStart, key, args);
        }

        private SyntaxException error(Token token, String key, Object... args) {
            return currentLine.error(token.col(), token.end(), key, args);
        }

        /** 把一条语句放进最内层的块；不在块里时进入当前函数/功能块/后台任务体或独立网络。 */
        void emit(Frame frame, Stmt s) {
            locations.put(s, frame.start);
            emit(frame.line, s);
        }

        void emit(int no, Stmt s) {
            if (!locations.containsKey(s)) locations.put(s, span(statementStart, statementStart));
            cost += 1;
            Frame f = blocks.peek();
            if (f == null) {
                if (activeDef != null) activeDef.body.add(s);
                else if (activeTask != null) activeTask.body.add(s);
                else networks.add(new Network(no, s));
                return;
            }
            if (f.current == null) throw err("mi.error.st_case_label");
            f.current.add(s);
        }

        Frame top(String word, String... kinds) {
            Frame f = blocks.peek();
            if (f == null || !List.of(kinds).contains(f.kind)) throw err("mi.error.st_unexpected", word);
            return f;
        }

        void st(int no, Parser p) {
            while (true) {
                while (p.accept(";")) {}
                Token k = p.peek();
                if (k.kind() == Kind.END) return;
                statementStart = k;
                String w = k.kind() == Kind.ID ? k.text().toUpperCase(Locale.ROOT) : "";
                switch (w) {
                    case "IF" -> {
                        p.next();
                        Frame f = new Frame("IF", no, cost);
                        f.conditions.add(p.expr());
                        p.expectWord("THEN");
                        f.current = new ArrayList<>();
                        f.bodies.add(f.current);
                        cost += 1;
                        blocks.push(f);
                    }
                    case "ELSIF" -> {
                        p.next();
                        Frame f = top(w, "IF");
                        if (f.otherwise != null) throw err("mi.error.st_unexpected", w);
                        f.conditions.add(p.expr());
                        p.expectWord("THEN");
                        f.current = new ArrayList<>();
                        f.bodies.add(f.current);
                        cost += 1;
                    }
                    case "ELSE" -> {
                        p.next();
                        Frame f = top(w, "IF", "CASE");
                        if (f.otherwise != null) throw err("mi.error.st_unexpected", w);
                        f.otherwise = new ArrayList<>();
                        f.current = f.otherwise;
                    }
                    case "END_IF" -> {
                        p.next();
                        Frame f = top(w, "IF");
                        blocks.pop();
                        emit(f, new If(List.copyOf(f.conditions), f.bodies.stream().map(List::copyOf).toList(),
                                f.otherwise == null ? List.of() : List.copyOf(f.otherwise)));
                    }
                    case "CASE" -> {
                        p.next();
                        Frame f = new Frame("CASE", no, cost);
                        f.expr = p.expr();
                        p.expectWord("OF");
                        cost += 1;
                        blocks.push(f);
                    }
                    case "END_CASE" -> {
                        p.next();
                        Frame f = top(w, "CASE");
                        blocks.pop();
                        emit(f, new Case(f.expr, f.arms.stream().map(a -> new CaseArm(List.copyOf(a.labels()), List.copyOf(a.body()))).toList(), f.otherwise == null ? List.of() : List.copyOf(f.otherwise)));
                    }
                    case "FOR" -> {
                        p.next();
                        Ref v = p.ref();
                        if (v.field() != null || v.index() != null) throw err("mi.error.st_for_var", v.key());
                        p.expect(":=");
                        Expr from = p.expr();
                        p.expectWord("TO");
                        Expr to = p.expr();
                        Expr by = p.acceptWord("BY") ? p.expr() : null;
                        p.expectWord("DO");
                        if (activeDef == null) {
                            written.add(v.name());
                        } else if (!activeDef.isFb && !activeDef.inputs.contains(v.name()) && !activeDef.locals.contains(v.name()) && !activeDef.name.equalsIgnoreCase(v.name())) {
                            activeDef.locals.add(v.name());
                        }
                        cost += 2;
                        Frame f = new Frame("FOR", no, cost);
                        f.variable = v;
                        f.from = from;
                        f.to = to;
                        f.by = by;
                        f.current = new ArrayList<>();
                        blocks.push(f);
                    }
                    case "END_FOR" -> {
                        p.next();
                        Frame f = top(w, "FOR");
                        blocks.pop();
                        emit(f, new For(f.variable, f.from, f.to, f.by, List.copyOf(f.current), cost - f.startCost + 2));
                    }
                    case "WHILE" -> {
                        p.next();
                        int start = cost;
                        Expr c = p.expr();
                        p.expectWord("DO");
                        cost += 1;
                        Frame f = new Frame("WHILE", no, start);
                        f.expr = c;
                        f.current = new ArrayList<>();
                        blocks.push(f);
                    }
                    case "END_WHILE" -> {
                        p.next();
                        Frame f = top(w, "WHILE");
                        blocks.pop();
                        emit(f, new While(f.expr, List.copyOf(f.current), cost - f.startCost));
                    }
                    case "REPEAT" -> {
                        p.next();
                        Frame f = new Frame("REPEAT", no, cost);
                        f.current = new ArrayList<>();
                        f.bodies.add(f.current);
                        blocks.push(f);
                    }
                    case "UNTIL" -> {
                        p.next();
                        Frame f = top(w, "REPEAT");
                        if (f.until != null) throw err("mi.error.st_unexpected", w);
                        f.until = p.expr();
                        cost += 1;
                        f.current = null; // UNTIL 之后只能是 END_REPEAT
                    }
                    case "END_REPEAT" -> {
                        p.next();
                        Frame f = top(w, "REPEAT");
                        if (f.until == null) throw err("mi.error.st_expected_word", "UNTIL", w);
                        blocks.pop();
                        int body = cost - f.startCost;
                        emit(f, new Repeat(List.copyOf(f.bodies.isEmpty() ? List.of() : f.bodies.get(0)), f.until, body));
                    }
                    case "EXIT" -> {
                        p.next();
                        if (blocks.stream().noneMatch(Frame::loop)) throw err("mi.error.st_exit");
                        emit(no, new Exit());
                    }
                    case "RETURN" -> {
                        if (p.peek(1).sym(":=") || p.peek(1).sym(".") || p.peek(1).sym("[")) {
                            emit(no, p.statement(false)); // 'return' was a legal variable before RETURN
                            continue;
                        }
                        p.next();
                        if (activeDef == null) throw err("mi.error.st_return");
                        boolean bare = p.peek().kind() == Kind.END || p.peek().sym(";")
                                || p.peek().is("ELSE") || p.peek().is("ELSIF") || p.peek().is("END_IF");
                        if (!bare && activeDef.isFb) throw err("mi.error.st_return_value");
                        emit(no, new Return(bare ? null : p.expr()));
                    }
                    case "YIELD" -> {
                        p.next();
                        emit(no, new Yield());
                    }
                    default -> {
                        Frame f = blocks.peek();
                        if (f != null && f.kind.equals("CASE") && f.otherwise == null
                                && (k.kind() == Kind.NUM || k.sym("-") && p.peek(1).kind() == Kind.NUM)) {
                            List<Range> labels = new ArrayList<>();
                            do {
                                double lo = p.signedNumber();
                                double hi = p.accept("..") ? p.signedNumber() : lo;
                                labels.add(new Range(Math.min(lo, hi), Math.max(lo, hi)));
                            } while (p.accept(","));
                            p.expect(":");
                            f.current = new ArrayList<>();
                            f.arms.add(new CaseArm(List.copyOf(labels), f.current));
                            cost += 1;
                        } else if (k.sym("[") || k.sym("(")) {
                            throw err("mi.error.st_rung");
                        } else {
                            if (f != null && f.kind.equals("REPEAT") && f.until != null) throw err("mi.error.st_expected_word", "END_REPEAT", k);
                            emit(no, p.statement(false));
                        }
                    }
                }
            }
        }

        private static boolean looksLikeTypedVar(Parser p) {
            for (int k = 0; ; k++) {
                Token tk = p.peek(k);
                if (tk.kind() == Kind.END) return false;
                if (tk.sym(":")) return true;
                if (tk.is("END_VAR")) return true;
                if (tk.sym(":=")) return false;
            }
        }

        private void parseVarDecls(Parser p) {
            while (true) {
                while (p.accept(";")) {}
                Token k = p.peek();
                if (k.kind() == Kind.END) return;
                if (k.is("END_VAR")) {
                    p.next();
                    while (p.accept(";")) {}
                    inVarBlock = false;
                    p.end();
                    return;
                }
                List<Token> names = new ArrayList<>();
                do {
                    names.add(p.peek());
                    p.ident();
                } while (p.accept(","));
                p.expect(":");
                if (p.acceptWord("ARRAY")) {
                    p.expect("[");
                    int lo = (int) Math.round(p.signedNumber());
                    p.expect("..");
                    int hi = (int) Math.round(p.signedNumber());
                    p.expect("]");
                    p.expectWord("OF");
                    String element = p.ident();
                    if (hi < lo || (long) hi - lo + 1 > 65_536) {
                        throw error(k, "mi.error.array_bounds", lo, hi);
                    }
                    ArrayDecl decl = new ArrayDecl(lo, hi);
                    for (Token id : names) {
                        declare(id, element, decl, 0);
                        String nm = id.text();
                        declaredArrays.put(nm, decl);
                        written.add(nm);
                    }
                } else {
                    String typeName = p.ident();
                    String typeKey = typeName.toUpperCase(Locale.ROOT);
                    SourceInfo.Text text = p.textType(typeName, true);
                    if (activeDef != null) {
                        double init = text == null && p.accept(":=") ? p.signedNumber() : 0.0;
                        for (Token id : names) {
                            declare(id, typeName, null, init, text);
                            String nm = id.text();
                            String fieldKey = activeDef.isFb ? nm.toUpperCase(Locale.ROOT) : nm;
                            switch (varSection) {
                                case "VAR_INPUT" -> activeDef.inputs.add(fieldKey);
                                case "VAR_OUTPUT" -> activeDef.outputs.add(fieldKey);
                                default -> activeDef.locals.add(fieldKey);
                            }
                            if (init != 0.0) activeDef.inits.put(fieldKey, init);
                        }
                    } else if (knownFbs.contains(typeKey)) {
                        for (Token id : names) {
                            declare(id, typeName, null, 0);
                            String nm = id.text();
                            fbInstances.put(nm, typeKey);
                            written.add(nm);
                        }
                    } else {
                        double init = text == null && p.accept(":=") ? p.signedNumber() : 0.0;
                        for (Token id : names) {
                            declare(id, typeName, null, init, text);
                            String nm = id.text();
                            initial.put(nm, init);
                            written.add(nm);
                        }
                    }
                }
                p.accept(";");
            }
        }

        ParsedProgram build() {
            for (StepRef ref : stepRefs) {
                if (steps.stream().noneMatch(step -> step.name().equals(ref.name()))) {
                    diagnostics.add(ref.line().diagnostic(ref.token().col(), ref.token().end(), ref.code(), ref.name()));
                }
            }
            if (firstStep != null && steps.stream().noneMatch(Step::initial)) {
                int start = firstStep.text().length() - firstStep.text().stripLeading().length();
                diagnostics.add(firstStep.diagnostic(start, start + 4, "mi.error.need_initial"));
            }
            Map<String, ArrayDecl> allArrays = new LinkedHashMap<>(declaredArrays);
            for (String acc : accessedArrays) {
                allArrays.putIfAbsent(acc, new ArrayDecl(0, ARRAY_SIZE - 1));
            }
            int ramCells = 0;
            for (ArrayDecl d : allArrays.values()) ramCells += d.size();
            for (Map.Entry<String, String> inst : fbInstances.entrySet()) {
                FbDef def = functionBlocks.get(inst.getValue());
                ramCells += def == null ? 1 : Math.max(1, def.fieldCount());
            }
            for (String w : written) {
                if (!allArrays.containsKey(w) && !fbInstances.containsKey(w)) ramCells += 1;
            }
            return new ParsedProgram(networks, steps, transitions, initial, written, allArrays,
                    functions, functionBlocks, fbInstances, tasks, unresolvedUses, usesExternalRom, programHash,
                    ramCells, diagnostics, scan, cost, mainCost, new SourceInfo(declarations, locations));
        }
    }

    private static final class Parser {
        final List<Token> t;
        final Builder b;
        int i;

        Parser(List<Token> tokens, Builder b) {
            this.t = tokens;
            this.b = b;
        }

        private <T> T mark(Token start, T node) {
            if (!b.locations.containsKey(node)) b.locations.put(node, b.span(start, t.get(i - 1)));
            return node;
        }

        Token peek() { return peek(0); }

        Token peek(int k) { return t.get(Math.min(t.size() - 1, i + k)); }

        Token next() {
            Token token = peek();
            if (i < t.size() - 1) i++;
            return token;
        }

        boolean accept(String sym) {
            if (peek().sym(sym)) {
                i++;
                return true;
            }
            return false;
        }

        boolean acceptWord(String w) {
            if (peek().kind() == Kind.ID && peek().text().equalsIgnoreCase(w)) {
                i++;
                return true;
            }
            return false;
        }

        void expectWord(String w) {
            if (!acceptWord(w)) throw b.error(peek(), "mi.error.st_expected_word", w, peek());
        }

        void expect(String sym) {
            if (!accept(sym)) throw b.error(peek(), "mi.error.expected_symbol", sym, peek());
        }

        void end() {
            if (peek().kind() != Kind.END) throw b.error(peek(), "mi.error.trailing", peek());
        }

        String ident() {
            Token k = next();
            if (k.kind() != Kind.ID) throw b.error(k, "mi.error.expected_name", k);
            return k.text();
        }

        double number() {
            Token k = next();
            if (k.kind() != Kind.NUM) throw b.error(k, "mi.error.expected_number", k);
            return k.num();
        }

        SourceInfo.Text textType(String name, boolean initializer) {
            if (!name.equalsIgnoreCase("STRING")) return null;
            int capacity = SourceInfo.Text.DEFAULT;
            if (peek().sym("[") || peek().sym("(")) {
                String close = next().sym("[") ? "]" : ")";
                Token size = next();
                if (size.kind() != Kind.NUM || !size.text().matches("[0-9_]+") || size.num() < 1
                        || size.num() > SourceInfo.Text.MAX) throw b.error(size, "mi.error.st_string_capacity");
                capacity = (int) size.num();
                expect(close);
            }
            String value = "";
            if (initializer && accept(":=")) {
                Token initial = next();
                if (initial.kind() != Kind.STR) throw b.error(initial, "mi.error.st_string_literal");
                value = initial.text();
                if (value.codePointCount(0, value.length()) > capacity)
                    throw b.error(initial, "mi.error.ir.string_overflow", capacity);
            }
            return new SourceInfo.Text(capacity, value);
        }

        double signedNumber() {
            boolean neg = accept("-");
            if (acceptWord("TRUE")) return neg ? -1 : 1;
            if (acceptWord("FALSE")) return 0;
            double v = number();
            return neg ? -v : v;
        }

        Ref ref() {
            return mark(peek(), readRef());
        }

        private Ref readRef() {
            String name = ident();
            if (accept("[")) {
                Expr index = expr();
                expect("]");
                if (peek().sym(".")) throw b.error(peek(), "mi.error.array_field", name);
                b.accessedArrays.add(name);
                return new Ref(name, null, index);
            }
            String field = null;
            if (accept(".")) {
                StringBuilder fb = new StringBuilder(ident().toUpperCase(Locale.ROOT));
                while (accept(".")) fb.append('.').append(ident().toUpperCase(Locale.ROOT));
                field = fb.toString();
            }
            return new Ref(name, field);
        }

        // ---- 语句（功能块图 / 顺序功能图动作） ----

        Stmt statement(boolean inStep) {
            return mark(peek(), readStatement(inStep));
        }

        private Stmt readStatement(boolean inStep) {
            Token k = peek();
            String w = k.kind() == Kind.ID ? k.text().toUpperCase(Locale.ROOT) : "";
            if (w.equals("YIELD")) {
                next();
                return new Yield();
            }
            if ((w.equals("START") || w.equals("STOP")) && peek(1).sym("(")) {
                next();
                expect("(");
                String task = ident();
                expect(")");
                b.cost += 1;
                return new TaskCtrl(w, task);
            }
            if (isActionWord(w) && !peek(1).sym(":=") && !peek(1).sym(".") && !peek(1).sym("[")) return action();
            if ((w.equals("S") || w.equals("R")) && peek(1).kind() == Kind.ID) {
                next();
                Ref r = ref();
                Expr v = accept(":=") ? expr() : new Num(w.equals("S") ? 1 : 0);
                if (b.activeDef == null) b.written.add(r.name());
                b.cost += 1;
                return new Assign(r, v, w.equals("S") ? AssignKind.SET : AssignKind.RESET);
            }
            // 自定义功能块实例调用：高炉温控(pv := ..., sp := 1500)
            if (k.kind() == Kind.ID && peek(1).sym("(") && b.fbInstances.containsKey(k.text())) {
                String inst = next().text();
                String fbType = b.fbInstances.get(inst);
                List<Expr> posArgs = new ArrayList<>();
                Map<String, Expr> namedArgs = new LinkedHashMap<>();
                parseUserCallArgs(posArgs, namedArgs);
                b.cost += 1;
                return new UserFbCall(inst, fbType, List.copyOf(posArgs), freeze(namedArgs));
            }
            Ref target = ref();
            expect(":=");
            // 目标 := 内置功能块(…) → 实例
            if (peek().kind() == Kind.ID && FB_TYPES.containsKey(peek().text().toUpperCase(Locale.ROOT)) && peek(1).sym("(")) {
                if (target.field() != null) throw b.error(peek(), "mi.error.fb_instance_dot", target.key());
                String type = next().text().toUpperCase(Locale.ROOT);
                Map<String, Expr> args = callArgs(type);
                if (b.activeDef == null) b.written.add(target.name());
                b.cost += 2;
                return new FbCall(target.name(), type, freeze(args));
            }
            // 目标 := 自定义功能块(…) → 自动声明实例并调用
            if (peek().kind() == Kind.ID && b.knownFbs.contains(peek().text().toUpperCase(Locale.ROOT)) && peek(1).sym("(")) {
                if (target.field() != null) throw b.error(peek(), "mi.error.fb_instance_dot", target.key());
                String fbType = next().text().toUpperCase(Locale.ROOT);
                List<Expr> posArgs = new ArrayList<>();
                Map<String, Expr> namedArgs = new LinkedHashMap<>();
                parseUserCallArgs(posArgs, namedArgs);
                b.fbInstances.putIfAbsent(target.name(), fbType);
                if (b.activeDef == null) b.written.add(target.name());
                b.cost += 2;
                return new UserFbCall(target.name(), fbType, List.copyOf(posArgs), freeze(namedArgs));
            }
            Expr v = expr();
            if (target.field() == null && b.activeDef == null) b.written.add(target.name());
            return new Assign(target, v, AssignKind.NORMAL);
        }

        static boolean isActionWord(String w) {
            return w.equals("START") || w.equals("STOP") || w.equals("VALVE") || w.equals("SIGNAL") || w.equals("RECIPE");
        }

        Act action() {
            return mark(peek(), readAction());
        }

        private Act readAction() {
            String verb = ident().toUpperCase(Locale.ROOT);
            b.cost += 1;
            return switch (verb) {
                case "START", "STOP" -> new Act(verb, ident(), null);
                case "VALVE", "RECIPE" -> {
                    String target = ident();
                    if (verb.equals("VALVE") && peek().is("AUTO")) {
                        next();
                        yield new Act(verb, target, new Num(-1));
                    }
                    yield new Act(verb, target, expr());
                }
                case "SIGNAL" -> new Act(verb, "", expr());
                default -> throw b.error(peek(), "mi.error.unknown_action", verb);
            };
        }

        /** 功能块参数：(名字 := 值, …)；CALL 的第一个参数可以直接写命令 id 字符串。 */
        Map<String, Expr> callArgs(String type) {
            expect("(");
            Map<String, Expr> args = new LinkedHashMap<>();
            int pos = 0;
            if (!accept(")")) {
                do {
                    if (peek().kind() == Kind.ID && peek(1).sym(":=")) {
                        String n = next().text();
                        next();
                        args.put(type.equals("CALL") ? n : n.toUpperCase(Locale.ROOT), expr());
                    } else {
                        Expr e = expr();
                        if (type.equals("CALL") && pos == 0) args.put("CMD", e);
                        else throw b.error(peek(), "mi.error.fb_arg_syntax", type);
                    }
                    pos++;
                } while (accept(","));
                expect(")");
            }
            if (type.equals("CALL") && !(args.get("CMD") instanceof Str)) throw b.error(peek(), "mi.error.call_syntax");
            return args;
        }

        // ---- 梯形图 ----

        Rung rung() {
            return mark(peek(), readRung());
        }

        private Rung readRung() {
            Contact c = series();
            expect("->");
            List<Out> outs = new ArrayList<>();
            while (peek().sym("(") || peek().sym("{")) outs.add(output());
            if (outs.isEmpty()) throw b.error(peek(), "mi.error.need_coil");
            return new Rung(c, List.copyOf(outs));
        }

        Contact series() {
            List<Contact> items = new ArrayList<>();
            while (peek().sym("[") || peek().sym("(")) {
                if (accept("[")) {
                    items.add(contact());
                    expect("]");
                } else {
                    next();
                    List<Contact> branches = new ArrayList<>();
                    branches.add(series());
                    while (accept("|")) branches.add(series());
                    expect(")");
                    items.add(branches.size() == 1 ? branches.get(0) : new Parallel(List.copyOf(branches)));
                }
            }
            if (items.isEmpty()) throw b.error(peek(), "mi.error.expected_contact", peek());
            return items.size() == 1 ? items.get(0) : new Series(List.copyOf(items));
        }

        Contact contact() {
            return mark(peek(), readContact());
        }

        private Contact readContact() {
            b.cost += 1;
            if (accept("/")) {
                Expr e = expr();
                return new Element("NC", e, label(e), null);
            }
            if ((peek().is("P") || peek().is("N")) && peek(1).kind() == Kind.ID) {
                String k = next().text().toUpperCase(Locale.ROOT);
                Expr e = expr();
                return new Element(k, e, label(e), "$edge" + (b.edges++));
            }
            Expr e = expr();
            return new Element("NO", e, label(e), null);
        }

        Out output() {
            return mark(peek(), readOutput());
        }

        private Out readOutput() {
            if (accept("{")) {
                String type = ident().toUpperCase(Locale.ROOT);
                if (type.equals("FB") || b.knownFbs.contains(type)) {
                    String inst = ident();
                    String fbType = type.equals("FB") ? b.fbInstances.get(inst) : type;
                    if (fbType == null) throw b.error(peek(), "mi.error.unknown_fb", inst);
                    b.fbInstances.putIfAbsent(inst, fbType);
                    Map<String, Expr> named = new LinkedHashMap<>();
                    while (!accept("}")) {
                        if (peek().kind() == Kind.END) throw b.error(peek(), "mi.error.fb_unclosed");
                        String n = ident().toUpperCase(Locale.ROOT);
                        expect(":=");
                        named.put(n, expr());
                        accept(",");
                    }
                    b.written.add(inst);
                    b.cost += 2;
                    return new Out("USER_FB", null, null, null, null, new UserFbCall(inst, fbType, List.of(), freeze(named)));
                }
                if (!FB_TYPES.containsKey(type)) throw b.error(peek(), "mi.error.unknown_fb", type);
                String inst = ident();
                Map<String, Expr> args = new LinkedHashMap<>();
                while (!accept("}")) {
                    if (peek().kind() == Kind.END) throw b.error(peek(), "mi.error.fb_unclosed");
                    if (type.equals("CALL") && peek().kind() == Kind.STR && !args.containsKey("CMD")) {
                        args.put("CMD", new Str(next().text()));
                    } else {
                        String n = ident();
                        expect(":=");
                        args.put(type.equals("CALL") ? n : n.toUpperCase(Locale.ROOT), expr());
                    }
                    accept(",");
                }
                b.written.add(inst);
                b.cost += 2;
                return new Out("FB", null, null, null, new FbCall(inst, type, freeze(args)));
            }
            expect("(");
            Out o;
            Token k = peek();
            String w = k.kind() == Kind.ID ? k.text().toUpperCase(Locale.ROOT) : "";
            if (accept("/")) {
                Ref r = ref();
                if (r.field() == null) b.written.add(r.name());
                o = new Out("NCOIL", r, null, null, null);
            } else if ((w.equals("S") || w.equals("R")) && peek(1).kind() == Kind.ID) {
                next();
                Ref r = ref();
                if (r.field() == null) b.written.add(r.name());
                o = new Out(w.equals("S") ? "SET" : "RESET", r, null, null, null);
            } else if (isActionWord(w) && !peek(1).sym(".") && !peek(1).sym(":=") && !peek(1).sym(")")) {
                o = new Out("ACT", null, null, action(), null);
            } else {
                Ref r = ref();
                if (r.field() == null) b.written.add(r.name());
                if (accept(":=")) o = new Out("MOVE", r, expr(), null, null);
                else o = new Out("COIL", r, null, null, null);
            }
            expect(")");
            b.cost += 1;
            return o;
        }

        static String label(Expr e) {
            return switch (e) {
                case Ref r -> r.key();
                case Num n -> n.value() == Math.rint(n.value()) ? Long.toString((long) n.value()) : Double.toString(n.value());
                case Binary bin -> label(bin.a()) + " " + bin.op() + " " + label(bin.b());
                case Unary u -> u.op() + " " + label(u.e());
                case Fn f -> f.name() + "(…)";
                case UserCallExpr u -> u.name() + "(…)";
                case Str s -> "\"" + s.value() + "\"";
            };
        }

        // ---- 表达式 ----

        Expr expr() {
            return mark(peek(), or());
        }

        Expr or() {
            Token start = peek();
            Expr a = and();
            while (peek().is("OR") || peek().is("XOR")) {
                String op = next().text().toUpperCase(Locale.ROOT);
                a = mark(start, new Binary(op, a, and()));
                b.cost++;
            }
            return a;
        }

        Expr and() {
            Token start = peek();
            Expr a = not();
            while (peek().is("AND") || peek().sym("&")) {
                next();
                a = mark(start, new Binary("AND", a, not()));
                b.cost++;
            }
            return a;
        }

        Expr not() {
            if (acceptWord("NOT")) {
                b.cost++;
                return mark(t.get(i - 1), new Unary("NOT", not()));
            }
            return cmp();
        }

        Expr cmp() {
            Token start = peek();
            Expr a = sum();
            while (peek().kind() == Kind.SYM && List.of("=", "<>", "<", ">", "<=", ">=").contains(peek().text())) {
                String op = next().text();
                a = mark(start, new Binary(op, a, sum()));
                b.cost++;
            }
            return a;
        }

        Expr sum() {
            Token start = peek();
            Expr a = product();
            while (peek().sym("+") || peek().sym("-")) {
                String op = next().text();
                a = mark(start, new Binary(op, a, product()));
                b.cost++;
            }
            return a;
        }

        Expr product() {
            Token start = peek();
            Expr a = unary();
            while (peek().sym("*") || peek().sym("/") || peek().sym("%") || peek().is("MOD")) {
                String op = next().text();
                a = mark(start, new Binary(op.equalsIgnoreCase("MOD") ? "%" : op, a, unary()));
                b.cost++;
            }
            return a;
        }

        Expr unary() {
            if (accept("-")) {
                b.cost++;
                return mark(t.get(i - 1), new Unary("-", unary()));
            }
            return primary();
        }

        Expr primary() {
            return mark(peek(), readPrimary());
        }

        private Expr readPrimary() {
            Token k = peek();
            b.cost++;
            switch (k.kind()) {
                case NUM -> {
                    next();
                    return new Num(k.num());
                }
                case STR -> {
                    next();
                    return new Str(k.text());
                }
                case SYM -> {
                    if (accept("(")) {
                        b.cost--;
                        Expr e = expr();
                        expect(")");
                        return e;
                    }
                    throw b.error(k, "mi.error.expected_value", k);
                }
                case ID -> {
                    String up = k.text().toUpperCase(Locale.ROOT);
                    if (up.equals("TRUE")) { next(); return new Num(1); }
                    if (up.equals("FALSE")) { next(); return new Num(0); }
                    if (peek(1).sym("(")) {
                        if (FB_TYPES.containsKey(up)) throw b.error(k, "mi.error.fb_own_line", up);
                        if (b.knownFunctions.contains(up)) {
                            next();
                            List<Expr> posArgs = new ArrayList<>();
                            Map<String, Expr> namedArgs = new LinkedHashMap<>();
                            parseUserCallArgs(posArgs, namedArgs);
                            return new UserCallExpr(up, List.copyOf(posArgs), freeze(namedArgs));
                        }
                        Integer n = FUNCTIONS.get(up);
                        if (n == null) throw b.error(k, "mi.error.unknown_function", k.text());
                        next();
                        next();
                        List<Expr> args = new ArrayList<>();
                        if (!accept(")")) {
                            do args.add(expr()); while (accept(","));
                            expect(")");
                        }
                        if (n >= 0 ? args.size() != n : args.isEmpty()) throw b.error(k, "mi.error.arg_count", up);
                        if ((up.equals("ARR_SUM") || up.equals("ARR_FIND")) && args.get(0) instanceof Ref r0) {
                            b.accessedArrays.add(r0.name());
                        } else if (up.equals("ARR_COPY")) {
                            if (args.get(0) instanceof Ref r0) b.accessedArrays.add(r0.name());
                            if (args.get(2) instanceof Ref r2) b.accessedArrays.add(r2.name());
                        }
                        return new Fn(up, List.copyOf(args));
                    }
                    return ref();
                }
                default -> throw b.error(peek(), "mi.error.incomplete_expr");
            }
        }

        void parseUserCallArgs(List<Expr> posArgs, Map<String, Expr> namedArgs) {
            expect("(");
            if (!accept(")")) {
                do {
                    if (peek().kind() == Kind.ID && peek(1).sym(":=")) {
                        Token input = next();
                        String nm = input.text().toUpperCase(Locale.ROOT);
                        if (namedArgs.containsKey(nm)) throw b.error(input, "mi.error.st_duplicate_input", nm);
                        next();
                        namedArgs.put(nm, expr());
                    } else {
                        if (!namedArgs.isEmpty()) throw b.error(peek(), "mi.error.st_positional_input");
                        posArgs.add(expr());
                    }
                } while (accept(","));
                expect(")");
            }
        }
    }
}
