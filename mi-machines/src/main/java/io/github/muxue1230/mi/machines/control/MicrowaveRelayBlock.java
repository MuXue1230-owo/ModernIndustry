package io.github.muxue1230.mi.machines.control;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * 微波中继（规格 4.4 末影珍珠 = 高稳频率基准）：数据网络的无线一段。天线朝向放置时玩家看的方向，
 * 沿朝向 {@link #RANGE} 格内遇到的第一个朝向相反的微波中继就是对端，两端各自贴着的数据线缆连成一个数据网络。
 * 现实的微波中继要视距：中间任何一格不透光的方块（{@code canOcclude}）都会挡住，对端或中途所在区块没加载也连不上。
 * 不做量子纠缠通信（现实中纠缠不能传信息）。
 */
public class MicrowaveRelayBlock extends Block {
    public static final int RANGE = 256;
    private final int rate;

    public MicrowaveRelayBlock(Properties properties) {
        this(properties, DataNetwork.BASE);
    }

    public MicrowaveRelayBlock(Properties properties, int rate) {
        super(properties);
        this.rate = rate;
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.FACING, Direction.NORTH));
    }

    public int rate() { return rate; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(BlockStateProperties.FACING, ctx.getNearestLookingDirection());
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(state.getBlock()) || old.getValue(BlockStateProperties.FACING) != state.getValue(BlockStateProperties.FACING)) DataNetwork.changed();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!newState.is(state.getBlock())) DataNetwork.changed();
        super.onRemove(state, level, pos, newState, moving);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level instanceof ServerLevel sl) {
            BlockPos peer = peer(sl, pos, state);
            player.displayClientMessage(peer == null ? Component.translatable("mi.microwave.no_link", RANGE)
                    : Component.translatable("mi.microwave.linked", peer.getX(), peer.getY(), peer.getZ(), (int) Math.round(Math.sqrt(peer.distSqr(pos))))
                    .append(Component.translatable("mi.network.rate", Math.min(rate,
                            ((MicrowaveRelayBlock) sl.getBlockState(peer).getBlock()).rate()))), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 对端微波中继的位置；超出距离、被挡住或区块没加载时为 null。 */
    public static @Nullable BlockPos peer(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof MicrowaveRelayBlock)) return null;
        Direction f = state.getValue(BlockStateProperties.FACING);
        BlockPos.MutableBlockPos m = pos.mutable();
        for (int i = 1; i <= RANGE; i++) {
            m.move(f);
            if (!level.isLoaded(m)) return null;
            BlockState s = level.getBlockState(m);
            if (s.getBlock() instanceof MicrowaveRelayBlock) {
                return s.getValue(BlockStateProperties.FACING) == f.getOpposite() ? m.immutable() : null;
            }
            if (s.canOcclude()) return null;
        }
        return null;
    }
}
