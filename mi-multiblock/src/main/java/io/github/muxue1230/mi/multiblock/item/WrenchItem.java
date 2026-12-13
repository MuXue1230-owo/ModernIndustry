package io.github.muxue1230.mi.multiblock.item;

import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.multiblock.block.ControllerBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 扳手：右击结构里任意一格成型 / 重新成型（模块化结构加段后需要用它重新成型，进度保留）；
 * 潜行右击未成型的控制器把它顺时针旋转 90°。
 *
 * <p>不潜行时的右键由平台层在方块交互之前处理（NeoForge 是 {@code MemberInteraction}），
 * 否则控制器方块会先吃掉这次右键；这里的 {@link #useOn} 只是潜行旋转和没有平台层处理时的兜底。
 */
public class WrenchItem extends Item {
    public WrenchItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        var level = ctx.getLevel();
        BlockState state = level.getBlockState(ctx.getClickedPos());
        if (!(state.getBlock() instanceof ControllerBlock)) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(ctx.getClickedPos()) instanceof ControllerBlockEntity be)) return InteractionResult.PASS;
        var player = ctx.getPlayer();
        if (player != null && player.isSecondaryUseActive()) {
            if (be.state() == StructureState.UNFORMED || be.state() == StructureState.INVALIDATED) {
                level.setBlock(ctx.getClickedPos(), state.setValue(HorizontalDirectionalBlock.FACING,
                        Rotation.CLOCKWISE_90.rotate(state.getValue(HorizontalDirectionalBlock.FACING))), 3);
            }
            return InteractionResult.CONSUME;
        }
        be.tryForm(player, true);
        return InteractionResult.CONSUME;
    }
}
