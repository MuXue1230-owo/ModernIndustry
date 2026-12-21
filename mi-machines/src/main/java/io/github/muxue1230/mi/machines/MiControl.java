package io.github.muxue1230.mi.machines;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.machines.blueprint.FactoryBuilderBlock;
import io.github.muxue1230.mi.machines.control.BasicControllerBlock;
import io.github.muxue1230.mi.machines.control.DataCableBlock;
import io.github.muxue1230.mi.machines.control.SensorBlock;
import io.github.muxue1230.mi.machines.control.DataNetwork;
import io.github.muxue1230.mi.machines.control.NetworkLinkBlock;
import io.github.muxue1230.mi.machines.control.MicrowaveRelayBlock;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock;
import io.github.muxue1230.mi.machines.power.BreakerBlock;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

import java.util.function.Supplier;

/** 基础控制（主规格 5.4 MVP）：基础控制器、5 种传感器、数据线缆；保护装置：断路器、过压保护器。 */
public final class MiControl {
    public static final RegistryRef<BasicControllerBlock> BASIC_CONTROLLER = register("basic_controller",
            () -> new BasicControllerBlock(props().noOcclusion()));
    public static final RegistryRef<DataCableBlock> DATA_CABLE = register("data_cable",
            () -> new DataCableBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE).strength(0.5f).noOcclusion()));
    public static final RegistryRef<SensorBlock> TEMPERATURE_SENSOR = sensor("temperature_sensor", SensorBlock.Kind.TEMPERATURE);
    public static final RegistryRef<SensorBlock> PRESSURE_SENSOR = sensor("pressure_sensor", SensorBlock.Kind.PRESSURE);
    public static final RegistryRef<SensorBlock> LEVEL_SENSOR = sensor("level_sensor", SensorBlock.Kind.LEVEL);
    public static final RegistryRef<SensorBlock> INVENTORY_SENSOR = sensor("inventory_sensor", SensorBlock.Kind.INVENTORY);
    public static final RegistryRef<SensorBlock> POWER_SENSOR = sensor("power_sensor", SensorBlock.Kind.POWER);
    public static final RegistryRef<SensorBlock> FLOW_SENSOR = sensor("flow_sensor", SensorBlock.Kind.FLOW);
    public static final RegistryRef<SensorBlock> RPM_SENSOR = sensor("rpm_sensor", SensorBlock.Kind.RPM);
    public static final RegistryRef<SensorBlock> COUNTER_SENSOR = sensor("counter_sensor", SensorBlock.Kind.COUNTER);
    public static final RegistryRef<SensorBlock> STRUCTURE_SENSOR = sensor("structure_sensor", SensorBlock.Kind.STRUCTURE);
    public static final RegistryRef<SensorBlock> HIGH_TEMPERATURE_SENSOR = sensor("high_temperature_sensor", SensorBlock.Kind.HIGH_TEMPERATURE);
    public static final RegistryRef<SensorBlock> ULTRA_HIGH_TEMPERATURE_SENSOR = sensor("ultra_high_temperature_sensor", SensorBlock.Kind.ULTRA_HIGH_TEMPERATURE);
    public static final RegistryRef<SensorBlock> PYROMETER_SENSOR = sensor("pyrometer_sensor", SensorBlock.Kind.PYROMETER);
    public static final RegistryRef<SensorBlock> VIBRATION_SENSOR = sensor("vibration_sensor", SensorBlock.Kind.VIBRATION);
    public static final RegistryRef<SensorBlock> PRECISE_VIBRATION_SENSOR = sensor("precise_vibration_sensor", SensorBlock.Kind.PRECISE_VIBRATION);
    /** 微波中继：数据网络的无线一段，视距 256 格。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.control.MicrowaveRelayBlock> MICROWAVE_RELAY = register("microwave_relay",
            () -> new io.github.muxue1230.mi.machines.control.MicrowaveRelayBlock(props().noOcclusion()));
    public static final RegistryRef<MicrowaveRelayBlock> FAST_WIRELESS_BRIDGE = register("fast_wireless_bridge",
            () -> new MicrowaveRelayBlock(props().noOcclusion(), DataNetwork.RADIO));
    public static final RegistryRef<NetworkLinkBlock> NETWORK_PORT = link("network_port", NetworkLinkBlock.Part.PORT, DataNetwork.BASE);
    public static final RegistryRef<NetworkLinkBlock> NETWORK_SWITCH = link("network_switch", NetworkLinkBlock.Part.SWITCH, DataNetwork.BASE);
    public static final RegistryRef<NetworkLinkBlock> NETWORK_TRUNK = link("network_trunk", NetworkLinkBlock.Part.TRUNK, DataNetwork.BASE);
    public static final RegistryRef<NetworkLinkBlock> FAST_NETWORK_PORT = link("fast_network_port", NetworkLinkBlock.Part.PORT, DataNetwork.FAST);
    public static final RegistryRef<NetworkLinkBlock> FAST_NETWORK_SWITCH = link("fast_network_switch", NetworkLinkBlock.Part.SWITCH, DataNetwork.FAST);
    public static final RegistryRef<NetworkLinkBlock> OPTICAL_TRUNK = link("optical_trunk", NetworkLinkBlock.Part.TRUNK, DataNetwork.FAST);

    private static RegistryRef<NetworkLinkBlock> link(String name, NetworkLinkBlock.Part part, int rate) {
        return register(name, () -> new NetworkLinkBlock(props().noOcclusion(), part, rate));
    }

    public static final RegistryRef<BreakerBlock> LV_BREAKER = register("lv_breaker",
            () -> new BreakerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(1f, 3f)
                    .sound(SoundType.METAL).noOcclusion(), VoltageTier.LV));
    public static final RegistryRef<BreakerBlock> MV_BREAKER = register("mv_breaker",
            () -> new BreakerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(1f, 3f)
                    .sound(SoundType.METAL).noOcclusion(), VoltageTier.MV));
    public static final RegistryRef<BreakerBlock> HV_BREAKER = register("hv_breaker",
            () -> new BreakerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(1f, 3f)
                    .sound(SoundType.METAL).noOcclusion(), VoltageTier.HV));
    public static final RegistryRef<BreakerBlock> EHV_BREAKER = register("ehv_breaker",
            () -> new BreakerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(1f, 3f)
                    .sound(SoundType.METAL).noOcclusion(), VoltageTier.EHV));
    public static final RegistryRef<BreakerBlock> UHV_BREAKER = register("uhv_breaker",
            () -> new BreakerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(1f, 3f)
                    .sound(SoundType.METAL).noOcclusion(), VoltageTier.UHV));
    /** 直流断路器（主规格 4.6）：与交流断路器同时代，造价更高；交流、直流电网里都算保护装置。 */
    public static final RegistryRef<BreakerBlock> LV_DC_BREAKER = dcBreaker("lv_dc_breaker", VoltageTier.LV);
    public static final RegistryRef<BreakerBlock> MV_DC_BREAKER = dcBreaker("mv_dc_breaker", VoltageTier.MV);
    public static final RegistryRef<BreakerBlock> HV_DC_BREAKER = dcBreaker("hv_dc_breaker", VoltageTier.HV);
    public static final RegistryRef<BreakerBlock> EHV_DC_BREAKER = dcBreaker("ehv_dc_breaker", VoltageTier.EHV);
    public static final RegistryRef<BreakerBlock> UHV_DC_BREAKER = dcBreaker("uhv_dc_breaker", VoltageTier.UHV);

    private static RegistryRef<BreakerBlock> dcBreaker(String name, VoltageTier tier) {
        return register(name, () -> new BreakerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE).strength(1f, 3f)
                .sound(SoundType.METAL).noOcclusion(), tier, true));
    }

    /** 同期继电器（T2，主规格 4.6）：贴在断路器旁，同期条件不满足时拒绝合闸。 */
    public static final RegistryRef<Block> SYNC_CHECK_RELAY = register("sync_check_relay", () -> new Block(props()));
    /** 发电机保护（T2）：贴在发电机的电能出线口旁，非同期合闸时跳闸停机代替损坏。 */
    public static final RegistryRef<Block> GENERATOR_PROTECTION = register("generator_protection", () -> new Block(props()));

    /** 维护口（与基础控制器同时代，D04）：4 格备件槽 + 2 格旧件槽，只收所属设施耗损件。 */
    public static final RegistryRef<io.github.muxue1230.mi.logistics.port.PortBlock> MAINTENANCE_PORT = register("maintenance_port",
            () -> new io.github.muxue1230.mi.logistics.port.PortBlock(props(),
                    io.github.muxue1230.mi.api.multiblock.PortType.MAINTENANCE,
                    io.github.muxue1230.mi.api.multiblock.PortRole.NONE,
                    io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity::new));
    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity>> MAINTENANCE_PORT_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("maintenance_port", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity::new, MAINTENANCE_PORT.get()));

    /** 过压保护器：贴在能源口旁，接错电压等级时端口拒收而不是损毁。 */
    public static final RegistryRef<Block> OVERVOLTAGE_PROTECTOR = register("overvoltage_protector", () -> new Block(props()));

    public static final RegistryRef<FactoryBuilderBlock> FACTORY_BUILDER = register("factory_builder",
            () -> new FactoryBuilderBlock(props()));
    public static final RegistryRef<BlockEntityType<FactoryBuilderBlock.Builder>> FACTORY_BUILDER_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("factory_builder", () -> MiPlatform.get().createBlockEntityType(
                    FactoryBuilderBlock.Builder::new, FACTORY_BUILDER.get()));

    /** 可编程控制器（梯形图 / 功能块图 / 顺序功能图）。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.control.plc.PlcBlock> PLC = register("programmable_controller",
            () -> new io.github.muxue1230.mi.machines.control.plc.PlcBlock(props().noOcclusion()));
    /** 工厂中控（T6）：大号 PLC，带订单簿。 */
    public static final RegistryRef<io.github.muxue1230.mi.machines.control.plc.PlcBlock> FACTORY_CONTROLLER = register("factory_controller",
            () -> new io.github.muxue1230.mi.machines.control.plc.PlcBlock(props().noOcclusion(), true));
    public static final RegistryRef<DotMatrixBlock> DOT_MATRIX = register("dot_matrix_display",
            () -> new DotMatrixBlock(props().noOcclusion()));
    public static final RegistryRef<BlockEntityType<DotMatrixBlock.Panel>> DOT_MATRIX_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("dot_matrix_display", () -> MiPlatform.get().createBlockEntityType(
                    DotMatrixBlock.Panel::new, DOT_MATRIX.get()));
    public static final RegistryRef<io.github.muxue1230.mi.machines.control.TelemetryBoardBlock> TELEMETRY_BOARD = register("telemetry_board",
            () -> new io.github.muxue1230.mi.machines.control.TelemetryBoardBlock(props().noOcclusion()));
    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.control.TelemetryBoardBlock.BoardBlockEntity>> TELEMETRY_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("telemetry_board", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.control.TelemetryBoardBlock.BoardBlockEntity::new, TELEMETRY_BOARD.get()));
    public static final RegistryRef<BlockEntityType<io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity>> PLC_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("programmable_controller", () -> MiPlatform.get().createBlockEntityType(
                    io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity::new, PLC.get(), FACTORY_CONTROLLER.get()));

    public static final RegistryRef<BlockEntityType<BasicControllerBlock.ControllerBE>> BASIC_CONTROLLER_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("basic_controller", () -> MiPlatform.get().createBlockEntityType(
                    BasicControllerBlock.ControllerBE::new, BASIC_CONTROLLER.get()));
    public static final RegistryRef<BlockEntityType<SensorBlock.SensorBlockEntity>> SENSOR_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("sensor", () -> MiPlatform.get().createBlockEntityType(
                    SensorBlock.SensorBlockEntity::new, TEMPERATURE_SENSOR.get(), PRESSURE_SENSOR.get(), LEVEL_SENSOR.get(),
                    INVENTORY_SENSOR.get(), POWER_SENSOR.get(),
                    FLOW_SENSOR.get(), RPM_SENSOR.get(), COUNTER_SENSOR.get(), STRUCTURE_SENSOR.get(),
                    HIGH_TEMPERATURE_SENSOR.get(), ULTRA_HIGH_TEMPERATURE_SENSOR.get(), PYROMETER_SENSOR.get(),
                    VIBRATION_SENSOR.get(), PRECISE_VIBRATION_SENSOR.get()));
    public static final RegistryRef<BlockEntityType<BreakerBlock.BreakerBlockEntity>> BREAKER_BLOCK_ENTITY =
            MiRegistries.BLOCK_ENTITIES.register("breaker", () -> MiPlatform.get().createBlockEntityType(
                    BreakerBlock.BreakerBlockEntity::new, LV_BREAKER.get(), MV_BREAKER.get(), HV_BREAKER.get(),
                    EHV_BREAKER.get(), UHV_BREAKER.get(), LV_DC_BREAKER.get(), MV_DC_BREAKER.get(),
                    HV_DC_BREAKER.get(), EHV_DC_BREAKER.get(), UHV_DC_BREAKER.get()));

    /** 工作台 ROM 复制特殊配方序列化器（D31）。 */
    public static final RegistryRef<net.minecraft.world.item.crafting.RecipeSerializer<io.github.muxue1230.mi.machines.control.plc.RomCopyRecipe>>
            ROM_COPY_SERIALIZER = MiRegistries.RECIPE_SERIALIZERS.register("rom_copy",
            () -> new net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer<>(
                    io.github.muxue1230.mi.machines.control.plc.RomCopyRecipe::new));

    private MiControl() {}

    static BlockBehaviour.Properties props() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3f, 6f).sound(SoundType.METAL).requiresCorrectToolForDrops();
    }

    private static RegistryRef<SensorBlock> sensor(String name, SensorBlock.Kind kind) {
        return register(name, () -> new SensorBlock(props().noOcclusion(), kind));
    }

    static <B extends Block> RegistryRef<B> register(String name, Supplier<B> factory) {
        RegistryRef<B> block = MiRegistries.BLOCKS.register(name, factory);
        RegistryRef<BlockItem> item = MiRegistries.ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        MiRegistries.addToCreativeTab(item);
        return block;
    }

    public static void init() {
        MiConstants.id("control");
    }
}
