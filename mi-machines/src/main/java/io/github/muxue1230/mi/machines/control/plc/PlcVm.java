package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.control.plc.PlcProgram.*;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * PLC 的执行：一次 {@link #scan} 按顺序执行所有网络，再推进顺序功能图。变量都是数（布尔 = 0 / 1，非 0 为真）。
 * 功能块实例的输出和内部状态存在同一张变量表里（「实例.Q」「实例.$I」），整张表随 PLC 存盘。
 */
public final class PlcVm {
    /** 与外界的接口：设备读写、扩展指令。 */
    public interface Io {
        /** 读设备；field 为空读主读数。没有这个设备返回 NaN。 */
        double read(String device, @Nullable String field);

        /**
         * 写设备：RUN（1 开机 / 0 停机）、OPEN（阀门开度，-1 = 自动）、RECIPE（配方序号）；
         * device 为空、field = SIGNAL 时是 PLC 自己的红石输出。
         * @return 设备是否存在
         */
        boolean write(String device, String field, double value);

        /** 扩展指令（{@code MiApi.plc()} 注册的）。 */
        default CallStatus call(String command, Map<String, Object> args, Map<String, Object> state, Map<String, Double> out) {
            out.put("ERR", 1.0);
            return CallStatus.FAILED;
        }
    }

    public enum CallStatus { DONE, PENDING, FAILED }

    private final Map<String, Double> mem = new LinkedHashMap<>();
    /**
     * 强制变量（主规格 8.2）：键是变量名、数组元素（名字[下标]）或设备点（设备.字段，字段大写）。
     * 强制期间读到的都是强制值，程序写它也只会写进强制值（输出点照样把强制值送到设备）。
     */
    private final Map<String, Double> forced = new LinkedHashMap<>();
    /** 程序包 #@param 注入的只读常量（可被 PLC 界面参数覆写，不修改正文）。 */
    private final Map<String, Double> constants = new LinkedHashMap<>();
    private final Map<String, Map<String, Object>> callStates = new HashMap<>();
    private final Set<String> missing = new LinkedHashSet<>();
    private PlcProgram program = PlcProgram.EMPTY;
    private Io io;
    private double dt;
    /** 每次扫描的指令上限；ST 循环每多转一轮按循环体的指令数计入。 */
    private int instructionLimit = PlcProgram.MAX_INSTRUCTIONS;
    private int used;
    private boolean watchdog;
    private boolean indexFault;

    /** 跳出循环 / 中止扫描用的轻量异常（不带调用栈）。 */
    private static final class Jump extends RuntimeException {
        Jump() {
            super(null, null, false, false);
        }
    }

    private static final Jump EXIT = new Jump();
    private static final Jump WATCHDOG = new Jump();
    /** 数组下标越界：中止本次扫描，PLC 停机报故障。 */
    private static final Jump INDEX = new Jump();

    public void setInstructionLimit(int limit) {
        instructionLimit = limit;
    }

    /** 上次扫描是否因为 ST 循环超出指令上限被看门狗中止。 */
    public boolean watchdogTripped() {
        return watchdog;
    }

    /** 上次扫描因为数组下标越界中止。 */
    public boolean indexFault() {
        return indexFault;
    }

    public Map<String, Double> memory() {
        return mem;
    }

    /** 正在强制的变量（只读视图）。 */
    public Map<String, Double> forced() {
        return java.util.Collections.unmodifiableMap(forced);
    }

    public void setConstants(Map<String, Double> values) {
        constants.clear();
        if (values != null) constants.putAll(values);
    }

    public Map<String, Double> constants() {
        return java.util.Collections.unmodifiableMap(constants);
    }

    /** 把名字规整成内存键：设备点的字段转大写，去掉空白。 */
    public static String forceKey(String name) {
        String n = name.strip();
        int dot = n.indexOf('.');
        if (dot > 0 && n.indexOf('[') < 0) n = n.substring(0, dot) + "." + n.substring(dot + 1).strip().toUpperCase(java.util.Locale.ROOT);
        return n;
    }

    /** 强制一个变量；内存里已有的同名变量立即改成强制值。 */
    public void force(String name, double value) {
        String k = forceKey(name);
        if (k.isEmpty() || Double.isNaN(value)) return;
        forced.put(k, value);
        if (mem.containsKey(k)) mem.put(k, value);
    }

    /** 解除强制；没有强制过返回 false。 */
    public boolean release(String name) {
        return forced.remove(forceKey(name)) != null;
    }

    public void releaseAll() {
        forced.clear();
    }

    /** 上次扫描里找不到的设备名。 */
    public Set<String> missing() {
        return missing;
    }

    /** 换程序：保留同名变量的值，补上初值，顺序功能图没有活动步时激活初始步。 */
    public void load(PlcProgram p) {
        program = p;
        p.initialValues().forEach(mem::putIfAbsent);
        if (!p.steps().isEmpty() && p.steps().stream().noneMatch(s -> truth(mem.getOrDefault(s.name() + ".X", 0.0)))) {
            for (Step s : p.steps()) {
                if (s.initial()) {
                    mem.put(s.name() + ".X", 1.0);
                    mem.put(s.name() + ".T", 0.0);
                }
            }
        }
    }

    public void reset() {
        mem.clear();
        callStates.clear();
        load(program);
    }

    /** 执行一次扫描。dtSeconds：距上次扫描的时间。 */
    public void scan(Io io, double dtSeconds) {
        this.io = io;
        this.dt = dtSeconds;
        missing.clear();
        forced.forEach((k, v) -> {
            if (mem.containsKey(k)) mem.put(k, v);
        });
        used = program.cost();
        watchdog = false;
        indexFault = false;
        try {
            for (Network n : program.networks()) exec(n.stmt());
            sfc();
        } catch (Jump j) {
            // 只有看门狗和下标越界能逃出顶层：EXIT 在解析时就保证写在循环里
            if (j == INDEX) indexFault = true;
            else watchdog = true;
        }
        // 功能块输出、步标志这类不走 write() 的内存也守住强制值
        forced.forEach((k, v) -> {
            if (mem.containsKey(k)) mem.put(k, v);
        });
    }

    /** 循环多转一轮：按循环体的指令数计入本次扫描的预算，超了就中止扫描。 */
    private void charge(int bodyCost) {
        used += Math.max(1, bodyCost);
        if (used > instructionLimit) throw WATCHDOG;
    }

    private void block(List<Stmt> body) {
        for (Stmt s : body) exec(s);
    }

    /** 执行一轮循环体；EXIT 返回 false。 */
    private boolean loopBody(List<Stmt> body) {
        try {
            block(body);
            return true;
        } catch (Jump j) {
            if (j == EXIT) return false;
            throw j;
        }
    }

    // ---------------- 顺序功能图 ----------------

    private void sfc() {
        if (program.steps().isEmpty()) return;
        // 1. 用本周期开始时的状态判转移
        Set<String> leave = new LinkedHashSet<>(), enter = new LinkedHashSet<>();
        for (Transition t : program.transitions()) {
            if (!active(t.from()) || leave.contains(t.from())) continue;
            if (truth(eval(t.condition()))) {
                leave.add(t.from());
                enter.add(t.to());
            }
        }
        // 2. 离开的步：非保持动作（普通赋值、设备写入）复位
        for (Step s : program.steps()) {
            if (!leave.contains(s.name())) continue;
            mem.put(s.name() + ".X", 0.0);
            for (Stmt a : s.actions()) {
                if (a instanceof Assign as && as.kind() == AssignKind.NORMAL) write(as.target(), 0);
                else if (a instanceof Act act && act.verb().equals("START")) io.write(act.target(), "RUN", 0);
                else if (a instanceof Act act && act.verb().equals("VALVE")) io.write(act.target(), "OPEN", 0);
            }
        }
        for (String s : enter) {
            mem.put(s + ".X", 1.0);
            mem.put(s + ".T", 0.0);
        }
        // 3. 活动步计时、执行动作
        for (Step s : program.steps()) {
            if (!active(s.name())) continue;
            if (!enter.contains(s.name())) mem.merge(s.name() + ".T", dt, Double::sum);
            for (Stmt a : s.actions()) exec(a);
        }
    }

    private boolean active(String step) {
        return truth(mem.getOrDefault(step + ".X", 0.0));
    }

    // ---------------- 语句 ----------------

    private void exec(Stmt s) {
        switch (s) {
            case Assign a -> {
                switch (a.kind()) {
                    case NORMAL -> write(a.target(), eval(a.value()));
                    case SET -> {
                        if (truth(eval(a.value()))) write(a.target(), 1);
                    }
                    case RESET -> write(a.target(), 0);
                }
            }
            case Act a -> act(a);
            case FbCall f -> fb(f, null);
            case Rung r -> {
                boolean power = contact(r.condition());
                for (Out o : r.outputs()) output(o, power);
            }
            case If f -> {
                for (int k = 0; k < f.conditions().size(); k++) {
                    if (truth(eval(f.conditions().get(k)))) {
                        block(f.bodies().get(k));
                        return;
                    }
                }
                block(f.otherwise());
            }
            case Case c -> {
                double v = Math.round(eval(c.selector()));
                for (CaseArm arm : c.arms()) {
                    for (Range r : arm.labels()) {
                        if (v >= r.lo() && v <= r.hi()) {
                            block(arm.body());
                            return;
                        }
                    }
                }
                block(c.otherwise());
            }
            case For f -> {
                double i = eval(f.from()), to = eval(f.to());
                double by = f.by() == null ? 1 : eval(f.by());
                if (by == 0 || Double.isNaN(by)) by = 1;
                boolean first = true;
                while (by > 0 ? i <= to : i >= to) {
                    if (!first) charge(f.bodyCost());
                    first = false;
                    write(f.variable(), i);
                    if (!loopBody(f.body())) return;
                    i = read(f.variable()) + by; // 循环体里改了循环变量也照 IEC 的写法继续
                }
            }
            case While w -> {
                boolean first = true;
                while (truth(eval(w.condition()))) {
                    if (!first) charge(w.bodyCost());
                    first = false;
                    if (!loopBody(w.body())) return;
                }
            }
            case Repeat r -> {
                boolean first = true;
                do {
                    if (!first) charge(r.bodyCost());
                    first = false;
                    if (!loopBody(r.body())) return;
                } while (!truth(eval(r.until())));
            }
            case Exit e -> throw EXIT;
        }
    }

    private void act(Act a) {
        boolean ok = switch (a.verb()) {
            case "START" -> io.write(a.target(), "RUN", 1);
            case "STOP" -> io.write(a.target(), "RUN", 0);
            case "VALVE" -> io.write(a.target(), "OPEN", a.value() == null ? 0 : eval(a.value()));
            case "RECIPE" -> io.write(a.target(), "RECIPE", a.value() == null ? 0 : eval(a.value()));
            case "SIGNAL" -> io.write("", "SIGNAL", a.value() == null ? 0 : eval(a.value()));
            default -> true;
        };
        if (!ok && !a.target().isEmpty()) missing.add(a.target());
    }

    private void output(Out o, boolean power) {
        switch (o.kind()) {
            case "COIL" -> write(o.target(), power ? 1 : 0);
            case "NCOIL" -> write(o.target(), power ? 0 : 1);
            case "SET" -> {
                if (power) write(o.target(), 1);
            }
            case "RESET" -> {
                if (power) write(o.target(), 0);
            }
            case "MOVE" -> {
                if (power) write(o.target(), eval(o.value()));
            }
            case "ACT" -> {
                if (power) act(o.act());
            }
            case "FB" -> fb(o.fb(), power);
            default -> {}
        }
    }

    private boolean contact(Contact c) {
        return switch (c) {
            case Series s -> {
                boolean all = true;
                for (Contact x : s.items()) all &= contact(x); // 不短路：沿触点每个周期都要更新
                yield all;
            }
            case Parallel p -> {
                boolean any = false;
                for (Contact x : p.branches()) any |= contact(x);
                yield any;
            }
            case Element e -> {
                boolean v = truth(eval(e.expr()));
                yield switch (e.kind()) {
                    case "NC" -> !v;
                    case "P", "N" -> {
                        boolean prev = truth(mem.getOrDefault(e.edgeKey(), 0.0));
                        mem.put(e.edgeKey(), v ? 1.0 : 0.0);
                        yield e.kind().equals("P") ? v && !prev : !v && prev;
                    }
                    default -> v;
                };
            }
        };
    }

    // ---------------- 读写变量 ----------------

    /** 数组元素的内存键 名字[n]；下标取整后越界（或不是数）就中止扫描。 */
    private String slot(Ref r) {
        double d = Math.rint(eval(r.index()));
        if (Double.isNaN(d) || d < 0 || d >= PlcProgram.ARRAY_SIZE) throw INDEX;
        return r.name() + "[" + (int) d + "]";
    }

    private void write(Ref r, double v) {
        if (r.index() != null) {
            String k = slot(r);
            mem.put(k, forced.getOrDefault(k, v));
            return;
        }
        Double f = forced.get(r.key());
        if (f != null) v = f;
        if (r.field() == null && constants.containsKey(r.name())) return;
        if (r.field() == null || program.written().contains(r.name()) && !isDeviceField(r.field())) {
            mem.put(r.key(), v);
            return;
        }
        if (!io.write(r.name(), r.field(), v)) missing.add(r.name());
    }

    private static boolean isDeviceField(String f) {
        return f.equals("RUN") || f.equals("OPEN") || f.equals("RECIPE");
    }

    private double read(Ref r) {
        if (r.index() != null) {
            String k = slot(r);
            Double f = forced.get(k);
            return f != null ? f : mem.getOrDefault(k, 0.0);
        }
        Double pinned = forced.get(r.key());
        if (pinned != null) return pinned;
        if (r.field() == null && constants.containsKey(r.name())) return constants.get(r.name());
        Double m = mem.get(r.key());
        if (m != null) return m;
        if (program.written().contains(r.name())) {
            // 功能块实例名本身读主输出
            if (r.field() == null) {
                for (String f : new String[]{"Q", "OUT", "Q1", "CV"}) {
                    Double v = mem.get(r.name() + "." + f);
                    if (v != null) return v;
                }
            }
            return 0;
        }
        double v = io.read(r.name(), r.field());
        if (Double.isNaN(v)) {
            missing.add(r.name());
            return 0;
        }
        return v;
    }

    static boolean truth(double v) {
        return v != 0 && !Double.isNaN(v);
    }

    double eval(Expr e) {
        return switch (e) {
            case Num n -> n.value();
            case Str s -> 0;
            case Ref r -> read(r);
            case Unary u -> u.op().equals("NOT") ? (truth(eval(u.e())) ? 0 : 1) : -eval(u.e());
            case Binary b -> binary(b.op(), eval(b.a()), b.b());
            case Fn f -> fn(f);
        };
    }

    private double binary(String op, double a, Expr bx) {
        double b = eval(bx);
        return switch (op) {
            case "OR" -> truth(a) || truth(b) ? 1 : 0;
            case "XOR" -> truth(a) ^ truth(b) ? 1 : 0;
            case "AND" -> truth(a) && truth(b) ? 1 : 0;
            case "=" -> Math.abs(a - b) < 1e-9 ? 1 : 0;
            case "<>" -> Math.abs(a - b) >= 1e-9 ? 1 : 0;
            case "<" -> a < b ? 1 : 0;
            case ">" -> a > b ? 1 : 0;
            case "<=" -> a <= b ? 1 : 0;
            case ">=" -> a >= b ? 1 : 0;
            case "+" -> a + b;
            case "-" -> a - b;
            case "*" -> a * b;
            case "/" -> b == 0 ? 0 : a / b;
            case "%" -> b == 0 ? 0 : a % b;
            default -> 0;
        };
    }

    private double fn(Fn f) {
        List<Expr> a = f.args();
        return switch (f.name()) {
            case "MIN" -> {
                double m = Double.POSITIVE_INFINITY;
                for (Expr x : a) m = Math.min(m, eval(x));
                yield m;
            }
            case "MAX" -> {
                double m = Double.NEGATIVE_INFINITY;
                for (Expr x : a) m = Math.max(m, eval(x));
                yield m;
            }
            case "LIMIT" -> Math.max(eval(a.get(0)), Math.min(eval(a.get(2)), eval(a.get(1))));
            case "ABS" -> Math.abs(eval(a.get(0)));
            case "SQRT" -> Math.sqrt(Math.max(0, eval(a.get(0))));
            case "ROUND" -> Math.round(eval(a.get(0)));
            case "FLOOR" -> Math.floor(eval(a.get(0)));
            case "CEIL" -> Math.ceil(eval(a.get(0)));
            case "SEL" -> truth(eval(a.get(0))) ? eval(a.get(2)) : eval(a.get(1));
            case "IF" -> truth(eval(a.get(0))) ? eval(a.get(1)) : eval(a.get(2));
            case "MUX" -> {
                int k = (int) eval(a.get(0));
                yield k >= 0 && k + 1 < a.size() ? eval(a.get(k + 1)) : 0;
            }
            case "SCALE" -> { // SCALE(IN, IN_LO, IN_HI, OUT_LO, OUT_HI)：线性换算
                double in = eval(a.get(0)), lo = eval(a.get(1)), hi = eval(a.get(2));
                double t = hi == lo ? 0 : (in - lo) / (hi - lo);
                yield eval(a.get(3)) + t * (eval(a.get(4)) - eval(a.get(3)));
            }
            default -> 0;
        };
    }

    // ---------------- 功能块 ----------------

    private double arg(FbCall f, String name, double def) {
        Expr e = f.args().get(name);
        return e == null ? def : eval(e);
    }

    private boolean in(FbCall f, String name, @Nullable Boolean power, String primary) {
        if (name.equals(primary) && power != null) return power;
        return truth(arg(f, name, 0));
    }

    private double st(String inst, String k) {
        return mem.getOrDefault(inst + "." + k, 0.0);
    }

    private void set(String inst, String k, double v) {
        mem.put(inst + "." + k, v);
    }

    private void set(String inst, String k, boolean v) {
        mem.put(inst + "." + k, v ? 1.0 : 0.0);
    }

    /** @param power 梯形图里的能流（接主输入）；功能块图里为 null */
    private void fb(FbCall f, @Nullable Boolean power) {
        String p = PlcProgram.FB_TYPES.get(f.type());
        String i = f.instance();
        switch (f.type()) {
            case "TON" -> {
                boolean x = in(f, "IN", power, p);
                double pt = arg(f, "PT", 0);
                double et = x ? Math.min(pt, st(i, "ET") + dt) : 0;
                set(i, "ET", et);
                set(i, "Q", x && et >= pt);
            }
            case "TOF" -> {
                boolean x = in(f, "IN", power, p);
                double pt = arg(f, "PT", 0);
                if (x) {
                    set(i, "ET", 0);
                    set(i, "Q", true);
                } else if (truth(st(i, "Q"))) {
                    double et = Math.min(pt, st(i, "ET") + dt);
                    set(i, "ET", et);
                    set(i, "Q", et < pt);
                }
            }
            case "TP" -> {
                boolean x = in(f, "IN", power, p);
                double pt = arg(f, "PT", 0);
                boolean prev = truth(st(i, "$IN"));
                set(i, "$IN", x);
                if (truth(st(i, "Q"))) {
                    double et = Math.min(pt, st(i, "ET") + dt);
                    set(i, "ET", et);
                    if (et >= pt) set(i, "Q", false);
                } else if (x && !prev) {
                    set(i, "Q", pt > 0);
                    set(i, "ET", 0);
                } else if (!x) {
                    set(i, "ET", 0);
                }
            }
            case "CTU" -> {
                boolean cu = in(f, "CU", power, p);
                boolean edge = cu && !truth(st(i, "$CU"));
                set(i, "$CU", cu);
                double cv = st(i, "CV");
                if (truth(arg(f, "R", 0))) cv = 0;
                else if (edge) cv++;
                set(i, "CV", cv);
                set(i, "Q", cv >= arg(f, "PV", 0));
            }
            case "CTD" -> {
                boolean cd = in(f, "CD", power, p);
                boolean edge = cd && !truth(st(i, "$CD"));
                set(i, "$CD", cd);
                double cv = st(i, "CV");
                if (truth(arg(f, "LD", 0))) cv = arg(f, "PV", 0);
                else if (edge) cv--;
                set(i, "CV", cv);
                set(i, "Q", cv <= 0);
            }
            case "CTUD" -> {
                boolean cu = in(f, "CU", power, p), cd = truth(arg(f, "CD", 0));
                boolean up = cu && !truth(st(i, "$CU")), down = cd && !truth(st(i, "$CD"));
                set(i, "$CU", cu);
                set(i, "$CD", cd);
                double cv = st(i, "CV");
                if (truth(arg(f, "R", 0))) cv = 0;
                else if (truth(arg(f, "LD", 0))) cv = arg(f, "PV", 0);
                else cv += (up ? 1 : 0) - (down ? 1 : 0);
                set(i, "CV", cv);
                set(i, "QU", cv >= arg(f, "PV", 0));
                set(i, "QD", cv <= 0);
            }
            case "R_TRIG", "F_TRIG" -> {
                boolean clk = in(f, "CLK", power, p);
                boolean prev = truth(st(i, "$CLK"));
                set(i, "$CLK", clk);
                set(i, "Q", f.type().equals("R_TRIG") ? clk && !prev : !clk && prev);
            }
            case "SR" -> {
                boolean q = in(f, "S1", power, p) || (truth(st(i, "Q1")) && !truth(arg(f, "R", 0)));
                set(i, "Q1", q);
                set(i, "Q", q);
            }
            case "RS" -> {
                boolean q = !truth(arg(f, "R1", 0)) && (in(f, "S", power, p) || truth(st(i, "Q1")));
                set(i, "Q1", q);
                set(i, "Q", q);
            }
            case "PID" -> pid(f, i, power == null ? truth(arg(f, "EN", 1)) : power);
            case "ALARM" -> {
                boolean x = in(f, "IN", power, p);
                boolean rising = x && !truth(st(i, "ACT"));
                set(i, "ACT", x);
                if (rising) {
                    set(i, "Q", true);
                    set(i, "$ACK", false);
                }
                if (truth(arg(f, "ACK", 0)) && truth(st(i, "Q"))) set(i, "$ACK", true);
                if (!x && truth(st(i, "$ACK"))) set(i, "Q", false);
                set(i, "UNACK", truth(st(i, "Q")) && !truth(st(i, "$ACK")));
            }
            case "RAMP" -> { // 斜坡：OUT 以每秒 RATE 的速度追 IN
                boolean en = power == null ? truth(arg(f, "EN", 1)) : power;
                double target = arg(f, "IN", 0), rate = Math.abs(arg(f, "RATE", 1)), out = st(i, "OUT");
                if (en) out = out < target ? Math.min(target, out + rate * dt) : Math.max(target, out - rate * dt);
                set(i, "OUT", out);
                set(i, "Q", Math.abs(out - target) < 1e-9);
            }
            case "AVG" -> { // 一阶滤波：时间常数 T 秒
                boolean en = power == null ? truth(arg(f, "EN", 1)) : power;
                double x = arg(f, "IN", 0), t = Math.max(dt, arg(f, "T", 1));
                double out = mem.containsKey(i + ".OUT") ? st(i, "OUT") : x;
                if (en) out += (x - out) * Math.min(1, dt / t);
                set(i, "OUT", out);
            }
            case "CALL" -> call(f, i, power == null ? truth(arg(f, "EN", 1)) : power);
            default -> {}
        }
    }

    private void pid(FbCall f, String i, boolean en) {
        double pv = arg(f, "PV", 0), sp = arg(f, "SP", 0);
        double lo = arg(f, "MIN", 0), hi = arg(f, "MAX", 100);
        double e = truth(arg(f, "REVERSE", 0)) ? pv - sp : sp - pv;
        set(i, "E", e);
        if (!en) {
            set(i, "$I", 0);
            set(i, "$E", e);
            set(i, "OUT", lo);
            return;
        }
        double kp = arg(f, "KP", 1), ki = arg(f, "KI", 0), kd = arg(f, "KD", 0);
        double integ = Math.max(lo, Math.min(hi, st(i, "$I") + ki * e * dt)); // 积分限幅（防饱和）
        double deriv = dt > 0 && mem.containsKey(i + ".$E") ? (e - st(i, "$E")) / dt : 0;
        set(i, "$I", integ);
        set(i, "$E", e);
        set(i, "OUT", Math.max(lo, Math.min(hi, kp * e + integ + kd * deriv)));
    }

    private void call(FbCall f, String i, boolean en) {
        Map<String, Object> state = callStates.computeIfAbsent(i, k -> new HashMap<>());
        boolean busy = truth(st(i, "BUSY"));
        if (!en && !busy) {
            set(i, "BUSY", false);
            return;
        }
        Map<String, Object> args = new LinkedHashMap<>();
        for (var a : f.args().entrySet()) {
            if (a.getKey().equals("CMD") || a.getKey().equals("EN")) continue;
            args.put(a.getKey(), a.getValue() instanceof Str s ? s.value() : (Object) eval(a.getValue()));
        }
        Map<String, Double> out = new LinkedHashMap<>();
        CallStatus status = io.call(((Str) f.args().get("CMD")).value(), args, state, out);
        set(i, "BUSY", status == CallStatus.PENDING);
        if (status == CallStatus.PENDING) {
            set(i, "DONE", false);
            return;
        }
        state.clear();
        out.forEach((k, v) -> set(i, k, v));
        set(i, "DONE", status == CallStatus.DONE);
        set(i, "ERR", status == CallStatus.FAILED);
        set(i, "Q", status == CallStatus.DONE);
    }
}
