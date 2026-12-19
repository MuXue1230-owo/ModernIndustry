package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.core.nbt.LongTextNbt;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.image.Mirm;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;

import java.util.List;

/** Executable ROM bytes and an optional, independent editor attachment. No live CPU state travels with the chip. */
public class PlcRomItem extends Item {
    static final String IMAGE = "mi_rom_image";
    static final String SOURCE = "mi_rom_source";
    private static final String LEGACY = "mi_rom_program";
    private static final String ROLE = "mi_rom_role";
    private static final String NAME = "mi_rom_name";
    private static final String AUTHOR = "mi_rom_author";
    private static final String LICENSE = "mi_rom_license";

    private final PlcHardware.RomSpec spec;

    public PlcRomItem(PlcHardware.RomSpec spec, Properties properties) {
        super(properties.stacksTo(1));
        this.spec = spec;
    }

    public PlcHardware.RomSpec spec() { return spec; }

    private static CompoundTag contents(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? new CompoundTag() : data.copyTag();
    }

    public static boolean legacy(ItemStack stack) {
        CompoundTag tag = contents(stack);
        return !tag.contains(IMAGE) && !tag.contains(SOURCE) && LongTextNbt.contains(tag, LEGACY);
    }

    /** For the editor, card export and the explicit legacy migration only. */
    public static String readProgram(ItemStack stack) {
        CompoundTag tag = contents(stack);
        if (tag.contains(SOURCE)) {
            try {
                return ProgramText.decompressSource(BinaryTags.get(tag, SOURCE, ProgramText.MAX_UNCOMPRESSED_BYTES));
            } catch (IllegalArgumentException damaged) {
                return "";
            }
        }
        if (tag.contains(IMAGE) || !LongTextNbt.contains(tag, LEGACY)) return "";
        String old = LongTextNbt.read(tag, LEGACY);
        return old.length() <= ProgramText.MAX_LENGTH ? old : "";
    }

    /** A malformed or unknown chip is never treated as a blank destination. */
    public static boolean hasProgram(ItemStack stack) {
        if (stack.isEmpty()) return false;
        CompoundTag tag = contents(stack);
        return tag.contains(IMAGE) || tag.contains(SOURCE) || tag.contains(LEGACY) || tag.contains(LEGACY + "_chunks");
    }

    public static byte[] readImage(ItemStack stack) {
        var spec = PlcHardware.romOf(stack);
        if (spec == null) return new byte[0];
        return BinaryTags.get(contents(stack), IMAGE, spec.capacity());
    }

    public static int storedCost(ItemStack stack) {
        var spec = PlcHardware.romOf(stack);
        if (spec == null) return 0;
        try {
            return BinaryTags.size(contents(stack), IMAGE, spec.capacity());
        } catch (IllegalArgumentException bad) {
            return -1;
        }
    }

    /** Validate before touching the original component. Empty source is valid on a binary-only chip. */
    public static boolean writeImage(ItemStack stack, byte[] image, String source) {
        return writeImage(stack, image, source, false);
    }

    static boolean writeBios(ItemStack stack, byte[] image, String source) {
        return writeImage(stack, image, source, true);
    }

    private static boolean writeImage(ItemStack stack, byte[] image, String source, boolean boot) {
        var spec = PlcHardware.romOf(stack);
        if (spec == null || image.length > spec.capacity() || source.length() > ProgramText.MAX_LENGTH
                || image.length == 0 && !source.isEmpty()) return false;
        try {
            if (image.length > 0) Mirm.read(image);
            CompoundTag data = contents(stack);
            LongTextNbt.write(data, LEGACY, "");
            data.remove("mi_rom_cost");
            if (boot && image.length > 0) data.putString(ROLE, "BIOS");
            else if ("BIOS".equals(data.getString(ROLE))) data.remove(ROLE);
            BinaryTags.put(data, IMAGE, image, spec.capacity());
            BinaryTags.put(data, SOURCE, source.isEmpty() ? new byte[0] : ProgramText.compressSource(source),
                    ProgramText.MAX_UNCOMPRESSED_BYTES);
            ProgramPackage pkg = ProgramPackage.parse(source);
            label(data, NAME, pkg.name());
            label(data, AUTHOR, pkg.author());
            label(data, LICENSE, pkg.license());
            if (data.isEmpty()) stack.remove(DataComponents.CUSTOM_DATA);
            else stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static void label(CompoundTag tag, String key, String text) {
        if (text.isEmpty()) tag.remove(key);
        else tag.putString(key, text.substring(0, text.offsetByCodePoints(0, Math.min(128, text.codePointCount(0, text.length())))));
    }

    static boolean canCopy(ItemStack src, ItemStack dst) {
        var spec = PlcHardware.romOf(dst);
        if (spec == null || hasProgram(dst)) return false;
        try {
            byte[] bytes = readImage(src);
            if (bytes.length == 0 || bytes.length > spec.capacity()) return false;
            Mirm.read(bytes);
            return true;
        } catch (IllegalArgumentException bad) {
            return false;
        }
    }

    public static boolean copyInto(ItemStack src, ItemStack dst) {
        if (!canCopy(src, dst) || !writeImage(dst, readImage(src), readProgram(src), bios(src))) return false;
        if (!bios(src)) setRescue(dst, rescue(src));
        return true;
    }

    public static boolean bios(ItemStack chip) {
        return chip.getItem() instanceof PlcRomItem && "BIOS".equals(contents(chip).getString(ROLE));
    }

    public static boolean rescue(ItemStack chip) {
        return chip.getItem() instanceof PlcRomItem && "RESCUE".equals(contents(chip).getString(ROLE));
    }

    public static void setRescue(ItemStack chip, boolean rescue) {
        if (chip.getItem() instanceof PlcRomItem && !bios(chip)) {
            CustomData.update(DataComponents.CUSTOM_DATA, chip, tag -> {
                if (rescue) tag.putString(ROLE, "RESCUE");
                else tag.remove(ROLE);
            });
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (!player.isShiftKeyDown() || bios(stack)) return InteractionResultHolder.pass(stack);
        if (!level.isClientSide) {
            setRescue(stack, !rescue(stack));
            player.displayClientMessage(Component.translatable(rescue(stack) ? "mi.plc.rescue" : "mi.plc.library"), true);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(bios(stack) ? "mi.plc.bios.chip" : rescue(stack) ? "mi.plc.rescue" : "mi.plc.library")
                .withStyle(bios(stack) ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY));
        if (!hasProgram(stack)) {
            tooltip.add(Component.translatable("mi.plc.rom.empty", spec.capacity()).withStyle(ChatFormatting.GRAY));
            return;
        }
        CompoundTag tag = contents(stack);
        String name = tag.getString(NAME), author = tag.getString(AUTHOR);
        if (!name.isEmpty()) tooltip.add(Component.literal(name + (author.isEmpty() ? "" : " · " + author)).withStyle(ChatFormatting.AQUA));
        int bytes = storedCost(stack);
        if (bytes > 0) tooltip.add(Component.translatable("mi.plc.rom.used", bytes, spec.capacity()).withStyle(ChatFormatting.GRAY));
        else tooltip.add(Component.translatable(legacy(stack) ? "mi.plc.rom.legacy" : "mi.plc.rom.invalid").withStyle(ChatFormatting.GOLD));
    }

    @Override
    public boolean isFoil(ItemStack stack) { return hasProgram(stack); }
}
