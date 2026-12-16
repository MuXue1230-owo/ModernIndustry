package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.machine.MaintenanceTarget;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiLine;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.control.BasicControllerBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.line.LineStationLogic;
import io.github.muxue1230.mi.machines.logic.MachiningCenterLogic;
import io.github.muxue1230.mi.machines.logic.ProcessMachineLogic;
import io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.PlcGameTests.plc;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** M2 维护口与自动换件端到端 GameTest（规格 §5.2）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MaintenanceGameTests {
    private MaintenanceGameTests() {}

    /** 维护口只收本机耗损件；进料口里的颚板永不参与换件；停机件运行中被拒(.maint=3)，停机后经 PLC 更换并产废颚板。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1800)
    public static void maintenancePortFiltersRejectsRunningAndProducesScrap(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "jaw_crusher", ctrl, F, new int[0]);
        ItemPortBlockEntity in = place(h, at(h, ctrl, F, 0, 2, 1), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        place(h, at(h, ctrl, F, 0, -1, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        place(h, at(h, ctrl, F, -1, -1, 1), MiPower.SHAFT_PORT.get(), io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity.class);
        MaintenancePortBlockEntity mp = place(h, at(h, ctrl, F, 1, -1, 1), MiControl.MAINTENANCE_PORT.get(), MaintenancePortBlockEntity.class);
        form(h, be, "颚式破碎机");
        be.setLabel("crusher");

        // 1. 维护口过滤校验：只收颚板，拒收杂物和其他设施易损件
        check(h, !mp.acceptsSpare(new ItemStack(Items.COBBLESTONE)), "维护口不应收圆石");
        check(h, !mp.acceptsSpare(new ItemStack(MiItems.TURBINE_BLADE.get())), "破碎机维护口不应收涡轮叶片");
        check(h, mp.acceptsSpare(new ItemStack(MiBlocks.JAW_PLATE.get())), "破碎机维护口应收颚板");

        // 2. 进料口放颚板不参与换件：维护口空时请求换件应返回缺件(2)
        in.setItem(0, new ItemStack(MiBlocks.JAW_PLATE.get(), 4));
        var logic = (ProcessMachineLogic) be.logic();
        var plate = logic.wear("jaw_plate");
        plate.applyNormal(4800);
        int miss = logic.requestMaintenance(be.context(), "jaw_plate", null);
        check(h, miss == MaintenanceTarget.STATUS_MISSING_SPARES, "进料口里的颚板不应参与换件，应报缺件(2)，实际 " + miss);
        check(h, in.getItem(0).getCount() == 4, "进料口里的颚板不应被消耗");

        // 3. 备件进维护口 + 破碎机运行中下令应被拒(.maint=3)
        in.setItem(0, new ItemStack(Items.RAW_IRON, 4));
        put(h, at(h, ctrl, F, -2, -1, 1), MiPower.CREATIVE_MOTOR.get().defaultBlockState());
        mp.insertExternal(new ItemStack(MiBlocks.JAW_PLATE.get(), 2), false);
        put(h, at(h, ctrl, F, 0, 0, -1), MiControl.DATA_CABLE.get().defaultBlockState());

        h.runAfterDelay(20, () -> {
            check(h, be.machine().status() == MachineStatus.RUNNING, "破碎机应处于运行态，实际 " + be.machine().status());
            int denied = logic.requestMaintenance(be.context(), "jaw_plate", null);
            check(h, denied == MaintenanceTarget.STATUS_REJECTED && PlcBlock.PlcBlockEntity.dataPoint(be, "maint") == 3,
                    "运行中换停机类颚板应被拒(.maint=3)，实际 " + denied);
            // 清料并停机，改由 PLC 写 crusher.jaw_plate.replace := 1 触发换件
            in.clearContent();
            be.machine().turnOff(ReasonCode.STOPPED_BY_CONTROL, h.getLevel().getGameTime());
            // 等待当前批完成或重置后立即用 PLC 触发
            plate.applyNormal(plate.capacity());
            plc(h, new BlockPos(4, 2, 1), """
                    SCAN 4
                    [crusher.jaw_plate.remaining < 0.1] [crusher.jaw_plate.spares >= 2] -> (crusher.jaw_plate.replace := 1)
                    """);
        });
        h.succeedWhen(() -> {
            check(h, plate.damage() == 0, "PLC 应通过维护口完成颚板更换");
            check(h, mp.getItem(4).is(MiItems.WORN_JAW_PLATE.get()) && mp.getItem(4).getCount() == 2,
                    "旧件槽应产出 2 块废颚板，实际 " + mp.getItem(4));
        });
    }

    /** 高炉内衬：炉温 > 600 °C 换衬被拒；停炉后自然降温（tickWhenStopped）降到 600 °C 以下即可开始换衬。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void blastFurnaceCoolsWhenStoppedBeforeLiningSwap(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "blast_furnace", ctrl, F, new int[0]);
        MaintenancePortBlockEntity mp = place(h, at(h, ctrl, F, -1, 0, 0), MiControl.MAINTENANCE_PORT.get(), MaintenancePortBlockEntity.class);
        form(h, be, "高炉");
        var logic = (ProcessMachineLogic) be.logic();
        mp.insertExternal(new ItemStack(MiBlocks.REFRACTORY_BRICKS.get(), 32), false);
        logic.setTemperature(Temperature.ofCelsius(615));
        be.machine().turnOff(ReasonCode.STOPPED_BY_CONTROL, h.getLevel().getGameTime());
        int hotDeny = logic.requestMaintenance(be.context(), "lining", null);
        check(h, hotDeny == MaintenanceTarget.STATUS_REJECTED, "炉温 615 °C 应拒绝换衬，实际 " + hotDeny);
        h.succeedWhen(() -> {
            double c = Temperature.toCelsius(logic.temperature());
            check(h, c < 600, "停炉期间高炉应自然降温到 600 °C 以下，当前 " + c);
            int started = logic.requestMaintenance(be.context(), "lining", null);
            check(h, started == MaintenanceTarget.STATUS_SWAPPING && be.machine().reason().equals(ReasonCode.MAINTENANCE),
                    "降到 600 °C 以下应允许开始换衬，实际 " + started);
        });
    }

    /** 机加工中心刀具热换（2 s）+ 机械臂往维护口补备件、从旧件槽抽废件。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void machiningCenterHotSwapAndRoboticArmSpares(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "machining_center", ctrl, F, new int[0]);
        place(h, at(h, ctrl, F, -1, 0, 0), MiPower.MV_ENERGY_PORT.get(), io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity.class);
        MaintenancePortBlockEntity mp = place(h, at(h, ctrl, F, 1, 0, 0), MiControl.MAINTENANCE_PORT.get(), MaintenancePortBlockEntity.class);
        form(h, be, "机加工中心");
        be.setLabel("mc");

        // 机械臂放在维护口正前方 (1,0,-1)，朝南面向维护口 (1,0,0)，从背后 (1,0,-2) 的箱子抓备件刀具塞进维护口
        BlockPos armPos = at(h, ctrl, F, 1, 0, -1);
        BlockPos chestPos = at(h, ctrl, F, 1, 0, -2);
        put(h, chestPos, Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity) h.getLevel().getBlockEntity(chestPos)).setItem(0, new ItemStack(MiItems.HSS_TOOL.get(), 2));
        put(h, armPos, MiTransport.ROBOTIC_ARM.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
        put(h, armPos.above(), ProcessGameTests.line(MiPower.LV_CABLE.get(), Direction.Axis.Y));
        put(h, armPos.above(2), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());

        var logic = (MachiningCenterLogic) be.logic();
        var tool = logic.wearParts().getFirst();
        tool.applyNormal(490);
        put(h, at(h, ctrl, F, 0, 0, -1), MiControl.DATA_CABLE.get().defaultBlockState());
        plc(h, new BlockPos(4, 2, 1), """
                SCAN 4
                [mc.tool.remaining < 0.1] [mc.tool.spares >= 1] -> (mc.tool.replace := 1)
                """);
        h.succeedWhen(() -> {
            check(h, tool.damage() == 0, "机械臂补刀后应 2 s 热换完成，当前 spares=" + PlcBlock.PlcBlockEntity.dataPoint(be, "tool.spares"));
            check(h, mp.getItem(4).is(MiItems.WORN_MACHINING_TOOL.get()), "旧件槽应产出废机加工刀具，实际 " + mp.getItem(4));
        });
    }

    /** 轧机机架通过维护口与 .roll := 2 自动换型，旧平辊带剩余耐久退入旧件槽。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void rollingStandAutoRollSwitchPreservesDurability(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "rolling_stand", ctrl, F, new int[0]);
        place(h, at(h, ctrl, F, -1, 0, 0), MiLine.LINK_INPUT_PORT.get(), io.github.muxue1230.mi.machines.line.LinkPortBlockEntity.class);
        place(h, at(h, ctrl, F, 1, 0, 0), MiLine.LINK_OUTPUT_PORT.get(), io.github.muxue1230.mi.machines.line.LinkPortBlockEntity.class);
        MaintenancePortBlockEntity mp = place(h, at(h, ctrl, F, 0, 0, 2), MiControl.MAINTENANCE_PORT.get(), MaintenancePortBlockEntity.class);
        form(h, be, "轧机机架");
        be.setLabel("stand");
        var logic = (LineStationLogic) be.logic();
        logic.setRoll("flat");
        logic.rollStack().setDamageValue(12);
        mp.insertExternal(new ItemStack(MiLine.GROOVE_ROLL.get(), 1), false);
        put(h, at(h, ctrl, F, 0, 0, -1), MiControl.DATA_CABLE.get().defaultBlockState());
        plc(h, new BlockPos(4, 2, 1), """
                SCAN 4
                [stand.roll_code != 2] -> (stand.roll := 2)
                """);
        h.succeedWhen(() -> {
            check(h, "groove".equals(logic.roll()), "应切换为孔型辊，实际 " + logic.roll());
            ItemStack old = mp.getItem(4);
            check(h, old.is(MiLine.FLAT_ROLL.get()) && old.getDamageValue() == 12,
                    "旧平辊应带剩余耐久(damage=12)退入旧件槽，实际 " + old + " dmg=" + old.getDamageValue());
        });
    }

    /** 基础控制器 REPLACE 与工厂中控 CALL("mi:maintain") 都能触发维护口换件。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void basicControllerReplaceAndFactoryMaintainCall(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "machining_center", ctrl, F, new int[0]);
        place(h, at(h, ctrl, F, -1, 0, 0), MiPower.MV_ENERGY_PORT.get(), io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity.class);
        MaintenancePortBlockEntity mp = place(h, at(h, ctrl, F, 1, 0, 0), MiControl.MAINTENANCE_PORT.get(), MaintenancePortBlockEntity.class);
        form(h, be, "机加工中心");
        be.setLabel("mc");
        mp.insertExternal(new ItemStack(MiItems.HSS_TOOL.get(), 2), false);
        var logic = (MachiningCenterLogic) be.logic();
        var tool = logic.wearParts().getFirst();
        tool.applyNormal(495);

        put(h, at(h, ctrl, F, 0, 0, -1), MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos bcPos = h.absolutePos(new BlockPos(4, 2, 1));
        put(h, bcPos, MiControl.BASIC_CONTROLLER.get().defaultBlockState());
        var bc = (BasicControllerBlock.ControllerBE) h.getLevel().getBlockEntity(bcPos);
        bc.setProgram("如果 mc.tool.remaining < 0.1 则 更换 mc tool");
        check(h, bc.program().errors().isEmpty(), "基础控制器 REPLACE 规则应无误：" + bc.program().errors());

        boolean[] phase2 = {false};
        h.succeedWhen(() -> {
            if (!phase2[0]) {
                check(h, tool.damage() == 0, "基础控制器 REPLACE 应完成热换");
                // 第二阶段：换成工厂中控 CALL("mi:maintain")
                tool.applyNormal(495);
                put(h, bcPos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
                var fc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(bcPos);
                PlcGameTests.equipStandard(fc);
                fc.setProgram("""
                        SCAN 4
                        [mc.tool.remaining < 0.1] -> {CALL m CMD := "mi:maintain" DEVICE := "mc" PART := "tool"}
                        """);
                check(h, fc.program().errors().isEmpty(), "工厂中控 maintain 调用应无误：" + fc.program().errors());
                phase2[0] = true;
            }
            check(h, tool.damage() == 0 && mp.getItem(4).getCount() == 2,
                    "工厂中控 CALL(\"mi:maintain\") 应完成第二次换刀并产出 2 份废刀");
        });
    }
}
