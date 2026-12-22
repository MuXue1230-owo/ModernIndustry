package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Measurements travel with the workpiece. No stacks or machine references are retained.
 * Data for a blocked output is carried through the same save as its recipe progress.
 */
public final class ProductionLot {
    private static final TagKey<Item> EXEMPT = TagKey.create(Registries.ITEM, ResourceLocation.parse("mi:purity_exempt"));
    private final CompoundTag state;

    private ProductionLot(CompoundTag data) { state = data; }

    public static @Nullable ProductionLot begin(ResourceLocation process) {
        if (!ProductionQuality.enabled() || !process.getNamespace().equals("mi")
                || process.getPath().equals("forging")) return null;
        var data = new CompoundTag();
        data.putString("process", process.getPath());
        return new ProductionLot(data);
    }

    public void save(CompoundTag tag) { tag.put("workpiece", state.copy()); }

    public static @Nullable ProductionLot load(CompoundTag tag) {
        if (!ProductionQuality.enabled()) return null;
        var data = tag.getCompound("workpiece");
        return data.getString("process").isEmpty() ? null : new ProductionLot(data.copy());
    }

    private void add(String key, double value) { state.putDouble(key, state.getDouble(key) + value); }

    /** One successful ore cut. Geological grade is independent of refined product purity. */
    void ore(int depositGrade, double wear) {
        state.putInt("ore_grade", depositGrade);
        measure(1, 1, 1, wear, 1);
    }

    public void sample(ItemStack stack, int count) {
        if (stack.isEmpty() || count <= 0 || stack.is(EXEMPT)) return;
        var grade = stack.getOrDefault(MiDataComponents.PURITY.get(), PurityGrade.CRUDE);
        if (!state.contains("item_purity") || grade.ordinal() < state.getInt("item_purity")) {
            state.putInt("item_purity", grade.ordinal());
        }
        if (stack.isDamageableItem() && state.getString("process").equals("heat_treatment")) {
            double worn = stack.getDamageValue() / (double) Math.max(1, stack.getMaxDamage());
            state.putDouble("tool_wear", Math.max(worn, state.getDouble("tool_wear")));
        }
        int band = MiDataComponents.workmanship(stack);
        accumulate(count, grade, band);
        if (stack.is(MiItems.POLYMERIZATION_CATALYST.get()) && stack.has(MiDataComponents.WORKMANSHIP.get())) {
            state.putInt("catalyst", state.contains("catalyst") ? Math.min(state.getInt("catalyst"), band) : band);
        }
    }

    /** Admission already checked the charge. Refilled input ports belong to the next batch. */
    PurityGrade admittedPurity() {
        if (!state.contains("item_purity")) return PurityGrade.ELECTRONIC;
        int ordinal = state.getInt("item_purity");
        return ordinal >= 0 && ordinal < PurityGrade.values().length ? PurityGrade.values()[ordinal] : PurityGrade.CRUDE;
    }

    private void accumulate(double units, PurityGrade grade, int band) {
        if (!state.contains("min_purity") || grade.ordinal() < state.getInt("min_purity")) {
            state.putInt("min_purity", grade.ordinal());
        }
        add("units", units);
        add("impurity", units * (1 - grade.minimumFraction()) * 1_000_000);
        add("workmanship", units * band);
    }

    /** Mechanical forming and remachining are not refining. Never override a recipe's explicit assay. */
    void carryPurity(ItemStack product) {
        if (product.has(MiDataComponents.PURITY.get())) return;
        int ordinal = state.getInt("min_purity");
        if (ordinal <= 0 || ordinal >= PurityGrade.values().length) return;
        switch (state.getString("process")) {
            case "drawing", "steam_hammer", "rolling_line", "precision_casting", "heat_treatment",
                    "machining_center", "jaw_crusher", "hand_crusher" ->
                    product.set(MiDataComponents.PURITY.get(), PurityGrade.values()[ordinal]);
        }
    }

