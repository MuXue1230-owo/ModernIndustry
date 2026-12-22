package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.gui.FacilityMenu;
import io.github.muxue1230.mi.machines.gui.LabPayload;
import io.github.muxue1230.mi.machines.research.Prototype;
import io.github.muxue1230.mi.machines.research.Prototype.Mode;
import io.github.muxue1230.mi.machines.research.Prototype.Subject;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.glfw.GLFW;

import java.util.EnumMap;

import static io.github.muxue1230.mi.machines.gui.LabPayload.*;
import static io.github.muxue1230.mi.machines.gui.client.LabCanvas.*;

/** A client-side oscilloscope over the still open facility menu. Only deliberate commits use materials. */
public final class ResearchScreen extends Screen {
    private final FacilityScreen parent;
    private final FacilityMenu menu;
    private final EnumMap<Subject, LabDraft> drafts = new EnumMap<>(Subject.class);
    private LabDraft d;
    private LabCanvas c;
    private LabScope scope;
    private int x, y, w, h, right, body, bodyH, sidebar;
    private int event, clock, quoted, sent = -100;
    private String message = "";
    private int messageEnd;
    private boolean dragging, pending, moved, routes, industrialPage;
    private int entryX = -1, entryY;
    private CompoundTag bill;

    public ResearchScreen(FacilityScreen parent) {
        super(Component.translatable("mi.lab.title"));
        this.parent = parent;
        this.menu = parent.getMenu();
        for (Subject s : Subject.values()) drafts.put(s, new LabDraft(s, data().getCompound(s.id)));
        d = drafts.get(Subject.CELL);
        event = data().getInt("event");
    }

    private CompoundTag data() { return menu.data().getCompound("lab"); }
    private CompoundTag project() { return data().getCompound(d.subject.id); }
    private boolean started() { return project().getBoolean("started"); }
    private boolean canRestore() { return d.subject == Subject.CPU && (project().getInt("passed") & Mode.STANDARD.bit()) == 0; }
    private boolean cleared(Mode mode) { return (project().getInt("passed") & mode.bit()) != 0; }

