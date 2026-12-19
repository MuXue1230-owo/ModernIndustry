package io.github.muxue1230.mi.api.plc;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;

/**
 * PLC 指令扩展点（主规格 5.4）。衍生模组在自己的命名空间注册指令（如 {@code mi_storage:loc_query}），不改 Core 代码。
 * <p>
 * 语义（S0 冻结）：指令在服务端主线程、PLC 扫描时执行，按预算分帧；一次执行做不完就把进度写进
 * {@link PlcContext#state()} 并返回 {@link Status#PENDING}，下一扫描周期以同一份 state 继续。
 * 不开线程，「异步查询」就是这种跨周期执行。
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
