package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.machines.gui.DeviceMenu;
import io.github.muxue1230.mi.machines.control.plc.PlcSocket;
import io.github.muxue1230.mi.machines.control.plc.PlcRoom;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.material.Fluid;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 单方块设备界面（见 {@link DeviceMenu}）。主面板放物品槽和进度，右侧信息栏按设备写入的顺序排版。 */
public class DeviceScreen extends net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<DeviceMenu> {
    static final int SIDE_W = 132;
    private boolean diagramShown;
    private final List<Button> buttons = new ArrayList<>();
    private String buttonKey = "";
    private final List<FacilityScreen.Hover> hovers = new ArrayList<>();
    private net.minecraft.client.renderer.Rect2i side = new net.minecraft.client.renderer.Rect2i(0, 0, 0, 0);

    public List<net.minecraft.client.renderer.Rect2i> extraAreas() {
        return side.getWidth() > 0 ? List.of(side) : List.of();
    }
    /** 文本框按 id 保留：重建按钮时不丢玩家正在输入的内容。 */
    private final java.util.Map<Integer, net.minecraft.client.gui.components.AbstractWidget> editors = new java.util.HashMap<>();

    public DeviceScreen(DeviceMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 176;
        imageHeight = menu.layout().imageHeight();
        inventoryLabelY = menu.layout().invY() - 11;
    }

    /** 信息内容排在主面板里（没有物品槽的设备）还是右侧信息栏。 */
    private boolean inMain() {
        return menu.layout().inMain();
    }

    private boolean rack() {
        return menu.layout().invY() == 144 && (menu.deviceSlots() == PlcSocket.sockets(false).size()
                || menu.deviceSlots() == PlcSocket.MAX);
    }

    private int programRevision;

    private int areaX() {
        return inMain() ? leftPos : leftPos + imageWidth + 2;
    }

    private int areaY() {
        return inMain() ? topPos + 11 : topPos;
    }

    private int areaW() {
        return inMain() ? imageWidth : SIDE_W;
    }

    private int gaugeCount() {
        int n = 0;
        for (Tag t : widgets()) if (((CompoundTag) t).getString("w").equals("fluid")) n++;
        return n;
    }

    /** 主面板里流体计占左列，其余内容向右让开。 */
    private int contentOffset() {
        int g = gaugeCount();
        return inMain() && g > 0 ? g * 20 + 2 : 0;
    }

    private int contentW() {
        return areaW() - contentOffset();
    }

    @Override
    protected void init() {
        super.init();
        if (!inMain()) leftPos = (width - imageWidth - SIDE_W - 2) / 2;
        diagramShown = diagram() != null;
        programRevision = menu.data().getCompound("plc_meta").getInt("rev");
        // 有程序图的设备（PLC）：编辑器按钮旁边放「程序图」按钮，打开全屏的图
        if (diagramShown) {
            int btnY = rack() ? topPos + 117 : menu.deviceSlots() > 0 ? topPos + 96 : topPos + 77;
            addRenderableWidget(Button.builder(Component.translatable("mi.plc.diagram_button"),
                    b -> minecraft.setScreen(new PlcDiagramScreen(this))).bounds(leftPos + (menu.deviceSlots() == PlcSocket.MAX ? 121 : 106), btnY,
                            menu.deviceSlots() == PlcSocket.MAX ? 48 : 55, 14).build());
        }
        buttonKey = "";
        buttons.clear();
        editors.clear();
    }

    void sendText(int id, String text) {
        io.github.muxue1230.mi.platform.MiPlatform.get().sendToServer(
                new io.github.muxue1230.mi.machines.gui.DeviceTextPayload(menu.containerId, id, text));
    }

