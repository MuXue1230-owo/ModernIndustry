package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.research.Experiment;

import static io.github.muxue1230.mi.machines.gui.client.LabCanvas.*;

/** Mutable parts are raised, read-only probe taps are drawn on the recessed board. */
record LabDiagram(LabCanvas c, LabDraft d, int x, int y, int w, int h) {
    private static final int BOARD = 0xFF263637;
    private static final int[] CELL_COLORS = {0xFF517754, 0xFF90633A, 0xFF346E80};

    void draw() {
        GuiDraw.inset(c.g, x, y, w, h, SCREEN);
        switch (d.subject) {
            case CELL -> cells();
            case IGBT -> inverter();
            case SPINDLE -> spindle();
            case CPU -> cpu();
            case NETWORK -> network();
            case MEMORY -> memory();
            case CASTING, POLYMER, WIRE, RECOVERY -> industrial();
        }
    }

    private int get(int n) { return d.work.get(n); }
    private boolean on(int n) { return get(n) != 0; }

    private void part(int left, int top, int width, int height, int index, String name, String text, int color, String hint) {
        boolean hot = c.over(left, top, width, height);
        c.bevel(left, top, width, height, hot ? 0xFF546896 : color, true);
        if (name.isEmpty()) {
            c.center(c.fit(text, width - 4), left + width / 2, top + (height - 8) / 2, WHITE);
        } else {
            c.label(name, left + 4, top + (height - 8) / 2, width - 10 - c.font.width(text), WHITE);
            c.right(text, left + width - 4, top + (height - 8) / 2, YELLOW);
        }
        c.zone(left, top, width, height, hint + "\n" + tr("edit"), b -> d.edit(d.work.cycle(index, b == 1 ? -1 : 1)));
    }

    private void industrial() {
        String key = id(d.subject) + ".";
        int slot = (w - 8) / 3, bar = Math.clamp(h / 5, 13, 19);
        for (int i = 0; i < 6; i++) {
            part(x + 3 + (i % 3) * (slot + 1), i < 3 ? y + 3 : y + h - bar - 3, slot, bar,
                    i, tr(key + "part" + i), Integer.toString(d.work.dial(i)),
                    i < 3 ? 0xFF365569 : 0xFF52694B, tr(key + "tip" + i));
        }
        int mid = y + h / 2, center = x + w / 2;
        int height = Math.clamp(h - 2 * bar - 14, 14, 46);
        int top = mid - height / 2, left = x + 7, right = x + w - 7;
        int a = d.trace.a(d.step), b = d.trace.b(d.step);
        int v1 = d.trace.sample(d.step, 1), v2 = d.trace.sample(d.step, 2);
        switch (d.subject) {
            case CASTING -> {
                // Two half-moulds. A solid cap marks a frozen gate.
                c.box(center - 29, top, 58, 2, YELLOW);
                for (int i = 0; i < 2; i++) {
                    int cx = center + (i == 0 ? -28 : 28);
                    boolean frozen = d.step + 1 > (i == 0 ? 7 : 9) + d.work.dial(4 + i);
                    int level = i == 0 ? a : b;
                    c.box(cx - 2, top, 4, 6, frozen ? GRAY : YELLOW);
                    tank(cx, top + 5, 32, height - 5, level, 50, 0xFFED923B);
                }
            }
            case POLYMER -> {
                tank(center, top, 44, height, v2, 24, 0xFFDD8734);
                c.box(center - 1, top, 2, height - 3, WHITE);
                int reach = d.step % 2 == 0 ? 13 : 6;
                c.box(center - reach, mid + 1, 2 * reach, 2, WHITE);
                for (int side : new int[]{-1, 1})
                    c.box(center + side * 26, top + 2, 3, height - 4, v1 > 9 ? CYAN : GRID);
            }
            case WIRE -> {
                int bound = d.trace.readings().get(1).bound();
                c.box(center - 40, mid - 1, 80, 3, GRAY);
                for (int i = 0; i < 2; i++) {
                    int heat = i == 0 ? v1 : v2;
                    int color = heat > bound ? RED : heat * 2 > bound ? YELLOW : CYAN;
                    for (int j = 0; j < 6; j++)
                        c.box(center - 34 + i * 40 + j * 5, mid - 5, 3, 11, color);
                }
                c.box(center - 38, top, 76, 2, a == b ? GRID : GREEN);
            }
            case RECOVERY -> {
                tank(center, top, 50, height, v2, 12, 0xFFA08151);
                for (int i = -18; i <= 18; i += 6)
                    c.box(center + i, top + 2, 2, height - 4, b > 0 ? CYAN : GRAY);
                c.box(center - 30, mid - 1, 60, 2, b > 0 ? CYAN : WHITE);
            }
            default -> throw new IllegalStateException();
        }
        c.text(tr(key + "left", a), left, mid - 4, CYAN);
        c.right(tr(key + "right", b), right, mid - 4, YELLOW);
    }

