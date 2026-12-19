package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.plc.runtime.RetainChip;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;

import java.util.List;

/** A physically removable NVRAM chip. World snapshots keep uncommitted writes separately. */
public final class PlcNvramItem extends Item {
    private static final String DATA = "mi_nvram";
    private final RetainChip.Kind kind;
    private final int bytes;

    public PlcNvramItem(RetainChip.Kind kind, int kib) {
        super(new Properties().stacksTo(1));
        this.kind = kind;
        bytes = kib * 1024;
    }

    public int bytes() { return bytes; }

    public RetainChip read(ItemStack stack) {
        var stored = stack.get(DataComponents.CUSTOM_DATA);
        byte[] raw = stored == null ? new byte[0] : BinaryTags.get(stored.copyTag(), DATA, RetainChip.MAX_RECORD);
        return RetainChip.load(kind, bytes, raw);
    }

    public void write(ItemStack stack, RetainChip chip) {
        if (!stack.is(this) || chip.kind() != kind || chip.capacity() != bytes) throw new IllegalArgumentException("Chip changed");
        var stored = stack.get(DataComponents.CUSTOM_DATA);
        var tag = stored == null ? new CompoundTag() : stored.copyTag();
        BinaryTags.put(tag, DATA, chip.save(), RetainChip.MAX_RECORD);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tip, TooltipFlag flag) {
        try {
            var chip = read(stack);
            if (kind == RetainChip.Kind.EEPROM) {
                tip.add(Component.translatable("mi.plc.eeprom.tip", chip.remaining()).withStyle(
                        chip.readOnly() ? ChatFormatting.RED : chip.warning() ? ChatFormatting.GOLD : ChatFormatting.GRAY));
            } else {
                tip.add(Component.translatable("mi.plc.fram.tip").withStyle(ChatFormatting.GRAY));
            }
        } catch (IllegalArgumentException invalid) {
            tip.add(Component.translatable("mi.plc.nvram.invalid").withStyle(ChatFormatting.RED));
        }
    }
}
