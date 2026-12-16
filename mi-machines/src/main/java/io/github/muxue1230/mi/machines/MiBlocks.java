package io.github.muxue1230.mi.machines;

import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.multiblock.block.CasingBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlock;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

import io.github.muxue1230.mi.api.capability.StructureCapability;

import java.util.Map;
import java.util.function.Supplier;

/**
 * MVP 单方块基础设施中的结构方块（主规格 6.2）与原型控制器。
 * 各台设施的专用控制器随设施一起加入。
 */
public final class MiBlocks {
    public static final RegistryRef<CasingBlock> MACHINE_CASING = casing("machine_casing", MapColor.METAL, SoundType.METAL, 5f);
    public static final RegistryRef<CasingBlock> REFRACTORY_BRICKS = casing("refractory_bricks", MapColor.TERRACOTTA_ORANGE, SoundType.STONE, 4f);
    /** 钢结构框架：空心型钢梁模型，不遮挡相邻方块的面（issue #2）。 */
    public static final RegistryRef<CasingBlock> STEEL_FRAME = register("steel_frame",
            () -> new io.github.muxue1230.mi.machines.module.FrameCasingBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(5f, 6f).sound(SoundType.METAL)
                    .requiresCorrectToolForDrops().noOcclusion().isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false)));
    public static final RegistryRef<CasingBlock> INSULATION = casing("insulation", MapColor.WOOL, SoundType.WOOL, 1.5f);
    public static final RegistryRef<CasingBlock> INDUSTRIAL_GLASS = register("industrial_glass",
            () -> new io.github.muxue1230.mi.machines.module.GlassCasingBlock(BlockBehaviour.Properties.of().mapColor(MapColor.NONE).strength(3f, 6f)
                    .sound(SoundType.GLASS).noOcclusion().isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false).isRedstoneConductor((s, l, p) -> false)));

    /** 焦炉砖：焦炉炉室与蓄热室。 */
    public static final RegistryRef<CasingBlock> COKE_OVEN_BRICKS = casing("coke_oven_bricks", MapColor.COLOR_BROWN, SoundType.STONE, 3f);
    /** 石灰石：熔剂，以矿床形式生成。 */
    public static final RegistryRef<Block> LIMESTONE = register("limestone", () -> new Block(BlockBehaviour.Properties.of()
            .mapColor(MapColor.SAND).strength(1.5f, 6f).sound(SoundType.STONE).requiresCorrectToolForDrops()));

    // ---- 矿石（世界生成的矿床，见 data/mi/worldgen）----
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> SPHALERITE_ORE = ore("sphalerite_ore", 3f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> BAUXITE_ORE = ore("bauxite_ore", 2.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> FLUORITE_ORE = ore("fluorite_ore", 3f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> ROCK_SALT_ORE = ore("rock_salt_ore", 2f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> CHROMITE_ORE = ore("chromite_ore", 3.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> PENTLANDITE_ORE = ore("pentlandite_ore", 3f);
    // 专属矿物（材料与冶金）：锡石、磁铁矿、赤铁矿、黄铜矿、烟煤、冰晶石
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> CASSITERITE_ORE = ore("cassiterite_ore", 3f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> MAGNETITE_ORE = ore("magnetite_ore", 3.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> HEMATITE_ORE = ore("hematite_ore", 3f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> CHALCOPYRITE_ORE = ore("chalcopyrite_ore", 3f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> BITUMINOUS_COAL_ORE = ore("bituminous_coal_ore", 2.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> CRYOLITE_ORE = ore("cryolite_ore", 2.5f);

    // 深板岩变体（难度曲线规格 4.6）：矿体落在深板岩里的部分用它，掉落相同、品位上浮一档，比石头里的硬
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_SPHALERITE_ORE = deepslateOre("deepslate_sphalerite_ore", 4.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_BAUXITE_ORE = deepslateOre("deepslate_bauxite_ore", 4.0f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_FLUORITE_ORE = deepslateOre("deepslate_fluorite_ore", 4.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_ROCK_SALT_ORE = deepslateOre("deepslate_rock_salt_ore", 3.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_CHROMITE_ORE = deepslateOre("deepslate_chromite_ore", 5.0f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_PENTLANDITE_ORE = deepslateOre("deepslate_pentlandite_ore", 4.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_CASSITERITE_ORE = deepslateOre("deepslate_cassiterite_ore", 4.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_MAGNETITE_ORE = deepslateOre("deepslate_magnetite_ore", 5.0f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_HEMATITE_ORE = deepslateOre("deepslate_hematite_ore", 4.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_CHALCOPYRITE_ORE = deepslateOre("deepslate_chalcopyrite_ore", 4.5f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_BITUMINOUS_COAL_ORE = deepslateOre("deepslate_bituminous_coal_ore", 4.0f);
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> DEEPSLATE_CRYOLITE_ORE = deepslateOre("deepslate_cryolite_ore", 4.0f);
    // 下界硫矿床：下界岩里的自然硫，靠近岩浆海（现实中硫磺矿与火山活动伴生）
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> NATIVE_SULFUR_ORE = register("native_sulfur_ore", () -> new io.github.muxue1230.mi.machines.world.GradedOreBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.NETHER).strength(3f, 3f).sound(SoundType.NETHER_ORE).requiresCorrectToolForDrops()));
    // 末地铂族矿床：末地石里的砷铂矿（现实中铂族金属在陨石中富集）
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> SPERRYLITE_ORE = register("sperrylite_ore", () -> new io.github.muxue1230.mi.machines.world.GradedOreBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.SAND).strength(4.5f, 9f).sound(SoundType.STONE).requiresCorrectToolForDrops()));

    /** 耐磨钢颚板：颚式破碎机中心两层。 */
    public static final RegistryRef<CasingBlock> JAW_PLATE = casing("jaw_plate", MapColor.COLOR_GRAY, SoundType.METAL, 6f);

    public static final RegistryRef<ControllerBlock> JAW_CRUSHER_CONTROLLER = controller("jaw_crusher_controller");
    public static final RegistryRef<ControllerBlock> FLOTATION_PLANT_CONTROLLER = controller("flotation_plant_controller");
    // 热处理与成形（主规格 2.6）
    public static final RegistryRef<ControllerBlock> HEAT_TREATMENT_FURNACE_CONTROLLER = controller("heat_treatment_furnace_controller");
    public static final RegistryRef<ControllerBlock> FORGE_PRESS_CONTROLLER = controller("forge_press_controller");
    public static final RegistryRef<ControllerBlock> DRAWING_BENCH_CONTROLLER = controller("drawing_bench_controller");
    /** 汽轮机叶片级：转子 + 钢叶片。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.TurbineRotorBlock> TURBINE_ROTOR = rotor("turbine_rotor", MapColor.METAL, 5f, 40);
    /** 铁转子：工作台用铁锭铁块拼的低档转子，只能装在汽轮机上，每装一个通流量打折（见 SteamTurbineLogic）。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.TurbineRotorBlock> IRON_TURBINE_ROTOR = rotor("iron_turbine_rotor", MapColor.COLOR_GRAY, 4f, 30);
    /** 海晶取水格栅（规格 4.4 海晶 = 抗海洋生物附着材料）：大型海水取水口泡在海里的那一面。 */
    public static final RegistryRef<CasingBlock> INTAKE_SCREEN = casing("intake_screen", MapColor.COLOR_CYAN, SoundType.METAL, 4f);
    /** 发电机线圈：铜线圈 + 铁芯（汽轮发电机组、变电站）。 */
    public static final RegistryRef<CasingBlock> COPPER_COIL = casing("copper_coil", MapColor.COLOR_ORANGE, SoundType.METAL, 4f);
    /** 功率阀组（晶闸管 / 二极管串，主规格 4.6）：变换站的结构方块。 */
    public static final RegistryRef<CasingBlock> POWER_VALVE = casing("power_valve", MapColor.COLOR_GRAY, SoundType.METAL, 4f);

    public static final RegistryRef<ControllerBlock> SMALL_BOILER_CONTROLLER = controller("small_boiler_controller");
    public static final RegistryRef<ControllerBlock> LARGE_BOILER_CONTROLLER = controller("large_boiler_controller");
    public static final RegistryRef<ControllerBlock> STEAM_TURBINE_CONTROLLER = controller("steam_turbine_controller");
    public static final RegistryRef<ControllerBlock> SUBSTATION_CONTROLLER = controller("substation_controller");
    public static final RegistryRef<ControllerBlock> CONVERTER_CONTROLLER = controller("converter_controller");
    public static final RegistryRef<ControllerBlock> ELECTRIC_ARC_FURNACE_CONTROLLER = controller("electric_arc_furnace_controller");
    public static final RegistryRef<ControllerBlock> FLUID_TANK_CONTROLLER = controller("fluid_tank_controller");
    public static final RegistryRef<ControllerBlock> CASTER_CONTROLLER = controller("caster_controller");
    public static final RegistryRef<ControllerBlock> ROLLING_STAND_CONTROLLER = controller("rolling_stand_controller");
    public static final RegistryRef<ControllerBlock> FLYING_SHEAR_CONTROLLER = controller("flying_shear_controller");
    public static final RegistryRef<ControllerBlock> COILER_CONTROLLER = controller("coiler_controller");
    public static final RegistryRef<ControllerBlock> BLAST_FURNACE_CONTROLLER = controller("blast_furnace_controller");
    public static final RegistryRef<ControllerBlock> HOT_STOVE_CONTROLLER = controller("hot_stove_controller");
    public static final RegistryRef<ControllerBlock> COKE_OVEN_CONTROLLER = controller("coke_oven_controller");

    public static final RegistryRef<ControllerBlock> COPPER_ZINC_PLANT_CONTROLLER = controller("copper_zinc_plant_controller");
    public static final RegistryRef<ControllerBlock> ACID_PLANT_CONTROLLER = controller("acid_plant_controller");
    public static final RegistryRef<ControllerBlock> ELECTROLYSIS_PLANT_CONTROLLER = controller("electrolysis_plant_controller");
    public static final RegistryRef<ControllerBlock> ALUMINA_REFINERY_CONTROLLER = controller("alumina_refinery_controller");
    public static final RegistryRef<ControllerBlock> ALUMINUM_SMELTER_CONTROLLER = controller("aluminum_smelter_controller");

    public static final RegistryRef<ControllerBlock> MACHINING_CENTER_CONTROLLER = controller("machining_center_controller");
    public static final RegistryRef<ControllerBlock> ASSEMBLY_STATION_CONTROLLER = controller("assembly_station_controller");
    /** 砖砌熔炉（T0 小型多方块）：烧煤，把破碎矿石炼成锭。 */
    public static final RegistryRef<ControllerBlock> BRICK_FURNACE_CONTROLLER = controller("brick_furnace_controller");
    public static final RegistryRef<ControllerBlock> OIL_PUMP_CONTROLLER = controller("oil_pump_controller");
    public static final RegistryRef<ControllerBlock> PETROCHEMICAL_PLANT_CONTROLLER = controller("petrochemical_plant_controller");
    public static final RegistryRef<ControllerBlock> CHEMICAL_REACTOR_CONTROLLER = controller("chemical_reactor_controller");
    /** T3：直接还原竖炉、高压变电站。 */
    public static final RegistryRef<ControllerBlock> DIRECT_REDUCTION_FURNACE_CONTROLLER = controller("direct_reduction_furnace_controller");
    // ---- 环境工程（主规格 8.9）：烟气洗涤塔、水处理厂、尾矿库 ----
    public static final RegistryRef<ControllerBlock> FLUE_GAS_SCRUBBER_CONTROLLER = controller("flue_gas_scrubber_controller");
    public static final RegistryRef<ControllerBlock> WATER_TREATMENT_PLANT_CONTROLLER = controller("water_treatment_plant_controller");
    public static final RegistryRef<ControllerBlock> TAILINGS_POND_CONTROLLER = controller("tailings_pond_controller");
    /** T5：六面顶压机（难度曲线规格 4.4，高温高压合成工业金刚石）。 */
    public static final RegistryRef<ControllerBlock> CUBIC_PRESS_CONTROLLER = controller("cubic_press_controller");
    /** 大型海水取水口（环境工程）：背面一面海晶格栅泡在海里。 */
    public static final RegistryRef<ControllerBlock> SEAWATER_INTAKE_CONTROLLER = controller("seawater_intake_controller");
    /** T1 附属结构：小型蒸汽机（蒸汽 → 120 rpm 轴功，20 kW）、蒸汽锤（蒸汽锻板）。 */
    public static final RegistryRef<ControllerBlock> STEAM_ENGINE_CONTROLLER = controller("steam_engine_controller");
    public static final RegistryRef<ControllerBlock> STEAM_HAMMER_CONTROLLER = controller("steam_hammer_controller");
    /** 储罐安全阀：替换罐壁外壳上的一格；没有它的储罐超压阻塞，超过爆破压强爆缸。 */
    public static final RegistryRef<CasingBlock> SAFETY_VALVE = casing("safety_valve", MapColor.COLOR_RED, SoundType.METAL, 5f);
    public static final RegistryRef<ControllerBlock> HV_SUBSTATION_CONTROLLER = controller("hv_substation_controller");
    /** T4：单晶炉、晶圆线、储能站。 */
    public static final RegistryRef<ControllerBlock> CRYSTAL_PULLER_CONTROLLER = controller("crystal_puller_controller");
    public static final RegistryRef<ControllerBlock> WAFER_FAB_CONTROLLER = controller("wafer_fab_controller");
    public static final RegistryRef<ControllerBlock> BATTERY_BANK_CONTROLLER = controller("battery_bank_controller");
    /** T5：燃气轮机、余热锅炉、精密铸造、液流电池站、超高压变电站。 */
    public static final RegistryRef<ControllerBlock> GAS_TURBINE_CONTROLLER = controller("gas_turbine_controller");
    public static final RegistryRef<ControllerBlock> HEAT_RECOVERY_BOILER_CONTROLLER = controller("heat_recovery_boiler_controller");
    public static final RegistryRef<ControllerBlock> PRECISION_CASTING_CONTROLLER = controller("precision_casting_controller");
    public static final RegistryRef<ControllerBlock> FLOW_BATTERY_CONTROLLER = controller("flow_battery_controller");
    public static final RegistryRef<ControllerBlock> EHV_SUBSTATION_CONTROLLER = controller("ehv_substation_controller");
    /** 特高压变电站：UHV ↔ EHV，1 GW。 */
    public static final RegistryRef<ControllerBlock> UHV_SUBSTATION_CONTROLLER = controller("uhv_substation_controller");
    /** 交直流电网（主规格 4.6）：整流站（T2）、跟网逆变站（T3）、构网逆变站与 DC-DC 变换站（T4）、直流换流站（T5）。 */
    public static final RegistryRef<ControllerBlock> RECTIFIER_STATION_CONTROLLER = controller("rectifier_station_controller");
    public static final RegistryRef<ControllerBlock> INVERTER_STATION_CONTROLLER = controller("inverter_station_controller");
    public static final RegistryRef<ControllerBlock> GRID_FORMING_INVERTER_CONTROLLER = controller("grid_forming_inverter_controller");
    public static final RegistryRef<ControllerBlock> DCDC_CONVERTER_CONTROLLER = controller("dcdc_converter_controller");
    public static final RegistryRef<ControllerBlock> HVDC_CONVERTER_STATION_CONTROLLER = controller("hvdc_converter_station_controller");
    /** 液流电池站的电堆（每段一层）。 */
    public static final RegistryRef<CasingBlock> CELL_STACK = casing("cell_stack", MapColor.COLOR_BLUE, SoundType.METAL, 4f);
    /** 洁净过滤单元（高效空气过滤器）：每台给结构 +1 洁净度。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> HEPA_FILTER =
            module("hepa_filter", Map.of(io.github.muxue1230.mi.machines.logic.ProcessMachineLogic.CLEANLINESS, 1L));
    /** 电池模块：储能站每段的结构方块。 */
    public static final RegistryRef<CasingBlock> BATTERY_MODULE = casing("battery_module", MapColor.COLOR_GREEN, SoundType.METAL, 4f);
    /** 反应釜模块：搅拌器、加热套、冷却盘管。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> AGITATOR =
            animated("agitator", Map.of(StructureCapability.STIRRING, 4000L), 60);
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> HEATING_JACKET = operation("heating_jacket", "heating");
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> COOLING_COIL =
            module("cooling_coil", Map.of(StructureCapability.COOLING, 8000L));
    /** 浮选机组每段的分选模块：浮选（通用，耗药剂）或磁选（仅铁矿，不耗药剂，耗电 ×1.5）。 */
    public static final io.github.muxue1230.mi.api.capability.StructureCapability FLOTATION =
            StructureCapability.register(io.github.muxue1230.mi.api.MiConstants.id("separation/flotation"), io.github.muxue1230.mi.api.capability.MergeRule.SUM);
    public static final io.github.muxue1230.mi.api.capability.StructureCapability MAGNETIC =
            StructureCapability.register(io.github.muxue1230.mi.api.MiConstants.id("separation/magnetic"), io.github.muxue1230.mi.api.capability.MergeRule.SUM);
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> FLOTATION_CELL = module("flotation_cell", Map.of(FLOTATION, 1L));
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> MAGNETIC_SEPARATOR = module("magnetic_separator", Map.of(MAGNETIC, 1L));
    /** 涡流分选：把有色废料按金属分开（主规格 2.6 废料）。 */
    public static final io.github.muxue1230.mi.api.capability.StructureCapability EDDY_CURRENT =
            StructureCapability.register(io.github.muxue1230.mi.api.MiConstants.id("separation/eddy_current"), io.github.muxue1230.mi.api.capability.MergeRule.SUM);
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> EDDY_CURRENT_SEPARATOR = module("eddy_current_separator", Map.of(EDDY_CURRENT, 1L));
    /** 变电站模块：断路器（过载跳闸）与电能计量表（公开功率和电量）。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> SUBSTATION_BREAKER =
            module("substation_breaker", Map.of(io.github.muxue1230.mi.machines.logic.SubstationLogic.BREAKER, 1L));
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> ENERGY_METER =
            module("energy_meter", Map.of(io.github.muxue1230.mi.machines.logic.SubstationLogic.METER, 1L));
    /** 机加工中心的机床模块：车、铣、钻、磨，各提供一种工序能力。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> LATHE = animated("lathe", op("turning"), 240);
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> MILLING_MACHINE = animated("milling_machine", op("milling"), 240);
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> DRILL_PRESS = animated("drill_press", op("drilling"), 240);
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> GRINDER = animated("grinder", op("grinding"), 240);
    /** 装配工位的工具模块：装配机器人（紧固）、焊接单元（焊接）、检测台（检测）。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> ASSEMBLY_ROBOT = operation("assembly_robot", "fastening");
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> SOLDERING_UNIT = operation("soldering_unit", "soldering");
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> TEST_BENCH = operation("test_bench", "testing");

    /** 五氧化二钒催化床：制酸塔的模块槽。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> CATALYST_BED =
            module("catalyst_bed", Map.of(StructureCapability.catalyst(io.github.muxue1230.mi.api.MiConstants.id("vanadium_pentoxide")), 1L));

    /**
     * 原型控制器：不绑定任何具体设施，用于验证多方块框架（GameTest 与开发调试）。
     * 整合包作者也可以用它 + 数据包结构定义 + "logic": "mi:noop" 搭出纯装饰性的多方块。
     */
    public static final RegistryRef<ControllerBlock> PROTOTYPE_CONTROLLER = register("prototype_controller",
            () -> new ControllerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(5f, 6f)
                    .sound(SoundType.METAL).requiresCorrectToolForDrops()));

    static {
        ControllerBlock.track(PROTOTYPE_CONTROLLER);
    }

    /** 洁净室（空间式结构）：洁净墙板、洁净玻璃与房间控制器。 */
    public static final RegistryRef<CasingBlock> CLEAN_WALL = casing("clean_wall", MapColor.SNOW, SoundType.METAL, 3f);
    public static final RegistryRef<Block> CLEAN_GLASS = register("clean_glass",
            () -> new net.minecraft.world.level.block.TransparentBlock(BlockBehaviour.Properties.of().mapColor(MapColor.NONE).strength(3f, 6f)
                    .sound(SoundType.GLASS).noOcclusion().isViewBlocking((s, l, p) -> false)
                    .isSuffocating((s, l, p) -> false).isRedstoneConductor((s, l, p) -> false)) {});
    public static final RegistryRef<io.github.muxue1230.mi.machines.room.CleanroomControllerBlock> CLEANROOM_CONTROLLER = register("cleanroom_controller",
            () -> new io.github.muxue1230.mi.machines.room.CleanroomControllerBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.SNOW).strength(5f, 6f).sound(SoundType.METAL).requiresCorrectToolForDrops()));
    public static final RegistryRef<net.minecraft.world.level.block.entity.BlockEntityType<io.github.muxue1230.mi.machines.room.CleanroomControllerBlock.RoomBlockEntity>>
            CLEANROOM_CONTROLLER_ENTITY = MiRegistries.BLOCK_ENTITIES.register("cleanroom_controller",
            () -> io.github.muxue1230.mi.platform.MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.room.CleanroomControllerBlock.RoomBlockEntity::new, CLEANROOM_CONTROLLER.get()));

    /** 带动画的模块共用一个方块实体（只在客户端转动画，不存数据）。 */
    public static final RegistryRef<net.minecraft.world.level.block.entity.BlockEntityType<io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity>>
            ANIMATED_MODULE_ENTITY = MiRegistries.BLOCK_ENTITIES.register("animated_module",
            () -> io.github.muxue1230.mi.platform.MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.module.AnimatedModuleBlock.ModuleBlockEntity::new,
                    AGITATOR.get(), LATHE.get(), MILLING_MACHINE.get(), DRILL_PRESS.get(), GRINDER.get()));

    /** 转子级共用一个方块实体（只在客户端转动画，不存数据）。 */
    public static final RegistryRef<net.minecraft.world.level.block.entity.BlockEntityType<io.github.muxue1230.mi.machines.module.TurbineRotorBlock.RotorBlockEntity>>
            TURBINE_ROTOR_ENTITY = MiRegistries.BLOCK_ENTITIES.register("turbine_rotor",
            () -> io.github.muxue1230.mi.platform.MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.module.TurbineRotorBlock.RotorBlockEntity::new,
                    TURBINE_ROTOR.get(), IRON_TURBINE_ROTOR.get()));

    /** 遗留占位方块：已删除内容经重映射表指到这里（不进创造物品栏）。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.world.LegacyPlaceholderBlock> LEGACY_PLACEHOLDER =
            MiRegistries.BLOCKS.register("legacy_placeholder", () -> new io.github.muxue1230.mi.machines.world.LegacyPlaceholderBlock(
                    BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_MAGENTA).strength(1f, 6f).sound(SoundType.STONE)));
    public static final RegistryRef<Item> LEGACY_PLACEHOLDER_ITEM =
            MiRegistries.ITEMS.register("legacy_placeholder", () -> new BlockItem(LEGACY_PLACEHOLDER.get(), new Item.Properties()));
    public static final RegistryRef<net.minecraft.world.level.block.entity.BlockEntityType<io.github.muxue1230.mi.machines.world.LegacyPlaceholderBlock.PlaceholderBlockEntity>>
            LEGACY_PLACEHOLDER_ENTITY = MiRegistries.BLOCK_ENTITIES.register("legacy_placeholder",
            () -> io.github.muxue1230.mi.platform.MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.world.LegacyPlaceholderBlock.PlaceholderBlockEntity::new, LEGACY_PLACEHOLDER.get()));

    // ---- 开发规格 v1 §4.5：逆向工程实验室与研究主题的成果 ----
    /** 分析能力：切片、显微、成分分析（合并取最大值，衍生模组可以注册更强的同名能力模块）。 */
    public static final StructureCapability SECTIONING =
            StructureCapability.register(io.github.muxue1230.mi.api.MiConstants.id("analysis/sectioning"), io.github.muxue1230.mi.api.capability.MergeRule.MAX);
    public static final StructureCapability MICROSCOPY =
            StructureCapability.register(io.github.muxue1230.mi.api.MiConstants.id("analysis/microscopy"), io.github.muxue1230.mi.api.capability.MergeRule.MAX);
    public static final StructureCapability SPECTROMETRY =
            StructureCapability.register(io.github.muxue1230.mi.api.MiConstants.id("analysis/spectrometry"), io.github.muxue1230.mi.api.capability.MergeRule.MAX);
    /** 逆向工程实验室（T5）：三台分析模块 + 洁净度 2，拆解下界之星、写成技术资料。 */
    public static final RegistryRef<ControllerBlock> REVERSE_ENGINEERING_LAB_CONTROLLER = controller("reverse_engineering_lab_controller");
    /** 精密切片台（金刚石线锯）、显微观察台（白光 LED + 石英透镜）、成分分析仪（铂电极）。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> SECTIONING_STAGE = module("sectioning_stage", Map.of(SECTIONING, 1L));
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> MICROSCOPY_STATION = module("microscopy_station", Map.of(MICROSCOPY, 1L));
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> SPECTROMETER = module("spectrometer", Map.of(SPECTROMETRY, 1L));
    /** 研究主题「高能量密度储能电芯」：储能站里每块算两块普通电池模块的容量。 */
    public static final RegistryRef<CasingBlock> HIGH_DENSITY_BATTERY_MODULE = casing("high_density_battery_module", MapColor.COLOR_LIGHT_GREEN, SoundType.METAL, 4f);
    /** 研究主题「大功率 IGBT 模块」：替换变换站的功率阀组，全换上时损耗减半。 */
    public static final RegistryRef<CasingBlock> IGBT_VALVE = casing("igbt_valve", MapColor.COLOR_LIGHT_GRAY, SoundType.METAL, 4f);
    /** 研究主题「五轴联动主轴」：装在机加工中心的工位槽里，一台顶两台铣床。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> FIVE_AXIS_SPINDLE =
            module("five_axis_spindle", Map.of(StructureCapability.operation(io.github.muxue1230.mi.api.MiConstants.id("milling")), 2L));

    /** 固定式采掘机组（M3）：控制器与模块化钻杆/截割头段。 */
    public static final RegistryRef<ControllerBlock> MINING_RIG_CONTROLLER = controller("mining_rig_controller");
    public static final RegistryRef<CasingBlock> MINING_DRILL_MODULE = casing("mining_drill_module", MapColor.COLOR_GRAY, SoundType.METAL, 5f);

    private MiBlocks() {}

    private static RegistryRef<ControllerBlock> controller(String name) {
        RegistryRef<ControllerBlock> ref = register(name, () -> new io.github.muxue1230.mi.machines.effect.MachineControllerBlock(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL).strength(5f, 6f).sound(SoundType.METAL).requiresCorrectToolForDrops(),
                io.github.muxue1230.mi.machines.effect.MachineEffects.of(name), name));
        ControllerBlock.track(ref);
        return ref;
    }

    static RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> operation(String name, String op) {
        return module(name, op(op));
    }

    private static Map<StructureCapability, Long> op(String op) {
        return Map.of(StructureCapability.operation(io.github.muxue1230.mi.api.MiConstants.id(op)), 1L);
    }

    /** 带动画的模块（机床、搅拌器）：实体模型，结构运行时刀具 / 桨叶按 rpm 转。 */
    static RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> animated(String name, Map<StructureCapability, Long> caps, float rpm) {
        return register(name, () -> new io.github.muxue1230.mi.machines.module.AnimatedModuleBlock(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL).strength(4f, 6f).sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion(),
                io.github.muxue1230.mi.api.MiConstants.id(name), caps, rpm));
    }

    static RegistryRef<io.github.muxue1230.mi.machines.module.MachineModuleBlock> module(String name, Map<StructureCapability, Long> caps) {
        return register(name, () -> new io.github.muxue1230.mi.machines.module.MachineModuleBlock(BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL).strength(4f, 6f).sound(SoundType.METAL).requiresCorrectToolForDrops(),
                io.github.muxue1230.mi.api.MiConstants.id(name), caps));
    }

    private static RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> ore(String name, float strength) {
        return register(name, () -> new io.github.muxue1230.mi.machines.world.GradedOreBlock(BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                .strength(strength, 3f).sound(SoundType.STONE).requiresCorrectToolForDrops()));
    }

    private static RegistryRef<io.github.muxue1230.mi.machines.world.GradedOreBlock> deepslateOre(String name, float strength) {
        return register(name, () -> new io.github.muxue1230.mi.machines.world.GradedOreBlock(BlockBehaviour.Properties.of().mapColor(MapColor.DEEPSLATE)
                .strength(strength, 3f).sound(SoundType.DEEPSLATE).requiresCorrectToolForDrops()));
    }

    private static RegistryRef<CasingBlock> casing(String name, MapColor color, SoundType sound, float strength) {
        return register(name, () -> new CasingBlock(BlockBehaviour.Properties.of().mapColor(color)
                .strength(strength, 6f).sound(sound).requiresCorrectToolForDrops()));
    }

    /** 转子级：静叶是方块模型，动叶由渲染器按 rpm 转（不是整格，不遮挡相邻方块）。 */
    private static RegistryRef<io.github.muxue1230.mi.machines.module.TurbineRotorBlock> rotor(String name, MapColor color, float strength, float rpm) {
        return register(name, () -> new io.github.muxue1230.mi.machines.module.TurbineRotorBlock(BlockBehaviour.Properties.of().mapColor(color)
                .strength(strength, 6f).sound(SoundType.METAL).requiresCorrectToolForDrops().noOcclusion(), rpm));
    }

    private static <B extends Block> RegistryRef<B> register(String name, Supplier<B> factory) {
        RegistryRef<B> block = MiRegistries.BLOCKS.register(name, factory);
        RegistryRef<BlockItem> item = MiRegistries.ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        MiRegistries.addToCreativeTab(item);
        return block;
    }

    public static void init() {
    }
}