    private void tank(int cx, int top, int width, int height, int value, int max, int color) {
        int left = cx - width / 2;
        c.box(left, top, width, height, GRID);
        int fill = (height - 4) * Math.min(value, max) / max;
        if (fill > 0) c.box(left + 2, top + height - fill - 2, width - 4, fill, color);
    }

    private void memory() {
        int slot = (w - 8) / 3, bar = Math.clamp(h / 5, 13, 19);
        for (int i = 0; i < 6; i++) {
            part(x + 3 + (i % 3) * (slot + 1), i < 3 ? y + 3 : y + h - bar - 3, slot, bar,
                    i, tr("memory.part" + i), Integer.toString(d.work.dial(i)),
                    i < 3 ? 0xFF365569 : 0xFF52694B, tr("memory.tip" + i));
        }
        int mid = y + h / 2, pitch = (w - 12) / 14;
        int open = d.trace.a(d.step), close = d.trace.b(d.step), sample = d.trace.strobe(d.step);
        int slack = d.trace.sample(d.step, 0);
        for (int i = 0; i < 14; i++) {
            int tick = x + 6 + i * pitch;
            int color = i > open && i < close ? 0xFF317557 : GRID;
            c.box(tick, mid - 5, pitch - 1, 11, color);
            if (i == sample) c.box(tick + pitch / 2 - 1, mid - 8, 2, 17, slack >= 1 ? YELLOW : RED);
            if (h - 2 * bar >= 50) c.center(Integer.toString(i), tick + pitch / 2, mid + 9, GRAY);
        }
        String hint = tr("memory.eye", open, sample, close, slack);
        if (h - 2 * bar >= 50) c.center(c.fit(hint, w - 10), x + w / 2, mid - 19, WHITE);
        c.zone(x + 5, mid - 7, w - 10, 15, hint, b -> d.probe = 0);
    }

    private void network() {
        int slot = (w - 9) / 3, bar = Math.clamp(h / 5, 13, 19), bottom = y + h - bar - 3;
        int mid = y + h / 2, left = x + 7;
        int capacity = 2 * (get(1) + 1), queued = d.trace.sample(d.step, 1);
        for (int i = 0; i < 3; i++) {
            int n = i == 1 ? capacity : 2 << get(i);
            part(x + 3 + i * (slot + 1), y + 3, slot, bar, i, tr("network.part" + i), Integer.toString(n),
                    0xFF365569, tr("network.tip" + i));
        }
        int width = (w - 9) / 2;
        for (int i = 3; i <= 4; i++)
            part(x + 3 + (i - 3) * (width + 3), bottom, width, bar, i, tr("network.part" + i),
                    tr(on(i) ? "on" : "off"), on(i) ? 0xFF426653 : 0xFF475863, tr("network.tip" + i));
        c.box(left, mid - 1, w - 14, 2, GRID);
        c.text("+" + d.trace.a(d.step), left, mid - 5, CYAN);
        c.right("-" + d.trace.b(d.step), x + w - 7, mid - 5, YELLOW);
        int space = (w - 62) / capacity;
        for (int i = 0; i < capacity; i++)
            c.box(x + 31 + i * space, mid - 5, space - 1, 10, i < queued ? CYAN : BOARD);
        if (h - bar * 2 >= 42) {
            c.center(queued + " / " + capacity + " KiB", x + w / 2, mid - 17, WHITE);
            c.center(tr("network.received", d.trace.sample(d.step, 0), d.trace.sample(d.step, 3)),
                    x + w / 2, mid + 8, d.trace.sample(d.step, 3) > 0 ? RED : GREEN);
        }
        c.zone(x + 3, mid - 6, w - 6, 12, tr("network.tip1"), b -> d.probe = 1);
    }

