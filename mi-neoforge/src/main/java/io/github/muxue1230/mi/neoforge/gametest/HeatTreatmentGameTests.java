package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.logic.FacilityStorage;
import io.github.muxue1230.mi.machines.logic.ProcessMachineLogic;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.power;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.reason;

/** 热处理（主规格 2.6）：淬火回火、淬火未回火、退火分别改变硬度等级和耐磨寿命。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HeatTreatmentGameTests {
    private HeatTreatmentGameTests() {}

    /** 三种状态的硬度等级和寿命倍数；原态不变。 */
    @GameTest(template = TEMPLATE)
    public static void heatTreatmentStatesChangeHardness(GameTestHelper h) {
        check(h, MiDataComponents.lifeFactor(0) == 1.0 && MiDataComponents.hardnessShift(0) == 0, "原态应不变");
        check(h, MiDataComponents.lifeFactor(MiDataComponents.QUENCHED_TEMPERED) == 1.5
                && MiDataComponents.hardnessShift(MiDataComponents.QUENCHED_TEMPERED) == 2, "淬火回火应硬度 +2、寿命 ×1.5");
        check(h, MiDataComponents.lifeFactor(MiDataComponents.QUENCHED) == 1.25
                && MiDataComponents.hardnessShift(MiDataComponents.QUENCHED) == 3, "淬火未回火应硬度 +3、寿命 ×1.25");
        check(h, MiDataComponents.lifeFactor(MiDataComponents.ANNEALED) == 0.8
                && MiDataComponents.hardnessShift(MiDataComponents.ANNEALED) == -1, "退火应硬度 −1、寿命 ×0.8");
        ItemStack tool = new ItemStack(MiItems.HSS_TOOL.get());
        check(h, !MiDataComponents.hardened(tool), "没处理过的刀具不算淬过火");
        tool.set(MiDataComponents.HEAT_TREATMENT.get(), MiDataComponents.QUENCHED);
        check(h, MiDataComponents.hardened(tool), "淬火未回火的刀具算淬过火");
        tool.set(MiDataComponents.HEAT_TREATMENT.get(), MiDataComponents.ANNEALED);
        check(h, !MiDataComponents.hardened(tool), "退火的刀具不算淬过火");
        h.succeed();
    }

    private static FacilityStorage furnace(GameTestHelper h, BlockPos ctrl, FluidPortBlockEntity[] fluid, ControllerBlockEntity[] out) {
        ControllerBlockEntity be = build(h, "heat_treatment_furnace", ctrl, F, new int[0]);
        fluid[0] = fluidIn(h, ctrl, -1, 0, 0);
        fluidOut(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 1, 1, 0, 2, 1);
        form(h, be, "热处理炉");
        out[0] = be;
        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(870));
        return FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
    }

    private static ItemStack firstTool(FacilityStorage fs) {
        ItemStack[] tool = {ItemStack.EMPTY};
        fs.itemOut().count(s -> {
            if (s.is(MiItems.HSS_TOOL.get())) tool[0] = s;
            return true;
        });
        return tool[0];
    }

    /** 只给盐水：刀具急冷不回火，硬度 +3、寿命 ×1.25。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void brineQuenchHardensWithoutTempering(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        FluidPortBlockEntity[] fluid = new FluidPortBlockEntity[1];
        ControllerBlockEntity[] be = new ControllerBlockEntity[1];
        FacilityStorage fs = furnace(h, ctrl, fluid, be);
        fluid[0].tank().fill(new TemperedFluid(MiFluids.BRINE.get(), 1000, Temperature.AMBIENT), false);
        fs.itemIn().setItem(0, new ItemStack(MiItems.HSS_TOOL.get(), 1));
        h.succeedWhen(() -> {
            ItemStack tool = firstTool(fs);
            check(h, !tool.isEmpty(), "应出淬过火的刀具，状态 " + reason(be[0]));
            check(h, MiDataComponents.treatment(tool) == MiDataComponents.QUENCHED,
                    "盐水淬火应得到淬火未回火的刀具，实际 " + MiDataComponents.treatment(tool));
            check(h, MiDataComponents.lifeFactor(tool) == 1.25, "淬火未回火的刀具寿命应 ×1.25");
        });
    }

    /** 埋沙退火：淬火回火过的刀具退回软态，硬度 −1、寿命 ×0.8，不再算淬过火。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1600)
    public static void sandAnnealingSoftensTreatedTool(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        FluidPortBlockEntity[] fluid = new FluidPortBlockEntity[1];
        ControllerBlockEntity[] be = new ControllerBlockEntity[1];
        FacilityStorage fs = furnace(h, ctrl, fluid, be);
        ItemStack treated = new ItemStack(MiItems.HSS_TOOL.get(), 1);
        treated.set(MiDataComponents.HEAT_TREATMENT.get(), MiDataComponents.QUENCHED_TEMPERED);
        fs.itemIn().setItem(0, treated);
        fs.itemIn().setItem(1, new ItemStack(Items.SAND, 2));
        h.succeedWhen(() -> {
            ItemStack tool = firstTool(fs);
            check(h, !tool.isEmpty(), "应出退过火的刀具，状态 " + reason(be[0]));
            check(h, MiDataComponents.treatment(tool) == MiDataComponents.ANNEALED,
                    "埋沙退火应得到退火的刀具，实际 " + MiDataComponents.treatment(tool));
            check(h, !MiDataComponents.hardened(tool), "退火后的刀具不应再算淬过火");
            check(h, fs.itemIn().count(s -> s.is(Items.SAND)) == 0, "沙子应用掉");
        });
    }
}
