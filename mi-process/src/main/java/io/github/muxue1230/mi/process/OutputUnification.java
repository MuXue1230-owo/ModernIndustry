package io.github.muxue1230.mi.process;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 产物统一（开发规格 v1 §8.2 / 兼容规划 v2 D3）：装了别的模组、它也有同一种材料时，工艺配方的产物改成那个模组的物品，
 * 整个整合包里这种材料只有一种物品作为主产物。原料一侧走 c: 标签（见 tools/unify.py），不受影响。
 *
 * <p>规则数据化在 {@code data/mi/compat/unification.json}（整合包可通过数据包覆盖），
 * 在 {@link ProcessRecipe.ItemOutput#stack()} 访问时动态解析，因此支持 {@code /reload} 与服务端→客户端同步，
 * 且不依赖配方与监听器的加载顺序。旧存档里的 MI 物品仍挂 c: 标签，照样能当原料用。
 */
public final class OutputUnification {
    private static volatile Map<Item, Item> replace = Map.of();

    private OutputUnification() {}

    /** 注册单条替换（兼容旧调用方）：{@code from} 的产物改成候选里第一个已注册的物品。 */
    public static synchronized void prefer(Item from, List<ResourceLocation> candidates) {
        Map<Item, Item> next = new LinkedHashMap<>(replace);
        for (ResourceLocation id : candidates) {
            var to = BuiltInRegistries.ITEM.getOptional(id);
            if (to.isPresent() && to.get() != from) {
                next.put(from, to.get());
                replace = Collections.unmodifiableMap(next);
                return;
            }
        }
        next.remove(from);
        replace = Collections.unmodifiableMap(next);
    }

    /**
     * 按数据表整体重载产物统一规则。
     *
     * @param rules      源物品 ID → 候选目标物品 ID 列表（按优先顺序）；候选为空列表表示该物品不替换
     * @param modAllowed 目标命名空间是否允许（例如跳过已在 mi-common.toml 关闭的兼容模组）
     */
    public static synchronized void reload(Map<ResourceLocation, List<ResourceLocation>> rules, Predicate<String> modAllowed) {
        Map<Item, Item> next = new LinkedHashMap<>();
        for (var e : rules.entrySet()) {
            var fromOpt = BuiltInRegistries.ITEM.getOptional(e.getKey());
            if (fromOpt.isEmpty()) continue;
            Item from = fromOpt.get();
            for (ResourceLocation candidate : e.getValue()) {
                if (!modAllowed.test(candidate.getNamespace())) continue;
                var toOpt = BuiltInRegistries.ITEM.getOptional(candidate);
                if (toOpt.isPresent() && toOpt.get() != from) {
                    next.put(from, toOpt.get());
                    break;
                }
            }
        }
        replace = Collections.unmodifiableMap(next);
    }

    /** 导出当前生效映射的 ID 快照（用于服务端同步到客户端）。 */
    public static Map<ResourceLocation, ResourceLocation> snapshot() {
        Map<ResourceLocation, ResourceLocation> out = new LinkedHashMap<>();
        replace.forEach((from, to) -> out.put(BuiltInRegistries.ITEM.getKey(from), BuiltInRegistries.ITEM.getKey(to)));
        return out;
    }

    /** 客户端应用服务端同步来的映射表。 */
    public static synchronized void applySync(Map<ResourceLocation, ResourceLocation> synced) {
        Map<Item, Item> next = new LinkedHashMap<>();
        synced.forEach((fromId, toId) -> {
            var from = BuiltInRegistries.ITEM.getOptional(fromId);
            var to = BuiltInRegistries.ITEM.getOptional(toId);
            if (from.isPresent() && to.isPresent() && from.get() != to.get()) {
                next.put(from.get(), to.get());
            }
        });
        replace = Collections.unmodifiableMap(next);
    }

    /** 这个物品的产物被别的模组的同种物品替代了（JEI / EMI 里隐藏）。 */
    public static boolean replaced(Item item) {
        return replace.containsKey(item);
    }

    /** 返回所有被替代、应在配方查看器中隐藏的物品列表（JEI 与 EMI 共用）。 */
    public static List<ItemStack> hiddenItems() {
        List<ItemStack> hidden = new ArrayList<>();
        for (Item item : replace.keySet()) {
            hidden.add(new ItemStack(item));
        }
        return hidden;
    }

    /** 返回物品被统一后的目标物品（未统一则返回自身）。 */
    public static Item targetOf(Item item) {
        return replace.getOrDefault(item, item);
    }

    public static ItemStack apply(ItemStack stack) {
        Item to = replace.get(stack.getItem());
        return to == null ? stack : stack.transmuteCopy(to, stack.getCount());
    }
}
