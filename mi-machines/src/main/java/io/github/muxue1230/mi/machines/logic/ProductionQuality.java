package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Optional production inspection. MI-P supplies the acceptance mask, never a count or a new item.
 * A lot freezes its position and masks on the first output attempt. The ledger belongs to the
 * emitting station. Parallel workpieces reserve disjoint positions even when output is blocked.
 * Counters only advance when the corresponding products actually leave the station.
 */
public final class ProductionQuality {
    public static final String CHANNEL = "mi_physics:production/v2";
    private static volatile Function<CompoundTag, CompoundTag> inspector;
    private long checked, accepted;
    private int cursor;
    private int lastCount, lastGood, lastBand;
    private String lastCause = "", adjustment = "";
    private boolean melt;

    @SuppressWarnings("unchecked")
    public static void install(Object hook) {
        if (hook instanceof Function<?, ?> supplied) {
            inspector = (Function<CompoundTag, CompoundTag>) supplied;
            MiCore.LOGGER.info("Enabled optional {} production inspection", CHANNEL);
        }
    }

    static boolean enabled() { return inspector != null; }

    private static int inspect(ProductionLot lot, ResourceLocation id) {
        var profile = MaterialCatalogue.lookup(id);
        if (profile == null || profile.family() == MaterialCatalogue.Family.ORGANIC) return -1;
        try {
            var result = inspector.apply(lot.request(profile));
            if (result == null || !result.contains("mask", Tag.TAG_INT)) return -1;
            int mask = result.getInt("mask");
            if (mask < 0 || mask > 255) return -1;
            int band = Integer.bitCount(mask);
            if (band < lot.state().getInt("worst")) {
                lot.state().putInt("worst", band);
                lot.state().putString("cause", result.getString("cause"));
                lot.state().putString("adjustment", result.getString("adjustment"));
            }
            return mask;
        } catch (RuntimeException invalid) {
            MiCore.LOGGER.warn("Cannot grade this output, leaving recipe unchanged", invalid);
            return -1;
        }
    }

    private int[] masks(ProductionLot lot, List<ResourceLocation> ids) {
        var state = lot.state();
        if (state.contains("masks")) return state.getIntArray("masks");
        int[] masks = new int[ids.size()];
        state.putInt("position", cursor);
        state.putString("cause", "NONE");
        state.putString("adjustment", "NONE");
        state.putInt("worst", 8);
        for (int i = 0; i < masks.length; i++) masks[i] = inspect(lot, ids.get(i));
        state.putIntArray("masks", masks);
        return masks;
    }

    private static ItemStack graded(ProductionLot lot, ItemStack original, int count, int band) {
        var product = original.copyWithCount(count);
        lot.carryPurity(product);
        product.set(MiDataComponents.WORKMANSHIP.get(), band);
        // Installed rolls store wear on the actual stack, unlike maintenance parts with a WearState.
        if (product.isDamageableItem() && BuiltInRegistries.ITEM.getKey(product.getItem()).getPath().endsWith("_roll")) {
            int limit = Math.max(1, (int) Math.round(product.getMaxDamage() * MiDataComponents.serviceFactor(band)));
            product.set(DataComponents.MAX_DAMAGE, limit);
            // Tempering changes capacity, but it must not repair a used roll for free.
            int worn = (int) Math.round(limit * Math.clamp(lot.state().getDouble("tool_wear"), 0, 1));
            product.setDamageValue(Math.min(Math.max(product.getDamageValue(), worn), limit - 1));
        }
        return product;
    }

    private static int count(int mask, int offset, int quantity) {
        int good = Integer.bitCount(mask) * (quantity / 8);
        for (int i = 0; i < quantity % 8; i++) if ((mask & 1 << ((offset + i) & 7)) != 0) good++;
        return good;
    }

    private void record(ProductionLot lot, int total, int good, int band) {
        var state = lot.state();
        if (!state.contains("count")) cursor = (cursor + total) & 7;
        state.putInt("count", total);
        state.putInt("good", good);
        state.putInt("band", band);
    }

    /** The primary recipe output determines the inspection unit. An explicit assay always wins. */
    public void outputs(@Nullable ProductionLot lot, ProcessRecipe recipe, List<ItemStack> items, List<TemperedFluid> fluids) {
        if (lot == null) return;
        if (!items.isEmpty()) grade(lot, items);
        else if (recipe.outputPurity().isEmpty() && recipe.fluidOutputs().stream()
                .noneMatch(o -> !o.byproduct() && o.purity().isPresent())) melt(lot, fluids);
    }

