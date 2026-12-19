package io.github.muxue1230.mi.machines.blueprint;

import io.github.muxue1230.mi.machines.control.ConfigCopierItem;
import io.github.muxue1230.mi.multiblock.blueprint.BlueprintPayload;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

public final class FactoryBlueprintItem extends Item {
    private static final String CORNER = "mi_survey_corner";

    public FactoryBlueprintItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (ctx.getPlayer() == null) return InteractionResult.PASS;
        var pos = ctx.getClickedPos();
        var world = ctx.getLevel();
        boolean builder = world.getBlockEntity(pos) instanceof FactoryBuilderBlock.Builder;
        if (!builder && !ctx.getPlayer().isShiftKeyDown()) return InteractionResult.PASS;
        if (!(ctx.getPlayer() instanceof ServerPlayer player)) return InteractionResult.SUCCESS;
        if (!FactoryPlan.accessible(player.serverLevel(), player, pos)) return InteractionResult.FAIL;
        var stack = ctx.getItemInHand();
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        try {
            if (world.getBlockEntity(pos) instanceof FactoryBuilderBlock.Builder station) {
                if (!data.contains(FactoryPlan.KEY)) throw new FactoryPlan.Invalid("empty", null);
                var plan = FactoryPlan.load(data.getCompound(FactoryPlan.KEY));
                if (!station.loadPlan(player, plan, ConfigCopierItem.prefix(stack))) return InteractionResult.FAIL;
                player.displayClientMessage(Component.translatable("mi.factory.loaded", plan.cells().size()), true);
            } else if (!data.contains(CORNER)) {
                CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> {
                    var marker = new CompoundTag();
                    marker.putString("dim", world.dimension().location().toString());
                    marker.putLong("pos", pos.asLong());
                    t.put(CORNER, marker);
                });
                player.displayClientMessage(Component.translatable("mi.factory.first", pos.toShortString()), true);
            } else {
                var marker = data.getCompound(CORNER);
                if (!world.dimension().location().toString().equals(marker.getString("dim")))
                    throw new FactoryPlan.Invalid("dimension", null);
                var plan = FactoryPlan.survey(player.serverLevel(), player, BlockPos.of(marker.getLong("pos")), pos);
                var saved = plan.save();
                CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> {
                    t.remove(CORNER);
                    t.put(FactoryPlan.KEY, saved);
                });
                player.displayClientMessage(description(plan), true);
                MiPlatform.get().sendToPlayer(player, BlueprintPayload.clear());
            }
            return InteractionResult.CONSUME;
        } catch (FactoryPlan.Invalid rejected) {
            var error = Component.translatable("mi.factory." + rejected.reason);
            if (rejected.pos != null) error.append(" (" + rejected.pos.toShortString() + ")");
            player.displayClientMessage(error.withStyle(ChatFormatting.RED), true);
            return InteractionResult.FAIL;
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer sp) {
            if (player.isShiftKeyDown()) CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> t.remove(CORNER));
            MiPlatform.get().sendToPlayer(sp, BlueprintPayload.clear());
            player.displayClientMessage(Component.translatable("mi.factory.hidden"), true);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    static Component description(FactoryPlan plan) {
        return Component.translatable("mi.factory.summary", plan.width(), plan.height(), plan.depth(), plan.cells().size());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (data.contains(CORNER)) lines.add(Component.translatable("mi.factory.first",
                BlockPos.of(data.getCompound(CORNER).getLong("pos")).toShortString()).withStyle(ChatFormatting.YELLOW));
        if (data.contains(FactoryPlan.KEY)) {
            var t = data.getCompound(FactoryPlan.KEY);
            lines.add(Component.translatable("mi.factory.summary", t.getInt("width"), t.getInt("height"), t.getInt("depth"),
                    t.getList("cells", net.minecraft.nbt.Tag.TAG_COMPOUND).size()).withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("mi.factory.apply").withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.translatable("mi.factory.survey").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("mi.factory.hide").withStyle(ChatFormatting.GRAY));
    }
}
