package io.github.muxue1230.mi.machines;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.api.multiblock.PortRole;
import io.github.muxue1230.mi.api.multiblock.PortType;
import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.machines.power.ChunkLoaderBlock;
import io.github.muxue1230.mi.machines.power.EnergyStorageBlock;
import io.github.muxue1230.mi.machines.power.HeaterBlock;
import io.github.muxue1230.mi.machines.power.AirBlowerBlock;
import io.github.muxue1230.mi.machines.power.ConversionCabinetBlock;
import io.github.muxue1230.mi.machines.power.GearboxBlock;
import io.github.muxue1230.mi.machines.power.WaterPumpBlock;
import io.github.muxue1230.mi.machines.power.GasCompressorBlock;
import io.github.muxue1230.mi.machines.power.HeatTracedPipeBlock;
import io.github.muxue1230.mi.machines.power.CreativeSourceBlock;
import io.github.muxue1230.mi.machines.power.ElectricMotorBlock;
import io.github.muxue1230.mi.machines.power.LineBlock;
import io.github.muxue1230.mi.machines.power.ServiceLineBlock;
import io.github.muxue1230.mi.machines.power.ServiceAssembly;
import io.github.muxue1230.mi.machines.power.ShaftBlock;
import io.github.muxue1230.mi.machines.power.EnergyPortBlock;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

import java.util.function.Supplier;

/** 能源口与创造模式能源。 */
public final class MiPower {
    public static final RegistryRef<net.minecraft.world.item.crafting.RecipeSerializer<ServiceAssembly>> SERVICE_ASSEMBLY =
            MiRegistries.RECIPE_SERIALIZERS.register("service_assembly", ServiceAssembly.Serializer::new);

    /** LV 电能输入口：缓冲 1 秒的 LV 回路上限（32 kJ）。 */
    public static final RegistryRef<EnergyPortBlock> LV_ENERGY_PORT = port("lv_energy_port", PortType.ENERGY, PortRole.CONSUME,
            EnergyMedium.ELECTRIC, VoltageTier.LV, VoltageTier.LV.lineCapacity());
    /** LV 电能输出口（变电站出线）。 */
    public static final RegistryRef<EnergyPortBlock> LV_ENERGY_OUTPUT_PORT = port("lv_energy_output_port", PortType.ENERGY, PortRole.PRODUCE,
            EnergyMedium.ELECTRIC, VoltageTier.LV, VoltageTier.LV.lineCapacity());
    /** MV 电能输入口：缓冲 1 秒的 MV 回路上限（1 MJ）。 */
    public static final RegistryRef<EnergyPortBlock> MV_ENERGY_PORT = port("mv_energy_port", PortType.ENERGY, PortRole.CONSUME,
            EnergyMedium.ELECTRIC, VoltageTier.MV, VoltageTier.MV.lineCapacity());
    /** MV 电能输出口（汽轮发电机组）。 */
    public static final RegistryRef<EnergyPortBlock> MV_ENERGY_OUTPUT_PORT = port("mv_energy_output_port", PortType.ENERGY, PortRole.PRODUCE,
            EnergyMedium.ELECTRIC, VoltageTier.MV, VoltageTier.MV.lineCapacity());
    /** HV 电能输入口：缓冲 1 秒的 HV 回路上限（20 MJ）。 */
    public static final RegistryRef<EnergyPortBlock> HV_ENERGY_PORT = port("hv_energy_port", PortType.ENERGY, PortRole.CONSUME,
            EnergyMedium.ELECTRIC, VoltageTier.HV, VoltageTier.HV.lineCapacity());
    /** HV 电能输出口（高压变电站出线）。 */
    public static final RegistryRef<EnergyPortBlock> HV_ENERGY_OUTPUT_PORT = port("hv_energy_output_port", PortType.ENERGY, PortRole.PRODUCE,
            EnergyMedium.ELECTRIC, VoltageTier.HV, VoltageTier.HV.lineCapacity());
    /** EHV 电能口：缓冲 1 秒的 EHV 回路上限（200 MJ）。 */
    public static final RegistryRef<EnergyPortBlock> EHV_ENERGY_PORT = port("ehv_energy_port", PortType.ENERGY, PortRole.CONSUME,
            EnergyMedium.ELECTRIC, VoltageTier.EHV, VoltageTier.EHV.lineCapacity());
    public static final RegistryRef<EnergyPortBlock> EHV_ENERGY_OUTPUT_PORT = port("ehv_energy_output_port", PortType.ENERGY, PortRole.PRODUCE,
            EnergyMedium.ELECTRIC, VoltageTier.EHV, VoltageTier.EHV.lineCapacity());
    /** 机械轴口：缓冲 20 kJ，记录转速。 */
    public static final RegistryRef<EnergyPortBlock> SHAFT_PORT = port("shaft_port", PortType.SHAFT, PortRole.CONSUME,
            EnergyMedium.MECHANICAL, null, 20_000);
    /** UHV 电能口：缓冲 1 秒的 UHV 回路上限（1 GJ）。 */
    public static final RegistryRef<EnergyPortBlock> UHV_ENERGY_PORT = port("uhv_energy_port", PortType.ENERGY, PortRole.CONSUME,
            EnergyMedium.ELECTRIC, VoltageTier.UHV, VoltageTier.UHV.lineCapacity());
    public static final RegistryRef<EnergyPortBlock> UHV_ENERGY_OUTPUT_PORT = port("uhv_energy_output_port", PortType.ENERGY, PortRole.PRODUCE,
            EnergyMedium.ELECTRIC, VoltageTier.UHV, VoltageTier.UHV.lineCapacity());
    /** 热口：从热管网络取热，供炉子、锅炉加热（与燃料、电加热叠加，先用热口）。 */
    public static final RegistryRef<EnergyPortBlock> HEAT_PORT = port("heat_port", PortType.HEAT, PortRole.CONSUME,
            EnergyMedium.HEAT, null, 2_000_000);
    /** 机械轴输出口（汽轮机直接输出轴功）。 */
    public static final RegistryRef<EnergyPortBlock> SHAFT_OUTPUT_PORT = port("shaft_output_port", PortType.SHAFT, PortRole.PRODUCE,
            EnergyMedium.MECHANICAL, null, 1_000_000);

