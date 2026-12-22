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

    /** Quality of a manufactured lot. Zero is second grade. An unmarked legacy stack is nominal. */
    public static final RegistryRef<DataComponentType<Integer>> WORKMANSHIP = MiRegistries.DATA_COMPONENTS.register("workmanship",
            () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.intRange(0, 8))
                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                    .build());

    /** Stock used for the active winding, conductor, wall, shaft or gear, separate from the casing. */
    public static final RegistryRef<DataComponentType<net.minecraft.resources.ResourceLocation>> SERVICE_PART =
            MiRegistries.DATA_COMPONENTS.register("service_part", () -> DataComponentType.<net.minecraft.resources.ResourceLocation>builder()
                    .persistent(net.minecraft.resources.ResourceLocation.CODEC)
                    .networkSynchronized(net.minecraft.resources.ResourceLocation.STREAM_CODEC)
                    .build());

    /** Operating history of a dismantled part. Never use it for inventories or usable energy buffers. */
    public static final RegistryRef<DataComponentType<net.minecraft.nbt.CompoundTag>> SERVICE_STATE =
            MiRegistries.DATA_COMPONENTS.register("service_state", () -> DataComponentType.<net.minecraft.nbt.CompoundTag>builder()
                    .persistent(net.minecraft.nbt.CompoundTag.CODEC)
                    .networkSynchronized(ByteBufCodecs.COMPOUND_TAG)
                    .build());

    public static int workmanship(net.minecraft.world.item.ItemStack stack) {
        return Math.clamp(stack.getOrDefault(WORKMANSHIP.get(), 8), 0, 8);
    }

    public static double serviceFactor(int band) {
        return (8 + Math.clamp(band, 0, 8)) / 16.0;
    }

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
     * 热处理（主规格 2.6）：改变件的硬度等级，进而改变刀具、颚板、拉拔模、轧辊的寿命。
     * <ul>
     *   <li>1 = 淬火 + 回火：硬度等级 +2，寿命 ×1.5（韧性和硬度兼顾）；</li>
     *   <li>2 = 退火：硬度等级 −1，寿命 ×0.8（软化，消除前一次热处理）；</li>
     *   <li>3 = 淬火未回火：硬度等级 +3，偏脆，寿命 ×1.25。</li>
     * </ul>
     * 由 {@link #lifeFactor}、{@link #hardnessShift}、{@link #hardened} 统一换算。
     */
    public static final RegistryRef<DataComponentType<Integer>> HEAT_TREATMENT = MiRegistries.DATA_COMPONENTS.register("heat_treatment",
            () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.intRange(0, 3))
                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                    .build());

    /** 淬火 + 回火。 */
    public static final int QUENCHED_TEMPERED = 1;
    /** 退火。 */
    public static final int ANNEALED = 2;
    /** 淬火未回火。 */
    public static final int QUENCHED = 3;

    /** 热处理后的寿命倍数。 */
    public static double lifeFactor(net.minecraft.world.item.ItemStack stack) {
        return lifeFactor(treatment(stack)) * serviceFactor(workmanship(stack));
    }

    /** 某种热处理状态的寿命倍数。 */
    public static double lifeFactor(int treatment) {
        return switch (treatment) {
            case QUENCHED_TEMPERED -> 1.5;
            case ANNEALED -> 0.8;
            case QUENCHED -> 1.25;
            default -> 1.0;
        };
    }

    /** 热处理让硬度等级升降多少级（原态 0）。 */
    public static int hardnessShift(int treatment) {
        return switch (treatment) {
            case QUENCHED_TEMPERED -> 2;
            case ANNEALED -> -1;
            case QUENCHED -> 3;
            default -> 0;
        };
    }

    /** 件上的热处理状态，没处理过为 0。 */
    public static int treatment(net.minecraft.world.item.ItemStack stack) {
        Integer t = stack.get(HEAT_TREATMENT.get());
        return t == null ? 0 : t;
    }

    /** 是否淬过火（淬火回火或淬火未回火）：只收「热处理过」的替代件按这个判断。 */
    public static boolean hardened(net.minecraft.world.item.ItemStack stack) {
        int t = treatment(stack);
        return t == QUENCHED_TEMPERED || t == QUENCHED;
    }

    private MiDataComponents() {}

    public static void init() {
    }
}
