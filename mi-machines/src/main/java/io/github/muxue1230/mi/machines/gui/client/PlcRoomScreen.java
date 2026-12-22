package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.control.plc.PlcRoom;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Keeps the local container open. A selection follows a server-supplied chassis reference, never a row index. */
public final class PlcRoomScreen extends Screen {
    private static final int ROW = 26;
    private final DeviceScreen parent;
    private final Set<String> selected = new LinkedHashSet<>();
    private final Set<String> lastBatch = new LinkedHashSet<>();
    private String lastSource = "";
    private final List<CompoundTag> rows = new ArrayList<>();
    private int x, y, w, h, capacity, page, filter, group = 1;
    private boolean hub, linked;
    private Button prev, next, all, show, assign, choose, forget, stop, start, flash, cancel;
    private Button pair, auto, control, leave, watch, step;
    private String message = "";

    public PlcRoomScreen(DeviceScreen parent) {
        super(tr("title"));
        this.parent = parent;
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("mi.plc.room." + key, args);
    }

    static String status(String key) {
        if (key.isEmpty()) return "";
        if (key.startsWith("TARGET_MISMATCH")) return tr("result.target").getString();
        if (key.contains("MISSING_LIBRARY")) return tr("result.library").getString();
        if (key.startsWith("POST_08_")) return tr("result.nvram").getString();
        if (key.startsWith("POST_")) return tr("result.post").getString();
        return key.matches("[a-z_]+") ? tr("result." + key).getString() : key;
    }

    private CompoundTag data() { return parent.getMenu().data().getCompound("plc_room"); }

    private Button button(Component name, int dx, int dy, int width, Runnable click) {
        return addRenderableWidget(Button.builder(name, b -> click.run()).bounds(x + dx, y + dy, width, 18).build());
    }

    @Override
    protected void init() {
        w = Math.min(522, width - 20);
        h = Math.min(356, height - 18);
        x = (width - w) / 2;
        y = (height - h) / 2;
        capacity = Math.max(1, (h - 138) / ROW);
        button(Component.translatable("gui.back"), w - 56, 0, 56, this::onClose);
        watch = button(tr("watch"), w - 182, 0, 60, () -> {
            parent.sendText(PlcRoom.MENU, "watch ");
            minecraft.setScreen(new PlcProbeScreen(parent, this, filter));
        });
        watch.setTooltip(Tooltip.create(tr("watch_tip")));
        step = button(tr("step"), w - 119, 0, 60, () -> confirm("step"));
        step.setTooltip(Tooltip.create(tr("step_tip")));
        show = button(tr("all"), 0, 32, 72, () -> {
            filter = (filter + 1) % (PlcRoom.GROUPS + 1);
            selected.clear();
            page = 0;
        });
        all = button(tr("page"), 75, 32, 66, this::selectPage);
        prev = button(Component.literal("<"), w - 103, 32, 23, () -> page--);
        next = button(Component.literal(">"), w - 23, 32, 23, () -> page++);
        choose = button(tr("group", group), 0, h - 53, 54, () -> group = group % PlcRoom.GROUPS + 1);
        assign = button(tr("assign"), 57, h - 53, 62, () -> send(command("group " + group)));
        forget = button(tr("forget"), 122, h - 53, 73, () -> confirm("forget"));
        cancel = button(tr("cancel"), w - 88, h - 53, 88, () -> send("cancel " + data().getString("cancel")));
        int cell = w / 3;
        stop = button(tr("stop"), 0, h - 32, cell - 2, () -> confirm("stop"));
        flash = button(tr("flash"), cell + 1, h - 32, cell - 2, () -> confirm("flash"));
        flash.setTooltip(Tooltip.create(tr("flash_tip")));
        start = button(tr("start"), cell * 2 + 2, h - 32, w - cell * 2 - 2, () -> confirm("start"));
        pair = button(tr("pair"), 0, h - 32, w / 2 - 2, () -> confirm("pair"));
        auto = button(tr("auto"), w / 2 + 2, h - 32, w / 2 - 2, () -> confirm("auto"));
        auto.setTooltip(Tooltip.create(tr("auto_tip")));
        control = button(tr("control"), w / 2 + 2, h - 53, w / 2 - 2, () -> confirm("control"));
        control.setTooltip(Tooltip.create(tr("control_tip")));
        leave = button(tr("leave"), (w - 144) / 2, h - 32, 144, () -> confirm("leave"));
    }