    private void cells() {
        int rail = Math.clamp(w / 6, 31, 48);
        int cw = (w - 2 * rail - 12) / 3, ch = (h - 9) / 2;
        for (int i = 0; i < 2; i++) {
            int rx = i == 0 ? x + 3 : x + w - rail - 3;
            int count = i == 0 ? d.trace.b(d.step) : 6 - d.trace.b(d.step);
            int bright = i == 0 ? CYAN : YELLOW;
            int trunk = i == 0 ? rx + rail - 4 : rx + 1;
            int thick = on(i + 12) ? 4 : 2;
            c.box(trunk, y + 6, thick, h - 12, bright);
            int mid = rx + rail / 2 + (i == 0 ? -1 : 2);
            c.center((i == 0 ? "A " : "B ") + count, mid, y + 6, bright);
            part(rx + (i == 0 ? 0 : 5), y + h / 2 - 8, rail - 6, 16, i + 12, "",
                    on(i + 12) ? "++" : "+", 0xFF475857, tr("gauge", i == 0 ? "A" : "B"));
            c.center(on(i + 12) ? "2" : "1", mid, y + h - 14, GRAY);
        }
        for (int i = 0; i < 6; i++) {
            int cx = x + rail + 6 + i % 3 * cw, cy = y + 3 + i / 3 * (ch + 2);
            int kind = get(i), line = get(i + 6), voltage = d.trace.sample(d.step, i + 1);
            int edge = line == 0 ? CYAN : YELLOW;
            int pad = Math.min(18, cw / 3);
            int n = i + 1;
            String name = tr("cell." + kind);
            if (d.probe == n) c.box(cx - 1, cy - 1, cw, ch + 2, WHITE);
            c.box(cx, cy, cw - 2, ch, BOARD);
            String shortName = (cw < 48 ? "" : n + " ") + name;
            part(cx, cy, cw - 2, ch - 13, i, "", shortName, CELL_COLORS[kind], tr("unit", n, name, tr("cell." + kind + ".spec")));
            int sy = cy + ch - 13;
            part(cx, sy, pad, 13, i + 6, "", line == 0 ? "A" : "B", line == 0 ? 0xFF346C70 : 0xFF856331, tr("tap", n));
            c.box(cx + pad, sy + 11, cw - pad - 2, 1, edge);
            c.center(half(voltage), cx + pad + (cw - 2 - pad) / 2, sy + 2, voltage < 160 ? RED : WHITE);
            c.zone(cx + pad, sy, cw - pad - 2, 13, tr("pin", n, half(voltage)), b -> d.probe = n);
        }
    }

    private void inverter() {
        int gap = 3, col = (w - 9) / 2, bar = Math.clamp(h / 5, 14, 19);
        int right = x + 6 + col, y2 = y + h - 3 - bar;
        for (int i = 0; i < 2; i++) {
            int at = x + 3 + i * (col + gap);
            part(at, y + 3, col, bar, i, tr("gap." + i), Integer.toString(get(i)), 0xFF455357, tr("gap." + i + ".tip"));
        }
        part(x + 3, y2, col, bar, 2, "", tr(on(2) ? "linked" : "independent"), on(2) ? 0xFF426653 : 0xFF475863, tr("link.tip"));
        part(right, y2, col, bar, 3, tr("trim"), tr(on(3) ? "on" : "off"), 0xFF455357, tr("trim.tip"));
        int l = x + 24, top = y + bar + 6, half = (y2 - top - 1) / 2;
        int unit = (w - 28) / 20, offset = d.step / 20 * 20;
        for (int row = 0; row < 2; row++) {
            int py = top + row * half;
            int channel = row + 1;
            c.text(row == 0 ? "H" : "L", x + 9, py + (half - 8) / 2, row == 0 ? CYAN : YELLOW);
            for (int j = 0; j < 20; j++) {
                int px = l + unit * j;
                int value = d.trace.sample(offset + j, channel);
                int color = row == 0 ? CYAN : YELLOW;
                if (d.trace.sample(offset + j, 0) == 2) color = RED;
                if (d.step == offset + j) c.box(px - 1, py - 1, unit + 1, half, WHITE);
                c.box(px, py, unit - 1, half - 2, value != 0 ? color : GRID);
                int target = offset + j;
                c.zone(px, py, unit, half, tr("frame", target + 1, value), b -> { d.probe = channel; d.seek(target); });
            }
        }
    }

