package io.github.muxue1230.mi.api.plc;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;

/**
 * 衍生模组在自己的命名空间注册指令。固件提交请求后，由服务端主线程在扫描结束时调用。
 * 返回 {@link Status#DONE} 或 {@link Status#FAILED} 后，固件在后续扫描读取回执。
 * 跨扫描操作将进度写入 {@link PlcContext#state()} 后返回 {@link Status#PENDING}。
 * 有物品或订单变更的指令可用 {@link PlcContext#requestId()} 识别同一次请求。
 */
@ApiStatus.Experimental
public interface PlcCommand {
    enum Status {
        /** 完成，结果已写进 out。 */
        DONE,
        /** 本周期预算用尽或在等待：下一周期继续。 */
        PENDING,
        /** 失败，原因写进 out 的 "error" 字段（语言键）。 */
        FAILED
    }

    ResourceLocation id();

    /** Immutable registration details. Legacy implementations retain their original 8-cycle fee. */
    default PlcCall schema() { return PlcCall.LEGACY; }

    /**
     * @param args 指令参数（PLC 程序给出，只读）
     * @param out  结果；DONE / FAILED 时 PLC 程序读取
     */
    Status execute(PlcContext ctx, CompoundTag args, CompoundTag out);
}
