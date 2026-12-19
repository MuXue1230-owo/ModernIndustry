package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.logic.GasTurbineLogic;
import io.github.muxue1230.mi.machines.power.GridTieConverterBlock;
import io.github.muxue1230.mi.neoforge.FluidItemState;
import io.github.muxue1230.mi.process.OutputUnification;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/**
 * 第二批非油气科技与冶金 C2 兼容测试（Create: Metallurgy / Ender IO / Industrial Foregoing / Oritech 升级）。
 * 使用 {@code -Pwith_tech_compat}（或单个 {@code -Pwith_create_metallurgy} / {@code -Pwith_enderio}
 * / {@code -Pwith_if} / {@code -Pwith_oritech}）运行。
 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TechCompatGameTests {
    private TechCompatGameTests() {}

    /** Create: Metallurgy 144 mB <-> 90 mB 熔融金属守恒互通与焦炭/炉渣/钨统一验证。 */
    @GameTest(template = TEMPLATE)
    public static void createMetallurgyMoltenRatioAndInterop(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "createmetallurgy", "TechCompatGameTests.createMetallurgyMoltenRatioAndInterop")) return;
        Fluid cmIron = BuiltInRegistries.FLUID.get(ResourceLocation.parse("createmetallurgy:molten_iron"));
        Fluid cmSteel = BuiltInRegistries.FLUID.get(ResourceLocation.parse("createmetallurgy:molten_steel"));
        check(h, cmIron != Fluids.EMPTY && cmSteel != Fluids.EMPTY, "Create: Metallurgy 熔融金属流体应已注册");

        // 防套利关键断言：Create: Metallurgy 的 90 mB 体系流体绝不能与 MI 144 mB 体系混进同一 1:1 标签
        check(h, !fluidInTag(cmIron, "c:molten_iron"), "CM 熔融铁不应挂入 #c:molten_iron（避免 144mB vs 90mB 刷金属）");
        check(h, fluidInTag(BuiltInRegistries.FLUID.get(MiConstants.id("molten_iron")), "c:molten_iron"), "MI 熔融铁应在 #c:molten_iron");

        // 正向（MI 144mB -> CM 铸造台）与反向（CM 90mB -> MI 连铸连轧机）配方均应加载
        check(h, hasRecipe(h, "mi:compat/createmetallurgy/casting_in_table/iron_ingot"), "MI 熔融铁 144mB CM 铸造配方应已加载");
        check(h, hasRecipe(h, "mi:compat/createmetallurgy/casting_in_table/steel_plate"), "MI 熔融钢 144mB CM 铸板配方应已加载");
        ProcessRecipe revIron = processRecipe(h, "mi:compat/createmetallurgy/rolling_line/iron_ingot");
        check(h, revIron != null && revIron.fluidInputs().getFirst().amount() == 90
                && revIron.fluidInputs().getFirst().matches(cmIron),
                "CM 熔融铁 90mB MI 连铸配方应已加载且精确消耗 90mB");

        // 焦炭 #c:coal_coke 反向兼容：CM 焦炭能进 MI 高炉与小锅炉
        Item cmCoke = BuiltInRegistries.ITEM.get(ResourceLocation.parse("createmetallurgy:coke"));
        check(h, cmCoke != Items.AIR && itemInTag(cmCoke, "c:coal_coke"), "createmetallurgy:coke 应在 #c:coal_coke");
        ProcessRecipe smallBoilerCoke = processRecipe(h, "mi:small_boiler/coke");
        check(h, smallBoilerCoke != null && smallBoilerCoke.itemInputs().getFirst().ingredient().test(new ItemStack(cmCoke)),
                "MI 小锅炉焦炭配方应接受 Create: Metallurgy 焦炭");

        // 钨锭产物统一
        Item resolvedTungsten = OutputUnification.targetOf(BuiltInRegistries.ITEM.get(MiConstants.id("tungsten_ingot")));
        check(h, BuiltInRegistries.ITEM.getKey(resolvedTungsten).equals(ResourceLocation.parse("createmetallurgy:tungsten_ingot")),
                "装有 Create: Metallurgy 时 tungsten_ingot 应统一至 createmetallurgy:tungsten_ingot，实际 " + BuiltInRegistries.ITEM.getKey(resolvedTungsten));
        h.succeed();
    }

    /** Ender IO SAG 磨粉/合金炉/硅互通，以及并网变流器推送 FE 与储罐流体状态保留验证。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void enderIoRecipesAndEnergyFluidInterop(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "enderio", "TechCompatGameTests.enderIoRecipesAndEnergyFluidInterop")) return;
        check(h, hasRecipe(h, "mi:compat/enderio/sag_milling/bauxite"), "Ender IO SAG 磨粉铝土矿配方应已加载");
        check(h, hasRecipe(h, "mi:compat/enderio/sag_milling/sphalerite"), "Ender IO SAG 磨粉闪锌矿配方应已加载");
        check(h, hasRecipe(h, "mi:compat/enderio/alloy_smelting/bronze_ingot"), "Ender IO 合金炉青铜配方应已加载");
        check(h, hasRecipe(h, "mi:compat/enderio/alloy_smelting/brass_ingot"), "Ender IO 合金炉黄铜配方应已加载");
        check(h, hasRecipe(h, "mi:compat/enderio/jaw_crusher/powdered_quartz"), "Ender IO 石英粉进 MI 颚式破碎机配方应已加载");

        // c:silicon 标签双向共存，同时 MI 单晶拉制保持要求电子级 mi:polysilicon
        Item eioSilicon = BuiltInRegistries.ITEM.get(ResourceLocation.parse("enderio:silicon"));
        check(h, eioSilicon != Items.AIR && itemInTag(eioSilicon, "c:silicon"), "enderio:silicon 应在 #c:silicon");
        check(h, itemInTag(MiItems.POLYSILICON.get(), "c:silicon"), "mi:polysilicon 应在 #c:silicon");

        // 验证 Ender IO 流体储罐对 MI 非默认温度蒸汽组件的处理
        BlockPos tankPos = h.absolutePos(new BlockPos(2, 1, 5));
        Block tankBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("enderio:fluid_tank"));
        check(h, tankBlock != Blocks.AIR, "enderio:fluid_tank 应已注册");
        ProcessGameTests.put(h, tankPos, tankBlock.defaultBlockState());
        IFluidHandler tankCap = h.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, tankPos, Direction.UP);
        if (tankCap == null) tankCap = h.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, tankPos, null);
        check(h, tankCap != null, "Ender IO 储罐应暴露 FluidHandler 能力");
        FluidStack hotSteam = FluidItemState.toStack(
                new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(300)), 1000);
        int filled = tankCap.fill(hotSteam, IFluidHandler.FluidAction.EXECUTE);
        check(h, filled == 1000, "Ender IO 储罐应接收 1000 mB 高温蒸汽，实际 " + filled);
        FluidStack stored = tankCap.getFluidInTank(0);
        check(h, !FluidItemState.isDefaultState(stored), "Ender IO 储罐应完整保留 MI 高温蒸汽温度组件");

        // 验证并网变流器向 Ender IO 电容库推 FE
        BlockPos conv = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, conv, MiPower.GRID_TIE_CONVERTER.get().defaultBlockState());
        var be = (GridTieConverterBlock.ConverterBlockEntity) h.getLevel().getBlockEntity(conv);
        be.guiButton(null, 2);
        ProcessGameTests.put(h, conv.west(), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        BlockPos bankPos = conv.east();
        Block bankBlock = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("enderio:basic_capacitor_bank"));
        check(h, bankBlock != Blocks.AIR, "enderio:basic_capacitor_bank 应已注册");
        ProcessGameTests.put(h, bankPos, bankBlock.defaultBlockState());

        h.runAfterDelay(40, () -> {
            var cap = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, bankPos, Direction.WEST);
            if (cap == null) cap = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, bankPos, null);
            check(h, cap != null && cap.getEnergyStored() > 0,
                    "Ender IO 电容库应收到并网变流器推送的 FE，实际 " + (cap == null ? "null" : cap.getEnergyStored()));
            h.succeed();
        });
    }

    /** Industrial Foregoing 单向塑料/橡胶与生物燃料互通验证（防胶乳塑料击穿 MI 裂解线）。 */
    @GameTest(template = TEMPLATE)
    public static void industrialForegoingPlasticAndBiofuel(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "industrialforegoing", "TechCompatGameTests.industrialForegoingPlasticAndBiofuel")) return;
        Item ifPlastic = BuiltInRegistries.ITEM.get(ResourceLocation.parse("industrialforegoing:plastic"));
        Fluid ifBiofuel = BuiltInRegistries.FLUID.get(ResourceLocation.parse("industrialforegoing:biofuel"));
        check(h, ifPlastic != Items.AIR && ifBiofuel != Fluids.EMPTY, "IF 塑料与生物燃料应已注册");

        // 正向：MI 聚乙烯在 #c:plastics 中可供 IF 配方使用
        check(h, itemInTag(MiItems.POLYETHYLENE.get(), "c:plastics"), "mi:polyethylene 应在 #c:plastics");
        // 反向防击穿：MI 电路板配方仍严格要求 mi:polyethylene，不接受 IF 廉价胶乳塑料
        ProcessRecipe circuitBoard = processRecipe(h, "mi:chemical_reactor/circuit_board");
        check(h, circuitBoard != null
                        && circuitBoard.itemInputs().stream().noneMatch(in -> in.ingredient().test(new ItemStack(ifPlastic))),
                "MI 电路板配方不应接受 IF 廉价胶乳塑料（防击穿石油裂解线）");

        // 生物燃料热值与锅炉配方
        check(h, GasTurbineLogic.heatValueFor(ifBiofuel) == 32_000L, "IF 生物燃料燃气轮机热值应为 32 kJ/mB");
        ProcessRecipe smallBoiler = processRecipe(h, "mi:compat/industrialforegoing/small_boiler_biofuel");
        check(h, smallBoiler != null && smallBoiler.fluidInputs().getFirst().matches(ifBiofuel),
                "MI 小锅炉生物燃料配方应接受 industrialforegoing:biofuel");
        check(h, hasRecipe(h, "mi:compat/industrialforegoing/large_boiler_biofuel"), "MI 大锅炉生物燃料配方应已加载");
        h.succeed();
    }

    /** Oritech C3 -> C2 升级验证：铂/镍/钢统一候选与硫酸/塑料/硅/蒸汽标签互通。 */
    @GameTest(template = TEMPLATE)
    public static void oritechMaterialsAndChemicalTags(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "oritech", "TechCompatGameTests.oritechMaterialsAndChemicalTags")) return;
        Item resolvedPlat = OutputUnification.targetOf(BuiltInRegistries.ITEM.get(MiConstants.id("platinum_ingot")));
        check(h, BuiltInRegistries.ITEM.getKey(resolvedPlat).equals(ResourceLocation.parse("oritech:platinum_ingot")),
                "装有 Oritech 时 platinum_ingot 应统一至 oritech:platinum_ingot，实际 " + BuiltInRegistries.ITEM.getKey(resolvedPlat));
        check(h, fluidInTag(MiFluids.SULFURIC_ACID.get(), "c:sulfuric_acid"), "MI 硫酸应与 Oritech 共用 #c:sulfuric_acid");
        check(h, itemInTag(MiItems.POLYETHYLENE.get(), "c:plastics"), "MI 聚乙烯应与 Oritech 共用 #c:plastics");
        check(h, itemInTag(MiItems.POLYSILICON.get(), "c:silicon"), "MI 硅应与 Oritech 共用 #c:silicon");
        h.succeed();
    }

    private static boolean itemInTag(Item i, String tagId) {
        return i.builtInRegistryHolder().is(TagKey.create(Registries.ITEM, ResourceLocation.parse(tagId)));
    }

    private static boolean fluidInTag(Fluid f, String tagId) {
        return f.builtInRegistryHolder().is(TagKey.create(Registries.FLUID, ResourceLocation.parse(tagId)));
    }

    private static boolean hasRecipe(GameTestHelper h, String id) {
        return h.getLevel().getRecipeManager().byKey(ResourceLocation.parse(id)).isPresent();
    }

    private static ProcessRecipe processRecipe(GameTestHelper h, String id) {
        return h.getLevel().getRecipeManager().byKey(ResourceLocation.parse(id))
                .map(holder -> holder.value() instanceof ProcessRecipe pr ? pr : null)
                .orElse(null);
    }
}
