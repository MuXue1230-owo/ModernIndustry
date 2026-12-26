package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.research.Prototype.Mode;
import io.github.muxue1230.mi.machines.research.Prototype.Subject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.BiConsumer;

import static io.github.muxue1230.mi.machines.gui.client.LabCanvas.*;
import static io.github.muxue1230.mi.machines.research.Prototype.Mode.*;
import static io.github.muxue1230.mi.machines.research.Prototype.Subject.*;

/** A view of this lab's notebook. Opening a node selects a virtual test only.
 * Production still checks actual dossier stacks, including copies from other labs. */
record LabRoutes(LabCanvas c, CompoundTag lab, int x, int y, int w, int h, boolean industry,
                 BiConsumer<Subject, Mode> open) {
    private static final List<Subject> CORE = List.of(CELL, IGBT, SPINDLE, CPU, NETWORK, MEMORY);
    private static final List<Subject> PLANT = List.of(CASTING, RECOVERY, POLYMER, WIRE);

    static List<Subject> subjects(boolean industry) { return industry ? PLANT : CORE; }

    static String label(Subject s, Mode m) {
        if (s == MEMORY) return m == STANDARD ? "4 MHz" : m == BURST ? "8 MHz" : "16 MHz";
        if (s == NETWORK) return tr(m == STANDARD ? "network.wired" : "network.radio");
        return tr("mode." + (s == CPU && !m.pressure() ? "ii_" : "") + id(m));
    }

    static String dossier(Subject s, Mode m) {
        String key = "research.mi." + s.id + m.suffix;
        return Component.translatable(key).getString() + "\n" + Component.translatable(key + ".desc").getString();
    }

    private boolean passed(Subject s, Mode m) {
        return (lab.getCompound(s.id).getInt("passed") & m.bit()) != 0;
    }

    private void node(Subject s, Mode m, int left, int mid, int width, int height) {
        var project = lab.getCompound(s.id);
        boolean ready = (project.getInt("passed") & m.prerequisite()) == m.prerequisite();
        boolean done = passed(s, m);
        String status = done ? tr("tree.done") : !ready ? tr("msg.locked")
                : project.getBoolean("started") ? tr("trial.tip", m.sets) : tr("inputs", item(s.sample).getHoverName().getString());
        int color = done ? ACTIVE : ready ? 0xFF365569 : 0xFF55595B;
        c.button(left, mid - height / 2, width, height, label(s, m), dossier(s, m) + "\n" + status,
                color, () -> open.accept(s, m));
    }

    private void rail(int left, int right, int mid, boolean live) {
        c.box(left, mid - 1, right - left, 2, live ? GREEN : 0xFF768384);
    }

    void draw() {
        GuiDraw.inset(c.g, x, y, w, h, SCREEN);
        var subjects = industry ? PLANT : CORE;
        int row = (h - 4) / subjects.size();
        int height = Math.min(18, row / 2 - 3), dy = height / 2 + 1;
        int root = x + w / 4, width = w * 18 / 100;
        int branch = x + w * 47 / 100, last = x + w * 70 / 100;
        for (int i = 0; i < subjects.size(); i++) {
            var s = subjects.get(i);
            int mid = y + 2 + i * row + row / 2;
            if (i > 0) c.box(x + 4, mid - row / 2, (industry && i % 2 == 1 ? last - x - 14 : w - 8), 1, GRID);
            c.g.renderItem(item(s.sample), x + 5, mid - 8);
            String name = tr("subject." + id(s));
            if (c.font.width(name) > root - x - 27) name = tr("tab." + id(s));
            c.label(name, x + 24, mid - 4, root - x - 27, WHITE);
            c.zone(x + 3, mid - 10, root - x - 4, 20, tr("inputs", item(s.sample).getHoverName().getString()),
                    b -> open.accept(s, STANDARD));
            boolean base = passed(s, STANDARD);
            int fork = (root + width + branch) / 2;
            if (s == MEMORY) {
                rail(root + width, branch, mid, base);
                node(s, BURST, branch, mid, width, height);
                rail(branch + width, last, mid, passed(s, BURST));
                node(s, DENSE, last, mid, width, height);
            } else if (s == NETWORK) {
                rail(root + width, branch, mid, base);
                node(s, FAST, branch, mid, width, height);
            } else {
                rail(root + width, fork, mid, base);
                c.box(fork, mid - dy - 1, 2, 2 * dy + 2, base ? GREEN : 0xFF768384);
                rail(fork, branch, mid - dy, base);
                rail(fork, branch, mid + dy, base);
                node(s, ECO, branch, mid - dy, width, height);
                node(s, s == CPU ? STRESS : FAST, branch, mid + dy, width, height);
            }
            node(s, STANDARD, root, mid, width, height);
            if (s == CPU) {
                rail(branch + width, last, mid + dy, passed(s, STRESS));
                node(s, STRESS_ECO, last, mid + dy, width, height);
            } else if (s == MEMORY) continue;
            else if (!industry) {
                int count = Integer.bitCount(lab.getCompound(s.id).getInt("passed"));
                c.center(count + " / " + s.modes().size(), last + width / 2, mid - 4, count > 0 ? GREEN : GRAY);
            } else if (i % 2 == 1) {
                joint(i == 1 ? "galvanized_steel_plate" : "superconducting_cable", branch + width, last,
                        mid - row - dy, mid + dy, passed(subjects.get(i - 1), ECO), passed(s, FAST));
            }
        }
    }

    private void joint(String item, int edge, int left, int top, int bottom, boolean eco, boolean fast) {
        int join = (edge + left) / 2, mid = (top + bottom) / 2;
        rail(edge, join, top, eco);
        rail(edge, join, bottom, fast);
        c.box(join, top - 1, 2, mid - top + 1, eco ? GREEN : 0xFF768384);
        c.box(join, mid, 2, bottom - mid + 1, fast ? GREEN : 0xFF768384);
        rail(join, left, mid, eco && fast);
        int width = x + w - left - 4;
        GuiDraw.inset(c.g, left, mid - 15, width, 30, 0xFF293C3C);
        var product = item(item);
        c.g.renderItem(product, left + 3, mid - 8);
        c.label(tr("tree." + item), left + 22, mid - 10, width - 24, WHITE);
        c.text(((eco ? 1 : 0) + (fast ? 1 : 0)) + " / 2", left + 22, mid + 2, eco && fast ? GREEN : YELLOW);
        c.zone(left, mid - 15, width, 30, product.getHoverName().getString() + "\n" + tr("tree." + item + ".tip"), null);
    }
}
