package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel;
import io.github.muxue1230.mi.machines.control.plc.MatrixInput;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static io.github.muxue1230.mi.plc.bios.BiosDisplay.HEIGHT;
import static io.github.muxue1230.mi.plc.bios.BiosDisplay.WIDTH;
import static org.lwjgl.glfw.GLFW.*;

/** Local magnifier and opt-in console. Never project this player's cursor or controls onto the block. */
public final class MatrixScreen extends Screen {
    private static final int TRAY = 36;
    private final Panel panel;
    private final MatrixControls controls;
    private int previousMode;
    private double pointerX, pointerY, rawX, rawY;
    private boolean tracking;

    MatrixScreen(Panel panel) {
        super(Component.translatable("block.mi.dot_matrix_display"));
        this.panel = panel;
        controls = new MatrixControls(panel.getBlockPos(), request -> {
            if (minecraft.getConnection() != null) MiPlatform.get().sendToServer(request);
        });
    }

    @Override public boolean isPauseScreen() { return false; }

    private boolean valid() {
        return minecraft.screen == this && minecraft.player != null && minecraft.player.isAlive()
                && !panel.isRemoved() && panel.getLevel() == minecraft.level
                && panel.getBlockPos().closerToCenterThan(minecraft.player.position(), 8) && panel.frame().connected();
    }

    private boolean focused() {
        return valid() && panel.hasInput() && minecraft.isWindowActive() && minecraft.getOverlay() == null;
    }

    @Override public void tick() {
        if (!valid()) {
            onClose();
            return;
        }
        controls.tick(focused());
        syncCursor();
    }

    void reply(MatrixInput.Reply reply) {
        if (focused()) controls.reply(reply);
        else controls.release();
        syncCursor();
    }

    public void releaseInput() {
        try {
            controls.release();
        } finally {
            syncCursor();
        }
    }

    @Override public void removed() {
        releaseInput();
        super.removed();
    }

    /** Only applies while a matching, locally requested session owns this exact screen. */
    private void syncCursor() {
        long window = minecraft.getWindow().getWindow();
        if (controls.active() && previousMode == 0) {
            previousMode = glfwGetInputMode(window, GLFW_CURSOR);
            pointerX = width * 0.5;
            pointerY = (height - TRAY) * 0.5;
            tracking = false;
            glfwSetInputMode(window, GLFW_CURSOR, GLFW_CURSOR_DISABLED);
        } else if (!controls.active() && previousMode != 0) {
            glfwSetInputMode(window, GLFW_CURSOR, previousMode);
            previousMode = 0;
            tracking = false;
        }
    }

    /** Called before Minecraft handles screenshot, fullscreen and debug bindings. */
    public boolean routeKey(int key, int action, int modifiers) {
        if (!controls.active() && !controls.waiting()) return false;
        if (!focused()) {
            releaseInput();
            return false;
        }
        try {
            return controls.key(key, action, modifiers);
        } finally {
            syncCursor();
        }
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        return routeKey(key, GLFW_PRESS, mods) || super.keyPressed(key, scan, mods);
    }

    @Override public boolean keyReleased(int key, int scan, int mods) {
        return routeKey(key, GLFW_RELEASE, mods) || super.keyReleased(key, scan, mods);
    }

    @Override public boolean charTyped(char code, int mods) {
        return controls.active() || super.charTyped(code, mods);
    }

    private record View(double left, double top, double scale) {}

    private View view() {
        var window = minecraft.getWindow();
        double gui = window.getGuiScale();
        int available = window.getHeight() - (panel.hasInput() ? (int) Math.ceil(TRAY * gui) : 0);
        double fit = Math.min((double) window.getWidth() / WIDTH, (double) Math.max(1, available) / HEIGHT);
        double scale = fit >= 1 ? Math.floor(fit) : fit;
        return new View(Math.floor((window.getWidth() - WIDTH * scale) / 2) / gui,
                Math.floor((available - HEIGHT * scale) / 2) / gui, scale / gui);
    }

    @Override public void mouseMoved(double x, double y) {
        if (!controls.active() || !focused()) return;
        if (tracking) {
            pointerX = Math.clamp(pointerX + x - rawX, 0, width - 1);
            pointerY = Math.clamp(pointerY + y - rawY, 0, height - 1);
        }
        rawX = x;
        rawY = y;
        tracking = true;
        var v = view();
        if (pointerY < height - TRAY) controls.move(
                Math.clamp((int) ((pointerX - v.left) / v.scale), 0, WIDTH - 1),
                Math.clamp((int) ((pointerY - v.top) / v.scale), 0, HEIGHT - 1));
    }

