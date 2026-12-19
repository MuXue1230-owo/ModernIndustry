package io.github.muxue1230.mi.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.multiblock.blueprint.BlueprintClient;
import io.github.muxue1230.mi.multiblock.blueprint.BlueprintPayload;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * 建造投影的客户端显示：缺的格子画小号虚影方块和青色框，放错的格子画红框；
 * 准星对准放错或缺的格子时，动作栏写出应放什么、现在是什么（错误全息）。
 */
@EventBusSubscriber(modid = MiConstants.MOD_ID, value = Dist.CLIENT)
public final class BlueprintRenderer {
    private static final double MAX_DIST_SQ = 96 * 96;
    private static boolean handlerSet;

    private BlueprintRenderer() {}

    static void init() {
        if (handlerSet) return;
        handlerSet = true;
        MiPlatform.get().setClientHandler(BlueprintPayload.TYPE, BlueprintClient::accept);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        BlueprintPayload p = BlueprintClient.current();
        Minecraft mc = Minecraft.getInstance();
        if (p == null || mc.level == null || !holdingBlueprint(mc)) return;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        float pulse = 0.5f + 0.25f * (float) Math.sin((mc.level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(false)) * 0.2);
        for (BlueprintPayload.Ghost g : p.ghosts()) {
            if (g.pos().distToCenterSqr(cam) > MAX_DIST_SQ) continue;
            BlockState now = mc.level.getBlockState(g.pos());
            boolean wrong = !now.isAir();
            pose.pushPose();
            pose.translate(g.pos().getX() - cam.x, g.pos().getY() - cam.y, g.pos().getZ() - cam.z);
            if (!wrong && g.stateId() != 0) {
                BlockState ghost = Block.stateById(g.stateId());
                pose.pushPose();
                pose.translate(0.25, 0.25, 0.25);
                pose.scale(0.5f, 0.5f, 0.5f);
                mc.getBlockRenderer().renderSingleBlock(ghost, pose, buffers, 0xF000F0, OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
            VertexConsumer lines = buffers.getBuffer(RenderType.lines());
            AABB box = new AABB(0.02, 0.02, 0.02, 0.98, 0.98, 0.98);
            if (wrong) LevelRenderer.renderLineBox(pose, lines, box, 1f, 0.15f, 0.15f, 1f);
            else LevelRenderer.renderLineBox(pose, lines, box, 0.3f, 0.85f, 1f, pulse);
            pose.popPose();
        }
        buffers.endBatch();
    }

    @SubscribeEvent
    public static void hologram(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        BlueprintPayload p = BlueprintClient.current();
        if (p == null || mc.level == null || mc.player == null || !holdingBlueprint(mc) || mc.level.getGameTime() % 5 != 0) return;
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult bh) || hit.getType() != HitResult.Type.BLOCK) return;
        for (BlueprintPayload.Ghost g : p.ghosts()) {
            boolean target = g.pos().equals(bh.getBlockPos()) || g.pos().equals(bh.getBlockPos().relative(bh.getDirection()));
            if (!target) continue;
            Component expected = g.stateId() != 0 ? Block.stateById(g.stateId()).getBlock().getName() : Component.literal(g.expected());
            BlockState now = mc.level.getBlockState(g.pos());
            Component msg = now.isAir()
                    ? Component.translatable("mi.blueprint.missing", expected).withStyle(ChatFormatting.AQUA)
                    : Component.translatable("mi.blueprint.wrong", expected, now.getBlock().getName()).withStyle(ChatFormatting.RED);
            mc.player.displayClientMessage(msg, true);
            return;
        }
    }

    private static boolean holdingBlueprint(Minecraft mc) {
        if (mc.player == null) return false;
        var item = io.github.muxue1230.mi.multiblock.MiMultiblock.BLUEPRINT.get();
        var factory = io.github.muxue1230.mi.machines.MiItems.FACTORY_BLUEPRINT.get();
        return mc.player.isHolding(item) || mc.player.isHolding(factory);
    }
}
