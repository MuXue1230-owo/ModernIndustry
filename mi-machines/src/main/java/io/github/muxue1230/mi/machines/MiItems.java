package io.github.muxue1230.mi.machines;

import io.github.muxue1230.mi.plc.bus.BoardBridge;
import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.machines.control.plc.PlcHardware;
import io.github.muxue1230.mi.machines.control.plc.PlcSpiItem;
import io.github.muxue1230.mi.plc.peripheral.Spi;
import io.github.muxue1230.mi.machines.control.plc.PlcNvramItem;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.control.plc.PlcUpsItem;
import io.github.muxue1230.mi.plc.runtime.RetainChip;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.world.item.Item;

/** 原料、中间品、副产物和手持工具（主规格 2.2）。 */
public final class MiItems {
    /** 焦炭：高炉的燃料兼还原剂，焦炉产出。 */
    public static final RegistryRef<Item> COKE = simple("coke");
    /** 焦炭粉：焙烧碳电极的原料。 */
    public static final RegistryRef<Item> COKE_DUST = simple("coke_dust");
    /** 铁精矿：选矿厂产出（磁铁矿 / 赤铁矿）。 */
    public static final RegistryRef<Item> IRON_CONCENTRATE = simple("iron_concentrate");
    /** 碎铁矿：颚式破碎机产出，进磨矿浮选。 */
    public static final RegistryRef<Item> CRUSHED_IRON_ORE = simple("crushed_iron_ore");
    /** 未分选铁矿浆：浮选缺水或缺药剂时只磨不选的产物，可以再送回浮选。 */
    public static final RegistryRef<Item> IRON_ORE_SLURRY = simple("iron_ore_slurry");
    /** 尾矿：浮选废料，以后做水泥、砖或进尾矿库。 */
    public static final RegistryRef<Item> TAILINGS = simple("tailings");
    /** 石英砂：铁矿浮选的伴生副产物。 */
    public static final RegistryRef<Item> QUARTZ_SAND = simple("quartz_sand");
    /** 灰渣：锅炉烧煤、焦炭的副产物，以后可制砖。 */
    public static final RegistryRef<Item> ASH = simple("ash");
    /** 钢渣：转炉副产物。 */
    public static final RegistryRef<Item> STEEL_SLAG = simple("steel_slag");
    /** 炉渣：高炉副产物，以后可做建材。 */
    public static final RegistryRef<Item> SLAG = simple("slag");
    /** 碳电极：电弧炉、铝电解槽消耗。 */
    public static final RegistryRef<Item> CARBON_ELECTRODE = simple("carbon_electrode");

