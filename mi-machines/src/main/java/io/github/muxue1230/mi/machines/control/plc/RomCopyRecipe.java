package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.MiControl;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * 工作台 ROM 复制配方（设计规格 §3.6.2 / D31）：
 * 1 块已烧录程序的 ROM + 1 块容量足够的空 ROM → 输出烧录好相同程序的新 ROM，原源 ROM 保留在合成栏。
 */
public final class RomCopyRecipe extends CustomRecipe {
    public RomCopyRecipe(CraftingBookCategory category) {
        super(category);
    }

    private record Pair(int srcIdx, ItemStack src, ItemStack dst) {}

    private static Pair findPair(CraftingInput input) {
        int srcIdx = -1;
        ItemStack src = ItemStack.EMPTY;
        ItemStack dst = ItemStack.EMPTY;
        for (int i = 0; i < input.size(); i++) {
            ItemStack s = input.getItem(i);
            if (s.isEmpty()) continue;
            if (!(s.getItem() instanceof PlcRomItem)) return null;
            if (PlcRomItem.hasProgram(s)) {
                if (!src.isEmpty()) return null;
                src = s;
                srcIdx = i;
            } else {
                if (!dst.isEmpty()) return null;
                dst = s;
            }
        }
        if (src.isEmpty() || dst.isEmpty()) return null;
        PlcHardware.RomSpec dstSpec = PlcHardware.romOf(dst);
        int cost = PlcRomItem.storedCost(src);
        if (cost <= 0) cost = PlcProgram.parse(PlcRomItem.readProgram(src)).cost();
        if (dstSpec == null || cost > dstSpec.capacity()) return null;
        return new Pair(srcIdx, src, dst);
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return findPair(input) != null;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        Pair p = findPair(input);
        if (p == null) return ItemStack.EMPTY;
        ItemStack out = p.dst.copyWithCount(1);
        return PlcRomItem.copyInto(p.src, out) ? out : ItemStack.EMPTY;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
        NonNullList<ItemStack> rem = NonNullList.withSize(input.size(), ItemStack.EMPTY);
        Pair p = findPair(input);
        if (p != null) {
            rem.set(p.srcIdx, p.src.copyWithCount(1));
        }
        return rem;
    }

    @Override
    public boolean canCraftInDimensions(int w, int h) {
        return w * h >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return MiControl.ROM_COPY_SERIALIZER.get();
    }
}
