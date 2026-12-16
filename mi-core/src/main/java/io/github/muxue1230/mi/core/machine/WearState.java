package io.github.muxue1230.mi.core.machine;

import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import net.minecraft.nbt.CompoundTag;

/**
 * 设备磨损（主规格 8.1，12-09 修订）：正常工况下每完成一次工艺扣 1 点耐久（按时间计寿命的部件每运行 1 tick 扣 1）；
 * 超温、超压、过载等超限工况按超限倍数加速，最多 10 倍。耐久用完停机，换新件恢复。
 * 服务端配置 {@link MiServerConfig#wearMultiplier} 整体缩放磨损。损耗程度作为数据点暴露给 PLC。
 */
public final class WearState implements io.github.muxue1230.mi.api.machine.WearView {
    /** 超限加速上限。 */
    public static final double MAX_ACCELERATION = 10.0;

    private final String name;
    private final long capacity;
    private double damage;
    /** 装上的件的寿命倍数（热处理过的件更耐磨）。 */
    private double lifeFactor = 1.0;
    private boolean hotSwap;
    private int swapSeconds;

    /**
     * @param name     部件名（数据点名前缀），例如 "lining"
     * @param capacity 耐久：正常工况下可完成的工艺次数（或运行 tick 数）
     */
    public WearState(String name, long capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("capacity must be > 0");
        this.name = name;
        this.capacity = capacity;
    }

    /** 正常工况磨损 units 点。@return 本次是否把部件磨尽 */
    public boolean applyNormal(long units) {
        return apply(units, 1.0);
    }

    /**
     * 磨损 units 点，超限工况按 acceleration 倍加速（夹在 1–10 之间）。
     * @return 本次是否把部件磨尽
     */
    public boolean apply(long units, double acceleration) {
        if (units <= 0 || isWornOut()) return false;
        double accel = Math.max(1.0, Math.min(MAX_ACCELERATION, acceleration));
        damage = Math.min(capacity, damage + units * accel * MiServerConfig.wearMultiplier / lifeFactor);
        return isWornOut();
    }

    /** 一次性损坏容量的 fraction（非同期合闸等冲击，不受磨损倍率配置影响）。 */
    public void damageFraction(double fraction) {
        if (fraction <= 0) return;
        damage = Math.min(capacity, damage + capacity * fraction);
    }

    /** 超限倍数：未越界返回 1，越界一倍返回 2，以此类推（不封顶，由 {@link #apply} 封顶）。 */
    public static double acceleration(long value, long limit) {
        if (limit <= 0 || value <= limit) return 1.0;
        return (double) value / limit;
    }

    public String name() {
        return name;
    }

    public long capacity() {
        return capacity;
    }

    public boolean isWornOut() {
        return damage >= capacity;
    }

    /** 剩余寿命 0..1。 */
    public double remaining() {
        return 1.0 - damage / capacity;
    }

    public void repair() {
        repair(1.0);
    }

    /** 换上新件；lifeFactor 是新件的寿命倍数。 */
    public void repair(double lifeFactor) {
        damage = 0;
        this.lifeFactor = Math.max(0.1, lifeFactor);
    }

    public double lifeFactor() {
        return lifeFactor;
    }

    public WearState withSwap(boolean hotSwap, int swapSeconds) {
        this.hotSwap = hotSwap;
        this.swapSeconds = Math.max(0, swapSeconds);
        return this;
    }

    @Override
    public boolean hotSwap() {
        return hotSwap;
    }

    @Override
    public int swapSeconds() {
        return swapSeconds;
    }

    public long damage() {
        return (long) Math.floor(damage);
    }

    public void writeDataPoints(DataPointSink sink) {
        sink.put(name + ".remaining", remaining());
        sink.put(name + ".worn_out", isWornOut());
        sink.put(name + ".life_factor", lifeFactor);
    }

    public void save(CompoundTag tag) {
        tag.putDouble(name + "_wear", damage);
        if (lifeFactor != 1.0) tag.putDouble(name + "_life", lifeFactor);
    }

    public void load(CompoundTag tag) {
        damage = Math.min(capacity, Math.max(0, tag.getDouble(name + "_wear")));
        lifeFactor = tag.contains(name + "_life") ? tag.getDouble(name + "_life") : 1.0;
    }
}
