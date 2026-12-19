package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 物品形态的流体（桶、其他模组的流体容器）随身带着温度、压力、纯度（主规格 5.2）。
 * <p>
 * 只有偏离常态时才写组件：温度和流体类型的默认温度差 10 K 以上、压力高于一个大气压、纯度不是工业级。
 * 常态的流体不带组件，和别的模组里同种流体照样能合并。
 */
public final class FluidItemState {
    /** 温度偏离默认值多少（0.1 K）才记下来。 */
    static final int TEMPERATURE_TOLERANCE = 100;

    private FluidItemState() {}

    /** 把一份带状态的流体写成 FluidStack（带组件）。 */
    public static FluidStack toStack(TemperedFluid f, int amount) {
        FluidStack s = new FluidStack(f.fluid(), amount);
        if (Math.abs(f.temperature() - defaultTemperature(s)) > TEMPERATURE_TOLERANCE) s.set(MiDataComponents.TEMPERATURE.get(), f.temperature());
        if (f.pressure() > Units.ATMOSPHERE_PA) s.set(MiDataComponents.PRESSURE.get(), f.pressure());
        if (f.purity() != TemperedFluid.DEFAULT_PURITY) s.set(MiDataComponents.PURITY.get(), f.purity());
        return s;
    }

    /** 读 FluidStack 的组件；没有的按流体类型的默认温度、一个大气压、工业级。 */
    public static TemperedFluid fromStack(FluidStack s) {
        Integer t = s.get(MiDataComponents.TEMPERATURE.get());
        Long p = s.get(MiDataComponents.PRESSURE.get());
        PurityGrade g = s.get(MiDataComponents.PURITY.get());
        return new TemperedFluid(s.getFluid(), s.getAmount(), t != null ? t : defaultTemperature(s),
                p != null ? p : Units.ATMOSPHERE_PA, g != null ? g : TemperedFluid.DEFAULT_PURITY);
    }

    /** 灌桶：FluidStack 的状态组件抄到桶上。 */
    public static void copy(FluidStack from, ItemStack to) {
        Integer t = from.get(MiDataComponents.TEMPERATURE.get());
        Long p = from.get(MiDataComponents.PRESSURE.get());
        PurityGrade g = from.get(MiDataComponents.PURITY.get());
        if (t != null) to.set(MiDataComponents.TEMPERATURE.get(), t);
        if (p != null) to.set(MiDataComponents.PRESSURE.get(), p);
        if (g != null) to.set(MiDataComponents.PURITY.get(), g);
    }

    /** 倒桶：桶上的状态组件抄回 FluidStack。 */
    public static void copy(ItemStack from, FluidStack to) {
        Integer t = from.get(MiDataComponents.TEMPERATURE.get());
        Long p = from.get(MiDataComponents.PRESSURE.get());
        PurityGrade g = from.get(MiDataComponents.PURITY.get());
        if (t != null) to.set(MiDataComponents.TEMPERATURE.get(), t);
        if (p != null) to.set(MiDataComponents.PRESSURE.get(), p);
        if (g != null) to.set(MiDataComponents.PURITY.get(), g);
    }

    /** 流体是否处于默认状态（常温、常压、默认工业级纯度，未附带偏离常态的组件）。 */
    public static boolean isDefaultState(FluidStack stack) {
        return !stack.has(MiDataComponents.TEMPERATURE.get())
                && !stack.has(MiDataComponents.PRESSURE.get())
                && !stack.has(MiDataComponents.PURITY.get());
    }

    static int defaultTemperature(FluidStack stack) {
        int kelvin = stack.getFluidType().getTemperature(stack);
        return kelvin > 0 ? Temperature.ofKelvin(kelvin) : Temperature.AMBIENT;
    }
}
