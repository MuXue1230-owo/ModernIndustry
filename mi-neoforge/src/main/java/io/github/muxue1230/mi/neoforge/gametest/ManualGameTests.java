package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ManualGameTests {
    private ManualGameTests() {}

    /** Test what the copy button actually provides, including the target, bindings and I/O layout. */
    static String program(String entry, String language) throws java.io.IOException {
        return program("en_us", entry, language, -1);
    }

    /** A nonnegative ordinal selects the exact copyable page in a multi-program tutorial. */
    static String program(String locale, String entry, String language, int ordinal) throws java.io.IOException {
        var path = "/assets/mi/patchouli_books/plc_design/" + locale + "/entries/" + entry + ".json";
        try (var stream = ManualGameTests.class.getResourceAsStream(path)) {
            if (stream == null) throw new IllegalStateException("Missing guide entry " + path);
            var reader = new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8);
            var pages = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("pages");
            for (var value : pages) {
                var page = value.getAsJsonObject();
                if ("mi:plc_code".equals(page.get("type").getAsString())
                        && language.equals(page.get("language").getAsString())) {
                    if (ordinal < 0 ? !page.get("trace").getAsString().isEmpty() : ordinal-- == 0)
                        return page.get("source").getAsString();
                }
            }
            throw new IllegalStateException("Missing example " + path + " " + language);
        }
    }

    @GameTest(template = MvpGameTests.TEMPLATE)
    public static void starterGiftAndThreeGuideRecipes(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var installed = ModList.get().isLoaded("patchouli");
        var join = server.getAdvancements().get(MiConstants.id("guides/first_join"));
        check(h, installed == (join != null), "First-join reward must follow the optional Patchouli dependency");
        var component = BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.parse("patchouli:book"));
        var materials = Map.of("primer", Items.STICK, "manual", Items.FLINT, "plc_design", Items.REDSTONE);
        for (var entry : materials.entrySet()) {
            var id = MiConstants.id(entry.getKey());
            var recipe = level.getRecipeManager().byKey(id);
            check(h, installed == recipe.isPresent(), "Unexpected recipe availability " + id);
            if (!installed) continue;
            check(h, join.value().rewards().recipes().contains(id), "Missing recipe unlock " + id);
            var input = CraftingInput.of(2, 1, List.of(new ItemStack(entry.getValue()), new ItemStack(Items.BOOK)));
            var crafted = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow();
            var result = crafted.value().assemble(input, level.registryAccess());
            check(h, id.equals(crafted.id()) && result.getCount() == 1 && id.equals(result.get(component)),
                    "Wrong crafting result for " + id + ": " + result);
        }
        if (installed) {
            var player = FakePlayerFactory.getMinecraft(level);
            var params = new LootParams.Builder(level).withParameter(LootContextParams.THIS_ENTITY, player)
                    .withParameter(LootContextParams.ORIGIN, player.position()).create(LootContextParamSets.ADVANCEMENT_REWARD);
            var rewards = join.value().rewards().loot();
            check(h, rewards.size() == 1, "Unexpected starter loot tables");
            var items = server.reloadableRegistries().getLootTable(rewards.getFirst()).getRandomItems(params);
            check(h, items.size() == 1 && items.getFirst().getCount() == 1
                    && MiConstants.id("primer").equals(items.getFirst().get(component)), "Expected only the starter guide");
        }
        h.succeed();
    }
}
