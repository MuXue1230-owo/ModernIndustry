package io.github.muxue1230.mi.process;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.muxue1230.mi.api.capability.StructureCapability;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 统一工艺配方（主规格 7.2、7.3）：{@code data/<ns>/recipe/*.json}，{@code "type": "mi:process"}。
 * 字段覆盖输入、输出、副产品、温度、压力、时长、能耗、催化剂 / 模块能力、环境、纯度。
 * <pre>{@code
 * {
 *   "type": "mi:process",
 *   "process": "mi:blast_furnace",
 *   "item_inputs": [ { "ingredient": { "item": "mi:iron_concentrate" }, "count": 8 } ],
 *   "fluid_outputs": [ { "fluid": "mi:molten_iron", "amount": 1152, "temperature": 1500 } ],
 *   "conditions": { "min_temperature": 1200, "max_temperature": 1800 },
 *   "duration": 200
 * }
 * }</pre>
 * JSON 中温度写 °C、压力写 bar，内部转换为 0.1 K 与 Pa。
 *
 * @param process   工艺类型：哪类设施能执行它（例如 mi:blast_furnace）
 * @param duration  基准时长（tick），满功率、无加成时
 * @param energy    每批的能耗：介质 + 功率 W，可多种
 * @param priority  同一设施有多条配方可做时，先选优先级高的（例如带热风的高炉配方优先于不带热风的）
 * @param heat      每批放出的热量 J（放热反应维持炉温，例如高炉中焦炭燃烧）；只对带热模型的设施有意义
 */
public record ProcessRecipe(ResourceLocation process, List<ItemInput> itemInputs, List<FluidInput> fluidInputs,
                            List<ItemOutput> itemOutputs, List<FluidOutput> fluidOutputs,
                            Conditions conditions, int duration, List<EnergyUse> energy,
                            Optional<PurityGrade> outputPurity, int priority, long heat,
                            List<Operation> operations) implements Recipe<ProcessInput> {
    public ProcessRecipe {
        itemInputs = List.copyOf(itemInputs);
        fluidInputs = List.copyOf(fluidInputs);
        itemOutputs = List.copyOf(itemOutputs);
        fluidOutputs = List.copyOf(fluidOutputs);
        energy = List.copyOf(energy);
        operations = List.copyOf(operations);
    }

    /**
     * 有序工序（机加工中心）：零件按顺序走过对应的机床工位，每道 duration tick。
     * 没写工序的配方照旧按 duration 整批加工。
     */
    /** @param part 这道工序装上的零件（装配线）；检测之类不装零件的工序没有 */
    public record Operation(ResourceLocation operation, int duration, Optional<ItemInput> part) {
        public static final Codec<Operation> CODEC = RecordCodecBuilder.create(i -> i.group(
                ResourceLocation.CODEC.fieldOf("operation").forGetter(Operation::operation),
                Codec.intRange(1, 72_000).fieldOf("duration").forGetter(Operation::duration),
                ItemInput.CODEC.optionalFieldOf("part").forGetter(Operation::part)
        ).apply(i, Operation::new));
    }

    static final Codec<Integer> CELSIUS = Codec.DOUBLE.xmap(Temperature::ofCelsius, Temperature::toCelsius);
    static final Codec<Long> BAR = Codec.DOUBLE.xmap(Units::bar, Units::toBar);

    /**
     * 物品输入。{@code "consumed": false} 的输入只要在设施里就行，配方做完后留在原位（像模具；技术资料就这样用），
     * 并行多批时也只要一份。
     */
    public record ItemInput(Ingredient ingredient, int count, boolean consumed) {
        public static final Codec<ItemInput> CODEC = RecordCodecBuilder.create(i -> i.group(
                Ingredient.CODEC_NONEMPTY.fieldOf("ingredient").forGetter(ItemInput::ingredient),
                Codec.intRange(1, 1024).optionalFieldOf("count", 1).forGetter(ItemInput::count),
                Codec.BOOL.optionalFieldOf("consumed", true).forGetter(ItemInput::consumed)
        ).apply(i, ItemInput::new));

        public ItemInput(Ingredient ingredient, int count) {
            this(ingredient, count, true);
        }

        /** 做 n 批要多少个：不消耗的输入只要一份。 */
        public int countFor(int batches) {
            return consumed ? count * batches : count;
        }
    }

    /**
     * 流体原料。可指定具体流体 {@code fluid}，也可同时或单独指定流体标签 {@code fluid_tag}（例如 {@code c:crude_oil}）
     * 以兼容外部石油/化工模组的同类流体；{@code min_purity} / {@code max_purity} 限定进料纯度等级。
     */
    public record FluidInput(Fluid fluid, Optional<net.minecraft.tags.TagKey<Fluid>> fluidTag, long amount,
                             Optional<Integer> minTemperature, Optional<Integer> maxTemperature,
                             Optional<PurityGrade> minPurity, Optional<PurityGrade> maxPurity) {
        public static final Codec<FluidInput> CODEC = RecordCodecBuilder.create(i -> i.group(
                BuiltInRegistries.FLUID.byNameCodec().optionalFieldOf("fluid", net.minecraft.world.level.material.Fluids.EMPTY).forGetter(FluidInput::fluid),
                net.minecraft.tags.TagKey.codec(net.minecraft.core.registries.Registries.FLUID).optionalFieldOf("fluid_tag").forGetter(FluidInput::fluidTag),
                Codec.LONG.fieldOf("amount").forGetter(FluidInput::amount),
                CELSIUS.optionalFieldOf("min_temperature").forGetter(FluidInput::minTemperature),
                CELSIUS.optionalFieldOf("max_temperature").forGetter(FluidInput::maxTemperature),
                PurityGrade.CODEC.optionalFieldOf("min_purity").forGetter(FluidInput::minPurity),
                PurityGrade.CODEC.optionalFieldOf("max_purity").forGetter(FluidInput::maxPurity)
        ).apply(i, FluidInput::new));

        public FluidInput(Fluid fluid, long amount, Optional<Integer> minTemperature, Optional<Integer> maxTemperature,
                          Optional<PurityGrade> minPurity, Optional<PurityGrade> maxPurity) {
            this(fluid, Optional.empty(), amount, minTemperature, maxTemperature, minPurity, maxPurity);
        }

        public FluidInput(Fluid fluid, long amount, Optional<Integer> minTemperature, Optional<Integer> maxTemperature) {
            this(fluid, Optional.empty(), amount, minTemperature, maxTemperature, Optional.empty(), Optional.empty());
        }

        /** 候选流体是否匹配本条目（优先匹配指定 fluid，其次匹配 fluid_tag）。 */
        public boolean matches(Fluid candidate) {
            if (candidate == null || candidate == net.minecraft.world.level.material.Fluids.EMPTY) return false;
            if (fluid != net.minecraft.world.level.material.Fluids.EMPTY && candidate == fluid) return true;
            return fluidTag.isPresent() && candidate.builtInRegistryHolder().is(fluidTag.get());
        }

        /** 列出全部匹配的源流体（主 fluid 排在首位，供 JEI / EMI 展示）。 */
        public List<Fluid> matchingFluids() {
            var out = new java.util.LinkedHashSet<Fluid>();
            if (fluid != net.minecraft.world.level.material.Fluids.EMPTY) out.add(fluid);
            if (fluidTag.isPresent()) {
                for (var holder : BuiltInRegistries.FLUID.getTagOrEmpty(fluidTag.get())) {
                    Fluid f = holder.value();
                    if (f != net.minecraft.world.level.material.Fluids.EMPTY && f.isSource(f.defaultFluidState())) {
                        out.add(f);
                    }
                }
            }
            return List.copyOf(out);
        }

        public boolean acceptsTemperature(int t) {
            return minTemperature.map(min -> t >= min).orElse(true) && maxTemperature.map(max -> t <= max).orElse(true);
        }

        public boolean acceptsPurity(PurityGrade g) {
            return minPurity.map(g::atLeast).orElse(true) && maxPurity.map(max -> max.atLeast(g)).orElse(true);
        }

        /** 温度和纯度都在范围内。 */
        public boolean accepts(int temperature, PurityGrade purity) {
            return acceptsTemperature(temperature) && acceptsPurity(purity);
        }
    }

    /** 物品产出；chance < 1 为概率副产（例如 10% 碎石）。访问 {@link #stack()} 时实时套用产物统一。 */
    public record ItemOutput(ItemStack rawStack, float chance, boolean byproduct) {
        public static final Codec<ItemOutput> CODEC = RecordCodecBuilder.create(i -> i.group(
                ItemStack.STRICT_CODEC.fieldOf("result").forGetter(ItemOutput::rawStack),
                Codec.floatRange(0, 1).optionalFieldOf("chance", 1f).forGetter(ItemOutput::chance),
                Codec.BOOL.optionalFieldOf("byproduct", false).forGetter(ItemOutput::byproduct)
        ).apply(i, ItemOutput::new));

        public ItemStack stack() {
            return OutputUnification.apply(rawStack);
        }
    }

    /** 流体产出，带出料温度。 */
    /** @param pressure 绝对压力 Pa；JSON 里写 {@code pressure_bar}，缺省一个大气压。 */
    public record FluidOutput(Fluid fluid, long amount, int temperature, boolean byproduct, long pressure,
                              Optional<PurityGrade> purity) {
        private static final Codec<Long> BAR = Codec.DOUBLE.xmap(Units::bar, Units::toBar);
        public static final Codec<FluidOutput> CODEC = RecordCodecBuilder.create(i -> i.group(
                BuiltInRegistries.FLUID.byNameCodec().fieldOf("fluid").forGetter(FluidOutput::fluid),
                Codec.LONG.fieldOf("amount").forGetter(FluidOutput::amount),
                CELSIUS.optionalFieldOf("temperature", Temperature.AMBIENT).forGetter(FluidOutput::temperature),
                Codec.BOOL.optionalFieldOf("byproduct", false).forGetter(FluidOutput::byproduct),
                BAR.optionalFieldOf("pressure_bar", Units.ATMOSPHERE_PA).forGetter(FluidOutput::pressure),
                PurityGrade.CODEC.optionalFieldOf("purity").forGetter(FluidOutput::purity)
        ).apply(i, FluidOutput::new));

        public FluidOutput(Fluid fluid, long amount, int temperature, boolean byproduct, long pressure) {
            this(fluid, amount, temperature, byproduct, pressure, Optional.empty());
        }
    }

    /** 一份流体产出的纯度：产出自己写的 {@code purity} 优先，其次配方的 {@code output_purity}，都没写按工业级。 */
    public PurityGrade fluidPurity(FluidOutput o) {
        return o.purity().or(this::outputPurity).orElse(io.github.muxue1230.mi.api.fluid.TemperedFluid.DEFAULT_PURITY);
    }

    /** 能耗：介质 + 功率（W）。 */
    public record EnergyUse(EnergyMedium medium, long power) {
        public static final Codec<EnergyUse> CODEC = RecordCodecBuilder.create(i -> i.group(
                EnergyMedium.CODEC.fieldOf("medium").forGetter(EnergyUse::medium),
                Codec.LONG.fieldOf("power").forGetter(EnergyUse::power)
        ).apply(i, EnergyUse::new));

        public long energyFor(int ticks) {
            return Units.energyFor(power, ticks);
        }
    }

    /** 工艺条件：温度、压力、所需能力（模块 / 催化剂 / 机床工序）、洁净度、输入最低纯度。 */
    public record Conditions(Optional<Integer> minTemperature, Optional<Integer> maxTemperature,
                             Optional<Long> minPressure, Optional<Long> maxPressure,
                             Map<ResourceLocation, Long> capabilities, int cleanliness,
                             Optional<PurityGrade> minInputPurity) {
        public static final Conditions NONE = new Conditions(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Map.of(), 0, Optional.empty());

        public static final Codec<Conditions> CODEC = RecordCodecBuilder.create(i -> i.group(
                CELSIUS.optionalFieldOf("min_temperature").forGetter(Conditions::minTemperature),
                CELSIUS.optionalFieldOf("max_temperature").forGetter(Conditions::maxTemperature),
                BAR.optionalFieldOf("min_pressure").forGetter(Conditions::minPressure),
                BAR.optionalFieldOf("max_pressure").forGetter(Conditions::maxPressure),
                Codec.unboundedMap(ResourceLocation.CODEC, Codec.LONG).optionalFieldOf("capabilities", Map.of()).forGetter(Conditions::capabilities),
                Codec.intRange(0, 10).optionalFieldOf("cleanliness", 0).forGetter(Conditions::cleanliness),
                PurityGrade.CODEC.optionalFieldOf("min_input_purity").forGetter(Conditions::minInputPurity)
        ).apply(i, Conditions::new));

        public Map<StructureCapability, Long> requiredCapabilities() {
            var out = new java.util.LinkedHashMap<StructureCapability, Long>();
            capabilities.forEach((k, v) -> out.put(StructureCapability.byId(k), v));
            return out;
        }
    }

    /** "energy" 可以写一个对象，也可以写数组（同时消耗多种能源，例如球磨的机械能 + 搅拌的电）。 */
    static final Codec<List<EnergyUse>> ENERGY_LIST = Codec.withAlternative(EnergyUse.CODEC.listOf(),
            EnergyUse.CODEC.xmap(List::of, l -> l.getFirst()));

    public static final MapCodec<ProcessRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("process").forGetter(ProcessRecipe::process),
            ItemInput.CODEC.listOf().optionalFieldOf("item_inputs", List.of()).forGetter(ProcessRecipe::itemInputs),
            FluidInput.CODEC.listOf().optionalFieldOf("fluid_inputs", List.of()).forGetter(ProcessRecipe::fluidInputs),
            ItemOutput.CODEC.listOf().optionalFieldOf("item_outputs", List.of()).forGetter(ProcessRecipe::itemOutputs),
            FluidOutput.CODEC.listOf().optionalFieldOf("fluid_outputs", List.of()).forGetter(ProcessRecipe::fluidOutputs),
            Conditions.CODEC.optionalFieldOf("conditions", Conditions.NONE).forGetter(ProcessRecipe::conditions),
            Codec.intRange(1, 72_000).fieldOf("duration").forGetter(ProcessRecipe::duration),
            ENERGY_LIST.optionalFieldOf("energy", List.of()).forGetter(ProcessRecipe::energy),
            PurityGrade.CODEC.optionalFieldOf("output_purity").forGetter(ProcessRecipe::outputPurity),
            Codec.INT.optionalFieldOf("priority", 0).forGetter(ProcessRecipe::priority),
            Codec.LONG.optionalFieldOf("heat", 0L).forGetter(ProcessRecipe::heat),
            Operation.CODEC.listOf().optionalFieldOf("operations", List.of()).forGetter(ProcessRecipe::operations)
    ).apply(i, ProcessRecipe::new));

    /** 只检查物品数量是否足够；温度、压力、能力等由 {@link ProcessEvaluator} 判断。 */
    @Override
    public boolean matches(ProcessInput input, Level level) {
        for (ItemInput in : itemInputs) {
            int have = 0;
            for (int s = 0; s < input.size(); s++) {
                ItemStack st = input.getItem(s);
                if (in.ingredient().test(st)) have += st.getCount();
            }
            if (have < in.count()) return false;
        }
        return true;
    }

    @Override
    public ItemStack assemble(ProcessInput input, HolderLookup.Provider registries) {
        return getResultItem(registries).copy();
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return true;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return itemOutputs.isEmpty() ? ItemStack.EMPTY : itemOutputs.getFirst().stack();
    }

    @Override
    public boolean isSpecial() {
        return true; // 不进原版配方书
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return MiProcess.SERIALIZER.get();
    }

    @Override
    public RecipeType<?> getType() {
        return MiProcess.TYPE.get();
    }
}
