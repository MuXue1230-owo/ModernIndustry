package io.github.muxue1230.mi.api.fluid;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.ApiStatus;

/**
 * 一份带状态的流体（主规格 5.2「温度、压力、纯度随流体保存」）。
 * <p>
 * 温度从 MVP 起就参与计算。压力：管网按压差决定流量，送达压力 = 驱动压力 − 管阻（见 Core 的 FluidNetworks）；
 * 纯度随流体传递：配方的流体原料可以限定纯度范围，精馏这类工艺按配方把产出提到更高的等级。混合时压力取较高者、纯度取较低者。
 *
 * @param amount      mB
 * @param temperature 0.1 K
 * @param pressure    绝对压力 Pa，默认一个大气压
 * @param purity      纯度等级，默认工业级
 */
public record TemperedFluid(Fluid fluid, long amount, int temperature, long pressure, PurityGrade purity) {
    public static final TemperedFluid EMPTY = new TemperedFluid(Fluids.EMPTY, 0, Temperature.AMBIENT);
    public static final PurityGrade DEFAULT_PURITY = PurityGrade.INDUSTRIAL;

    public static final Codec<TemperedFluid> CODEC = RecordCodecBuilder.create(i -> i.group(
            BuiltInRegistries.FLUID.byNameCodec().fieldOf("fluid").forGetter(TemperedFluid::fluid),
            Codec.LONG.fieldOf("amount").forGetter(TemperedFluid::amount),
            Codec.INT.optionalFieldOf("temperature", Temperature.AMBIENT).forGetter(TemperedFluid::temperature),
            Codec.LONG.optionalFieldOf("pressure", Units.ATMOSPHERE_PA).forGetter(TemperedFluid::pressure),
            PurityGrade.CODEC.optionalFieldOf("purity", DEFAULT_PURITY).forGetter(TemperedFluid::purity)
    ).apply(i, TemperedFluid::new));

    /** 常压、工业级纯度的流体。 */
    public TemperedFluid(Fluid fluid, long amount, int temperature) {
        this(fluid, amount, temperature, Units.ATMOSPHERE_PA, DEFAULT_PURITY);
    }

    public boolean isEmpty() {
        return fluid == Fluids.EMPTY || amount <= 0;
    }

    public TemperedFluid withAmount(long amount) {
        return amount <= 0 ? EMPTY : new TemperedFluid(fluid, amount, temperature, pressure, purity);
    }

    public TemperedFluid withTemperature(int temperature) {
        return new TemperedFluid(fluid, amount, temperature, pressure, purity);
    }

    @ApiStatus.Experimental
    public TemperedFluid withPressure(long pressure) {
        return new TemperedFluid(fluid, amount, temperature, pressure, purity);
    }

    @ApiStatus.Experimental
    public TemperedFluid withPurity(PurityGrade purity) {
        return new TemperedFluid(fluid, amount, temperature, pressure, purity);
    }

    /** 同种流体汇合：按体积加权取平均温度；压力取较高者，纯度取较低者。 */
    public TemperedFluid mix(TemperedFluid other) {
        if (other.isEmpty()) return this;
        if (isEmpty()) return other;
        if (fluid != other.fluid) throw new IllegalArgumentException("只能混合同种流体");
        long total = io.github.muxue1230.mi.api.unit.FixedMath.add(amount, other.amount);
        int t = (int) Math.round((amount * (double) temperature + other.amount * (double) other.temperature) / total);
        PurityGrade p = purity.ordinal() <= other.purity.ordinal() ? purity : other.purity;
        return new TemperedFluid(fluid, total, t, Math.max(pressure, other.pressure), p);
    }
}
