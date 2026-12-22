package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.core.gui.GuiDevices;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public abstract class ServiceBlock extends Block {
    protected ServiceBlock(Properties properties) { super(properties); }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.getBlockEntity(pos) instanceof ServiceEntity be) {
            be.service().place(stack);
            be.setChanged();
        }
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        var drops = super.getDrops(state, params);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof ServiceEntity be) {
            for (var drop : drops) if (drop.is(asItem())) be.service().drop(drop);
        }
        return drops;
    }

    @Override
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        var stack = super.getCloneItemStack(level, pos, state);
        if (level.getBlockEntity(pos) instanceof ServiceEntity be) be.service().drop(stack);
        return stack;
    }

    /** A refit consumes one spare. An installed part, including factory defaults, is never duplicated. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!ServiceProfile.enabled() || !(level.getBlockEntity(pos) instanceof ServiceEntity be)
                || !be.service().design().accepts(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level instanceof ServerLevel server && player.mayBuild()) {
            var unit = be.service();
            if (unit.canReplace(stack)) {
                unit.replace(stack, level.getGameTime());
                stack.consume(1, player);
                be.setChanged();
                if (this instanceof LineBlock) LineNetworks.get(server).invalidate(pos);
                player.displayClientMessage(Component.translatable("mi.service.installed", unit.label(), unit.grade()), true);
            } else player.displayClientMessage(Component.translatable("mi.service.same"), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (ServiceProfile.enabled() && level.getBlockEntity(pos) instanceof ServiceEntity) {
            if (level.isClientSide || GuiDevices.tryOpen(level, pos, player)) return InteractionResult.SUCCESS;
        }
        return super.useWithoutItem(state, level, pos, player, hit);
    }
}
