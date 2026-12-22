package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.control.plc.PlcRoom;
import io.github.muxue1230.mi.plc.runtime.DebugProbe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.machines.gui.client.PlcRoomScreen.*;

/** A live, per-menu view. Only a single, manually pinned reference sample is kept on this client. */
final class PlcProbeScreen extends Screen {
    private static final int ROW = 29, FIRST = 80;
    private final DeviceScreen device;
    private final PlcRoomScreen room;
    private final List<CompoundTag> rows = new ArrayList<>();
    private final Map<String, CompoundTag> reference = new HashMap<>();
    private int group, page, capacity, w, h, x, y;
    private long baseTick = -1;
    private String applied = "", message = "";
    private EditBox box;
    private Button filter, pin, copy, previous, next;

    PlcProbeScreen(DeviceScreen device, PlcRoomScreen room, int group) {
        super(tr("title"));
        this.device = device;
        this.room = room;
        this.group = group;
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("mi.plc.probe." + key, args);
    }

    private Button button(Component label, int left, int top, int width, Runnable click) {
        return addRenderableWidget(Button.builder(label, b -> click.run()).bounds(x + left, y + top, width, 18).build());
    }

    private CompoundTag data() { return device.getMenu().data().getCompound("plc_room"); }

    @Override protected void init() {
        w = Math.min(596, width - 22);
        h = Math.min(380, height - 22);
        x = (width - w) / 2;
        y = (height - h) / 2;
        capacity = Math.max(1, (h - FIRST - 13) / ROW);
        String before = box == null ? applied : box.getValue();
        button(Component.translatable("gui.back"), w - 56, 0, 56, this::onClose);
        box = addRenderableWidget(new EditBox(font, x + 1, y + 23, w - 70, 16, tr("symbols")));
        box.setMaxLength(DebugProbe.MAX_INPUT);
        box.setValue(before);
        box.setHint(tr("hint"));
        box.setTooltip(Tooltip.create(tr("help")));
        button(tr("apply"), w - 65, 22, 65, this::apply);
        filter = button(tr("all"), 0, 44, 56, () -> {
            group = (group + 1) % (PlcRoom.GROUPS + 1);
            page = 0;
        });
        pin = button(tr("pin"), 59, 44, 62, this::pin);
        pin.setTooltip(Tooltip.create(tr("pin_tip")));
        copy = button(tr("copy"), 124, 44, 60, this::copy);
        copy.setTooltip(Tooltip.create(tr("copy_tip")));
        previous = button(Component.literal("<"), w - 103, 44, 23, () -> page--);
        next = button(Component.literal(">"), w - 23, 44, 23, () -> page++);
    }

    private void apply() {
        try {
            applied = String.join(",", DebugProbe.parse(box.getValue()).names());
            device.sendText(PlcRoom.MENU, "watch " + applied);
            reference.clear();
            baseTick = -1;
            page = 0;
            message = "";
        } catch (IllegalArgumentException bad) {
            message = tr("invalid").getString();
        }
    }

    private void pin() {
        reference.clear();
        if (baseTick >= 0) {
            baseTick = -1;
        } else {
            var data = data();
            baseTick = data.getLong("sample_tick");
            for (var item : data.getList("rows", Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) item;
                if (row.contains("probe")) reference.put(row.getString("id"), row.copy());
            }
        }
        message = "";
    }

    private String values(CompoundTag row) {
        if (!row.getBoolean("access")) return status("denied");
        if (!row.contains("probe")) return status("offline");
        var probe = row.getCompound("probe");
        if (!probe.getBoolean("ready")) return state(row);
        if (applied.isEmpty()) return details(row);
        var fields = new ArrayList<String>();
        int i = 0;
        for (String key : applied.split(",")) fields.add(key + "=" + probe.getString("v" + i++));
        return String.join("   ", fields);
    }

    private String details(CompoundTag row) {
        var p = row.getCompound("probe");
        String pc = p.contains("pc") ? "   PC " + Integer.toHexString(p.getInt("pc")) : "";
        if (p.contains("line")) pc += "   " + tr("line", p.getInt("line")).getString();
        return "RAM " + p.getInt("used") + "/" + row.getInt("ram") + "   " +
                tr("hardware", p.getInt("stack"), p.getInt("tasks"), p.getInt("missing")).getString() + pc;
    }

    private boolean changed(CompoundTag row) {
        var before = reference.get(row.getString("id"));
        if (before == null) return false;
        if (!row.getString("image").equals(before.getString("image"))
                || !state(row).equals(state(before)) || !values(row).equals(values(before))) return true;
        for (int i = 0; i < DebugProbe.MAX_NAMES; i++) {
            String key = "text" + i;
            if (!java.util.Objects.equals(row.getCompound("probe").get(key), before.getCompound("probe").get(key)))
                return true;
        }
        return false;
    }

