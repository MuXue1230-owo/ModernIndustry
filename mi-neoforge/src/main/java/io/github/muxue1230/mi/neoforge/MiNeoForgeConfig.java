package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.core.config.MiServerConfig;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 服务端配置（主规格 8.5，随世界保存）。加载 / 重载时把值写入 {@link MiServerConfig}，通用代码只读后者。
 * 平衡数值不放在这里，放在数据包。
 */
public final class MiNeoForgeConfig {
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue SCHEDULER_BUDGET;
    private static final ModConfigSpec.IntValue SCAN_BLOCKS;
    private static final ModConfigSpec.IntValue REVALIDATE_THRESHOLD;
    private static final ModConfigSpec.BooleanValue OVERVOLTAGE_EXPLOSION;
    private static final ModConfigSpec.DoubleValue OVERVOLTAGE_POWER;
    private static final ModConfigSpec.BooleanValue HAZARDS;
    private static final ModConfigSpec.DoubleValue HAZARD_DAMAGE;
    private static final ModConfigSpec.BooleanValue POLLUTION;
    private static final ModConfigSpec.DoubleValue POLLUTION_EMISSION;
    private static final ModConfigSpec.DoubleValue POLLUTION_DIFFUSION;
    private static final ModConfigSpec.DoubleValue DEPOSIT_MULTIPLIER;
    private static final ModConfigSpec.DoubleValue WEAR_MULTIPLIER;
    private static final ModConfigSpec.IntValue PLC_SCAN_PERIOD;
    private static final ModConfigSpec.IntValue PLC_BUDGET;
    private static final ModConfigSpec.BooleanValue PLC_REQUIRE_POWER;
    private static final ModConfigSpec.IntValue PORT_ITEMS;
    private static final ModConfigSpec.IntValue PORT_FLUID;
    private static final ModConfigSpec.IntValue DROP_STACKS;
    private static final ModConfigSpec.EnumValue<MiServerConfig.DefaultControllerMode> DEFAULT_CONTROLLER_MODE;
    private static final ModConfigSpec.DoubleValue FE_JOULES;
    private static final ModConfigSpec.DoubleValue FE_LOSS;
    private static final ModConfigSpec.DoubleValue SU_WATTS;
    private static final ModConfigSpec.DoubleValue SU_MAX;
    private static final ModConfigSpec.DoubleValue SU_IMPACT;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.comment("Multiblock framework", "多方块框架").push("multiblock");
        SCHEDULER_BUDGET = b.comment("Scheduler budget per tick (microseconds). Structures over budget run on the next tick; no output is lost.", "调度器每 tick 总预算（微秒）。超预算的结构顺延到下一 tick，产量不丢。")
                .defineInRange("schedulerBudgetMicros", 5_000, 500, 50_000);
        SCAN_BLOCKS = b.comment("Most blocks checked per tick by spread-out scans (spatial structures, deferred consistency checks).", "分帧扫描每 tick 最多检查的方块数（空间式结构、延迟一致性校验）。")
                .defineInRange("scanBlocksPerTick", 2_048, 64, 65_536);
        REVALIDATE_THRESHOLD = b.comment("More block changes than this in one structure in one tick trigger a full revalidation.", "单结构一 tick 内超过此数的方块变更改为完整重验。")
                .defineInRange("revalidateFullThreshold", 64, 1, 4_096);
        b.pop();
        b.comment("Electricity", "电力").push("electric");
        OVERVOLTAGE_EXPLOSION = b.comment("Whether a device destroyed by the wrong voltage without a protector also explodes.", "接错电压且无保护装置时，设备损毁是否伴随爆炸。").define("overvoltageExplosion", true);
        OVERVOLTAGE_POWER = b.comment("Overvoltage explosion power.", "过压爆炸威力。").defineInRange("overvoltageExplosionPower", 2.0, 0.0, 10.0);
        HAZARDS = b.comment("Contact hazards: touching running hot, live or moving machinery, bare live HV conductors, chemical fluids.", "接触反应：贴着运行中的高温、带电、转动设施，碰带电的高压裸导线，泡在化工流体里。").define("hazards", true);
        HAZARD_DAMAGE = b.comment("Contact hazard damage multiplier.", "接触伤害倍率。").defineInRange("hazardDamageMultiplier", 1.0, 0.0, 10.0);
        b.pop();
        b.comment("Environment and pollution", "环境与污染").push("pollution");
        POLLUTION = b.comment("Whether pollution spreads into the world. When off, flue gas and waste water are still output as byproducts but do not affect the world.", "污染是否扩散到世界。关闭后废气、废水仍作为副产物输出，但不影响世界。").define("enabled", true);
        POLLUTION_EMISSION = b.comment("Emission multiplier.", "排放倍率。").defineInRange("emissionMultiplier", 1.0, 0.0, 100.0);
        POLLUTION_DIFFUSION = b.comment("Diffusion speed multiplier.", "扩散速度倍率。").defineInRange("diffusionMultiplier", 1.0, 0.0, 100.0);
        b.pop();
        b.comment("Equipment wear", "设备磨损").push("wear");
        WEAR_MULTIPLIER = b.comment("Wear multiplier: 1 is default, 0 disables wear.", "磨损倍率：1 为默认，0 为不磨损。").defineInRange("multiplier", 1.0, 0.0, 100.0);
        b.pop();
        b.comment("World generation", "世界生成").push("worldgen");
        DEPOSIT_MULTIPLIER = b.comment("Ore deposit reserve multiplier; 0 means infinite.", "矿床储量倍率；0 表示无限储量。").defineInRange("depositReserveMultiplier", 1.0, 0.0, 1_000.0);
        b.pop();
        b.comment("PLC").push("plc");
        PLC_SCAN_PERIOD = b.comment("Scan period (ticks).", "扫描周期（tick）。").defineInRange("scanPeriodTicks", 10, 1, 100);
        PLC_BUDGET = b.comment("Budget units per PLC per scan: ordinary instructions cost 1, inventory queries cost scanned slots ÷ 64 rounded up;",
                "instructions past the budget return PENDING and continue next scan.",
                "每台 PLC 每扫描周期的预算单位：普通指令 1 单位，库存查询按扫描槽位数 ÷ 64 向上取整；",
                "预算耗尽的指令返回 PENDING，下一周期继续。").defineInRange("budgetPerScan", 1024, 16, 1_048_576);
        PLC_REQUIRE_POWER = b.comment("Whether PLCs and Factory Controllers require LV electric power to run (default true).",
                "PLC 与工厂中控是否需要接 LV 电网供电才能运行（默认开启）。").define("requirePower", true);
        b.pop();
        b.comment("Ports", "端口").push("ports");
        PORT_ITEMS = b.comment("Item port external throughput limit: items per tick.", "物品口对外吞吐上限：每 tick 个数。").defineInRange("itemsPerTick", 64, 1, 4_096);
        PORT_FLUID = b.comment("Fluid port external throughput limit: mB per tick.", "流体口对外吞吐上限：每 tick mB。").defineInRange("fluidPerTick", 1000, 1, 1_000_000);
        b.pop();
        b.comment("Dismantling", "拆除").push("drops");
        DROP_STACKS = b.comment("Stacks spawned per tick from the queued drops of a dismantled structure.", "拆除结构时排队掉落的物品，每 tick 生成的堆数。").defineInRange("stacksPerTick", 8, 1, 256);
        b.pop();
        b.comment("Built-in default controllers", "内置默认控制器").push("controllers");
        DEFAULT_CONTROLLER_MODE = b.comment(
                "Factory default mode for built-in facility control loops: ON starts with default controllers active (-1); NEW_OFF leaves newly formed facilities in manual mode (0) for PLC control.",
                "设施内置默认控制器的出厂模式：ON 默认开启自动调节（-1）；NEW_OFF 新建成设施默认交给外部控制（初值 0）。")
                .defineEnum("defaultMode", MiServerConfig.DefaultControllerMode.ON);
        b.pop();
        b.comment("Third-party compatibility (adapters are switched on and off in mi-common.toml)", "第三方兼容（适配器的开关在 mi-common.toml）").push("compat");
        FE_JOULES = b.comment("Joules per FE at the grid-tie converter.", "并网变流器：1 FE 合多少焦耳。").defineInRange("joulesPerFe", 2.5, 0.01, 1000.0);
        FE_LOSS = b.comment("Grid-tie converter loss per conversion (0–0.9).", "并网变流器每次转换的损耗比例（0–0.9）。").defineInRange("converterLoss", 0.05, 0.0, 0.9);
        SU_WATTS = b.comment("Power coupler (Create): watts per SU (stress × rpm).", "动力耦合器（机械动力）：1 SU（应力 × 转速）合多少瓦。").defineInRange("wattsPerSu", 4.0, 0.01, 1000.0);
        SU_MAX = b.comment("Power coupler: maximum SU offered to a Create network when exporting.", "动力耦合器：送出时最多给 Create 网络提供多少 SU。").defineInRange("couplerMaxSu", 16384.0, 1.0, 1.0e7);
        SU_IMPACT = b.comment("Power coupler: stress impact per rpm when importing from Create.", "动力耦合器：从 Create 并入时每 rpm 占用的应力。").defineInRange("couplerImpactPerRpm", 64.0, 1.0, 1.0e5);
        b.pop();
        SPEC = b.build();
    }

    private MiNeoForgeConfig() {}

    static void apply(ModConfig config) {
        if (config.getSpec() != SPEC) return;
        MiServerConfig.schedulerBudgetMicros = SCHEDULER_BUDGET.get();
        MiServerConfig.scanBlocksPerTick = SCAN_BLOCKS.get();
        MiServerConfig.revalidateFullThreshold = REVALIDATE_THRESHOLD.get();
        MiServerConfig.overvoltageExplosion = OVERVOLTAGE_EXPLOSION.get();
        MiServerConfig.hazards = HAZARDS.get();
        MiServerConfig.hazardDamageMultiplier = HAZARD_DAMAGE.get();
        MiServerConfig.overvoltageExplosionPower = OVERVOLTAGE_POWER.get().floatValue();
        MiServerConfig.pollutionEnabled = POLLUTION.get();
        MiServerConfig.pollutionEmissionMultiplier = POLLUTION_EMISSION.get();
        MiServerConfig.pollutionDiffusionMultiplier = POLLUTION_DIFFUSION.get();
        MiServerConfig.depositReserveMultiplier = DEPOSIT_MULTIPLIER.get();
        MiServerConfig.wearMultiplier = WEAR_MULTIPLIER.get();
        MiServerConfig.plcScanPeriodTicks = PLC_SCAN_PERIOD.get();
        MiServerConfig.plcBudgetPerScan = PLC_BUDGET.get();
        MiServerConfig.plcRequirePower = PLC_REQUIRE_POWER.get();
        MiServerConfig.portItemsPerTick = PORT_ITEMS.get();
        MiServerConfig.portFluidPerTick = PORT_FLUID.get();
        MiServerConfig.dropStacksPerTick = DROP_STACKS.get();
        MiServerConfig.defaultControllerMode = DEFAULT_CONTROLLER_MODE.get();
        io.github.muxue1230.mi.machines.power.GridTieConverterBlock.joulesPerUnit = FE_JOULES.get();
        io.github.muxue1230.mi.machines.power.GridTieConverterBlock.loss = FE_LOSS.get();
        if (io.github.muxue1230.mi.neoforge.compat.MiCompat.loaded("create")
                && !io.github.muxue1230.mi.neoforge.compat.MiCompat.failed("create")) applyCreate();
    }

    private static void applyCreate() {
        io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.wattsPerSu = SU_WATTS.get();
        io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.maxCapacitySu = SU_MAX.get();
        io.github.muxue1230.mi.neoforge.compat.create.CreateCompat.impactPerRpm = SU_IMPACT.get();
    }
}