    @Override
    protected void init() {
        w = Math.min(width - 6, 500);
        h = Math.min(height - 6, 344);
        x = (width - w) / 2;
        y = (height - h) / 2;
        sidebar = Math.clamp(w / 3, 98, 153);
        right = x + w - sidebar - 7;
        body = y + 65;
        bodyH = h - 91;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void tick() {
        clock++;
        if (minecraft.player == null || minecraft.player.containerMenu != menu || data().isEmpty()) {
            minecraft.setScreen(null);
            return;
        }
        var view = data();
        for (var entry : drafts.entrySet()) entry.getValue().sync(view.getCompound(entry.getKey().id), false);
        if (event != view.getInt("event")) {
            event = view.getInt("event");
            String result = view.getString("message");
            pending = false;
            bill = view.contains("bill") && view.getInt("subject") == d.subject.ordinal() ? view.getCompound("bill") : null;
            if (bill != null) quoted = clock;
            if (!result.isEmpty()) notify(tr("msg." + result));
            else messageEnd = 0;
        }
        if (pending && clock - sent > 80) {
            pending = false;
            notify(tr("msg.timeout"));
        }
        if (bill == null && !pending && clock % 3 == 0) d.tick();
    }

    private void notify(String text) {
        message = text;
        messageEnd = clock + 95;
    }

    private void send(int action, long ticket) {
        if (pending) return;
        sent = clock;
        pending = true;
        d.playing = false;
        MiPlatform.get().sendToServer(new LabPayload(menu.containerId, action, d.subject.ordinal(), d.mode.ordinal(),
                d.work.code(), d.reference.code(), d.revision, ticket));
    }

    private void goBack() {
        if (pending) return;
        if (started() && d.dirty() && !d.conflict) send(SAVE, 0);
        minecraft.setScreen(parent);
    }

    @Override
    public void onClose() {
        if (routes) {
            routes = false;
        } else if (bill != null) {
            bill = null;
            send(CANCEL, 0);
        } else goBack();
    }

    private void select(Subject s) {
        if (pending || s == d.subject) return;
        if (started() && d.dirty() && !d.conflict) send(SAVE, 0);
        d.playing = false;
        d = drafts.get(s);
        messageEnd = 0;
    }

    private void copy() {
        minecraft.keyboardHandler.setClipboard(d.work.share());
        notify(tr("copied", d.work.share()));
    }

    private void paste() {
        try {
            d.edit(Prototype.parse(minecraft.keyboardHandler.getClipboard()));
            notify(tr("pasted"));
        } catch (IllegalArgumentException ex) {
            notify(tr("invalid"));
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        if (entryX < 0) {
            entryX = mx;
            entryY = my;
        }
        // Opening the workbench often leaves the cursor on top of a component.
        if (entryX != mx || entryY != my) moved = true;
        c = new LabCanvas(g, font, moved ? mx : -1, moved ? my : -1);
        GuiDraw.panel(g, x, y, w, h);
        if (routes) {
            routeMap();
            c.finish();
            return;
        }
        header();
        int left = x + 7, lw = right - left - 6;
        int diagram = Math.clamp(bodyH * 54 / 100, 70, bodyH - 65);
        scope = new LabScope(c, d, left, body + diagram + 5, lw, bodyH - diagram - 5);
        modes();
        if (started()) {
            new LabDiagram(c, d, left, body, lw, diagram).draw();
            scope.draw();
        } else {
            introduction(left, body, lw, bodyH);
        }
        new LabReadings(c, d, right, body, sidebar, bodyH).draw(started());
        controls();
        if (bill != null) receipt();
        c.finish();
    }

    private void toggleRoutes() {
        routes = !routes;
        industrialPage = d.subject.industrial();
        dragging = false;
        d.playing = false;
        scope = null;
    }

    private void routeMap() {
        int tab = Math.min(85, (w - 82) / 3);
        c.button(x + 6, y + 5, tab, 16, tr("tree.core"), tr("page.core.tip"),
                industrialPage ? BUTTON : ACTIVE, () -> industrialPage = false);
        c.button(x + 8 + tab, y + 5, tab, 16, tr("tree.plant"), tr("page.industry.tip"),
                industrialPage ? ACTIVE : BUTTON, () -> industrialPage = true);
        c.button(x + w - 64, y + 5, 58, 16, tr("tree.back"), "T / Esc", BUTTON, this::toggleRoutes);
        new LabRoutes(c, data(), x + 6, y + 25, w - 12, h - 46, industrialPage, (s, m) -> {
            select(s);
            d.select(m);
            messageEnd = 0;
            routes = false;
        }).draw();
        c.label(tr("tree.legend"), x + 8, y + h - 15, w - 16, MUTED);
    }

    private void header() {
        int top = y + 5;
        int slot = Math.clamp((w - 90) / 7, 32, 44);
        int left = x + w - 6 - slot * 7;
        int treeWidth = Math.min(54, Math.max(left - x - 58, font.width(tr("tree")) + 6));
        String title = tr("title");
        if (font.width(title) > left - x - treeWidth - 13) title = tr("tree.back");
        c.label(title, x + 6, top + 4, left - x - treeWidth - 11, INK);
        c.button(left - treeWidth - 2, top, treeWidth, 15, tr("tree"), tr("tree.tip"), 0xFF365569, this::toggleRoutes);
        if (left - treeWidth - x >= 132)
            c.label(tr("clean", data().getInt("clean")), x + 74, top + 4, left - treeWidth - x - 80, MUTED);
        boolean ready = started() && !pending;
        c.button(left, top, slot - 1, 15, tr("undo"), "Ctrl+Z", BUTTON, ready && d.canUndo() ? () -> d.history(false) : null);
        c.button(left + slot, top, slot - 1, 15, tr("redo"), "Ctrl+Y", BUTTON, ready && d.canRedo() ? () -> d.history(true) : null);
        c.button(left + slot * 2, top, slot, 15, tr("clone"), tr("clone.tip"), BUTTON, ready ? d::cloneWork : null);
        c.button(left + slot * 3 + 1, top, slot - 2, 15, tr("original"), tr("original.tip"), BUTTON, ready ? () -> d.edit(d.subject.original()) : null);
        c.button(left + slot * 4, top, slot - 1, 15, tr("copy"), tr("copy.tip"), BUTTON, ready ? this::copy : null);
        c.button(left + slot * 5, top, slot, 15, tr("paste"), tr("paste.tip"), BUTTON, ready ? this::paste : null);
        c.button(left + slot * 6 + 1, top, slot - 1, 15, tr("back"), tr("back.tip"), BUTTON, this::goBack);

        // Keep room for the item, the caption and the progress lamp at minimum GUI size.
        boolean industry = d.subject.industrial();
        Subject[] subjects = Subject.values();
        int split = Subject.CASTING.ordinal();
        int first = industry ? split : 0, end = industry ? subjects.length : split;
        int page = Math.clamp(w / 7, 44, 70);
        int step = (w - 12 - page) / (end - first);
        String next = industry ? "page.core" : "page.industry";
        c.button(x + w - page - 6, y + 23, page, 21, tr(next), tr(next + ".tip"), 0xFF365569,
                () -> select(industry ? Subject.CELL : Subject.CASTING));
        for (int i = first; i < end; i++) {
            Subject s = subjects[i];
            int at = x + 6 + step * (i - first), ty = y + 23;
            String label = tr("subject." + id(s));
            boolean selected = s == d.subject;
            int color = c.over(at, ty, step - 1, 21) ? 0xFF616E96 : selected ? ACTIVE : BUTTON;
            c.bevel(at, ty, step - 1, 21, color, !selected);
            String caption = font.width(label) > step - 32 ? tr("tab." + id(s)) : label;
            boolean icon = step >= 57;
            if (icon) c.g.renderItem(item(s.sample), at + 3, ty + 2);
            int offset = icon ? 22 : 6;
            c.g.drawString(font, c.fit(caption, step - offset - 10), at + offset, ty + 7, WHITE, true);
            var state = data().getCompound(s.id);
            GuiDraw.lamp(c.g, at + step - 10, ty + 7, state.getInt("passed") != 0 ? GREEN : state.getBoolean("started") ? YELLOW : GRID);
            c.zone(at, ty, step - 1, 21, label + " " + Integer.bitCount(state.getInt("passed")) + "/" + s.modes().size(), b -> select(s));
        }
    }

    private void modes() {
        int left = x + 6, top = y + 46;
        var modes = d.subject.modes();
        int size = (right - left - 4) / modes.size();
        for (int i = 0; i < modes.size(); i++) {
            Mode m = modes.get(i);
            int tx = left + size * i;
            String note = LabRoutes.dossier(d.subject, m);
            if (d.subject.industrial() && m != Mode.STANDARD) note += "\n" + tr("industrial.branch", m.sets);
            c.button(tx, top, size - 1, 15, LabRoutes.label(d.subject, m), note,
                    d.mode == m ? ACTIVE : BUTTON, () -> d.select(m));
            if (cleared(m)) c.box(tx + 2, top + 2, 3, 3, GREEN);
        }
        c.button(right - 1, top, sidebar + 2, 15, started() ? tr("probe", scope.probeName()) : tr("clean", data().getInt("clean")),
                tr("probe.tip"), BUTTON, started() ? () -> d.probe = (d.probe + 1) % d.subject.probes : null);
    }

    private void introduction(int left, int top, int width, int height) {
        GuiDraw.inset(c.g, left, top, width, height, PAPER);
        var sample = item(d.subject.sample);
        int mid = left + width / 2;
        c.center(tr("stage"), mid, top + 9, INK);
        c.socket(mid - 30, top + 25, "minecraft:nether_star");
        c.center("+", mid, top + 29, MUTED);
        c.socket(mid + 14, top + 25, d.subject.sample);
        String inputs = tr("inputs", sample.getHoverName().getString());
        if (font.width(inputs) <= width - 10) {
            c.center(inputs, mid, top + 48, INK);
        } else {
            c.wrap(inputs, left + 6, top + 42, width - 12, 20, INK);
        }
        c.box(left + 8, top + 62, width - 16, 1, 0xFFAAA28D);
        c.wrap(tr("intro." + id(d.subject)), left + 9, top + 69, width - 18, height - 104, MUTED);
        c.wrap(tr("stage.tip"), left + 9, top + height - 33, width - 18, 30, GOOD);
    }

    private void controls() {
        int top = y + h - 21;
        int end = x + w - 6;
        int primary = w >= 390 ? 79 : 61;
        int at = end - primary;
        boolean ready = (project().getInt("passed") & d.mode.prerequisite()) == d.mode.prerequisite();
        int action = started() ? VERIFY : START;
        String hint = !started() ? tr("stage.tip") : !ready ? tr("msg.locked") : tr("trial.tip", d.mode.sets);
        c.button(at, top, primary, 16, tr(action == START ? "start" : "trial"), hint,
                ACTION, pending || d.conflict || (started() && !ready) ? null : () -> send(action, 0));
        if (canRestore()) {
            at -= 54;
            c.button(at, top, 52, 16, tr("restore"), tr("restore.tip"), BUTTON, pending ? null : () -> send(RESTORE, 0));
        }
        if (started()) {
            at -= 40;
            if (d.conflict) {
                c.button(at, top, 38, 16, tr("reload"), tr("reload.tip"), BAD, () -> d.sync(project(), true));
            } else {
                c.button(at, top, 38, 16, tr("save"), tr("save.tip"), BUTTON, d.dirty() && !pending ? () -> send(SAVE, 0) : null);
            }
            var p = project();
            if (p.getInt("serial") > 0) {
                at -= 38;
                String detail = LabRoutes.label(d.subject, Mode.values()[p.getInt("mode")]) + " " + tr(p.getBoolean("pass") ? "msg.passed" : "msg.failed");
                c.button(at, top, 36, 16, "#" + p.getInt("serial"), detail + "\n" + tr("replay"), BUTTON, () -> {
                    d.select(Mode.values()[p.getInt("mode")]);
                    d.edit(new Prototype(d.subject, p.getInt("last")));
                });
            }
        }
        String status;
        int color = INK;
        var fail = d.trace.failure();
        if (pending) status = tr("busy");
        else if (d.conflict) { status = tr("msg.conflict"); color = BAD; }
        else if (clock < messageEnd) status = message;
        else if (data().getBoolean("review")) { status = tr("msg.review"); color = BAD; }
        else if (!started()) status = tr("cost");
        else if (fail != null) { status = LabReadings.failure(d.trace, fail); color = BAD; }
        else { status = tr("simulated", d.mode.sets); color = GOOD; }
        c.label(status, x + 7, top + 4, at - x - 11, color);
    }

    private void receipt() {
        c.modal();
        c.g.pose().pushPose();
        c.g.pose().translate(0, 0, 250);
        c.box(0, 0, width, height, 0xBA000000);
        int action = bill.getInt("action");
        var costs = bill.getList("materials", Tag.TAG_COMPOUND);
        int pw = Math.min(w - 14, 314), ph = Math.min(h - 7, 123 + 20 * costs.size());
        int px = x + (w - pw) / 2, py = y + (h - ph) / 2;
        int rightEdge = px + pw - 9;
        boolean restore = action == RESTORE, trial = action == VERIFY;
        boolean pass = bill.getBoolean("pass");
        long ticket = bill.getLong("ticket");
        GuiDraw.panel(c.g, px, py, pw, ph);
        String title = tr(restore ? "restore" : trial ? "trial" : "start");
        String name = Component.translatable("research.mi." + d.subject.id + (trial ? d.mode.suffix : "")).getString();
        c.label(title + " / " + name, px + 9, py + 8, pw - 18, INK);
        c.text(tr("staging"), px + 9, py + 23, MUTED);
        c.right(tr("qty"), rightEdge, py + 23, MUTED);
        int top = py + 37;
        int row = Math.min(20, (ph - 119) / Math.max(1, costs.size()));
        for (int i = 0; i < costs.size(); i++) {
            var material = costs.getCompound(i);
            int have = material.getInt("have"), need = material.getInt("need");
            String path = material.getString("item");
            int offset = row >= 18 ? 22 : 0;
            if (offset > 0) c.socket(px + 10, top, path);
            String label = material.getBoolean("keep") ? name + " " + tr("kept") : item(path).getHoverName().getString();
            int baseline = top + (row - 10) / 2;
            c.label(label, px + 9 + offset, baseline, pw - 80 - offset, INK);
            c.right(have + " / " + need, rightEdge, baseline, have < need ? BAD : GOOD);
            top += row;
        }
        c.box(px + 9, top + 1, pw - 18, 1, 0xFF868686);
        int energy = bill.getInt("energy");
        c.text(tr("charge"), px + 9, top + 6, MUTED);
        c.right(FacilityScreen.joules(bill.getLong("stored")) + " / " + FacilityScreen.joules(energy),
                rightEdge, top + 6, bill.getLong("stored") < energy ? BAD : GOOD);
        String forecast = tr(restore ? "restore.tip" : !trial ? "dismantle" : pass ? "willpass" : "willfail");
        c.wrap(forecast, px + 9, top + 20, pw - 18, 22, trial && !pass ? BAD : INK);
        String warning = ticket == 0 ? tr("msg." + data().getString("message")) : tr(restore ? "kept" : trial ? "spent" : "sample.spent");
        c.label(warning, px + 9, py + ph - 37, pw - 18, restore ? GOOD : BAD);
        int by = py + ph - 24;
        c.button(px + 8, by, 70, 17, tr("cancel"), this::onClose);
        if (ticket == 0) {
            c.button(rightEdge - 104, by, 105, 17, tr("stock"), () -> {
                onClose();
                minecraft.setScreen(parent);
            });
        } else {
            boolean enabled = !pending && !d.conflict && clock - quoted >= 8 && d.revision == bill.getInt("rev");
            String confirm = tr(restore ? "consent.restore" : trial ? pass ? "consent" : "insist" : "consent.start");
            c.button(rightEdge - 135, by, 136, 17, confirm, warning, trial && !pass ? BAD : ACTION, enabled ? () -> {
                if (bill.getInt("code") == d.work.code() && bill.getInt("ref") == d.reference.code()
                        && bill.getInt("mode") == d.mode.ordinal()) send(action, ticket);
            } : null);
        }
        c.g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double a, double b, int button) {
        if (c == null || pending || button > 1) return false;
        if (bill == null && started() && scope != null && scope.contains(a, b)) {
            dragging = true;
            d.seek(scope.at(a));
            return true;
        }
        if (c.click(a, b, button)) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double a, double b, int button, double dx, double dy) {
        if (!dragging || scope == null || bill != null) return false;
        d.seek(scope.at(a));
        return true;
    }

    @Override public boolean mouseReleased(double a, double b, int button) {
        dragging = false;
        return super.mouseReleased(a, b, button);
    }

    @Override public boolean mouseScrolled(double a, double b, double dx, double dy) {
        if (routes || !started() || bill != null || pending) return false;
        if (hasShiftDown()) d.probe = Math.floorMod(d.probe + (dy < 0 ? 1 : -1), d.subject.probes);
        else d.seek(d.step + (dy < 0 ? 1 : -1));
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        if (pending || bill != null) return false;
        if (key == GLFW.GLFW_KEY_T && !hasControlDown()) {
            toggleRoutes();
            return true;
        }
        if (key >= GLFW.GLFW_KEY_1 && key < GLFW.GLFW_KEY_1 + Subject.values().length) {
            routes = false;
            select(Subject.values()[key - GLFW.GLFW_KEY_1]);
            return true;
        }
        if (routes || !started()) return false;
        if (hasControlDown()) {
            switch (key) {
                case GLFW.GLFW_KEY_Z -> d.history(hasShiftDown());
                case GLFW.GLFW_KEY_Y -> d.history(true);
                case GLFW.GLFW_KEY_C -> copy();
                case GLFW.GLFW_KEY_V -> paste();
                case GLFW.GLFW_KEY_S -> { if (!d.conflict) send(SAVE, 0); }
                default -> { return false; }
            }
        } else {
            switch (key) {
                case GLFW.GLFW_KEY_HOME -> d.seek(0);
                case GLFW.GLFW_KEY_END -> d.seek(d.trace.length() - 1);
                case GLFW.GLFW_KEY_LEFT -> d.seek(d.step - 1);
                case GLFW.GLFW_KEY_RIGHT -> d.seek(d.step + 1);
                case GLFW.GLFW_KEY_SPACE -> d.play();
                case GLFW.GLFW_KEY_UP -> d.probe = Math.floorMod(d.probe - 1, d.subject.probes);
                case GLFW.GLFW_KEY_DOWN -> d.probe = (d.probe + 1) % d.subject.probes;
                case GLFW.GLFW_KEY_R -> d.edit(d.subject.original());
                case GLFW.GLFW_KEY_B -> d.cloneWork();
                case GLFW.GLFW_KEY_M -> {
                    var modes = d.subject.modes();
                    d.select(modes.get((modes.indexOf(d.mode) + 1) % modes.size()));
                }
                default -> { return super.keyPressed(key, scan, modifiers); }
            }
        }
        return true;
    }
}
