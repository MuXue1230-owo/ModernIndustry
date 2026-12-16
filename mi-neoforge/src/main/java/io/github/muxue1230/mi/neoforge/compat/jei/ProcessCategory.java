package io.github.muxue1230.mi.neoforge.compat.jei;

import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.process.ProcessRecipe;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableAnimated;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.ItemLike;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 一种工艺的配方分类：左边进料（物品与流体），中间进度箭头，右边产物；下面列出时长、能耗和工艺条件。
 * 概率产物、副产物、流体温度和压力写在槽位提示里。
 */
class ProcessCategory implements IRecipeCategory<RecipeHolder<ProcessRecipe>> {
    static final int W = 176;
    static final int COLS = 3;
    private final RecipeType<RecipeHolder<ProcessRecipe>> type;
    private final ResourceLocation process;
    private final IDrawable icon;
    private final IGuiHelper helper;
    private final int gridRows;
    private final int height;
    private final Map<Integer, IDrawableAnimated> arrows = new java.util.HashMap<>();

    ProcessCategory(IGuiHelper helper, RecipeType<RecipeHolder<ProcessRecipe>> type, ResourceLocation process,
                    List<ItemLike> catalysts, List<RecipeHolder<ProcessRecipe>> recipes) {
        this.helper = helper;
        this.type = type;
        this.process = process;
        this.icon = helper.createDrawableItemLike(catalysts.isEmpty() ? Items.FURNACE : catalysts.getFirst());
        int rows = 1, lines = 1;
        for (RecipeHolder<ProcessRecipe> h : recipes) {
            rows = Math.max(rows, Math.max(rowsFor(inputCount(h.value())), rowsFor(outputCount(h.value()))));
            lines = Math.max(lines, infoLines(h.value()).size());
        }
        this.gridRows = rows;
        this.height = rows * 18 + 4 + lines * 10;
    }

    private static int rowsFor(int n) {
        return Math.max(1, (n + COLS - 1) / COLS);
    }

    private static int inputCount(ProcessRecipe r) {
        int parts = 0;
        for (ProcessRecipe.Operation op : r.operations()) if (op.part().isPresent()) parts++;
        return r.itemInputs().size() + r.fluidInputs().size() + parts;
    }

    private static int outputCount(ProcessRecipe r) {
        return r.itemOutputs().size() + r.fluidOutputs().size();
    }

    @Override
    public RecipeType<RecipeHolder<ProcessRecipe>> getRecipeType() {
        return type;
    }

