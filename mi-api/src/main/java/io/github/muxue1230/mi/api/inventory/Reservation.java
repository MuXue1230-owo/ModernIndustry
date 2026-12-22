package io.github.muxue1230.mi.api.inventory;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.ApiStatus;

import java.util.UUID;

/**
 * 库存预留：PLC 拆单时先占住物料，避免两张订单抢同一批货。预留是记账性质的，不移动物品；
 * 到期（expiresAt 游戏刻）自动释放。
 *
 * @param template 预留的物品种类（数量无意义，按 isSameItemSameComponents 比较）
 */
@ApiStatus.Experimental
public record Reservation(UUID id, ResourceKey<Level> dimension, BlockPos pos, ItemStack template, int count, long expiresAt) {
    public Reservation {
        pos = pos.immutable();
        template = template.copy();
    }

    /** 调用方可修改返回值，不会改变待提交的物品种类和组件。 */
    @Override public ItemStack template() { return template.copy(); }
}