    /** LV 铜电缆：每格 0.8 mΩ。 */
    public static final RegistryRef<LineBlock> LV_CABLE = register("lv_cable", () -> new ServiceLineBlock(lineProps(),
            EnergyMedium.ELECTRIC, VoltageTier.LV, 0.0008), Rarity.COMMON);
    /** MV 铜电缆：每格 0.5 mΩ。 */
    public static final RegistryRef<LineBlock> MV_CABLE = register("mv_cable", () -> new ServiceLineBlock(lineProps(),
            EnergyMedium.ELECTRIC, VoltageTier.MV, 0.0005), Rarity.COMMON);
    /** HV 铝芯钢绞线：每格 0.2 mΩ（110 kV 下电流小，远距离损耗低）。 */
    public static final RegistryRef<LineBlock> HV_CABLE = register("hv_cable", () -> new ServiceLineBlock(lineProps(),
            EnergyMedium.ELECTRIC, VoltageTier.HV, 0.0002), Rarity.COMMON);
    /** EHV 分裂导线：每格 0.05 mΩ。 */
    public static final RegistryRef<LineBlock> EHV_CABLE = register("ehv_cable", () -> new ServiceLineBlock(lineProps(),
            EnergyMedium.ELECTRIC, VoltageTier.EHV, 0.00005), Rarity.UNCOMMON);
    /** UHV 特高压导线（八分裂）：每格 0.02 mΩ。 */
    public static final RegistryRef<LineBlock> UHV_CABLE = register("uhv_cable", () -> new ServiceLineBlock(lineProps(),
            EnergyMedium.ELECTRIC, VoltageTier.UHV, 0.00002), Rarity.RARE);
    /** 热管：保温钢管里走导热油，每格散失 0.2%（最多一半）。 */
    public static final RegistryRef<LineBlock> HEAT_PIPE = register("heat_pipe", () -> new ServiceLineBlock(lineProps(),
            EnergyMedium.HEAT, null, 0.002), Rarity.COMMON);
    /** EHV 超导电缆：零电阻。 */
    public static final RegistryRef<LineBlock> SUPERCONDUCTING_CABLE = register("superconducting_cable", () -> new LineBlock(lineProps(),
            EnergyMedium.ELECTRIC, VoltageTier.EHV, 0), Rarity.RARE);
    /** 传动轴：沿轴向连接，同一网络共享转速。 */
    public static final RegistryRef<ShaftBlock> SHAFT = register("shaft", () -> new ShaftBlock(lineProps()), Rarity.COMMON);
    /** 电动机：LV 电 → 120 rpm 轴功，额定 10 kW。 */
    public static final RegistryRef<ElectricMotorBlock> ELECTRIC_MOTOR = register("electric_motor",
            () -> new ElectricMotorBlock(props().noOcclusion()), Rarity.COMMON);

