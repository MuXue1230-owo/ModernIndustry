package io.github.muxue1230.mi.api.unit;

/**
 * MI 的内部单位约定（主规格 8.7、MVP 设施规格「通用约定」）：
 * <ul>
 *   <li>能量：焦耳 J（long）</li>
 *   <li>功率：瓦 W（long），每 tick 能量 = 功率 / 20</li>
 *   <li>温度：0.1 K（int），见 {@link Temperature}</li>
 *   <li>压力：帕 Pa（long）</li>
 *   <li>流体：mB（long）；1 锭 = 144 mB，1 块 = 1296 mB，1 桶 = 1 m³ = 1000 mB</li>
 *   <li>散料：标准堆 = 64 个（仓储按堆计容量）</li>
 *   <li>时间：tick，1 s = 20 tick</li>
 * </ul>
 */
public final class Units {
    public static final int TICKS_PER_SECOND = 20;
    public static final long INGOT_MB = 144;
    public static final long BLOCK_MB = 1296;
    public static final long BUCKET_MB = 1000;
    /** 1 立方米 = 1000 mB = 1 桶（仓储、储罐容量按 m³ 标注时换算）。 */
    public static final long CUBIC_METER_MB = 1000;
    /** 散料「标准堆」的个数：仓储容量、PLC 库存计费都按它换算。 */
    public static final int STANDARD_STACK = 64;
    /** 标准大气压 Pa：流体默认压力。 */
    public static final long ATMOSPHERE_PA = 101_325;
    public static final long PA_PER_BAR = 100_000;
    public static final long KJ = 1_000;
    public static final long MJ = 1_000_000;
    public static final long KW = 1_000;
    public static final long MW = 1_000_000;

    private Units() {}

    public static long bar(double bar) {
        return Math.round(bar * PA_PER_BAR);
    }

    public static double toBar(long pa) {
        return pa / (double) PA_PER_BAR;
    }

    /** 把 m³ 换算成 mB。 */
    public static long cubicMeters(double m3) {
        return Math.round(m3 * CUBIC_METER_MB);
    }

    /** 散料数量折合多少标准堆（向上取整）。 */
    public static long standardStacks(long items) {
        return Math.ceilDiv(items, (long) STANDARD_STACK);
    }

    public static long seconds(double s) {
        return Math.round(s * TICKS_PER_SECOND);
    }

    /** 给定功率 W 持续 ticks 个 tick 的能量 J。 */
    public static long energyFor(long watts, long ticks) {
        return FixedMath.mulDiv(watts, ticks, TICKS_PER_SECOND);
    }

    public static String formatPower(long watts) {
        if (Math.abs(watts) >= MW) return String.format("%.2f MW", watts / (double) MW);
        if (Math.abs(watts) >= KW) return String.format("%.1f kW", watts / (double) KW);
        return watts + " W";
    }

    public static String formatEnergy(long joules) {
        if (Math.abs(joules) >= MJ) return String.format("%.2f MJ", joules / (double) MJ);
        if (Math.abs(joules) >= KJ) return String.format("%.1f kJ", joules / (double) KJ);
        return joules + " J";
    }
}