    private void copy() {
        StringBuilder text = new StringBuilder("tick\tstation\tgroup\timage\tscan\tcycles\tbudget\tstate\twatch\n");
        for (var row : rows) {
            if (!row.contains("probe")) continue;
            var p = row.getCompound("probe");
            text.append(data().getLong("sample_tick")).append('\t').append(row.getString("id")).append('\t')
                    .append(row.getInt("group")).append('\t').append(row.getString("image")).append('\t')
                    .append(p.getLong("scans")).append('\t').append(p.getInt("cycles")).append('\t')
                    .append(p.getInt("budget")).append('\t').append(state(row)).append('\t')
                    .append(values(row)).append('\n');
        }
        minecraft.keyboardHandler.setClipboard(text.toString());
        message = tr("copied").getString();
    }

    private int pages() { return Math.max(1, Math.ceilDiv(rows.size(), capacity)); }

    private void update(CompoundTag data) {
        rows.clear();
        boolean live = data.contains("sample_tick") && applied.equals(data.getString("watch"));
        if (live) {
            for (var item : data.getList("rows", Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) item;
                if (!row.contains("probe")) reference.remove(row.getString("id"));
                if (group == 0 || row.getInt("group") == group) rows.add(row);
            }
        } else {
            reference.clear();
            baseTick = -1;
        }
        page = Math.clamp(page, 0, pages() - 1);
        previous.active = page > 0;
        next.active = page + 1 < pages();
        copy.active = rows.stream().anyMatch(r -> r.contains("probe"));
        pin.active = copy.active || baseTick >= 0;
        pin.setMessage(tr(baseTick >= 0 ? "clear" : "pin"));
        filter.setMessage(group == 0 ? tr("all") : tr("group", group));
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        super.renderBackground(g, mx, my, partial);
        panel(g, x - 7, y - 6, w + 14, h + 12);
    }

    private void text(GuiGraphics g, String s, int left, int top, int max, int color) {
        g.drawString(font, font.plainSubstrByWidth(s, max), x + left, y + top, color, false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        var data = data();
        update(data);
        super.render(g, mx, my, partial);
        String stamp = data.contains("sample_tick") ? "   T " + data.getLong("sample_tick") : "";
        if (baseTick >= 0) stamp += "   Δ T " + baseTick;
        text(g, title.getString() + stamp, 0, 4, w - 62, 0xFFFFFFFF);
        g.drawCenteredString(font, (page + 1) + " / " + pages(), x + w - 51, y + 49, 0xFFFFFFFF);
        String info = message;
        if (!data.getString("error").isEmpty()) info = status(data.getString("error"));
        else if (data.getString("reply").equals("bad_watch")) info = tr("invalid").getString();
        else if (info.isEmpty()) info = tr("legend", rows.size(), rows.stream().filter(this::changed).count()).getString();
        text(g, info, 0, 67, w, 0xFFFFD585);
        int start = page * capacity;
        String hover = "";
        for (int i = start; i < Math.min(rows.size(), start + capacity); i++) {
            var row = rows.get(i);
            var p = row.getCompound("probe");
            int top = FIRST + (i - start) * ROW;
            boolean over = mx >= x && mx < x + w && my >= y + top && my < y + top + ROW;
            boolean diff = changed(row);
            boolean bad = p.getBoolean("bad") || !p.getBoolean("ready") || !row.getString("fault").isEmpty();
            int bar = bad ? 0xFFFF867D : diff ? 0xFFFFC04A : 0xFF80CB86;
            g.fill(x, y + top, x + w, y + top + ROW - 1, over ? 0xFF3B4149 : 0xFF14191C);
            g.fill(x, y + top, x + 2, y + top + ROW - 1, bar);
            int right = w - Math.min(208, w * 47 / 100);
            String identity = name(row) + "  " + shortId(row.getString("id")) + "  " + state(row);
            text(g, identity, 6, top + 4, right - 10, 0xFFFFFFFF);
            String cost = p.getBoolean("ready") ? "#" + p.getLong("scans") + "   " + p.getInt("cycles")
                    + "/" + p.getInt("budget") : "";
            text(g, cost, right, top + 4, w - right - 2, 0xFF9AD8FF);
            text(g, values(row), 6, top + 16, w - 10, bar);
            if (over) {
                hover = identity + "  " + BlockPos.of(row.getLong("pos")).toShortString() + "\n"
                        + row.getString("cpu") + "  " + shortId(row.getString("image"));
                if (row.contains("probe")) hover += "\n" + details(row) + "\n" + values(row);
                if (diff) hover += "\n" + tr("before", values(reference.get(row.getString("id")))).getString();
            }
        }
        if (rows.isEmpty()) text(g, tr("empty").getString(), 0, FIRST + 8, w, 0xFFDDDDDD);
        text(g, tr("footer").getString(), 0, h - 10, w, 0xFFB9BEC3);
        if (!hover.isEmpty()) g.renderTooltip(font, font.split(Component.literal(hover), Math.min(w - 10, 330)), mx, my);
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (box.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            apply();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        page = Math.clamp(page - (int) Math.signum(dy), 0, pages() - 1);
        return true;
    }

    @Override public void tick() {
        if (minecraft.player == null || minecraft.player.containerMenu != device.getMenu()) minecraft.setScreen(null);
    }

    @Override public void onClose() {
        device.sendText(PlcRoom.MENU, "unwatch");
        minecraft.setScreen(room);
    }

    @Override public boolean isPauseScreen() { return false; }
}
