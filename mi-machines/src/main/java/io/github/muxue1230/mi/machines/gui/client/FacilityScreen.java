package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.machines.gui.FacilityMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 多方块设施界面（见 {@link FacilityMenu}）。主面板 176×186，右侧附加信息栏。 */
public class FacilityScreen extends AbstractContainerScreen<FacilityMenu> {
    static final int SIDE_W = 118;
    private Button prevIn, nextIn, prevOut, nextOut, power, lab;
    private ResearchScreen workbench;
    /** 侧栏里可悬停的区域与提示。 */
    private final List<Hover> hovers = new ArrayList<>();

    record Hover(int x, int y, int w, int h, List<Component> lines) {}

    /** 侧栏占的区域（JEI 等据此避让）。 */
    private net.minecraft.client.renderer.Rect2i side = new net.minecraft.client.renderer.Rect2i(0, 0, 0, 0);

    public List<net.minecraft.client.renderer.Rect2i> extraAreas() {
        return side.getWidth() > 0 ? List.of(side) : List.of();
    }

    public FacilityScreen(FacilityMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 176;
        imageHeight = menu.layout().imageHeight();
        inventoryLabelY = menu.layout().invY() - 11;
    }

    /** 没有物品端口的设施：流体、能量、数据点排进主面板，不开侧栏。 */
    private boolean compact() {
        return menu.layout().inMain();
    }

    @Override
    protected void init() {
        super.init();
        // 主面板和侧栏一起居中
        if (!compact()) leftPos = (width - imageWidth - SIDE_W - 2) / 2;
        prevIn = addRenderableWidget(small("<", leftPos + 8, FacilityMenu.BTN_PREV_IN));
        nextIn = addRenderableWidget(small(">", leftPos + 52, FacilityMenu.BTN_NEXT_IN));
        prevOut = addRenderableWidget(small("<", leftPos + 116, FacilityMenu.BTN_PREV_OUT));
        nextOut = addRenderableWidget(small(">", leftPos + 160, FacilityMenu.BTN_NEXT_OUT));
        lab = addRenderableWidget(Button.builder(Component.translatable("mi.lab.open"), b -> {
            if (workbench == null) workbench = new ResearchScreen(this);
            minecraft.setScreen(workbench);
        }).bounds(leftPos + 64, topPos + 43, 48, 18).build());
        lab.visible = formed() && data().contains("lab");
        power = addRenderableWidget(Button.builder(Component.empty(), b -> click(FacilityMenu.BTN_POWER))
                .bounds(compact() ? leftPos + imageWidth - 46 : leftPos + 75, compact() ? topPos + 4 : topPos + 70,
                        compact() ? 30 : 26, compact() ? 12 : 14).build());
    }

    private Button small(String label, int x, int id) {
        return Button.builder(Component.literal(label), b -> click(id)).bounds(x, topPos + 85, 10, 10).build();
    }