    @Override
    public Component getTitle() {
        return Component.translatableWithFallback("mi.process." + process.getPath(), process.getPath());
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public int getWidth() {
        return W;
    }

    @Override
    public int getHeight() {
        return height;
    }

    private static List<ItemStack> stacks(ProcessRecipe.ItemInput in) {
        return Arrays.stream(in.ingredient().getItems()).map(s -> s.copyWithCount(in.count())).toList();
    }

    private static void fluidTip(IRecipeSlotBuilder slot, @Nullable Integer min, @Nullable Integer max, @Nullable Integer out, long pressure) {
        slot.addRichTooltipCallback((view, t) -> {
            if (min != null) t.add(Component.translatable("mi.jei.min_temp", fmtC(min)).withStyle(ChatFormatting.GOLD));
            if (max != null) t.add(Component.translatable("mi.jei.max_temp", fmtC(max)).withStyle(ChatFormatting.GOLD));
            if (out != null) t.add(Component.translatable("mi.jei.out_temp", fmtC(out)).withStyle(ChatFormatting.GOLD));
            if (pressure > Units.ATMOSPHERE_PA) t.add(Component.literal(io.github.muxue1230.mi.core.config.MiClientConfig.pressure(Units.toBar(pressure))).withStyle(ChatFormatting.GRAY));
        });
    }

    static String fmtC(int t) {
        return io.github.muxue1230.mi.core.config.MiClientConfig.temperature(Temperature.toCelsius(t), 0);
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder b, RecipeHolder<ProcessRecipe> holder, IFocusGroup focuses) {
        ProcessRecipe r = holder.value();
        int i = 0;
        for (ProcessRecipe.ItemInput in : r.itemInputs()) {
            var slot = b.addInputSlot(1 + (i % COLS) * 18, 1 + (i / COLS) * 18).setStandardSlotBackground().addItemStacks(stacks(in));
            if (!in.consumed()) {
                slot.addRichTooltipCallback((view, t) -> t.add(Component.translatable("mi.jei.not_consumed").withStyle(ChatFormatting.AQUA)));
            }
            i++;
        }
        int step = 0;
        for (ProcessRecipe.Operation op : r.operations()) {
            step++;
            if (op.part().isEmpty()) continue;
            int n = step;
            b.addInputSlot(1 + (i % COLS) * 18, 1 + (i / COLS) * 18).setStandardSlotBackground().addItemStacks(stacks(op.part().get()))
                    .addRichTooltipCallback((view, t) -> t.add(Component.translatable("mi.jei.operation_part", n,
                            Component.translatableWithFallback("mi.operation." + op.operation().getPath(), op.operation().getPath()))
                            .withStyle(ChatFormatting.AQUA)));
            i++;
        }
        for (ProcessRecipe.FluidInput in : r.fluidInputs()) {
            var slot = b.addInputSlot(1 + (i % COLS) * 18, 1 + (i / COLS) * 18).setStandardSlotBackground()
                    .setFluidRenderer(Math.max(1000, in.amount()), false, 16, 16);
            for (var f : in.matchingFluids()) {
                slot.addFluidStack(f, in.amount());
            }
            fluidTip(slot, in.minTemperature().orElse(null), in.maxTemperature().orElse(null), null, 0);
            if (in.minPurity().isPresent() || in.maxPurity().isPresent()) {
                slot.addRichTooltipCallback((view, t) -> {
                    in.minPurity().ifPresent(p -> t.add(Component.translatable("mi.jei.fluid_min_purity",
                            Component.translatable("mi.purity." + p.getSerializedName())).withStyle(ChatFormatting.AQUA)));
                    in.maxPurity().ifPresent(p -> t.add(Component.translatable("mi.jei.fluid_max_purity",
                            Component.translatable("mi.purity." + p.getSerializedName())).withStyle(ChatFormatting.AQUA)));
                });
            }
            i++;
        }
        int o = 0;
        int ox = W - COLS * 18;
        for (ProcessRecipe.ItemOutput out : r.itemOutputs()) {
            var slot = b.addOutputSlot(ox + 1 + (o % COLS) * 18, 1 + (o / COLS) * 18).setOutputSlotBackground().addItemStack(out.stack().copy());
            if (out.chance() < 1 || out.byproduct()) {
                slot.addRichTooltipCallback((view, t) -> {
                    if (out.chance() < 1) t.add(Component.translatable("mi.jei.chance", Math.round(out.chance() * 100)).withStyle(ChatFormatting.GOLD));
                    if (out.byproduct()) t.add(Component.translatable("mi.jei.byproduct").withStyle(ChatFormatting.GRAY));
                });
            }
            o++;
        }
        for (ProcessRecipe.FluidOutput out : r.fluidOutputs()) {
            var slot = b.addOutputSlot(ox + 1 + (o % COLS) * 18, 1 + (o / COLS) * 18).setOutputSlotBackground()
                    .setFluidRenderer(Math.max(1000, out.amount()), false, 16, 16).addFluidStack(out.fluid(), out.amount());
            fluidTip(slot, null, null, out.temperature(), out.pressure());
            out.purity().ifPresent(p -> slot.addRichTooltipCallback((view, t) -> t.add(Component.translatable("mi.jei.out_purity",
                    Component.translatable("mi.purity." + p.getSerializedName())).withStyle(ChatFormatting.AQUA))));
            if (out.byproduct()) slot.addRichTooltipCallback((view, t) -> t.add(Component.translatable("mi.jei.byproduct").withStyle(ChatFormatting.GRAY)));
            o++;
        }
    }

    /** 配方下方的说明行。 */
    static List<Component> infoLines(ProcessRecipe r) {
        List<Component> lines = new ArrayList<>();
        Component time = Component.translatable("mi.jei.duration", String.format(Locale.ROOT, "%.1f", r.duration() / 20.0));
        if (!r.operations().isEmpty()) {
            List<String> ops = new ArrayList<>();
            for (ProcessRecipe.Operation op : r.operations()) {
                ops.add(Component.translatableWithFallback("mi.operation." + op.operation().getPath(), op.operation().getPath()).getString());
            }
            lines.add(Component.translatable("mi.jei.operations", String.join(" → ", ops)));
        } else {
            lines.add(time);
        }
        for (ProcessRecipe.EnergyUse e : r.energy()) {
            lines.add(Component.translatable("mi.jei.energy",
                    Component.translatableWithFallback("mi.energy_medium." + e.medium().id().getPath(), e.medium().id().getPath()),
                    power(e.power())));
        }
        var c = r.conditions();
        if (c.minTemperature().isPresent() || c.maxTemperature().isPresent()) {
            String lo = c.minTemperature().map(ProcessCategory::fmtC).orElse("");
            String hi = c.maxTemperature().map(ProcessCategory::fmtC).orElse("");
            lines.add(Component.translatable("mi.jei.temperature", lo.isEmpty() ? "≤ " + hi : hi.isEmpty() ? "≥ " + lo : lo + " – " + hi));
        }
        if (c.minPressure().isPresent() || c.maxPressure().isPresent()) {
            String lo = c.minPressure().map(p -> io.github.muxue1230.mi.core.config.MiClientConfig.pressure(Units.toBar(p))).orElse("");
            String hi = c.maxPressure().map(p -> io.github.muxue1230.mi.core.config.MiClientConfig.pressure(Units.toBar(p))).orElse("");
            lines.add(Component.translatable("mi.jei.pressure", lo.isEmpty() ? "≤ " + hi : hi.isEmpty() ? "≥ " + lo : lo + " – " + hi));
        }
        c.capabilities().forEach((k, v) -> lines.add(Component.translatable("mi.jei.capability",
                Component.translatableWithFallback("mi.capability." + k.getPath(), k.getPath()), v)));
        if (c.cleanliness() > 0) lines.add(Component.translatable("mi.jei.cleanliness", c.cleanliness()));
        c.minInputPurity().ifPresent(p -> lines.add(Component.translatable("mi.jei.min_purity", Component.translatable("mi.purity." + p.getSerializedName()))));
        r.outputPurity().ifPresent(p -> lines.add(Component.translatable("mi.jei.out_purity", Component.translatable("mi.purity." + p.getSerializedName()))));
        if (r.heat() > 0) lines.add(Component.translatable("mi.jei.heat", String.format(Locale.ROOT, "%.0f kJ", r.heat() / 1000.0)));
        return lines;
    }

    static String power(long w) {
        if (w >= 1_000_000) return String.format(Locale.ROOT, "%.2f MW", w / 1e6);
        if (w >= 1_000) return String.format(Locale.ROOT, "%.1f kW", w / 1e3);
        return w + " W";
    }

    @Override
    public void draw(RecipeHolder<ProcessRecipe> holder, IRecipeSlotsView view, GuiGraphics g, double mouseX, double mouseY) {
        ProcessRecipe r = holder.value();
        int ticks = Math.max(20, r.duration());
        IDrawableAnimated arrow = arrows.computeIfAbsent(ticks, helper::createAnimatedRecipeArrow);
        arrow.draw(g, COLS * 18 + (W - 2 * COLS * 18 - 24) / 2, (gridRows * 18 - 17) / 2);
        var font = Minecraft.getInstance().font;
        int y = gridRows * 18 + 4;
        for (Component line : infoLines(r)) {
            g.drawString(font, net.minecraft.locale.Language.getInstance().getVisualOrder(font.substrByWidth(line, W)), 0, y, 0xFF404040, false);
            y += 10;
        }
    }
}