    /** 碎铜矿：颚式破碎机产出，进浮选。 */
    public static final RegistryRef<Item> CRUSHED_COPPER_ORE = simple("crushed_copper_ore");
    /** 铜精矿：浮选产出，进铜锌冶炼炉。 */
    public static final RegistryRef<Item> COPPER_CONCENTRATE = simple("copper_concentrate");
    /** 粗铜阳极板：冶炼炉产出，电解精炼成高纯铜。 */
    public static final RegistryRef<Item> COPPER_ANODE = simple("copper_anode");
    /** 闪锌矿：锌矿石。 */
    public static final RegistryRef<Item> SPHALERITE = simple("sphalerite");
    /** 碎锌矿。 */
    public static final RegistryRef<Item> CRUSHED_ZINC_ORE = simple("crushed_zinc_ore");
    /** 锌精矿。 */
    public static final RegistryRef<Item> ZINC_CONCENTRATE = simple("zinc_concentrate");
    /** 锌焙砂：焙烧产出，浸出电积成高纯锌。 */
    public static final RegistryRef<Item> ZINC_CALCINE = simple("zinc_calcine");
    /** 铝土矿。 */
    public static final RegistryRef<Item> BAUXITE = simple("bauxite");
    /** 碎铝土矿。 */
    public static final RegistryRef<Item> CRUSHED_BAUXITE = simple("crushed_bauxite");
    /** 铝土精矿：洗矿产出，进氧化铝精炼厂。 */
    public static final RegistryRef<Item> BAUXITE_CONCENTRATE = simple("bauxite_concentrate");
    /** 氧化铝：拜耳法产出，铝电解原料。 */
    public static final RegistryRef<Item> ALUMINA = simple("alumina");
    /** 赤泥：拜耳法废渣，MVP 只能堆存。 */
    public static final RegistryRef<Item> RED_MUD = simple("red_mud");
    /** 氟石：合成冰晶石的氟源。 */
    public static final RegistryRef<Item> FLUORITE = simple("fluorite");
    /** 冰晶石：铝电解的电解质，熔化后加入电解槽。 */
    public static final RegistryRef<Item> CRYOLITE = simple("cryolite");
    /** 预焙碳阳极：焦炉产出，铝电解消耗。 */
    public static final RegistryRef<Item> CARBON_ANODE = simple("carbon_anode");
    /** 岩盐：溶成盐水做氯碱电解。 */
    public static final RegistryRef<Item> ROCK_SALT = simple("rock_salt");
    /** 钒钛渣：铁矿浮选的伴生副产物。 */
    public static final RegistryRef<Item> VANADIUM_TITANIUM_SLAG = simple("vanadium_titanium_slag");
    /** 浮选伴生副产物：黄铜矿 → 硫精矿（可焙烧制二氧化硫），闪锌矿 → 方铅精矿，铝土矿 → 镓渣（后两者留给后续时代）。 */
    public static final RegistryRef<Item> SULFUR_CONCENTRATE = simple("sulfur_concentrate");
    public static final RegistryRef<Item> GALENA_CONCENTRATE = simple("galena_concentrate");
    public static final RegistryRef<Item> GALLIUM_SLAG = simple("gallium_slag");
    /** 五氧化二钒：制酸塔催化剂。 */
    public static final RegistryRef<Item> VANADIUM_PENTOXIDE = simple("vanadium_pentoxide");

    // ---- 机加工 ----
    /** 高速钢刀具：机加工中心的耗损件（500 件换一把）。 */
    public static final RegistryRef<Item> HSS_TOOL = simple("hss_tool");
    /** 碳素工具钢刀具：高速钢之前的刀具，淬火后能装机床；在机加工中心里寿命只有高速钢的 1/4。 */
    public static final RegistryRef<Item> CARBON_TOOL_STEEL_TOOL = simple("carbon_tool_steel_tool");
    public static final RegistryRef<Item> MACHINED_SHAFT = simple("machined_shaft");
    public static final RegistryRef<Item> STEEL_BALL = simple("steel_ball");
    public static final RegistryRef<Item> BEARING = simple("bearing");
    public static final RegistryRef<Item> TURBINE_BLADE = simple("turbine_blade");
    public static final RegistryRef<Item> BOLT = simple("bolt");

    // ---- 装配 ----
    public static final RegistryRef<Item> MOTOR_HOUSING = simple("motor_housing");
    /** 电子：覆铜板（化学反应釜里蚀刻）、电子元件、控制板（装配线：焊接元件 → 焊接导线 → 检测）。 */
    public static final RegistryRef<Item> CIRCUIT_BOARD = simple("circuit_board");
    public static final RegistryRef<Item> ELECTRONIC_COMPONENT = simple("electronic_component");
    public static final RegistryRef<Item> CONTROL_BOARD = simple("control_board");
    public static final RegistryRef<Item> PUMP_CASING = simple("pump_casing");
    /** 电动机组件：装配线产品，用于抽油机、石化装置等后期设施。 */
    public static final RegistryRef<Item> MOTOR_ASSEMBLY = simple("motor_assembly");
    public static final RegistryRef<Item> PUMP_ASSEMBLY = simple("pump_assembly");

