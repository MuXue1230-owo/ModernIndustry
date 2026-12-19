package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.core.nbt.LongTextNbt;
import io.github.muxue1230.mi.machines.control.plc.ProgramPackage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 程序卡：存一份 PLC / 基础控制器的程序文本。潜行右键 PLC 把它的程序存进卡；
 * 右键 PLC 或基础控制器把卡里的程序写进去（空卡右键 PLC 也是存）。不消耗。
 */
public class ProgramCardItem extends Item {
    /** 程序文本上限（字符），和界面编辑器一致量级，防止卡片撑爆数据包。 */
    public static final int MAX_LENGTH = io.github.muxue1230.mi.plc.frontend.ProgramText.MAX_LENGTH;

    public ProgramCardItem(Properties properties) {
        super(properties);
    }

    /** 卡里的程序；空卡返回 null。 */
    public static @Nullable String text(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag tag = data.copyTag();
        return LongTextNbt.contains(tag, "mi_program") ? LongTextNbt.read(tag, "mi_program") : null;
    }

    public static void store(ItemStack stack, String source, String text) {
        String clipped = text.length() > MAX_LENGTH ? text.substring(0, MAX_LENGTH) : text;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> {
            LongTextNbt.write(t, "mi_program", clipped);
            t.putString("mi_source", source);
        });
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        String text = text(stack);
        if (text == null) {
            tooltip.add(Component.translatable("mi.program_card.empty").withStyle(ChatFormatting.GRAY));
            return;
        }
        ProgramPackage pkg = ProgramPackage.parse(text);
        if (!pkg.name().isEmpty()) {
            tooltip.add(Component.literal(pkg.name() + (pkg.author().isEmpty() ? "" : " · " + pkg.author())).withStyle(ChatFormatting.AQUA));
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        String source = data == null ? "" : data.copyTag().getString("mi_source");
        long lines = text.lines().filter(l -> !l.isBlank()).count();
        tooltip.add(Component.translatable("mi.program_card.info", source.isEmpty() ? "?" : source, lines).withStyle(ChatFormatting.GRAY));
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return text(stack) != null;
    }
}
