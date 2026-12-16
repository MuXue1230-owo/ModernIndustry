package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.core.machine.WearState;
import io.github.muxue1230.mi.machines.MiItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 设施的一个耗损部件（颚板、内衬、刀具、电极、拉拔模……），写在结构 JSON 的 parameters.wear 里：
 * <pre>{@code
 * "wear": [
 *   { "part": "jaw_plate", "life": 5000, "per": "batch",
 *     "replace": { "item": "mi:jaw_plate", "count": 2 },
 *     "swap": { "hot": false, "seconds": 60, "scrap": "mi:worn_jaw_plate", "scrap_count": 2 } }
 * ]
 * }</pre>
 */
record WearPart(WearState state, boolean perBatch, boolean overheat, @Nullable Item replaceItem, int replaceCount,
                List<Alt> alternatives, SwapRule swap) {

    /** 替代件：寿命倍数和是否必须热处理。 */
    record Alt(Item item, double life, boolean treated) {}

    /** 换件规则：是否允许热换、换件时长（秒）、允许换件的最高炉温 °C（<= 0 不限）、换下废件与数量。 */
    record SwapRule(boolean hot, int seconds, double maxTempC, @Nullable Item scrapItem, int scrapCount) {
        ItemStack scrapStack() {
            return scrapItem == null || scrapCount <= 0 ? ItemStack.EMPTY : new ItemStack(scrapItem, scrapCount);
        }
    }

    WearPart(WearState state, boolean perBatch, boolean overheat, @Nullable Item replaceItem, int replaceCount) {
        this(state, perBatch, overheat, replaceItem, replaceCount, List.of(), defaultSwap(state.name(), replaceCount));
    }

    /** 这件东西能不能换上这个部件；能的话返回新件的寿命倍数（含热处理），不能返回 -1。 */
    double lifeFor(ItemStack stack) {
        if (stack.isEmpty()) return -1;
        double treat = io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(stack);
        if (replaceItem != null && stack.is(replaceItem)) return treat;
        for (Alt a : alternatives) {
            if (!stack.is(a.item())) continue;
            if (a.treated() && !io.github.muxue1230.mi.core.registry.MiDataComponents.hardened(stack)) return -1;
            return a.life() * treat;
        }
        return -1;
    }

    boolean accepts(ItemStack stack) {
        return lifeFor(stack) > 0;
    }

    static WearPart parse(CompoundTag t) {
        String name = t.getString("part");
        if (name.isEmpty()) name = "part";
        long life = t.contains("life_hours") ? Math.round(t.getDouble("life_hours") * 3600 * 20) : t.getLong("life");
        boolean perBatch = !"running".equals(t.getString("per"));
        Item item = null;
        int count = 1;
        List<Alt> alts = new ArrayList<>();
        if (t.contains("replace")) {
            CompoundTag r = t.getCompound("replace");
            item = item(r.getString("item"));
            count = Math.max(1, r.contains("count") ? r.getInt("count") : 1);
            for (net.minecraft.nbt.Tag x : r.getList("alternatives", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                CompoundTag a = (CompoundTag) x;
                Item alt = item(a.getString("item"));
                if (alt != null) alts.add(new Alt(alt, a.contains("life") ? a.getDouble("life") : 1.0, a.getBoolean("treated")));
            }
        }
        SwapRule rule = t.contains("swap") ? parseSwap(t.getCompound("swap"), name, count) : defaultSwap(name, count);
        WearState ws = new WearState(name, Math.max(1, life)).withSwap(rule.hot(), rule.seconds());
        return new WearPart(ws, perBatch, t.getBoolean("overheat"), item, count, List.copyOf(alts), rule);
    }

    private static SwapRule parseSwap(CompoundTag s, String name, int replaceCount) {
        SwapRule def = defaultSwap(name, replaceCount);
        boolean hot = s.contains("hot") ? s.getBoolean("hot") : def.hot();
        int seconds = s.contains("seconds") ? Math.max(0, s.getInt("seconds")) : def.seconds();
        double maxTemp = s.contains("max_temp") ? s.getDouble("max_temp") : def.maxTempC();
        Item scrap = s.contains("scrap") ? item(s.getString("scrap")) : def.scrapItem();
        int scrapCount = s.contains("scrap_count") ? Math.max(0, s.getInt("scrap_count")) : (scrap != null ? def.scrapCount() : 0);
        return new SwapRule(hot, seconds, maxTemp, scrap, scrapCount);
    }

    private static SwapRule defaultSwap(String name, int replaceCount) {
        return switch (name) {
            case "tool" -> new SwapRule(true, 2, 0, MiItems.WORN_MACHINING_TOOL.get(), replaceCount);
            case "electrodes" -> new SwapRule(true, 10, 0, null, 0);
            case "die" -> new SwapRule(false, 20, 0, MiItems.WORN_DRAWING_DIE.get(), replaceCount);
            case "jaw_plate" -> new SwapRule(false, 60, 0, MiItems.WORN_JAW_PLATE.get(), replaceCount);
            case "lining" -> new SwapRule(false, 300, 600, null, 0);
            default -> new SwapRule(false, 30, 0, null, 0);
        };
    }

    private static @Nullable Item item(String s) {
        if (s == null || s.isEmpty()) return null;
        ResourceLocation id = ResourceLocation.tryParse(s);
        Item found = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
        return found == Items.AIR ? null : found;
    }

    String name() {
        return state.name();
    }
}
