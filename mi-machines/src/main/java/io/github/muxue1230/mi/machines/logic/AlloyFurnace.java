package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.item.OffSpecAlloyItem;
import io.github.muxue1230.mi.material.MaterialForms;
import io.github.muxue1230.mi.material.MiMaterials;
import io.github.muxue1230.mi.material.alloy.AlloyCharge;
import io.github.muxue1230.mi.material.alloy.AlloyDefinition;
import io.github.muxue1230.mi.material.alloy.AlloyManager;
import io.github.muxue1230.mi.material.alloy.AlloyResolver;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 熔炉的「按配比投料」（主规格 2.5）。结构 JSON 的 parameters 里写：
 * <pre>{@code
 * "alloy_charge": {
 *   "items": 9,                     // 一炉几件（每件 144 mB）
 *   "output": "molten",             // molten = 出熔融合金；ingot = 直接出合金锭
 *   "duration": 400,
 *   "energy": {"medium": "mi:electric", "power": 300000},
 *   "min_temperature": 1000         // 可选，°C（有热模型的炉子）
 * }
 * }</pre>
 * 没有固定配方可做时，熔炉把进料口里属于合金成分的金属锭、粉和不合格合金锭当作炉料，按存量比例取一炉，
 * 按实际成分判定：合格出合金，偏离所有区间出带成分的不合格合金锭（只能回炉）。只有一种金属时不开炉。
 */
final class AlloyFurnace {
    static final ResourceLocation RECIPE_ID = MiConstants.id("alloy_charge");

    final int items;
    final boolean molten;
    final int duration;
    final List<ProcessRecipe.EnergyUse> energy;
    final Optional<Integer> minTemperature;

    private AlloyFurnace(int items, boolean molten, int duration, List<ProcessRecipe.EnergyUse> energy, Optional<Integer> minTemperature) {
        this.items = items;
        this.molten = molten;
        this.duration = duration;
        this.energy = energy;
        this.minTemperature = minTemperature;
    }

    static @Nullable AlloyFurnace parse(CompoundTag p) {
        if (!p.contains("alloy_charge")) return null;
        CompoundTag t = p.getCompound("alloy_charge");
        List<ProcessRecipe.EnergyUse> energy = new ArrayList<>();
        if (t.contains("energy")) {
            CompoundTag e = t.getCompound("energy");
            ResourceLocation medium = ResourceLocation.tryParse(e.getString("medium"));
            if (medium != null) energy.add(new ProcessRecipe.EnergyUse(new EnergyMedium(medium), e.getLong("power")));
        }
        return new AlloyFurnace(Math.max(2, t.contains("items") ? t.getInt("items") : 9),
                !"ingot".equals(t.getString("output")),
                Math.max(1, t.contains("duration") ? t.getInt("duration") : 400),
                List.copyOf(energy),
                t.contains("min_temperature") ? Optional.of(Temperature.ofCelsius(t.getDouble("min_temperature"))) : Optional.empty());
    }

    /** 一炉的计划：取哪些炉料、各几件，产出什么。 */
    record Charge(List<Map<ResourceLocation, Integer>> sources, int[] takes, ProcessRecipe recipe) {}

    /** 进料口里的一种炉料：成分 + 怎么认出它。 */
    private record Source(Map<ResourceLocation, Integer> composition, @Nullable Item pureItem) {}

    /** 合金成分涉及的材料 → 它们的锭和粉。 */
    private static Map<Item, ResourceLocation> pureItems(Set<ResourceLocation> materials) {
        Map<Item, ResourceLocation> out = new HashMap<>();
        for (ResourceLocation m : materials) {
            for (var form : List.of(MaterialForms.INGOT, MaterialForms.DUST)) {
                MiMaterials.item(m, form.id()).ifPresent(i -> out.put(i, m));
            }
        }
        return out;
    }

    private static boolean isOffSpec(ItemStack s) {
        return s.is(MiItems.OFF_SPEC_ALLOY.get()) && !OffSpecAlloyItem.composition(s).isEmpty();
    }

