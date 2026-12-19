package io.github.muxue1230.mi.machines.gui.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/** One frame of the lab panel. Controls and their hit boxes share the same measured geometry. */
final class LabCanvas {
    static final int INK = 0xFF292A2A, MUTED = 0xFF4B4942, PAPER = 0xFFEAE6D4, SCREEN = 0xFF182627;
    static final int WHITE = 0xFFF4F3DB, GRAY = 0xFFBBC8BE, GREEN = 0xFF9CE866, CYAN = 0xFF5DE3CF, YELLOW = 0xFFF8CA65;
    static final int RED = 0xFFFF826A, BAD = 0xFF9B281D, GOOD = 0xFF245526, GRID = 0xFF304345;
    static final int BUTTON = 0xFF888987, ACTIVE = 0xFF45624A, ACTION = 0xFF417336;
    final GuiGraphics g;
    final Font font;
    final int mx, my;
    private final List<Hit> regions = new ArrayList<>();
    private String tooltip = "";

    private record Hit(int x, int y, int w, int h, IntConsumer action) {
        boolean hit(double a, double b) { return a >= x && a < x + w && b >= y && b < y + h; }
    }

    LabCanvas(GuiGraphics g, Font font, int mx, int my) {
        this.g = g;
        this.font = font;
        this.mx = mx;
        this.my = my;
    }

    static String tr(String key, Object... args) { return Component.translatable("mi.lab." + key, args).getString(); }
    static String id(Enum<?> e) { return e.name().toLowerCase(Locale.ROOT); }
    static String half(int n) { return n % 2 == 0 ? Integer.toString(n / 2) : (n / 2) + ".5"; }
    static ItemStack item(String path) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(path.contains(":") ? path : "mi:" + path)));
    }

    boolean over(int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    void zone(int x, int y, int w, int h, String tip, IntConsumer action) {
        regions.add(new Hit(x, y, w, h, action));
        if (over(x, y, w, h) && !tip.isBlank()) tooltip = tip;
    }

    boolean click(double x, double y, int button) {
        for (int i = regions.size() - 1; i >= 0; i--) {
            Hit r = regions.get(i);
            if (r.hit(x, y)) {
                if (r.action == null) return false;
                r.action.accept(button);
                return true;
            }
        }
        return false;
    }

    void modal() {
        regions.clear();
        tooltip = "";
    }

    void finish() {
        if (!tooltip.isBlank()) g.renderTooltip(font, font.split(Component.literal(tooltip), 167), mx, my);
    }

    void text(String s, int x, int y, int color) { g.drawString(font, s, x, y, color, false); }
    void center(String s, int x, int y, int color) { text(s, x - font.width(s) / 2, y, color); }
    void right(String s, int x, int y, int color) { text(s, x - font.width(s), y, color); }

    String fit(String s, int max) {
        return font.width(s) <= max ? s : font.plainSubstrByWidth(s, Math.max(0, max - 6)) + "..";
    }

    void label(String s, int x, int y, int w, int color) {
        text(fit(s, w), x, y, color);
        if (font.width(s) > w && over(x, y, w, 10)) tooltip = s;
    }

    void wrap(String s, int x, int y, int w, int h, int color) {
        var lines = font.split(Component.literal(s), w);
        for (int i = 0; i < Math.min(lines.size(), h / 10); i++) {
            g.drawString(font, lines.get(i), x, y + 10 * i, color, false);
        }
        if (lines.size() > h / 10 && over(x, y, w, h)) tooltip = s;
    }

    void box(int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + h, color);
    }

    void bevel(int x, int y, int w, int h, int fill, boolean raised) {
        box(x, y, w, h, 0xFF161917);
        box(x + 1, y + 1, w - 2, h - 2, GuiDraw.brighten(fill, raised ? -45 : 36));
        box(x + 1, y + 1, w - 3, h - 3, GuiDraw.brighten(fill, raised ? 52 : -36));
        box(x + 2, y + 2, w - 4, h - 4, fill);
    }

    void button(int x, int y, int w, int h, String label, String tip, int color, Runnable action) {
        boolean hot = over(x, y, w, h) && action != null;
        bevel(x, y, w, h, action == null ? 0xFF686966 : hot ? 0xFF616E96 : color, color != ACTIVE);
        String shown = fit(label, w - 4);
        g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - 8) / 2,
                action == null ? 0xFFAAAAAA : hot ? 0xFFFFFF9F : WHITE, true);
        zone(x, y, w, h, tip.isEmpty() && !shown.equals(label) ? label : tip,
                action == null ? null : b -> { if (b == 0) action.run(); });
    }

    void button(int x, int y, int w, int h, String label, Runnable action) {
        button(x, y, w, h, label, "", BUTTON, action);
    }

    void socket(int x, int y, String path) {
        GuiDraw.slot(g, x, y);
        var stack = item(path);
        g.renderItem(stack, x, y);
        if (over(x, y, 16, 16)) tooltip = stack.getHoverName().getString();
    }
}
