package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static io.github.muxue1230.mi.plc.bios.BiosDisplay.HEIGHT;
import static io.github.muxue1230.mi.plc.bios.BiosDisplay.WIDTH;

/** A magnifier for the physical framebuffer. Leave the world ticking while the operator watches. */
final class MatrixScreen extends Screen {
    private final Panel panel;

    MatrixScreen(Panel panel) {
        super(Component.translatable("block.mi.dot_matrix_display"));
        this.panel = panel;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (panel.isRemoved() || panel.getLevel() != minecraft.level || minecraft.player == null
                || !panel.getBlockPos().closerToCenterThan(minecraft.player.position(), 8)
                || !panel.frame().connected()) onClose();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xe0080b0b);
        if (!panel.frame().connected()) return;
        var window = minecraft.getWindow();
        double gui = window.getGuiScale();
        double fit = Math.min((double) window.getWidth() / WIDTH, (double) window.getHeight() / HEIGHT);
        double scale = fit >= 1 ? Math.floor(fit) : fit;
        int left = (int) ((window.getWidth() - WIDTH * scale) / 2);
        int top = (int) ((window.getHeight() - HEIGHT * scale) / 2);
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(left / gui, top / gui, 0);
        pose.scale((float) (scale / gui), (float) (scale / gui), 1);
        graphics.fill(-3, -3, WIDTH + 3, HEIGHT + 3, 0xff394344);
        graphics.blit(MatrixTexture.get(panel), 0, 0, 0, 0, 0, WIDTH, HEIGHT, WIDTH, HEIGHT);
        pose.popPose();
        var hint = Component.translatable("mi.matrix.help");
        if (top / gui > 14 && font.width(hint) < width - 6) {
            graphics.drawCenteredString(font, hint, width / 2, height - 12, 0xc8d1cd);
        }
    }
}
