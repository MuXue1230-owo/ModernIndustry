package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.core.machine.WearState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * 设施的一个耗损部件（颚板、内衬、轧辊……），写在结构 JSON 的 parameters.wear 里：
 * <pre>{@code
 * "wear": [
 *   { "part": "jaw_plate", "life": 5000, "per": "batch",
 *     "replace": { "item": "mi:jaw_plate", "count": 2 } },
 *   { "part": "lining", "life_hours": 100, "per": "running", "overheat": true,
 *     "replace": { "item": "mi:refractory_bricks", "count": 32 } }
 * ]
 * }</pre>
 * per = batch：每完成一批磨损 1；per = running：运行中每 tick 磨损 1。overheat = true 时，
 * 超过热模型的 overheat 温度按超限倍数加速（最多 10 倍）。手持 replace 的物品右键控制器即可更换（运行中也可以）。
 * <p>
 * replace 里可以列替代件：{@code "alternatives": [{ "item": "mi:carbon_tool_steel_tool", "life": 0.25, "treated": true }]}，
 * life 是相对主件的寿命倍数，treated = true 时只收淬过火的件（淬火回火或淬火未回火）。热处理的寿命倍数照常叠加。
 */
record WearPart(WearState state, boolean perBatch, boolean overheat, @Nullable Item replaceItem, int replaceCount,
                java.util.List<Alt> alternatives) {

    /** 替代件：寿命倍数和是否必须热处理。 */
    record Alt(Item item, double life, boolean treated) {}

    WearPart(WearState state, boolean perBatch, boolean overheat, @Nullable Item replaceItem, int replaceCount) {
        this(state, perBatch, overheat, replaceItem, replaceCount, java.util.List.of());
    }

    /** 这件东西能不能换上这个部件；能的话返回新件的寿命倍数（含热处理），不能返回 -1。 */
    double lifeFor(net.minecraft.world.item.ItemStack stack) {
        double treat = io.github.muxue1230.mi.core.registry.MiDataComponents.lifeFactor(stack);
        if (replaceItem != null && stack.is(replaceItem)) return treat;
        for (Alt a : alternatives) {
            if (!stack.is(a.item())) continue;
            if (a.treated() && !io.github.muxue1230.mi.core.registry.MiDataComponents.hardened(stack)) return -1;
            return a.life() * treat;
        }
        return -1;
    }
    static WearPart parse(CompoundTag t) {
        String name = t.getString("part");
        long life = t.contains("life_hours") ? Math.round(t.getDouble("life_hours") * 3600 * 20) : t.getLong("life");
        boolean perBatch = !"running".equals(t.getString("per"));
        Item item = null;
        int count = 1;
        java.util.List<Alt> alts = new java.util.ArrayList<>();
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
        return new WearPart(new WearState(name.isEmpty() ? "part" : name, Math.max(1, life)), perBatch, t.getBoolean("overheat"),
                item, count, java.util.List.copyOf(alts));
    }

    private static @Nullable Item item(String s) {
        ResourceLocation id = ResourceLocation.tryParse(s);
        Item found = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
        return found == Items.AIR ? null : found;
    }

    String name() {
        return state.name();
    }
}