    // ---- 石化 ----
    /** 勘探仪：探测附近的地下油藏。 */
    /** 手持网络监视器：右键数据网络列出设备读数，潜行右键设施列出数据点。 */
    public static final RegistryRef<Item> NETWORK_MONITOR = register("network_monitor",
            () -> new io.github.muxue1230.mi.machines.control.NetworkMonitorItem(new Item.Properties().stacksTo(1)));
    public static final RegistryRef<Item> PROGRAM_CARD = register("program_card",
            () -> new io.github.muxue1230.mi.machines.control.ProgramCardItem(new Item.Properties().stacksTo(16)));
    public static final RegistryRef<Item> FACTORY_BLUEPRINT = register("factory_blueprint",
            () -> new io.github.muxue1230.mi.machines.blueprint.FactoryBlueprintItem(new Item.Properties()));
    public static final RegistryRef<Item> CONFIG_COPIER = register("config_copier",
            () -> new io.github.muxue1230.mi.machines.control.ConfigCopierItem(new Item.Properties()));
    public static final RegistryRef<Item> PROSPECTOR = register("prospector",
            () -> new io.github.muxue1230.mi.machines.world.ProspectorItem(new Item.Properties().stacksTo(1)));
    public static final RegistryRef<Item> POLYETHYLENE = simple("polyethylene");
    public static final RegistryRef<Item> POLYMERIZATION_CATALYST = simple("polymerization_catalyst");
    /** 合成橡胶：丁二烯在反应釜里聚合。 */
    public static final RegistryRef<Item> SYNTHETIC_RUBBER = simple("synthetic_rubber");

    // ---- T3 冶金：不锈钢与合金钢、直接还原 ----
    public static final RegistryRef<Item> CHROMITE = simple("chromite");
    public static final RegistryRef<Item> CRUSHED_CHROMITE = simple("crushed_chromite");
    /** 下界硫矿床的自然硫。 */
    public static final RegistryRef<Item> NATIVE_SULFUR = simple("native_sulfur");
    /** 末地铂族矿床的砷铂矿（铂族金属的加工在规格阶段 4）。 */
    public static final RegistryRef<Item> SPERRYLITE = simple("sperrylite");
    /** 高碳铬铁：电弧炉里铬铁矿 + 焦炭还原，不锈钢与合金钢的铬源。 */
    public static final RegistryRef<Item> FERROCHROME = simple("ferrochrome");
    public static final RegistryRef<Item> PENTLANDITE = simple("pentlandite");
    public static final RegistryRef<Item> CASSITERITE = simple("cassiterite");
    public static final RegistryRef<Item> MAGNETITE = simple("magnetite");
    public static final RegistryRef<Item> HEMATITE = simple("hematite");
    public static final RegistryRef<Item> CHALCOPYRITE = simple("chalcopyrite");
    public static final RegistryRef<Item> BITUMINOUS_COAL = simple("bituminous_coal");
    public static final RegistryRef<Item> CRUSHED_TIN_ORE = simple("crushed_tin_ore");
    public static final RegistryRef<Item> DRAWING_DIE = simple("drawing_die");
    public static final RegistryRef<Item> MIXED_SCRAP = simple("mixed_scrap");
    public static final RegistryRef<Item> NONFERROUS_SCRAP = simple("nonferrous_scrap");
    public static final RegistryRef<Item> EAF_DUST = simple("eaf_dust");
    public static final RegistryRef<Item> CRUSHED_NICKEL_ORE = simple("crushed_nickel_ore");
    public static final RegistryRef<Item> NICKEL_CONCENTRATE = simple("nickel_concentrate");
    /** 海绵铁（直接还原铁）：直接还原竖炉用天然气还原铁精矿，送电弧炉炼钢。 */
    public static final RegistryRef<Item> SPONGE_IRON = simple("sponge_iron");

    // ---- T4 电子：硅 → 单晶 → 晶圆 → 集成电路 ----
    /** 工业硅：电弧炉里石英砂 + 焦炭还原。 */
    public static final RegistryRef<Item> METALLURGICAL_SILICON = simple("metallurgical_silicon");
    /** 多晶硅（电子级）：三氯氢硅在反应釜里氢还原（西门子法）。 */
    public static final RegistryRef<Item> POLYSILICON = simple("polysilicon");
    /** 单晶硅棒：单晶炉直拉。 */
    public static final RegistryRef<Item> SILICON_BOULE = simple("silicon_boule");
    public static final RegistryRef<Item> SILICON_WAFER = simple("silicon_wafer");
    public static final RegistryRef<Item> INTEGRATED_CIRCUIT = simple("integrated_circuit");
    /** 高级控制板：集成电路 + 元件，PLC、工厂中控用。 */
    public static final RegistryRef<Item> ADVANCED_CONTROL_BOARD = simple("advanced_control_board");