    /** 水车：轮子四周流过的水按切线方向推轮子，每格 500 W（最多 4 格 2 kW），60 rpm 轴功。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.power.WaterWheelBlock> WATER_WHEEL = register("water_wheel",
            () -> new io.github.muxue1230.mi.machines.power.WaterWheelBlock(props().noOcclusion()), Rarity.COMMON);
    /** 大水车：轮径 3 格，扫过的一圈 8 格里流水按切线方向推，每格 750 W（最多 6 kW），60 rpm 轴功。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.power.WaterWheelBlock> LARGE_WATER_WHEEL = register("large_water_wheel",
            () -> new io.github.muxue1230.mi.machines.power.WaterWheelBlock(props().noOcclusion(), true), Rarity.UNCOMMON);

    /** 鼓风机：LV 8 kW → 200 mB/s 压缩空气，供转炉。 */
    public static final RegistryRef<AirBlowerBlock> AIR_BLOWER = register("air_blower",
            () -> new AirBlowerBlock(props().noOcclusion()), Rarity.COMMON);

    /** 水泵：贴着水源，LV 4 kW → 1000 mB/s 冷水。 */
    public static final RegistryRef<WaterPumpBlock> WATER_PUMP = register("water_pump",
            () -> new WaterPumpBlock(props().noOcclusion()), Rarity.COMMON);
    /** 海水泵：同水泵，只在海洋、海滩群系工作，抽海水。 */
    public static final RegistryRef<WaterPumpBlock> SEAWATER_PUMP = register("seawater_pump",
            () -> new WaterPumpBlock(props().noOcclusion(), true), Rarity.COMMON);
    /** 气体压缩机：MV 100 kW，背面进低压气体，正面出 2–250 bar 高压气体。 */
    public static final RegistryRef<GasCompressorBlock> GAS_COMPRESSOR = register("gas_compressor",
            () -> new GasCompressorBlock(props().noOcclusion()), Rarity.UNCOMMON);
    /** 储能：飞轮（机械）、超级电容（LV / MV）。 */
    public static final RegistryRef<EnergyStorageBlock> FLYWHEEL = register("flywheel",
            () -> new io.github.muxue1230.mi.machines.power.FlywheelBlock(props().noOcclusion(), EnergyStorageBlock.FLYWHEEL), Rarity.UNCOMMON);
    public static final RegistryRef<EnergyStorageBlock> LV_SUPERCAPACITOR = register("lv_supercapacitor",
            () -> new EnergyStorageBlock(props(), EnergyStorageBlock.LV_SUPERCAPACITOR), Rarity.COMMON);
    public static final RegistryRef<EnergyStorageBlock> MV_SUPERCAPACITOR = register("mv_supercapacitor",
            () -> new EnergyStorageBlock(props(), EnergyStorageBlock.MV_SUPERCAPACITOR), Rarity.UNCOMMON);
    /** 热网热源：电加热器（MV 200 kW）、燃烧加热器（50 kW）。 */
    public static final RegistryRef<HeaterBlock> ELECTRIC_HEATER = register("electric_heater",
            () -> new HeaterBlock(props(), true), Rarity.COMMON);
    public static final RegistryRef<HeaterBlock> COMBUSTION_HEATER = register("combustion_heater",
            () -> new HeaterBlock(props(), false), Rarity.COMMON);
    /** 工业区块加载器：LV 2 kW，让周围 3×3 区块常驻。 */
    public static final RegistryRef<ChunkLoaderBlock> CHUNK_LOADER = register("chunk_loader",
            () -> new ChunkLoaderBlock(props()), Rarity.UNCOMMON);
    /** 工业 LED 灯：LV 100 W，有电时亮度 15。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.power.LedLampBlock> LED_LAMP = register("industrial_led_lamp",
            () -> new io.github.muxue1230.mi.machines.power.LedLampBlock(props().strength(2f, 6f).sound(SoundType.GLASS)), Rarity.COMMON);
    /** 温差发电模块：贴在高温设施外壁或热流体口上，把废热按 6% 转成直流 LV。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.power.ThermoelectricBlock> THERMOELECTRIC = register("thermoelectric_generator",
            () -> new io.github.muxue1230.mi.machines.power.ThermoelectricBlock(props()), Rarity.UNCOMMON);
    /** 自动建造机：LV，从贴着的容器取方块，补齐贴着的控制器的结构。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.power.AutoBuilderBlock> AUTO_BUILDER = register("auto_builder",
            () -> new io.github.muxue1230.mi.machines.power.AutoBuilderBlock(props()), Rarity.UNCOMMON);
    /** 齿轮箱：背面进、正面出，扳手切换变速比。 */
    public static final RegistryRef<GearboxBlock> GEARBOX = register("gearbox",
            () -> new GearboxBlock(props().noOcclusion()), Rarity.COMMON);