    /** Project all real primary outputs as good or second grade, preserving IDs and existing components. */
    public void grade(@Nullable ProductionLot lot, List<ItemStack> main) {
        if (lot == null || main.isEmpty()) return;
        int[] masks = masks(lot, main.stream().map(s -> BuiltInRegistries.ITEM.getKey(s.getItem())).toList());
        if (masks.length != main.size()) return;
        int position = lot.state().getInt("position");
        int total = 0, passed = 0, worst = 8;
        List<ItemStack> split = new ArrayList<>();
        for (int i = 0; i < main.size(); i++) {
            var stack = main.get(i);
            int mask = masks[i];
            if (mask < 0) {
                split.add(stack);
                continue;
            }
            int n = stack.getCount(), good = count(mask, position + total, n);
            int band = Integer.bitCount(mask);
            if (good > 0) split.add(graded(lot, stack, good, band));
            if (n > good) split.add(graded(lot, stack, n - good, 0));
            total += n;
            passed += good;
            worst = Math.min(worst, band);
        }
        record(lot, total, passed, worst);
        main.clear();
        main.addAll(split);
    }

    /** One unsplit output slot represents a single assembly or bundle. */
    public ItemStack single(@Nullable ProductionLot lot, ItemStack stack) {
        if (lot == null || stack.isEmpty()) return stack;
        int[] masks = masks(lot, List.of(BuiltInRegistries.ITEM.getKey(stack.getItem())));
        if (masks.length != 1 || masks[0] < 0) return stack;
        int good = count(masks[0], lot.state().getInt("position"), 1);
        int band = Integer.bitCount(masks[0]);
        record(lot, 1, good, band);
        return graded(lot, stack, stack.getCount(), good == 0 ? 0 : band);
    }

    /** A tank holds one homogeneous heat. Only downgrade unspecified industrial-grade molten metal. */
    public void melt(@Nullable ProductionLot lot, List<TemperedFluid> fluids) {
        if (lot == null || fluids.size() != 1) return;
        var fluid = fluids.getFirst();
        var id = BuiltInRegistries.FLUID.getKey(fluid.fluid());
        var profile = MaterialCatalogue.lookup(id);
        if (profile == null || profile.family() != MaterialCatalogue.Family.METAL
                || fluid.purity() != PurityGrade.INDUSTRIAL) return;
        int[] masks = masks(lot, List.of(id));
        if (masks.length != 1 || masks[0] < 0) return;
        int good = count(masks[0], lot.state().getInt("position"), 1);
        record(lot, 1, good, Integer.bitCount(masks[0]));
        lot.state().putBoolean("melt", true);
        if (good == 0) fluids.set(0, fluid.withPurity(PurityGrade.CRUDE));
    }

    public void commit(@Nullable ProductionLot lot) {
        if (lot == null) return;
        var state = lot.state();
        if (state.getInt("count") <= 0 || state.getBoolean("committed")) return;
        state.putBoolean("committed", true);
        lastCount = state.getInt("count");
        lastGood = state.getInt("good");
        lastBand = state.getInt("band");
        lastCause = state.getString("cause");
        adjustment = state.getString("adjustment");
        melt = state.getBoolean("melt");
        checked += lastCount;
        accepted += lastGood;
    }

    public void data(DataPointSink sink) { data(sink, ""); }

    void data(DataPointSink sink, String prefix) {
        if (checked == 0) return;
        sink.put(prefix + "quality_checked", checked);
        sink.put(prefix + "quality_accepted", accepted);
        sink.put(prefix + "quality_second", checked - accepted);
        sink.put(prefix + "quality_yield", accepted * 100.0 / checked);
        sink.put(prefix + "quality_last_yield", lastCount <= 0 ? 0 : lastGood * 100.0 / lastCount);
        sink.put(prefix + "quality_grade", lastBand);
        sink.put(prefix + "quality_cause", lastCause);
        sink.put(prefix + "quality_adjustment", adjustment);
        sink.put(prefix + "quality_melt", melt);
    }

    public void save(CompoundTag root) {
        if (checked == 0 && cursor == 0) return;
        var data = new CompoundTag();
        data.putInt("cursor", cursor);
        data.putLong("checked", checked);
        data.putLong("accepted", accepted);
        data.putInt("last_count", lastCount);
        data.putInt("last_good", lastGood);
        data.putInt("last_band", lastBand);
        data.putString("cause", lastCause);
        data.putString("adjustment", adjustment);
        data.putBoolean("melt", melt);
        root.put("production_quality", data);
    }

    public void load(CompoundTag root) {
        var data = root.getCompound("production_quality");
        checked = Math.max(0, data.getLong("checked"));
        accepted = Math.clamp(data.getLong("accepted"), 0L, checked);
        cursor = (data.contains("cursor") ? data.getInt("cursor") : (int) checked) & 7;
        lastCount = Math.max(0, data.getInt("last_count"));
        lastGood = Math.clamp(data.getInt("last_good"), 0, lastCount);
        lastBand = Math.clamp(data.getInt("last_band"), 0, 8);
        lastCause = data.getString("cause");
        adjustment = data.getString("adjustment");
        melt = data.getBoolean("melt");
    }
}
