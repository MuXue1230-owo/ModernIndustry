package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.core.nbt.LongTextNbt;
import io.github.muxue1230.mi.machines.control.ProgramCardItem;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;

import java.util.List;

/**
 * PLC 程序存储器 ROM（设计规格 §3.6.2 / D20）：
 * 程序正文存在物品数据组件里（使用 {@link LongTextNbt} 支持 32,000 字中文）；
 * 拔下 ROM 程序随之离开，插进另一台 PLC 即可带走程序，工作台可与空 ROM 复制（D31）。
 */
public class PlcRomItem extends Item {
    private static final String KEY_PROGRAM = "mi_rom_program";
    private static final String KEY_NAME = "mi_rom_name";
    private static final String KEY_AUTHOR = "mi_rom_author";
    private static final String KEY_COST = "mi_rom_cost";

    private final PlcHardware.RomSpec spec;

    public PlcRomItem(PlcHardware.RomSpec spec, Properties properties) {
        super(properties.stacksTo(1));
        this.spec = spec;
    }

    public PlcHardware.RomSpec spec() {
        return spec;
    }

    public static String readProgram(ItemStack stack) {
        if (stack.isEmpty()) return "";
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return "";
        CompoundTag tag = data.copyTag();
        return LongTextNbt.contains(tag, KEY_PROGRAM) ? LongTextNbt.read(tag, KEY_PROGRAM) : "";
    }

    public static boolean hasProgram(ItemStack stack) {
        return !readProgram(stack).isEmpty();
    }

    public static int storedCost(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? 0 : data.copyTag().getInt(KEY_COST);
    }

    /** 写入程序到 ROM；若 {@code cost > spec.capacity()} 拒绝写入返回 false。 */
    public static boolean writeProgram(ItemStack stack, String source, int cost) {
        PlcHardware.RomSpec sp = PlcHardware.romOf(stack);
        if (sp == null) return false;
        String clipped = source == null ? "" : (source.length() > ProgramCardItem.MAX_LENGTH
                ? source.substring(0, ProgramCardItem.MAX_LENGTH) : source);
        if (!clipped.isEmpty() && cost > sp.capacity()) return false;
        if (clipped.isEmpty()) {
            CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> {
                LongTextNbt.write(t, KEY_PROGRAM, "");
                t.remove(KEY_NAME);
                t.remove(KEY_AUTHOR);
                t.remove(KEY_COST);
            });
            return true;
        }
        ProgramPackage pkg = ProgramPackage.parse(clipped);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> {
            LongTextNbt.write(t, KEY_PROGRAM, clipped);
            if (!pkg.name().isEmpty()) t.putString(KEY_NAME, pkg.name()); else t.remove(KEY_NAME);
            if (!pkg.author().isEmpty()) t.putString(KEY_AUTHOR, pkg.author()); else t.remove(KEY_AUTHOR);
            t.putInt(KEY_COST, cost);
        });
        return true;
    }

    /** 把 src ROM 里的程序复制到 dst 空 ROM；容量足够返回 true。 */
    public static boolean copyInto(ItemStack src, ItemStack dst) {
        String text = readProgram(src);
        if (text.isEmpty()) return false;
        int cost = storedCost(src);
        if (cost <= 0) cost = PlcProgram.parse(text).cost();
        return writeProgram(dst, text, cost);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        String text = readProgram(stack);
        if (text.isEmpty()) {
            tooltip.add(Component.translatable("mi.plc.rom.empty", spec.capacity()).withStyle(ChatFormatting.GRAY));
            return;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        String name = tag.getString(KEY_NAME);
        String author = tag.getString(KEY_AUTHOR);
        int cost = tag.getInt(KEY_COST);
        if (!name.isEmpty()) {
            tooltip.add(Component.literal(name + (author.isEmpty() ? "" : " · " + author)).withStyle(ChatFormatting.AQUA));
        }
        tooltip.add(Component.translatable("mi.plc.rom.used", cost, spec.capacity()).withStyle(ChatFormatting.GRAY));
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return hasProgram(stack);
    }
}