    void sampleMonomer(TemperedFluid fluid, double meanSquaredError) {
        sample(fluid);
        add("cracking_squared", meanSquaredError * fluid.amount());
    }

    public void sample(TemperedFluid fluid) {
        if (fluid.isEmpty()) return;
        var id = BuiltInRegistries.FLUID.getKey(fluid.fluid());
        if (fluid.fluid() == Fluids.WATER) return;
        if (id.getPath().endsWith("_steam")) {
            // Low-pressure steam hammer. Supply pressure and superheat belong to the admitted charge.
            if (state.getString("process").equals("steam_hammer")) {
                add("steam_mass", fluid.amount());
                add("steam", fluid.amount() * Math.max(0, 1 - fluid.pressure() / 1_000_000.0));
                add("steam_cold", fluid.amount() * Math.max(0, (180 - Temperature.toCelsius(fluid.temperature())) / 100.0));
            }
            return;
        }
        add("fluid_mass", fluid.amount());
        double amount = fluid.amount() / (double) Units.INGOT_MB;
        accumulate(amount, fluid.purity(), 8);
        var sheet = MaterialCatalogue.lookup(id);
        if (sheet != null && sheet.family() == MaterialCatalogue.Family.METAL) {
            double offset = Temperature.toCelsius(fluid.temperature()) - sheet.solidusC() - 100;
            add("melt_mass", amount);
            add("superheat_squared", amount * offset * offset);
        }
    }

    private static double error(double actual, double low, double high) {
        if (high > low) return Math.abs((2 * actual - low - high) / (high - low));
        return 0;
    }

    void observe(double work, double rpm, double power, double wear, int temperature, long pressure,
                 int clean, ProcessRecipe.Conditions limits) {
        double heat = 0, stress = 0;
        if (limits.minTemperature().isPresent()) {
            int low = limits.minTemperature().get();
            // A minimum alone is an onset temperature. Allow some process headroom above it.
            double marginC = Math.clamp((Temperature.toCelsius(low) + 150) * .08, 15, 150);
            double high = limits.maxTemperature().isPresent() ? limits.maxTemperature().get() : low + 20 * marginC;
            heat = error(temperature, low, high);
            if (limits.maxTemperature().isEmpty()) heat = Math.min(1.5, heat * .6);
        }
        if (limits.minPressure().isPresent()) {
            long low = limits.minPressure().get();
            stress = limits.maxPressure().isPresent() ? error(pressure, low, limits.maxPressure().get())
                    : Math.max(0, 1 - (pressure - (double) low) / Math.max(1, .2 * low));
        }
        double reserve = limits.cleanliness() == 0 ? 1 : Math.clamp((clean - limits.cleanliness()) / 3.0, 0, 1);
        measure(work, rpm, power, wear, 1, heat, stress, reserve);
    }

    public void measure(double work, double rpm, double power, double wear, double cooling) {
        measure(work, rpm, power, wear, cooling, 0, 0, 1);
    }

    private void measure(double work, double rpm, double power, double wear, double cooling,
                         double heat, double pressure, double reserve) {
        if (!(work > 0) || !Double.isFinite(work) || state.contains("masks")) return;
        add("work", work);
        add("rpm_error", work * Math.abs(rpm - 1));
        add("power", work * Math.clamp(power, 0, 1));
        add("wear", work * Math.clamp(wear, 0, 1));
        add("cooling", work * Math.clamp(cooling, 0, 1));
        add("heat_squared", work * heat * heat);
        add("pressure_squared", work * pressure * pressure);
        add("reserve", work * reserve);
    }

    static double wear(java.util.List<WearPart> parts) {
        double loss = 0;
        for (var part : parts) loss = Math.max(loss, 1 - part.state().remaining());
        return loss;
    }

    private double mean(String key, double fallback) {
        double work = state.getDouble("work");
        return work > 0 ? state.getDouble(key) / work : fallback;
    }

