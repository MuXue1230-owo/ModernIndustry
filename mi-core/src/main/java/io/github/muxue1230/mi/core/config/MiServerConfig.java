package io.github.muxue1230.mi.core.config;

/**
 * 服务端配置的运行时值（主规格 8.5）。平台实现负责把加载器的配置文件绑定到这些字段；
 * 通用代码只读这里，不接触 ModConfigSpec。平衡数值不放在配置里，而是放在数据包。
 */
public final class MiServerConfig {
    /** 多方块调度器每 tick 的总预算（微秒），默认 5 ms。超预算的结构顺延到下一 tick 并累加 dt。 */
    public static volatile int schedulerBudgetMicros = 5_000;
    /** 分帧扫描（空间式泛洪、延迟一致性校验）每 tick 最多检查的方块数。 */
    public static volatile int scanBlocksPerTick = 2_048;
    /** 单结构一 tick 内超过此数的方块变更改为完整重验。 */
    public static volatile int revalidateFullThreshold = 64;
    /** 接错电压且无保护装置时，设备损毁是否伴随爆炸。 */
    public static volatile boolean overvoltageExplosion = true;
    public static volatile float overvoltageExplosionPower = 2.0f;
    /** 设备磨损倍率；0 = 不磨损。 */
    public static volatile double wearMultiplier = 1.0;
    /** 接触反应（高温烫伤、电击、机械夹伤、化工流体）。 */
    public static volatile boolean hazards = true;
    public static volatile double hazardDamageMultiplier = 1.0;
    /** 污染是否启用（扩散到世界）。 */
    public static volatile boolean pollutionEnabled = true;
    public static volatile double pollutionEmissionMultiplier = 1.0;
    public static volatile double pollutionDiffusionMultiplier = 1.0;
    /** 矿床储量倍率；<= 0 表示无限储量。 */
    public static volatile double depositReserveMultiplier = 1.0;
    /** PLC 扫描周期（tick），默认 10 tick = 0.5 s。 */
    public static volatile int plcScanPeriodTicks = 10;
    /** 每台 PLC 每扫描周期的预算单位：普通指令 1 单位，库存查询按扫描槽位数 ÷ 64 向上取整。 */
    public static volatile int plcBudgetPerScan = 1024;
    /** PLC 是否需要接 LV 电网供电（设计规格 §3.6.2 / D33，默认开启）。 */
    public static volatile boolean plcRequirePower = true;
    /** 端口对外吞吐上限：物品口每 tick 个数、流体口每 tick mB（设施逻辑在内部读写端口不受限）。 */
    public static volatile int portItemsPerTick = 64;
    public static volatile int portFluidPerTick = 1000;
    /** 拆除结构时排队掉落的物品，每 tick 生成的堆数。 */
    public static volatile int dropStacksPerTick = 8;

    /** 设施内置默认控制器的出厂模式。 */
    public enum DefaultControllerMode {
        /** 默认开启：新建成的设施由内置默认控制器自动调节（执行量初值 -1）。 */
        ON,
        /** 新建成设施默认交给外部控制（执行量初值 0，老存档保持原有设置）。 */
        NEW_OFF
    }

    /** 设施内置默认控制器模式（设计规格 3.3 / D08）。 */
    public static volatile DefaultControllerMode defaultControllerMode = DefaultControllerMode.ON;

    private MiServerConfig() {}

    public static boolean infiniteDeposits() {
        return depositReserveMultiplier <= 0;
    }

    public static boolean defaultControllerOff() {
        return defaultControllerMode == DefaultControllerMode.NEW_OFF;
    }
}
