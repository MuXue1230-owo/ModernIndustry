package io.github.muxue1230.mi.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** 14 x 7.875 model units. The north-facing glass is 0.25 units behind the block face. */
final class MatrixRenderer implements BlockEntityRenderer<Panel> {
    @Override public void render(Panel panel, float partialTick, PoseStack stack, MultiBufferSource buffers,
                                 int light, int overlay) {
        if (!panel.frame().connected()) return;
        var facing = panel.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        // The text pipeline samples full-bright RGB without the directional entity lighting.
        // Posed geometry and normal depth testing still keep the display behind obstructions.
        var vertices = buffers.getBuffer(RenderType.text(MatrixTexture.get(panel)));
        stack.pushPose();
        stack.translate(.5, 9 / 16.0, .5);
        stack.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
        var pose = stack.last();
        vertex(vertices, pose, 0, 0);
        vertex(vertices, pose, 0, 1);
        vertex(vertices, pose, 1, 1);
        vertex(vertices, pose, 1, 0);
        stack.popPose();
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, float u, float v) {
        buffer.addVertex(pose, (.5f - u) * .875f, (.5f - v) * .4921875f, -.486f)
                .setColor(-1).setUv(u, v).setLight(LightTexture.FULL_BRIGHT);
    }
}
