package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Optional MI-P adapter. Core owns port ordering, work measurements and atomic output;
 * the add-on owns material selection, process limits, inspection and the replacement stack.
 * A missing or incompatible add-on always leaves the ordinary plate path available.
 */
public final class PressQuality {
    public static final String ADDON = "mi_physics";
    public static final String CHANNEL = "mi_physics:forming/v1";
    private static final ResourceLocation DIE = ResourceLocation.fromNamespaceAndPath(ADDON, "die_insert");
    private static volatile BiFunction<List<ItemStack>, CompoundTag, ItemStack> inspector;

    @SuppressWarnings("unchecked")
    public static void install(Object callback) {
        if (callback instanceof BiFunction<?, ?, ?> handler) {
            inspector = (BiFunction<List<ItemStack>, CompoundTag, ItemStack>) handler;
            MiCore.LOGGER.info("Enabled optional {} press inspection", CHANNEL);
        }
    }

    static @Nullable PressQuality forProcess(ResourceLocation process) {
        return inspector != null && process.equals(MiConstants.id("forging")) ? new PressQuality() : null;
    }

    private long checked, accepted;
    private String lastDefect = "";
    private @Nullable CompoundTag sample;
    private double work, rpmDeviation, power;
    private ItemStack result = ItemStack.EMPTY;
    private boolean passed;
    private String defect = "";

    private PressQuality() {}

    private static boolean eligible(ProcessRecipe recipe, int batches) {
        if (batches != 1 || recipe.itemInputs().size() != 1 || recipe.itemOutputs().size() != 1
                || !recipe.fluidInputs().isEmpty() || !recipe.fluidOutputs().isEmpty()
                || !recipe.operations().isEmpty() || recipe.outputPurity().isPresent()) return false;
        var in = recipe.itemInputs().getFirst();
        var out = recipe.itemOutputs().getFirst();
        return in.consumed() && in.count() == 1 && !out.byproduct()
                && out.chance() == 1 && out.stack().getCount() == 1;
    }

    private static boolean valid(@Nullable ItemStack stack) {
        return stack != null && stack.getCount() == 1
                && ADDON.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace());
    }

    void admit(ProcessRecipe recipe, int batches, PortSet ports) {
        clear();
        if (!eligible(recipe, batches)) return;
        var ingredient = recipe.itemInputs().getFirst().ingredient();
        ItemStack feed = ItemStack.EMPTY, die = ItemStack.EMPTY;
        // Same port/slot order as PortSet.extractItems. A purity component on a later stack must not help.
        for (var port : ports.itemIn) {
            for (var stack : port.items()) {
                if (stack.isEmpty()) continue;
                if (feed.isEmpty() && ingredient.test(stack)) feed = stack.copyWithCount(1);
                if (die.isEmpty() && DIE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()))) die = stack.copyWithCount(1);
            }
        }
        if (feed.isEmpty() || die.isEmpty()) return;
        CompoundTag request = new CompoundTag();
        request.putString("phase", "admit");
        var plate = recipe.itemOutputs().getFirst().stack();
        try {
            var preview = inspector.apply(List.of(feed, die, plate.copy()), request);
            if (valid(preview) && !request.getCompound("sample").isEmpty()) {
                sample = request.getCompound("sample").copy();
            }
        } catch (RuntimeException failure) {
            MiCore.LOGGER.warn("Ignoring incompatible MI-P press admission", failure);
        }
    }

    void measure(double advanced, double rpmRatio, double powerFraction) {
        if (sample == null || advanced <= 0 || !Double.isFinite(advanced)
                || !Double.isFinite(rpmRatio) || !Double.isFinite(powerFraction)) return;
        work += advanced;
        // Overspeed and underspeed must not cancel each other.
        rpmDeviation += Math.abs(rpmRatio - 1) * advanced;
        power += Math.clamp(powerFraction, 0, 1) * advanced;
    }

    void grade(ProcessRecipe recipe, int batches, List<ItemStack> main) {
        if (sample == null) return;
        if (main.size() != 1 || !eligible(recipe, batches)) {
            clear();
            return;
        }
        main.set(0, output(main.getFirst()));
    }

    private ItemStack output(ItemStack ordinary) {
        if (sample == null || work <= 0) return ordinary;
        if (!result.isEmpty()) return result.copy();
        CompoundTag request = new CompoundTag();
        request.putString("phase", "inspect");
        request.put("sample", sample.copy());
        request.putLong("position", checked);
        request.putDouble("rpm_deviation", rpmDeviation / work);
        request.putDouble("power", Math.clamp(power / work, 0, 1));
        try {
            var graded = inspector.apply(List.of(ordinary.copy()), request);
            if (valid(graded) && request.contains("accepted") && request.contains("defect")) {
                result = graded.copy();
                passed = request.getBoolean("accepted");
                defect = request.getString("defect");
                return result.copy();
            }
        } catch (RuntimeException failure) {
            MiCore.LOGGER.warn("Ignoring incompatible MI-P press inspection", failure);
        }
        // Keep the ordinary outcome stable if the output port is currently blocked.
        clear();
        return ordinary;
    }

    void commit() {
        if (result.isEmpty()) return;
        checked++;
        if (passed) accepted++;
        lastDefect = defect;
    }

    void clear() {
        sample = null;
        work = rpmDeviation = power = 0;
        result = ItemStack.EMPTY;
        passed = false;
        defect = "";
    }

    void data(DataPointSink sink) {
        if (checked == 0 && sample == null) return;
        sink.put("press_inspection", sample != null);
        sink.put("press_checked", checked);
        sink.put("press_accepted", accepted);
        sink.put("press_yield", checked == 0 ? 0.0 : accepted * 100.0 / checked);
        sink.put("press_defect", lastDefect);
    }

    void save(CompoundTag root, HolderLookup.Provider registries) {
        if (checked == 0 && sample == null) return;
        var tag = new CompoundTag();
        tag.putLong("checked", checked);
        tag.putLong("accepted", accepted);
        tag.putString("last_defect", lastDefect);
        if (sample != null) {
            tag.put("sample", sample.copy());
            tag.putDouble("work", work);
            tag.putDouble("rpm_deviation", rpmDeviation);
            tag.putDouble("power", power);
            if (!result.isEmpty()) {
                tag.put("result", result.save(registries));
                tag.putBoolean("passed", passed);
                tag.putString("defect", defect);
            }
        }
        root.put("press_quality", tag);
    }

    void load(CompoundTag root, HolderLookup.Provider registries) {
        clear();
        var tag = root.getCompound("press_quality");
        checked = Math.max(0L, tag.getLong("checked"));
        accepted = Math.clamp(tag.getLong("accepted"), 0L, checked);
        lastDefect = tag.getString("last_defect");
        if (!tag.contains("sample")) return;
        sample = tag.getCompound("sample").copy();
        work = tag.getDouble("work");
        rpmDeviation = tag.getDouble("rpm_deviation");
        power = tag.getDouble("power");
        var pending = ItemStack.parseOptional(registries, tag.getCompound("result"));
        if (valid(pending)) {
            result = pending;
            passed = tag.getBoolean("passed");
            defect = tag.getString("defect");
        }
    }
}