    private void spindle() {
        int unit = Math.min((h - 4) / 9, (w - 88) / 9);
        int ox = x + (w / 2 - unit * 9) / 2 + unit / 2, oy = y + (h - unit * 9) / 2 + unit / 2;
        for (int i = 0; i < 9; i++) for (int j = 0; j < 9; j++) {
            c.box(ox + unit * i - unit / 2, oy + unit * j - unit / 2, unit - 1, unit - 1,
                    i < 1 || i > 7 || j < 1 || j > 7 ? BOARD : 0xFF455456);
        }
        for (int i = 0; i < d.trace.length(); i++) {
            int px = ox + d.trace.a(i) * unit, py = oy + d.trace.b(i) * unit;
            boolean fault = d.trace.sample(i, 2) != 0;
            int color = fault ? RED : (d.trace.flags(i) & Experiment.LIFT) != 0 ? YELLOW : i <= d.step ? CYAN : 0xFF82A3A3;
            if (i > 0) {
                int beforeX = ox + d.trace.a(i - 1) * unit, beforeY = oy + d.trace.b(i - 1) * unit;
                c.box(Math.min(px, beforeX), Math.min(py, beforeY), Math.abs(px - beforeX) + 1, Math.abs(py - beforeY) + 1, color);
            }
            int mark = (d.trace.flags(i) & Experiment.CUT) != 0 ? 3 : 1;
            c.box(px - mark, py - mark, mark * 2 + 1, mark * 2 + 1, color);
            int target = i;
            c.zone(px - unit / 2, py - unit / 2, unit, unit, tr("point", i + 1, d.trace.a(i), d.trace.b(i)), b -> d.seek(target));
        }
        for (int n = 0; n < 2; n++) {
            int px = ox + 4 * unit, py = oy + (get(n) + 1 + n * 4) * unit;
            int k = n;
            c.bevel(px - unit / 2, py - unit / 2, unit, unit, 0xFFBC8339, true);
            c.zone(px - unit / 2, py - unit / 2, unit, unit, tr("clamp.tip"), b -> d.edit(d.work.cycle(k, b == 1 ? -1 : 1)));
        }
        int px = ox + d.trace.a(d.step) * unit, py = oy + d.trace.b(d.step) * unit;
        c.box(px - 3, py - 3, 7, 7, WHITE);
        c.box(px - 2, py - 2, 5, 5, d.trace.sample(d.step, 2) != 0 ? BAD : 0xFF17776F);
        int col = (w - w / 2 - 6) / 2, row = (h - 5) / 3;
        for (int i = 0; i < 6; i++) {
            int left = x + w / 2 + i % 2 * (col + 1), top = y + 3 + i / 2 * row;
            String value = switch (i) {
                case 2 -> tr(on(i) ? "reverse" : "forward");
                case 3 -> tr(on(i) ? "lift" : "level");
                default -> tr("axis." + i) + " " + (get(i) + (i == 1 ? 5 : 1));
            };
            part(left, top, col, row - 1, i, "", value, i < 2 ? 0xFF815E39 : 0xFF415358, tr("axis." + i + ".tip"));
        }
    }

    private void cpu() {
        int col = (w - 10) / 3, wide = (w - 8) / 2, bar = Math.clamp(h / 5, 14, 20);
        int low = y + h - bar - 3;
        part(x + 3, y + 3, col, bar, 0, "", tr(on(0) ? "pipe" : "serial"), 0xFF435B60, tr("cpu.0.tip"));
        part(x + 5 + col, y + 3, col, bar, 1, tr("interval"), String.valueOf(1 + get(1)), 0xFF435B60, tr("cpu.1.tip"));
        part(x + 7 + col * 2, y + 3, col, bar, 2, tr("depth"), String.valueOf(get(2)), 0xFF435B60, tr("cpu.2.tip"));
        part(x + 3, low, wide, bar, 3, tr("guard"), tr(on(3) ? "on" : "off"), 0xFF445854, tr("cpu.3.tip"));
        part(x + wide + 5, low, wide, bar, 4, tr("bypass"), tr(on(4) ? "on" : "off"), 0xFF445854, tr("cpu.4.tip"));
        int top = y + bar + 6;
        for (int i = 0; i < 3; i++) {
            int channel = 2 - i, left = x + 4 + (col + 2) * i;
            int n = d.trace.sample(d.step, channel);
            int total = switch (channel) {
                case 2 -> on(0) ? 6 : 1;
                case 1 -> get(2);
                default -> d.mode.pressure() ? 16 : 8;
            };
            int color = channel == 1 ? YELLOW : channel == 2 ? CYAN : GREEN;
            if (channel == 1 && (d.trace.flags(d.step) & Experiment.LOST) != 0) color = RED;
            c.center(c.fit(tr("stage." + channel) + " " + n, col - 2), left + col / 2, top, color);
            int slots = Math.max(1, total), pw = (col - 6) / slots;
            for (int j = 0; j < slots; j++) {
                c.box(left + 2 + pw * j, top + 11, pw - 1, low - top - 14, j < n ? color : GRID);
            }
            if (i < 2) c.center(">", left + col - 2, top + 12, GRAY);
            c.zone(left, top, col, low - top, tr("stage." + channel) + " " + n + "/" + total, b -> d.probe = channel);
        }
    }
}
