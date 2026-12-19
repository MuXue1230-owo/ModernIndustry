package io.github.muxue1230.mi.neoforge.compat.jei;

import io.github.muxue1230.mi.api.multiblock.PortType;
import io.github.muxue1230.mi.multiblock.MiMultiblock;
import io.github.muxue1230.mi.multiblock.definition.BlockMatcher;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.neoforge.compat.viewer.ViewerData;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 多方块结构的搭建预览（复用 {@link ViewerData} 的 3D 渲染与材料统计，与原生 EMI 插件共享）。
 */
class StructureCategory implements IRecipeCategory<StructureDefinition> {
    private final IDrawable icon;
    private final Map<StructureDefinition, ViewerData.StructureView> views = new IdentityHashMap<>();

    StructureCategory(IGuiHelper helper) {
        this.icon = helper.createDrawableItemLike(MiMultiblock.WRENCH.get());
    }

    @Override public RecipeType<StructureDefinition> getRecipeType() { return MiJeiPlugin.STRUCTURE; }
    @Override public Component getTitle() { return Component.translatable("mi.jei.structure"); }
    @Override public IDrawable getIcon() { return icon; }
    @Override public int getWidth() { return ViewerData.STRUCT_W; }
    @Override public int getHeight() { return ViewerData.STRUCT_H; }

    private ViewerData.StructureView view(StructureDefinition def) {
        return views.computeIfAbsent(def, ViewerData::buildStructureView);
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder b, StructureDefinition def, IFocusGroup focuses) {
        ViewerData.StructureView v = view(def);
        b.addOutputSlot(ViewerData.STRUCT_W - 17, 1).setOutputSlotBackground().addItemStack(new ItemStack(def.controller()));
        b.addInvisibleIngredients(mezz.jei.api.recipe.RecipeIngredientRole.INPUT).addItemStack(new ItemStack(def.controller()));
        int i = 0;
        for (ViewerData.MaterialEntry e : ViewerData.materials(v)) {
            var slot = b.addInputSlot(1 + (i % 9) * 18, ViewerData.STRUCT_MAT_Y + 1 + (i / 9) * 18)
                    .setStandardSlotBackground().addItemStacks(e.stacks());
            if (e.matcher() instanceof BlockMatcher.Port p) {
                slot.addRichTooltipCallback((view, t) -> t.add(Component.translatable("mi.jei.port_ok",
                        String.join(", ", p.types().stream().map(PortType::toString).toList())).withStyle(ChatFormatting.AQUA)));
            } else if (e.matcher() instanceof BlockMatcher.Slot s) {
                slot.addRichTooltipCallback((view, t) -> t.add(Component.translatable("mi.jei.module_ok", s.name()).withStyle(ChatFormatting.AQUA)));
            }
            i++;
        }
    }

    @Override
    public void createRecipeExtras(mezz.jei.api.gui.widgets.IRecipeExtrasBuilder b, StructureDefinition def, IFocusGroup focuses) {
        ViewerData.StructureView v = view(def);
        b.addGuiEventListener(new mezz.jei.api.gui.inputs.IJeiGuiEventListener() {
            @Override
            public net.minecraft.client.gui.navigation.ScreenRectangle getArea() {
                return new net.minecraft.client.gui.navigation.ScreenRectangle(0, 0, ViewerData.STRUCT_W, ViewerData.STRUCT_VIEW_BOTTOM);
            }

            @Override
            public boolean mouseClicked(double x, double y, int button) {
                if (v.handleLayerClick(x, y)) return true;
                return y >= ViewerData.STRUCT_VIEW_Y;
            }

            @Override
            public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
                if (y < ViewerData.STRUCT_VIEW_Y) return false;
                v.drag(dx, dy);
                return true;
            }

            @Override
            public boolean mouseScrolled(double x, double y, double sx, double sy) {
                if (y < ViewerData.STRUCT_VIEW_Y) return false;
                v.zoomBy(sy);
                return true;
            }
        });
    }

    @Override
    public void draw(StructureDefinition def, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        ViewerData.drawStructure(def, view(def), g, mouseX, mouseY);
    }
}
