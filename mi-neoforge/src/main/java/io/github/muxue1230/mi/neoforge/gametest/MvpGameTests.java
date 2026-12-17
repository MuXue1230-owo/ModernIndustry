package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.logic.ProcessMachineLogic;
import io.github.muxue1230.mi.material.MiMaterials;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** MVP 后半段设施的游戏内测试：有色冶金、控制、物流、加工装配、石化、开局设备。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MvpGameTests {
    static final String TEMPLATE = "empty_9x9";
    static final Direction F = Direction.NORTH;

    private MvpGameTests() {}

    static ItemPortBlockEntity itemIn(GameTestHelper h, BlockPos ctrl, int x, int y, int z) {
        return place(h, at(h, ctrl, F, x, y, z), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
    }

    static ItemPortBlockEntity itemOut(GameTestHelper h, BlockPos ctrl, int x, int y, int z) {
        return place(h, at(h, ctrl, F, x, y, z), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
    }

    static FluidPortBlockEntity fluidIn(GameTestHelper h, BlockPos ctrl, int x, int y, int z) {
        return place(h, at(h, ctrl, F, x, y, z), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
    }

    static FluidPortBlockEntity fluidOut(GameTestHelper h, BlockPos ctrl, int x, int y, int z) {
        return place(h, at(h, ctrl, F, x, y, z), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
    }

    /** 能源口 + 正前方（结构外）一台创造模式发电机。 */
    static void power(GameTestHelper h, BlockPos ctrl, net.minecraft.world.level.block.Block port, int x, int y, int z, int fx, int fy, int fz) {
        put(h, at(h, ctrl, F, x, y, z), port.defaultBlockState());
        put(h, at(h, ctrl, F, fx, fy, fz), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
    }

    static void form(GameTestHelper h, ControllerBlockEntity be, String name) {
        check(h, be.tryForm(null, true), name + "应当成型：" + be.lastErrors());
    }

    static String reason(ControllerBlockEntity be) {
        return be.machine().status() + "/" + be.machine().reason().id().getPath();
    }

    /** 缺电时的诊断：能源口存量、是否成型，发电机是否在、所在区块是否在 tick。 */
    static String energyDiag(GameTestHelper h, BlockPos ctrl, int x, int y, int z, int gx, int gy, int gz) {
        var level = h.getLevel();
        BlockPos port = at(h, ctrl, F, x, y, z), gen = at(h, ctrl, F, gx, gy, gz);
        String p = level.getBlockEntity(port) instanceof io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity e
                ? "口存 " + e.buffer().stored() + " J、" + (e.isFormed() ? "成型" : "未成型") : "口不在（" + level.getBlockState(port) + "）";
        String g = level.getBlockEntity(gen) != null ? "发电机在" : "发电机不在（" + level.getBlockState(gen) + "）";
        return "；" + p + "，" + g + "，区块 tick " + level.shouldTickBlocksAt(gen) + "/" + level.shouldTickBlocksAt(port)
                + "，口区块 " + new net.minecraft.world.level.ChunkPos(port) + "，发电机区块 " + new net.minecraft.world.level.ChunkPos(gen);
    }

    static Fluid molten(String material) {
        return MiMaterials.fluid(MiConstants.id(material), MiConstants.id("molten")).orElseThrow().get();
    }

    // ---------------- 有色冶金 ----------------

    /** 铜锌冶炼厂（2 个电解槽 + 制酸塔）：精矿直接出高纯铜；阳极板、二氧化硫、硫酸都在厂内流转。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1400)
    public static void copperZincPlantRefinesConcentrateInOnePlant(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "copper_zinc_plant", ctrl, F, new int[]{2});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        FluidPortBlockEntity air = fluidIn(h, ctrl, -1, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, 0, 0, 5);
        FluidPortBlockEntity fluidOut = fluidOut(h, ctrl, 1, 0, 5);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 2, 0, -1, 3, 0);
        put(h, at(h, ctrl, F, 0, 1, 2), MiBlocks.CATALYST_BED.get().defaultBlockState());
        form(h, be, "铜锌冶炼厂");
        in.setItem(0, new ItemStack(MiItems.COPPER_CONCENTRATE.get(), 4));
        in.setItem(1, new ItemStack(MiItems.QUARTZ_SAND.get(), 1));
        in.setItem(2, new ItemStack(Items.COAL, 1));
        air.tank().fill(new TemperedFluid(MiFluids.COMPRESSED_AIR.get(), 250, Temperature.ofCelsius(25)), false);
        var logic = (io.github.muxue1230.mi.machines.logic.CopperZincPlantLogic) be.logic();
        h.succeedWhen(() -> {
            int n = out.count(s -> s.is(Items.COPPER_INGOT) && s.get(MiDataComponents.PURITY.get()) == PurityGrade.HIGH);
            check(h, n == 2, "应得 2 个高纯铜锭，实际 " + n + "，状态 " + reason(be) + energyDiag(h, ctrl, -1, 2, 0, -1, 3, 0));
            check(h, out.count(s -> s.is(MiItems.COPPER_ANODE.get())) == 0, "阳极板应留在厂内，不出料");
            check(h, fluidOut.tank().isEmpty(), "二氧化硫应在厂内制成硫酸，不外排");
            check(h, logic.tankAmount(MiFluids.SULFURIC_ACID.get()) == 240, "250 mB 硫酸电解用掉 10 mB，实际 "
                    + logic.tankAmount(MiFluids.SULFURIC_ACID.get()));
        });
    }

    /** 不装催化床：二氧化硫从流体出料口排出；锌焙砂留在厂内，用外购硫酸电积成锌锭。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void copperZincPlantWithoutAcidTowerVentsSulfurDioxide(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "copper_zinc_plant", ctrl, F, new int[]{1});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        FluidPortBlockEntity acid = fluidIn(h, ctrl, -1, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, 0, 0, 4);
        FluidPortBlockEntity gas = fluidOut(h, ctrl, 1, 0, 4);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 2, 0, -1, 3, 0);
        form(h, be, "铜锌冶炼厂");
        in.setItem(0, new ItemStack(MiItems.ZINC_CONCENTRATE.get(), 2));
        in.setItem(1, new ItemStack(Items.COAL, 1));
        acid.tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 100, Temperature.ofCelsius(25)), false);
        h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(io.github.muxue1230.mi.process.OutputUnification.targetOf(part("zinc", "ingot")))) == 1,
                    "应电积出 1 个锌锭，状态 " + reason(be));
            check(h, gas.tank().fluid() == MiFluids.SULFUR_DIOXIDE.get() && gas.tank().amount() == 500, "应排出 500 mB 二氧化硫");
        });
    }

    /** 难度曲线阶段 1：钒钛渣钠化焙烧要炉温 800–850 °C；冶炼炉先升温，到了窗口才出五氧化二钒。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void vanadiumSaltRoastingWaitsForFurnaceTemperature(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "copper_zinc_plant", ctrl, F, new int[]{1});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        FluidPortBlockEntity water = fluidIn(h, ctrl, -1, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, 0, 0, 4);
        fluidOut(h, ctrl, 1, 0, 4);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 2, 0, -1, 3, 0);
        form(h, be, "铜锌冶炼厂");
        in.setItem(0, new ItemStack(MiItems.VANADIUM_TITANIUM_SLAG.get(), 4));
        in.setItem(1, new ItemStack(MiItems.ROCK_SALT.get(), 2));
        in.setItem(2, new ItemStack(Items.COAL, 1));
        water.tank().fill(new TemperedFluid(Fluids.WATER, 250, Temperature.ofCelsius(25)), false);
        var logic = (io.github.muxue1230.mi.machines.logic.CopperZincPlantLogic) be.logic();
        h.runAfterDelay(10, () -> {
            check(h, logic.furnaceTemperature() < 800, "开炉 10 tick 炉温不应已到 800 °C，实际 " + logic.furnaceTemperature());
            check(h, out.count(s -> s.is(MiItems.VANADIUM_PENTOXIDE.get())) == 0, "炉温没到不应出五氧化二钒");
        });
        h.succeedWhen(() -> {
            int v = out.count(s -> s.is(MiItems.VANADIUM_PENTOXIDE.get()));
            check(h, v == 1, "应焙烧出 1 个五氧化二钒，实际 " + v + "，炉温 " + Math.round(logic.furnaceTemperature()) + "，状态 " + reason(be));
            check(h, logic.furnaceTemperature() >= 800 && logic.furnaceTemperature() <= 850, "炉温应在窗口里");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void acidPlantNeedsCatalystBed(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "acid_plant", ctrl, F, new int[0]);
        FluidPortBlockEntity so2 = fluidIn(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity air = fluidIn(h, ctrl, 1, 0, 0);
        FluidPortBlockEntity acid = fluidOut(h, ctrl, 0, 0, 2);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 3, 0, 0, 4, 0);
        check(h, !be.tryForm(null, true), "没有催化床不应成型");
        put(h, at(h, ctrl, F, 0, 1, 1), MiBlocks.CATALYST_BED.get().defaultBlockState());
        form(h, be, "制酸塔");
        so2.tank().fill(new TemperedFluid(MiFluids.SULFUR_DIOXIDE.get(), 1000, Temperature.ofCelsius(300)), false);
        air.tank().fill(new TemperedFluid(MiFluids.COMPRESSED_AIR.get(), 500, Temperature.ofCelsius(25)), false);
        h.succeedWhen(() -> check(h, acid.tank().fluid() == MiFluids.SULFURIC_ACID.get() && acid.tank().amount() == 500,
                "1000 mB 二氧化硫应制成 500 mB 硫酸，实际 " + acid.tank().amount() + "，状态 " + reason(be)));
    }

    /** 电解车间两槽并行：2 块粗铜阳极板电解成 2 个高纯铜锭。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void electrolysisRefinesHighPurityCopper(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "electrolysis_plant", ctrl, F, new int[]{2});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity acid = fluidIn(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 1, 0, -1, 1, -1);
        form(h, be, "电解车间");
        in.setItem(0, new ItemStack(MiItems.COPPER_ANODE.get(), 2));
        acid.tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 100, Temperature.ofCelsius(25)), false);
        h.succeedWhen(() -> {
            int n = out.count(s -> s.is(Items.COPPER_INGOT) && s.get(MiDataComponents.PURITY.get()) == PurityGrade.HIGH);
            check(h, n == 2, "应得 2 个高纯铜锭，实际 " + n + "，状态 " + reason(be));
            check(h, acid.tank().amount() == 90, "两批共耗 10 mB 硫酸");
        });
    }

    /** 氯碱电解：盐水 → 烧碱液 + 氯气 + 氢气，三种流体各进一个出料口。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void chlorAlkaliSplitsBrine(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "electrolysis_plant", ctrl, F, new int[]{1});
        itemIn(h, ctrl, -2, 0, 0);
        FluidPortBlockEntity brine = fluidIn(h, ctrl, 1, 0, 0);
        FluidPortBlockEntity[] outs = {fluidOut(h, ctrl, -1, 0, 3), fluidOut(h, ctrl, 0, 0, 3), fluidOut(h, ctrl, 1, 0, 3)};
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 1, 0, -1, 1, -1);
        form(h, be, "电解车间");
        brine.tank().fill(new TemperedFluid(MiFluids.BRINE.get(), 1000, Temperature.ofCelsius(25)), false);
        h.succeedWhen(() -> {
            java.util.Set<Fluid> got = new java.util.HashSet<>();
            for (FluidPortBlockEntity o : outs) if (o.tank().amount() == 250) got.add(o.tank().fluid());
            check(h, got.equals(java.util.Set.of(MiFluids.CAUSTIC_SODA.get(), MiFluids.CHLORINE.get(), MiFluids.HYDROGEN.get())),
                    "应各得 250 mB 烧碱液、氯气、氢气，实际 " + got + "，状态 " + reason(be));
        });
    }

    /** 氧化铝精炼厂：5 bar 蒸汽压力不够，换 10 bar 后溶出。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void aluminaRefineryNeedsTenBarSteam(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "alumina_refinery", ctrl, F, new int[]{1});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity soda = fluidIn(h, ctrl, 1, 0, 0);
        FluidPortBlockEntity steam = fluidIn(h, ctrl, 2, 0, 0);
        FluidPortBlockEntity back = fluidOut(h, ctrl, 0, 0, 3);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 1, 0, -1, 1, -1);
        form(h, be, "氧化铝精炼厂");
        in.setItem(0, new ItemStack(MiItems.BAUXITE_CONCENTRATE.get(), 4));
        soda.tank().fill(new TemperedFluid(MiFluids.CAUSTIC_SODA.get(), 250, Temperature.ofCelsius(25)), false);
        steam.tank().fill(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(180),
                Units.bar(5), TemperedFluid.DEFAULT_PURITY), false);
        h.runAfterDelay(60, () -> {
            check(h, be.machine().reason().id().getPath().equals("pressure_low"), "5 bar 应提示压力不足，实际 " + reason(be));
            steam.tank().drain(null, 1000, false);
            steam.fillExternal(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(180),
                    Units.bar(10), TemperedFluid.DEFAULT_PURITY), false);
        });
        h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(MiItems.ALUMINA.get())) == 2, "应得 2 氧化铝，状态 " + reason(be) + "，蒸汽 " + steam.tank().content());
            check(h, out.count(s -> s.is(MiItems.RED_MUD.get())) == 1, "应得 1 赤泥");
            check(h, back.tank().amount() == 200, "应回收 200 mB 碱液");
        });
    }

    /** 主世界石英：石英砂在溶出高压釜里用烧碱和 10 bar 蒸汽水热法长成石英晶体（4 砂 → 1 石英）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1800)
    public static void aluminaRefineryGrowsHydrothermalQuartz(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "alumina_refinery", ctrl, F, new int[]{1});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity soda = fluidIn(h, ctrl, 1, 0, 0);
        FluidPortBlockEntity steam = fluidIn(h, ctrl, 2, 0, 0);
        FluidPortBlockEntity back = fluidOut(h, ctrl, 0, 0, 3);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 1, 0, -1, 1, -1);
        form(h, be, "氧化铝精炼厂");
        in.setItem(0, new ItemStack(MiItems.QUARTZ_SAND.get(), 4));
        soda.tank().fill(new TemperedFluid(MiFluids.CAUSTIC_SODA.get(), 50, Temperature.ofCelsius(25)), false);
        steam.tank().fill(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(180),
                Units.bar(10), TemperedFluid.DEFAULT_PURITY), false);
        h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(Items.QUARTZ)) == 1, "4 石英砂应长出 1 石英，状态 " + reason(be));
            check(h, back.tank().amount() == 40, "应回收 40 mB 碱液，实际 " + back.tank().amount());
        });
    }

    /** 铝电解槽冷启动：有料时用电预热，槽温上升但还不能电解。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void aluminumPotlinePreheatsElectrically(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "aluminum_smelter", ctrl, F, new int[]{2});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        FluidPortBlockEntity cryo = fluidIn(h, ctrl, 1, 0, 0);
        fluidOut(h, ctrl, -1, 0, 4);
        fluidOut(h, ctrl, 1, 0, 4);
        power(h, ctrl, MiPower.MV_ENERGY_PORT.get(), -1, 1, 0, -1, 1, -1);
        form(h, be, "铝电解槽系列");
        in.setItem(0, new ItemStack(MiItems.ALUMINA.get(), 16));
        in.setItem(1, new ItemStack(MiItems.CARBON_ANODE.get(), 2));
        cryo.tank().fill(new TemperedFluid(MiFluids.MOLTEN_CRYOLITE.get(), 200, Temperature.ofCelsius(1000)), false);
        var logic = (ProcessMachineLogic) be.logic();
        h.succeedWhen(() -> {
            check(h, Temperature.toCelsius(logic.temperature()) > 60, "应用电预热升温，实际 " + Temperature.format(logic.temperature()));
            check(h, in.count(s -> s.is(MiItems.ALUMINA.get())) == 16, "槽温不到 920 °C 不应开始电解");
        });
    }

    /** 铝电解槽在 960 °C 下两槽并行电解，电解放热维持槽温。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void aluminumPotlineRunsAtTemperature(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "aluminum_smelter", ctrl, F, new int[]{2});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        FluidPortBlockEntity cryo = fluidIn(h, ctrl, 1, 0, 0);
        fluidOut(h, ctrl, -1, 0, 4);
        fluidOut(h, ctrl, 1, 0, 4);
        power(h, ctrl, MiPower.MV_ENERGY_PORT.get(), -1, 1, 0, -1, 1, -1);
        form(h, be, "铝电解槽系列");
        var logic = (ProcessMachineLogic) be.logic();
        logic.setTemperature(Temperature.ofCelsius(960));
        in.setItem(0, new ItemStack(MiItems.ALUMINA.get(), 16));
        in.setItem(1, new ItemStack(MiItems.CARBON_ANODE.get(), 2));
        cryo.tank().fill(new TemperedFluid(MiFluids.MOLTEN_CRYOLITE.get(), 200, Temperature.ofCelsius(1000)), false);
        h.runAfterDelay(300, () -> {
            check(h, in.count(s -> s.is(MiItems.ALUMINA.get())) == 0, "两槽应各投 8 氧化铝开始电解，状态 " + reason(be));
            check(h, Temperature.toCelsius(logic.temperature()) >= 920, "电解中槽温应维持在 920 °C 以上，实际 " + Temperature.format(logic.temperature()));
            h.succeed();
        });
    }

    // ---------------- 基础控制与保护 ----------------

    static io.github.muxue1230.mi.machines.control.BasicControllerBlock.ControllerBE controller(GameTestHelper h, BlockPos rel, String program) {
        put(h, h.absolutePos(rel), io.github.muxue1230.mi.machines.MiControl.BASIC_CONTROLLER.get().defaultBlockState());
        var c = (io.github.muxue1230.mi.machines.control.BasicControllerBlock.ControllerBE) h.getLevel().getBlockEntity(h.absolutePos(rel));
        c.setProgram(program);
        return c;
    }

    /** 温度传感器读流体口的温度，超过 80 °C 时关阀门、输出红石；降温后恢复。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void controllerClosesValveWhenHot(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos portPos = h.absolutePos(new BlockPos(5, 1, 1));
        FluidPortBlockEntity port = place(h, portPos, MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        port.tank().fill(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(90)), false);
        put(h, h.absolutePos(new BlockPos(4, 1, 1)), io.github.muxue1230.mi.machines.MiControl.TEMPERATURE_SENSOR.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.EAST));
        put(h, h.absolutePos(new BlockPos(3, 1, 1)), io.github.muxue1230.mi.machines.MiControl.DATA_CABLE.get().defaultBlockState());
        put(h, h.absolutePos(new BlockPos(2, 1, 1)), io.github.muxue1230.mi.machines.MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos valvePos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, valvePos, MiLogistics.VALVE.get().defaultBlockState());
        var valve = (io.github.muxue1230.mi.logistics.pipe.ValveBlock.ValveBlockEntity) level.getBlockEntity(valvePos);
        valve.setLabel("inlet");
        var c = controller(h, new BlockPos(1, 1, 1), "# 过热保护\nIF temperature > 80 THEN VALVE inlet 0; SIGNAL 15 ELSE VALVE inlet 100; SIGNAL 0");
        check(h, c.program().errors().isEmpty(), "程序应无错误：" + c.program().errors());
        h.runAfterDelay(40, () -> {
            check(h, valve.opening() == 0, "90 °C 时阀门应关闭，实际 " + valve.opening() + "，缺 " + c.missing());
            check(h, c.signal() == 15 && level.getSignal(h.absolutePos(new BlockPos(1, 1, 1)), Direction.WEST) == 15, "应输出 15 级红石");
            port.tank().setTemperature(Temperature.ofCelsius(40));
        });
        h.succeedWhen(() -> {
            check(h, h.getTick() > 40, "等降温");
            check(h, valve.opening() == 100 && c.signal() == 0, "降温后应重新开阀、红石归零");
        });
    }

    /** 控制器按名字停机、开机：红石信号进来时停掉储罐，撤掉后恢复。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void controllerStopsMachineByName(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "fluid_tank", ctrl, F, new int[]{1});
        fluidIn(h, ctrl, -1, 0, 0);
        fluidOut(h, ctrl, 1, 0, 0);
        form(h, be, "储罐");
        be.setLabel("tank");
        put(h, at(h, ctrl, F, 0, 0, -1), io.github.muxue1230.mi.machines.MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos cpos = new BlockPos(4, 2, 1);
        check(h, h.absolutePos(cpos).equals(at(h, ctrl, F, 0, 0, -2)), "控制器位置");
        controller(h, cpos, "IF redstone > 0 THEN STOP tank ELSE START tank");
        BlockPos rs = h.absolutePos(new BlockPos(4, 2, 0));
        put(h, rs, net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState());
        h.runAfterDelay(30, () -> {
            check(h, be.machine().status() == io.github.muxue1230.mi.api.machine.MachineStatus.OFF, "有红石时储罐应停机，实际 " + reason(be));
            put(h, rs, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        });
        h.succeedWhen(() -> {
            check(h, h.getTick() > 30, "等撤掉红石");
            check(h, be.machine().status() != io.github.muxue1230.mi.api.machine.MachineStatus.OFF, "撤掉红石后应恢复运行");
        });
    }

    /** LV 断路器整定 25%（8 kW）：两个电解槽 24 kW 的负载让它跳闸。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void breakerTripsOnOverload(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 4);
        ControllerBlockEntity be = build(h, "electrolysis_plant", ctrl, F, new int[]{2});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        itemOut(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity acid = fluidIn(h, ctrl, 1, 0, 0);
        put(h, at(h, ctrl, F, -1, 1, 0), MiPower.LV_ENERGY_PORT.get().defaultBlockState());
        form(h, be, "电解车间");
        var cable = net.minecraft.core.Direction.Axis.Z;
        put(h, at(h, ctrl, F, -1, 1, -1), ProcessGameTests.line(MiPower.LV_CABLE.get(), cable));
        BlockPos breaker = at(h, ctrl, F, -1, 1, -2);
        put(h, breaker, io.github.muxue1230.mi.machines.MiControl.LV_BREAKER.get().defaultBlockState()
                .setValue(io.github.muxue1230.mi.machines.power.BreakerBlock.SETTING, 0));
        put(h, at(h, ctrl, F, -1, 1, -3), ProcessGameTests.line(MiPower.LV_CABLE.get(), cable));
        put(h, at(h, ctrl, F, -1, 1, -4), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        in.setItem(0, new ItemStack(MiItems.COPPER_ANODE.get(), 8));
        acid.tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 1000, Temperature.ofCelsius(25)), false);
        h.succeedWhen(() -> check(h, h.getLevel().getBlockState(breaker).getValue(io.github.muxue1230.mi.machines.power.BreakerBlock.OPEN),
                "24 kW 负载应让 8 kW 整定的断路器跳闸，状态 " + reason(be)));
    }

    /** 低压端口接到 MV 电缆上：贴着过压保护器时端口完好（只是收不到电）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void overvoltageProtectorSavesPort(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 4);
        ControllerBlockEntity be = build(h, "electrolysis_plant", ctrl, F, new int[]{1});
        itemIn(h, ctrl, -2, 0, 0);
        fluidIn(h, ctrl, 1, 0, 0);
        BlockPos portPos = at(h, ctrl, F, -1, 1, 0);
        put(h, portPos, MiPower.LV_ENERGY_PORT.get().defaultBlockState());
        form(h, be, "电解车间");
        put(h, at(h, ctrl, F, -1, 2, 0), io.github.muxue1230.mi.machines.MiControl.OVERVOLTAGE_PROTECTOR.get().defaultBlockState());
        put(h, at(h, ctrl, F, -1, 1, -1), ProcessGameTests.line(MiPower.MV_CABLE.get(), net.minecraft.core.Direction.Axis.Z));
        put(h, at(h, ctrl, F, -1, 1, -2), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        h.runAfterDelay(60, () -> {
            check(h, h.getLevel().getBlockState(portPos).is(MiPower.LV_ENERGY_PORT.get()), "有过压保护器时 LV 端口不应损毁");
            h.succeed();
        });
    }

    // ---------------- 物流 ----------------

    /** 机械臂从箱子抓物品放上传送带，分拣器把铁锭分到左边，其余直行；两边都经漏斗进箱子。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void armConveyorAndSorter(GameTestHelper h) {
        var level = h.getLevel();
        var east = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        var f6 = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
        var funnel = io.github.muxue1230.mi.machines.MiTransport.FUNNEL.get().defaultBlockState();
        BlockPos src = h.absolutePos(new BlockPos(1, 1, 2));
        put(h, src, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        var chest = (net.minecraft.world.Container) level.getBlockEntity(src);
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 8));
        chest.setItem(1, new ItemStack(Items.COBBLESTONE, 8));
        put(h, h.absolutePos(new BlockPos(2, 1, 2)), io.github.muxue1230.mi.machines.MiTransport.ROBOTIC_ARM.get().defaultBlockState().setValue(east, Direction.EAST));
        put(h, h.absolutePos(new BlockPos(2, 1, 3)), ProcessGameTests.line(MiPower.LV_CABLE.get(), Direction.Axis.Z));
        put(h, h.absolutePos(new BlockPos(2, 1, 4)), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        put(h, h.absolutePos(new BlockPos(3, 1, 2)), io.github.muxue1230.mi.machines.MiTransport.CONVEYOR.get().defaultBlockState().setValue(east, Direction.EAST));
        BlockPos sorterPos = h.absolutePos(new BlockPos(4, 1, 2));
        put(h, sorterPos, io.github.muxue1230.mi.machines.MiTransport.SORTER.get().defaultBlockState().setValue(east, Direction.EAST));
        ((io.github.muxue1230.mi.machines.transport.ConveyorBlock.ConveyorBlockEntity) level.getBlockEntity(sorterPos)).setFilter(new ItemStack(Items.IRON_INGOT));
        put(h, h.absolutePos(new BlockPos(4, 1, 1)), funnel.setValue(f6, Direction.NORTH));
        put(h, h.absolutePos(new BlockPos(5, 1, 2)), funnel.setValue(f6, Direction.EAST));
        BlockPos left = h.absolutePos(new BlockPos(4, 1, 0));
        BlockPos ahead = h.absolutePos(new BlockPos(6, 1, 2));
        put(h, left, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        put(h, ahead, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        h.succeedWhen(() -> {
            var l = (net.minecraft.world.Container) level.getBlockEntity(left);
            var a = (net.minecraft.world.Container) level.getBlockEntity(ahead);
            check(h, l.countItem(Items.IRON_INGOT) == 8 && l.countItem(Items.COBBLESTONE) == 0,
                    "左边箱子应有 8 个铁锭，实际 " + l.countItem(Items.IRON_INGOT) + " / 圆石 " + l.countItem(Items.COBBLESTONE));
            check(h, a.countItem(Items.COBBLESTONE) == 8 && a.countItem(Items.IRON_INGOT) == 0, "前方箱子应有 8 个圆石");
        });
    }

    /** 没电的机械臂不动。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void armNeedsPower(GameTestHelper h) {
        var level = h.getLevel();
        var facing = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        BlockPos src = h.absolutePos(new BlockPos(1, 1, 1));
        put(h, src, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        ((net.minecraft.world.Container) level.getBlockEntity(src)).setItem(0, new ItemStack(Items.IRON_INGOT, 8));
        put(h, h.absolutePos(new BlockPos(2, 1, 1)), io.github.muxue1230.mi.machines.MiTransport.ROBOTIC_ARM.get().defaultBlockState().setValue(facing, Direction.EAST));
        put(h, h.absolutePos(new BlockPos(3, 1, 1)), io.github.muxue1230.mi.machines.MiTransport.CONVEYOR.get().defaultBlockState().setValue(facing, Direction.EAST));
        h.runAfterDelay(60, () -> {
            check(h, ((net.minecraft.world.Container) level.getBlockEntity(src)).countItem(Items.IRON_INGOT) == 8, "没电时不应搬运");
            h.succeed();
        });
    }

    /** 进货必须走漏斗：传送带和机械臂都不能直接往箱子里放。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void chestsOnlyAcceptThroughFunnels(GameTestHelper h) {
        var level = h.getLevel();
        var hf = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        BlockPos belt = h.absolutePos(new BlockPos(1, 1, 1));
        put(h, belt, io.github.muxue1230.mi.machines.MiTransport.CONVEYOR.get().defaultBlockState().setValue(hf, Direction.EAST));
        ((io.github.muxue1230.mi.machines.transport.ConveyorBlock.ConveyorBlockEntity) level.getBlockEntity(belt)).insert(new ItemStack(Items.IRON_INGOT, 4), null, false);
        BlockPos c1 = h.absolutePos(new BlockPos(2, 1, 1));
        put(h, c1, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        BlockPos src = h.absolutePos(new BlockPos(1, 1, 4));
        put(h, src, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        ((net.minecraft.world.Container) level.getBlockEntity(src)).setItem(0, new ItemStack(Items.IRON_INGOT, 8));
        put(h, h.absolutePos(new BlockPos(2, 1, 4)), io.github.muxue1230.mi.machines.MiTransport.ROBOTIC_ARM.get().defaultBlockState().setValue(hf, Direction.EAST));
        put(h, h.absolutePos(new BlockPos(2, 1, 5)), ProcessGameTests.line(MiPower.LV_CABLE.get(), Direction.Axis.Z));
        put(h, h.absolutePos(new BlockPos(2, 1, 6)), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        BlockPos c2 = h.absolutePos(new BlockPos(3, 1, 4));
        put(h, c2, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        h.runAfterDelay(80, () -> {
            check(h, ((net.minecraft.world.Container) level.getBlockEntity(c1)).isEmpty(), "传送带不应直接塞进箱子");
            check(h, ((net.minecraft.world.Container) level.getBlockEntity(c2)).isEmpty(), "机械臂不应直接放进箱子");
            check(h, ((net.minecraft.world.Container) level.getBlockEntity(src)).countItem(Items.IRON_INGOT) == 8, "源箱子不应少东西");
            h.succeed();
        });
    }

    /** 箱子 → 漏斗 → 传送带 → 漏斗 → 箱子：物品经漏斗出入传输线。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void funnelsMoveChestToChest(GameTestHelper h) {
        var level = h.getLevel();
        var hf = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        var f6 = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
        BlockPos src = h.absolutePos(new BlockPos(1, 1, 1));
        put(h, src, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        ((net.minecraft.world.Container) level.getBlockEntity(src)).setItem(0, new ItemStack(Items.IRON_INGOT, 24));
        var funnel = io.github.muxue1230.mi.machines.MiTransport.FUNNEL.get().defaultBlockState();
        put(h, h.absolutePos(new BlockPos(2, 1, 1)), funnel.setValue(f6, Direction.WEST));
        for (int x = 3; x <= 5; x++) {
            put(h, h.absolutePos(new BlockPos(x, 1, 1)), io.github.muxue1230.mi.machines.MiTransport.CONVEYOR.get().defaultBlockState().setValue(hf, Direction.EAST));
        }
        put(h, h.absolutePos(new BlockPos(6, 1, 1)), funnel.setValue(f6, Direction.EAST));
        BlockPos dst = h.absolutePos(new BlockPos(7, 1, 1));
        put(h, dst, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        h.succeedWhen(() -> {
            int n = ((net.minecraft.world.Container) level.getBlockEntity(dst)).countItem(Items.IRON_INGOT);
            check(h, n == 24, "目标箱子应收到 24 个铁锭，实际 " + n);
        });
    }

    /** 机械臂从木桶取物时木桶打开，搬完合上。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void armOpensBarrelLid(GameTestHelper h) {
        var level = h.getLevel();
        var hf = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        BlockPos src = h.absolutePos(new BlockPos(1, 1, 1));
        put(h, src, net.minecraft.world.level.block.Blocks.BARREL.defaultBlockState());
        ((net.minecraft.world.Container) level.getBlockEntity(src)).setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        put(h, h.absolutePos(new BlockPos(2, 1, 1)), io.github.muxue1230.mi.machines.MiTransport.ROBOTIC_ARM.get().defaultBlockState().setValue(hf, Direction.EAST));
        put(h, h.absolutePos(new BlockPos(2, 1, 2)), ProcessGameTests.line(MiPower.LV_CABLE.get(), Direction.Axis.Z));
        put(h, h.absolutePos(new BlockPos(2, 1, 3)), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        put(h, h.absolutePos(new BlockPos(3, 1, 1)), io.github.muxue1230.mi.machines.MiTransport.FUNNEL.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.EAST));
        put(h, h.absolutePos(new BlockPos(4, 1, 1)), net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        boolean[] seenOpen = {false};
        h.onEachTick(() -> {
            if (level.getBlockState(src).getValue(net.minecraft.world.level.block.BarrelBlock.OPEN)) seenOpen[0] = true;
        });
        h.succeedWhen(() -> {
            check(h, seenOpen[0], "搬运时木桶应打开");
            check(h, ((net.minecraft.world.Container) level.getBlockEntity(src)).isEmpty(), "木桶应被搬空");
            check(h, !level.getBlockState(src).getValue(net.minecraft.world.level.block.BarrelBlock.OPEN), "搬完应合上");
        });
    }

    // ---------------- 机加工 ----------------

    static net.minecraft.world.item.Item part(String material, String form) {
        return MiMaterials.item(MiConstants.id(material), MiConstants.id(form)).orElseThrow();
    }

    /** 难度曲线阶段 1：车床等机床要热处理过的刀具；碳素工具钢刀具没热处理不行，热处理后可以。 */
    @GameTest(template = TEMPLATE)
    public static void machineToolsNeedHeatTreatedCuttingTool(GameTestHelper h) {
        var level = h.getLevel();
        ItemStack rod = new ItemStack(part("steel", "rod"));
        ItemStack casing = new ItemStack(MiBlocks.MACHINE_CASING.get());
        ItemStack motor = new ItemStack(MiPower.ELECTRIC_MOTOR.get());
        java.util.function.Function<ItemStack, String> craft = tool -> {
            var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 2,
                    List.of(tool.copy(), rod, tool.copy(), casing, motor, casing));
            return level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level)
                    .map(r -> net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getKey(r.value().assemble(input, level.registryAccess()).getItem()).toString())
                    .orElse("");
        };
        ItemStack raw = new ItemStack(MiItems.CARBON_TOOL_STEEL_TOOL.get());
        check(h, craft.apply(raw).isEmpty(), "没热处理的碳素工具钢刀具不应能做车床，实际得到 " + craft.apply(raw));
        ItemStack treated = raw.copy();
        treated.set(MiDataComponents.HEAT_TREATMENT.get(), 1);
        check(h, craft.apply(treated).equals("mi:lathe"), "热处理过的碳素工具钢刀具应能做车床，实际得到 " + craft.apply(treated));
        h.succeed();
    }

    /** 只有铣床：钢板铣成齿轮（产切屑），需要车床的钢棒配方不可用。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void machiningCenterMillsGears(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "machining_center", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        put(h, at(h, ctrl, F, -1, 0, 1), MiBlocks.MILLING_MACHINE.get().defaultBlockState());
        form(h, be, "机加工中心");
        in.setItem(0, new ItemStack(part("steel", "plate"), 2));
        in.setItem(1, new ItemStack(part("steel", "rod"), 1));
        h.succeedWhen(() -> {
            int gears = out.count(s -> s.is(part("steel", "gear")));
            check(h, gears == 4, "2 块钢板应铣成 4 个齿轮，实际 " + gears + "，状态 " + reason(be));
            check(h, in.count(s -> s.is(part("steel", "rod"))) == 1, "没有车床时钢棒不应被加工");
        });
    }

    /** 切削液：每件 50 mB，刀具按半件磨损（寿命 ×2）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void cuttingFluidHalvesToolWear(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "machining_center", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity cf = fluidIn(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        put(h, at(h, ctrl, F, -1, 0, 1), MiBlocks.MILLING_MACHINE.get().defaultBlockState());
        form(h, be, "机加工中心");
        cf.tank().fill(new TemperedFluid(io.github.muxue1230.mi.machines.MiFluids.CUTTING_FLUID.get(), 1000, Temperature.ofCelsius(25)), false);
        in.setItem(0, new ItemStack(part("steel", "plate"), 4));
        h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(part("steel", "gear"))) == 8, "4 块钢板应铣成 8 个齿轮，状态 " + reason(be));
            long dmg = ((io.github.muxue1230.mi.api.machine.WearView.Provider) be.logic()).wearParts().getFirst().damage();
            check(h, dmg == 2, "4 件加切削液刀具应只磨 2，实际 " + dmg);
            check(h, cf.tank().amount() == 800, "应耗 200 mB 切削液，剩 " + cf.tank().amount());
        });
    }

    /** 车床 + 磨床：钢棒车、磨成精加工轴（6 s + 4 s）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void machiningCenterTurnsAndGrindsShaft(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "machining_center", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        put(h, at(h, ctrl, F, -1, 0, 1), MiBlocks.LATHE.get().defaultBlockState());
        put(h, at(h, ctrl, F, 1, 0, 3), MiBlocks.GRINDER.get().defaultBlockState());
        form(h, be, "机加工中心");
        in.setItem(0, new ItemStack(part("steel", "rod"), 1));
        h.succeedWhen(() -> check(h, out.count(s -> s.is(MiItems.MACHINED_SHAFT.get())) == 1,
                "钢棒应加工成精加工轴，状态 " + reason(be)));
    }

    /** 零件在车床、磨床之间流转：车第二根时磨第一根，4 根轴约 6×4+4 = 28 s（串行要 40 s）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 640)
    public static void machiningCenterPipelinesStations(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "machining_center", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        put(h, at(h, ctrl, F, -1, 0, 1), MiBlocks.LATHE.get().defaultBlockState());
        put(h, at(h, ctrl, F, 1, 0, 3), MiBlocks.GRINDER.get().defaultBlockState());
        form(h, be, "机加工中心");
        in.setItem(0, new ItemStack(part("steel", "rod"), 4));
        h.succeedWhen(() -> check(h, out.count(s -> s.is(MiItems.MACHINED_SHAFT.get())) == 4,
                "4 根钢棒应在流水作业下 32 s 内加工完，实际 " + out.count(s -> s.is(MiItems.MACHINED_SHAFT.get())) + "，状态 " + reason(be)));
    }

    // ---------------- 装配 ----------------

    static void motorKit(java.util.function.BiConsumer<Integer, ItemStack> set, int n) {
        set.accept(0, new ItemStack(MiItems.MOTOR_HOUSING.get(), n));
        set.accept(1, new ItemStack(MiBlocks.COPPER_COIL.get(), 2 * n));
        set.accept(2, new ItemStack(MiItems.MACHINED_SHAFT.get(), n));
        set.accept(3, new ItemStack(MiItems.BEARING.get(), 2 * n));
        set.accept(4, new ItemStack(MiItems.BOLT.get(), 4 * n));
    }

    /** 手工装配台：不用电，4 道工序各 20 s 装出 1 个电动机组件。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1800)
    public static void handBenchAssemblesMotor(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, io.github.muxue1230.mi.machines.MiTransport.HAND_ASSEMBLY_BENCH.get().defaultBlockState());
        var bench = (io.github.muxue1230.mi.machines.transport.AssemblyBenchBlock.BenchBlockEntity) h.getLevel().getBlockEntity(pos);
        motorKit(bench::setItem, 1);
        h.runAfterDelay(1200, () -> check(h, bench.getItem(9).isEmpty(), "20 s 一道工序，1200 tick 内不应完成"));
        h.succeedWhen(() -> check(h, bench.getItem(9).is(MiItems.MOTOR_ASSEMBLY.get()), "应装出电动机组件"));
    }

    /** 一个装配工位：工具模块 + 连接口（入 / 出）+ 能源；工位沿图样 X+ 排开，每个 3 格宽。 */
    static ControllerBlockEntity station(GameTestHelper h, BlockPos ctrl, net.minecraft.world.level.block.Block tool, boolean linkIn, boolean linkOut) {
        ControllerBlockEntity be = build(h, "assembly_station", ctrl, F, new int[0]);
        put(h, at(h, ctrl, F, 0, 0, 1), tool.defaultBlockState());
        if (linkIn) put(h, at(h, ctrl, F, -1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_INPUT_PORT.get().defaultBlockState());
        if (linkOut) put(h, at(h, ctrl, F, 1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_OUTPUT_PORT.get().defaultBlockState());
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 1, 0, 0, 1, -1);
        return be;
    }

    /** 焊元件 → 焊导线 → 检测：三个工位传递工件，两块覆铜板装出两块控制板；满线时两件重叠加工。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 560)
    public static void assemblyStationsBuildControlBoards(GameTestHelper h) {
        BlockPos a = new BlockPos(7, 2, 1), b = new BlockPos(4, 2, 1), c = new BlockPos(1, 2, 1);
        check(h, at(h, a, F, 3, 0, 0).equals(h.absolutePos(b)), "测试布局假设：图样 X+ 指向下一个工位");
        ControllerBlockEntity sa = station(h, a, MiBlocks.SOLDERING_UNIT.get(), false, true);
        ControllerBlockEntity sb = station(h, b, MiBlocks.SOLDERING_UNIT.get(), true, true);
        ControllerBlockEntity sc = station(h, c, MiBlocks.TEST_BENCH.get(), true, false);
        ItemPortBlockEntity inA = itemIn(h, a, 0, 0, 2);
        ItemPortBlockEntity inB = itemIn(h, b, 0, 0, 2);
        ItemPortBlockEntity out = itemOut(h, c, 0, 0, 2);
        form(h, sa, "焊接工位");
        form(h, sb, "焊导线工位");
        form(h, sc, "检测工位");
        inA.setItem(0, new ItemStack(MiItems.CIRCUIT_BOARD.get(), 2));
        inA.setItem(1, new ItemStack(MiItems.ELECTRONIC_COMPONENT.get(), 8));
        inB.setItem(0, new ItemStack(MiMaterials.item(MiConstants.id("copper"), MiConstants.id("wire")).orElseThrow(), 4));
        h.succeedWhen(() -> {
            int n = out.count(s -> s.is(MiItems.CONTROL_BOARD.get()));
            check(h, n == 2, "应装出 2 块控制板，实际 " + n + "；工位 " + reason(sa) + " / " + reason(sb) + " / " + reason(sc));
        });
    }

    /** 线上缺检测工位：工件焊完传到线尾就停住，报「装配线缺工位」，不出成品。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void assemblyLineMissingStationStops(GameTestHelper h) {
        BlockPos a = new BlockPos(7, 2, 1), b = new BlockPos(4, 2, 1);
        ControllerBlockEntity sa = station(h, a, MiBlocks.SOLDERING_UNIT.get(), false, true);
        ControllerBlockEntity sb = station(h, b, MiBlocks.SOLDERING_UNIT.get(), true, false);
        ItemPortBlockEntity inA = itemIn(h, a, 0, 0, 2);
        ItemPortBlockEntity inB = itemIn(h, b, 0, 0, 2);
        ItemPortBlockEntity out = itemOut(h, b, 0, 1, 2);
        form(h, sa, "焊接工位");
        form(h, sb, "焊导线工位");
        inA.setItem(0, new ItemStack(MiItems.CIRCUIT_BOARD.get(), 1));
        inA.setItem(1, new ItemStack(MiItems.ELECTRONIC_COMPONENT.get(), 4));
        inB.setItem(0, new ItemStack(MiMaterials.item(MiConstants.id("copper"), MiConstants.id("wire")).orElseThrow(), 2));
        h.succeedWhen(() -> {
            check(h, sb.machine().reason().equals(io.github.muxue1230.mi.machines.logic.AssemblyStationLogic.LINE_INCOMPLETE),
                    "线尾应报缺工位，实际 " + reason(sb));
            check(h, out.isEmpty(), "没检测不应出成品");
        });
    }

    // ---------------- 石化 ----------------

    static boolean hasFluid(List<FluidPortBlockEntity> ports, Fluid f, long amount) {
        for (FluidPortBlockEntity p : ports) if (!p.tank().isEmpty() && p.tank().fluid() == f && p.tank().amount() >= amount) return true;
        return false;
    }

    static ControllerBlockEntity oilPump(GameTestHelper h, BlockPos ctrl) {
        ControllerBlockEntity be = build(h, "oil_pump", ctrl, F, new int[0]);
        fluidOut(h, ctrl, -1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 1, 0, 0, 1, 0, -1);
        form(h, be, "抽油机");
        return be;
    }

    /**
     * 大型海水取水口：背面 9 块格栅后面灌满水源，9 块都算泡水；在海洋 / 海滩群系里 4500 mB/s 出海水，
     * 别的群系报「不在海边」（测试世界的群系不固定，两种都认）。
     */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void seawaterIntakeCountsWetScreens(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        var level = h.getLevel();
        ControllerBlockEntity be = build(h, "seawater_intake", ctrl, F, new int[0]);
        FluidPortBlockEntity out = fluidOut(h, ctrl, -1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 1, 0, 0, 1, 0, -1);
        form(h, be, "大型海水取水口");
        for (int x = -1; x <= 1; x++)
            for (int y = -1; y <= 1; y++)
                level.setBlockAndUpdate(at(h, ctrl, F, x, y, 3), net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
        var biome = level.getBiome(h.absolutePos(ctrl));
        boolean ocean = biome.is(net.minecraft.tags.BiomeTags.IS_OCEAN) || biome.is(net.minecraft.tags.BiomeTags.IS_BEACH);
        h.succeedWhen(() -> {
            double wet = io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity.dataPoint(be, "wet_screens");
            check(h, wet == 9, "9 块格栅都应泡在水里，实际 " + wet + "，" + reason(be));
            if (ocean) {
                check(h, !out.tank().isEmpty() && out.tank().fluid() == MiFluids.SEAWATER.get(), "海边应出海水，" + reason(be));
            } else {
                check(h, be.machine().reason().equals(io.github.muxue1230.mi.machines.logic.SeawaterIntakeLogic.NOT_OCEAN),
                        "不在海边应报「不在海边」，实际 " + reason(be));
            }
        });
    }

    /** 没有油藏的地方抽油机不工作。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void oilPumpNeedsReservoir(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        var chunk = new net.minecraft.world.level.ChunkPos(h.absolutePos(ctrl));
        io.github.muxue1230.mi.machines.world.OilReservoirs.place(h.getLevel(), chunk, 0);
        ControllerBlockEntity be = oilPump(h, ctrl);
        h.runAfterDelay(60, () -> {
            check(h, be.machine().reason().equals(io.github.muxue1230.mi.machines.logic.OilPumpLogic.NO_RESERVOIR),
                    "储量为 0 的地方应报「没有油藏」，实际 " + reason(be));
            h.succeed();
        });
    }

    /** 油藏上的抽油机产 50 mB/s 原油；采出 90% 后降到 5 mB/s。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void oilPumpExtractsAndDepletes(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        var level = h.getLevel();
        var chunk = new net.minecraft.world.level.ChunkPos(h.absolutePos(ctrl));
        io.github.muxue1230.mi.machines.world.OilReservoirs.place(level, chunk, 1_000_000);
        io.github.muxue1230.mi.machines.world.OilReservoirs.setExtracted(level, chunk, 0);
        ControllerBlockEntity be = oilPump(h, ctrl);
        FluidPortBlockEntity out = (FluidPortBlockEntity) level.getBlockEntity(at(h, ctrl, F, -1, 0, 0));
        h.runAfterDelay(100, () -> {
            long n = out.tank().amount();
            check(h, out.tank().fluid() == MiFluids.CRUDE_OIL.get() && n >= 150 && n <= 250, "约 4 秒应产 150–250 mB 原油，实际 " + n + "，状态 " + reason(be));
            out.tank().drain(MiFluids.CRUDE_OIL.get(), n, false);
            io.github.muxue1230.mi.machines.world.OilReservoirs.setExtracted(level, chunk, 950_000);
        });
        h.runAfterDelay(200, () -> {
            long n = out.tank().amount();
            check(h, n > 0 && n <= 40, "枯竭后 5 秒应只产约 25 mB，实际 " + n);
            h.succeed();
        });
    }

    /** 基础石化装置：常压炉进煤 (-1,0,0)、原油 (1,0,0)、蒸汽 (0,0,2)；出料口在顶上 (0,1,0) 和每层塔板的侧线。 */
    static ControllerBlockEntity petro(GameTestHelper h, BlockPos ctrl, int trays, long crude, long steam, List<FluidPortBlockEntity> outs) {
        ControllerBlockEntity be = build(h, "petrochemical_plant", ctrl, F, new int[]{trays});
        itemIn(h, ctrl, -1, 0, 0).setItem(0, new ItemStack(Items.COAL, 32));
        FluidPortBlockEntity oil = fluidIn(h, ctrl, 1, 0, 0);
        if (crude > 0) oil.tank().fill(new TemperedFluid(MiFluids.CRUDE_OIL.get(), crude, Temperature.ofCelsius(25)), false);
        FluidPortBlockEntity st = fluidIn(h, ctrl, 0, 0, 2);
        if (steam > 0) st.tank().fill(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), steam, Temperature.ofCelsius(180)), false);
        outs.add(fluidOut(h, ctrl, 0, 1, 0));
        for (int i = 0; i < trays; i++) outs.add(fluidOut(h, ctrl, 1, 0, 3 + i));
        form(h, be, "基础石化装置");
        return be;
    }

    static io.github.muxue1230.mi.machines.logic.PetrochemicalPlantLogic petroLogic(ControllerBlockEntity be) {
        return (io.github.muxue1230.mi.machines.logic.PetrochemicalPlantLogic) be.logic();
    }

    static long fluidAmount(List<FluidPortBlockEntity> ports, Fluid f) {
        long n = 0;
        for (FluidPortBlockEntity p : ports) if (!p.tank().isEmpty() && p.tank().fluid() == f) n += p.tank().amount();
        return n;
    }

    /** 5 层塔板 + 裂解炉：4000 mB 原油分馏，石脑油留在厂内攒够一批裂解；柴油、燃料油、重油、12 bar 乙烯和丙烯出料。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 2000)
    public static void petrochemicalPlantDistillsAndCracks(GameTestHelper h) {
        List<FluidPortBlockEntity> outs = new java.util.ArrayList<>();
        ControllerBlockEntity be = petro(h, new BlockPos(4, 2, 0), 5, 4000, 500, outs);
        petroLogic(be).setTemperatures(370, 865);
        h.succeedWhen(() -> {
            check(h, fluidAmount(outs, MiFluids.DIESEL.get()) == 1000 && fluidAmount(outs, MiFluids.FUEL_OIL.get()) == 800
                    && fluidAmount(outs, MiFluids.HEAVY_OIL.get()) == 600, "应分出柴油、燃料油、重油，状态 " + reason(be));
            check(h, fluidAmount(outs, MiFluids.NAPHTHA.get()) == 0, "石脑油应留在厂内做裂解原料");
            long eth = fluidAmount(outs, MiFluids.ETHYLENE.get());
            check(h, eth >= 480 && eth <= 540, "865 °C 应裂解出约 518 mB 乙烯，实际 " + eth + "，炉温 " + Math.round(petroLogic(be).coilCelsius()));
            check(h, fluidAmount(outs, MiFluids.PROPYLENE.get()) > 150, "应有丙烯");
            for (FluidPortBlockEntity p : outs) {
                if (!p.tank().isEmpty() && p.tank().fluid() == MiFluids.ETHYLENE.get()) {
                    check(h, p.tank().content().pressure() >= Units.bar(12), "乙烯应为 12 bar");
                }
            }
            check(h, fluidAmount(outs, MiFluids.REFINERY_GAS.get()) == 0 && fluidAmount(outs, MiFluids.FUEL_GAS.get()) == 0,
                    "炼厂气、燃料气应留在厂内当燃料");
        });
    }

    /** 3 层塔板：只能分出轻质混合油（留作裂解原料）和重油，没有石脑油。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void shortTowerMakesLightMix(GameTestHelper h) {
        List<FluidPortBlockEntity> outs = new java.util.ArrayList<>();
        ControllerBlockEntity be = petro(h, new BlockPos(4, 2, 0), 3, 1000, 0, outs);
        petroLogic(be).setTemperatures(370, 20);
        h.succeedWhen(() -> {
            check(h, petroLogic(be).tank(MiFluids.LIGHT_OIL_MIX.get()) == 750 && fluidAmount(outs, MiFluids.HEAVY_OIL.get()) == 250,
                    "应分出 750 轻质混合油（厂内）与 250 重油，状态 " + reason(be));
            check(h, fluidAmount(outs, MiFluids.NAPHTHA.get()) == 0 && petroLogic(be).tank(MiFluids.NAPHTHA.get()) == 0, "不足 5 层不应出石脑油");
        });
    }

    /** 燃料阀被接管、开度 16%：炉管稳在约 820 °C，浅度裂解乙烯少、丙烯多。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void crackingYieldFollowsCoilTemperature(GameTestHelper h) {
        List<FluidPortBlockEntity> outs = new java.util.ArrayList<>();
        ControllerBlockEntity be = petro(h, new BlockPos(4, 2, 1), 1, 0, 500, outs);
        ((FluidPortBlockEntity) h.getLevel().getBlockEntity(at(h, new BlockPos(4, 2, 1), F, 1, 0, 0))).tank()
                .fill(new TemperedFluid(MiFluids.NAPHTHA.get(), 1000, Temperature.ofCelsius(25)), false);
        petroLogic(be).setTemperatures(20, 820);
        petroLogic(be).setValveOpening(16);
        h.succeedWhen(() -> {
            long eth = fluidAmount(outs, MiFluids.ETHYLENE.get());
            long pro = fluidAmount(outs, MiFluids.PROPYLENE.get());
            check(h, eth > 0, "应开始裂解，状态 " + reason(be) + "，炉温 " + Math.round(petroLogic(be).coilCelsius()));
            check(h, eth >= 330 && eth <= 450, "约 820 °C 乙烯应约 390 mB（低于 850 °C 的 500），实际 " + eth);
            check(h, pro >= 215, "浅度裂解丙烯应多于 200，实际 " + pro);
        });
    }

    /** 聚合并进石化装置：进料口有聚合催化剂时，裂解出的乙烯留在厂内，攒够 1000 mB 聚合成聚乙烯。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 2400)
    public static void petrochemicalPlantPolymerizes(GameTestHelper h) {
        List<FluidPortBlockEntity> outs = new java.util.ArrayList<>();
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = petro(h, ctrl, 1, 0, 1500, outs);
        ((FluidPortBlockEntity) h.getLevel().getBlockEntity(at(h, ctrl, F, 1, 0, 0))).tank()
                .fill(new TemperedFluid(MiFluids.NAPHTHA.get(), 3000, Temperature.ofCelsius(25)), false);
        ((ItemPortBlockEntity) h.getLevel().getBlockEntity(at(h, ctrl, F, -1, 0, 0))).setItem(1, new ItemStack(MiItems.POLYMERIZATION_CATALYST.get(), 1));
        petroLogic(be).setTemperatures(20, 865);
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
        h.succeedWhen(() -> {
            check(h, fs.itemOut().count(s -> s.is(MiItems.POLYETHYLENE.get())) == 8, "应聚合出 8 个聚乙烯，状态 " + reason(be));
            check(h, fluidAmount(outs, MiFluids.ETHYLENE.get()) == 0, "有催化剂时乙烯应留在厂内");
        });
    }

    /** 液体燃料：不放煤只给燃料油，裂解炉从 700 °C 自动升到 780 °C 以上开始裂解。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 2400)
    public static void crackingFurnaceBurnsFuelOil(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "petrochemical_plant", ctrl, F, new int[]{1});
        fluidIn(h, ctrl, -1, 0, 0).tank().fill(new TemperedFluid(MiFluids.NAPHTHA.get(), 1000, Temperature.ofCelsius(25)), false);
        fluidIn(h, ctrl, 0, 0, 2).tank().fill(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 500, Temperature.ofCelsius(180)), false);
        FluidPortBlockEntity oil = fluidIn(h, ctrl, 1, 0, 0);
        oil.tank().fill(new TemperedFluid(MiFluids.FUEL_OIL.get(), 1000, Temperature.ofCelsius(25)), false);
        List<FluidPortBlockEntity> outs = List.of(fluidOut(h, ctrl, 0, 1, 0), fluidOut(h, ctrl, 1, 0, 3));
        form(h, be, "基础石化装置");
        petroLogic(be).setTemperatures(20, 700);
        h.succeedWhen(() -> {
            check(h, fluidAmount(outs, MiFluids.ETHYLENE.get()) > 400, "烧燃料油升温后应裂解出乙烯，状态 " + reason(be));
            check(h, oil.tank().amount() < 1000, "应消耗燃料油");
        });
    }

    /** 反应釜装搅拌器 + 冷却盘管：10 bar 以上的乙烯聚合成聚乙烯，催化剂大部分回收。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void reactorPolymerizesEthylene(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "chemical_reactor", ctrl, F, new int[0]);
        ItemPortBlockEntity cat = itemIn(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity eth = fluidIn(h, ctrl, 1, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 1, 1);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 0, 2, 0, 0, 3);
        put(h, at(h, ctrl, F, 0, 0, 1), MiBlocks.AGITATOR.get().defaultBlockState());
        put(h, at(h, ctrl, F, 0, 1, 1), MiBlocks.COOLING_COIL.get().defaultBlockState());
        form(h, be, "反应釜");
        cat.setItem(0, new ItemStack(MiItems.POLYMERIZATION_CATALYST.get(), 1));
        eth.tank().fill(new TemperedFluid(MiFluids.ETHYLENE.get(), 1000, Temperature.ofCelsius(40), Units.bar(12),
                TemperedFluid.DEFAULT_PURITY), false);
        h.succeedWhen(() -> check(h, out.count(s -> s.is(MiItems.POLYETHYLENE.get())) == 8,
                "应得 8 聚乙烯粒，状态 " + reason(be)));
    }

    /** 30 bar 乙烯超过反应釜安全阀 20 bar 的整定值：安全阀泄放，不投料。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void reactorReliefValveVentsOverpressure(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "chemical_reactor", ctrl, F, new int[0]);
        ItemPortBlockEntity cat = itemIn(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity eth = fluidIn(h, ctrl, 1, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 1, 1);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 0, 2, 0, 0, 3);
        put(h, at(h, ctrl, F, 0, 0, 1), MiBlocks.AGITATOR.get().defaultBlockState());
        put(h, at(h, ctrl, F, 0, 1, 1), MiBlocks.COOLING_COIL.get().defaultBlockState());
        form(h, be, "反应釜");
        cat.setItem(0, new ItemStack(MiItems.POLYMERIZATION_CATALYST.get(), 1));
        eth.tank().fill(new TemperedFluid(MiFluids.ETHYLENE.get(), 1000, Temperature.ofCelsius(40), Units.bar(30),
                TemperedFluid.DEFAULT_PURITY), false);
        h.runAfterDelay(100, () -> {
            check(h, be.machine().reason().equals(ProcessMachineLogic.PRESSURE_RELIEF), "应报安全阀泄放，实际 " + reason(be));
            check(h, eth.tank().amount() < 1000, "超压乙烯应被泄放");
            check(h, out.isEmpty() && cat.count(s -> s.is(MiItems.POLYMERIZATION_CATALYST.get())) == 1, "超压时不应投料");
            h.succeed();
        });
    }

    // ---------------- T0 ----------------

    /** 手摇破碎台：每个生铁矿摇 8 下，弹出 1–2 个破碎铁矿。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void handCrusherCranks(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, io.github.muxue1230.mi.machines.MiTransport.HAND_CRUSHER.get().defaultBlockState());
        var c = (io.github.muxue1230.mi.machines.transport.HandCrusherBlock.CrusherBlockEntity) h.getLevel().getBlockEntity(pos);
        c.insert(new ItemStack(Items.RAW_IRON, 2));
        int done = 0;
        for (int i = 0; i < 16; i++) if (c.crank(h.getLevel(), null)) done++;
        check(h, done == 2 && c.input().isEmpty(), "摇 16 下应破碎 2 个，实际 " + done);
        int crushed = 0;
        for (var e : h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(2))) {
            if (e.getItem().is(MiItems.CRUSHED_IRON_ORE.get())) crushed += e.getItem().getCount();
        }
        check(h, crushed >= 2 && crushed <= 4, "应弹出 2–4 个破碎铁矿，实际 " + crushed);
        h.succeed();
    }

    /** 砖砌熔炉 1100 °C 以上：破碎铁矿 1 : 1 炼成铁锭。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void brickFurnaceSmeltsCrushedOre(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "brick_furnace", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -1, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, 1, 0, 0);
        form(h, be, "砖砌熔炉");
        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(1150));
        in.setItem(0, new ItemStack(MiItems.CRUSHED_IRON_ORE.get(), 2));
        in.setItem(1, new ItemStack(Items.COAL, 8));
        h.succeedWhen(() -> check(h, out.count(s -> s.is(Items.IRON_INGOT)) == 2, "2 份破碎铁矿应炼成 2 个铁锭，状态 " + reason(be)));
    }

    /** 进出料口不是必需的：没有端口的砖砌熔炉也能成型，物料放在控制器的自带存储里（只能手动放取，控制器不对外暴露物品能力）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void facilityWorksWithoutPorts(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "brick_furnace", ctrl, F, new int[0]);
        form(h, be, "砖砌熔炉");
        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(1150));
        check(h, h.getLevel().getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, h.absolutePos(ctrl), null) == null,
                "控制器不应对外暴露物品能力");
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
        check(h, fs != null && fs.itemIn() != null, "砖砌熔炉应有自带存储");
        fs.itemIn().setItem(0, new ItemStack(MiItems.CRUSHED_IRON_ORE.get(), 2));
        fs.itemIn().setItem(1, new ItemStack(Items.COAL, 8));
        h.succeedWhen(() -> check(h, fs.itemOut().count(s -> s.is(Items.IRON_INGOT)) == 2, "自带存储里应炼出 2 个铁锭，状态 " + reason(be)));
    }

    // ---------------- 材料与冶金 ----------------

    /** 砖砌熔炉：3 破碎铜矿 + 1 破碎锡矿直接熔成 4 青铜锭（T0 青铜）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void brickFurnaceMakesBronze(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "brick_furnace", ctrl, F, new int[0]);
        form(h, be, "砖砌熔炉");
        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(1150));
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
        fs.itemIn().setItem(0, new ItemStack(MiItems.CRUSHED_COPPER_ORE.get(), 3));
        fs.itemIn().setItem(1, new ItemStack(MiItems.CRUSHED_TIN_ORE.get(), 1));
        fs.itemIn().setItem(2, new ItemStack(Items.COAL, 8));
        h.succeedWhen(() -> check(h, fs.itemOut().count(s -> s.is(io.github.muxue1230.mi.process.OutputUnification.targetOf(part("bronze", "ingot")))) == 4,
                "应熔出 4 青铜锭，状态 " + reason(be)));
    }

    /** 热处理炉：刀具淬火回火后带 mi:heat_treatment，换上后寿命 ×1.5。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void heatTreatmentExtendsToolLife(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "heat_treatment_furnace", ctrl, F, new int[0]);
        FluidPortBlockEntity water = fluidIn(h, ctrl, -1, 0, 0);
        fluidOut(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 1, 1, 0, 2, 1);
        form(h, be, "热处理炉");
        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(870));
        water.tank().fill(new TemperedFluid(Fluids.WATER, 1000, Temperature.AMBIENT), false);
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
        fs.itemIn().setItem(0, new ItemStack(MiItems.HSS_TOOL.get(), 1));
        h.succeedWhen(() -> {
            ItemStack[] tool = {ItemStack.EMPTY};
            fs.itemOut().count(s -> { if (s.is(MiItems.HSS_TOOL.get())) tool[0] = s; return true; });
            check(h, !tool[0].isEmpty(), "应出热处理过的刀具，状态 " + reason(be));
            check(h, MiDataComponents.lifeFactor(tool[0]) == 1.5, "热处理过的刀具寿命应 ×1.5");
            var state = new io.github.muxue1230.mi.core.machine.WearState("tool", 100);
            state.repair(MiDataComponents.lifeFactor(tool[0]));
            state.applyNormal(30);
            check(h, state.damage() == 20, "寿命 ×1.5 时 30 件只应磨 20，实际 " + state.damage());
        });
    }

    /** 拉拔机：钢棒拉成 2 根钢线，拉拔模磨损。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void drawingBenchDrawsWire(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "drawing_bench", ctrl, F, new int[0]);
        put(h, at(h, ctrl, F, 2, 0, 0), MiPower.SHAFT_PORT.get().defaultBlockState());
        form(h, be, "拉拔机");
        put(h, at(h, ctrl, F, 3, 0, 0), MiPower.CREATIVE_MOTOR.get().defaultBlockState());
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
        fs.itemIn().setItem(0, new ItemStack(part("steel", "rod"), 2));
        h.succeedWhen(() -> {
            int wires = fs.itemOut().count(s -> s.is(part("steel", "wire")));
            check(h, wires == 4, "2 根钢棒应拉成 4 根钢线，实际 " + wires + "，状态 " + reason(be));
            var die = ((ProcessMachineLogic) be.logic()).wear("die");
            check(h, die != null && die.damage() == 2, "拉拔模应磨损 2");
        });
    }

    // ---------------- 世界生成 ----------------

    /** 五种矿床的放置特征和群系修改器都已加载；矿石掉落矿物。 */
    @GameTest(template = TEMPLATE)
    public static void depositsAreRegistered(GameTestHelper h) {
        var access = h.getLevel().registryAccess();
        var placed = access.registryOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE);
        var modifiers = access.registryOrThrow(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.BIOME_MODIFIERS);
        for (String d : List.of("sphalerite_deposit", "bauxite_deposit", "fluorite_deposit", "rock_salt_deposit", "limestone_deposit",
                "cassiterite_deposit", "magnetite_deposit", "hematite_deposit", "chalcopyrite_deposit", "bituminous_coal_deposit", "cryolite_deposit")) {
            check(h, placed.containsKey(MiConstants.id(d)), "缺少放置特征 " + d);
            check(h, modifiers.containsKey(MiConstants.id(d)), "缺少群系修改器 " + d);
        }
        // 品位影响掉落：富矿每块平均 1.5 份，贫矿 0.7 份
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        var grade = io.github.muxue1230.mi.machines.world.GradedOreBlock.GRADE;
        int[] total = new int[4];
        for (int g = 1; g <= 3; g++) {
            h.getLevel().setBlockAndUpdate(pos, MiBlocks.SPHALERITE_ORE.get().defaultBlockState().setValue(grade, g));
            for (int i = 0; i < 200; i++) {
                for (ItemStack s : net.minecraft.world.level.block.Block.getDrops(h.getLevel().getBlockState(pos), h.getLevel(), pos,
                        null, null, new ItemStack(Items.IRON_PICKAXE))) {
                    if (s.is(MiItems.SPHALERITE.get())) total[g] += s.getCount();
                }
            }
        }
        check(h, total[2] == 200, "中品位每块应掉 1 份，200 块实际 " + total[2]);
        check(h, total[1] > 100 && total[1] < 180, "贫矿 200 块应掉约 140 份，实际 " + total[1]);
        check(h, total[3] > 260 && total[3] < 340, "富矿 200 块应掉约 300 份，实际 " + total[3]);
        // 矿床按种子确定、横跨多个区块；生成特征把落在区块里的部分写进去
        var t = io.github.muxue1230.mi.machines.world.OreDeposits.SPHALERITE;
        io.github.muxue1230.mi.machines.world.OreDeposits.Deposit d = null;
        for (int rx = 0; d == null && rx < 50; rx++) d = io.github.muxue1230.mi.machines.world.OreDeposits.inRegion(12345L, t, rx, 0);
        check(h, d != null, "应能找到闪锌矿床");
        check(h, d.radius() >= 10 && d.estimatedBlocks() > 1000, "矿床应是大矿体，实际半径 " + d.radius() + "，约 " + d.estimatedBlocks() + " 块");
        check(h, d.fill(d.center().getX(), d.center().getY(), d.center().getZ()) > 0, "中心应在矿体内");
        check(h, d.fill(d.center().getX() + (int) d.radius() + 1, d.center().getY(), d.center().getZ()) == 0, "半径外不应有矿");
        h.succeed();
    }

    /**
     * 难度曲线规格 4.6：矿体落进深板岩的部分换深板岩变体、品位上浮一档（封顶富矿），掉落同本体；
     * 下界硫矿床只替换下界岩、末地铂族矿床只替换末地石；挖掘等级按莫氏硬度分石镐 / 铁镐 / 钻石镐。
     */
    @GameTest(template = TEMPLATE)
    public static void deepslateNetherAndEndOres(GameTestHelper h) {
        var grade = io.github.muxue1230.mi.machines.world.GradedOreBlock.GRADE;
        var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        var deep = net.minecraft.world.level.block.Blocks.DEEPSLATE.defaultBlockState();
        var rack = net.minecraft.world.level.block.Blocks.NETHERRACK.defaultBlockState();
        var endStone = net.minecraft.world.level.block.Blocks.END_STONE.defaultBlockState();
        var mag = io.github.muxue1230.mi.machines.world.OreDeposits.MAGNETITE;
        var s2 = mag.oreFor(stone, 2);
        check(h, s2 != null && s2.is(MiBlocks.MAGNETITE_ORE.get()) && s2.getValue(grade) == 2, "石头里应是磁铁矿本体、品位不变");
        var d2 = mag.oreFor(deep, 2);
        check(h, d2 != null && d2.is(MiBlocks.DEEPSLATE_MAGNETITE_ORE.get()) && d2.getValue(grade) == 3, "深板岩里应是深层磁铁矿、品位上浮一档");
        var d3 = mag.oreFor(deep, 3);
        check(h, d3 != null && d3.getValue(grade) == 3, "富矿上浮后仍是富矿");
        check(h, mag.oreFor(rack, 2) == null, "主世界矿床不应替换下界岩");
        var sulfur = io.github.muxue1230.mi.machines.world.OreDeposits.NATIVE_SULFUR;
        check(h, sulfur.oreFor(stone, 2) == null && sulfur.oreFor(rack, 2) != null
                && sulfur.oreFor(rack, 2).is(MiBlocks.NATIVE_SULFUR_ORE.get()), "下界硫矿床只替换下界岩");
        var pt = io.github.muxue1230.mi.machines.world.OreDeposits.SPERRYLITE;
        check(h, pt.oreFor(stone, 2) == null && pt.oreFor(endStone, 2) != null
                && pt.oreFor(endStone, 2).is(MiBlocks.SPERRYLITE_ORE.get()), "末地铂族矿床只替换末地石");
        check(h, io.github.muxue1230.mi.machines.world.OreDeposits.LIMESTONE.oreFor(deep, 2) != null
                && io.github.muxue1230.mi.machines.world.OreDeposits.LIMESTONE.oreFor(deep, 2).is(MiBlocks.LIMESTONE.get()), "石灰岩没有深板岩变体");

        // 深层变体掉落同本体（中品位 1 份），精准采集掉自己
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        h.getLevel().setBlockAndUpdate(pos, MiBlocks.DEEPSLATE_CHALCOPYRITE_ORE.get().defaultBlockState().setValue(grade, 2));
        var drops = net.minecraft.world.level.block.Block.getDrops(h.getLevel().getBlockState(pos), h.getLevel(), pos, null, null,
                new ItemStack(Items.IRON_PICKAXE));
        check(h, drops.size() == 1 && drops.getFirst().is(MiItems.CHALCOPYRITE.get()) && drops.getFirst().getCount() == 1,
                "深层黄铜矿中品位应掉 1 个黄铜矿，实际 " + drops);
        h.getLevel().setBlockAndUpdate(pos, MiBlocks.NATIVE_SULFUR_ORE.get().defaultBlockState().setValue(grade, 2));
        drops = net.minecraft.world.level.block.Block.getDrops(h.getLevel().getBlockState(pos), h.getLevel(), pos, null, null,
                new ItemStack(Items.STONE_PICKAXE));
        check(h, drops.size() == 1 && drops.getFirst().is(MiItems.NATIVE_SULFUR.get()), "下界硫矿石应掉自然硫，实际 " + drops);
        h.getLevel().setBlockAndUpdate(pos, MiBlocks.SPERRYLITE_ORE.get().defaultBlockState().setValue(grade, 2));
        drops = net.minecraft.world.level.block.Block.getDrops(h.getLevel().getBlockState(pos), h.getLevel(), pos, null, null,
                new ItemStack(Items.DIAMOND_PICKAXE));
        check(h, drops.size() == 1 && drops.getFirst().is(MiItems.SPERRYLITE.get()), "砷铂矿石应掉砷铂矿，实际 " + drops);

        // 挖掘等级（AllTheOres 会把 #c:ores/sulfur 全局写入 minecraft:needs_iron_tool）
        java.util.function.BiFunction<net.minecraft.world.item.Item, net.minecraft.world.level.block.Block, Boolean> can =
                (tool, b) -> new ItemStack(tool).isCorrectToolForDrops(b.defaultBlockState());
        check(h, can.apply(Items.STONE_PICKAXE, MiBlocks.SPHALERITE_ORE.get()), "闪锌矿石镐可挖");
        if (io.github.muxue1230.mi.neoforge.compat.MiCompat.loaded("alltheores")) {
            check(h, can.apply(Items.IRON_PICKAXE, MiBlocks.NATIVE_SULFUR_ORE.get()), "装 AllTheOres 时下界硫矿铁镐可挖");
        } else {
            check(h, can.apply(Items.STONE_PICKAXE, MiBlocks.NATIVE_SULFUR_ORE.get()), "下界硫矿石镐可挖");
        }
        check(h, !can.apply(Items.STONE_PICKAXE, MiBlocks.MAGNETITE_ORE.get()) && can.apply(Items.IRON_PICKAXE, MiBlocks.MAGNETITE_ORE.get()),
                "磁铁矿要铁镐");
        check(h, !can.apply(Items.STONE_PICKAXE, MiBlocks.DEEPSLATE_SPHALERITE_ORE.get())
                && can.apply(Items.IRON_PICKAXE, MiBlocks.DEEPSLATE_SPHALERITE_ORE.get()), "深层变体要铁镐");
        for (var b : List.of(MiBlocks.CHROMITE_ORE.get(), MiBlocks.DEEPSLATE_CHROMITE_ORE.get(), MiBlocks.PENTLANDITE_ORE.get(),
                MiBlocks.DEEPSLATE_PENTLANDITE_ORE.get(), MiBlocks.SPERRYLITE_ORE.get())) {
            check(h, !can.apply(Items.IRON_PICKAXE, b) && can.apply(Items.DIAMOND_PICKAXE, b), b.getName().getString() + " 要钻石镐");
        }
        // 下界、末地矿床的放置特征和群系修改器
        var access = h.getLevel().registryAccess();
        var placed = access.registryOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE);
        var modifiers = access.registryOrThrow(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.BIOME_MODIFIERS);
        for (String d : List.of("native_sulfur_deposit", "sperrylite_deposit", "chromite_deposit", "pentlandite_deposit")) {
            check(h, placed.containsKey(MiConstants.id(d)) && modifiers.containsKey(MiConstants.id(d)), "缺少矿床 " + d);
        }
        // 勘探器只报所在维度的矿床
        var n = io.github.muxue1230.mi.machines.world.OreDeposits.nearest(12345L, 0, 0, 2000,
                io.github.muxue1230.mi.machines.world.OreDeposits.Host.NETHER);
        check(h, n != null && n.type() == sulfur, "下界里最近的矿床应是硫矿床");
        var o = io.github.muxue1230.mi.machines.world.OreDeposits.nearest(12345L, 0, 0, 2000);
        check(h, o != null && o.type().host() == io.github.muxue1230.mi.machines.world.OreDeposits.Host.OVERWORLD, "主世界勘探不应报下界、末地矿床");
        h.succeed();
    }

    /** 下界自然硫在铜锌冶炼厂冶炼炉里直接烧成二氧化硫（不要煤），1 份 → 1000 mB。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void nativeSulfurBurnsToSulfurDioxide(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "copper_zinc_plant", ctrl, F, new int[]{1});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        fluidIn(h, ctrl, -1, 0, 0);
        itemOut(h, ctrl, 0, 0, 4);
        FluidPortBlockEntity gas = fluidOut(h, ctrl, 1, 0, 4);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 2, 0, -1, 3, 0);
        form(h, be, "铜锌冶炼厂");
        in.setItem(0, new ItemStack(MiItems.NATIVE_SULFUR.get(), 1));
        h.succeedWhen(() -> check(h, gas.tank().fluid() == MiFluids.SULFUR_DIOXIDE.get() && gas.tank().amount() == 1000,
                "1 份自然硫应烧出 1000 mB 二氧化硫，实际 " + gas.tank().amount() + "，状态 " + reason(be)));
    }

    /** 难度曲线规格 4.3：砖砌熔炉把 2 矿渣粉 + 1 石灰石烧成 4 水泥。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void brickFurnaceBurnsSlagCement(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "brick_furnace", ctrl, F, new int[0]);
        form(h, be, "砖砌熔炉");
        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(1150));
        var fs = io.github.muxue1230.mi.machines.logic.FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
        fs.itemIn().setItem(0, new ItemStack(MiItems.SLAG_POWDER.get(), 2));
        fs.itemIn().setItem(1, new ItemStack(MiBlocks.LIMESTONE.get(), 1));
        fs.itemIn().setItem(2, new ItemStack(Items.COAL, 8));
        h.succeedWhen(() -> check(h, fs.itemOut().count(s -> s.is(MiItems.CEMENT.get())) == 4, "应烧出 4 水泥，状态 " + reason(be)));
    }

    /** 难度曲线规格 4.3：水泥做混凝土粉不要染料；钢棒做铁轨、钢板做桶都比铁省；镀锌钢板做外壳出 6 块；铅酸电池出 1 个模块。 */
    @GameTest(template = TEMPLATE)
    public static void byproductsCraftVanillaGoods(GameTestHelper h) {
        var level = h.getLevel();
        java.util.function.Function<List<ItemStack>, ItemStack> craft = grid -> {
            int w = grid.size() == 9 ? 3 : grid.size() == 6 ? 3 : 2;
            var input = net.minecraft.world.item.crafting.CraftingInput.of(w, grid.size() / w, grid);
            return level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level)
                    .map(r -> r.value().assemble(input, level.registryAccess())).orElse(ItemStack.EMPTY);
        };
        ItemStack sand = new ItemStack(Items.SAND), gravel = new ItemStack(Items.GRAVEL);
        ItemStack concrete = craft.apply(List.of(new ItemStack(MiItems.CEMENT.get()), sand, sand, sand, sand, gravel, gravel, gravel, gravel));
        check(h, concrete.is(Items.LIGHT_GRAY_CONCRETE_POWDER) && concrete.getCount() == 8, "水泥 + 4 沙 + 4 沙砾应得 8 浅灰色混凝土粉，实际 " + concrete);
        ItemStack r = new ItemStack(part("steel", "rod")), e = ItemStack.EMPTY;
        ItemStack rail = craft.apply(List.of(r, e, r, r, new ItemStack(Items.STICK), r, r, e, r));
        check(h, rail.is(Items.RAIL) && rail.getCount() == 24, "6 钢棒 + 木棍应得 24 铁轨，实际 " + rail);
        ItemStack p = new ItemStack(part("steel", "plate"));
        ItemStack bucket = craft.apply(List.of(p, e, p, e, p, e));
        check(h, bucket.is(Items.BUCKET) && bucket.getCount() == 2, "3 钢板应得 2 桶，实际 " + bucket);
        ItemStack g = new ItemStack(MiItems.GALVANIZED_STEEL_PLATE.get()), st = new ItemStack(Items.SMOOTH_STONE);
        ItemStack casing = craft.apply(List.of(g, st, g, st, e, st, g, st, g));
        check(h, casing.is(MiBlocks.MACHINE_CASING.get().asItem()) && casing.getCount() == 6, "镀锌钢板外壳应出 6 块，实际 " + casing);
        ItemStack l = new ItemStack(MiItems.LEAD_INGOT.get()), cb = new ItemStack(MiItems.CONTROL_BOARD.get());
        ItemStack battery = craft.apply(List.of(l, p, l, p, cb, p, l, p, l));
        check(h, battery.is(MiBlocks.BATTERY_MODULE.get().asItem()) && battery.getCount() == 1, "铅酸电池应出 1 个电池模块，实际 " + battery);
        h.succeed();
    }

    // ---------------- 性能验收 ----------------

    /**
     * 性能验收（主规格：1000 座结构每 tick 增加不超过 5 ms）：1000 座砖砌熔炉全部成型并在炼矿，
     * 比较放置前后服务器的平均 tick 时间。单独一批运行，不和其他测试混在一起。
     */
    @GameTest(template = TEMPLATE, batch = "perf", timeoutTicks = 1200)
    public static void thousandStructuresUnderFiveMs(GameTestHelper h) {
        var server = h.getLevel().getServer();
        long[] baseline = new long[1];
        List<ControllerBlockEntity> all = new java.util.ArrayList<>();
        h.runAfterDelay(110, () -> {
            baseline[0] = server.getAverageTickTimeNanos();
            BlockPos origin = new BlockPos(64, 4, 0);
            BlockPos a = h.absolutePos(origin);
            for (int cx = (a.getX() >> 4) - 1; cx <= ((a.getX() + 48) >> 4) + 1; cx++) {
                for (int cz = (a.getZ() >> 4) - 1; cz <= ((a.getZ() + 48) >> 4) + 1; cz++) h.getLevel().setChunkForced(cx, cz, true);
            }
            for (int gx = 0; gx < 10; gx++) {
                for (int gy = 0; gy < 10; gy++) {
                    for (int gz = 0; gz < 10; gz++) {
                        BlockPos ctrl = origin.offset(gx * 4 + 1, gy * 4 + 1, gz * 4);
                        ControllerBlockEntity be = build(h, "brick_furnace", ctrl, F, new int[0]);
                        ItemPortBlockEntity in = itemIn(h, ctrl, -1, 0, 0);
                        itemOut(h, ctrl, 1, 0, 0);
                        check(h, be.tryForm(null, true), "第 " + all.size() + " 座应成型：" + be.lastErrors());
                        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(1150));
                        in.setItem(0, new ItemStack(MiItems.CRUSHED_IRON_ORE.get(), 64));
                        in.setItem(1, new ItemStack(Items.COAL, 64));
                        all.add(be);
                    }
                }
            }
        });
        h.runAfterDelay(500, () -> {
            long after = server.getAverageTickTimeNanos();
            long running = all.stream().filter(b -> b.machine().status() == io.github.muxue1230.mi.api.machine.MachineStatus.RUNNING).count();
            double deltaMs = (after - baseline[0]) / 1e6;
            System.out.printf("[MI perf] 1000 structures (%d running): tick %.2f ms -> %.2f ms, +%.2f ms%n",
                    running, baseline[0] / 1e6, after / 1e6, deltaMs);
            check(h, running >= 900, "大部分熔炉应在运行，实际 " + running);
            check(h, deltaMs <= 5.0, String.format("1000 座结构每 tick 增加 %.2f ms，超过 5 ms", deltaMs));
            BlockPos a = h.absolutePos(new BlockPos(64, 4, 0));
            for (int cx = (a.getX() >> 4) - 1; cx <= ((a.getX() + 48) >> 4) + 1; cx++) {
                for (int cz = (a.getZ() >> 4) - 1; cz <= ((a.getZ() + 48) >> 4) + 1; cz++) h.getLevel().setChunkForced(cx, cz, false);
            }
            h.succeed();
        });
    }
}
