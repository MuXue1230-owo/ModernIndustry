package io.github.muxue1230.mi.api.inventory;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 统一库存读取（主规格 5.1：PLC 经它读原版容器、其他模组与 MI: Storage 的库存）。
 * 只在服务端主线程调用。由 {@code MiApi.inventory()} 取得。
 */
@ApiStatus.Experimental
public interface InventoryApi {
    /**
     * 注册库存来源。priority 大的先问；Core 内置的「平台物品能力」来源优先级为 0，
     * MI: Storage 的库位库应注册更高的优先级，这样它的整库视图优先于单个方块的物品能力。
     */
    void registerProvider(int priority, InventoryProvider provider);

    /** 取得 pos 处库存的快照；没有库存时返回 {@link InventoryView#EMPTY}。 */
    InventoryView view(ServerLevel level, BlockPos pos, @Nullable Direction side);

    /**
     * 预留 count 个与 template 同种的物品，ttlTicks 后自动释放。
     * 可预留量 = 快照里的数量 − 尚未到期的预留；不够时返回 empty。
     */
    Optional<Reservation> reserve(ServerLevel level, BlockPos pos, ItemStack template, int count, int ttlTicks);

    /**
     * 两阶段事务的第二阶段：按预留取出物品（第一阶段是 {@link #reserve}，放弃用 {@link #release}）。
     * 全有或全无：先按快照核对「库存 − 比它早的同种预留 ≥ 本预留数量」（先到先得，外部取走造成的短缺由后到的预留承担），再逐个取出；
     * 实际取出不足时把已取出的放回并返回 {@link CommitResult.Status#SHORTAGE}。成功后预留作废。
     */
    CommitResult commit(ServerLevel level, UUID reservation, @Nullable Direction side);

    /** 在预留所在维度提前释放。@return 是否真的释放了一条仍有效的预留 */
    boolean release(ServerLevel level, UUID reservation);

    /** pos 处仍有效的预留。 */
    List<Reservation> reservations(ServerLevel level, BlockPos pos);

    /** 可用数量：快照数量减去同种物品仍有效的预留。 */
    long available(ServerLevel level, BlockPos pos, ItemStack template);
}