    private void click(int id) {
        if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    private CompoundTag data() {
        return menu.data();
    }

    private boolean formed() {
        return "formed".equals(data().getString("state"));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        CompoundTag d = data();
        boolean f = formed();
        prevIn.visible = nextIn.visible = f && d.getInt("in") > 1;
        prevOut.visible = nextOut.visible = f && d.getInt("out") > 1;
        power.visible = f;
        lab.visible = f && d.contains("lab");
        boolean off = "off".equals(d.getString("status"));
        power.setMessage(Component.translatable(off ? "mi.gui.power_on" : "mi.gui.power_off"));
    }

    static int statusColor(String status) {
        return switch (status) {
            case "running" -> 0xFF3FD24A;
            case "idle" -> 0xFF8C8C8C;
            case "blocked" -> 0xFFE8B52A;
            case "fault" -> 0xFFE0412F;
            default -> 0xFF2A2A2A;
        };
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        GuiDraw.panel(g, x, y, imageWidth, imageHeight);
        CompoundTag d = data();
        for (int i = 0; i < 18; i++) {
            var s = menu.slots.get(i);
            if (s.isActive()) GuiDraw.slot(g, x + s.x, y + s.y);
        }
        for (int i = 18; i < menu.slots.size(); i++) GuiDraw.slot(g, x + menu.slots.get(i).x, y + menu.slots.get(i).y);
        if (formed() && compact()) {
            double p = d.contains("progress") ? d.getDouble("progress") : -1;
            if (p >= 0) GuiDraw.hbar(g, x + 8, y + 27, imageWidth - 16, 2, p, 0xFFFFFFFF);
            renderSide(g, x, y + 24, imageWidth, io.github.muxue1230.mi.machines.gui.GuiLayout.MAIN_GAUGES, menu.layout().rows(), false);
            return;
        }
        if (formed()) {
            double p = d.contains("progress") ? d.getDouble("progress") : -1;
            if (!d.contains("lab")) GuiDraw.arrow(g, x + 77, y + 46, Math.max(0, p), 0xFFFFFFFF);
            pageLabel(g, d, "in", x + 35, y + 86);
            pageLabel(g, d, "out", x + 143, y + 86);
        }
        renderSide(g, x + imageWidth + 2, y, SIDE_W, io.github.muxue1230.mi.machines.gui.GuiLayout.SIDE_GAUGES, 14, true);
    }

    /** 进 / 出料页码；最后一页是设施自带存储时标明「设施存储」。 */
    private void pageLabel(GuiGraphics g, CompoundTag d, String which, int cx, int cy) {
        int n = d.getInt(which), sel = d.getInt("sel_" + which);
        boolean internal = d.getBoolean("internal");
        if (n <= 1 && !internal) return;
        Component label = internal && sel == n - 1
                ? Component.translatable("mi.gui.internal_storage")
                : Component.literal((sel + 1) + "/" + n);
        if (internal && n > 1 && sel == n - 1) label = Component.translatable("mi.gui.local_storage");
        g.drawCenteredString(font, label, cx, cy, 0xFFFFFFFF);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, font.plainSubstrByWidth(title.getString(), compact() ? 116 : 150), 8, 6, GuiDraw.TEXT, false);
        // The internal-storage marker and the player inventory title share the same narrow gap.
        if (formed() && !compact()) {
            String title = font.plainSubstrByWidth(playerInventoryTitle.getString(), 50);
            g.drawString(font, title, (imageWidth - font.width(title)) / 2, inventoryLabelY, GuiDraw.TEXT, false);
        } else {
            g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, GuiDraw.TEXT, false);
        }
        CompoundTag d = data();
        if (!d.contains("state")) return;
        String status = d.getString("status");
        GuiDraw.lamp(g, 161, 6, formed() ? statusColor(status) : 0xFFE0412F);
        if (!formed()) {
            g.drawString(font, Component.translatable("mi.gui.unformed"), 8, 18, 0xFFB02E26, false);
            int ty = 30;
            for (Tag t : d.getList("errors", Tag.TAG_STRING)) {
                Component c = parse(t.getAsString());
                for (FormattedCharSequence line : font.split(c, 160)) {
                    if (ty > 84) break;
                    g.drawString(font, line, 8, ty, GuiDraw.TEXT, false);
                    ty += 9;
                }
            }
            return;
        }
        MutableComponent line = Component.translatable("mi.machine_status." + status);
        String reason = d.getString("reason");
        if (!reason.isEmpty() && !reason.endsWith(".none")) line.append(" · ").append(Component.translatable(reason));
        g.drawString(font, font.plainSubstrByWidth(line.getString(), 160), 8, 17, darker(statusColor(status)), false);
    }

    private static int darker(int c) {
        return GuiDraw.brighten(c, -60);
    }

    private Component parse(String json) {
        try {
            Component c = Component.Serializer.fromJson(json, minecraft.level.registryAccess());
            if (c == null) return Component.literal(io.github.muxue1230.mi.core.config.MiClientConfig.convertUnits(json));
            // 客户端配置的显示单位：服务端写的「870 °C」「5.0 bar」换成 K / kPa（换了单位的那一行只保留整体样式）
            if (!io.github.muxue1230.mi.core.config.MiClientConfig.convertsUnits()) return c;
            String text = c.getString();
            String converted = io.github.muxue1230.mi.core.config.MiClientConfig.convertUnits(text);
            return converted.equals(text) ? c : Component.literal(converted).withStyle(c.getStyle());
        } catch (RuntimeException e) {
            return Component.literal(json);
        }
    }

    // ---------------- 侧栏 ----------------

    /** 流体、能量、数据点；panel 为真时画成右侧信息栏，否则直接画在主面板里。 */
    private void renderSide(GuiGraphics g, int x, int y, int SIDE_W, int perRow, int maxDp, boolean panel) {
        hovers.clear();
        CompoundTag d = data();
        ListTag fluids = d.getList("fluids", Tag.TAG_COMPOUND);
        ListTag energy = d.getList("energy", Tag.TAG_COMPOUND);
        ListTag dp = d.getList("dp", Tag.TAG_COMPOUND);
        int fluidRows = (fluids.size() + perRow - 1) / perRow;
        int h = 8 + io.github.muxue1230.mi.machines.gui.GuiLayout.facilityContentHeight(d, perRow, maxDp,
                !panel && io.github.muxue1230.mi.machines.gui.GuiLayout.sideBySide(d));
        side = new net.minecraft.client.renderer.Rect2i(0, 0, 0, 0);
        if (h <= 8) return;
        if (panel) {
            side = new net.minecraft.client.renderer.Rect2i(x, y, SIDE_W, Math.max(h + 2, 40));
            GuiDraw.panel(g, x, y, SIDE_W, Math.max(h + 2, 40));
        }
        int cy = y + 6;
        if (!fluids.isEmpty()) {
            g.drawString(font, Component.translatable("mi.gui.fluids"), x + 7, cy, GuiDraw.TEXT, false);
            cy += 12;
            for (int i = 0; i < fluids.size(); i++) {
                CompoundTag f = fluids.getCompound(i);
                int gx = x + 8 + (i % perRow) * 17, gy = cy + (i / perRow) * 46;
                Fluid fluid = f.contains("fluid") ? BuiltInRegistries.FLUID.get(ResourceLocation.parse(f.getString("fluid"))) : null;
                double frac = f.getLong("cap") > 0 ? (double) f.getLong("amount") / f.getLong("cap") : 0;
                GuiDraw.fluidGauge(g, gx, gy, 14, 38, fluid, frac);
                boolean out = !f.getString("role").equals("input");
                g.fill(gx, gy + 39, gx + 14, gy + 41, out ? 0xFFE07B22 : 0xFF2F7FD8);
                List<Component> tip = new ArrayList<>();
                tip.add(Component.translatable(f.getString("block")).withStyle(ChatFormatting.GRAY));
                if (fluid != null) {
                    tip.add(io.github.muxue1230.mi.platform.MiPlatform.get().fluidName(fluid).copy().withStyle(ChatFormatting.WHITE));
                    tip.add(Component.literal(String.format(Locale.ROOT, "%,d / %,d mB", f.getLong("amount"), f.getLong("cap"))));
                    tip.add(Component.literal(io.github.muxue1230.mi.core.config.MiClientConfig.temperature(Temperature.toCelsius(f.getInt("temp")), 0) + " · "
                            + io.github.muxue1230.mi.core.config.MiClientConfig.pressure(Units.toBar(f.getLong("pressure")))).withStyle(ChatFormatting.GRAY));
                } else {
                    tip.add(Component.translatable("mi.gui.empty").withStyle(ChatFormatting.DARK_GRAY));
                }
                hovers.add(new Hover(gx, gy, 14, 41, tip));
            }
            cy += fluidRows * 46;
        }
        if (!panel && io.github.muxue1230.mi.machines.gui.GuiLayout.sideBySide(d)) {
            // 主面板：流体计占左列，能量和数据点排到右边
            int off = Math.max(48, 8 + fluids.size() * 17 + 6);
            x += off;
            SIDE_W -= off;
            cy = y + 6;
        }
        if (!energy.isEmpty()) {
            g.drawString(font, Component.translatable("mi.gui.energy"), x + 7, cy, GuiDraw.TEXT, false);
            cy += 12;
            for (int i = 0; i < energy.size(); i++) {
                CompoundTag e = energy.getCompound(i);
                boolean shaft = e.getString("medium").endsWith("mechanical");
                double frac = e.getLong("cap") > 0 ? (double) e.getLong("stored") / e.getLong("cap") : 0;
                GuiDraw.hbar(g, x + 8, cy, SIDE_W - 16, 5, frac, shaft ? 0xFFB0703A : 0xFFE8C43A);
                List<Component> tip = new ArrayList<>();
                tip.add(Component.translatable(e.getString("block")));
                tip.add(Component.literal(String.format(Locale.ROOT, "%s / %s", joules(e.getLong("stored")), joules(e.getLong("cap")))).withStyle(ChatFormatting.GRAY));
                if (shaft) tip.add(Component.literal(String.format(Locale.ROOT, "%.0f rpm", e.getDouble("rpm"))).withStyle(ChatFormatting.GRAY));
                hovers.add(new Hover(x + 8, cy - 1, SIDE_W - 16, 7, tip));
                cy += 10;
            }
        }
        if (!dp.isEmpty()) {
            g.drawString(font, Component.translatable("mi.gui.data"), x + 7, cy, GuiDraw.TEXT, false);
            cy += 12;
            for (int i = 0; i < Math.min(dp.size(), maxDp); i++) {
                CompoundTag t = dp.getCompound(i);
                Component name = Component.translatableWithFallback("mi.datapoint." + t.getString("k"), t.getString("k"));
                String value = font.plainSubstrByWidth(t.getString("v"), SIDE_W / 2);
                int vw = font.width(value);
                String n = font.plainSubstrByWidth(name.getString(), SIDE_W - 20 - vw);
                g.drawString(font, n, x + 8, cy, 0xFF5A5A5A, false);
                boolean inspected = t.contains("inspection");
                int color = !inspected ? GuiDraw.TEXT : t.getDouble("n") >= 75 ? 0xFF24642D : 0xFF983C16;
                g.drawString(font, value, x + SIDE_W - 8 - vw, cy, color, false);
                if (inspected) {
                    g.fill(x + 4, cy, x + 5, cy + 8, color);
                    hovers.add(new Hover(x + 6, cy - 1, SIDE_W - 12, 10, inspectionTip(name, t)));
                }
                cy += 10;
            }
        }
    }

    private static List<Component> inspectionTip(Component label, CompoundTag row) {
        var data = row.getCompound("inspection");
        var tip = new ArrayList<Component>();
        tip.add(label.copy().append("  " + row.getString("v")).withStyle(ChatFormatting.AQUA));
        tip.add(Component.translatable("mi.quality.count", data.getLong("accepted"), data.getLong("checked")));
        if (data.contains("grade")) {
            tip.add(Component.translatable(data.getBoolean("melt") ? "mi.quality.heat" : "mi.quality.last",
                    Math.round(data.getDouble("last_yield")), data.getInt("grade")).withStyle(ChatFormatting.GRAY));
        }
        String cause = data.getString(data.contains("cause") ? "cause" : "defect");
        String adjustment = data.getString("adjustment");
        if (!cause.isEmpty() && !cause.equals("NONE")) {
            tip.add(Component.translatableWithFallback("mi.quality.advice." + cause, cause).withStyle(ChatFormatting.YELLOW));
        }
        if (!adjustment.isEmpty() && !adjustment.equals("NONE") && !adjustment.equals(cause)) {
            tip.add(Component.translatableWithFallback("mi.quality.advice." + adjustment, adjustment).withStyle(ChatFormatting.GOLD));
        }
        return tip;
    }

    static String joules(long j) {
        if (j >= 1_000_000) return String.format(Locale.ROOT, "%.1f MJ", j / 1e6);
        if (j >= 1_000) return String.format(Locale.ROOT, "%.1f kJ", j / 1e3);
        return j + " J";
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        for (Hover h : hovers) {
            if (mouseX >= h.x() && mouseX < h.x() + h.w() && mouseY >= h.y() && mouseY < h.y() + h.h()) {
                g.renderComponentTooltip(font, h.lines(), mouseX, mouseY);
                break;
            }
        }
        if (formed() && !compact() && !data().contains("lab") && mouseX >= leftPos + 77 && mouseX < leftPos + 99 && mouseY >= topPos + 46 && mouseY < topPos + 61) {
            double p = data().contains("progress") ? data().getDouble("progress") : -1;
            if (p >= 0) g.renderTooltip(font, Component.literal(Math.round(p * 100) + "%"), mouseX, mouseY);
        }
    }
}
