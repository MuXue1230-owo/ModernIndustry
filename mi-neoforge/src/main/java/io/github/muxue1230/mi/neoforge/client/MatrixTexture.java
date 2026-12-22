package io.github.muxue1230.mi.neoforge.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import io.github.muxue1230.mi.machines.control.plc.DisplayFrame;
import io.github.muxue1230.mi.machines.control.plc.MatrixInput;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.opengl.GL30;

import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.Map;

import static io.github.muxue1230.mi.plc.bios.BiosDisplay.HEIGHT;
import static io.github.muxue1230.mi.plc.bios.BiosDisplay.WIDTH;

/** The monitor only converts a latched bit to a phosphor colour. Both views use the same upload. */
final class MatrixTexture {
    private static final Map<Panel, MatrixTexture> LIVE = new IdentityHashMap<>();
    private static final BitSet SLOTS = new BitSet();
    private static long clock;

    private final int index = SLOTS.nextClearBit(0);
    private final ResourceLocation id = ResourceLocation.fromNamespaceAndPath("mi", "dynamic/matrix/" + index);
    // Keep individual dots crisp when enlarged. Average the same frame into mip levels on
    // the GPU for distant and oblique block faces, where nearest sampling drops entire strokes.
    private final DynamicTexture texture = new DynamicTexture(WIDTH, HEIGHT, false) {
        @Override public void setFilter(boolean blur, boolean mipmap) {
            super.setFilter(true, true);
            GlStateManager._texParameter(GL30.GL_TEXTURE_2D, GL30.GL_TEXTURE_MAG_FILTER, GL30.GL_NEAREST);
        }

        @Override public void upload() {
            super.upload();
            GL30.glGenerateMipmap(GL30.GL_TEXTURE_2D);
            setFilter(false, true);
        }
    };
    private DisplayFrame previous;
    private long seen;

    private MatrixTexture() {
        SLOTS.set(index);
        TextureUtil.prepareImage(texture.getId(), 3, WIDTH, HEIGHT);
        Minecraft.getInstance().getTextureManager().register(id, texture);
    }

    static void init() {
        DotMatrixBlock.open = panel -> Minecraft.getInstance().setScreen(new MatrixScreen(panel));
        MiPlatform.get().setClientHandler(MatrixInput.Reply.TYPE, reply -> {
            if (Minecraft.getInstance().screen instanceof MatrixScreen screen) screen.reply(reply);
        });
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> clean());
    }

    private static void clean() {
        var minecraft = Minecraft.getInstance();
        clock++;
        LIVE.entrySet().removeIf(entry -> {
            Panel panel = entry.getKey();
            var display = entry.getValue();
            if (!panel.isRemoved() && panel.getLevel() == minecraft.level && panel.frame().connected()
                    && clock - display.seen < 40) return false;
            minecraft.getTextureManager().release(display.id);
            SLOTS.clear(display.index);
            return true;
        });
    }

    static ResourceLocation get(Panel panel) {
        var slot = LIVE.computeIfAbsent(panel, key -> new MatrixTexture());
        slot.seen = clock;
        var frame = panel.frame();
        if (frame != slot.previous) {
            var image = slot.texture.getPixels();
            if (image != null) {
                for (int y = 0; y < HEIGHT; y++) {
                    for (int x = 0; x < WIDTH; x++) {
                        boolean on = frame.lit(x, y);
                        if (slot.previous == null || on != slot.previous.lit(x, y)) {
                            image.setPixelRGBA(x, y, on ? 0xffa2ff87 : 0xff10190b);
                        }
                    }
                }
                slot.texture.upload();
                slot.previous = frame;
            }
        }
        return slot.id;
    }
}
