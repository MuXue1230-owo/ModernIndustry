package io.github.muxue1230.mi.machines.control;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 基础控制器的规则表（主规格 5.4 MVP：条件 + 动作）。每行一条规则：
 * <pre>
 * # 注释
 * IF boiler.temperature > 300 THEN STOP boiler
 * IF tank < 1000 AND redstone = 0 THEN VALVE inlet 100; START pump ELSE VALVE inlet 0
 * 如果 温度 >= 950 则 停止 电解槽 否则 启动 电解槽
 * </pre>
 * 条件里的名字是传感器（或 redstone：控制器收到的红石信号），比较符 &gt; &lt; &gt;= &lt;= = !=，用 AND / OR 连接（从左到右，不分优先级）。
 * 动作：START 名字、STOP 名字、VALVE 名字 开度（或 AUTO 交还自动调节）、SIGNAL 0–15（控制器自己输出红石）。多个动作用分号隔开。
 * 关键字不分大小写，也可以写中文：如果 / 则 / 否则 / 并且 / 或者 / 启动 / 停止 / 阀门 / 信号。
 */
public final class ControlProgram {
    /** 规则执行时需要的外部能力。 */
    public interface Io {
        /** 读传感器；不存在返回 NaN。 */
        double read(String name);

        /** 执行一个动作。@return 目标是否存在 */
        boolean act(Action action);
    }

    public enum Op {
        GT(">"), LT("<"), GE(">="), LE("<="), EQ("="), NE("!=");
        final String symbol;

        Op(String symbol) {
            this.symbol = symbol;
        }

        boolean test(double a, double b) {
            return switch (this) {
                case GT -> a > b;
                case LT -> a < b;
                case GE -> a >= b;
                case LE -> a <= b;
                case EQ -> Math.abs(a - b) < 1e-9;
                case NE -> Math.abs(a - b) >= 1e-9;
            };
        }
    }

    public record Term(String sensor, Op op, double value) {}

    /** @param and 与前一项的连接：true = AND，false = OR（第一项忽略） */
    public record Clause(boolean and, Term term) {}

    public enum Verb { START, STOP, VALVE, SIGNAL, REPLACE }

    public record Action(Verb verb, String target, int value, String arg) {
        public Action(Verb verb, String target, int value) {
            this(verb, target, value, "");
        }
    }

    public record Rule(int line, List<Clause> condition, List<Action> then, List<Action> otherwise) {
        public Rule {
            condition = List.copyOf(condition);
            then = List.copyOf(then);
            otherwise = List.copyOf(otherwise);
        }
    }

    public record Error(int line, String message) {}

    private final List<Rule> rules;
    private final List<Error> errors;

    private ControlProgram(List<Rule> rules, List<Error> errors) {
        this.rules = List.copyOf(rules);
        this.errors = List.copyOf(errors);
    }

    public List<Rule> rules() {
        return rules;
    }

    public List<Error> errors() {
        return errors;
    }

    public static final ControlProgram EMPTY = new ControlProgram(List.of(), List.of());

    /** 每次扫描的指令数：每条规则 1 条 + 每个条件 1 条 + 每个动作 1 条。 */
    public int cost() {
        int n = 0;
        for (Rule r : rules) n += 1 + r.condition().size() + Math.max(r.then().size(), r.otherwise().size());
        return n;
    }

    // ---------------- 解析 ----------------

