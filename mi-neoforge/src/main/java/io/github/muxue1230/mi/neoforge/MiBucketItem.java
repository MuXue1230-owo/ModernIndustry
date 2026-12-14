package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.material.Fluid;

import java.util.List;

/** 现代工业流体的桶：从端口灌出来时带着温度、压力、纯度，倒回端口时原样带回去。 */
public class MiBucketItem extends BucketItem {
    public MiBucketItem(Fluid fluid, Properties properties) {
        super(fluid, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        Integer t = stack.get(MiDataComponents.TEMPERATURE.get());
        Long p = stack.get(MiDataComponents.PRESSURE.get());
        PurityGrade g = stack.get(MiDataComponents.PURITY.get());
        if (t != null) tooltip.add(Component.translatable("mi.tooltip.fluid_temperature",
                io.github.muxue1230.mi.core.config.MiClientConfig.temperature(Temperature.toCelsius(t), 0)).withStyle(ChatFormatting.GRAY));
        if (p != null) tooltip.add(Component.translatable("mi.tooltip.fluid_pressure",
                io.github.muxue1230.mi.core.config.MiClientConfig.pressure(Units.toBar(p))).withStyle(ChatFormatting.GRAY));
        if (g != null) tooltip.add(Component.translatable("mi.tooltip.purity", Component.translatable(g.translationKey()))
                .withStyle(ChatFormatting.GRAY));
    }
}