    /** 多行编辑框放在主面板上半部分（这类设备没有物品槽），下面一个保存按钮。 */
    private void ensureEditor(CompoundTag w, int sideX, int cy) {
        int id = w.getInt("id");
        boolean multi = w.getBoolean("multi");
        if (editors.containsKey(id)) {
            editors.get(id).visible = true;
            if (!multi) editors.get(id).setPosition(sideX + 7, cy);
            return;
        }
        Component hint = parse(w.getString("hint"));
        if (multi) {
            boolean slotted = menu.deviceSlots() > 0;
            int boxY = rack() ? topPos + 70 : slotted ? topPos + 41 : topPos + 17;
            int boxH = rack() ? 32 : slotted ? 52 : 56;
            int btnY = rack() ? topPos + 117 : slotted ? topPos + 96 : topPos + 77;
            var box = new net.minecraft.client.gui.components.MultiLineEditBox(font, leftPos + 7, boxY, 162, boxH, hint, hint);
            box.setCharacterLimit(io.github.muxue1230.mi.machines.gui.DeviceTextPayload.MAX);
            box.setValue(w.getString("text"));
            editors.put(id, addRenderableWidget(box));
            boolean hasPlcMeta = menu.data().contains("plc_meta");
            boolean biosSlot = hasPlcMeta && menu.data().getCompound("plc_meta").contains("bios_cap");
            int saveW = biosSlot ? 34 : diagram() != null ? 44 : (hasPlcMeta ? 64 : 80);
            var save = addRenderableWidget(Button.builder(Component.translatable("mi.gui.save"), b -> sendText(id, box.getValue()))
                    .bounds(leftPos + 7, btnY, saveW, 14).build());
            if (hasPlcMeta) {
                var meta = menu.data().getCompound("plc_meta");
                box.active = save.active = !meta.getBoolean("binary_only") && meta.getInt("len") <= box.getValue().length();
            }
            if (hasPlcMeta) {
                addRenderableWidget(Button.builder(Component.translatable("mi.plc.editor_button"),
                                b -> minecraft.setScreen(new PlcEditorScreen(this)))
                        .bounds(leftPos + 7 + saveW + 2, btnY, biosSlot ? 42 : 50, 14).build());
                if (biosSlot) {
                    addRenderableWidget(Button.builder(Component.literal("BIOS"),
                                    b -> minecraft.setScreen(new PlcEditorScreen(this, true)))
                            .bounds(leftPos + 87, btnY, 32, 14).build());
                }
            }
        } else {
            var box = new net.minecraft.client.gui.components.EditBox(font, sideX + 7, cy, contentW() - 14, 14, hint) {
                @Override
                public boolean keyPressed(int key, int scan, int mods) {
                    if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                        sendText(id, getValue());
                        setFocused(false);
                        return true;
                    }
                    return super.keyPressed(key, scan, mods);
                }
            };
            box.setMaxLength(32);
            int available = box.getWidth() - 10;
            if (font.width(hint) > available) {
                box.setHint(Component.literal(font.plainSubstrByWidth(hint.getString(), available - font.width("…")) + "…"));
                box.setTooltip(net.minecraft.client.gui.components.Tooltip.create(hint));
            } else box.setHint(hint);
            box.setValue(w.getString("text"));
            editors.put(id, addRenderableWidget(box));
        }
    }

    /** 文本框获得焦点时，键盘输入不触发「E 关闭界面」等快捷键。 */
    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && getFocused() != null && editors.containsValue(getFocused())) {
            return getFocused().keyPressed(key, scan, mods) || true;
        }
        return super.keyPressed(key, scan, mods);
    }

    private Component parse(String json) {
        try {
            Component c = Component.Serializer.fromJson(json, minecraft.level.registryAccess());
            if (c == null) return Component.empty();
            // 客户端配置的显示单位：服务端写的「870 °C」「5.0 bar」换成 K / kPa（换了单位的那一行只保留整体样式）
            if (!io.github.muxue1230.mi.core.config.MiClientConfig.convertsUnits()) return c;
            String text = c.getString();
            String converted = io.github.muxue1230.mi.core.config.MiClientConfig.convertUnits(text);
            return converted.equals(text) ? c : Component.literal(converted).withStyle(c.getStyle());
        } catch (RuntimeException e) {
            return Component.literal(json);
        }
    }

    private int sidePage, pageCount = 1, mainTab;

    private ListTag mainWidgets(ListTag rows) {
        var labels = new ListTag();
        for (var row : rows) {
            if (((CompoundTag) row).getString("w").equals("tab")) labels.add(row);
        }
        if (labels.isEmpty()) return rows;
        if (mainTab >= labels.size()) mainTab = 0;
        var bar = new CompoundTag();
        bar.putString("w", "tabs");
        bar.put("items", labels);
        var visible = new ListTag();
        visible.add(bar);
        int tab = -1;
        for (var row : rows) {
            if (((CompoundTag) row).getString("w").equals("tab")) tab++;
            else if (tab == mainTab) visible.add(row);
        }
        return visible;
    }

    private void selectTab(int index) {
        mainTab = index;
        buttonKey = "";
        refreshButtons();
    }

    private static int rowHeight(CompoundTag row) {
        return switch (row.getString("w")) {
            case "value", "line" -> 10;
            case "bar", "button" -> 18;
            case "trend" -> 36;
            case "editor" -> row.getBoolean("multi") ? 0 : 18;
            default -> 0;
        };
    }

    /** Keep the code preview and diagram on every page. Side controls never fall under the screen. */
    private ListTag widgets() {
        var rows = menu.data().getList("widgets", Tag.TAG_COMPOUND);
        if (inMain()) return mainWidgets(rows);
        if (!menu.data().contains("plc_meta")) return rows;
        int total = 0;
        for (var t : rows) total += rowHeight((CompoundTag) t);
        int available = height - topPos - 15;
        if (total <= available) {
            pageCount = 1;
            sidePage = 0;
            return rows;
        }
        int limit = Math.max(40, available - 21);
        int h = 0, count = 0;
        var visible = new ListTag();
        for (var row : rows) {
            int size = rowHeight((CompoundTag) row);
            if (h + size > limit) {
                h = 0;
                count++;
            }
            if (count == sidePage || size == 0) visible.add(row);
            h += size;
        }
        pageCount = count + 1;
        if (sidePage > count) {
            sidePage = count;
            return widgets();
        }
        return visible;
    }

    private void turnPage(int step) {
        sidePage = Math.floorMod(sidePage + step, pageCount);
        buttonKey = "";
        refreshButtons();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (pageCount > 1 && side.contains((int) x, (int) y) && vertical != 0) {
            turnPage(vertical < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    /** 按钮集合变了才重建（避免每帧重建导致点击丢失）。 */
    @Override
    protected void containerTick() {
        super.containerTick();
        if ((diagram() != null) != diagramShown
                || programRevision != menu.data().getCompound("plc_meta").getInt("rev")) {
            rebuildWidgets();
            return;
        }
        refreshButtons();
    }

    private void refreshButtons() {
        var rows = widgets();
        StringBuilder key = new StringBuilder().append(sidePage).append('/').append(pageCount);
        int index = 0;
        for (Tag t : rows) {
            CompoundTag w = (CompoundTag) t;
            index++;
            if (w.getString("w").equals("tabs")) key.append(mainTab).append(w.get("items"));
            // 带上位置序号：前面的行数变了（如变量表变长）也要重排按钮和输入框
            if (w.getString("w").equals("button")) key.append(index).append('@').append(w.getInt("id")).append(':').append(w.getString("label")).append(';');
            if (w.getString("w").equals("editor")) {
                if (!editors.containsKey(w.getInt("id"))) key.append("new");
                if (!w.getBoolean("multi")) key.append(index).append("@e").append(w.getInt("id")).append(';');
            }
        }
        if (key.toString().equals(buttonKey)) return;
        buttonKey = key.toString();
        buttons.forEach(this::removeWidget);
        buttons.clear();
        editors.values().forEach(e -> e.visible = false);
        layout(true);
        if (getFocused() instanceof net.minecraft.client.gui.components.AbstractWidget widget && !widget.visible) setFocused(null);
    }

    /** 计算信息栏布局；build 为真时同时创建按钮。返回信息栏高度。 */
    private int layout(boolean build) {
        int y = areaY(), x = areaX() + contentOffset();
        int cy = y + 7;
        ListTag ws = widgets();
        int gauges = gaugeCount();
        if (gauges > 0 && !inMain()) cy += 52;
        for (Tag t : ws) {
            CompoundTag w = (CompoundTag) t;
            switch (w.getString("w")) {
                case "tabs" -> {
                    var labels = w.getList("items", Tag.TAG_COMPOUND);
                    int span = contentW() - 12;
                    for (int i = 0; build && i < labels.size(); i++) {
                        int index = i, start = i * span / labels.size(), end = (i + 1) * span / labels.size();
                        var tab = Button.builder(parse(labels.getCompound(i).getString("label")), btn -> selectTab(index))
                                .bounds(x + 7 + start, cy, end - start - 2, 16).build();
                        tab.active = index != mainTab;
                        buttons.add(addRenderableWidget(tab));
                    }
                    cy += 18;
                }
                case "value", "line" -> cy += 10;
                case "editor" -> {
                    if (build) ensureEditor(w, x, cy);
                    if (!w.getBoolean("multi")) cy += 18;
                }
                case "bar" -> cy += 18;
                case "trend" -> cy += 36;
                case "button" -> {
                    if (build) {
                        int id = w.getInt("id");
                        Button b = Button.builder(parse(w.getString("label")), btn -> click(id))
                                .bounds(x + 7, cy, contentW() - 14, 16).build();
                        buttons.add(addRenderableWidget(b));
                    }
                    cy += 18;
                }
                default -> {}
            }
        }
        if (gauges > 0 && inMain()) cy = Math.max(cy, y + 7 + 48);
        if (pageCount > 1) {
            if (build) {
                buttons.add(addRenderableWidget(Button.builder(Component.literal("<"), b -> turnPage(-1))
                        .bounds(x + 7, cy + 1, 28, 16).build()));
                buttons.add(addRenderableWidget(Button.builder(Component.literal(">"), b -> turnPage(1))
                        .bounds(x + contentW() - 35, cy + 1, 28, 16).build()));
            }
            cy += 20;
        }
        return cy - y + 4;
    }

    private void click(int id) {
        if (id == PlcRoom.MENU && rack()) {
            sendText(id, "open");
            minecraft.setScreen(new PlcRoomScreen(this));
            return;
        }
        if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        GuiDraw.panel(g, x, y, imageWidth, imageHeight);
        for (var s : menu.slots) GuiDraw.slot(g, x + s.x, y + s.y);
        if (rack()) {
            var meta = menu.data().getCompound("plc_meta");
            boolean central = menu.deviceSlots() == PlcSocket.MAX;
            var slots = PlcSocket.sockets(central);
            for (int i = 0; i < slots.size(); i++) {
                var s = menu.slots.get(i);
                var type = slots.get(i);
                boolean locked = type.needsBackplane(central) && !meta.getBoolean("backplane");
                String label = switch (type) {
                    case BIOS -> "B";
                    case LIB -> meta.getBoolean("rescue") ? "RES" : "LIB";
                    default -> type.name();
                };
                g.drawString(font, label, x + s.x + (16 - font.width(label)) / 2, y + s.y - 9,
                        locked ? 0xFF888888 : 0xFF444444, false);
                if (locked && !s.hasItem()) g.fill(x + s.x, y + s.y, x + s.x + 16, y + s.y + 16, 0x55444444);
            }
        }
        double p = menu.data().contains("progress") ? menu.data().getDouble("progress") : -1;
        if (p >= 0) GuiDraw.arrow(g, x + 77, y + 44, p, 0xFFFFFFFF);
        renderSide(g, areaX(), areaY());
        if (pageCount > 1) g.drawCenteredString(font, (sidePage + 1) + "/" + pageCount, areaX() + areaW() / 2,
                areaY() + layout(false) - 19, 0xFF505050);
        if (rack()) {
            boolean central = menu.deviceSlots() == PlcSocket.MAX;
            var types = PlcSocket.sockets(central);
            for (int i = 0; i < types.size(); i++) {
                var s = menu.slots.get(i);
                var type = types.get(i);
                List<Component> tip = new ArrayList<>();
                tip.add(Component.translatable(type.key()));
                if (type.needsBackplane(central) && !menu.data().getCompound("plc_meta").getBoolean("backplane"))
                    tip.add(Component.translatable("mi.plc.needs_bp").withStyle(ChatFormatting.GOLD));
                hovers.add(new FacilityScreen.Hover(x + s.x, y + s.y - 9, 16, s.hasItem() ? 9 : 25, tip));
            }
        }
    }

    @org.jetbrains.annotations.Nullable CompoundTag diagram() {
        for (Tag t : widgets()) {
            CompoundTag w = (CompoundTag) t;
            if (w.getString("w").equals("diagram")) return w.getCompound("data");
        }
        return null;
    }

    private void renderSide(GuiGraphics g, int x, int y) {
        hovers.clear();
        ListTag ws = widgets();
        if (ws.isEmpty()) return;
        final int aw = areaW();
        if (!inMain()) {
            side = new net.minecraft.client.renderer.Rect2i(x, y, aw, Math.max(layout(false), 30));
            GuiDraw.panel(g, x, y, aw, Math.max(layout(false), 30));
        }
        int cy = y + 7;
        int gi = 0;
        boolean anyGauge = false;
        for (Tag t : ws) {
            CompoundTag w = (CompoundTag) t;
            if (!w.getString("w").equals("fluid")) continue;
            anyGauge = true;
            int gx = x + 8 + gi++ * 20;
            Fluid fluid = w.contains("fluid") ? BuiltInRegistries.FLUID.get(ResourceLocation.parse(w.getString("fluid"))) : null;
            double frac = w.getLong("cap") > 0 ? (double) w.getLong("amount") / w.getLong("cap") : 0;
            GuiDraw.fluidGauge(g, gx, cy, 16, 44, fluid, frac);
            List<Component> tip = new ArrayList<>();
            tip.add(parse(w.getString("name")).copy().withStyle(ChatFormatting.GRAY));
            if (fluid != null) {
                tip.add(MiPlatform.get().fluidName(fluid).copy().withStyle(ChatFormatting.WHITE));
                tip.add(Component.literal(String.format(Locale.ROOT, "%,d / %,d mB", w.getLong("amount"), w.getLong("cap"))));
                tip.add(Component.literal(io.github.muxue1230.mi.core.config.MiClientConfig.temperature(Temperature.toCelsius(w.getInt("temp")), 0) + " · "
                        + io.github.muxue1230.mi.core.config.MiClientConfig.pressure(Units.toBar(w.getLong("pressure")))).withStyle(ChatFormatting.GRAY));
            } else {
                tip.add(Component.translatable("mi.gui.empty").withStyle(ChatFormatting.DARK_GRAY));
            }
            hovers.add(new FacilityScreen.Hover(gx, cy, 16, 44, tip));
        }
        if (anyGauge && !inMain()) cy += 52;
        final int off = contentOffset();
        x += off;
        final int aw2 = aw - off;
        for (Tag t : ws) {
            CompoundTag w = (CompoundTag) t;
            switch (w.getString("w")) {
                case "value" -> {
                    var value = parse(w.getString("value"));
                    String v = font.plainSubstrByWidth(value.getString(), aw2 - 47);
                    if (!v.equals(value.getString())) hovers.add(new FacilityScreen.Hover(
                            x + 8, cy, aw2 - 16, 10, List.of(value)));
                    int vw = font.width(v);
                    String n = font.plainSubstrByWidth(parse(w.getString("name")).getString(), aw2 - 20 - vw);
                    g.drawString(font, n, x + 8, cy, 0xFF5A5A5A, false);
                    g.drawString(font, v, x + aw2 - 8 - vw, cy, GuiDraw.TEXT, false);
                    cy += 10;
                }
                case "line" -> {
                    var line = parse(w.getString("text"));
                    if (font.width(line) > aw2 - 14) hovers.add(new FacilityScreen.Hover(
                            x + 8, cy, aw2 - 16, 10, List.of(line)));
                    g.drawString(font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                            font.substrByWidth(line, aw2 - 14)), x + 8, cy, GuiDraw.TEXT, false);
                    cy += 10;
                }
                case "bar" -> {
                    g.drawString(font, parse(w.getString("name")), x + 8, cy, 0xFF5A5A5A, false);
                    GuiDraw.hbar(g, x + 8, cy + 10, aw2 - 16, 5, w.getDouble("frac"), w.getInt("color"));
                    hovers.add(new FacilityScreen.Hover(x + 8, cy, aw2 - 16, 16, List.of(parse(w.getString("tip")))));
                    cy += 18;
                }
                case "trend" -> {
                    renderTrend(g, w, x + 8, cy, aw2 - 16);
                    cy += 36;
                }
                case "button", "tabs" -> cy += 18;
                case "editor" -> {
                    if (!w.getBoolean("multi")) cy += 18;
                }
                default -> {}
            }
        }
    }

    /** 遥测曲线：名字与当前值一行，下面 24 px 的曲线框；报警时名字和曲线变红，上下限画虚线。 */
    private void renderTrend(GuiGraphics g, CompoundTag w, int x, int y, int width) {
        boolean alarm = w.getBoolean("alarm");
        double cur = w.getDouble("cur");
        String v = Double.isNaN(cur) ? "—" : Math.abs(cur) >= 1e5 || cur == Math.rint(cur) ? String.format(Locale.ROOT, "%.0f", cur)
                : String.format(Locale.ROOT, "%.2f", cur);
        int vw = font.width(v);
        g.drawString(font, font.plainSubstrByWidth(parse(w.getString("name")).getString(), width - vw - 6), x, y,
                alarm ? 0xFFC03030 : 0xFF5A5A5A, false);
        g.drawString(font, v, x + width - vw, y, alarm ? 0xFFC03030 : GuiDraw.TEXT, false);
        int top = y + 10, h = 22;
        g.fill(x, top, x + width, top + h, 0xFF1E2A2A);
        long[] bits = w.getLongArray("h");
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (long b : bits) {
            double d = Double.longBitsToDouble(b);
            if (Double.isNaN(d)) continue;
            min = Math.min(min, d);
            max = Math.max(max, d);
        }
        if (w.contains("hi")) { min = Math.min(min, w.getDouble("hi")); max = Math.max(max, w.getDouble("hi")); }
        if (w.contains("lo")) { min = Math.min(min, w.getDouble("lo")); max = Math.max(max, w.getDouble("lo")); }
        if (min > max) return;
        if (max - min < 1e-9) { max += 1; min -= 1; }
        final double lo = min, span = max - min;
        java.util.function.DoubleUnaryOperator py = d -> top + h - 2 - (d - lo) / span * (h - 4);
        for (String k : new String[]{"hi", "lo"}) {
            if (!w.contains(k)) continue;
            int ly = (int) Math.round(py.applyAsDouble(w.getDouble(k)));
            for (int i = x + 1; i < x + width - 1; i += 4) g.fill(i, ly, i + 2, ly + 1, 0xFFB04040);
        }
        int n = bits.length;
        int color = alarm ? 0xFFFF5050 : 0xFF60E070;
        int prevX = -1, prevY = 0;
        for (int i = 0; i < n; i++) {
            double d = Double.longBitsToDouble(bits[i]);
            if (Double.isNaN(d)) {
                prevX = -1;
                continue;
            }
            int px = x + 1 + (int) Math.round((double) i / Math.max(1, io.github.muxue1230.mi.machines.control.TelemetryBoardBlock.HISTORY - 1) * (width - 3));
            int pyy = (int) Math.round(py.applyAsDouble(d));
            if (prevX >= 0) {
                int y0 = Math.min(prevY, pyy), y1 = Math.max(prevY, pyy);
                g.fill(prevX, y0, px + 1, y1 + 1, color);
            } else {
                g.fill(px, pyy, px + 1, pyy + 1, color);
            }
            prevX = px;
            prevY = pyy;
        }
        hovers.add(new FacilityScreen.Hover(x, top, width, h, List.of(Component.literal(
                String.format(Locale.ROOT, "%.2f … %.2f", lo, lo + span)))));
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, font.plainSubstrByWidth(title.getString(), 160), 8, 6, GuiDraw.TEXT, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, GuiDraw.TEXT, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        for (FacilityScreen.Hover h : hovers) {
            if (mouseX >= h.x() && mouseX < h.x() + h.w() && mouseY >= h.y() && mouseY < h.y() + h.h()) {
                g.renderComponentTooltip(font, h.lines(), mouseX, mouseY);
                return;
            }
        }
        double p = menu.data().contains("progress") ? menu.data().getDouble("progress") : -1;
        if (p >= 0 && mouseX >= leftPos + 77 && mouseX < leftPos + 99 && mouseY >= topPos + 44 && mouseY < topPos + 59) {
            g.renderTooltip(font, Component.literal(Math.round(p * 100) + "%"), mouseX, mouseY);
        }
    }
}
