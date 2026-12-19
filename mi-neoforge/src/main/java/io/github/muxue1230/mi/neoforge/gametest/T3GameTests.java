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
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.itemIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.itemOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.molten;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.part;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.power;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.reason;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 阶段 4a（T3 补全）的游戏内测试：直接还原、不锈钢、镍电积、合成橡胶、伴生天然气、高压变电站。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class T3GameTests {
    private T3GameTests() {}

    /** 直接还原竖炉：4 铁精矿 + 500 mB 天然气 → 3 海绵铁，尾气从顶部出料口排出。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void directReductionMakesSpongeIron(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        ControllerBlockEntity be = build(h, "direct_reduction_furnace", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity gas = fluidIn(h, ctrl, 1, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, 0, 0, 2);
        FluidPortBlockEntity flue = fluidOut(h, ctrl, 0, 4, 1);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 3, 0, 0, 3, -1);
        form(h, be, "直接还原竖炉");
        in.setItem(0, new ItemStack(MiItems.IRON_CONCENTRATE.get(), 4));
        gas.tank().fill(new TemperedFluid(MiFluids.NATURAL_GAS.get(), 500, Temperature.ofCelsius(25)), false);
        h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(MiItems.SPONGE_IRON.get())) == 3, "应得 3 海绵铁，状态 " + reason(be));
            check(h, flue.tank().fluid() == MiFluids.FLUE_GAS.get() && flue.tank().amount() == 250, "应排出 250 mB 尾气");
        });
    }

    /** 电弧炉炼 18-8 不锈钢：6 钢锭 + 2 铬铁 + 1 镍锭 → 1296 mB 不锈钢水。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void arcFurnaceMeltsStainlessSteel(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        ControllerBlockEntity be = build(h, "electric_arc_furnace", ctrl, F, new int[0]);
        ItemPortBlockEntity in = place(h, at(h, ctrl, F, -2, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        place(h, at(h, ctrl, F, -1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        FluidPortBlockEntity out = place(h, at(h, ctrl, F, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        place(h, at(h, ctrl, F, 2, 0, 0), MiPower.MV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        form(h, be, "电弧炉");
        put(h, at(h, ctrl, F, 2, 0, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        in.setItem(0, new ItemStack(part("steel", "ingot"), 6));
        in.setItem(1, new ItemStack(MiItems.FERROCHROME.get(), 2));
        in.setItem(2, new ItemStack(part("nickel", "ingot"), 1));
        h.succeedWhen(() -> check(h, out.tank().fluid() == molten("stainless_steel") && out.tank().amount() == 1296,
                "应得 1296 mB 不锈钢水，实际 " + out.tank().amount() + "，状态 " + reason(be)));
    }

    /** 镍精矿在电解车间电积成高纯镍锭。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void electrolysisWinsNickel(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "electrolysis_plant", ctrl, F, new int[]{1});
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity acid = fluidIn(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 1, 0, -1, 1, -1);
        form(h, be, "电解车间");
        in.setItem(0, new ItemStack(MiItems.NICKEL_CONCENTRATE.get(), 2));
        acid.tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 100, Temperature.ofCelsius(25)), false);
        h.succeedWhen(() -> check(h, out.count(s -> s.is(io.github.muxue1230.mi.process.OutputUnification.targetOf(part("nickel", "ingot")))
                        && s.get(MiDataComponents.PURITY.get()) == PurityGrade.HIGH) == 1,
                "应电积出 1 个高纯镍锭，状态 " + reason(be)));
    }

    /** 反应釜（搅拌 + 冷却）：500 mB 丁二烯聚合成 6 块合成橡胶。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void reactorPolymerizesRubber(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "chemical_reactor", ctrl, F, new int[0]);
        ItemPortBlockEntity cat = itemIn(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity bd = fluidIn(h, ctrl, 1, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 1, 1);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 0, 2, 0, 0, 3);
        put(h, at(h, ctrl, F, 0, 0, 1), MiBlocks.AGITATOR.get().defaultBlockState());
        put(h, at(h, ctrl, F, 0, 1, 1), MiBlocks.COOLING_COIL.get().defaultBlockState());
        form(h, be, "反应釜");
        cat.setItem(0, new ItemStack(MiItems.POLYMERIZATION_CATALYST.get(), 1));
        bd.tank().fill(new TemperedFluid(MiFluids.BUTADIENE.get(), 500, Temperature.ofCelsius(40), Units.bar(12),
                TemperedFluid.DEFAULT_PURITY), false);
        h.succeedWhen(() -> check(h, out.count(s -> s.is(MiItems.SYNTHETIC_RUBBER.get())) == 6,
                "应得 6 块合成橡胶，状态 " + reason(be)));
    }

    /** 抽油机多接一个流体出料口：原油之外收到约 40% 的伴生天然气。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void oilPumpCollectsAssociatedGas(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        var level = h.getLevel();
        var chunk = new net.minecraft.world.level.ChunkPos(h.absolutePos(ctrl));
        io.github.muxue1230.mi.machines.world.OilReservoirs.place(level, chunk, 1_000_000);
        io.github.muxue1230.mi.machines.world.OilReservoirs.setExtracted(level, chunk, 0);
        ControllerBlockEntity be = build(h, "oil_pump", ctrl, F, new int[0]);
        FluidPortBlockEntity a = fluidOut(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity b = fluidOut(h, ctrl, 0, 0, 2);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 1, 0, 0, 1, 0, -1);
        form(h, be, "抽油机");
        h.runAfterDelay(120, () -> {
            long crude = 0, gas = 0;
            for (FluidPortBlockEntity p : new FluidPortBlockEntity[]{a, b}) {
                if (p.tank().isEmpty()) continue;
                if (p.tank().fluid() == MiFluids.CRUDE_OIL.get()) crude += p.tank().amount();
                if (p.tank().fluid() == MiFluids.NATURAL_GAS.get()) gas += p.tank().amount();
            }
            check(h, crude > 0 && gas > 0, "两个出料口应分别收到原油和天然气，原油 " + crude + "，天然气 " + gas + "，状态 " + reason(be));
            check(h, Math.abs(gas - crude * 0.4) <= 5, "天然气应约为原油的 40%，原油 " + crude + "，天然气 " + gas);
            h.succeed();
        });
    }

    /** 高压变电站：HV 进线降压送到 MV 出线。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void hvSubstationStepsDownToMv(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        ControllerBlockEntity be = build(h, "hv_substation", ctrl, F, new int[0]);
        place(h, at(h, ctrl, F, -1, 0, 0), MiPower.HV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        EnergyPortBlockEntity out = place(h, at(h, ctrl, F, 1, 0, 0), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        form(h, be, "高压变电站");
        put(h, at(h, ctrl, F, -1, 0, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        h.succeedWhen(() -> check(h, out.buffer().stored() > 100_000,
                "MV 出线口应收到降压后的电，实际 " + out.buffer().stored() + "，状态 " + reason(be)));
    }
}
