package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.env.EnvironmentMonitorBlock;
import io.github.muxue1230.mi.machines.env.MiEnvironment;
import io.github.muxue1230.mi.machines.env.Pollution;
import io.github.muxue1230.mi.machines.env.PollutionMath;
import io.github.muxue1230.mi.machines.env.VentBlock;
import io.github.muxue1230.mi.machines.power.WaterPumpBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.itemIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.itemOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.power;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.reason;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/**
 * 环境工程（主规格 8.9）。区块污染是整个区块共享的，几个测试同时跑在一个区块里会互相干扰，
 * 所以写污染的检查都放在一个测试里、单独成批，结束前把用到的区块清零。
 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EnvironmentGameTests {
    private EnvironmentGameTests() {}

    private static void clear(ServerLevel level, List<BlockPos> spots) {
        Pollution p = Pollution.get(level);
        for (BlockPos s : spots) for (int m = 0; m < PollutionMath.MEDIA; m++) p.set(level, s, m, 0);
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 300, batch = "environment")
    public static void pollutionEmissionEffectsAndRemediation(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MultiblockGameTests.keepTicking(h);
        // The first two assertions measure local emissions and the pump's response to
        // the injected dose. A diffusion round in between moves some of it to neighbours.
        int phase = Math.floorMod(level.getGameTime(), PollutionMath.ROUND_TICKS);
        int untilRound = phase == 0 ? 0 : PollutionMath.ROUND_TICKS - phase;
        if (untilRound <= 80) h.runAfterDelay(untilRound + 1, () -> runEmissionChecks(h));
        else runEmissionChecks(h);
    }

    private static void runEmissionChecks(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        Pollution p = Pollution.get(level);
        BlockPos chimneyPos = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos outfallPos = h.absolutePos(new BlockPos(3, 1, 1));
        BlockPos monitorPos = h.absolutePos(new BlockPos(5, 1, 1));
        // 水源四面用石头围住、上面压着水泵，免得水漫到排污口旁边
        BlockPos waterPos = h.absolutePos(new BlockPos(7, 1, 7));
        BlockPos pumpPos = waterPos.above();
        BlockPos genPos = pumpPos.west();
        BlockPos fieldPos = h.absolutePos(new BlockPos(2, 1, 6));
        List<BlockPos> spots = List.of(chimneyPos, outfallPos, monitorPos, pumpPos, fieldPos);
        clear(level, spots);

        // 烟囱：只收气体；1000 mB 电解烟气 = 大气 100 点
        put(h, chimneyPos, MiEnvironment.CHIMNEY.get().defaultBlockState());
        var chimney = (VentBlock.VentBlockEntity) level.getBlockEntity(chimneyPos);
        check(h, chimney.receive(new TemperedFluid(Fluids.WATER, 1000, Temperature.AMBIENT), false) == 0, "烟囱不应收液体");
        check(h, chimney.receive(new TemperedFluid(MiFluids.FLUE_GAS.get(), 1000, Temperature.ofCelsius(150)), false) == 1000,
                "烟囱应收下 1000 mB 烟气");
        // 排污口没贴着水：1000 mB 硫酸（水体 20）渗进土壤
        put(h, outfallPos, MiEnvironment.OUTFALL.get().defaultBlockState());
        var outfall = (VentBlock.VentBlockEntity) level.getBlockEntity(outfallPos);
        check(h, outfall.receive(new TemperedFluid(MiFluids.FLUE_GAS.get(), 1000, Temperature.AMBIENT), false) == 0, "排污口不应收气体");
        long acid = outfall.receive(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 1000,
                Temperature.AMBIENT), false);
        put(h, monitorPos, MiEnvironment.ENVIRONMENT_MONITOR.get().defaultBlockState());

        // 水泵：区块水体中度污染时停抽
        for (var d : net.minecraft.core.Direction.Plane.HORIZONTAL) put(h, waterPos.relative(d), Blocks.STONE.defaultBlockState());
        put(h, waterPos, Blocks.WATER.defaultBlockState());
        p.set(level, pumpPos, PollutionMath.WATER, 5_000);
        put(h, pumpPos, MiPower.WATER_PUMP.get().defaultBlockState());
        put(h, genPos, MiPower.CREATIVE_GENERATOR.get().defaultBlockState());

        h.runAfterDelay(5, () -> {
            int air = p.read(chimneyPos, PollutionMath.AIR);
            check(h, air >= 100, "1000 mB 烟气应给大气加 100 点，实际 " + air);
            int soil = p.read(outfallPos, PollutionMath.SOIL);
            check(h, acid == 1000 && soil >= 20, "没贴水的排污口：硫酸应渗进土壤 20 点，实际收 " + acid + " mB、土壤 " + soil);
            var monitor = (EnvironmentMonitorBlock.MonitorBlockEntity) level.getBlockEntity(monitorPos);
            check(h, (int) monitor.readControl("AIR") == p.read(monitorPos, PollutionMath.AIR), "监测仪的 AIR 应等于所在区块大气污染");
            check(h, (int) monitor.readControl("LEVEL") == p.worstLevel(monitorPos), "监测仪的 LEVEL 应是最重的等级");

            // 拆除洒出：2000 mB 烟气 → 大气 +200
            int beforeSpill = p.read(fieldPos, PollutionMath.AIR);
            MiEnvironment.spilled(level, fieldPos, MiFluids.FLUE_GAS.get(), 2000);
            check(h, p.read(fieldPos, PollutionMath.AIR) == beforeSpill + 200, "洒出 2000 mB 烟气应给大气加 200 点");
            // 安全阀泄放：1500 mB 二氧化硫（大气 200/1000 mB）→ 大气 +300；零头留到下次
            int beforeRelief = p.read(fieldPos, PollutionMath.AIR);
            var relief = new io.github.muxue1230.mi.machines.env.ReliefVent();
            relief.vent(level, fieldPos, MiFluids.SULFUR_DIOXIDE.get(), 1500);
            check(h, p.read(fieldPos, PollutionMath.AIR) == beforeRelief + 300,
                    "安全阀泄放 1500 mB 二氧化硫应给大气加 300 点，实际 +" + (p.read(fieldPos, PollutionMath.AIR) - beforeRelief));
            // 废渣在地上消失：4 赤泥 → 土壤 +32
            int beforeMud = p.read(fieldPos, PollutionMath.SOIL);
            MiPlatform.get().events().fireItemExpire(level, new ItemEntity(level, fieldPos.getX() + 0.5, fieldPos.getY(), fieldPos.getZ() + 0.5,
                    new ItemStack(MiItems.RED_MUD.get(), 4)));
            check(h, p.read(fieldPos, PollutionMath.SOIL) == beforeMud + 32, "4 个赤泥消失应给土壤加 32 点");
            // 植树：大气 -300
            p.set(level, fieldPos, PollutionMath.AIR, 1_000);
            MiPlatform.get().events().fireTreeGrow(level, fieldPos);
            check(h, p.read(fieldPos, PollutionMath.AIR) == 700, "一棵树长成应让大气减 300 点");
            // 作物：土壤重度时多数长不了，干净时都能长
            p.set(level, fieldPos, PollutionMath.SOIL, 20_000);
            p.set(level, fieldPos, PollutionMath.AIR, 0);
            int stalled = 0;
            for (int i = 0; i < 400; i++) if (MiPlatform.get().events().fireCropGrowVeto(level, fieldPos)) stalled++;
            check(h, stalled > 250 && stalled < 380, "重度土壤污染下作物约 80% 不长，实际 " + stalled + "/400");
            p.set(level, fieldPos, PollutionMath.SOIL, 0);
            for (int i = 0; i < 100; i++) check(h, !MiPlatform.get().events().fireCropGrowVeto(level, fieldPos), "干净的区块作物不应受影响");
            // 繁殖：大气重度时多数失败
            p.set(level, fieldPos, PollutionMath.AIR, 20_000);
            int failed = 0;
            for (int i = 0; i < 400; i++) if (MiPlatform.get().events().fireBreedVeto(level, fieldPos)) failed++;
            check(h, failed > 320, "重度大气污染下繁殖约 90% 失败，实际 " + failed + "/400");
            p.set(level, fieldPos, PollutionMath.AIR, 0);
        });
        h.runAfterDelay(80, () -> {
            var pump = (WaterPumpBlock.PumpBlockEntity) level.getBlockEntity(pumpPos);
            check(h, pump.waterPolluted(level) && pump.water() == 0, "水体中度污染时水泵应停抽，缓冲 " + pump.water());
            p.set(level, pumpPos, PollutionMath.WATER, 0);
        });
        h.runAfterDelay(160, () -> {
            var pump = (WaterPumpBlock.PumpBlockEntity) level.getBlockEntity(pumpPos);
            check(h, pump.water() > 0, "污染清掉后水泵应恢复抽水");
            clear(level, spots);
            h.succeed();
        });
    }

    /** 烟气洗涤塔：1 石灰石 + 1000 mB 电解烟气 + 200 mB 水 → 1 石膏 + 1000 mB 净化烟气。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void scrubberCleansFlueGas(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        ControllerBlockEntity be = build(h, "flue_gas_scrubber", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity gas = fluidIn(h, ctrl, 1, 0, 0);
        FluidPortBlockEntity water = fluidIn(h, ctrl, -1, 0, 2);
        ItemPortBlockEntity out = itemOut(h, ctrl, 0, 0, 2);
        FluidPortBlockEntity clean = fluidOut(h, ctrl, 1, 0, 2);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 3, 0, 0, 3, -1);
        form(h, be, "烟气洗涤塔");
        in.setItem(0, new ItemStack(MiBlocks.LIMESTONE.get(), 1));
        gas.tank().fill(new TemperedFluid(MiFluids.FLUE_GAS.get(), 1000, Temperature.ofCelsius(150)), false);
        water.tank().fill(new TemperedFluid(Fluids.WATER, 200, Temperature.AMBIENT), false);
        h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(MiEnvironment.GYPSUM.get())) == 1, "应得 1 石膏，状态 " + reason(be));
            check(h, clean.tank().fluid() == MiFluids.TREATED_FLUE_GAS.get() && clean.tank().amount() == 1000, "应排出 1000 mB 净化烟气");
        });
    }

    /** 尾矿库：4 尾矿 → 200 mB 回收水，不用电。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void tailingsPondStoresTailings(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        ControllerBlockEntity be = build(h, "tailings_pond", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        FluidPortBlockEntity water = fluidOut(h, ctrl, 2, 0, 0);
        form(h, be, "尾矿库");
        in.setItem(0, new ItemStack(MiItems.TAILINGS.get(), 4));
        h.succeedWhen(() -> check(h, water.tank().fluid() == Fluids.WATER && water.tank().amount() == 200,
                "4 尾矿应回收 200 mB 水，状态 " + reason(be)));
    }

    /** 海水泵生物附着：附着最厚时流量减半，刷子清理归零；装海晶格栅后不再附着，拆泵时格栅掉出来。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void seawaterPumpFoulingAndScreen(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pos = h.absolutePos(new BlockPos(4, 1, 4));
        put(h, pos, MiPower.SEAWATER_PUMP.get().defaultBlockState());
        var pump = (WaterPumpBlock.PumpBlockEntity) level.getBlockEntity(pos);
        pump.foul(WaterPumpBlock.FOULING_MAX / 2);
        check(h, Math.abs(pump.flowFactor() - 0.75) < 1e-9, "附着一半时流量应 ×0.75，实际 " + pump.flowFactor());
        pump.foul(WaterPumpBlock.FOULING_MAX * 2);
        check(h, pump.fouling() == 1.0 && Math.abs(pump.flowFactor() - 0.5) < 1e-9, "附着最厚时流量应减半");
        check(h, (int) pump.readControl("FOULING") == 100, "PLC 应读到附着 100 %");
        pump.clean();
        check(h, pump.fouling() == 0, "刷子清理后附着应归零");
        pump.foul(1000);
        check(h, pump.installScreen() && pump.fouling() == 0, "装格栅应清掉现有附着");
        check(h, !pump.installScreen(), "已经装了格栅不应再装");
        pump.foul(WaterPumpBlock.FOULING_MAX);
        check(h, pump.fouling() == 0 && (int) pump.readControl("SCREEN") == 1, "装了格栅不应再附着");
        // 淡水泵不附着
        BlockPos fresh = pos.east(2);
        put(h, fresh, MiPower.WATER_PUMP.get().defaultBlockState());
        var fp = (WaterPumpBlock.PumpBlockEntity) level.getBlockEntity(fresh);
        fp.foul(WaterPumpBlock.FOULING_MAX);
        check(h, fp.fouling() == 0, "淡水泵不应附着");
        level.destroyBlock(pos, false);
        var drops = level.getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(2));
        check(h, drops.stream().anyMatch(e -> e.getItem().is(MiBlocks.INTAKE_SCREEN.get().asItem())), "拆泵时应掉出装着的格栅");
        h.succeed();
    }

    /** 尾矿库库容：满了报「库满了」不再收；沉淀固结腾出库容后接着收。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void tailingsPondStopsWhenFull(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        ControllerBlockEntity be = build(h, "tailings_pond", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -2, 0, 0);
        FluidPortBlockEntity water = fluidOut(h, ctrl, 2, 0, 0);
        form(h, be, "尾矿库");
        var logic = (io.github.muxue1230.mi.machines.logic.ProcessMachineLogic) be.logic();
        check(h, logic.storageCapacity() == 4096, "尾矿库库容应为 4096 件，实际 " + logic.storageCapacity());
        logic.setStored(4094);
        in.setItem(0, new ItemStack(MiItems.TAILINGS.get(), 4));
        h.runAfterDelay(60, () -> {
            check(h, be.machine().reason().id().getPath().equals("storage_full"), "差 2 件满时 4 尾矿应报库满，实际 " + reason(be));
            check(h, in.count(st -> st.is(MiItems.TAILINGS.get())) == 4, "库满时不应收尾矿");
            check(h, io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity.dataPoint(be, "fill") >= 99, "数据点 FILL 应接近 100");
            logic.setStored(100);
        });
        h.runAfterDelay(80, () -> h.succeedWhen(() -> {
            check(h, water.tank().amount() == 200, "腾出库容后应接着收，回收水 " + water.tank().amount() + "，" + reason(be));
            // 收进 4 件，同时每分钟固结腾出 12 件：200 tick 的一批下来约少 2 件
            check(h, logic.stored() >= 100 && logic.stored() <= 104, "收进 4 件后堆存应在 100–104，实际 " + logic.stored());
        }));
    }

    /** 烟囱、排污口、监测仪都有界面：排向、流量、开关、污染条。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void ventAndMonitorGuis(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos outfall = h.absolutePos(new BlockPos(2, 1, 2));
        BlockPos chimney = h.absolutePos(new BlockPos(6, 1, 2));
        BlockPos monitor = h.absolutePos(new BlockPos(4, 1, 6));
        put(h, outfall, MiEnvironment.OUTFALL.get().defaultBlockState());
        put(h, chimney, MiEnvironment.CHIMNEY.get().defaultBlockState());
        put(h, monitor, MiEnvironment.ENVIRONMENT_MONITOR.get().defaultBlockState());
        var o = (VentBlock.VentBlockEntity) level.getBlockEntity(outfall);
        var c = (VentBlock.VentBlockEntity) level.getBlockEntity(chimney);
        var m = (EnvironmentMonitorBlock.MonitorBlockEntity) level.getBlockEntity(monitor);
        check(h, c.target() == PollutionMath.AIR, "烟囱应排向大气");
        check(h, o.target() == PollutionMath.SOIL, "没贴着水的排污口应渗进土壤");
        put(h, outfall.east(), net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
        check(h, o.target() == PollutionMath.WATER, "贴着水的排污口应排进水体");
        for (io.github.muxue1230.mi.core.gui.GuiDevice d : new io.github.muxue1230.mi.core.gui.GuiDevice[]{o, c, m}) {
            var w = new io.github.muxue1230.mi.core.gui.GuiWriter(level.registryAccess());
            d.writeGui(w);
            check(h, !w.build().isEmpty(), "界面应有内容：" + d);
        }
        check(h, o.guiButton(null, 1) && !o.enabled(), "界面按钮应能关掉排污口");
        check(h, o.receive(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 100, Temperature.ofCelsius(25)), true) == 0, "关掉后不应再收");
        check(h, o.guiButton(null, 1) && o.enabled(), "再按一次应打开");
        check(h, m.guiText(null, 0, "env1") && m.label().equals("env1"), "监测仪界面应能改数据标签");
        h.succeed();
    }
}
