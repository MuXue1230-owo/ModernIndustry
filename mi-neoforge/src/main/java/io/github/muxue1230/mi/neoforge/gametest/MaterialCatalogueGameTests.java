package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Set;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MaterialCatalogueGameTests {
    private static int covered(GameTestHelper h, Set<ResourceLocation> keys) {
        int total = 0;
        for (var id : keys) {
            if (!id.getNamespace().equals(MiConstants.MOD_ID)) continue;
            var s = MaterialCatalogue.lookup(id);
            h.assertTrue(s != null && s.density() > 0 && s.heatCapacity() > 0 && s.thermal() > 0,
                    "Missing physical properties for " + id);
            total++;
        }
        return total;
    }

    @GameTest(template = "empty_9x9")
    public static void catalogue_covers_all_physical_content(GameTestHelper h) {
        int items = covered(h, BuiltInRegistries.ITEM.keySet());
        int blocks = covered(h, BuiltInRegistries.BLOCK.keySet());
        int fluids = covered(h, BuiltInRegistries.FLUID.keySet());
        h.assertTrue(items >= 538 && blocks >= 271 && fluids >= 100, "Missing Core registry entries");
        for (var id : BuiltInRegistries.FLUID.keySet()) {
            if (id.getNamespace().equals("mi") && id.getPath().startsWith("flowing_")) {
                var source = id.withPath(id.getPath().substring(8));
                h.assertValueEqual(MaterialCatalogue.lookup(id), MaterialCatalogue.lookup(source), "Flowing material");
            }
        }
        var steel = MaterialCatalogue.lookup(MiConstants.id("steel_plate"));
        h.assertValueEqual(steel, MaterialCatalogue.lookup(MiConstants.id("molten_steel_bucket")), "Molten metal");
        h.assertValueEqual(MaterialCatalogue.lookup(MiConstants.id("iron_rod")),
                MaterialCatalogue.effective(new ItemStack(Items.IRON_INGOT)), "Vanilla ingot");
        h.assertTrue(MaterialCatalogue.lookup(MiConstants.id("copper_wire")).conductivity() > steel.conductivity(),
                "Electrical conductivity lost");
        MiCore.LOGGER.info("Engineering coverage: {} items, {} blocks, {} fluids", items, blocks, fluids);
        h.succeed();
    }

    @GameTest(template = "empty_9x9")
    public static void workmanship_survives_save_and_combines_with_heat_treatment(GameTestHelper h) {
        var spare = new ItemStack(BuiltInRegistries.ITEM.get(MiConstants.id("drawing_die")));
        var pristine = MaterialCatalogue.effective(spare);
        h.assertTrue(pristine != null && MiDataComponents.lifeFactor(spare) == 1.0, "Legacy spare");
        spare.set(MiDataComponents.WORKMANSHIP.get(), 4);
        var registry = h.getLevel().registryAccess();
        var restored = ItemStack.parse(registry, spare.save(registry)).orElseThrow();
        var worn = MaterialCatalogue.effective(restored);
        h.assertTrue(worn.strength() < pristine.strength() && worn.toughness() < pristine.toughness()
                && worn.hardness() < pristine.hardness() && worn.conductivity() < pristine.conductivity()
                && worn.thermal() < pristine.thermal() && worn.density() == pristine.density(), "Performance");
        h.assertTrue(MiDataComponents.lifeFactor(restored) == .75, "Grade effect");
        restored.set(MiDataComponents.HEAT_TREATMENT.get(), MiDataComponents.QUENCHED_TEMPERED);
        h.assertTrue(MiDataComponents.lifeFactor(restored) == 1.125
                && MaterialCatalogue.effective(restored).hardness() == worn.hardness() + 2, "Heat treatment");
        h.succeed();
    }

    private MaterialCatalogueGameTests() {}
}