    /** 电伴热保温钢管：每格 LV 100 W 补偿散热。 */
    public static final RegistryRef<HeatTracedPipeBlock> HEAT_TRACED_FLUID_PIPE = register("heat_traced_fluid_pipe",
            () -> new HeatTracedPipeBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(2f, 6f)
                    .sound(SoundType.COPPER).noOcclusion()), Rarity.COMMON);

    /** 并网变流器：MI 电网 ↔ 外部能量（FE），有损。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.power.GridTieConverterBlock> GRID_TIE_CONVERTER = register("grid_tie_converter",
            () -> new io.github.muxue1230.mi.machines.power.GridTieConverterBlock(props()), Rarity.COMMON);

    /** LV 变换柜（主规格 4.6）：整流柜、逆变柜（跟网）、直流发电机。 */
    public static final RegistryRef<ConversionCabinetBlock> RECTIFIER_CABINET = register("rectifier_cabinet",
            () -> new ConversionCabinetBlock(props().noOcclusion(), ConversionCabinetBlock.Kind.RECTIFIER), Rarity.COMMON);
    public static final RegistryRef<ConversionCabinetBlock> INVERTER_CABINET = register("inverter_cabinet",
            () -> new ConversionCabinetBlock(props().noOcclusion(), ConversionCabinetBlock.Kind.INVERTER), Rarity.COMMON);
    public static final RegistryRef<ConversionCabinetBlock> DC_GENERATOR = register("dc_generator",
            () -> new ConversionCabinetBlock(props().noOcclusion(), ConversionCabinetBlock.Kind.DC_GENERATOR), Rarity.COMMON);

    /** 同步表（主规格 4.6）：贴在断路器旁。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.power.SynchroscopeBlock> SYNCHROSCOPE = register("synchroscope",
            () -> new io.github.muxue1230.mi.machines.power.SynchroscopeBlock(props().noOcclusion()
                    .lightLevel(st -> st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT) ? 6 : 0)), Rarity.COMMON);
    /** 同步相量测量装置 PMU：贴在交流线路上，按全世界共用的时间基准量本电网的绝对相角。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.power.PmuBlock> PMU = register("phasor_measurement_unit",
            () -> new io.github.muxue1230.mi.machines.power.PmuBlock(props().noOcclusion()), Rarity.UNCOMMON);

    public static final RegistryRef<CreativeSourceBlock> CREATIVE_MOTOR = register("creative_motor",
            () -> new CreativeSourceBlock(props().noOcclusion(), EnergyMedium.MECHANICAL, 120), Rarity.EPIC);
    public static final RegistryRef<CreativeSourceBlock> CREATIVE_GENERATOR = register("creative_generator",
            () -> new CreativeSourceBlock(props().noOcclusion(), EnergyMedium.ELECTRIC, 0), Rarity.EPIC);

    public static final RegistryRef<BlockEntityType<EnergyPortBlockEntity>> ENERGY_PORT_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("energy_port", () -> MiPlatform.get().createBlockEntityType(
                    EnergyPortBlockEntity::new, LV_ENERGY_PORT.get(), LV_ENERGY_OUTPUT_PORT.get(),
                    MV_ENERGY_PORT.get(), MV_ENERGY_OUTPUT_PORT.get(), HV_ENERGY_PORT.get(), HV_ENERGY_OUTPUT_PORT.get(), EHV_ENERGY_PORT.get(), EHV_ENERGY_OUTPUT_PORT.get(), UHV_ENERGY_PORT.get(), UHV_ENERGY_OUTPUT_PORT.get(), HEAT_PORT.get(), SHAFT_PORT.get(), SHAFT_OUTPUT_PORT.get()));
    public static final RegistryRef<BlockEntityType<ServiceLineBlock.Section>> LINE_SECTION =
            MiRegistries.BLOCK_ENTITIES.register("line_section", () -> MiPlatform.get().createBlockEntityType(
                    ServiceLineBlock.Section::new, LV_CABLE.get(), MV_CABLE.get(), HV_CABLE.get(),
                    EHV_CABLE.get(), UHV_CABLE.get(), HEAT_PIPE.get()));
    public static final RegistryRef<BlockEntityType<ShaftBlock.ShaftBlockEntity>> SHAFT_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("shaft", () -> MiPlatform.get().createBlockEntityType(ShaftBlock.ShaftBlockEntity::new, SHAFT.get()));
    public static final RegistryRef<BlockEntityType<ElectricMotorBlock.MotorBlockEntity>> MOTOR_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("electric_motor", () -> MiPlatform.get().createBlockEntityType(
                    ElectricMotorBlock.MotorBlockEntity::new, ELECTRIC_MOTOR.get()));
    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.power.WaterWheelBlock.WheelBlockEntity>> WATER_WHEEL_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("water_wheel", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.power.WaterWheelBlock.WheelBlockEntity::new, WATER_WHEEL.get(), LARGE_WATER_WHEEL.get()));
    public static final RegistryRef<BlockEntityType<AirBlowerBlock.BlowerBlockEntity>> BLOWER_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("air_blower", () -> MiPlatform.get().createBlockEntityType(
                    AirBlowerBlock.BlowerBlockEntity::new, AIR_BLOWER.get()));
    public static final RegistryRef<BlockEntityType<WaterPumpBlock.PumpBlockEntity>> PUMP_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("water_pump", () -> MiPlatform.get().createBlockEntityType(
                    WaterPumpBlock.PumpBlockEntity::new, WATER_PUMP.get(), SEAWATER_PUMP.get()));
    public static final RegistryRef<BlockEntityType<GasCompressorBlock.CompressorBlockEntity>> GAS_COMPRESSOR_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("gas_compressor", () -> MiPlatform.get().createBlockEntityType(
                    GasCompressorBlock.CompressorBlockEntity::new, GAS_COMPRESSOR.get()));
    public static final RegistryRef<BlockEntityType<EnergyStorageBlock.StorageBlockEntity>> STORAGE_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("energy_storage", () -> MiPlatform.get().createBlockEntityType(
                    EnergyStorageBlock.StorageBlockEntity::new, FLYWHEEL.get(), LV_SUPERCAPACITOR.get(), MV_SUPERCAPACITOR.get()));
    public static final RegistryRef<BlockEntityType<HeaterBlock.HeaterBlockEntity>> HEATER_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("heater", () -> MiPlatform.get().createBlockEntityType(
                    HeaterBlock.HeaterBlockEntity::new, ELECTRIC_HEATER.get(), COMBUSTION_HEATER.get()));
    public static final RegistryRef<BlockEntityType<ChunkLoaderBlock.LoaderBlockEntity>> CHUNK_LOADER_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("chunk_loader", () -> MiPlatform.get().createBlockEntityType(
                    ChunkLoaderBlock.LoaderBlockEntity::new, CHUNK_LOADER.get()));
    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.power.LedLampBlock.LampBlockEntity>> LED_LAMP_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("industrial_led_lamp", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.power.LedLampBlock.LampBlockEntity::new, LED_LAMP.get()));
    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.power.ThermoelectricBlock.ModuleBlockEntity>> THERMOELECTRIC_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("thermoelectric_generator", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.power.ThermoelectricBlock.ModuleBlockEntity::new, THERMOELECTRIC.get()));
    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.power.AutoBuilderBlock.BuilderBlockEntity>> AUTO_BUILDER_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("auto_builder", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.power.AutoBuilderBlock.BuilderBlockEntity::new, AUTO_BUILDER.get()));
    public static final RegistryRef<BlockEntityType<GearboxBlock.GearboxBlockEntity>> GEARBOX_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("gearbox", () -> MiPlatform.get().createBlockEntityType(
                    GearboxBlock.GearboxBlockEntity::new, GEARBOX.get()));
    public static final RegistryRef<BlockEntityType<CreativeSourceBlock.CreativeSourceBlockEntity>> CREATIVE_SOURCE_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("creative_source", () -> MiPlatform.get().createBlockEntityType(
                    CreativeSourceBlock.CreativeSourceBlockEntity::new, CREATIVE_MOTOR.get(), CREATIVE_GENERATOR.get()));

    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.power.GridTieConverterBlock.ConverterBlockEntity>> GRID_TIE_CONVERTER_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("grid_tie_converter", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.power.GridTieConverterBlock.ConverterBlockEntity::new, GRID_TIE_CONVERTER.get()));

    public static final RegistryRef<BlockEntityType<ConversionCabinetBlock.CabinetBlockEntity>> CONVERSION_CABINET_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("conversion_cabinet", () -> MiPlatform.get().createBlockEntityType(
                    ConversionCabinetBlock.CabinetBlockEntity::new, RECTIFIER_CABINET.get(), INVERTER_CABINET.get(), DC_GENERATOR.get()));

    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.power.SynchroscopeBlock.ScopeBlockEntity>> SYNCHROSCOPE_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("synchroscope", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.power.SynchroscopeBlock.ScopeBlockEntity::new, SYNCHROSCOPE.get()));
    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.power.PmuBlock.PmuBlockEntity>> PMU_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("phasor_measurement_unit", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.power.PmuBlock.PmuBlockEntity::new, PMU.get()));

    public static final RegistryRef<BlockEntityType<HeatTracedPipeBlock.HeaterBlockEntity>> HEAT_TRACED_PIPE_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("heat_traced_fluid_pipe", () -> MiPlatform.get().createBlockEntityType(
                    HeatTracedPipeBlock.HeaterBlockEntity::new, HEAT_TRACED_FLUID_PIPE.get()));

    private MiPower() {}

    private static BlockBehaviour.Properties props() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(5f, 6f).sound(SoundType.METAL).requiresCorrectToolForDrops();
    }

    private static BlockBehaviour.Properties lineProps() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(1f, 3f).sound(SoundType.METAL).noOcclusion();
    }

    private static RegistryRef<EnergyPortBlock> port(String name, PortType type, PortRole role, EnergyMedium medium,
                                                     VoltageTier tier, long capacity) {
        return register(name, () -> new EnergyPortBlock(props(), type, role, medium, tier, capacity), Rarity.COMMON);
    }

    private static <B extends Block> RegistryRef<B> register(String name, Supplier<B> factory, Rarity rarity) {
        RegistryRef<B> block = MiRegistries.BLOCKS.register(name, factory);
        RegistryRef<BlockItem> item = MiRegistries.ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties().rarity(rarity)));
        MiRegistries.addToCreativeTab(item);
        return block;
    }

    public static void init() {
        MiConstants.id("power"); // 触发静态初始化
    }
}
