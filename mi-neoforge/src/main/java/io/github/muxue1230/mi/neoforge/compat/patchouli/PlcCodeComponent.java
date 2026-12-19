package io.github.muxue1230.mi.neoforge.compat.patchouli;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import vazkii.patchouli.api.IComponentRenderContext;
import vazkii.patchouli.api.ICustomComponent;
import vazkii.patchouli.api.IVariable;

import java.util.List;
import java.util.function.UnaryOperator;

/** Loaded only by Patchouli's client template loader. The book supplies plain UTF-8 source. */
public final class PlcCodeComponent implements ICustomComponent {
    private static final int WIDTH = 114, STEP = 8, LINES = 15;
    private static final int TEAL = 0xFF245956, LIGHT = 0xFFFFF5D7, RULE = 0xFFB5A486;
    private static final float SCALE = 2f / 3f;
    private transient CodeListing code;
    private transient String trace;
    private transient List<CodeListing.Row> rows;
    private transient int x, y, part, copiedUntil;
    private transient boolean full;

    @Override
    public void onVariablesAvailable(UnaryOperator<IVariable> lookup, HolderLookup.Provider registries) {
        code = new CodeListing(lookup.apply(IVariable.wrap("#source", registries)).asString(),
                lookup.apply(IVariable.wrap("#language", registries)).asString());
        trace = lookup.apply(IVariable.wrap("#trace", registries)).asString("");
    }

    @Override
    public void build(int x, int y, int pageNum) {
        this.x = x;
        this.y = y;
    }

    @Override
    public void onDisplayed(IComponentRenderContext context) {
        display(false);
    }

    private void display(boolean showHeader) {
        full = showHeader;
        part = 0;
        rows = code.rows(full, 145, Minecraft.getInstance().font::width);
        copiedUntil = 0;
    }

    private int parts() {
        return Math.max(1, Math.ceilDiv(rows.size(), limit()));
    }

    private boolean plot() {
        return !full && trace.length() == 16;
    }

    private int limit() {
        return plot() ? 10 : LINES;
    }

    private enum Control {
        HEADER(47, 0, 29), COPY(78, 0, 36), PREV(14, 138, 23), NEXT(77, 138, 23);

        final int left, top, width;

        Control(int left, int top, int width) {
            this.left = left;
            this.top = top;
            this.width = width;
        }
    }

    private boolean active(Control button) {
        return switch (button) {
            case HEADER -> code.hasHeader();
            case COPY -> true;
            case PREV -> part > 0;
            case NEXT -> part + 1 < parts();
        };
    }

    private boolean hovered(Control button, IComponentRenderContext context, int mx, int my) {
        return context.isAreaHovered(mx, my, x + button.left, y + top(button), button.width, 13);
    }

    private int top(Control button) {
        return button.top != 0 && plot() ? 101 : button.top;
    }

    @Override
    public boolean mouseClicked(IComponentRenderContext context, double mx, double my, int button) {
        if (button != 0) return false;
        for (Control control : Control.values()) {
            if (!active(control) || !hovered(control, context, (int) mx, (int) my)) continue;
            switch (control) {
                case HEADER -> display(!full);
                case COPY -> {
                    Minecraft.getInstance().keyboardHandler.setClipboard(code.source());
                    copiedUntil = context.getTicksInBook() + 35;
                }
                case PREV -> part--;
                case NEXT -> part++;
            }
            return true;
        }
        return false;
    }

