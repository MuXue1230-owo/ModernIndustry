package io.github.muxue1230.mi.neoforge.compat.emi;

import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.SlotWidget;
import dev.emi.emi.api.widget.WidgetHolder;
import io.github.muxue1230.mi.neoforge.compat.viewer.ViewerData;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** EMI 原生工艺配方视图，布局和提示与 JEI {@code ProcessCategory} 保持一致。 */
final class ProcessEmiRecipe implements EmiRecipe {
    private final EmiRecipeCategory category;
    private final RecipeHolder<ProcessRecipe> holder;
    private final List<EmiIngredient> inputs = new ArrayList<>();
    private final List<EmiIngredient> catalysts = new ArrayList<>();
    private final List<EmiStack> outputs = new ArrayList<>();
    private final int gridRows;
    private final int height;

    ProcessEmiRecipe(EmiRecipeCategory category, RecipeHolder<ProcessRecipe> holder) {
        this.category = category;
        this.holder = holder;
        ProcessRecipe r = holder.value();

        for (ProcessRecipe.ItemInput in : r.itemInputs()) {
            EmiIngredient ing = EmiIngredient.of(in.ingredient(), in.count());
            if (in.consumed()) inputs.add(ing);
            else catalysts.add(ing);
        }
        for (ProcessRecipe.Operation op : r.operations()) {
            op.part().ifPresent(p -> inputs.add(EmiIngredient.of(p.ingredient(), p.count())));
        }
        for (ProcessRecipe.FluidInput in : r.fluidInputs()) {
            inputs.add(fluidIngredient(in));
        }
        for (ProcessRecipe.ItemOutput out : r.itemOutputs()) {
            EmiStack stack = EmiStack.of(out.stack().copy());
            if (out.chance() < 1f) stack.setChance(out.chance());
            outputs.add(stack);
        }
        for (ProcessRecipe.FluidOutput out : r.fluidOutputs()) {
            outputs.add(EmiStack.of(out.fluid(), out.amount()));
        }

        int rows = Math.max(ViewerData.rowsFor(ViewerData.inputCount(r)), ViewerData.rowsFor(ViewerData.outputCount(r)));
        int lines = Math.max(1, ViewerData.infoLines(r).size());
        this.gridRows = rows;
        this.height = rows * 18 + 4 + lines * 10;
    }

    private static EmiIngredient fluidIngredient(ProcessRecipe.FluidInput in) {
        var fluids = in.matchingFluids();
        if (fluids.size() == 1) return EmiStack.of(fluids.getFirst(), in.amount());
        return EmiIngredient.of(fluids.stream().map(f -> EmiStack.of(f, in.amount())).toList());
    }

    @Override public EmiRecipeCategory getCategory() { return category; }
    @Override public @Nullable ResourceLocation getId() { return holder.id(); }
    @Override public List<EmiIngredient> getInputs() { return inputs; }
    @Override public List<EmiIngredient> getCatalysts() { return catalysts; }
    @Override public List<EmiStack> getOutputs() { return outputs; }
    @Override public int getDisplayWidth() { return ViewerData.PROCESS_W; }
    @Override public int getDisplayHeight() { return height; }
    @Override public @Nullable RecipeHolder<?> getBackingRecipe() { return holder; }

