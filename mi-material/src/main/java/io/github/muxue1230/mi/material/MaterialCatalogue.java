package io.github.muxue1230.mi.material;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.github.muxue1230.mi.api.fluid.FluidProperties;
import io.github.muxue1230.mi.api.material.FormKind;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Bulk properties of the load-bearing material (or representative composite) of a product.
 * Material forms follow the actual registry, including existing vanilla items. No ID guessing
 * at lookup time. A companion block item and its block use the same registry path.
 */
public final class MaterialCatalogue {
    public enum Family { METAL, MINERAL, CERAMIC, ORGANIC, POLYMER, COMPOSITE, ELECTRONIC, LIQUID, GAS }

    /** Temperatures in °C. A zero phase boundary means unspecified, not a process constraint. */
    public record Sheet(ResourceLocation id, String translation, Family family, int density, int solidusC,
                        int boilingC, int heatCapacity, int hardness, int conductivity, int strength,
                        int toughness, double thermal) {
        public Sheet {
            if (density <= 0 || heatCapacity <= 0 || hardness < 0 || hardness > 10 || conductivity < 0
                    || strength < 0 || toughness < 0 || toughness > 100 || !Double.isFinite(thermal) || thermal <= 0) {
                throw new IllegalArgumentException("Invalid material profile " + id);
            }
        }

        /** Defects affect load paths and transport. They cannot change the alloy identity or create mass. */
        public Sheet effective(int band, int treatment) {
            if (band == 8 && treatment == 0) return this;
            int missing = 8 - Math.clamp(band, 0, 8);
            int hard = Math.clamp(hardness + MiDataComponents.hardnessShift(treatment) - (missing + 1) / 4, 0, 10);
            return new Sheet(id, translation, family, density, solidusC, boilingC, heatCapacity, hard,
                    reduced(conductivity, 4 * missing), reduced(strength, 5 * missing),
                    reduced(toughness, 6 * missing), thermal * (100 - 3 * missing) / 100);
        }

        private static int reduced(int value, int loss) {
            return (int) Math.round(value * ((100 - loss) / 100.0));
        }
    }

    private static volatile Map<ResourceLocation, Sheet> entries = Map.of();

    private MaterialCatalogue() {}

    public static @Nullable Sheet lookup(ResourceLocation key) { return entries.get(key); }

    public static @Nullable Sheet effective(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var sheet = lookup(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        return sheet == null ? null : sheet.effective(MiDataComponents.workmanship(stack), MiDataComponents.treatment(stack));
    }

    static void load(MaterialRegistryImpl materials) {
        var fluids = new HashMap<ResourceLocation, FluidProperties>();
        var definitions = new LinkedHashMap<ResourceLocation, JsonObject>();
        // Read bundled base heat data. In-world transport still uses the reloadable fluid manager.
        MiPlatform.get().scanModData("mi/fluid", (mod, id, stream) -> {
            if (!id.getNamespace().equals("mi")) return;
            try (var reader = new InputStreamReader(stream.open(), StandardCharsets.UTF_8)) {
                FluidProperties.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader))
                        .ifSuccess(p -> fluids.put(id, p));
            } catch (RuntimeException invalid) {
                MiCore.LOGGER.warn("Cannot read base fluid properties for {}", id, invalid);
            }
        });
        MiPlatform.get().scanModData("mi/engineering", (mod, id, stream) -> {
            try (var reader = new InputStreamReader(stream.open(), StandardCharsets.UTF_8)) {
                var groups = JsonParser.parseReader(reader).getAsJsonObject();
                for (var e : groups.entrySet()) {
                    definitions.put(id.withPath(e.getKey()), e.getValue().getAsJsonObject());
                }
            } catch (RuntimeException invalid) {
                MiCore.LOGGER.warn("Cannot read engineering materials in {}", id, invalid);
            }
        });
        var result = new LinkedHashMap<ResourceLocation, Sheet>();
        for (var e : definitions.entrySet()) {
            try {
                var profile = new LinkedHashMap<ResourceLocation, Sheet>();
                bind(profile, materials, fluids, e.getKey(), e.getValue());
                result.putAll(profile);
            } catch (RuntimeException invalid) {
                MiCore.LOGGER.warn("Skipping invalid engineering profile {}", e.getKey(), invalid);
            }
        }
        entries = Map.copyOf(result);
        MiCore.LOGGER.info("Loaded engineering properties for {} registry paths", entries.size());
    }

    private static int celsius(int value) {
        return value == 0 ? 0 : (int) Math.round(Temperature.toCelsius(value));
    }

    private static void bind(Map<ResourceLocation, Sheet> result, MaterialRegistryImpl materials,
                             Map<ResourceLocation, FluidProperties> fluids, ResourceLocation id, JsonObject json) {
        var thermal = GsonHelper.getAsDouble(json, "thermal_w_mk");
        Sheet sheet;
        if (json.has("material")) {
            var key = ResourceLocation.parse(GsonHelper.getAsString(json, "material"));
            var material = (MaterialDefinition) materials.material(key).orElseThrow();
            var m = material.properties();
            sheet = new Sheet(key, material.translationKey(), Family.METAL, m.density(), celsius(m.meltingPoint()),
                    celsius(m.boilingPoint()), m.specificHeat(), m.hardness(), m.conductivity(),
                    GsonHelper.getAsInt(json, "strength_mpa"), GsonHelper.getAsInt(json, "toughness"), thermal);
            for (var formId : material.forms()) {
                var form = materials.form(formId).orElseThrow();
                if (form.kind() == FormKind.FLUID) {
                    fluid(result, key.withPrefix(formId.getPath() + "_"), sheet);
                } else {
                    var item = material.existingItems().getOrDefault(formId, key.withSuffix(form.itemSuffix()));
                    result.put(item, sheet);
                }
            }
        } else if (json.has("fluid")) {
            var fluid = ResourceLocation.parse(GsonHelper.getAsString(json, "fluid"));
            var p = java.util.Objects.requireNonNull(fluids.get(fluid), "Missing base fluid properties");
            sheet = new Sheet(fluid, fluid.toLanguageKey("fluid_type"), p.gaseous() ? Family.GAS : Family.LIQUID,
                    p.density(), celsius(p.freezingPoint()), celsius(p.boilingPoint()), p.specificHeat(),
                    0, 0, 0, 0, thermal);
            fluid(result, fluid, sheet);
        } else {
            sheet = new Sheet(id, id.toLanguageKey("mi.engineering"),
                    Family.valueOf(GsonHelper.getAsString(json, "family").toUpperCase(Locale.ROOT)),
                    GsonHelper.getAsInt(json, "density"), GsonHelper.getAsInt(json, "solidus_c", 0),
                    GsonHelper.getAsInt(json, "boiling_c", 0), GsonHelper.getAsInt(json, "specific_heat"),
                    GsonHelper.getAsInt(json, "hardness"), GsonHelper.getAsInt(json, "conductivity"),
                    GsonHelper.getAsInt(json, "strength_mpa"), GsonHelper.getAsInt(json, "toughness"), thermal);
        }
        if (json.has("items")) {
            for (var value : json.getAsJsonArray("items")) {
                String path = value.getAsString();
                result.put(path.contains(":") ? ResourceLocation.parse(path) : id.withPath(path), sheet);
            }
        }
    }

    private static void fluid(Map<ResourceLocation, Sheet> result, ResourceLocation key, Sheet sheet) {
        result.put(key, sheet);
        result.put(key.withPrefix("flowing_"), sheet);
        result.put(key.withSuffix("_bucket"), sheet);
    }
}