    @Override
    public void render(GuiGraphics graphics, IComponentRenderContext context, float partialTicks, int mx, int my) {
        Font font = Minecraft.getInstance().font;
        int first = part * limit();
        int count = Math.min(rows.size() - first, limit());
        int height = 18 + STEP * count;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        graphics.fill(0, 0, WIDTH, 13, TEAL);
        graphics.fill(0, 13, WIDTH, height, 0xFFEFE4CC);
        graphics.fill(0, 13, 13, height, 0xFFE2D3B7);
        graphics.fill(0, height, WIDTH, height + 1, RULE);
        graphics.fill(3, 3, 5, 10, 0xFFF2C476);
        label(graphics, font, code.title(), 8, 4, LIGHT, false);
        pose.pushPose();
        pose.translate(0, 16, 0);
        pose.scale(SCALE, SCALE, 1);
        for (int i = 0; i < count; i++) {
            var row = rows.get(first + i);
            int top = i * 12;
            String number = row.line() == 0 ? "·" : Integer.toString(row.line());
            graphics.drawString(font, number, 17 - font.width(number), top, 0xFF725F48, false);
            int left = 23;
            for (var span : row.spans()) {
                graphics.drawString(font, span.text(), left, top, span.color(), false);
                left += font.width(span.text());
            }
        }
        pose.popPose();
        if (parts() > 1) label(graphics, font, (part + 1) + " / " + parts(), WIDTH / 2, top(Control.NEXT) + 4, TEAL, true);
        if (plot()) plotScans(graphics, context, font, mx, my, parts() > 1 ? 117 : height + 7);
        for (Control button : Control.values()) {
            if (!active(button)) continue;
            boolean hover = hovered(button, context, mx, my);
            String caption = switch (button) {
                case HEADER -> tr(full ? "body" : "full").getString();
                case COPY -> tr(copiedUntil > context.getTicksInBook() ? "copied" : "copy").getString();
                case PREV -> "<";
                case NEXT -> ">";
            };
            int left = button.left;
            int top = top(button);
            graphics.fill(left, top, left + button.width, top + 13, hover ? 0xFF874E2E : 0xFF38706A);
            label(graphics, font, caption, left + button.width / 2, top + 4, LIGHT, true);
            if (hover) {
                String tip = switch (button) {
                    case HEADER -> "toggle";
                    case COPY -> code.hasHeader() ? "copy_file" : "copy_snippet";
                    case PREV -> "prev";
                    case NEXT -> "next";
                };
                context.setHoverTooltipComponents(List.of(tr(tip)));
            }
        }
        pose.popPose();
    }

    // These are playback samples from the same CSV exercised by the PLC test suite.
    // Never execute code supplied by a resource pack or read devices in the player's world.
    private void plotScans(GuiGraphics g, IComponentRenderContext context, Font font, int mx, int my, int top) {
        label(g, font, tr("sample").getString(), 0, top + 2, TEAL, false);
        label(g, font, "FLOODED", 0, top + 14, CodeListing.POINT, false);
        label(g, font, "RUN", 0, top + 27, CodeListing.KEYWORD, false);
        g.fill(0, top + 9, WIDTH, top + 10, RULE);
        for (int i = 0; i < 8; i++) {
            int left = 34 + i * 10;
            if (context.isAreaHovered(mx, my, x + left, y + top, 10, 36)) {
                g.fill(left, top, left + 10, top + 36, 0x46D79A42);
                context.setHoverTooltipComponents(List.of(Component.translatable("mi.guide.code.scan", i + 1),
                        Component.literal("rig.FLOODED = " + trace.charAt(i)),
                        Component.literal("drain.RUN = " + trace.charAt(i + 8))));
            }
            label(g, font, Integer.toString(i + 1), left + 5, top + 2, TEAL, true);
            for (int signal = 0; signal < 2; signal++) {
                int offset = signal * 8 + i;
                int color = signal == 0 ? CodeListing.POINT : CodeListing.KEYWORD;
                int high = top + 13 + signal * 13;
                boolean on = trace.charAt(offset) == '1';
                int line = high + (on ? 0 : 7);
                if (on) g.fill(left, high, left + 10, high + 8, color & 0x26FFFFFF);
                if (i > 0 && trace.charAt(offset) != trace.charAt(offset - 1)) {
                    g.fill(left, high, left + 1, high + 8, color);
                }
                g.fill(left, line, left + 10, line + 1, color);
            }
        }
    }

    private static Component tr(String key) {
        return Component.translatable("mi.guide.code." + key);
    }

    private static void label(GuiGraphics graphics, Font font, String text, int x, int y, int color, boolean center) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(SCALE, SCALE, 1);
        graphics.drawString(font, text, center ? -font.width(text) / 2 : 0, 0, color, false);
        pose.popPose();
    }
}
