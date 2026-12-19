package io.github.muxue1230.mi.neoforge.compat.emi;

import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Bounds;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.gui.client.DeviceScreen;
import io.github.muxue1230.mi.machines.gui.client.FacilityScreen;
import io.github.muxue1230.mi.multiblock.MiMultiblock;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.neoforge.compat.viewer.ViewerData;
import io.github.muxue1230.mi.process.MiProcess;
import io.github.muxue1230.mi.process.OutputUnification;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.ItemLike;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 原生 EMI 插件（阶段 2 / D1 / G7）：
 * <ul>
 * <li>为每种 {@code mi:process} 工艺注册独立分类（ID 与 JEI 对齐为 {@code <ns>:process/<path>}，EMI+JEI 共装时由 EMI 自动去重）；</li>
 * <li>注册「多方块结构」分类（{@code mi:structure}），内置 3D 交互预览、逐层切换与材料清单；</li>
 * <li>隐藏被产物统一替代的 MI 物品（与 JEI 共用 {@link OutputUnification#replaced(Item)}）；</li>
 * <li>注册设施与设备界面的侧边排除区域。</li>
 * </ul>
 */
@EmiEntrypoint
public final class MiEmiPlugin implements EmiPlugin {
    public static final ResourceLocation STRUCTURE_ID = MiConstants.id("structure");

    @Override
    public void register(EmiRegistry registry) {
        // 1. 工艺分类与配方
        List<RecipeHolder<ProcessRecipe>> all = new ArrayList<>(registry.getRecipeManager().getAllRecipesFor(MiProcess.TYPE.get()));
        all.sort(Comparator.comparing(h -> h.id().toString()));
        Map<ResourceLocation, List<RecipeHolder<ProcessRecipe>>> byProcess = new LinkedHashMap<>();
        for (RecipeHolder<ProcessRecipe> h : all) {
            byProcess.computeIfAbsent(h.value().process(), k -> new ArrayList<>()).add(h);
        }

        for (var entry : byProcess.entrySet()) {
            ResourceLocation process = entry.getKey();
            List<RecipeHolder<ProcessRecipe>> recipes = entry.getValue();
            List<ItemLike> catalysts = ViewerData.catalysts(process);
            EmiStack icon = EmiStack.of(catalysts.isEmpty() ? Items.FURNACE : catalysts.getFirst());
            EmiRecipeCategory cat = new NamedCategory(ViewerData.processCategoryId(process), icon, ViewerData.processTitle(process));
            registry.addCategory(cat);
            for (ItemLike c : catalysts) {
                registry.addWorkstation(cat, EmiStack.of(c));
            }
            for (RecipeHolder<ProcessRecipe> holder : recipes) {
                registry.addRecipe(new ProcessEmiRecipe(cat, holder));
            }
        }

        // 2. 多方块结构分类与预览
        EmiRecipeCategory structureCat = new NamedCategory(STRUCTURE_ID, EmiStack.of(MiMultiblock.WRENCH.get()),
                Component.translatable("mi.jei.structure"));
        registry.addCategory(structureCat);
        registry.addWorkstation(structureCat, EmiStack.of(MiMultiblock.WRENCH.get()));
        for (StructureDefinition def : ViewerData.displayStructures()) {
            registry.addRecipe(new StructureEmiRecipe(structureCat, def));
        }

        // 3. 界面排除区域（与 JEI 一致）
        registry.addExclusionArea(FacilityScreen.class, (screen, out) -> {
            for (Rect2i r : screen.extraAreas()) out.accept(new Bounds(r.getX(), r.getY(), r.getWidth(), r.getHeight()));
        });
        registry.addExclusionArea(DeviceScreen.class, (screen, out) -> {
            for (Rect2i r : screen.extraAreas()) out.accept(new Bounds(r.getX(), r.getY(), r.getWidth(), r.getHeight()));
        });

        // 4. 隐藏已被产物统一替代的 MI 物品
        registry.removeEmiStacks(stack -> stack.getKey() instanceof Item item && OutputUnification.replaced(item));
    }

    private static final class NamedCategory extends EmiRecipeCategory {
        private final Component title;

        NamedCategory(ResourceLocation id, EmiStack icon, Component title) {
            super(id, icon, icon);
            this.title = title;
        }

        @Override
        public Component getName() {
            return title;
        }
    }
}