    /** 看进料口，规划一炉；炉料不够一炉、或只有一种金属（不是合金）时返回 null。 */
    @Nullable Charge plan(PortSet ports, ResourceLocation process) {
        var alloys = AlloyManager.INSTANCE.alloys();
        if (alloys.isEmpty()) return null;
        Set<ResourceLocation> materials = new LinkedHashSet<>();
        for (AlloyDefinition a : alloys) for (var c : a.components()) materials.add(c.material());
        Map<Item, ResourceLocation> pure = pureItems(materials);

        // 按成分合并：同一种金属的锭和粉是同一种炉料，成分相同的不合格合金锭也是
        Map<Map<ResourceLocation, Integer>, Integer> stock = new LinkedHashMap<>();
        for (var port : ports.itemIn) {
            for (ItemStack s : port.items()) {
                if (s.isEmpty()) continue;
                Map<ResourceLocation, Integer> comp;
                ResourceLocation m = pure.get(s.getItem());
                if (m != null) comp = Map.of(m, AlloyCharge.WHOLE);
                else if (isOffSpec(s)) comp = Map.copyOf(OffSpecAlloyItem.composition(s));
                else continue;
                stock.merge(comp, s.getCount(), Integer::sum);
            }
        }
        if (stock.isEmpty()) return null;
        List<Map<ResourceLocation, Integer>> sources = new ArrayList<>(stock.keySet());
        int[] available = new int[sources.size()];
        for (int i = 0; i < available.length; i++) available[i] = stock.get(sources.get(i));
        AlloyCharge.Plan plan = AlloyCharge.plan(sources, available, items, alloys);
        if (plan == null || !(plan.result() instanceof AlloyResolver.Result.Alloy || plan.result() instanceof AlloyResolver.Result.OffSpec)) {
            return null;
        }
        ProcessRecipe recipe = recipe(plan, process);
        return recipe == null ? null : new Charge(sources, plan.takes(), recipe);
    }

    private @Nullable ProcessRecipe recipe(AlloyCharge.Plan plan, ResourceLocation process) {
        List<ProcessRecipe.ItemOutput> itemOut = new ArrayList<>();
        List<ProcessRecipe.FluidOutput> fluidOut = new ArrayList<>();
        if (plan.result() instanceof AlloyResolver.Result.Alloy a) {
            ResourceLocation result = a.definition().result();
            if (molten) {
                Fluid f = BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath(result.getNamespace(), "molten_" + result.getPath()));
                if (f == Fluids.EMPTY) return null;
                fluidOut.add(new ProcessRecipe.FluidOutput(f, items * AlloyCharge.ITEM_MB, pourTemperature(result), false, 0));
            } else {
                Item ingot = MiMaterials.item(result, MaterialForms.INGOT.id()).orElse(null);
                if (ingot == null) return null;
                itemOut.add(new ProcessRecipe.ItemOutput(new ItemStack(ingot, items), 1f, false));
            }
        } else {
            ItemStack bad = new ItemStack(MiItems.OFF_SPEC_ALLOY.get(), items);
            bad.set(MiDataComponents.ALLOY_COMPOSITION.get(), Map.copyOf(plan.fractions()));
            itemOut.add(new ProcessRecipe.ItemOutput(bad, 1f, false));
        }
        ProcessRecipe.Conditions cond = minTemperature.isEmpty() ? ProcessRecipe.Conditions.NONE
                : new ProcessRecipe.Conditions(minTemperature, Optional.empty(), Optional.empty(), Optional.empty(), Map.of(), 0, Optional.empty());
        return new ProcessRecipe(process, List.of(), List.of(), itemOut, fluidOut, cond, duration, energy,
                Optional.empty(), 0, 0L, List.of());
    }

    /** 出炉温度：合金熔点以上 70 K（熔点未知时 1000 °C）。 */
    private static int pourTemperature(ResourceLocation material) {
        int mp = MiApi.materials().material(material).map(m -> m.properties().meltingPoint()).orElse(0);
        return mp > 0 ? mp + 700 : Temperature.ofCelsius(1000);
    }

    /** 投料：按计划从进料口取走炉料。 */
    static void take(PortSet ports, Charge charge, @org.jetbrains.annotations.Nullable ProductionLot lot) {
        var alloys = AlloyManager.INSTANCE.alloys();
        Set<ResourceLocation> materials = new LinkedHashSet<>();
        for (AlloyDefinition a : alloys) for (var c : a.components()) materials.add(c.material());
        Map<Item, ResourceLocation> pure = pureItems(materials);
        for (int i = 0; i < charge.takes().length; i++) {
            int n = charge.takes()[i];
            if (n <= 0) continue;
            Map<ResourceLocation, Integer> comp = charge.sources().get(i);
            ports.extractItems(s -> {
                ResourceLocation m = pure.get(s.getItem());
                if (m != null) return comp.size() == 1 && comp.getOrDefault(m, 0) == AlloyCharge.WHOLE;
                return isOffSpec(s) && Objects.equals(Map.copyOf(OffSpecAlloyItem.composition(s)), comp);
            }, n, lot);
        }
    }
}
