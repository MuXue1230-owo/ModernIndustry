package io.github.muxue1230.mi.api.machine;

import org.jetbrains.annotations.ApiStatus;

import java.util.List;

/**
 * 耗损部件的只读视图（MVP 设施规格「磨损」）：正常工况每完成一次工艺耗 1 点（按时计的部件每运行 tick 耗 1 点），
 * 异常工况按超限倍数加速（上限 10 倍），耗尽则停机，更换后恢复。
 */
@ApiStatus.Experimental
public interface WearView {
    /** 部件名，如 jaw_plate、lining、electrodes。 */
    String name();

    /** 总寿命点数。 */
    long capacity();

    /** 已耗损点数（向下取整）。 */
    long damage();

    default boolean isWornOut() {
        return damage() >= capacity();
    }

    /** 剩余比例 0–1。 */
    default double remaining() {
        return capacity() <= 0 ? 0 : Math.max(0, 1 - damage() / (double) capacity());
    }

    /** 是否允许热换（运行中批与批之间直接换件，0.7.0 新增）。 */
    default boolean hotSwap() {
        return false;
    }

    /** 换件耗时（秒，0.7.0 新增）。 */
    default int swapSeconds() {
        return 0;
    }

    /** 当前装入部件的寿命倍数（0.7.0 新增）。 */
    default double lifeFactor() {
        return 1.0;
    }

    /** 结构逻辑若有耗损部件，实现它供 PLC、看板与衍生模组读取。 */
    interface Provider {
        List<? extends WearView> wearParts();
    }
}
