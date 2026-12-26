package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.research.Experiment;
import io.github.muxue1230.mi.machines.research.Experiment.Metric;
import io.github.muxue1230.mi.machines.research.Experiment.Reading;

import static io.github.muxue1230.mi.machines.gui.client.LabCanvas.*;

record LabReadings(LabCanvas c, LabDraft d, int x, int y, int w, int h) {
    private static final String[] TOOLS = {"sectioning_stage", "microscopy_station", "spectrometer"};

    static String value(Reading r, int v) {
        return v == Integer.MAX_VALUE ? "-" : r.metric() == Metric.VOLTAGE ? half(v) : Integer.toString(v);
    }

    static String label(Reading r) { return tr("metric." + id(r.metric())); }
    static String failure(Experiment trace, Reading r) { return tr("failure", trace.clock(r.step()), label(r), value(r, r.observed())); }

    void draw(boolean started) {
        var trace = d.trace;
        int row = Math.clamp(h / 11, 12, 17);
        int bar = 14 + trace.readings().size() * row + 3;
        GuiDraw.inset(c.g, x, y, w, bar, SCREEN);
        c.text(tr("limits"), x + 4, y + 4, WHITE);
        c.right(tr(trace.pass() ? "ok" : "ng"), x + w - 4, y + 4, trace.pass() ? GREEN : RED);
        int ty = y + 14;
        for (var reading : trace.readings()) {
            String value = value(reading, reading.value());
            String limit = (reading.metric().minimum ? "≥" : "≤") + value(reading, reading.bound());
            String note = label(reading) + " " + value + "   " + limit;
            if (!reading.pass()) note += "\n" + failure(trace, reading);
            if (c.over(x, ty, w, row)) c.box(x + 1, ty, w - 2, row, GRID);
            int color = reading.pass() ? GREEN : RED;
            int textY = ty + (row - 8) / 2;
            c.box(x + 3, textY + 2, 3, 4, color);
            int actual = x + w - 4 - Math.max(23, c.font.width(limit) + 4);
            c.label(label(reading), x + 9, textY, actual - x - 12 - c.font.width(value), GRAY);
            c.right(value, actual, textY, color);
            c.right(limit, x + w - 4, textY, GRAY);
            c.zone(x, ty, w, row, note, b -> {
                d.probe = reading.probe();
                d.seek(reading.step());
            });
            ty += row;
        }
        ty = y + bar + 4;
        int third = (w - 2) / 3;
        for (int i = 0; i < 3; i++) {
            int at = x + i * (third + 1), k = i;
            c.bevel(at, ty, third, 20, c.over(at, ty, third, 20) ? 0xFF667199 : d.tool == i ? ACTIVE : BUTTON, d.tool != i);
            c.g.renderItem(item(TOOLS[i]), at + (third - 16) / 2, ty + 2);
            c.zone(at, ty, third, 20, item(TOOLS[i]).getHoverName().getString(), b -> d.tool = k);
        }
        ty += 23;
        GuiDraw.inset(c.g, x, ty, w, h - (ty - y), PAPER);
        c.label(tr("tool." + d.tool), x + 4, ty + 4, w - 8, MUTED);
        c.wrap(started ? clue() : tr("sealed"), x + 4, ty + 16, w - 8, y + h - ty - 17, INK);
    }

    String clue() {
        Experiment e = d.trace;
        int t = d.step;
        String key = "clue." + id(d.subject) + d.tool;
        return switch (d.subject) {
            case CELL -> switch (d.tool) {
                case 0 -> tr(key, e.b(t), 6 - e.b(t));
                case 1 -> tr(key, half(e.a(t)), half(e.sample(t, d.probe)));
                default -> tr(key, e.readings().get(2).value(), e.readings().get(2).bound());
            };
            case IGBT -> switch (d.tool) {
                case 0 -> tr(key, e.a(t), e.b(t));
                case 1 -> tr(key, t / 20 + 1, e.sample(t, 1), e.sample(t, 2), e.sample(t, 3));
                default -> tr(key, d.work.get(2) == 1 ? tr("linked") : tr("independent"), e.readings().get(1).value());
            };
            case SPINDLE -> switch (d.tool) {
                case 0 -> tr(key, e.a(t), e.b(t), (e.flags(t) & Experiment.LIFT) != 0 ? tr("lift") : tr("level"));
                case 1 -> tr(key, e.sample(t, 2), e.sample(t, 0));
                default -> tr(key, e.sample(t, 1), e.readings().get(2).bound());
            };
            case CASTING, POLYMER, WIRE, RECOVERY -> switch (d.tool) {
                case 0 -> tr(key, e.a(t), e.b(t));
                case 1 -> tr(key, e.sample(t, 1), e.sample(t, 2));
                default -> tr(key, e.sample(t, 0), e.sample(t, 3), e.readings().get(3).bound());
            };
            case MEMORY -> switch (d.tool) {
                case 0 -> tr(key, (t >> 1) & 1, e.a(t), e.b(t));
                case 1 -> tr(key, e.strobe(t), e.sample(t, 0));
                default -> tr(key, e.sample(t, 2), e.readings().get(2).bound(), e.sample(t, 3), e.readings().get(3).bound());
            };
            case NETWORK -> switch (d.tool) {
                case 0 -> tr(key, e.a(t), e.b(t), e.sample(t, 1));
                case 1 -> tr(key, e.sample(t, 3), e.stalls(), e.sample(t, 0));
                default -> tr(key, e.peakBuffer(), e.readings().get(2).value(), e.readings().get(2).bound());
            };
            case CPU -> switch (d.tool) {
                case 0 -> tr(key, e.a(t), e.sample(t, 2), e.sample(t, 1));
                case 1 -> {
                    int f = e.flags(t);
                    String state = (f & Experiment.LOST) != 0 ? "lost" : (f & Experiment.STORED) != 0 ? "stored"
                            : (f & Experiment.STALL) != 0 ? "stall" : (f & Experiment.DEPENDENCY) != 0 ? "wait"
                            : e.sample(t, 3) != 0 ? "blocked" : "open";
                    yield tr(key, t, tr("cpu." + state), e.b(t) == 0 ? "-" : Integer.toString(e.b(t)), e.stalls());
                }
                default -> tr(key, e.peakBuffer(), e.readings().get(2).value(), e.readings().get(2).bound());
            };
        };
    }
}