    private enum Tool {
        CONNECT("connect", 90), WIN("virtual_win", 40), TAB("virtual_tab", 56),
        DELETE("virtual_del", 86), RELEASE("release", 56);

        final Component text;
        final int width;

        Tool(String key, int width) {
            text = Component.translatable("mi.matrix." + key);
            this.width = width;
        }
    }

    private static final Tool[] UNLOCKED = {Tool.CONNECT};
    private static final Tool[] LOCKED = {Tool.WIN, Tool.TAB, Tool.DELETE, Tool.RELEASE};

    private Tool[] tools() { return controls.active() ? LOCKED : UNLOCKED; }

    private int toolbarLeft() {
        int span = -4;
        for (var tool : tools()) span += tool.width + 4;
        return (width - span) / 2;
    }

    private void clickTool(Tool tool) {
        switch (tool) {
            case CONNECT -> controls.request();
            case WIN -> controls.toggleWin();
            case TAB -> controls.chord(GLFW_KEY_LEFT_ALT, GLFW_KEY_TAB);
            case DELETE -> controls.chord(GLFW_KEY_LEFT_CONTROL, GLFW_KEY_LEFT_ALT, GLFW_KEY_DELETE);
            case RELEASE -> releaseInput();
        }
        syncCursor();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (!focused()) return false;
        if (controls.active()) {
            mouseMoved(x, y);
            x = pointerX;
            y = pointerY;
        }
        if (y >= height - TRAY) {
            if (button == 0 && y >= height - 20 && y < height - 3 && !controls.waiting()) {
                int left = toolbarLeft();
                for (var tool : tools()) {
                    if (x >= left && x < left + tool.width) {
                        clickTool(tool);
                        break;
                    }
                    left += tool.width + 4;
                }
            }
            return true;
        }
        if (!controls.active()) return false;
        controls.button(button, true);
        syncCursor();
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (!controls.active()) return false;
        if (!focused()) releaseInput();
        else controls.button(button, false);
        syncCursor();
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (!controls.active()) return false;
        if (!focused()) releaseInput();
        else controls.wheel(dx, dy);
        syncCursor();
        return true;
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xe0080b0b);
        if (!panel.frame().connected()) return;
        var v = view();
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(v.left, v.top, 0);
        pose.scale((float) v.scale, (float) v.scale, 1);
        graphics.fill(-3, -3, WIDTH + 3, HEIGHT + 3, 0xff394344);
        graphics.blit(MatrixTexture.get(panel), 0, 0, 0, 0, 0, WIDTH, HEIGHT, WIDTH, HEIGHT);
        pose.popPose();
        if (panel.hasInput()) {
            toolbar(graphics, mouseX, mouseY);
            return;
        }
        var hint = Component.translatable(panel.frame().direct() ? "mi.matrix.direct" : "mi.matrix.help");
        if (v.top > 14 && font.width(hint) < width - 6)
            graphics.drawCenteredString(font, hint, width / 2, height - 12, 0xc8d1cd);
    }

    private void toolbar(GuiGraphics g, int mouseX, int mouseY) {
        boolean active = controls.active();
        int x = active ? (int) pointerX : mouseX;
        int y = active ? (int) pointerY : mouseY;
        g.fill(0, height - TRAY, width, height, 0xff111918);
        var status = Component.translatable(controls.hint());
        float fit = Math.min(1, (width - 8f) / Math.max(1, font.width(status)));
        var pose = g.pose();
        pose.pushPose();
        pose.translate(width * .5, height - 32, 0);
        pose.scale(fit, fit, 1);
        g.drawCenteredString(font, status, 0, 0, active ? 0xb4f492 : 0xffdf99);
        pose.popPose();
        int left = toolbarLeft();
        for (var tool : tools()) {
            boolean hover = x >= left && x < left + tool.width && y >= height - 20 && y < height - 3;
            boolean latched = tool == Tool.WIN && controls.win();
            g.fill(left, height - 20, left + tool.width, height - 3, latched ? 0xff589f41
                    : hover && !controls.waiting() ? 0xff466a63 : 0xff2d413e);
            g.drawCenteredString(font, tool.text, left + tool.width / 2, height - 16,
                    controls.waiting() ? 0x899593 : 0xffffff);
            left += tool.width + 4;
        }
        if (active) {
            g.fill(x - 3, y - 1, x + 4, y + 2, 0xff101518);
            g.fill(x - 1, y - 3, x + 2, y + 4, 0xff101518);
            g.fill(x - 3, y, x + 4, y + 1, 0xffffffff);
            g.fill(x, y - 3, x + 1, y + 4, 0xffffffff);
        }
    }
}
