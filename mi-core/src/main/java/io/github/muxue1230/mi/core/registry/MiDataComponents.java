package io.github.muxue1230.mi.core.registry;

import com.mojang.serialization.Codec;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.codec.ByteBufCodecs;

/**
 * MI 的数据组件（主规格 8.4）。全部注册 Codec 与 StreamCodec。
 * <ul>
 *   <li>{@code mi:purity}：物品纯度，四级离散，所以同级物品仍可堆叠</li>
 *   <li>{@code mi:temperature}：流体温度，单位 0.1 K（主规格 5.2），挂在加载器的流体栈上</li>
 * </ul>
 */
public final class MiDataComponents {
    public static final RegistryRef<DataComponentType<PurityGrade>> PURITY = MiRegistries.DATA_COMPONENTS.register("purity",
            () -> DataComponentType.<PurityGrade>builder()
                    .persistent(PurityGrade.CODEC)
                    .networkSynchronized(PurityGrade.STREAM_CODEC)
                    .build());

    public static final RegistryRef<DataComponentType<Integer>> TEMPERATURE = MiRegistries.DATA_COMPONENTS.register("temperature",
            () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.intRange(0, Integer.MAX_VALUE))
                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                    .build());

    /** 技术资料的研究主题（开发规格 v1 §4.5），对应 {@code data/<ns>/mi/research/<path>.json}。 */
    public static final RegistryRef<DataComponentType<net.minecraft.resources.ResourceLocation>> RESEARCH_TOPIC =
            MiRegistries.DATA_COMPONENTS.register("research_topic", () -> DataComponentType.<net.minecraft.resources.ResourceLocation>builder()
                    .persistent(net.minecraft.resources.ResourceLocation.CODEC)
                    .networkSynchronized(net.minecraft.resources.ResourceLocation.STREAM_CODEC)
                    .build());

    /** 流体压力 Pa（绝对压力）：桶等物品形态的流体随身携带，倒回端口时原样带回（见 mi-neoforge 的 FluidItemState）。 */
    public static final RegistryRef<DataComponentType<Long>> PRESSURE = MiRegistries.DATA_COMPONENTS.register("pressure",
            () -> DataComponentType.<Long>builder()
                    .persistent(Codec.LONG)
                    .networkSynchronized(ByteBufCodecs.VAR_LONG)
                    .build());

    /**
     * 不合格合金的成分（主规格 2.5）：材料 ID → 质量分数，单位万分之一。重熔时按这个成分计入炉料，
     * 补上缺的成分就能重新炼成合格合金。
     */
    public static final RegistryRef<DataComponentType<java.util.Map<net.minecraft.resources.ResourceLocation, Integer>>> ALLOY_COMPOSITION =
            MiRegistries.DATA_COMPONENTS.register("alloy_composition", () -> DataComponentType.<java.util.Map<net.minecraft.resources.ResourceLocation, Integer>>builder()
                    .persistent(Codec.unboundedMap(net.minecraft.resources.ResourceLocation.CODEC, Codec.intRange(0, 10000)))
                    .networkSynchronized(ByteBufCodecs.<io.netty.buffer.ByteBuf, net.minecraft.resources.ResourceLocation, Integer, java.util.Map<net.minecraft.resources.ResourceLocation, Integer>>map(java.util.HashMap::new, net.minecraft.resources.ResourceLocation.STREAM_CODEC, ByteBufCodecs.VAR_INT))
                    .build());

    /**
     * 热处理（主规格 2.6）：1 = 淬火 + 回火。磨损件（刀具、颚板、轧辊）寿命 ×1.5，
     * 由 {@link #lifeFactor} 统一换算。
     */
    public static final RegistryRef<DataComponentType<Integer>> HEAT_TREATMENT = MiRegistries.DATA_COMPONENTS.register("heat_treatment",
            () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.intRange(0, 3))
                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                    .build());

    /** 热处理后的寿命倍数。 */
    public static double lifeFactor(net.minecraft.world.item.ItemStack stack) {
        Integer t = stack.get(HEAT_TREATMENT.get());
        return t != null && t >= 1 ? 1.5 : 1.0;
    }

    private MiDataComponents() {}

    public static void init() {
    }
}