    public static ControlProgram parse(String source) {
        List<Rule> rules = new ArrayList<>();
        List<Error> errors = new ArrayList<>();
        String[] lines = source.replace("\r", "").split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue;
            try {
                rules.add(parseRule(i + 1, normalize(line)));
            } catch (IllegalArgumentException e) {
                errors.add(new Error(i + 1, e.getMessage()));
            }
        }
        return new ControlProgram(rules, errors);
    }

    /** 中文关键字换成英文，比较符两边补空格。 */
    static String normalize(String line) {
        String s = " " + line + " ";
        String[][] words = {{"如果", "IF"}, {"否则", "ELSE"}, {"则", "THEN"}, {"并且", "AND"}, {"或者", "OR"},
                {"启动", "START"}, {"停止", "STOP"}, {"阀门", "VALVE"}, {"信号", "SIGNAL"}, {"更换", "REPLACE"}, {"；", ";"}};
        for (String[] w : words) s = s.replace(w[0], " " + w[1] + " ");
        s = s.replace(">=", " >= ").replace("<=", " <= ").replace("!=", " != ")
                .replaceAll("(?<![<>!=])([<>])(?!=)", " $1 ").replaceAll("(?<![<>!])=", " = ").replace(";", " ; ");
        return s.strip().replaceAll("\\s+", " ");
    }

    private static Rule parseRule(int line, String s) {
        List<String> t = List.of(s.split(" "));
        if (t.isEmpty() || !t.get(0).equalsIgnoreCase("IF")) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.rule_if"));
        int then = indexOf(t, "THEN");
        if (then < 0) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.missing_then"));
        int otherwise = indexOf(t, "ELSE");
        List<Clause> cond = parseCondition(t.subList(1, then));
        List<Action> a = parseActions(t.subList(then + 1, otherwise < 0 ? t.size() : otherwise));
        List<Action> b = otherwise < 0 ? List.of() : parseActions(t.subList(otherwise + 1, t.size()));
        if (a.isEmpty()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_action"));
        return new Rule(line, cond, a, b);
    }

    private static int indexOf(List<String> t, String word) {
        for (int i = 0; i < t.size(); i++) if (t.get(i).equalsIgnoreCase(word)) return i;
        return -1;
    }

    private static List<Clause> parseCondition(List<String> t) {
        List<Clause> out = new ArrayList<>();
        int i = 0;
        boolean and = true;
        while (i < t.size()) {
            if (i + 3 > t.size()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.incomplete_condition", String.join(" ", t.subList(i, t.size()))));
            Op op = null;
            for (Op o : Op.values()) if (o.symbol.equals(t.get(i + 1))) op = o;
            if (op == null) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.unknown_operator", t.get(i + 1)));
            out.add(new Clause(and, new Term(t.get(i), op, number(t.get(i + 2)))));
            i += 3;
            if (i < t.size()) {
                String c = t.get(i).toUpperCase(Locale.ROOT);
                if (!c.equals("AND") && !c.equals("OR")) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.need_and_or", t.get(i)));
                and = c.equals("AND");
                i++;
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_condition"));
        return out;
    }

    private static List<Action> parseActions(List<String> t) {
        List<Action> out = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        for (int i = 0; i <= t.size(); i++) {
            if (i == t.size() || t.get(i).equals(";")) {
                if (!cur.isEmpty()) out.add(parseAction(cur));
                cur.clear();
            } else {
                cur.add(t.get(i));
            }
        }
        return out;
    }

    private static Action parseAction(List<String> t) {
        Verb v;
        try {
            v = Verb.valueOf(t.get(0).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.unknown_action", t.get(0)));
        }
        return switch (v) {
            case START, STOP -> {
                if (t.size() != 2) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.need_name_after", v));
                yield new Action(v, t.get(1), 0);
            }
            case VALVE -> {
                if (t.size() != 3) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.valve_syntax"));
                // AUTO（自动）：把开度交还设施自己调节（汽轮机调速阀）
                String w = t.get(2);
                int pct = w.equalsIgnoreCase("AUTO") || w.equals("自动") ? -1 : (int) number(w);
                if (pct > 100 || pct < -1) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.valve_range"));
                yield new Action(v, t.get(1), pct);
            }
            case SIGNAL -> {
                if (t.size() != 2) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.signal_syntax"));
                int n = (int) number(t.get(1));
                if (n < 0 || n > 15) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.signal_range"));
                yield new Action(v, "", n);
            }
            case REPLACE -> {
                if (t.size() != 3) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.replace_syntax"));
                yield new Action(v, t.get(1), 0, t.get(2).toLowerCase(Locale.ROOT));
            }
        };
    }

    private static double number(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.not_number", s));
        }
    }

    // ---------------- 执行 ----------------

    /**
     * 执行一遍全部规则。
     * @return 本次扫描中找不到的传感器或目标名字（用于提示玩家）
     */
    public List<String> run(Io io) {
        List<String> missing = new ArrayList<>();
        for (Rule r : rules) {
            boolean result = true;
            boolean first = true;
            boolean valid = true;
            for (Clause c : r.condition()) {
                double v = io.read(c.term().sensor());
                if (Double.isNaN(v)) {
                    missing.add(c.term().sensor());
                    valid = false;
                    break;
                }
                boolean b = c.term().op().test(v, c.term().value());
                result = first ? b : c.and() ? result && b : result || b;
                first = false;
            }
            if (!valid) continue;
            for (Action a : result ? r.then() : r.otherwise()) {
                if (!io.act(a) && a.verb() != Verb.SIGNAL) missing.add(a.target());
            }
        }
        return missing;
    }
}
