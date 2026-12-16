package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.logic.GasTurbineLogic;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/**
 * 石油与天然气衍生模组兼容测试（Immersive Petroleum / Create: Diesel Generators / Create: TFMG
 * / PneumaticCraft: Repressurized / Create: Liquid Fuel）。
 * 使用 {@code -Pwith_oil_compat}（或单个 {@code -Pwith_ip} / {@code -Pwith_cdg} / {@code -Pwith_tfmg}
 * / {@code -Pwith_pnc} / {@code -Pwith_clf}）运行。
 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class OilCompatGameTests {
    private OilCompatGameTests() {}

    /** 核心验证（始终运行）：MI 原油/石脑油/乙烯配方均带 fluid_tag，MI 流体挂齐标准 c: 标签且燃气轮机可解析。 */
    @GameTest(template = TEMPLATE)
    public static void miOilFluidTagsAndTurbineReady(GameTestHelper h) {
        check(h, inTag(MiFluids.CRUDE_OIL.get(), "c:crude_oil"), "mi:crude_oil 应在 #c:crude_oil");
        check(h, inTag(MiFluids.NAPHTHA.get(), "c:naphtha"), "mi:naphtha 应在 #c:naphtha");
        check(h, inTag(MiFluids.HEAVY_OIL.get(), "c:heavy_oil"), "mi:heavy_oil 应在 #c:heavy_oil");
        check(h, inTag(MiFluids.DIESEL.get(), "c:diesel"), "mi:diesel 应在 #c:diesel");
        check(h, inTag(MiFluids.FUEL_OIL.get(), "c:fuel_oil"), "mi:fuel_oil 应在 #c:fuel_oil");
        check(h, inTag(MiFluids.ETHYLENE.get(), "c:ethylene") && inTag(MiFluids.ETHYLENE.get(), "c:fuels/ethene"),
                "mi:ethylene 应在 #c:ethylene 与 #c:fuels/ethene");
        check(h, inTag(MiFluids.PROPYLENE.get(), "c:propylene"), "mi:propylene 应在 #c:propylene");
        check(h, inTag(MiFluids.NATURAL_GAS.get(), "c:natural_gas") && inTag(MiFluids.NATURAL_GAS.get(), "c:gaseous"),
                "mi:natural_gas 应在 #c:natural_gas 与 #c:gaseous");
        check(h, inTag(MiFluids.REFINERY_GAS.get(), "c:petroleum_gas"), "mi:refinery_gas 应在 #c:petroleum_gas");
        check(h, inTag(MiFluids.HYDROGEN.get(), "c:fuels/hydrogen"), "mi:hydrogen 应在 #c:fuels/hydrogen");

        ProcessRecipe distill = processRecipe(h, "mi:distillation/crude_oil");
        check(h, distill != null && !distill.fluidInputs().isEmpty()
                && distill.fluidInputs().getFirst().fluidTag().isPresent(), "mi:distillation/crude_oil 应带 fluid_tag");
        check(h, distill.fluidInputs().getFirst().matches(MiFluids.CRUDE_OIL.get()), "mi:crude_oil 应匹配蒸馏配方");
        check(h, GasTurbineLogic.heatValueFor(MiFluids.DIESEL.get()) == 40_000L, "MI 柴油燃气轮机热值应为 40 kJ/mB");
        h.succeed();
    }

    /** 沉浸原油（Immersive Petroleum）双向互通验证。 */
    @GameTest(template = TEMPLATE)
    public static void immersivePetroleumInterop(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "immersivepetroleum", "OilCompatGameTests.immersivePetroleumInterop")) return;
        Fluid ipCrude = fluid(h, "immersivepetroleum:crudeoil");
        Fluid ipNaphtha = fluid(h, "immersivepetroleum:naphtha");
        Fluid ipDiesel = fluid(h, "immersivepetroleum:diesel");
        Fluid ipDieselS = fluid(h, "immersivepetroleum:diesel_sulfur");
        Fluid ipGasoline = fluid(h, "immersivepetroleum:gasoline");
        Fluid ipKerosene = fluid(h, "immersivepetroleum:kerosene");
        Fluid ipPetGas = fluid(h, "immersivepetroleum:petroleum_gas");

        check(h, processRecipe(h, "mi:distillation/crude_oil").fluidInputs().getFirst().matches(ipCrude),
                "IP 原油应能进 MI 常压蒸馏塔");
        check(h, processRecipe(h, "mi:cracking/naphtha").fluidInputs().getFirst().matches(ipNaphtha),
                "IP 石脑油应能进 MI 裂解炉");
        check(h, GasTurbineLogic.heatValueFor(ipDiesel) == 40_000L, "IP 柴油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(ipDieselS) == 36_000L, "IP 含硫柴油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(ipGasoline) == 42_000L, "IP 汽油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(ipKerosene) == 40_000L, "IP 煤油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(ipPetGas) == 6_000L, "IP 石油气应能进 MI 燃气轮机");
        check(h, inTag(MiFluids.FUEL_OIL.get(), "immersivepetroleum:burnable_in_flarestack")
                && inTag(MiFluids.NATURAL_GAS.get(), "immersivepetroleum:burnable_in_flarestack"),
                "MI 燃料油与天然气应能进 IP 火炬塔");
        check(h, hasRecipe(h, "mi:compat/petroleum/small_boiler_kerosene")
                && hasRecipe(h, "mi:compat/petroleum/large_boiler_gasoline")
                && hasRecipe(h, "mi:compat/petroleum/small_boiler_petroleum_gas"),
                "IP 煤油/汽油/石油气锅炉配方应已加载");
        h.succeed();
    }

    /** Create: Diesel Generators 双向互通验证。 */
    @GameTest(template = TEMPLATE)
    public static void createDieselGeneratorsInterop(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "createdieselgenerators", "OilCompatGameTests.createDieselGeneratorsInterop")) return;
        Fluid cdgCrude = fluid(h, "createdieselgenerators:crude_oil");
        Fluid cdgDiesel = fluid(h, "createdieselgenerators:diesel");
        Fluid cdgGasoline = fluid(h, "createdieselgenerators:gasoline");
        Fluid cdgBiodiesel = fluid(h, "createdieselgenerators:biodiesel");

        check(h, processRecipe(h, "mi:distillation/crude_oil").fluidInputs().getFirst().matches(cdgCrude),
                "CDG 原油应能进 MI 常压蒸馏塔");
        check(h, GasTurbineLogic.heatValueFor(cdgDiesel) == 40_000L, "CDG 柴油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(cdgGasoline) == 42_000L, "CDG 汽油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(cdgBiodiesel) == 36_000L, "CDG 生物柴油应能进 MI 燃气轮机");
        // 验证 CDG 数据包注册表已加载 MI fuel_oil 与 naphtha 的燃料定义
        ResourceKey<Registry<Object>> fuelTypeRegKey = ResourceKey.createRegistryKey(
                ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "fuel_type"));
        var regOpt = h.getLevel().registryAccess().registry(fuelTypeRegKey);
        check(h, regOpt.isPresent(), "CDG fuel_type 数据包注册表应存在");
        var reg = regOpt.get();
        check(h, reg.containsKey(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "mi_fuel_oil"))
                && reg.containsKey(ResourceLocation.fromNamespaceAndPath("createdieselgenerators", "mi_naphtha")),
                "CDG 应已加载 MI fuel_oil 与 naphtha 引擎燃料定义");
        h.succeed();
    }

    /** Create: The Factory Must Grow (TFMG) 双向互通验证。 */
    @GameTest(template = TEMPLATE)
    public static void tfmgInterop(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "tfmg", "OilCompatGameTests.tfmgInterop")) return;
        Fluid tfmgCrude = fluid(h, "tfmg:crude_oil");
        Fluid tfmgNaphtha = fluid(h, "tfmg:naphtha");
        Fluid tfmgHeavy = fluid(h, "tfmg:heavy_oil");
        Fluid tfmgDiesel = fluid(h, "tfmg:diesel");
        Fluid tfmgKerosene = fluid(h, "tfmg:kerosene");
        Fluid tfmgGasoline = fluid(h, "tfmg:gasoline");
        Fluid tfmgLpg = fluid(h, "tfmg:lpg");
        Fluid tfmgEthylene = fluid(h, "tfmg:ethylene");
        Fluid tfmgPropylene = fluid(h, "tfmg:propylene");

        check(h, processRecipe(h, "mi:distillation/crude_oil").fluidInputs().getFirst().matches(tfmgCrude),
                "TFMG 原油应能进 MI 常压蒸馏塔");
        check(h, processRecipe(h, "mi:cracking/naphtha").fluidInputs().getFirst().matches(tfmgNaphtha),
                "TFMG 石脑油应能进 MI 裂解炉");
        check(h, processRecipe(h, "mi:polymerization/polyethylene").fluidInputs().getFirst().matches(tfmgEthylene),
                "TFMG 乙烯应能进 MI 聚合釜");
        check(h, processRecipe(h, "mi:polymerization/polypropylene").fluidInputs().getFirst().matches(tfmgPropylene),
                "TFMG 丙烯应能进 MI 聚合釜");
        check(h, processRecipe(h, "mi:chemical_reactor/cutting_fluid").fluidInputs().getFirst().matches(tfmgHeavy),
                "TFMG 重油应能进 MI 切削液反应釜");
        check(h, GasTurbineLogic.heatValueFor(tfmgDiesel) == 40_000L, "TFMG 柴油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(tfmgKerosene) == 40_000L, "TFMG 煤油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(tfmgGasoline) == 42_000L, "TFMG 汽油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(tfmgLpg) == 24_000L, "TFMG 液化石油气应能进 MI 燃气轮机");
        check(h, hasRecipe(h, "mi:compat/tfmg/distillation/crude_oil"), "TFMG 蒸馏 MI 原油配方应已加载");
        check(h, inTag(MiFluids.FUEL_OIL.get(), "tfmg:firebox_fuel") && inTag(MiFluids.NATURAL_GAS.get(), "tfmg:gas"),
                "MI 燃料油与天然气应已挂入 TFMG 燃料与气体标签");
        h.succeed();
    }

    /** PneumaticCraft: Repressurized 双向互通验证。 */
    @GameTest(template = TEMPLATE)
    public static void pneumaticCraftInterop(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "pneumaticcraft", "OilCompatGameTests.pneumaticCraftInterop")) return;
        Fluid pncOil = fluid(h, "pneumaticcraft:oil");
        Fluid pncDiesel = fluid(h, "pneumaticcraft:diesel");
        Fluid pncKerosene = fluid(h, "pneumaticcraft:kerosene");
        Fluid pncGasoline = fluid(h, "pneumaticcraft:gasoline");
        Fluid pncLpg = fluid(h, "pneumaticcraft:lpg");
        Fluid pncBiodiesel = fluid(h, "pneumaticcraft:biodiesel");

        check(h, processRecipe(h, "mi:distillation/crude_oil").fluidInputs().getFirst().matches(pncOil),
                "气动工艺原油应能进 MI 常压蒸馏塔");
        check(h, GasTurbineLogic.heatValueFor(pncDiesel) == 40_000L, "气动工艺柴油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(pncKerosene) == 40_000L, "气动工艺煤油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(pncGasoline) == 42_000L, "气动工艺汽油应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(pncLpg) == 24_000L, "气动工艺 LPG 应能进 MI 燃气轮机");
        check(h, GasTurbineLogic.heatValueFor(pncBiodiesel) == 36_000L, "气动工艺生物柴油应能进 MI 燃气轮机");
        check(h, inTag(MiFluids.CRUDE_OIL.get(), "pneumaticcraft:seismic_sensor_interesting"),
                "MI 原油应能被气动工艺地震仪识别");
        for (String name : new String[]{"fuel_oil", "naphtha", "natural_gas", "refinery_gas", "fuel_gas"}) {
            check(h, hasRecipe(h, "mi:compat/pneumaticcraft/fuel_" + name),
                    "气动工艺燃料品质配方 fuel_" + name + " 应已加载");
        }
        h.succeed();
    }

    /** Create: Liquid Fuel 烈焰人燃烧室液体燃料数据映射验证。 */
    @GameTest(template = TEMPLATE)
    public static void createLiquidFuelInterop(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "createliquidfuel", "OilCompatGameTests.createLiquidFuelInterop")) return;
        var mapType = net.neoforged.neoforge.registries.RegistryManager.getDataMap(
                Registries.FLUID, ResourceLocation.fromNamespaceAndPath("createliquidfuel", "liquid_fuel"));
        check(h, mapType != null, "createliquidfuel:liquid_fuel DataMap 应已注册");
        var dataMap = BuiltInRegistries.FLUID.getDataMap(mapType);
        check(h, dataMap.containsKey(BuiltInRegistries.FLUID.getResourceKey(MiFluids.DIESEL.get()).orElseThrow())
                && dataMap.containsKey(BuiltInRegistries.FLUID.getResourceKey(MiFluids.FUEL_OIL.get()).orElseThrow())
                && dataMap.containsKey(BuiltInRegistries.FLUID.getResourceKey(MiFluids.NAPHTHA.get()).orElseThrow())
                && dataMap.containsKey(BuiltInRegistries.FLUID.getResourceKey(MiFluids.NATURAL_GAS.get()).orElseThrow()),
                "MI 柴油/燃料油/石脑油/天然气应均已注册进 Create Liquid Fuel 燃烧室数据映射");
        h.succeed();
    }

    private static boolean inTag(Fluid f, String tagId) {
        return f.builtInRegistryHolder().is(TagKey.create(Registries.FLUID, ResourceLocation.parse(tagId)));
    }

    private static Fluid fluid(GameTestHelper h, String id) {
        Fluid f = BuiltInRegistries.FLUID.get(ResourceLocation.parse(id));
        check(h, f != Fluids.EMPTY, "流体 " + id + " 应已注册");
        return f;
    }

    private static boolean hasRecipe(GameTestHelper h, String id) {
        return h.getLevel().getRecipeManager().byKey(ResourceLocation.parse(id)).isPresent();
    }

    private static ProcessRecipe processRecipe(GameTestHelper h, String id) {
        return h.getLevel().getRecipeManager().byKey(ResourceLocation.parse(id))
                .map(holder -> holder.value() instanceof ProcessRecipe pr ? pr : null).orElse(null);
    }
}
