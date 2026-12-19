package io.github.muxue1230.mi.neoforge.compat.kubejs;

import com.mojang.serialization.Codec;
import dev.latvian.mods.kubejs.recipe.RecipeKey;
import dev.latvian.mods.kubejs.recipe.component.NumberComponent;
import dev.latvian.mods.kubejs.recipe.component.RecipeComponent;
import dev.latvian.mods.kubejs.recipe.component.RecipeComponentType;
import dev.latvian.mods.kubejs.recipe.component.SimpleRecipeComponent;
import dev.latvian.mods.kubejs.recipe.component.StringComponent;
import dev.latvian.mods.kubejs.recipe.schema.RecipeSchema;
import dev.latvian.mods.rhino.type.TypeInfo;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.process.ProcessRecipe;

import java.util.List;

/**
 * KubeJS 2101 的 {@code mi:process} 配方结构定义（阶段 2 / D5 / G8）。
 * <p>
 * 只提供配方字段结构、提示与 Codec 校验（不做自定义 KubeJS 事件）：
 * <ul>
 * <li>必填字段：{@code process}（合法 {@code ResourceLocation}）、{@code duration}（1–72000 tick）；</li>
 * <li>可选字段：{@code item_inputs}、{@code fluid_inputs}、{@code item_outputs}、{@code fluid_outputs}、
 * {@code energy}、{@code conditions}、{@code output_purity}、{@code priority}、{@code heat}、{@code operations}；</li>
 * <li>复用 {@link ProcessRecipe} 真实 Codec，字段名或值域写错时在脚本重载阶段给出明确错误。</li>
 * </ul>
 */
public final class ProcessRecipeSchema {
    public static final RecipeComponentType<ProcessRecipe.ItemInput> ITEM_INPUT_TYPE = codecType("item_input",
            ProcessRecipe.ItemInput.CODEC, ProcessRecipe.ItemInput.class);
    public static final RecipeComponentType<ProcessRecipe.FluidInput> FLUID_INPUT_TYPE = codecType("fluid_input",
            ProcessRecipe.FluidInput.CODEC, ProcessRecipe.FluidInput.class);
    public static final RecipeComponentType<ProcessRecipe.ItemOutput> ITEM_OUTPUT_TYPE = codecType("item_output",
            ProcessRecipe.ItemOutput.CODEC, ProcessRecipe.ItemOutput.class);
    public static final RecipeComponentType<ProcessRecipe.FluidOutput> FLUID_OUTPUT_TYPE = codecType("fluid_output",
            ProcessRecipe.FluidOutput.CODEC, ProcessRecipe.FluidOutput.class);
    public static final RecipeComponentType<ProcessRecipe.EnergyUse> ENERGY_USE_TYPE = codecType("energy_use",
            ProcessRecipe.EnergyUse.CODEC, ProcessRecipe.EnergyUse.class);
    public static final RecipeComponentType<ProcessRecipe.Conditions> CONDITIONS_TYPE = codecType("conditions",
            ProcessRecipe.Conditions.CODEC, ProcessRecipe.Conditions.class);
    public static final RecipeComponentType<PurityGrade> PURITY_TYPE = codecType("purity_grade",
            PurityGrade.CODEC, PurityGrade.class);
    public static final RecipeComponentType<ProcessRecipe.Operation> OPERATION_TYPE = codecType("operation",
            ProcessRecipe.Operation.CODEC, ProcessRecipe.Operation.class);

    public static final RecipeKey<String> PROCESS = StringComponent.ID.otherKey("process");
    public static final RecipeKey<Integer> DURATION = NumberComponent.intRange(1, 72_000).otherKey("duration");
    public static final RecipeKey<List<ProcessRecipe.ItemInput>> ITEM_INPUTS = ITEM_INPUT_TYPE.instance().asList()
            .inputKey("item_inputs").optional(List.of());
    public static final RecipeKey<List<ProcessRecipe.FluidInput>> FLUID_INPUTS = FLUID_INPUT_TYPE.instance().asList()
            .inputKey("fluid_inputs").optional(List.of());
    public static final RecipeKey<List<ProcessRecipe.ItemOutput>> ITEM_OUTPUTS = ITEM_OUTPUT_TYPE.instance().asList()
            .outputKey("item_outputs").optional(List.of());
    public static final RecipeKey<List<ProcessRecipe.FluidOutput>> FLUID_OUTPUTS = FLUID_OUTPUT_TYPE.instance().asList()
            .outputKey("fluid_outputs").optional(List.of());
    public static final RecipeKey<List<ProcessRecipe.EnergyUse>> ENERGY = ENERGY_USE_TYPE.instance().asListOrSelf()
            .otherKey("energy").optional(List.of());
    public static final RecipeKey<ProcessRecipe.Conditions> CONDITIONS = CONDITIONS_TYPE.otherKey("conditions")
            .optional(ProcessRecipe.Conditions.NONE);
    public static final RecipeKey<PurityGrade> OUTPUT_PURITY = PURITY_TYPE.otherKey("output_purity").defaultOptional();
    public static final RecipeKey<Integer> PRIORITY = NumberComponent.INT.otherKey("priority").optional(0);
    public static final RecipeKey<Long> HEAT = NumberComponent.LONG.otherKey("heat").optional(0L);
    public static final RecipeKey<List<ProcessRecipe.Operation>> OPERATIONS = OPERATION_TYPE.instance().asList()
            .otherKey("operations").optional(List.of());

    public static final RecipeSchema SCHEMA = new RecipeSchema(
            PROCESS, DURATION,
            ITEM_INPUTS, FLUID_INPUTS,
            ITEM_OUTPUTS, FLUID_OUTPUTS,
            ENERGY, CONDITIONS, OUTPUT_PURITY, PRIORITY, HEAT, OPERATIONS
    )
            .constructor(PROCESS, DURATION)
            .constructor(PROCESS, DURATION, ITEM_INPUTS, ITEM_OUTPUTS);

    private ProcessRecipeSchema() {}

    public static List<RecipeComponentType<?>> componentTypes() {
        return List.of(ITEM_INPUT_TYPE, FLUID_INPUT_TYPE, ITEM_OUTPUT_TYPE, FLUID_OUTPUT_TYPE,
                ENERGY_USE_TYPE, CONDITIONS_TYPE, PURITY_TYPE, OPERATION_TYPE);
    }

    private static <T> RecipeComponentType<T> codecType(String name, Codec<T> codec, Class<T> clazz) {
        return RecipeComponentType.unit(MiConstants.id(name),
                type -> new SimpleRecipeComponent<>(type, codec, TypeInfo.of(clazz)));
    }
}