    @Override
    public void addWidgets(WidgetHolder w) {
        ProcessRecipe r = holder.value();
        int cols = ViewerData.PROCESS_COLS;
        int i = 0;
        for (ProcessRecipe.ItemInput in : r.itemInputs()) {
            SlotWidget slot = w.addSlot(EmiIngredient.of(in.ingredient(), in.count()), (i % cols) * 18, (i / cols) * 18);
            if (!in.consumed()) {
                slot.catalyst(true);
                slot.appendTooltip(Component.translatable("mi.jei.not_consumed").withStyle(ChatFormatting.AQUA));
            }
            i++;
        }
        int step = 0;
        for (ProcessRecipe.Operation op : r.operations()) {
            step++;
            if (op.part().isEmpty()) continue;
            var part = op.part().get();
            SlotWidget slot = w.addSlot(EmiIngredient.of(part.ingredient(), part.count()), (i % cols) * 18, (i / cols) * 18);
            slot.appendTooltip(Component.translatable("mi.jei.operation_part", step,
                    Component.translatableWithFallback("mi.operation." + op.operation().getPath(), op.operation().getPath()))
                    .withStyle(ChatFormatting.AQUA));
            i++;
        }
        for (ProcessRecipe.FluidInput in : r.fluidInputs()) {
            SlotWidget slot = w.addTank(fluidIngredient(in), (i % cols) * 18, (i / cols) * 18, 18, 18,
                    (int) Math.max(1000L, Math.min(Integer.MAX_VALUE, in.amount())));
            for (Component tip : ViewerData.fluidTooltips(in.minTemperature().orElse(null), in.maxTemperature().orElse(null), null, 0)) {
                slot.appendTooltip(tip);
            }
            in.minPurity().ifPresent(p -> slot.appendTooltip(Component.translatable("mi.jei.fluid_min_purity",
                    Component.translatable("mi.purity." + p.getSerializedName())).withStyle(ChatFormatting.AQUA)));
            in.maxPurity().ifPresent(p -> slot.appendTooltip(Component.translatable("mi.jei.fluid_max_purity",
                    Component.translatable("mi.purity." + p.getSerializedName())).withStyle(ChatFormatting.AQUA)));
            i++;
        }

        int arrowX = cols * 18 + (ViewerData.PROCESS_W - 2 * cols * 18 - 24) / 2;
        int arrowY = (gridRows * 18 - 17) / 2;
        w.addFillingArrow(arrowX, arrowY, Math.max(1000, r.duration() * 50));

        int o = 0;
        int ox = ViewerData.PROCESS_W - cols * 18;
        for (ProcessRecipe.ItemOutput out : r.itemOutputs()) {
            EmiStack stack = EmiStack.of(out.stack().copy());
            if (out.chance() < 1f) stack.setChance(out.chance());
            SlotWidget slot = w.addSlot(stack, ox + (o % cols) * 18, (o / cols) * 18).recipeContext(this);
            if (out.chance() < 1f) {
                slot.appendTooltip(Component.translatable("mi.jei.chance", Math.round(out.chance() * 100)).withStyle(ChatFormatting.GOLD));
            }
            if (out.byproduct()) {
                slot.appendTooltip(Component.translatable("mi.jei.byproduct").withStyle(ChatFormatting.GRAY));
            }
            o++;
        }
        for (ProcessRecipe.FluidOutput out : r.fluidOutputs()) {
            SlotWidget slot = w.addTank(EmiStack.of(out.fluid(), out.amount()), ox + (o % cols) * 18, (o / cols) * 18, 18, 18,
                    (int) Math.max(1000L, Math.min(Integer.MAX_VALUE, out.amount()))).recipeContext(this);
            for (Component tip : ViewerData.fluidTooltips(null, null, out.temperature(), out.pressure())) {
                slot.appendTooltip(tip);
            }
            out.purity().ifPresent(p -> slot.appendTooltip(Component.translatable("mi.jei.out_purity",
                    Component.translatable("mi.purity." + p.getSerializedName())).withStyle(ChatFormatting.AQUA)));
            if (out.byproduct()) {
                slot.appendTooltip(Component.translatable("mi.jei.byproduct").withStyle(ChatFormatting.GRAY));
            }
            o++;
        }

        var font = Minecraft.getInstance().font;
        int y = gridRows * 18 + 4;
        for (Component line : ViewerData.infoLines(r)) {
            w.addText(Language.getInstance().getVisualOrder(font.substrByWidth(line, ViewerData.PROCESS_W)), 0, y, 0xFF404040, false);
            y += 10;
        }
    }
}
