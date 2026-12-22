package io.github.muxue1230.mi.machines.power;

import com.mojang.serialization.MapCodec;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/** Retains vanilla matching, recipe book, notification, JSON and sync formats. Only the result is dynamic. */
public final class ServiceAssembly extends ShapedRecipe {
    private final ShapedRecipe original;

    private ServiceAssembly(ShapedRecipe source) {
        super(source.getGroup(), source.category(), new ShapedRecipePattern(source.getWidth(), source.getHeight(),
                source.getIngredients(), Optional.empty()), source.getResultItem(null), source.showNotification());
        this.original = source;
    }

    @Override public RecipeSerializer<?> getSerializer() { return MiPower.SERVICE_ASSEMBLY.get(); }

    public static final class Serializer implements RecipeSerializer<ServiceAssembly> {
        @Override public MapCodec<ServiceAssembly> codec() {
            return ShapedRecipe.Serializer.CODEC.xmap(ServiceAssembly::new, r -> r.original);
        }
        @Override public StreamCodec<RegistryFriendlyByteBuf, ServiceAssembly> streamCodec() {
            return ShapedRecipe.Serializer.STREAM_CODEC.map(ServiceAssembly::new, r -> r.original);
        }
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        if (!super.matches(input, level)) return false;
        // Only the new interchangeable-stock recipes require homogeneous working parts.
        // All existing recipes still work with mixed legacy stacks and metal tags from other mods.
        if (!getGroup().startsWith("mi:service/")) return true;
        if (!ServiceProfile.enabled()) return false;
        var design = design(getResultItem(level.registryAccess()));
        if (design == null) return false;
        ResourceLocation first = null;
        for (ItemStack item : input.items()) {
            if (!design.accepts(item)) continue;
            var id = BuiltInRegistries.ITEM.getKey(item.getItem());
            if (first != null && !id.equals(first)) return false;
            first = id;
        }
        return first != null;
    }

    private static @Nullable ServiceProfile.Design design(ItemStack output) {
        return output.getItem() instanceof BlockItem b ? ServiceProfile.design(b.getBlock()) : null;
    }

    private static @Nullable ResourceLocation component(ServiceProfile.Design d, ItemStack ingredient) {
        if (d.accepts(ingredient)) return BuiltInRegistries.ITEM.getKey(ingredient.getItem());
        var part = ingredient.get(MiDataComponents.SERVICE_PART.get());
        if (part == null) return null;
        // A cable upgrade retains its conductor, a furnace retains the wall of its heat pipe.
        var previous = design(ingredient);
        if (previous == null) return null;
        if (previous.role() == d.role() || (d.role() == ServiceProfile.Role.HEATER
                && previous.role() == ServiceProfile.Role.PIPE)) return part;
        if (d.role() == ServiceProfile.Role.GEARBOX && previous.role() == ServiceProfile.Role.SHAFT) {
            var sheet = MaterialCatalogue.lookup(part);
            if (sheet != null) {
                var gear = sheet.id().withSuffix("_gear");
                return MaterialCatalogue.lookup(gear) == null ? part : gear;
            }
        }
        return null;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        var result = super.assemble(input, registries);
        if (!ServiceProfile.enabled()) return result;
        var d = design(result);
        int grade = 8, workingGrade = 9, treatment = 0;
        double damage = 0;
        ResourceLocation working = null;
        boolean marked = false;
        for (var item : input.items()) {
            if (item.isEmpty()) continue;
            int band = MiDataComponents.workmanship(item);
            grade = Math.min(grade, band);
            marked |= item.has(MiDataComponents.WORKMANSHIP.get());
            var state = item.get(MiDataComponents.SERVICE_STATE.get());
            if (state != null && Double.isFinite(state.getDouble("damage"))) {
                damage = Math.max(damage, Math.min(1, state.getDouble("damage")));
            }
            if (d == null) continue;
            var part = component(d, item);
            if (part != null && (band < workingGrade || (band == workingGrade &&
                    MiDataComponents.lifeFactor(MiDataComponents.treatment(item)) < MiDataComponents.lifeFactor(treatment)))) {
                working = part;
                workingGrade = band;
                treatment = MiDataComponents.treatment(item);
            }
        }
        if (marked || d != null) result.set(MiDataComponents.WORKMANSHIP.get(), grade);
        if (d == null) return result; // intermediate copper coils
        if (working == null) working = d.role() == ServiceProfile.Role.SHAFT ? MiConstants.id("iron_rod") : d.reference();
        result.set(MiDataComponents.SERVICE_PART.get(), working);
        if (treatment != 0) result.set(MiDataComponents.HEAT_TREATMENT.get(), treatment);
        // Rework cannot repair an exhausted component. Thermal energy and conversion credit
        // are deliberately discarded, never copied into multiple outputs.
        if (damage > 0) {
            var state = new CompoundTag();
            state.putDouble("damage", damage);
            result.set(MiDataComponents.SERVICE_STATE.get(), state);
        }
        return result;
    }
}
