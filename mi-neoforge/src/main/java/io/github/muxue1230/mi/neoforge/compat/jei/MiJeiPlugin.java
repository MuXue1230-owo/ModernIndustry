package io.github.muxue1230.mi.neoforge.compat.jei;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.multiblock.MiMultiblock;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.process.MiProcess;
import io.github.muxue1230.mi.process.ProcessRecipe;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** JEI：每种工艺一个配方分类（催化剂是能做它的设施控制器），另有一个「多方块结构」分类显示搭建方法。 */
@JeiPlugin
public class MiJeiPlugin implements IModPlugin {
    public static final RecipeType<StructureDefinition> STRUCTURE = RecipeType.create(MiConstants.MOD_ID, "structure", StructureDefinition.class);

    /** 合并设施（一座厂做几道工艺）与非多方块设备：结构定义里没写 process 参数的，在这里补上。 */
    private static final Map<String, List<String>> EXTRA_CATALYSTS = Map.ofEntries(
            Map.entry("copper_smelter", List.of("copper_zinc_plant_controller")),
            Map.entry("acid_plant", List.of("copper_zinc_plant_controller")),
            Map.entry("electrolysis", List.of("copper_zinc_plant_controller")),
            Map.entry("distillation", List.of("petrochemical_plant_controller")),
            Map.entry("cracking", List.of("petrochemical_plant_controller")),
            Map.entry("polymerization", List.of("petrochemical_plant_controller")),
            Map.entry("assembly", List.of("assembly_station_controller", "hand_assembly_bench")),
            Map.entry("hand_crusher", List.of("hand_crusher")),
            Map.entry("rolling_line", List.of("caster_controller", "rolling_stand_controller", "flying_shear_controller", "coiler_controller")),
            Map.entry("oil_pump", List.of("oil_pump_controller")),
            Map.entry("seawater_intake", List.of("seawater_intake_controller")));

    private final Map<ResourceLocation, RecipeType<RecipeHolder<ProcessRecipe>>> types = new LinkedHashMap<>();
    private static mezz.jei.api.runtime.IJeiRuntime runtime;
    private static MiJeiPlugin instance;

    public MiJeiPlugin() {
        instance = this;
    }

    @Override
    public void onRuntimeAvailable(mezz.jei.api.runtime.IJeiRuntime r) {
        runtime = r;
        // 产物统一后，被替代的现代工业物品（如铅锭）不再作为主产物出现，JEI 里隐藏，只留一种
        List<net.minecraft.world.item.ItemStack> hidden = new ArrayList<>();
        for (var item : net.minecraft.core.registries.BuiltInRegistries.ITEM) {
            if (io.github.muxue1230.mi.process.OutputUnification.replaced(item)) hidden.add(new net.minecraft.world.item.ItemStack(item));
        }
        if (!hidden.isEmpty()) r.getIngredientManager().removeIngredientsAtRuntime(mezz.jei.api.constants.VanillaTypes.ITEM_STACK, hidden);
    }

    /** 开发用截图检查：打开某个工艺分类（null 表示多方块结构分类）。@return 是否打开 */
    public static boolean showForDev(ResourceLocation process) {
        if (runtime == null) return false;
        RecipeType<?> t = process == null ? STRUCTURE : instance.types.get(process);
        if (t == null) return false;
        runtime.getRecipesGui().showTypes(List.of(t));
        return true;
    }

    @Override
    public ResourceLocation getPluginUid() {
        return MiConstants.id("jei");
    }

    private static List<RecipeHolder<ProcessRecipe>> recipes() {
        var level = Minecraft.getInstance().level;
        if (level == null) return List.of();
        List<RecipeHolder<ProcessRecipe>> list = new ArrayList<>(level.getRecipeManager().getAllRecipesFor(MiProcess.TYPE.get()));
        list.sort(Comparator.comparing((RecipeHolder<ProcessRecipe> h) -> h.id().toString()));
        return list;
    }

    private RecipeType<RecipeHolder<ProcessRecipe>> type(ResourceLocation process) {
        return types.computeIfAbsent(process, p -> RecipeType.createRecipeHolderType(
                ResourceLocation.fromNamespaceAndPath(p.getNamespace(), "process/" + p.getPath())));
    }

    static List<ItemLike> catalysts(ResourceLocation process) {
        Set<ItemLike> out = new LinkedHashSet<>();
        for (StructureDefinition def : Structures.all()) {
            if (def.parameters().getString("process").equals(process.toString())) out.add(def.controller());
        }
        if (process.getNamespace().equals(MiConstants.MOD_ID)) {
            for (String id : EXTRA_CATALYSTS.getOrDefault(process.getPath(), List.of())) {
                Block b = BuiltInRegistries.BLOCK.get(MiConstants.id(id));
                if (b != Blocks.AIR) out.add(b);
            }
        }
        return List.copyOf(out);
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration reg) {
        var helper = reg.getJeiHelpers().getGuiHelper();
        Map<ResourceLocation, List<RecipeHolder<ProcessRecipe>>> byProcess = new LinkedHashMap<>();
        for (RecipeHolder<ProcessRecipe> h : recipes()) byProcess.computeIfAbsent(h.value().process(), k -> new ArrayList<>()).add(h);
        byProcess.forEach((p, list) -> reg.addRecipeCategories(new ProcessCategory(helper, type(p), p, catalysts(p), list)));
        reg.addRecipeCategories(new StructureCategory(helper));
    }

    @Override
    public void registerRecipes(IRecipeRegistration reg) {
        Map<ResourceLocation, List<RecipeHolder<ProcessRecipe>>> byProcess = new LinkedHashMap<>();
        for (RecipeHolder<ProcessRecipe> h : recipes()) byProcess.computeIfAbsent(h.value().process(), k -> new ArrayList<>()).add(h);
        byProcess.forEach((p, list) -> {
            if (types.containsKey(p)) reg.addRecipes(types.get(p), list);
        });
        reg.addRecipes(STRUCTURE, Structures.all().stream()
                .filter(d -> !d.id().getPath().startsWith("prototype"))
                .sorted(Comparator.comparing(d -> d.id().toString())).toList());
    }

    @Override
    public void registerGuiHandlers(mezz.jei.api.registration.IGuiHandlerRegistration reg) {
        reg.addGuiContainerHandler(io.github.muxue1230.mi.machines.gui.client.FacilityScreen.class,
                new mezz.jei.api.gui.handlers.IGuiContainerHandler<>() {
                    @Override
                    public List<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas(io.github.muxue1230.mi.machines.gui.client.FacilityScreen s) {
                        return s.extraAreas();
                    }
                });
        reg.addGuiContainerHandler(io.github.muxue1230.mi.machines.gui.client.DeviceScreen.class,
                new mezz.jei.api.gui.handlers.IGuiContainerHandler<>() {
                    @Override
                    public List<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas(io.github.muxue1230.mi.machines.gui.client.DeviceScreen s) {
                        return s.extraAreas();
                    }
                });
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration reg) {
        types.forEach((p, t) -> {
            for (ItemLike c : catalysts(p)) reg.addRecipeCatalyst(c, t);
        });
        reg.addRecipeCatalyst(MiMultiblock.WRENCH.get(), STRUCTURE);
    }
}
