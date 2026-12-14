package io.github.muxue1230.mi.neoforge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.power.ShaftBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.client.model.data.ModelData;

/** 传动轴轴身：绕自身轴线整根转动，转速来自方块实体（网络转速）；卡箍是静止的方块模型。 */
public class ShaftRenderer implements BlockEntityRenderer<ShaftBlock.ShaftBlockEntity> {
    public static final ModelResourceLocation ROD = ModelResourceLocation.standalone(MiConstants.id("block/shaft_rod"));

    @Override
    public void render(ShaftBlock.ShaftBlockEntity be, float partial, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (be.getLevel() == null) return;
        Direction.Axis axis = be.getBlockState().getValue(BlockStateProperties.AXIS);
        // 渲染细节「最简」时轴身不转
        float angle = io.github.muxue1230.mi.core.config.MiClientConfig.animations() ? be.angleAt(be.getLevel().getGameTime(), partial) : 0;
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        switch (axis) {
            case X -> pose.mulPose(Axis.ZP.rotationDegrees(-90));
            case Z -> pose.mulPose(Axis.XP.rotationDegrees(90));
            default -> { }
        }
        pose.mulPose(Axis.YP.rotationDegrees(angle));
        pose.translate(-0.5, -0.5, -0.5);
        BakedModel model = Minecraft.getInstance().getModelManager().getModel(ROD);
        Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(RenderType.solid()),
                be.getBlockState(), model, 1, 1, 1, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.solid());
        pose.popPose();
    }
}