    // ---- T5：高温合金、精密铸造、超导 ----
    /** 陶瓷型壳：精密铸造（熔模铸造）的一次性模壳。 */
    public static final RegistryRef<Item> CERAMIC_SHELL = simple("ceramic_shell");
    /** 高温合金透平叶片：精密铸造出，燃气轮机叶片。 */
    public static final RegistryRef<Item> SUPERALLOY_TURBINE_BLADE = simple("superalloy_turbine_blade");
    /** 海绵钛：四氯化钛用铝热还原。 */
    public static final RegistryRef<Item> TITANIUM_SPONGE = simple("titanium_sponge");
    /** 钛锡超导线：超导电缆的芯线。 */
    public static final RegistryRef<Item> SUPERCONDUCTING_WIRE = simple("superconducting_wire");

    // ---- 产出回流（难度曲线规格 4.3）：副产物和闲置材料的下游 ----
    /** 矿渣粉：高炉炉渣在颚式破碎机里磨细。 */
    public static final RegistryRef<Item> SLAG_POWDER = simple("slag_powder");
    /** 矿渣水泥：矿渣粉 + 石灰石（或粉煤灰）在砖砌熔炉里烧成；和沙、沙砾做混凝土粉。 */
    public static final RegistryRef<Item> CEMENT = simple("cement");
    /** 聚丙烯粒：丙烯聚合，拉拔成丙纶线。 */
    public static final RegistryRef<Item> POLYPROPYLENE = simple("polypropylene");
    /** 铅锭：方铅精矿 + 焦炭在铜锌冶炼厂火法炼铅，挂 c:ingots/lead，别的模组的铅也通用。 */
    public static final RegistryRef<Item> LEAD_INGOT = simple("lead_ingot");
    /** 镓：氧化铝厂的镓渣碱液电解回收。 */
    public static final RegistryRef<Item> GALLIUM = simple("gallium");
    /** 镀锌钢板：钢板热浸镀锌。 */
    public static final RegistryRef<Item> GALVANIZED_STEEL_PLATE = simple("galvanized_steel_plate");
    /** 青铜轴瓦：滑动轴承，替代滚动轴承。 */
    public static final RegistryRef<Item> BRONZE_BUSHING = simple("bronze_bushing");

