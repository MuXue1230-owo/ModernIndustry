package io.github.muxue1230.mi.neoforge.compat.emi;

import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Bounds;
import dev.emi.emi.api.widget.SlotWidget;
import dev.emi.emi.api.widget.Widget;
import dev.emi.emi.api.widget.WidgetHolder;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.multiblock.PortType;
import io.github.muxue1230.mi.multiblock.definition.BlockMatcher;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.neoforge.compat.viewer.ViewerData;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** EMI 原生多方块结构预览（复用 {@link ViewerData.StructureView} 3D 渲染、切层按钮和材料清单）。 */
final class StructureEmiRecipe implements EmiRecipe {
    private final EmiRecipeCategory category;
    private final StructureDefinition def;
    private final ViewerData.StructureView view;
    private final List<ViewerData.MaterialEntry> materials;
    private final List<EmiIngredient> inputs = new ArrayList<>();
    private final List<EmiStack> outputs;

    StructureEmiRecipe(EmiRecipeCategory category, StructureDefinition def) {
        this.category = category;
        this.def = def;
        this.view = ViewerData.buildStructureView(def);
        this.materials = ViewerData.materials(view);
        EmiStack controller = EmiStack.of(def.controller());
        this.outputs = List.of(controller);
        this.inputs.add(controller);
        for (ViewerData.MaterialEntry e : materials) {
            this.inputs.add(EmiIngredient.of(e.stacks().stream().map(EmiStack::of).toList()));
        }
    }

    @Override public EmiRecipeCategory getCategory() { return category; }
    @Override public @Nullable ResourceLocation getId() { return MiConstants.id("/structure/" + def.id().getPath()); }
    @Override public List<EmiIngredient> getInputs() { return inputs; }
    @Override public List<EmiStack> getOutputs() { return outputs; }
    @Override public int getDisplayWidth() { return ViewerData.STRUCT_W; }
    @Override public int getDisplayHeight() { return ViewerData.STRUCT_H; }

    @Override
    public void addWidgets(WidgetHolder w) {
        // 3D 结构预览与切层按钮
        w.add(new Structure3dWidget(def, view));

        // 右上角控制器槽位
        w.addSlot(EmiStack.of(new ItemStack(def.controller())), ViewerData.STRUCT_W - 18, 0).recipeContext(this);

        // 下方材料清单槽位
        int i = 0;
        for (ViewerData.MaterialEntry e : materials) {
            EmiIngredient ing = EmiIngredient.of(e.stacks().stream().map(EmiStack::of).toList());
            SlotWidget slot = w.addSlot(ing, (i % 9) * 18, ViewerData.STRUCT_MAT_Y + (i / 9) * 18);
            if (e.matcher() instanceof BlockMatcher.Port p) {
                slot.appendTooltip(Component.translatable("mi.jei.port_ok",
                        String.join(", ", p.types().stream().map(PortType::toString).toList())).withStyle(ChatFormatting.AQUA));
            } else if (e.matcher() instanceof BlockMatcher.Slot s) {
                slot.appendTooltip(Component.translatable("mi.jei.module_ok", s.name()).withStyle(ChatFormatting.AQUA));
            }
            i++;
        }
    }

    private static final class Structure3dWidget extends Widget {
        private final StructureDefinition def;
        private final ViewerData.StructureView view;
        private final Bounds bounds = new Bounds(0, 0, ViewerData.STRUCT_W, ViewerData.STRUCT_VIEW_BOTTOM);

        Structure3dWidget(StructureDefinition def, ViewerData.StructureView view) {
            this.def = def;
            this.view = view;
        }

        @Override
        public Bounds getBounds() {
            return bounds;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
            ViewerData.drawStructure(def, view, g, mouseX, mouseY);
        }

        @Override
        public boolean mouseClicked(int mouseX, int mouseY, int button) {
            if (view.handleLayerClick(mouseX, mouseY)) return true;
            if (mouseY >= ViewerData.STRUCT_VIEW_Y && mouseY < ViewerData.STRUCT_VIEW_BOTTOM) {
                // 左键顺时针转 30°、右键逆时针转 30°，中键重置视角
                if (button == 2) {
                    view.touched = false;
                    view.pitch = 30;
                    view.zoom = 1;
                } else {
                    view.drag(button == 1 ? -12 : 12, 0);
                }
                return true;
            }
            return false;
        }
    }
}
