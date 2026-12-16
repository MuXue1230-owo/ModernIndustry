package io.github.muxue1230.mi.multiblock.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * 多方块控制器。正面朝向玩家放置；放置时尝试一次成型，之后用扳手右击重新成型。
 * 控制器不注册方块实体 ticker：已成型结构由每维度的调度器统一 tick，未成型的控制器成本为零。
 */
public class ControllerBlock extends Block implements EntityBlock {
    private static final List<Supplier<? extends ControllerBlock>> ALL = new ArrayList<>();

    public ControllerBlock(Properties properties) {
        super(properties.pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK));
        registerDefaultState(stateDefinition.any()
                .setValue(HorizontalDirectionalBlock.FACING, net.minecraft.core.Direction.NORTH)
                .setValue(MiBlockStateProperties.FORMED, false)
                .setValue(MiBlockStateProperties.ACTIVE, false));
    }

    /** 登记一个控制器方块，使它能持有控制器方块实体。必须在方块实体类型注册之前调用。 */
    public static void track(Supplier<? extends ControllerBlock> block) {
        ALL.add(block);
    }

    private static volatile boolean sealed;

    /** 方块实体类型注册时取一次：之后再登记的控制器不会生效。 */
    public static List<Supplier<? extends ControllerBlock>> tracked() {
        sealed = true;
        return Collections.unmodifiableList(ALL);
    }

    /** 方块实体类型是否已经取过控制器列表。 */
    public static boolean sealed() {
        return sealed;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HorizontalDirectionalBlock.FACING, MiBlockStateProperties.FORMED, MiBlockStateProperties.ACTIVE);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(HorizontalDirectionalBlock.FACING, rotation.rotate(state.getValue(HorizontalDirectionalBlock.FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(HorizontalDirectionalBlock.FACING)));
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ControllerBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel && level.getBlockEntity(pos) instanceof ControllerBlockEntity be) {
            be.tryForm(placer instanceof Player p ? p : null, false);
        }
    }

    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                                                  net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty() || !(level.getBlockEntity(pos) instanceof ControllerBlockEntity be)) {
            return net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide) return net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        return be.useItem(player, stack) ? net.minecraft.world.ItemInteractionResult.SUCCESS
                : net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof ControllerBlockEntity be) {
            // 潜行右键或还没成型：聊天栏报状态（没成型时列出缺什么）；已成型时打开设施界面
            boolean formed = be.state() == io.github.muxue1230.mi.api.multiblock.StructureState.FORMED
                    || be.state() == io.github.muxue1230.mi.api.multiblock.StructureState.SUSPENDED;
            if (!player.isShiftKeyDown() && formed && ControllerBlockEntity.menuOpener != null && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                ControllerBlockEntity.menuOpener.accept(sp, be);
            } else {
                be.reportStatus(player);
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof ControllerBlockEntity be) {
            be.dismantle();
            if (!level.isClientSide) be.dropAttachment();
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
