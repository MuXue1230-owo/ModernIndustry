package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.core.gui.MiText;
import io.github.muxue1230.mi.plc.frontend.BasicProgram;

import java.util.ArrayList;
import java.util.List;

/** M6 execution adapter. The game, command line and firmware compiler share one rule parser. */
public final class ControlProgram extends BasicProgram {
    public static final ControlProgram EMPTY = parse("");

    private ControlProgram(BasicProgram parsed) {
        super(parsed, d -> MiText.key(d.code(), d.arguments().toArray()));
    }

    public static ControlProgram parse(String source) {
        return new ControlProgram(BasicProgram.parse(source));
    }

    /** 规则执行时需要的外部能力。 */
    public interface Io {
        /** 读传感器；不存在返回 NaN。 */
        double read(String name);

        /** 执行一个动作。@return 目标是否存在 */
        boolean act(Action action);
    }

    // ---------------- 执行 ----------------

    /**
     * 执行一遍全部规则。
     * @return 本次扫描中找不到的传感器或目标名字（用于提示玩家）
     */
    public List<String> run(Io io) {
        List<String> missing = new ArrayList<>();
        for (Rule r : rules()) {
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
