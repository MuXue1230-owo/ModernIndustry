package io.github.muxue1230.mi.neoforge.compat.create;

import com.simibubi.create.api.schematic.nbt.SafeNbtWriterRegistry;
import io.github.muxue1230.mi.core.config.MiConfigurable;
import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.env.MiEnvironment;
import io.github.muxue1230.mi.multiblock.MiMultiblock;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * 机械动力（Create）适配器（C0 + M6）：只有装了 Create 且没在 mi-common.toml 里关掉时才会加载这个类。
 * <ul>
 * <li>动力耦合器：Create 应力 ↔ 现代工业机械能（主规格 4.5）；</li>
 * <li>Create 6.0.11 安全原理图 NBT 桥接：通过 {@link SafeNbtWriterRegistry} 仅为实现 {@link MiConfigurable} 的方块实体导出纯配置，
 *     严禁把有运行态的 MI 方块塞进 {@code create:safe_nbt} 标签。</li>
 * </ul>
 */
public final class CreateCompat {
    /** 1 SU（Create 的「应力单位」×转速，即网络里显示的数值）合多少瓦。 */
    public static double wattsPerSu = 4.0;
    /** 送出（现代工业 → Create）时最大能提供多少 SU。 */
    public static double maxCapacitySu = 16384;
    /** 并入（Create → 现代工业）时每 rpm 占用多少应力（Create 网络里显示的「应力影响」）。 */
    public static double impactPerRpm = 64;

    public static RegistryRef<PowerCouplerBlock> POWER_COUPLER;
    public static RegistryRef<BlockEntityType<PowerCouplerBlockEntity>> POWER_COUPLER_BLOCK_ENTITY;

    private CreateCompat() {}

    /**
     * 仅按「Create 是否安装」注册方块/物品/方块实体与客户端渲染，与 mi-common.toml 开关脱钩（避免双端注册表不一致）。
     * 运行期行为由 {@link io.github.muxue1230.mi.neoforge.compat.MiCompat#active(String)} 控制。
     */
    public static void registerContent(IEventBus modBus) {
        POWER_COUPLER = MiRegistries.BLOCKS.register("power_coupler", () -> new PowerCouplerBlock(
                BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(5f, 6f).sound(SoundType.METAL)
                        .requiresCorrectToolForDrops().noOcclusion()));
        RegistryRef<BlockItem> item = MiRegistries.ITEMS.register("power_coupler", () -> new BlockItem(POWER_COUPLER.get(), new Item.Properties()));
        MiRegistries.addToCreativeTab(item);
        POWER_COUPLER_BLOCK_ENTITY = MiRegistries.BLOCK_ENTITIES.register("power_coupler", () -> MiPlatform.get().createBlockEntityType(
                PowerCouplerBlockEntity::new, POWER_COUPLER.get()));
        modBus.addListener(CreateCompat::registerSafeNbtWriters);
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) CreateClient.init(modBus);
    }

    private static void registerSafeNbtWriters(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            SafeNbtWriterRegistry.SafeNbtWriter writer = (be, tag, registries) ->
                    tag.merge(MiConfigurable.exportSafe(be, registries));
            BlockEntityType<?>[] configurableTypes = {
                    MiMultiblock.CONTROLLER_BLOCK_ENTITY.get(),
                    MiLogistics.VALVE_BLOCK_ENTITY.get(),
                    MiControl.PLC_BLOCK_ENTITY.get(),
                    MiControl.BASIC_CONTROLLER_BLOCK_ENTITY.get(),
                    MiControl.TELEMETRY_BLOCK_ENTITY.get(),
                    MiControl.SENSOR_BLOCK_ENTITY.get(),
                    MiControl.BREAKER_BLOCK_ENTITY.get(),
                    MiEnvironment.VENT_BLOCK_ENTITY.get(),
                    MiEnvironment.MONITOR_BLOCK_ENTITY.get(),
                    MiPower.GEARBOX_BLOCK_ENTITY.get(),
                    MiPower.GAS_COMPRESSOR_BLOCK_ENTITY.get(),
                    MiPower.PUMP_BLOCK_ENTITY.get(),
                    MiPower.GRID_TIE_CONVERTER_BLOCK_ENTITY.get(),
                    MiPower.CREATIVE_SOURCE_BLOCK_ENTITY.get(),
                    MiTransport.CONVEYOR_BLOCK_ENTITY.get(),
                    MiTransport.FUNNEL_BLOCK_ENTITY.get(),
                    MiTransport.ARM_BLOCK_ENTITY.get(),
                    POWER_COUPLER_BLOCK_ENTITY.get()
            };
            for (BlockEntityType<?> type : configurableTypes) {
                SafeNbtWriterRegistry.REGISTRY.register(type, writer);
            }
        });
    }
}
