package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.api.control.DataLabeled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** 用命名牌给信息网络设备起名（PLC 按这个名字寻址）。 */
public final class DataLabels {
    private DataLabels() {}

    /** 手持改过名的命名牌右键：设标签。@return 是否处理了 */
    public static boolean nameTag(ItemStack stack, Level level, BlockPos pos, Player player) {
        if (!stack.is(Items.NAME_TAG) || !stack.has(DataComponents.CUSTOM_NAME)) return false;
        if (!(level.getBlockEntity(pos) instanceof DataLabeled d)) return false;
        if (!level.isClientSide) {
            d.setLabel(stack.getHoverName().getString());
            DataNetwork.changed();
            player.displayClientMessage(Component.translatable("mi.data.labeled", d.label()), true);
        }
        return true;
    }

    /** 字段名是否是「启停」。 */
    public static boolean isRun(String field) {
        return field.isEmpty() || field.equals("RUN") || field.equals("ON");
    }

    /** 物品过滤的数值 ID（0 = 未设过滤，其余同 {@code CALL("mi:item_id")}）。 */
    public static int filterId(ItemStack filter) {
        return filter.isEmpty() ? 0 : net.minecraft.core.registries.BuiltInRegistries.ITEM.getId(filter.getItem());
    }

    /** 按数值 ID 构造 1 个过滤物品（<= 0 或空气为清空）。 */
    public static ItemStack filterStack(double value) {
        int id = (int) Math.round(value);
        if (id <= 0) return ItemStack.EMPTY;
        net.minecraft.world.item.Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.byId(id);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    /** 配置只分享过滤条件的注册名，避免把样本的堆叠、背包内容或其他组件写进模板。 */
    public static void writeFilter(CompoundTag tag, ItemStack filter) {
        if (!filter.isEmpty()) tag.putString("filter_item", BuiltInRegistries.ITEM.getKey(filter.getItem()).toString());
    }

    public static ItemStack readFilter(CompoundTag tag) {
        var id = ResourceLocation.tryParse(tag.getString("filter_item"));
        var item = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }
}
