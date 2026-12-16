package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.neoforge.compat.MiCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;

/** 通用机械兼容（需要 -Pwith_mekanism 运行；没装时直接通过）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MekanismGameTests {
    private MekanismGameTests() {}

    /** 对照表里每种化学品都对得上现代工业的流体；流体口里的氢气对 Mekanism 显示为 mekanism:hydrogen。 */
    @GameTest(template = TEMPLATE)
    public static void fluidPortExposesChemicals(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "mekanism", "MekanismGameTests.fluidPortExposesChemicals")) return;
        Probe.run(h);
    }

    /** 并网变流器送出模式往相邻的 Mekanism 通用线缆推 FE（代码放置的能量立方各面默认关闭，所以用线缆测）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void converterPushesIntoMekanism(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "mekanism", "MekanismGameTests.converterPushesIntoMekanism")) return;
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, pos, io.github.muxue1230.mi.machines.MiPower.GRID_TIE_CONVERTER.get().defaultBlockState());
        var c = (io.github.muxue1230.mi.machines.power.GridTieConverterBlock.ConverterBlockEntity) h.getLevel().getBlockEntity(pos);
        c.guiButton(null, 2);
        ProcessGameTests.put(h, pos.west(), io.github.muxue1230.mi.machines.MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        ProcessGameTests.put(h, pos.east(), BuiltInRegistries.BLOCK.get(ResourceLocation.parse("mekanism:basic_universal_cable")).defaultBlockState());
        h.runAfterDelay(40, () -> {
            var cube = h.getLevel().getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK, pos.east(), net.minecraft.core.Direction.WEST);
            check(h, cube != null, "通用线缆应有 FE 能力");
            check(h, cube.getEnergyStored() > 0, "通用线缆应收到 FE，实际 " + cube.getEnergyStored() + "，canReceive=" + cube.canReceive());
            h.succeed();
        });
    }

    /** 阶段 1 / D7 验收：非默认状态（高温、高压、非默认纯度）流体对 Mekanism 化学品接口不可见、不可抽取且拒绝混灌；默认状态正常放行。 */
    @GameTest(template = TEMPLATE)
    public static void nonDefaultFluidHiddenFromMekanism(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "mekanism", "MekanismGameTests.nonDefaultFluidHiddenFromMekanism")) return;
        Probe.runFluidStateRule(h);
    }

    static final class Probe {
        static void run(GameTestHelper h) {
            for (var e : io.github.muxue1230.mi.neoforge.compat.mekanism.MekanismCompat.CHEMICALS.entrySet()) {
                var chem = mekanism.api.MekanismAPI.CHEMICAL_REGISTRY.get(ResourceLocation.parse(e.getKey()));
                check(h, chem != mekanism.api.MekanismAPI.EMPTY_CHEMICAL, "Mekanism 没有化学品 " + e.getKey());
                var fluid = io.github.muxue1230.mi.neoforge.compat.mekanism.MekanismCompat.fluidFor(chem);
                check(h, fluid != null && BuiltInRegistries.FLUID.getKey(fluid).toString().equals(e.getValue()), e.getKey() + " 应对应 " + e.getValue());
                check(h, io.github.muxue1230.mi.neoforge.compat.mekanism.MekanismCompat.chemicalFor(fluid) == chem, e.getValue() + " 应对回 " + e.getKey());
            }
            BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
            FluidPortBlockEntity port = place(h, pos, MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
            var hydrogen = BuiltInRegistries.FLUID.get(ResourceLocation.parse("mi:hydrogen"));
            port.tank().fill(new TemperedFluid(hydrogen, 500, Temperature.AMBIENT), false);
            var cap = h.getLevel().getCapability(mekanism.common.capabilities.Capabilities.CHEMICAL.block(), pos, null);
            check(h, cap != null, "流体口应提供化学品能力");
            var stack = cap.getChemicalInTank(0);
            check(h, !stack.isEmpty() && stack.getAmount() == 500
                    && mekanism.api.MekanismAPI.CHEMICAL_REGISTRY.getKey(stack.getChemical()).toString().equals("mekanism:hydrogen"),
                    "应看到 500 mB 氢气，实际 " + stack);
            h.succeed();
        }

        static void runFluidStateRule(GameTestHelper h) {
            BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
            FluidPortBlockEntity port = place(h, pos, MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
            var hydrogen = BuiltInRegistries.FLUID.get(ResourceLocation.parse("mi:hydrogen"));
            var mekHydrogen = mekanism.api.MekanismAPI.CHEMICAL_REGISTRY.get(ResourceLocation.parse("mekanism:hydrogen"));
            var cap = h.getLevel().getCapability(mekanism.common.capabilities.Capabilities.CHEMICAL.block(), pos, null);
            check(h, cap != null, "流体口应提供化学品能力");

            // 1. 高温流体（600 K > 常温 293 K + 10 K 容差）对 Mekanism 不可见
            port.tank().drain(hydrogen, Long.MAX_VALUE, false);
            port.tank().fill(new TemperedFluid(hydrogen, 500, Temperature.ofKelvin(600)), false);
            check(h, cap.getChemicalInTank(0).isEmpty(), "高温氢气应对 Mekanism 不可见");
            check(h, cap.extractChemical(0, 100, mekanism.api.Action.SIMULATE).isEmpty(), "不应允许抽出高温氢气");
            check(h, !cap.isValid(0, new mekanism.api.chemical.ChemicalStack(mekHydrogen, 100)), "高温槽应拒绝混灌常温化学品");

            // 2. 高压流体（5 bar > 1 atm）对 Mekanism 不可见
            port.tank().drain(hydrogen, Long.MAX_VALUE, false);
            port.tank().fill(new TemperedFluid(hydrogen, 500, Temperature.AMBIENT, io.github.muxue1230.mi.api.unit.Units.bar(5),
                    TemperedFluid.DEFAULT_PURITY), false);
            check(h, cap.getChemicalInTank(0).isEmpty(), "高压氢气应对 Mekanism 不可见");
            check(h, cap.extractChemical(0, 100, mekanism.api.Action.SIMULATE).isEmpty(), "不应允许抽出高压氢气");

            // 3. 非默认纯度（高纯）流体对 Mekanism 不可见
            port.tank().drain(hydrogen, Long.MAX_VALUE, false);
            port.tank().fill(new TemperedFluid(hydrogen, 500, Temperature.AMBIENT, io.github.muxue1230.mi.api.unit.Units.ATMOSPHERE_PA,
                    io.github.muxue1230.mi.api.material.PurityGrade.HIGH), false);
            check(h, cap.getChemicalInTank(0).isEmpty(), "高纯氢气应对 Mekanism 不可见");
            check(h, cap.extractChemical(0, 100, mekanism.api.Action.SIMULATE).isEmpty(), "不应允许抽出高纯氢气");

            // 4. 默认状态（常温、常压、工业级）正常放行
            port.tank().drain(hydrogen, Long.MAX_VALUE, false);
            port.tank().fill(new TemperedFluid(hydrogen, 500, Temperature.AMBIENT), false);
            var visible = cap.getChemicalInTank(0);
            check(h, !visible.isEmpty() && visible.getAmount() == 500, "默认状态氢气应对 Mekanism 可见，实际 " + visible);
            h.succeed();
        }
    }
}
