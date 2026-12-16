package io.github.muxue1230.mi.neoforge.compat.create;

import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.platform.RegistryRef;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;

/**
 * 机械动力（Create）适配器（C0）。只有装了 Create 且没在 mi-common.toml 里关掉时才会加载这个类。
 * <ul>
 * <li>动力耦合器：Create 应力 ↔ 现代工业机械能（主规格 4.5）；</li>
 * <li>材料与配方互通：标签统一放在 mi-machines 的数据里（可选条目），平衡数值放在 compat/create_balanced 数据包。</li>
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
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) CreateClient.init(modBus);
    }
}
