package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.plc.frontend.ParsedProgram.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

import java.util.Map;

/**
 * 把程序排成图（梯形图的触点 / 线圈格子，功能块图的方框，顺序功能图的步与转移），随界面数据发给客户端画。
 * 一个网络一组格子：x 列、y 行（每格 1×1），k 种类，t 标签，s 状态（1 通 / 0 断 / 缺省未知）；v 是并联分支的竖线。
 */
public final class PlcDiagram {
    public static final int MAX_NETWORKS = 40;

    private PlcDiagram() {}

    public static CompoundTag build(PlcProgram p, Map<String, Double> mem) {
        CompoundTag root = new CompoundTag();
        ListTag nets = new ListTag();
        for (Network n : p.networks()) {
            if (nets.size() >= MAX_NETWORKS) break;
            Net net = new Net(n.line(), mem);
            switch (n.stmt()) {
                case Rung r -> net.rung(r);
                case FbCall f -> net.box(0, 0, f);
                case UserFbCall u -> net.cell(0, 0, "fb", u.fbType() + " " + u.instance(), mem.get(u.instance() + ".Q"));
                case Assign a -> net.cell(0, 0, "assign", a.target().key() + " := " + label(a.value()), mem.get(a.target().key()));
                case Act a -> net.cell(0, 0, "act", actLabel(a), null);
                case If f -> net.cell(0, 0, "assign", "IF " + label(f.conditions().get(0)) + " THEN …", null);
                case Case c -> net.cell(0, 0, "assign", "CASE " + label(c.selector()) + " OF …", null);
                case For f -> net.cell(0, 0, "assign", "FOR " + f.variable().key() + " := " + label(f.from()) + " TO " + label(f.to()) + " …", null);
                case While w -> net.cell(0, 0, "assign", "WHILE " + label(w.condition()) + " DO …", null);
                case Repeat r -> net.cell(0, 0, "assign", "REPEAT … UNTIL " + label(r.until()), null);
                case Return r -> net.cell(0, 0, "act", "RETURN", null);
                case Exit e -> net.cell(0, 0, "act", "EXIT", null);
                case Yield y -> net.cell(0, 0, "act", "YIELD", null);
                case TaskCtrl tc -> net.cell(0, 0, "act", tc.verb() + "(" + tc.taskName() + ")", null);
            }
            nets.add(net.tag("ld"));
        }
        if (!p.steps().isEmpty()) {
            Net net = new Net(0, mem);
            int y = 0;
            for (Step s : p.steps()) {
                net.cell(0, y, s.initial() ? "step0" : "step", s.name(), mem.get(s.name() + ".X"));
                int x = 3;
                for (Stmt a : s.actions()) {
                    if (x > 9) break;
                    String t = switch (a) {
                        case Assign as -> (as.kind() == AssignKind.SET ? "S " : as.kind() == AssignKind.RESET ? "R " : "") + as.target().key();
                        case Act ac -> actLabel(ac);
                        default -> "…";
                    };
                    net.cell(x, y, "action", t, null);
                    x += 3;
                }
                y++;
                for (Transition t : p.transitions()) {
                    if (!t.from().equals(s.name())) continue;
                    net.cell(0, y++, "trans", "→ " + t.to() + "：" + label(t.condition()), null);
                }
            }
            nets.add(net.tag("sfc"));
        }
        root.put("nets", nets);
        return root;
    }

    static String actLabel(Act a) {
        return a.verb() + (a.target().isEmpty() ? "" : " " + a.target()) + (a.value() == null ? "" : " " + label(a.value()));
    }

    static String label(Expr e) {
        return switch (e) {
            case Ref r -> r.key();
            case Num n -> n.value() == Math.rint(n.value()) ? Long.toString((long) n.value()) : Double.toString(n.value());
            case Str s -> "\"" + s.value() + "\"";
            case Binary b -> label(b.a()) + " " + b.op() + " " + label(b.b());
            case Unary u -> (u.op().equals("NOT") ? "NOT " : "-") + label(u.e());
            case Fn f -> f.name() + "(…)";
            case UserCallExpr u -> u.name() + "(…)";
        };
    }

    private static final class Net {
        final int line;
        final Map<String, Double> mem;
        final ListTag cells = new ListTag();
        final ListTag vlines = new ListTag();
        int w, h;

        Net(int line, Map<String, Double> mem) {
            this.line = line;
            this.mem = mem;
        }

        void cell(int x, int y, String kind, String text, Double state) {
            CompoundTag c = new CompoundTag();
            c.putInt("x", x);
            c.putInt("y", y);
            c.putString("k", kind);
            c.putString("t", text);
            if (state != null) c.putBoolean("s", state != 0);
            cells.add(c);
            w = Math.max(w, x + 1);
            h = Math.max(h, y + 1);
        }

        void vline(int x, int y0, int y1) {
            if (y1 <= y0) return;
            CompoundTag v = new CompoundTag();
            v.putInt("x", x);
            v.putInt("a", y0);
            v.putInt("b", y1);
            vlines.add(v);
        }

        void box(int x, int y, FbCall f) {
            cell(x, y, "fb", f.type() + " " + f.instance(), mem.get(f.instance() + ".Q"));
        }

        void rung(Rung r) {
            int[] size = layout(r.condition(), 0, 0);
            int x = size[0];
            int y = 0;
            for (Out o : r.outputs()) {
                switch (o.kind()) {
                    case "FB" -> box(x, y, o.fb());
                    case "ACT" -> cell(x, y, "act", actLabel(o.act()), null);
                    case "MOVE" -> cell(x, y, "move", o.target().key() + " := " + label(o.value()), mem.get(o.target().key()));
                    default -> cell(x, y, o.kind().toLowerCase(java.util.Locale.ROOT), o.target().key(), mem.get(o.target().key()));
                }
                y++;
            }
            vline(x, 0, y - 1);
        }

        /** @return {宽, 高} */
        int[] layout(Contact c, int x, int y) {
            return switch (c) {
                case Element e -> {
                    Double s = e.expr() instanceof Ref r ? mem.get(r.key()) : null;
                    cell(x, y, e.kind().toLowerCase(java.util.Locale.ROOT), e.label(), s);
                    yield new int[]{1, 1};
                }
                case Series s -> {
                    int cx = x, hh = 1;
                    for (Contact i : s.items()) {
                        int[] r = layout(i, cx, y);
                        cx += r[0];
                        hh = Math.max(hh, r[1]);
                    }
                    yield new int[]{cx - x, hh};
                }
                case Parallel p -> {
                    int cy = y, ww = 0;
                    int[][] sizes = new int[p.branches().size()][];
                    int[] tops = new int[sizes.length];
                    for (int i = 0; i < sizes.length; i++) {
                        tops[i] = cy;
                        sizes[i] = layout(p.branches().get(i), x, cy);
                        ww = Math.max(ww, sizes[i][0]);
                        cy += sizes[i][1];
                    }
                    for (int i = 0; i < sizes.length; i++) {
                        for (int k = x + sizes[i][0]; k < x + ww; k++) cell(k, tops[i], "wire", "", null);
                    }
                    vline(x, y, tops[tops.length - 1]);
                    vline(x + ww, y, tops[tops.length - 1]);
                    yield new int[]{ww, cy - y};
                }
            };
        }

        CompoundTag tag(String kind) {
            CompoundTag t = new CompoundTag();
            t.putString("kind", kind);
            t.putInt("line", line);
            t.putInt("w", w);
            t.putInt("h", h);
            t.put("cells", cells);
            t.put("v", vlines);
            return t;
        }
    }
}
