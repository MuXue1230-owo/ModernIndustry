package io.github.muxue1230.mi.machines.control;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Straight copper/fibre runs and two-ended NICs. Only a switch can turn or branch a fast run. */
public final class NetworkLinkBlock extends RotatedPillarBlock {
    public enum Part { PORT, SWITCH, TRUNK }
    private final Part part;
    private final int rate;
    private static final VoxelShape X = box(0, 5, 5, 16, 11, 11);
    private static final VoxelShape Y = box(5, 0, 5, 11, 16, 11);
    private static final VoxelShape Z = box(5, 5, 0, 11, 11, 16);

    public NetworkLinkBlock(Properties properties, Part part, int rate) {
        super(properties);
        this.part = part;
        this.rate = rate;
    }

    public boolean port() { return part == Part.PORT; }
    public int rate() { return rate; }

    static boolean connects(BlockState state, Direction face) {
        return !(state.getBlock() instanceof NetworkLinkBlock link)
                || link.part == Part.SWITCH || state.getValue(AXIS) == face.getAxis();
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (part != Part.TRUNK) return super.getShape(state, level, pos, ctx);
        return switch (state.getValue(AXIS)) { case X -> X; case Y -> Y; case Z -> Z; };
    }

    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        if (old != state) DataNetwork.changed();
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (next != state) DataNetwork.changed();
        super.onRemove(state, level, pos, next, moving);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                                        BlockHitResult hit) {
        if (!level.isClientSide) player.displayClientMessage(Component.translatable("mi.network.link", getName(), rate), true);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
