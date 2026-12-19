package io.github.muxue1230.mi.machines.control.plc;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;

import java.util.List;

/** A removable LV backup supply. It can only charge from energy actually delivered to the chassis. */
public final class PlcUpsItem extends Item {
    private static final String KEY = "mi_ups_joules";
    public static final int CAPACITY = 100_000;

    public PlcUpsItem() {
        super(new Properties().stacksTo(1));
    }

    public static int stored(ItemStack stack) {
        if (!(stack.getItem() instanceof PlcUpsItem)) return 0;
        var data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? 0 : Math.clamp(data.copyTag().getInt(KEY), 0, CAPACITY);
    }

    static void set(ItemStack stack, int joules) {
        if (!(stack.getItem() instanceof PlcUpsItem) || joules < 0 || joules > CAPACITY)
            throw new IllegalArgumentException("Invalid UPS charge");
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (joules == 0) tag.remove(KEY);
            else tag.putInt(KEY, joules);
        });
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tip, TooltipFlag flag) {
        tip.add(Component.translatable("mi.plc.ups.tip", stored(stack), CAPACITY).withStyle(ChatFormatting.GRAY));
    }
}
