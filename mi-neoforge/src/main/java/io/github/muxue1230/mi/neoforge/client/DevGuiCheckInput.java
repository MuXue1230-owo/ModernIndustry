package io.github.muxue1230.mi.neoforge.client;

import com.google.gson.JsonParser;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock;
import io.github.muxue1230.mi.machines.control.plc.MatrixInput;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcSocket;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.lwjgl.glfw.GLFW.*;

/** -Dmi.guiCheck=true only. A synthetic client and the real server codec use a dedicated
 * test world. The displayed panel is read-only. No OS input, cursor grab or screenshot. */
final class DevGuiCheckInput {
    private static final BlockPos BASE = new BlockPos(16, -58, 16);
    private static final BlockPos AT = BASE.north();
    private static MatrixControls pad;
    private static int stage, replies;
    private static volatile boolean confirmed;
    private static volatile String failure;

    private DevGuiCheckInput() {}

    /** Burn the exact listings players copy from the guide, including the cartridge header. */
    private static String tutorial(String language) {
        String path = "/assets/mi/patchouli_books/plc_advanced/zh_cn/entries/spi/keyboard.json";
        try (var stream = DevGuiCheckInput.class.getResourceAsStream(path)) {
            if (stream == null) throw new IllegalStateException("Missing " + path);
            var entry = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var value : entry.getAsJsonArray("pages")) {
                var page = value.getAsJsonObject();
                if (page.has("language") && page.get("language").getAsString().equals(language))
                    return page.get("source").getAsString();
            }
        } catch (IOException failure) {
            throw new IllegalStateException("Reading " + path, failure);
        }
        throw new IllegalStateException("Missing tutorial listing " + language);
    }

    static void tick(Minecraft mc, int tick) {
        if (failure != null || tick > 400) {
            throw new IllegalStateException("Input check at stage " + stage + " replies=" + replies + " " + failure);
        }
        if (tick == 20) {
            DevGuiCheck.server((world, player) -> {
                player.setGameMode(GameType.CREATIVE);
                world.setBlock(BASE, Blocks.AIR.defaultBlockState(), 3);
                world.setBlock(AT, Blocks.AIR.defaultBlockState(), 3);
                world.setBlock(BASE, MiControl.FACTORY_CONTROLLER.get().defaultBlockState(), 3);
                world.setBlock(AT, MiControl.DOT_MATRIX.get().defaultBlockState()
                        .setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH), 3);
                var hub = (PlcBlockEntity) world.getBlockEntity(BASE);
                hub.setItem(hub.mainRomSlot(), new ItemStack(MiItems.ROM_2.get()));
                hub.setItem(hub.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
                hub.setItem(hub.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
                hub.setItem(PlcSocket.X0.ordinal(), new ItemStack(MiItems.SPI_HID_CARD.get()));
                hub.accept(20000, 0);
                hub.setRunning(false);
                if (!hub.writeProgramToRom(tutorial("st"))) failure = "Program rejected " + hub.buildError();
                hub.setItem(hub.biosSlot(), new ItemStack(MiItems.ROM_2.get()));
                String error = hub.installBios(tutorial("c"));
                if (!error.isEmpty()) failure = "B driver rejected " + error;
                player.teleportTo(world, BASE.getX() + 0.5, BASE.getY() - 1, BASE.getZ() - 3, 0, 0);
            });
        }
        if (tick < 32) return;
        if (stage == 0) {
            if (!(mc.level.getBlockEntity(AT) instanceof DotMatrixBlock.Panel panel)
                    || !panel.hasInput() || !panel.frame().connected()) return;
            mc.setScreen(new MatrixScreen(panel));
            pad = new MatrixControls(AT, MiPlatform.get()::sendToServer);
            MiPlatform.get().setClientHandler(MatrixInput.Reply.TYPE, r -> {
                if (r.state() != MatrixInput.GRANTED) failure = "Lease refused " + r.state();
                replies++;
                pad.reply(r);
            });
            stage = 1;
            pad.request();
        } else if (stage == 1 && pad.active()) {
            pad.move(621, 303);
            pad.toggleWin();
            pad.key(GLFW_KEY_A, GLFW_PRESS, 0);
            pad.key(GLFW_KEY_A, GLFW_RELEASE, 0);
            pad.toggleWin();
            pad.button(0, true);
            pad.button(0, false);
            pad.wheel(0, -1);
            stage = 2;
            pad.tick(true);
        } else if (stage == 2 && replies == 2) {
            stage = 3;
            DevGuiCheck.server((level, player) -> {
                var hub = (PlcBlockEntity) level.getBlockEntity(BASE);
                for (int word : new int[]{0x6000, 0x1157, 0x1042, 0x2042, 0x2157, 0x3001, 0x3000, 0x4fff, 0}) {
                    if (!hub.step(level) || !hub.step(level)
                            || hub.variables().getOrDefault("v.RX", -1d).intValue() != word) {
                        failure = "SPI receipt mismatch " + word;
                        return;
                    }
                }
                if (hub.variables().getOrDefault("seen", 0d) != 1) failure = "Tutorial flag not set";
                confirmed = true;
            });
        } else if (stage == 3 && confirmed) {
            pad.key(GLFW_KEY_Z, GLFW_PRESS, GLFW_MOD_CONTROL | GLFW_MOD_ALT);
            if (pad.active()) throw new AssertionError("Reserved release");
            stage = 4;
            pad.request();
        } else if (stage == 4 && replies == 3 && pad.active()) {
            pad.tick(false);
            if (pad.active()) throw new AssertionError("Focus release");
            stage = 5;
            pad.request();
        } else if (stage == 5 && replies == 4 && pad.active()) {
            pad.release();
            stage = 6;
            if (!(mc.screen instanceof MatrixScreen)) throw new AssertionError("Panel closed");
            com.mojang.logging.LogUtils.getLogger().info("[mi-matrix-input] PASS client=4 replies, SPI=9 receipts, BIOS remapped A to B, chord and focus released");
            mc.stop();
        }
    }
}