    // ---- 原版材料进 Core 时代（难度曲线规格 4.4） ----
    /** 岩棉：玄武岩电弧炉熔融离心成纤维；T3 高温设施的保温层。 */
    public static final RegistryRef<Item> ROCK_WOOL = simple("rock_wool");
    /** 熔融石英坩埚：下界石英电弧炉熔制，单晶炉每拉一根硅棒消耗一个。 */
    public static final RegistryRef<Item> QUARTZ_CRUCIBLE = simple("quartz_crucible");
    /** 金刚石粉：钻石或工业金刚石破碎。 */
    public static final RegistryRef<Item> DIAMOND_DUST = simple("diamond_dust");
    /** 金刚石线锯：钢丝电镀金刚石粉，硅棒切片用，每根硅棒消耗一卷。 */
    public static final RegistryRef<Item> DIAMOND_WIRE = simple("diamond_wire");
    /** 金键合线：拉拔机拉金丝，集成电路封装用。 */
    public static final RegistryRef<Item> GOLD_BONDING_WIRE = simple("gold_bonding_wire");
    /** 铂族冰铜：砷铂矿焙烧熔炼，铂、铑、铱都在里面。 */
    public static final RegistryRef<Item> PGM_MATTE = simple("pgm_matte");
    /** 铂铑热电偶（B 型）：1300 °C 以上测温。 */
    public static final RegistryRef<Item> PT_RH_THERMOCOUPLE = simple("pt_rh_thermocouple");
    /** 石墨：焦炭在电弧炉里石墨化（艾奇逊法）。 */
    public static final RegistryRef<Item> GRAPHITE = simple("graphite");
    /** 铁镍触媒：高温高压合成金刚石的溶剂触媒。 */
    public static final RegistryRef<Item> FE_NI_CATALYST = simple("fe_ni_catalyst");
    /** 工业金刚石：六面顶压机高温高压合成，不是原版钻石。 */
    public static final RegistryRef<Item> INDUSTRIAL_DIAMOND = simple("industrial_diamond");
    // 原版虚构材料的现实化（难度曲线规格 4.4）：远古残骸 = 钨矿，下界合金 = 钨基触头，荧石 = 荧光粉
    public static final RegistryRef<Item> CRUSHED_WOLFRAMITE = simple("crushed_wolframite");
    public static final RegistryRef<Item> TUNGSTEN_CONCENTRATE = simple("tungsten_concentrate");
    public static final RegistryRef<Item> AMMONIUM_PARATUNGSTATE = simple("ammonium_paratungstate");
    public static final RegistryRef<Item> TUNGSTEN_OXIDE = simple("tungsten_oxide");
    public static final RegistryRef<Item> TUNGSTEN_CARBIDE_DUST = simple("tungsten_carbide_dust");
    public static final RegistryRef<Item> CARBIDE_TOOL = simple("carbide_tool");
    public static final RegistryRef<Item> CARBIDE_DRAWING_DIE = simple("carbide_drawing_die");
    public static final RegistryRef<Item> ARC_CONTACT = simple("arc_contact");
    public static final RegistryRef<Item> GAN_LED_CHIP = simple("gan_led_chip");
    public static final RegistryRef<Item> WHITE_LED = simple("white_led");
    public static final RegistryRef<Item> THERMOELECTRIC_LEG = simple("thermoelectric_leg");
    /** 末影频率基准（规格 4.4 末影珍珠 = 恒温晶振 / 原子钟一类的高稳频率基准）：做 PMU 和微波中继。 */
    public static final RegistryRef<Item> FREQUENCY_REFERENCE = simple("frequency_reference");
    /** 下界石英透镜：显微观察台的物镜。 */
    public static final RegistryRef<Item> QUARTZ_LENS = simple("quartz_lens");
    /** 技术资料（开发规格 v1 §4.5）：带研究主题，是一批高科技配方的不消耗输入。 */
    public static final RegistryRef<Item> TECHNICAL_DOSSIER = register("technical_dossier",
            () -> new io.github.muxue1230.mi.machines.research.TechnicalDossierItem(new Item.Properties().stacksTo(16)
                    .rarity(net.minecraft.world.item.Rarity.RARE)));
    /** 研究主题「高速数据处理器」：装进可编程控制器，每周期指令预算翻倍。 */
    public static final RegistryRef<Item> HIGH_SPEED_PROCESSOR = cpu("high_speed_processor", PlcHardware.CPU_CISC_2);
    /** 矿床勘探笔记（开发规格 v1 §4.7）：废弃矿井箱子里的旧笔记，读一次告诉你附近矿床的大致方向。 */
    public static final RegistryRef<Item> DEPOSIT_SURVEY_NOTE = register("deposit_survey_note",
            () -> new io.github.muxue1230.mi.machines.world.DepositSurveyNoteItem(new Item.Properties().stacksTo(16)));

    /** 不合格合金锭（主规格 2.5）：带成分，只能回炉。 */
    public static final RegistryRef<Item> OFF_SPEC_ALLOY = register("off_spec_alloy",
            () -> new io.github.muxue1230.mi.machines.item.OffSpecAlloyItem(new Item.Properties()));

