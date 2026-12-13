package io.github.muxue1230.mi.machines.item;

import io.github.muxue1230.mi.core.registry.MiDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 不合格合金锭（主规格 2.5）：炉料比例落在所有合金的成分区间之外时产出。不能直接加工，只能回收：
 * 送回能按配比投料的熔炉，按自带的成分计入炉料，补上缺的成分就能炼成合格合金。
 */
public class OffSpecAlloyItem extends Item {
    public OffSpecAlloyItem(Properties properties) {
        super(properties);
    }

    public static Map<ResourceLocation, Integer> composition(ItemStack stack) {
        Map<ResourceLocation, Integer> c = stack.get(MiDataComponents.ALLOY_COMPOSITION.get());
        return c == null ? Map.of() : c;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        Map<ResourceLocation, Integer> c = composition(stack);
        if (c.isEmpty()) return;
        tooltip.add(Component.translatable("mi.tooltip.alloy_composition").withStyle(ChatFormatting.GRAY));
        c.entrySet().stream()
                .sorted(Map.Entry.<ResourceLocation, Integer>comparingByValue(Comparator.reverseOrder()).thenComparing(e -> e.getKey().toString()))
                .forEach(e -> tooltip.add(Component.translatable("mi.tooltip.alloy_component",
                        Component.translatable("mi.material." + e.getKey().getNamespace() + "." + e.getKey().getPath()),
                        String.format(java.util.Locale.ROOT, "%.1f", e.getValue() / 100.0)).withStyle(ChatFormatting.DARK_GRAY)));
        tooltip.add(Component.translatable("mi.tooltip.off_spec_recycle").withStyle(ChatFormatting.DARK_GRAY));
    }
}
