package io.github.muxue1230.mi.api.machine;

import com.mojang.serialization.Codec;
import io.github.muxue1230.mi.api.MiConstants;
import net.minecraft.resources.ResourceLocation;

/**
 * 状态原因码。衍生模组可以定义自己的命名空间原因码。
 * 原因码同时是语言键：{@code mi.reason.<namespace>.<path>}。
 */
public record ReasonCode(ResourceLocation id) {
    public static final Codec<ReasonCode> CODEC = ResourceLocation.CODEC.xmap(ReasonCode::new, ReasonCode::id);

    public static final ReasonCode NONE = of("none");
    public static final ReasonCode STOPPED_BY_USER = of("stopped_by_user");
    public static final ReasonCode STOPPED_BY_CONTROL = of("stopped_by_control");
    public static final ReasonCode NO_RECIPE = of("no_recipe");
    public static final ReasonCode MISSING_INPUT = of("missing_input");
    public static final ReasonCode OUTPUT_FULL = of("output_full");
    public static final ReasonCode NO_ENERGY = of("no_energy");
    public static final ReasonCode UNDERVOLTAGE = of("undervoltage");
    public static final ReasonCode TEMPERATURE_LOW = of("temperature_low");
    public static final ReasonCode OVERHEAT = of("overheat");
    public static final ReasonCode OVERPRESSURE = of("overpressure");
    public static final ReasonCode OVERLOAD = of("overload");
    public static final ReasonCode OVERVOLTAGE = of("overvoltage");
    public static final ReasonCode MISSING_MODULE = of("missing_module");
    public static final ReasonCode WORN_OUT = of("worn_out");
    public static final ReasonCode STRUCTURE_BROKEN = of("structure_broken");
    public static final ReasonCode CHUNK_UNLOADED = of("chunk_unloaded");
    /** 正在通过维护口或人工更换易损件（0.7.0 新增）。 */
    public static final ReasonCode MAINTENANCE = of("maintenance");
    /** 采掘范围遇到流体源方块（0.7.0 新增）。 */
    public static final ReasonCode FLOODED = of("flooded");
    /** PLC 缺少必要硬件部件或容量不足（0.7.0 新增）。 */
    public static final ReasonCode HARDWARE = of("hardware");
    /** PLC 欠电或断电（0.7.0 新增）。 */
    public static final ReasonCode POWER = of("power");

    public static ReasonCode of(String path) {
        return new ReasonCode(MiConstants.id(path));
    }

    public String translationKey() {
        return "mi.reason." + id.getNamespace() + "." + id.getPath();
    }
}