    /** 易损钢件换下的废件（D03）：进电弧炉 / 转炉当废钢回炉。 */
    public static final RegistryRef<Item> WORN_JAW_PLATE = simple("worn_jaw_plate");
    public static final RegistryRef<Item> WORN_MACHINING_TOOL = simple("worn_machining_tool");
    public static final RegistryRef<Item> WORN_DRAWING_DIE = simple("worn_drawing_die");
    public static final RegistryRef<Item> WORN_ROLL = simple("worn_roll");
    public static final RegistryRef<Item> WORN_TURBINE_BLADE = simple("worn_turbine_blade");
    /** 固定式采掘机组截齿及废件（M3）。 */
    public static final RegistryRef<Item> CUTTER_PICK = simple("cutter_pick");
    public static final RegistryRef<Item> CARBIDE_CUTTER_PICK = simple("carbide_cutter_pick");
    public static final RegistryRef<Item> WORN_CUTTER_PICK = simple("worn_cutter_pick");

    /** PLC 硬件部件体系（M5b / D17–D20 / D27–D29）：ROM I–IV、RAM I–III、通用/RISC/CISC CPU。 */
    public static final RegistryRef<Item> ROM_1 = register("rom_1", () -> new PlcRomItem(
            PlcHardware.ROM_1, new Item.Properties()));
    public static final RegistryRef<Item> ROM_2 = register("rom_2", () -> new PlcRomItem(
            PlcHardware.ROM_2, new Item.Properties()));
    public static final RegistryRef<Item> ROM_3 = register("rom_3", () -> new PlcRomItem(
            PlcHardware.ROM_3, new Item.Properties()));
    public static final RegistryRef<Item> ROM_4 = register("rom_4", () -> new PlcRomItem(
            PlcHardware.ROM_4, new Item.Properties()));

    public static final RegistryRef<Item> ROM_5 = register("rom_5", () -> new PlcRomItem(PlcHardware.ROM_5, new Item.Properties()));
    public static final RegistryRef<Item> RAM_32 = ram("ram_32", PlcHardware.RAM_32);
    public static final RegistryRef<Item> RAM_128 = ram("ram_128", PlcHardware.RAM_128);
    public static final RegistryRef<Item> SPI_ANALOG_CARD = register("spi_analog_card", () -> new PlcSpiItem("spi_analog_card", Spi.ADC_PWM));
    public static final RegistryRef<Item> SPI_HID_CARD = register("spi_hid_card", () -> new PlcSpiItem("spi_hid_card", Spi.HID));
    public static final RegistryRef<Item> NETWORK_CARD = register("network_card", () -> new PlcSpiItem("network_card", Spi.NETWORK));
    public static final RegistryRef<Item> FAST_NETWORK_CARD = register("fast_network_card", () -> new PlcSpiItem("fast_network_card", Spi.FAST_NETWORK));
    public static final RegistryRef<Item> PLC_BACKPLANE = simple("plc_backplane");
    public static final RegistryRef<Item> PLC_UPS = register("plc_ups", PlcUpsItem::new);
    public static final RegistryRef<Item> EEPROM_1 = register("eeprom_1", () -> new PlcNvramItem(RetainChip.Kind.EEPROM, 1));
    public static final RegistryRef<Item> EEPROM_2 = register("eeprom_2", () -> new PlcNvramItem(RetainChip.Kind.EEPROM, 2));
    public static final RegistryRef<Item> EEPROM_4 = register("eeprom_4", () -> new PlcNvramItem(RetainChip.Kind.EEPROM, 4));
    public static final RegistryRef<Item> EEPROM_8 = register("eeprom_8", () -> new PlcNvramItem(RetainChip.Kind.EEPROM, 8));
    public static final RegistryRef<Item> FRAM_1 = register("fram_1", () -> new PlcNvramItem(RetainChip.Kind.FRAM, 1));
    public static final RegistryRef<Item> FRAM_2 = register("fram_2", () -> new PlcNvramItem(RetainChip.Kind.FRAM, 2));
    public static final RegistryRef<Item> FRAM_4 = register("fram_4", () -> new PlcNvramItem(RetainChip.Kind.FRAM, 4));
    public static final RegistryRef<Item> FRAM_8 = register("fram_8", () -> new PlcNvramItem(RetainChip.Kind.FRAM, 8));
    public static final RegistryRef<Item> RAM_1 = ram("ram_1", PlcHardware.RAM_1);
    public static final RegistryRef<Item> RAM_2 = ram("ram_2", PlcHardware.RAM_2);
    public static final RegistryRef<Item> RAM_3 = ram("ram_3", PlcHardware.RAM_3);
    public static final RegistryRef<Item> RAM_1M = ram("ram_1m", PlcHardware.RAM_1M);
    public static final RegistryRef<Item> RAM_8M = ram("ram_8m", PlcHardware.RAM_8M);
    public static final RegistryRef<Item> RAM_64M = ram("ram_64m", PlcHardware.RAM_64M);

