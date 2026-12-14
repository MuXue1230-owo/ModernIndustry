package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.process.ProcessEvaluator;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.itemOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.petro;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.petroLogic;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.power;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.reason;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 流体纯度（主规格 5.2）：流体带纯度走，配方可以限定流体原料的纯度，精馏把三氯氢硅提到电子级。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FluidPurityGameTests {
    private FluidPurityGameTests() {}

    static TemperedFluid tcs(long mb, PurityGrade g) {
        return new TemperedFluid(MiFluids.TRICHLOROSILANE.get(), mb, Temperature.ofCelsius(25), Units.ATMOSPHERE_PA, g);
    }

    /** 5 层塔节的石化装置把 1000 mB 工业级三氯氢硅精馏成 900 mB 电子级。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void towerRectifiesTrichlorosilane(GameTestHelper h) {
        List<FluidPortBlockEntity> outs = new ArrayList<>();
        BlockPos ctrl = new BlockPos(4, 2, 0);
        ControllerBlockEntity be = petro(h, ctrl, 5, 0, 0, outs);
        FluidPortBlockEntity feed = (FluidPortBlockEntity) h.getLevel().getBlockEntity(at(h, ctrl, F, 1, 0, 0));
        feed.tank().fill(tcs(1000, PurityGrade.INDUSTRIAL), false);
        petroLogic(be).setTemperatures(80, 20);
        h.succeedWhen(() -> {
            long n = 0;
            for (FluidPortBlockEntity p : outs) {
                if (p.tank().isEmpty() || p.tank().fluid() != MiFluids.TRICHLOROSILANE.get()) continue;
                check(h, p.tank().content().purity() == PurityGrade.ELECTRONIC,
                        "精馏出的三氯氢硅应为电子级，实际 " + p.tank().content().purity());
                n += p.tank().amount();
            }
            check(h, n == 900, "应精馏出 900 mB，实际 " + n + "，状态 " + reason(be));
            check(h, feed.tank().isEmpty(), "进料应用完");
        });
    }

    /** 反应釜（加热夹套）：工业级三氯氢硅报「纯度不足」，换成电子级后出 2 块电子级多晶硅。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1400)
    public static void polysiliconNeedsRectifiedTrichlorosilane(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, "chemical_reactor", ctrl, F, new int[0]);
        ItemPortBlockEntity out = itemOut(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity si = fluidIn(h, ctrl, 1, 0, 0);
        FluidPortBlockEntity h2 = fluidIn(h, ctrl, 1, 1, 1);
        fluidOut(h, ctrl, -1, 1, 1);
        power(h, ctrl, MiPower.MV_ENERGY_PORT.get(), 0, 0, 2, 0, 0, 3);
        put(h, at(h, ctrl, F, 0, 0, 1), MiBlocks.HEATING_JACKET.get().defaultBlockState());
        form(h, be, "反应釜");
        si.tank().fill(tcs(1000, PurityGrade.INDUSTRIAL), false);
        h2.tank().fill(new TemperedFluid(MiFluids.HYDROGEN.get(), 500, Temperature.ofCelsius(25)), false);
        h.runAfterDelay(60, () -> {
            check(h, be.machine().reason().equals(ProcessEvaluator.PURITY_LOW), "工业级三氯氢硅应报纯度不足，实际 " + reason(be));
            check(h, si.tank().amount() == 1000, "不够纯的料不应被取走");
            si.tank().drain(MiFluids.TRICHLOROSILANE.get(), 1000, false);
            si.tank().fill(tcs(1000, PurityGrade.ELECTRONIC), false);
        });
        h.runAfterDelay(80, () -> h.succeedWhen(() -> check(h,
                out.count(s -> s.is(MiItems.POLYSILICON.get()) && s.get(MiDataComponents.PURITY.get()) == PurityGrade.ELECTRONIC) == 2,
                "应出 2 块电子级多晶硅，状态 " + reason(be))));
    }
}
