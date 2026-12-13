package io.github.muxue1230.mi.process;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 产物统一（开发规格 v1 §8.2）：装了别的模组、它也有同一种材料时，工艺配方的产物改成那个模组的物品，
 * 整个整合包里这种材料只有一种物品作为主产物。原料一侧早就走 c: 标签（见 tools/unify.py），不受影响。
 *
 * <p>只在读配方时替换（服务端读 JSON、客户端收同步包都过 {@link ProcessRecipe.ItemOutput#CODEC}），
 * 运行中的设施和已有存档里的物品不动；旧物品仍挂 c: 标签，照样能当原料用。
 */
public final class OutputUnification {
    private static final Map<Item, Item> REPLACE = new HashMap<>();

    private OutputUnification() {}

    /** 模组构造阶段调用：{@code from} 的产物改成候选里第一个已注册的物品（按优先顺序）。 */
    public static void prefer(Item from, List<ResourceLocation> candidates) {
        for (ResourceLocation id : candidates) {
            var to = BuiltInRegistries.ITEM.getOptional(id);
            if (to.isPresent() && to.get() != from) {
                REPLACE.put(from, to.get());
                return;
            }
        }
    }

    /** 这个物品的产物被别的模组的同种物品替代了（JEI 里可以隐藏）。 */
    public static boolean replaced(Item item) {
        return REPLACE.containsKey(item);
    }

    public static ItemStack apply(ItemStack stack) {
        Item to = REPLACE.get(stack.getItem());
        return to == null ? stack : stack.transmuteCopy(to, stack.getCount());
    }
}
