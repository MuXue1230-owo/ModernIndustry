package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.control.BasicControllerBlock;
import io.github.muxue1230.mi.machines.power.WaterPumpBlock.PumpBlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.logic.MiningRigLogic;
import io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.machines.world.GradedOreBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.function.Consumer;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.PlcGameTests.plc;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** M3 固定式采掘机组端到端 GameTest（规格 §5.3）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MiningGameTests {
    private MiningGameTests() {}

    record Rig(ControllerBlockEntity be, MiningRigLogic logic, ItemPortBlockEntity mainOut,
                       ItemPortBlockEntity wasteOut, MaintenancePortBlockEntity maint) {}

    static Rig buildRig(GameTestHelper h, BlockPos ctrl, int segments) {
        ControllerBlockEntity be = build(h, "mining_rig", ctrl, F, new int[]{segments});
        ItemPortBlockEntity mainOut = place(h, at(h, ctrl, F, -1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        ItemPortBlockEntity wasteOut = place(h, at(h, ctrl, F, 1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        place(h, at(h, ctrl, F, -1, 0, 1), MiPower.LV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        MaintenancePortBlockEntity mp = place(h, at(h, ctrl, F, 1, 0, 1), MiControl.MAINTENANCE_PORT.get(), MaintenancePortBlockEntity.class);
        // 供电：LV 电缆 + 创造发电机贴在 (-2, 0, 1) 与 (-3, 0, 1)
        put(h, at(h, ctrl, F, -2, 0, 1), ProcessGameTests.line(MiPower.LV_CABLE.get(), Direction.Axis.X));
        put(h, at(h, ctrl, F, -3, 0, 1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        form(h, be, "固定式采掘机组");
        be.setLabel("rig");
        return new Rig(be, (MiningRigLogic) be.logic(), mainOut, wasteOut, mp);
    }

    /** 范围超 ±16 截断；选择性开采只挖 #c:ores 与 mi:limestone 且维护 .ore_left / .last_grade；全采模式废石分流至副产物出料口。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void boundsClampSelectiveAndFullExcavation(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 3, 3);
        Rig rig = buildRig(h, ctrl, 2);

        // 校验越界截断至 [-16, +16]
        rig.logic.writeControl("X0", -50);
        rig.logic.writeControl("X1", 50);
        check(h, rig.logic.x0() == -16 && rig.logic.x1() == 16, "范围应截断到 [-16, +16]，实际 " + rig.logic.x0() + ".." + rig.logic.x1());

        // 布置控制器下方 1 层的 3×1 测试块：石头、石灰岩、3 品位磁铁矿、原版铁矿
        BlockPos base = h.absolutePos(ctrl).below(2);
        BlockPos pStone = base;
        BlockPos pLime = base.east();
        BlockPos pMag = base.west();
        BlockPos pIron = base.south();
        put(h, pStone, Blocks.STONE.defaultBlockState());
        put(h, pLime, MiBlocks.LIMESTONE.get().defaultBlockState());
        put(h, pMag, MiBlocks.MAGNETITE_ORE.get().defaultBlockState().setValue(GradedOreBlock.GRADE, 3));
        put(h, pIron, Blocks.IRON_ORE.defaultBlockState());

        rig.logic.writeControl("X0", -1);
        rig.logic.writeControl("X1", 1);
        rig.logic.writeControl("Z0", -1);
        rig.logic.writeControl("Z1", 1);
        rig.logic.writeControl("YMIN", base.getY());
        rig.logic.writeControl("YMAX", base.getY());
        rig.logic.writeControl("MODE", 0);

        boolean[] phase2 = {false};
        // 按 BlockPos 确定性排序：pos 较小的为第 1 出料口（主矿），较大的为第 2 出料口（全采废石）
        ItemPortBlockEntity orePort = rig.mainOut.getBlockPos().compareTo(rig.wasteOut.getBlockPos()) <= 0 ? rig.mainOut : rig.wasteOut;
        ItemPortBlockEntity rockPort = orePort == rig.mainOut ? rig.wasteOut : rig.mainOut;
        h.succeedWhen(() -> {
            if (!phase2[0]) {
                check(h, h.getLevel().getBlockState(pLime).isAir()
                                && h.getLevel().getBlockState(pMag).isAir()
                                && h.getLevel().getBlockState(pIron).isAir(),
                        "选择性模式应挖掉石灰岩、磁铁矿与铁矿，mined=" + rig.logic.mined());
                check(h, h.getLevel().getBlockState(pStone).is(Blocks.STONE), "选择性模式不应破坏石头");
                check(h, rig.logic.oreLeft() == 0, "采完后 .ore_left 应增量归零，实际 " + rig.logic.oreLeft());
                check(h, orePort.count(s -> s.is(MiBlocks.LIMESTONE.get().asItem())) >= 1, "主出料口应收到石灰岩");
                check(h, orePort.count(s -> s.is(Items.RAW_IRON)) >= 1, "主出料口应收到粗铁");
                // 切全采模式挖掉石头，应分流进第二出料口（废石口）
                rig.logic.writeControl("MODE", 1);
                phase2[0] = true;
            }
            check(h, h.getLevel().getBlockState(pStone).isAir(), "全采模式应挖掉石头");
            check(h, rockPort.count(s -> s.is(Items.COBBLESTONE)) >= 1, "废石应分流进第二个出料口");
            check(h, orePort.count(s -> s.is(Items.COBBLESTONE)) == 0, "主矿口不应混入圆石");
        });
    }

    private record Sump(PumpBlockEntity pump, FluidPortBlockEntity input, BlockPos source) {}

    private static Sump sump(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(1, 2, 4);
        var tank = build(h, "fluid_tank", ctrl, F, new int[]{1});
        var inlet = MvpGameTests.fluidIn(h, ctrl, -1, 0, 0);
        MvpGameTests.fluidOut(h, ctrl, 1, 0, 0);
        form(h, tank, "排水接收罐");
        // 关闭罐体输送，所有进水都留在输入口，避免只看泵的 RUN 状态。
        tank.machine().turnOff(BasicControllerBlock.STOPPED_BY_PLC, h.getLevel().getGameTime());
        BlockPos source = h.absolutePos(new BlockPos(4, 2, 4));
        for (var dir : Direction.Plane.HORIZONTAL) put(h, source.relative(dir), Blocks.STONE.defaultBlockState());
        put(h, source.below(), Blocks.IRON_ORE.defaultBlockState());
        put(h, source, Blocks.WATER.defaultBlockState());
        var pump = place(h, source.west(), MiPower.WATER_PUMP.get(), PumpBlockEntity.class);
        var operator = FakePlayerFactory.getMinecraft(h.getLevel());
        check(h, pump.guiButton(operator, 2), "普通水泵应可切换到排水");
        for (int i = 0; i < Direction.EAST.get3DDataValue(); i++) check(h, pump.guiButton(operator, 3), "指定东面吸水");
        check(h, !pump.writeControl("RUN", 1) && pump.guiButton(operator, 4), "现场授权前 PLC 不得启动排水");
        return new Sump(pump, inlet, source);
    }

    // Keep the drainage interlocks in the same level, away from unrelated firmware burns and overload
    // tests. They still use the real Pre/Post scheduler, with the production 5 ms batch deadline.
    @net.minecraft.gametest.framework.AfterBatch(batch = "pit_interlocks")
    public static void releaseInterlocks(net.minecraft.server.level.ServerLevel level) {
        MultiblockGameTests.releaseFixtures(level);
    }

    @GameTest(template = TEMPLATE, batch = "pit_interlocks", timeoutTicks = 860)
    public static void floodedStopsAndResumesAfterDrain(GameTestHelper h) throws Exception {
        verifyDrainLine(h, false);
    }

    @GameTest(template = TEMPLATE, batch = "pit_interlocks", timeoutTicks = 860)
    public static void ciscMiningDrainInterlock(GameTestHelper h) throws Exception {
        verifyDrainLine(h, true);
    }

    private record DrainLine(Rig rig, Sump pit) {}

    private static DrainLine drainLine(GameTestHelper h) {
        var ctrl = new BlockPos(4, 4, 4);
        Rig rig = buildRig(h, ctrl, 1);
        var pit = sump(h);
        var pump = pit.pump;
        BlockPos ore = pit.source.below();
        for (var key : new String[]{"X0", "X1", "Z0", "Z1"}) rig.logic.writeControl(key, 0);
        rig.logic.writeControl("YMIN", ore.getY());
        rig.logic.writeControl("YMAX", pit.source.getY());
        // 水平绕过涌水点。把数据线埋在水源的侧壁里会被原版流水冲断。
        for (int y = 3; y <= 4; y++) put(h, h.absolutePos(new BlockPos(4, y, 3)), MiControl.DATA_CABLE.get().defaultBlockState());
        put(h, pump.getBlockPos().north().above(), MiControl.DATA_CABLE.get().defaultBlockState());
        put(h, pump.getBlockPos().north(), MiControl.DATA_CABLE.get().defaultBlockState());
        put(h, pump.getBlockPos().south(), ProcessGameTests.line(MiPower.LV_CABLE.get(), Direction.Axis.Z));
        put(h, pump.getBlockPos().south(2), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        return new DrainLine(rig, pit);
    }

    @GameTest(template = TEMPLATE, batch = "pit_interlocks", timeoutTicks = 220)
    public static void guideRulesRequireLocalDrainAuthorization(GameTestHelper h) throws Exception {
        var line = drainLine(h);
        var pit = line.pit;
        var pump = pit.pump;
        var operator = FakePlayerFactory.getMinecraft(h.getLevel());
        check(h, pump.guiButton(operator, 4) && pump.readControl("DRAIN_ARMED") == 0, "撤销排水授权");
        pump.setLabel("drain");
        var basic = MvpGameTests.controller(h, new BlockPos(4, 4, 2), ManualGameTests.program("text/rules", "basic"));
        check(h, basic.buildError().isEmpty(), "手册规则无法写入 " + basic.buildError());
        h.runAfterDelay(34, () -> {
            check(h, line.rig.logic.flooded() && pump.readControl("RUN") == 0 && !basic.missing().isEmpty()
                    && pit.input.tank().amount() == 0, "未授权时规则不应开泵，且须报告写入失败 " + basic.missing());
            check(h, pump.guiButton(operator, 4), "现场授权");
        });
        h.succeedWhen(() -> {
            check(h, h.getTick() > 55 && pit.input.tank().amount() == 1000 && pump.readControl("DRAINED") == 1
                    && !line.rig.logic.flooded() && pump.readControl("RUN") == 0 && basic.missing().isEmpty(),
                    "书中规则应在涌水时抽一桶，退水后关泵 " + basic.missing() + " " + pump.readControl("RUN"));
        });
    }

    @GameTest(template = TEMPLATE, batch = "pit_interlocks", timeoutTicks = 100)
    public static void guideProgramsCanDriveTheRealPump(GameTestHelper h) throws Exception {
        var line = drainLine(h);
        var pump = line.pit.pump;
        pump.setLabel("drain");
        var plc = place(h, h.absolutePos(new BlockPos(4, 4, 2)), MiControl.PLC.get(), PlcBlock.PlcBlockEntity.class);
        PlcGameTests.equipStandard(plc);
        record Lesson(String book, String entry, String language, int scans) {}
        var lessons = java.util.List.of(
                new Lesson("plc_design", "diagrams/ladder", "ladder", 1),
                new Lesson("plc_design", "diagrams/fbd", "fbd", 5),
                new Lesson("plc_design", "diagrams/sfc", "sfc", 2),
                new Lesson("plc_design", "text/st", "st", 1),
                new Lesson("plc_design", "text/mixed", "mixed", 1),
                new Lesson("plc_c", "c/scan", "c", 1),
                new Lesson("plc_risc", "native/risc", "risc_asm", 1),
                new Lesson("plc_cisc", "native/cisc", "cisc_2_asm", 1),
                new Lesson("plc_cisc", "native/cisc", "cisc_3_asm", 1));
        var programs = new java.util.LinkedHashMap<Lesson, String>();
        for (var lesson : lessons) programs.put(lesson, ManualGameTests.program(lesson.book(), lesson.entry(), lesson.language()));
        h.runAfterDelay(18, () -> {
            check(h, line.rig.logic.flooded(), "手册试车需要真实涌水");
            programs.forEach((lesson, source) -> {
                var chip = switch (lesson.language()) {
                    case "cisc_2_asm" -> MiItems.HIGH_SPEED_PROCESSOR.get();
                    case "cisc_3_asm" -> MiItems.CISC_CPU_3.get();
                    default -> MiItems.RISC_CPU_2.get();
                };
                plc.setItem(plc.cpuSlot(), new ItemStack(chip));
                plc.accept(20_000, 0);
                check(h, plc.writeProgramToRom(source), lesson + " " + plc.buildError());
                plc.setRunning(false);
                pump.writeControl("RUN", 0);
                for (int i = 1; i <= lesson.scans(); i++) {
                    check(h, plc.step(h.getLevel()) && plc.missing().isEmpty(), lesson + " " + plc.fault() + " " + plc.missing());
                    check(h, pump.readControl("RUN") == (i == lesson.scans() ? 1 : 0), lesson + " 开泵时机 " + i);
                }
            });
            h.succeed();
        });
    }

    private static void verifyDrainLine(GameTestHelper h, boolean cisc) throws Exception {
        String source;
        try (var in = MiningGameTests.class.getResourceAsStream(
                "/packs/mi_examples/data/mi/mi/plc_library/tutorials/mining_pit_interlock.mipl")) {
            if (in == null) throw new IllegalStateException("找不到随包发出的排水程序");
            source = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        var level = h.getLevel();
        var line = drainLine(h);
        Rig rig = line.rig;
        var pit = line.pit;
        var pump = pit.pump;
        BlockPos ore = pit.source.below();
        var plc = place(h, h.absolutePos(new BlockPos(4, 4, 2)), MiControl.PLC.get(), PlcBlock.PlcBlockEntity.class);
        PlcGameTests.equipStandard(plc);
        plc.setItem(plc.cpuSlot(), new ItemStack(cisc ? MiItems.HIGH_SPEED_PROCESSOR.get() : MiItems.RISC_CPU_2.get()));
        put(h, plc.getBlockPos().north(), ProcessGameTests.line(MiPower.LV_CABLE.get(), Direction.Axis.Z));
        put(h, plc.getBlockPos().north(2), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        var buffer = pit.input.tank();
        buffer.fill(Fluids.WATER, buffer.capacity() - 999, Temperature.AMBIENT, false);

        h.runAfterDelay(16, () -> {
            check(h, rig.logic.flooded() && rig.be.machine().reason().equals(ReasonCode.FLOODED),
                    "机组必须先报涌水 " + rig.be.machine().reason());
            check(h, plc.writeProgramToRom(source), "烧录真实示例 " + plc.buildError());
            plc.setRunning(false);
            rig.be.machine().turnOff(BasicControllerBlock.STOPPED_BY_PLC, level.getGameTime());
            check(h, !plc.step(level) && "drain".equals(plc.bindFault()) && "mi.plc.fault.bind_missing".equals(plc.fault())
                            && rig.be.machine().status() == MachineStatus.OFF && pump.readControl("RUN") == 0,
                    "泵未绑定时首帧不启动，诊断应标明缺少 drain " + plc.bindFault() + " " + plc.fault());
            pump.setLabel("drain");
            check(h, plc.step(level) && plc.fault() == null && plc.missing().isEmpty()
                    && pump.readControl("RUN") == 1 && rig.be.machine().status() == MachineStatus.OFF,
                    "接入后读零不应当作缺失 " + plc.fault() + " " + plc.bindFault() + " " + plc.missing()
                            + " 可见设备 " + io.github.muxue1230.mi.machines.control.DataNetwork.collect(level, plc.getBlockPos())
                            .stream().map(d -> d.label() + " " + d.getClass().getSimpleName()).toList()
                            + " 接线 " + level.getBlockState(pump.getBlockPos().north()) + " " + level.getBlockState(pit.source.north()));
            plc.setRunning(true);
        });
        h.runAfterDelay(60, () -> {
            check(h, plc.missing().isEmpty() && pump.readControl("RUN") == 1 && pump.readControl("DRY") == 0
                            && pump.readControl("DRAIN_STATUS") == -7 && pump.demand() == 0,
                    "有效的零值、已启用、接收口差 1 mB 受阻 " + plc.missing() + " " + plc.fault()
                            + " status=" + pump.readControl("DRAIN_STATUS") + " demand=" + pump.demand()
                            + " bind=" + plc.bindFault() + " scans=" + plc.scans() + " running=" + plc.running());
            check(h, buffer.space() == 999 && level.getFluidState(pit.source).isSource()
                    && level.getBlockState(ore).is(Blocks.IRON_ORE), "出口受阻时不能删水、增水或采矿");
            var pick = rig.logic.wearParts().getFirst();
            pick.applyNormal(pick.capacity());
            rig.maint.insertExternal(new ItemStack(MiItems.CUTTER_PICK.get(), 3), false);
            buffer.drain(null, buffer.amount(), false);
        });
        boolean[] refilled = {false};
        long[] second = {-1};
        h.succeedWhen(() -> {
            check(h, h.getTick() > 60, "等待打开出口");
            if (!refilled[0]) {
                check(h, pump.readControl("DRAINED") == 1 && buffer.amount() == 1000 && level.isEmptyBlock(pit.source),
                        "第一桶水未到达 " + pump.readControl("DRAIN_STATUS") + " " + plc.missing() + " " + plc.fault());
                check(h, level.getBlockState(ore).is(Blocks.IRON_ORE), "瞬间排空不得抢先开采");
                put(h, pit.source, Blocks.WATER.defaultBlockState());
                refilled[0] = true;
            }
            if (second[0] < 0 && buffer.amount() == 2000 && pump.readControl("DRY") == 1) {
                second[0] = h.getTick();
            }
            check(h, second[0] >= 0 && h.getTick() >= second[0] + 20, "等待第二桶水和低备件联锁");
            if (second[0] > 0) {
                check(h, level.getBlockState(ore).is(Blocks.IRON_ORE) && rig.be.machine().status() == MachineStatus.OFF
                                && rig.maint.getItem(0).getCount() == 3 && rig.maint.getItem(4).isEmpty(),
                        "差一枚截齿时必须停采并完整保留已有备件");
                var before = plc.installedImage();
                var realRom = plc.removeItemNoUpdate(plc.mainRomSlot());
                check(h, !realRom.isEmpty() && !plc.running() && plc.installedImage().length == 0
                                && java.util.Arrays.equals(before, io.github.muxue1230.mi.machines.control.plc.PlcRomItem.readImage(realRom)),
                        "程序随主片离开，停机时保持安全输出");
                plc.setItem(plc.mainRomSlot(), realRom);
                plc.setRunning(true);
                rig.maint.insertExternal(new ItemStack(MiItems.CUTTER_PICK.get()), false);
                second[0] = 0;
            }
            check(h, pump.readControl("DRAINED") == 2 && buffer.amount() == 2000 && pump.water() == 0
                            && level.isEmptyBlock(pit.source) && !rig.logic.flooded() && level.isEmptyBlock(ore)
                            && pump.readControl("RUN") == 0 && rig.logic.mined() == 1
                            && rig.maint.getItem(0).isEmpty() && rig.maint.getItem(4).is(MiItems.WORN_CUTTER_PICK.get())
                            && rig.maint.getItem(4).getCount() == 4 && plc.fault() == null,
                    "回流后应重新联锁且只挖一块铁矿。接收=" + buffer.amount() + " 机组=" + rig.be.machine().status()
                            + " " + rig.be.machine().reason() + " 泵=" + pump.readControl("DRAIN_STATUS")
                            + " PLC=" + plc.fault() + " " + plc.missing() + " 备件=" + rig.maint.getItem(0));
            com.mojang.logging.LogUtils.getLogger().info(
                    "MI-DRAIN cpu={} tick={} scans={} image={} inlet={}mB mined={} spares={} scrap={} fault={}",
                    cisc ? "cisc_2" : "risc_2", h.getTick(), plc.scans(), plc.romUsed(), buffer.amount(), rig.logic.mined(),
                    rig.maint.getItem(0).getCount(), rig.maint.getItem(4).getCount(), plc.fault());
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 220)
    public static void pitDrainRequiresPowerPermissionAndPlainWater(GameTestHelper h) {
        var pit = sump(h);
        var level = h.getLevel();
        var pump = pit.pump;
        var target = pit.source;
        var buffer = pit.input.tank();
        pump.accept(3999, 0);
        check(h, pump.writeControl("RUN", 1), "有现场许可方可启动");
        h.runAfterDelay(25, () -> {
            check(h, pump.demand() == 1 && pump.readControl("DRAIN_STATUS") == -6
                    && level.getFluidState(target).isSource() && buffer.isEmpty(), "差 1 J 时不能动水源或部分扣电");
            pump.accept(1, 0);
            put(h, target, Blocks.OAK_SLAB.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true));
        });
        h.runAfterDelay(50, () -> {
            check(h, level.getBlockState(target).is(Blocks.OAK_SLAB) && level.getFluidState(target).isSource()
                    && pump.readControl("DRAIN_STATUS") == -3 && buffer.isEmpty(), "含水台阶连同水必须保留");
            put(h, target, Blocks.WATER.defaultBlockState());
            put(h, target.north(), Blocks.WATER.defaultBlockState());
            put(h, target.south(), Blocks.WATER.defaultBlockState());
        });
        int[] denied = {0};
        Consumer<BlockEvent.BreakEvent> guard = e -> {
            if (e.getLevel() == level && e.getPos().equals(target)) {
                denied[0]++;
                e.setCanceled(true);
            }
        };
        h.runAfterDelay(75, () -> {
            check(h, pump.readControl("DRAIN_STATUS") == -4 && pump.demand() == 0 && buffer.isEmpty(),
                    "相邻两处水源，须先截流");
            put(h, target.north(), Blocks.STONE.defaultBlockState());
            put(h, target.south(), Blocks.STONE.defaultBlockState());
            NeoForge.EVENT_BUS.addListener(BlockEvent.BreakEvent.class, guard);
        });
        h.runAfterDelay(104, () -> {
            NeoForge.EVENT_BUS.unregister(guard);
            check(h, denied[0] == 1 && pump.readControl("DRAIN_STATUS") == -8 && pump.demand() == 0
                    && level.getFluidState(target).isSource() && buffer.isEmpty(), "领地拒绝不得删水或扣电");
            for (int i = 0; i < 10; i++) pump.writeControl("RUN", 1);
        });
        h.runAfterDelay(167, () -> {
            check(h, pump.demand() == 4000 && pump.readControl("DRAINED") == 1 && pump.readControl("DRY") == 1
                    && level.isEmptyBlock(target) && buffer.amount() == 1000 && pump.water() == 0, "只结算一桶和 4000 J");
            var reg = level.registryAccess();
            var cfg = io.github.muxue1230.mi.core.config.MiConfigurable.exportSafe(pump, reg);
            check(h, !cfg.contains("drain_armed") && !cfg.contains("drain_buckets"), "排水现场许可和计数不能随模板走");
            var clone = place(h, h.absolutePos(new BlockPos(7, 2, 2)), MiPower.WATER_PUMP.get(), PumpBlockEntity.class);
            cfg.putBoolean("drain_armed", true);
            clone.readConfig(cfg, reg);
            check(h, clone.readControl("DRAIN_MODE") == 1 && clone.readControl("RUN") == 0
                    && clone.readControl("DRAINED") == 0 && !clone.writeControl("RUN", 1), "伪造许可不得启动");
            pump.loadWithComponents(pump.saveWithFullMetadata(reg), reg);
            check(h, pump.readControl("DRAIN_ARMED") == 1 && pump.readControl("DRAINED") == 1
                    && pump.readControl("DRY") == 0, "正常重载保留许可并重新测水");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void waterSupplyStillPreservesSource(GameTestHelper h) {
        var src = h.absolutePos(new BlockPos(4, 2, 4));
        put(h, src, Blocks.WATER.defaultBlockState());
        var pump = place(h, src.above(), MiPower.WATER_PUMP.get(), PumpBlockEntity.class);
        var sea = place(h, src.west(), MiPower.SEAWATER_PUMP.get(), PumpBlockEntity.class);
        check(h, !sea.guiButton(FakePlayerFactory.getMinecraft(h.getLevel()), 2), "海水泵不得开启排水");
        pump.accept(4000, 0);
        h.runAfterDelay(26, () -> {
            check(h, pump.water() == 1000 && pump.demand() == 4000 && h.getLevel().getFluidState(src).isSource()
                    && pump.readControl("DRAIN_MODE") == 0, "默认供水不删水源");
            h.succeed();
        });
    }

    /** 跳过基岩、箱子（方块实体）以及被 BreakEvent 取消的领地保护格并正确计数，同时继续采其他矿。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void skipsBedrockChestAndDeniedBreakEvent(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 3, 3);
        Rig rig = buildRig(h, ctrl, 2);
        BlockPos base = h.absolutePos(ctrl).below(2);
        BlockPos pBedrock = base;
        BlockPos pChest = base.east();
        BlockPos pDenied = base.west();
        BlockPos pFreeOre = base.south();
        put(h, pBedrock, Blocks.BEDROCK.defaultBlockState());
        put(h, pChest, Blocks.CHEST.defaultBlockState());
        put(h, pDenied, Blocks.GOLD_ORE.defaultBlockState());
        put(h, pFreeOre, Blocks.IRON_ORE.defaultBlockState());

        Consumer<BlockEvent.BreakEvent> claimGuard = e -> {
            if (e.getPos().equals(pDenied)) e.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(claimGuard);
        try {
            rig.logic.writeControl("X0", -1);
            rig.logic.writeControl("X1", 1);
            rig.logic.writeControl("Z0", -1);
            rig.logic.writeControl("Z1", 1);
            rig.logic.writeControl("YMIN", base.getY());
            rig.logic.writeControl("YMAX", base.getY());
            rig.logic.writeControl("MODE", 1);

            h.succeedWhen(() -> {
                if (h.getLevel().getBlockState(pFreeOre).isAir() && rig.logic.denied() >= 1 && rig.logic.skipped() >= 2) {
                    NeoForge.EVENT_BUS.unregister(claimGuard);
                }
                check(h, h.getLevel().getBlockState(pFreeOre).isAir(), "未受保护的铁矿应被挖掉");
                check(h, h.getLevel().getBlockState(pBedrock).is(Blocks.BEDROCK), "基岩应保留");
                check(h, h.getLevel().getBlockState(pChest).is(Blocks.CHEST), "箱子方块实体应保留");
                check(h, h.getLevel().getBlockState(pDenied).is(Blocks.GOLD_ORE), "领地拒绝的金矿应保留");
                check(h, rig.logic.skipped() >= 2, "基岩与箱子应计入 skipped≥2，实际 " + rig.logic.skipped());
                check(h, rig.logic.denied() == 1, "领地拒绝应计入 denied=1，实际 " + rig.logic.denied());
            });
        } catch (RuntimeException ex) {
            NeoForge.EVENT_BUS.unregister(claimGuard);
            throw ex;
        }
    }

    /** 范围内有未加载区块时停机报 CHUNK_UNLOADED；截齿磨尽报 WORN_OUT 后经 PLC + 维护口自动更换并产废截齿。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void unloadedChunkBlocksAndCutterPickMaintains(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 3, 3);
        Rig rig = buildRig(h, ctrl, 1);
        BlockPos target = h.absolutePos(ctrl).below(2);
        put(h, target, Blocks.IRON_ORE.defaultBlockState());
        rig.logic.writeControl("X0", 0);
        rig.logic.writeControl("X1", 0);
        rig.logic.writeControl("Z0", 0);
        rig.logic.writeControl("Z1", 0);
        rig.logic.writeControl("YMIN", target.getY());
        rig.logic.writeControl("YMAX", target.getY());

        long targetChunk = ChunkPos.asLong(target.getX() >> 4, target.getZ() >> 4);
        var prevChecker = MiningRigLogic.chunkLoadedChecker;
        MiningRigLogic.chunkLoadedChecker = (lvl, cp) -> cp != targetChunk && prevChecker.test(lvl, cp);

        boolean[] phase2 = {false};
        var pick = rig.logic.wearParts().getFirst();
        h.succeedWhen(() -> {
            if (!phase2[0]) {
                check(h, rig.be.machine().reason().equals(ReasonCode.CHUNK_UNLOADED),
                        "未加载区块应停机报 CHUNK_UNLOADED，实际 " + rig.be.machine().reason());
                MiningRigLogic.chunkLoadedChecker = prevChecker;
                // 磨损截齿至磨尽，再由维护口 + PLC 更换
                pick.applyNormal(pick.capacity());
                rig.maint.insertExternal(new ItemStack(MiItems.CUTTER_PICK.get(), 4), false);
                put(h, at(h, ctrl, F, 0, 0, -1), MiControl.DATA_CABLE.get().defaultBlockState());
                plc(h, new BlockPos(4, 3, 1), """
                        SCAN 4
                        [rig.cutter_pick.remaining < 0.1] [rig.cutter_pick.spares >= 4] -> (rig.cutter_pick.replace := 1)
                        """);
                phase2[0] = true;
            }
            check(h, pick.damage() == 0, "PLC 应通过维护口换好截齿，当前 damage=" + pick.damage());
            check(h, rig.maint.getItem(4).is(MiItems.WORN_CUTTER_PICK.get()) && rig.maint.getItem(4).getCount() == 4,
                    "旧件槽应产出 4 个废截齿，实际 " + rig.maint.getItem(4));
        });
    }
}
