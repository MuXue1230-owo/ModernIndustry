package io.github.muxue1230.mi.machines.power;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * 飞轮储能：在储能方块的基础上多一个水平轴向（放置时轮轴朝向玩家视线的左右方向，轮盘正对玩家），
 * 底座上一只重型铸铁飞轮，储能越多转得越快（看着的转速 = 放电转速 / 40）。
 */
public class FlywheelBlock extends EnergyStorageBlock {
    public FlywheelBlock(Properties properties, Spec spec) {
        super(properties, spec);
        registerDefaultState(stateDefinition.any()
                .setValue(BlockStateProperties.POWERED, false)
                .setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.X));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(BlockStateProperties.HORIZONTAL_AXIS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        // 轮盘正对玩家：轮轴和视线垂直
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_AXIS,
                ctx.getHorizontalDirection().getClockWise().getAxis());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        if (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90) {
            Direction.Axis a = state.getValue(BlockStateProperties.HORIZONTAL_AXIS);
            return state.setValue(BlockStateProperties.HORIZONTAL_AXIS, a == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
        }
        return state;
    }
}
