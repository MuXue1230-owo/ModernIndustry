package io.github.muxue1230.mi.api.plc;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.ApiStatus;

/** 一次指令执行的上下文。 */
@ApiStatus.Experimental
public interface PlcContext {
    /** Stable across a save and resume. New physical boots start a new request sequence. */
    record RequestId(java.util.UUID chassis, long boot, long sequence) {}

    default java.util.Optional<RequestId> requestId() { return java.util.Optional.empty(); }

    ServerLevel level();

    /** 执行指令的 PLC 位置。 */
    BlockPos plcPos();

    long gameTime();

    /** 本扫描周期还剩的预算单位。 */
    int budget();

    /**
     * 扣预算。普通指令 1 单位；库存类查询用 {@link PlcApi#inventoryCost(long)}。
     * @return 预算够就扣掉并返回 true；不够返回 false，不扣（指令应返回 PENDING）
     */
    boolean spend(int units);

    /** 这条指令跨周期保存进度的地方；DONE / FAILED 后清空。 */
    CompoundTag state();
}