    public static final RegistryRef<Item> CPU_1 = cpu("cpu_1", PlcHardware.CPU_RISC_1);
    public static final RegistryRef<Item> RISC_CPU_2 = cpu("risc_cpu_2", PlcHardware.CPU_RISC_2);
    public static final RegistryRef<Item> CISC_CPU_3 = cpu("cisc_cpu_3", PlcHardware.CPU_CISC_3);
    public static final RegistryRef<Item> RISC_CPU_3 = cpu("risc_cpu_3", PlcHardware.CPU_RISC_3);

    private MiItems() {}

    private static RegistryRef<Item> ram(String name, PlcHardware.RamSpec spec) {
        return register(name, () -> new Item(new Item.Properties().stacksTo(16)) {
            @Override
            public void appendHoverText(net.minecraft.world.item.ItemStack stack, TooltipContext ctx, java.util.List<net.minecraft.network.chat.Component> tip, net.minecraft.world.item.TooltipFlag flag) {
                tip.add(net.minecraft.network.chat.Component.translatable("mi.plc.ram.tip",
                        spec.bytes(), spec.maxTasks(), BoardBridge.memoryHz(spec.bytes()) / 1_000_000)
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        });
    }

    private static RegistryRef<Item> cpu(String name, PlcHardware.CpuSpec spec) {
        var model = io.github.muxue1230.mi.plc.profile.CpuModel.fromItem(name);
        int maximum = BoardBridge.maximum(model.hardware.bits());
        String rated = String.format(java.util.Locale.ROOT, "%.1f", model.ratedHz() / 1e6);
        String peak = String.format(java.util.Locale.ROOT, "%.2f", model.defaults().watts(1, 1, maximum) / 1000);
        return register(name, () -> new Item(new Item.Properties().stacksTo(16)) {
            @Override
            public void appendHoverText(net.minecraft.world.item.ItemStack stack, TooltipContext ctx, java.util.List<net.minecraft.network.chat.Component> tip, net.minecraft.world.item.TooltipFlag flag) {
                tip.add(net.minecraft.network.chat.Component.translatable("mi.plc.cpu.tip",
                        spec.isa().id.toUpperCase(java.util.Locale.ROOT), spec.plcBudget(), spec.centralBudget(),
                        String.format(java.util.Locale.ROOT, "%.1f", spec.idleWatts() / 1000.0),
                        String.format(java.util.Locale.ROOT, "%.1f", spec.fullWatts() / 1000.0),
                        maximum / 1_000_000)
                        .withStyle(net.minecraft.ChatFormatting.GRAY));
                tip.add(net.minecraft.network.chat.Component.translatable("mi.plc.cpu.rated", rated, peak)
                        .withStyle(net.minecraft.ChatFormatting.DARK_AQUA));
            }
        });
    }

    private static RegistryRef<Item> register(String name, java.util.function.Supplier<Item> factory) {
        RegistryRef<Item> ref = MiRegistries.ITEMS.register(name, factory);
        MiRegistries.addToCreativeTab(ref);
        return ref;
    }

    private static RegistryRef<Item> simple(String name) {
        RegistryRef<Item> ref = MiRegistries.ITEMS.register(name, () -> new Item(new Item.Properties()));
        MiRegistries.addToCreativeTab(ref);
        return ref;
    }

    public static void init() {
    }
}
