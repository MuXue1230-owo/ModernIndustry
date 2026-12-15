package io.github.muxue1230.mi.machines.module;

import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.anim.Spin;
import io.github.muxue1230.mi.machines.anim.Spinning;
import io.github.muxue1230.mi.multiblock.block.AxisAlignedMember;
import io.github.muxue1230.mi.multiblock.block.CasingBlock;
import io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

/**
 * 汽轮机 / 燃气轮机的转子级：方块模型是固定在机壳上的一圈静叶，转轴和动叶是单独的部件模型，
 * 机组运行时（方块状态 active）由客户端渲染器绕转轴转。转轴沿机组纵向，成型时由框架对齐（{@link AxisAlignedMember}）。
 * 方块实体只在客户端记相位，不存数据、不 tick。
 */
public class TurbineRotorBlock extends CasingBlock implements EntityBlock, AxisAlignedMember {
    private final float rpm;

    public TurbineRotorBlock(Properties properties, float rpm) {
        super(properties);
        this.rpm = rpm;
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.Z));
    }

    /** 机组运行时动叶的转速（动画用）。 */
    public float rpm() {
        return rpm;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(BlockStateProperties.HORIZONTAL_AXIS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        // 转轴顺着玩家视线（和机组纵向一致）
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_AXIS, ctx.getHorizontalDirection().getAxis());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        if (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90) {
            Direction.Axis a = state.getValue(BlockStateProperties.HORIZONTAL_AXIS);
            return state.setValue(BlockStateProperties.HORIZONTAL_AXIS, a == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
        }
        return state;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RotorBlockEntity(pos, state);
    }

    public static class RotorBlockEntity extends BlockEntity implements Spinning {
        private final Spin spin = new Spin();

        public RotorBlockEntity(BlockPos pos, BlockState state) {
            super(MiBlocks.TURBINE_ROTOR_ENTITY.get(), pos, state);
        }

        @Override
        public Spin spin() {
            return spin;
        }

        @Override
        public float animRpm() {
            BlockState s = getBlockState();
            return s.getBlock() instanceof TurbineRotorBlock b && s.getValue(MiBlockStateProperties.ACTIVE) ? b.rpm() : 0;
        }
    }
}