    CompoundTag request(MaterialCatalogue.Sheet sheet) {
        var data = new CompoundTag();
        data.putString("process", state.getString("process"));
        if (state.contains("ore_grade")) data.putInt("ore_grade", state.getInt("ore_grade"));
        data.putInt("hardness", sheet.hardness());
        data.putInt("toughness", sheet.toughness());
        data.putDouble("thermal", sheet.thermal());
        data.putInt("electrical", sheet.conductivity());
        double units = state.getDouble("units");
        data.putDouble("ppm", units > 0 ? Math.clamp(state.getDouble("impurity") / units, 0, 1_000_000) : 0);
        data.putDouble("grade", units > 0 ? Math.clamp(state.getDouble("workmanship") / units, 0, 8) : 8);
        data.putDouble("rpm_error", Math.clamp(mean("rpm_error", 0), 0, 100));
        data.putDouble("power", Math.clamp(mean("power", 1), 0, 1));
        data.putDouble("cooling", Math.clamp(mean("cooling", 1), 0, 1));
        double catalystLoss = state.contains("catalyst") ? 1 - state.getInt("catalyst") / 8.0 : 0;
        data.putDouble("wear", Math.clamp(Math.max(catalystLoss, mean("wear", 0)), 0, 1));
        data.putDouble("clean", Math.clamp(mean("reserve", 1), 0, 1));
        double melt = state.getDouble("melt_mass");
        double offset = melt > 0 ? Math.sqrt(state.getDouble("superheat_squared") / melt) : 0;
        double heat = Math.max(offset / 150, Math.sqrt(mean("heat_squared", 0)));
        heat = Math.max(heat, Math.sqrt(state.getDouble("cracking_squared") / Math.max(1, state.getDouble("fluid_mass"))));
        double steam = Math.max(1, state.getDouble("steam_mass"));
        data.putDouble("heat", Math.clamp(Math.max(heat, state.getDouble("steam_cold") / steam), 0, 100));
        double stress = Math.max(state.getDouble("steam") / steam, Math.sqrt(mean("pressure_squared", 0)));
        data.putDouble("pressure", Math.clamp(stress, 0, 100));
        return data;
    }

    /** Retain vanilla recipe chances, including the original batch size. Simulate and insert the same roll. */
    static void items(@Nullable ProductionLot lot, ProcessRecipe recipe, int batches, RandomSource random,
                      List<ItemStack> main, List<ItemStack> by) {
        var outputs = recipe.itemOutputs();
        java.util.function.IntUnaryOperator roll = i -> {
            var item = outputs.get(i);
            int copies = 0;
            for (int batch = 0; batch < batches; batch++) {
                if (item.chance() >= 1f || random.nextFloat() < item.chance()) copies++;
            }
            return copies;
        };
        int[] rolls = lot == null ? null : lot.rolls(outputs.size(), roll);
        for (int i = 0; i < outputs.size(); i++) {
            var item = outputs.get(i);
            int copies = rolls == null ? roll.applyAsInt(i) : Math.clamp(rolls[i], 0, batches);
            if (copies == 0) continue;
            var stack = item.stack().copyWithCount(copies * item.stack().getCount());
            recipe.outputPurity().ifPresent(p -> stack.set(MiDataComponents.PURITY.get(), p));
            if (item.byproduct() && lot != null && lot.state.contains("catalyst")
                    && stack.is(MiItems.POLYMERIZATION_CATALYST.get())) {
                stack.set(MiDataComponents.WORKMANSHIP.get(), Math.clamp(lot.state.getInt("catalyst"), 0, 8));
            }
            (item.byproduct() ? by : main).add(stack);
        }
    }

    /** Chance-bearing coproducts must not reroll while the quality-split products wait for space. */
    private int[] rolls(int outputs, java.util.function.IntUnaryOperator roll) {
        int[] counts = state.getIntArray("rolls");
        if (counts.length != outputs) {
            counts = new int[outputs];
            for (int i = 0; i < outputs; i++) counts[i] = roll.applyAsInt(i);
            state.putIntArray("rolls", counts);
        }
        return counts;
    }

    CompoundTag state() { return state; }
}