    private String command(String op) {
        return op + " " + String.join(" ", selected);
    }

    private void send(String command) {
        selected.clear();
        message = "";
        parent.sendText(PlcRoom.MENU, command);
    }

    static String name(CompoundTag row) {
        return row.getString("label").isBlank() ? "PLC " + row.getString("id").substring(0, 6) : row.getString("label");
    }

    private static String coords(CompoundTag row) { return BlockPos.of(row.getLong("pos")).toShortString(); }

    private boolean marked(CompoundTag row) { return selected.contains(row.getString("ref")); }

    private void confirm(String op) {
        var data = data();
        // Capture the exact target(s) and chip seen before the dialog opened, even if a sync arrives meanwhile.
        String request = switch (op) {
            case "leave" -> "leave " + data.getString("ticket");
            case "flash" -> command("flash " + data.getString("source"));
            default -> command(op);
        };
        var targets = rows.stream().filter(row -> op.equals("leave") || marked(row)).toList();
        if (targets.isEmpty()) return;
        var first = targets.getFirst();
        String who = targets.size() == 1 ? name(first) : tr("batch", targets.size()).getString();
        Component note = tr("confirm." + op, who, data.getString("hint"), shortId(first.getString("image")));
        minecraft.setScreen(new Confirmation(op, request, note, targets));
    }

    private final class Confirmation extends Screen {
        private final String op, request;
        private final Component note;
        private final List<CompoundTag> targets;
        private int offset, size, left, top, span;

        Confirmation(String op, String request, Component note, List<CompoundTag> targets) {
            super(tr(op));
            this.op = op;
            this.request = request;
            this.note = note;
            this.targets = targets;
        }

        @Override
        protected void init() {
            span = Math.min(450, width - 32);
            left = (width - span) / 2;
            top = 43 + font.split(note, span).size() * font.lineHeight;
            size = Math.max(1, (height - 66 - top) / 16);
            offset = 0;
            addRenderableWidget(Button.builder(Component.translatable("gui.yes"), b -> {
                if (minecraft.player != null && minecraft.player.containerMenu == parent.getMenu()) {
                    if (op.equals("flash")) {
                        lastBatch.clear();
                        lastSource = request.split(" ", 3)[1];
                        targets.forEach(t -> lastBatch.add(t.getString("id")));
                    }
                    send(request);
                }
                onClose();
            }).bounds(left, height - 36, span / 2 - 2, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("gui.no"), b -> onClose())
                    .bounds(left + span / 2 + 2, height - 36, span / 2 - 2, 20).build());
            if (targets.size() > size) {
                addRenderableWidget(Button.builder(Component.literal("<"), b -> offset = Math.max(0, offset - size))
                        .bounds(left, height - 60, 30, 18).build());
                addRenderableWidget(Button.builder(Component.literal(">"), b -> {
                    if (offset + size < targets.size()) offset += size;
                }).bounds(left + span - 30, height - 60, 30, 18).build());
            }
        }

        @Override
        public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
            super.renderBackground(g, mx, my, partial);
            panel(g, left - 8, 8, span + 16, height - 16);
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float partial) {
            super.render(g, mx, my, partial);
            g.drawCenteredString(font, title, width / 2, 15, 0xFFFFFFFF);
            g.drawWordWrap(font, note, left, 31, span, 0xFFFFE1A0);
            int end = Math.min(targets.size(), offset + size);
            for (int i = offset; i < end; i++) {
                var row = targets.get(i);
                int y = top + 16 * (i - offset);
                String state = op.equals("flash") ? status(row.getString("preflight")) : state(row);
                boolean skip = op.equals("flash") && !state.isEmpty();
                if (state.isEmpty()) state = tr("ready").getString();
                int start = left + span * 2 / 3;
                String pos = coords(row);
                int address = Math.min(left + span / 3, start - font.width(pos) - 4);
                g.fill(left, y - 3, left + span, y + 11, 0xFF383838);
                g.drawString(font, font.plainSubstrByWidth(name(row), address - left - 6), left + 3, y, 0xFFFFFFFF, false);
                g.drawString(font, pos, address, y, 0xFFCCCCCC, false);
                g.drawString(font, font.plainSubstrByWidth(state, span / 3 - 4), start, y, skip ? 0xFFFF9984 : 0xFFACED98, false);
            }
            if (targets.size() > size)
                g.drawCenteredString(font, (offset + 1) + "–" + end + " / " + targets.size(), width / 2, height - 55, 0xFFFFFFFF);
        }

