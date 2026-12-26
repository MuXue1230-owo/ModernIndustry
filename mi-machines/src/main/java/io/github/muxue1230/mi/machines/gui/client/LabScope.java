package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.research.Experiment;
import io.github.muxue1230.mi.machines.research.Prototype.Subject;

import static io.github.muxue1230.mi.machines.gui.client.LabCanvas.*;

/** Clock-aligned traces. When replay lengths differ, the shorter trace ends at its last real sample. */
record LabScope(LabCanvas c, LabDraft d, int x, int y, int w, int h) {
    String probeName() {
        if (d.subject == Subject.CELL && d.probe > 0) return tr("terminal", d.probe);
        return tr("probe." + id(d.subject) + d.probe);
    }

    int count() { return d.compare ? Math.max(d.trace.length(), d.overlay.length()) : d.trace.length(); }
    private int px(int t) { return x + 5 + t * (w - 11) / Math.max(1, count() - 1); }
    private int py(int v, int min, int max) {
        int available = h - 38;
        return y + 15 + available - Math.clamp((v - min) * available / Math.max(1, max - min), 0, available);
    }

    private String format(int value) {
        return d.subject == Subject.CELL ? half(value) : String.valueOf(value);
    }

    private int threshold() {
        return switch (d.subject) {
            case CASTING, POLYMER, WIRE, RECOVERY, MEMORY -> d.trace.readings().get(d.probe).bound();
            case CELL -> 160;
            case IGBT -> d.probe == 0 ? 1 : d.probe == 3 ? (d.mode == io.github.muxue1230.mi.machines.research.Prototype.Mode.FAST ? 16 : 14) : -1;
            case SPINDLE -> d.probe == 2 ? 0 : d.trace.readings().get(d.probe + 1).bound();
            case NETWORK -> d.probe == 0 ? 64 : d.probe == 1 ? 2 * (1 + d.work.get(1)) : d.probe == 3 ? 0 : -1;
            case CPU -> d.probe == 0 ? d.trace.readings().getFirst().bound() : d.probe == 1 ? d.work.get(2) : -1;
        };
    }

    void draw() {
        GuiDraw.inset(c.g, x, y, w, h, SCREEN);
        String live = probeName() + " " + format(d.trace.sample(d.step, d.probe));
        c.label(live, x + 4, y + 3, w / 2 - 4, CYAN);
        if (d.compare) {
            String ref = d.step >= d.overlay.length() ? "-" : format(d.overlay.sample(d.step, d.probe));
            c.right(tr("reference") + " " + ref, x + w - 5, y + 3, YELLOW);
        } else {
            c.right(d.trace.clock(d.step) + " / " + d.trace.clock(d.trace.length() - 1), x + w - 5, y + 3, GRAY);
        }
        int threshold = threshold();
        int min = d.subject == Subject.CELL ? 140 : 0;
        int max = Math.max(threshold, min + 2);
        for (int n = 0; n < (d.compare ? 2 : 1); n++) {
            Experiment experiment = n == 0 ? d.trace : d.overlay;
            for (int i = 0; i < experiment.length(); i++) {
                int read = experiment.sample(i, d.probe);
                min = Math.min(min, read);
                max = Math.max(max, read);
            }
        }
        int line = y + h - 20;
        for (int i = 0; i < 5; i++) c.box(x + 4, y + 14 + (h - 36) * i / 4, w - 8, 1, GRID);
        for (int i = 0; i < 9; i++) c.box(x + 5 + (w - 11) * i / 8, y + 13, 1, h - 34, GRID);
        if (threshold >= 0) {
            int ty = py(threshold, min, max);
            for (int i = x + 4; i < x + w - 6; i += 5) c.box(i, ty, 3, 1, 0xFFAC6550);
        }
        if (d.compare) plot(d.overlay, min, max, YELLOW);
        plot(d.trace, min, max, CYAN);
        var failure = d.trace.failure();
        if (failure != null && failure.probe() == d.probe) {
            int fx = px(failure.step());
            c.box(fx - 2, y + 12, 5, 2, RED);
            c.box(fx, y + 14, 1, 2, RED);
        }
        int cursor = px(d.step);
        int sample = py(d.trace.sample(d.step, d.probe), min, max);
        c.box(cursor, y + 14, 1, h - 35, WHITE);
        c.box(cursor - 2, sample - 2, 5, 5, SCREEN);
        c.box(cursor - 1, sample - 1, 3, 3, WHITE);
        int hover = at(c.mx);
        if (contains(c.mx, c.my)) {
            int pos = px(hover);
            c.box(pos, y + 14, 1, h - 35, GRAY);
            String msg = tr("frame", d.trace.clock(hover), format(d.trace.sample(hover, d.probe)));
            if (d.compare && hover < d.overlay.length()) msg += "\n" + tr("reference") + " " + format(d.overlay.sample(hover, d.probe));
            c.zone(x, y + 12, w, h - 31, msg, b -> d.seek(hover));
        }
        int at = x + 3;
        c.button(at, line + 2, 16, 15, "|<", () -> d.seek(0));
        c.button(at + 17, line + 2, 15, 15, "<", () -> d.seek(d.step - 1));
        c.button(at + 33, line + 2, 28, 15, d.playing ? "II" : ">", tr(d.playing ? "pause" : "play"), ACTIVE, d::play);
        c.button(at + 62, line + 2, 15, 15, ">", () -> d.seek(d.step + 1));
        c.button(at + 78, line + 2, 16, 15, ">|", () -> d.seek(d.trace.length() - 1));
        c.button(at + 95, line + 2, 23, 15, "x" + d.speed, () -> d.speed = d.speed == 1 ? 4 : d.speed == 4 ? 8 : 1);
        c.button(at + 120, line + 2, w - 126, 15, tr("compare"), tr("compare.tip"), d.compare ? ACTIVE : BUTTON, () -> d.compare = !d.compare);
    }

    private void plot(Experiment trace, int min, int max, int color) {
        for (int i = 1; i < trace.length(); i++) {
            int x1 = px(i - 1), x2 = px(i);
            int y1 = py(trace.sample(i - 1, d.probe), min, max);
            int y2 = py(trace.sample(i, d.probe), min, max);
            c.box(x1, y1, Math.max(1, x2 - x1), 1, color);
            c.box(x2, Math.min(y1, y2), 1, Math.abs(y2 - y1) + 1, color);
        }
    }

    boolean contains(double a, double b) { return a >= x && a < x + w && b >= y + 12 && b < y + h - 19; }
    int at(double mouseX) {
        return Math.clamp((int) Math.round((mouseX - x - 5) * (count() - 1) / (w - 11)), 0, d.trace.length() - 1);
    }
}
