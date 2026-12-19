package io.github.muxue1230.mi.api.multiblock;

import io.github.muxue1230.mi.api.machine.DataPointProvider;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/**
 * 设施业务逻辑（工艺、能源）。框架负责成型、索引、失效、区块与调度，逻辑只关心「成型后每次 tick 做什么」。
 * 大多数「按配方加工」的设施不需要自己实现，结构 JSON 里写 {@code "logic": "mi:process_machine"} 即可。
 */
public interface StructureLogic extends DataPointProvider {
    /** 成型（或从 SUSPENDED / INVALIDATED 恢复）。业务状态在恢复时保持不变。 */
    default void onFormed(StructureContext ctx) {}

    /**
     * @param dt 距上次调用经过的 tick 数（按 {@link #tickInterval()} 分桶，超预算顺延时会更大），用于保证产量不丢
     */
    void tick(StructureContext ctx, int dt);

    /**
     * 设施处于停机（OFF）或故障（FAULT）状态时的低频维护/物理衰减钩子：
     * 用于自然冷却、转子惰转降速以及换件倒计时推进。
     * @since 0.7.0
     */
    @org.jetbrains.annotations.ApiStatus.Experimental
    default void tickWhenStopped(StructureContext ctx, int dt) {}

    default void onSuspended(StructureContext ctx, SuspendReason reason) {}

    /** 控制器被破坏：把内部库存交给 drops。 */
    default void onDismantled(StructureContext ctx, DropSink drops) {}

    /** 建议的 tick 间隔：1 / 2 / 4 / 10 / 20。 */
    /**
     * 玩家手持物品右键已成型结构的控制器，例如热替换磨损部件。逻辑自己扣除物品（创造模式除外）。
     * @return true 表示用掉了这次交互
     */
    default boolean useItem(StructureContext ctx, net.minecraft.world.item.ItemStack stack, net.minecraft.world.entity.player.Player player) {
        return false;
    }

    default int tickInterval() {
        return 1;
    }

    default void save(CompoundTag tag, HolderLookup.Provider registries) {}

    default void load(CompoundTag tag, HolderLookup.Provider registries) {}

    /** 仅导出可分享的纯配置项（不含物品、流体、磨损、进度或能量，供蓝图与原理图复用）。 */
    @org.jetbrains.annotations.ApiStatus.Experimental
    default void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {}

    /** 仅导入可分享的纯配置项（不含运行态）。 */
    @org.jetbrains.annotations.ApiStatus.Experimental
    default void readConfig(CompoundTag tag, HolderLookup.Provider registries) {}

    @Override
    default void writeDataPoints(DataPointSink sink) {}
}