        @Override
        public void onClose() {
            minecraft.setScreen(minecraft.player != null && minecraft.player.containerMenu == parent.getMenu()
                    ? PlcRoomScreen.this : null);
        }

        @Override
        public boolean isPauseScreen() { return false; }
    }

    private void toggle(CompoundTag row) {
        if (linked || !row.getBoolean("access")) return;
        String ref = row.getString("ref");
        message = "";
        if (selected.remove(ref)) return;
        if (!hub) selected.clear();
        if (selected.size() < PlcRoom.BATCH) selected.add(ref);
        else message = tr("limit", PlcRoom.BATCH).getString();
    }

    private int begin() { return page * capacity; }
    private int end() { return Math.min(begin() + capacity, rows.size()); }
    private int pages() { return Math.max(1, Math.ceilDiv(rows.size(), capacity)); }

    private void selectPage() {
        var visible = rows.subList(begin(), end()).stream().filter(r -> r.getBoolean("access")).toList();
        boolean clear = visible.stream().allMatch(this::marked);
        for (var row : visible) if (clear || !marked(row)) toggle(row);
    }

    private void update(CompoundTag data) {
        hub = data.getBoolean("central");
        linked = data.contains("ticket");
        rows.clear();
        for (var tag : data.getList("rows", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) tag;
            if (!hub || filter == 0 || filter == row.getInt("group")) rows.add(row);
        }
        page = Math.clamp(page, 0, pages() - 1);
        var chosen = rows.stream().filter(this::marked).toList();
        if (chosen.size() != selected.size() || chosen.stream().anyMatch(r -> !r.getBoolean("access"))) {
            selected.clear();
            message = status("stale");
        }
        boolean ready = !selected.isEmpty();
        boolean idle = data.getInt("queue") == 0;
        boolean online = ready && chosen.stream().allMatch(r -> r.getBoolean("live"));
        prev.active = page > 0;
        next.active = page + 1 < pages();
        show.visible = all.visible = choose.visible = assign.visible = forget.visible = hub;
        stop.visible = start.visible = flash.visible = cancel.visible = watch.visible = step.visible = hub;
        show.setMessage(filter == 0 ? tr("all") : tr("filter", filter));
        choose.setMessage(tr("group", group));
        all.active = !rows.isEmpty();
        assign.active = idle && ready;
        forget.active = idle && ready && chosen.stream().noneMatch(r -> r.getBoolean("live"));
        cancel.active = data.contains("cancel");
        stop.active = start.active = online && idle && data.getString("error").isEmpty();
        watch.active = !rows.isEmpty() && data.getString("error").isEmpty();
        step.active = stop.active && chosen.stream().noneMatch(r -> r.getBoolean("running"));
        flash.active = stop.active && data.contains("source") && chosen.stream().anyMatch(r -> r.getString("preflight").isEmpty());
        pair.visible = auto.visible = control.visible = !hub && !linked;
        pair.active = ready;
        auto.active = control.active = ready && chosen.getFirst().getBoolean("auto");
        leave.visible = linked;
        leave.active = data.getBoolean("leave");
    }

    static String shortId(String digest) { return digest.isEmpty() ? "-" : digest.substring(0, Math.min(8, digest.length())); }

    static String state(CompoundTag row) {
        if (!row.getBoolean("live")) return status("offline");
        if (!row.getString("fault").isEmpty()) return Component.translatable(row.getString("fault")).getString();
        return status(row.getBoolean("running") ? "started" : "stopped");
    }

    private void text(GuiGraphics g, String s, int dx, int dy, int max, int color) {
        g.drawString(font, font.plainSubstrByWidth(s, max), x + dx, y + dy, color, false);
    }

    private int at(double mx, double my) {
        if (mx < x || mx >= x + w || my < y + 54) return -1;
        int index = begin() + (int) (my - y - 54) / ROW;
        return index >= end() ? -1 : index;
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF090909);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFF626262);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFF242425);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        super.renderBackground(g, mx, my, partial);
        panel(g, x - 7, y - 6, w + 14, h + 12);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        var data = data();
        update(data);
        super.render(g, mx, my, partialTick);
        if (data.isEmpty()) return;
        String label = data.getString("label");
        String counts = hub ? "   " + tr("online", rows.stream().filter(r -> r.getBoolean("live")).count(), rows.size()).getString() : "";
        String head = tr(hub ? "title" : "link").getString() + counts + "   " + label + "  [" + coords(data) + "]";
        text(g, head, 0, 4, w - (hub ? 187 : 60), 0xFFFFFFFF);
        String hint = hub ? data.contains("hint") ? "LIB   " + data.getString("hint")
                : tr(data.contains("media") ? "damaged" : "insert").getString()
                : tr(linked ? "linked" : "select").getString();
        String pending = data.getInt("queue") == 0 ? "" : tr("queue", data.getInt("queue")).getString();
        int pendingX = w - font.width(pending);
        text(g, hint, 0, 20, pendingX - 3, 0xFFFFDB8A);
        if (!pending.isEmpty()) text(g, pending, pendingX, 20, w - pendingX, 0xFF9BD7FF);
        String stats = hub ? tr("count", selected.size()).getString() : tr("hosts").getString();
        text(g, stats, hub ? 145 : 0, 37, w - (hub ? 250 : 106), 0xFFD0D0D0);
        g.drawCenteredString(font, (page + 1) + " / " + pages(), x + w - 51, y + 37, 0xFFFFFFFF);
        int hover = at(mx, my);
        g.fill(x - 1, y + 53, x + w + 1, y + h - 82, 0xFF111111);
        if (rows.isEmpty()) {
            var info = tr(hub ? filter == 0 ? "empty" : "empty_group" : "no_hosts");
            g.drawWordWrap(font, info, x + 9, y + 64, w - 18, 0xFFDDDDDD);
        }
        for (int i = begin(); i < end(); i++) {
            var row = rows.get(i);
            int top = 54 + ROW * (i - begin());
            boolean selected = marked(row), live = row.getBoolean("live");
            boolean fault = !row.getString("fault").isEmpty();
            int color = !live ? 0xFF999999 : fault ? 0xFFFF9984 : row.getBoolean("running") ? 0xFF99EA94 : 0xFFFFDA84;
            int bg = selected ? 0xFF254C63 : i == hover ? 0xFF484848 : i % 2 == 0 ? 0xF0282828 : 0xF0343434;
            g.fill(x, y + top, x + w, y + top + ROW - 1, bg);
            g.fill(x, y + top, x + 3, y + top + ROW - 1, color);
            String prefix = linked ? "" : !row.getBoolean("access") ? "[-] " : selected ? "[x] " : "[ ] ";
            String id = (hub ? "G" + row.getInt("group") + "  " : "") + name(row);
            int mid = w * 43 / 100, right = w * 70 / 100;
            text(g, prefix + id, 7, top + 3, mid - 10, 0xFFFFFFFF);
            text(g, coords(row), 7, top + 14, mid - 10, 0xFFBDBDBD);
            text(g, state(row), mid, top + 3, right - mid - 5, color);
            if (live) text(g, cpu(row) + "  " + row.getInt("ram") / 1024 + " KiB", mid, top + 14,
                    right - mid - 5, 0xFFCECECE);
            String result = status(row.getString("result"));
            if (row.contains("progress")) result = tr("writing", row.getInt("progress")).getString();
            if (result.isEmpty() && row.contains("preflight")) {
                result = status(row.getString("preflight"));
                if (result.isEmpty()) result = tr("ready").getString();
            }
            if (result.isEmpty() && row.getBoolean("control")) result = tr("controlled").getString();
            if (result.isEmpty() && row.getBoolean("auto")) result = tr(linked || hub ? "granted" : "auto_ready").getString();
            if (result.isEmpty() && row.getBoolean("authorized")) result = tr("changed").getString();
            if (result.isEmpty() && linked) result = tr("pair").getString();
            int colorResult = switch (row.getString("result")) {
                case "written", "same", "started" -> 0xFF99EA94;
                case "", "stopped", "queued" -> 0xFFFFDF99;
                default -> 0xFFFF9984;
            };
            text(g, result, right, top + 3, w - right - 4, colorResult);
            if (live) text(g, "ROM " + shortId(row.getString("image")), right, top + 14, w - right - 4, 0xFFCECECE);
            if (row.contains("progress"))
                g.fill(x, y + top + ROW - 2, x + w * row.getInt("progress") / 100, y + top + ROW - 1, 0xFF80D4FF);
        }
        if (!rows.isEmpty()) details(g, rows.get(hover >= 0 ? hover : begin()), hover >= 0, mx, my);
        if (!hub) text(g, tr(linked ? "local_leave" : "permissions").getString(), 0, h - 49,
                linked ? w : w / 2 - 3, 0xFFD0D0D0);
        String footer = message.isEmpty() ? status(data.getString("reply")) : message;
        if (message.isEmpty() && data.getString("reply").equals("queued") && data.getInt("queue") == 0) {
            int written = 0, same = 0;
            for (var entry : data.getList("rows", Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) entry;
                if (!lastBatch.contains(row.getString("id"))) continue;
                if (row.getString("result").equals("written")) written++;
                if (row.getString("result").equals("same")) same++;
            }
            footer = lastSource.equals(data.getString("source"))
                    ? tr("done", written, same, lastBatch.size() - written - same).getString() : status("source");
        }
        if (!data.getString("error").isEmpty()) footer = status(data.getString("error"));
        if (footer.isEmpty()) footer = tr(hub ? "workflow" : "tip").getString();
        text(g, footer, 0, h - 10, w, 0xFFFFFFFF);
    }

    private static String cpu(CompoundTag row) {
        return row.getString("cpu").toUpperCase(Locale.ROOT).replace('_', ' ');
    }

    private void details(GuiGraphics g, CompoundTag row, boolean hovered, int mx, int my) {
        String hardware = row.getBoolean("live") ? String.format(Locale.ROOT, "%s   %.0f W   %.1f °C   ROM %d/%d B",
                cpu(row), row.getDouble("watts"), row.getDouble("temp"), row.getInt("used"), row.getInt("rom")) : status("offline");
        hardware = "#" + shortId(row.getString("id")) + "   " + hardware;
        String reason = row.getString("reason");
        if (reason.isEmpty()) reason = row.getString("result").matches("[a-z_]+")
                ? status(row.getString("result")) : row.getString("result");
        if (row.getBoolean("authorized")) reason = tr(row.getBoolean("control") ? "controlled"
                : row.getBoolean("auto") ? "granted" : "changed").getString() + "   " + reason;
        if (row.getInt("rate") > 0) {
            String path = tr(row.getBoolean("radio") ? "wireless" : "wired", row.getInt("rate") / 1024).getString();
            if (row.contains("ticks")) path += "  " + row.getInt("ticks") + "t";
            reason = path + "   " + reason;
        }
        if (!linked && !row.getBoolean("access")) reason = status("denied");
        // The row already names the station. Keep its link, permission and receipt together on narrow screens.
        String specs = hardware;
        String label = name(row) + "   ";
        String receipt = label + reason;
        if (!reason.isEmpty() && font.width(receipt) > w) {
            if (font.width(label + specs) <= w) specs = label + specs;
            receipt = reason;
        }
        String top = fitDetail(specs), bottom = fitDetail(receipt);
        g.drawString(font, top, x, y + h - 79, 0xFFEAEAEA, false);
        g.drawString(font, bottom, x, y + h - 68, 0xFFCECECE, false);
        if (hovered && (!top.equals(specs) || !bottom.equals(receipt) || font.width(label) > w / 3)) {
            g.renderTooltip(font, font.split(Component.literal(name(row) + "\n" + hardware + "\n" + reason),
                    Math.min(240, w - 20)), mx, my);
        }
    }

    private String fitDetail(String value) {
        return font.width(value) <= w ? value : font.plainSubstrByWidth(value, w - font.width("…")) + "…";
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int index = at(mx, my);
        if (button == 0 && index >= 0) {
            toggle(rows.get(index));
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        page = Math.clamp(page - (int) Math.signum(dy), 0, pages() - 1);
        return true;
    }

    @Override
    public void tick() {
        if (minecraft.player == null || minecraft.player.containerMenu != parent.getMenu()) minecraft.setScreen(null);
    }

    @Override
    public void onClose() {
        parent.sendText(PlcRoom.MENU, "close");
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
