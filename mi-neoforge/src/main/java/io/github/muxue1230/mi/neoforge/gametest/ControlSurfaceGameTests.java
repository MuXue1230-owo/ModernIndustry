package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.logic.FluidTankLogic;
import io.github.muxue1230.mi.machines.logic.PowerConversionLogic;
import io.github.muxue1230.mi.machines.logic.ProcessMachineLogic;
import io.github.muxue1230.mi.machines.power.BreakerBlock;
import io.github.muxue1230.mi.machines.power.GearboxBlock;
import io.github.muxue1230.mi.machines.transport.ConveyorBlock;
import io.github.muxue1230.mi.machines.transport.FunnelBlock;
import io.github.muxue1230.mi.machines.transport.RoboticArmBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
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
import static io.github.muxue1230.mi.neoforge.gametest.PlcGameTests.plc;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** M1 控制面补全：默认控制器（.sp / .heat / .auto / NEW_OFF）、保护整定值上限、断路器/齿轮箱/过滤/换流站入网。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ControlSurfaceGameTests {
    private ControlSurfaceGameTests() {}

    /** 砖砌熔炉恒温器：PLC 改 .sp 到 400 °C 后稳在 400 °C 附近；写 .heat := 0 接管并停热；写 -1 交还自动。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void processMachineSetpointAndManualHeat(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "brick_furnace", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -1, 0, 0);
        itemOut(h, ctrl, 1, 0, 0);
        form(h, be, "砖砌熔炉");
        be.setLabel("furnace");
        in.setItem(0, new ItemStack(MiItems.CRUSHED_IRON_ORE.get(), 4));
        in.setItem(1, new ItemStack(Items.COAL, 32));
        put(h, at(h, ctrl, F, 0, 0, -1), MiControl.DATA_CABLE.get().defaultBlockState());
        var p = plc(h, new BlockPos(4, 2, 1), """
                SCAN 2
                furnace.sp := 400
                [redstone > 0] -> (furnace.heat := 0)
                [redstone = 0] -> (furnace.heat := -1)
                """);
        var logic = (ProcessMachineLogic) be.logic();
        logic.setTemperature(Temperature.ofCelsius(370));
        h.runAfterDelay(100, () -> {
            double c = Temperature.toCelsius(logic.temperature());
            check(h, c >= 390 && c <= 410, "改 .sp=400 后炉温应稳在 400 °C 附近，实际 " + c);
            check(h, PlcBlock.PlcBlockEntity.dataPoint(be, "auto") == 1, "默认恒温器应处于 auto=1");
            put(h, h.absolutePos(new BlockPos(4, 2, 0)), Blocks.REDSTONE_BLOCK.defaultBlockState());
        });
        h.runAfterDelay(200, () -> {
            check(h, PlcBlock.PlcBlockEntity.dataPoint(be, "auto") == 0, "写 .heat=0 后应为 auto=0");
            double c = Temperature.toCelsius(logic.temperature());
            check(h, c < 395, "停热后应开始降温，实际 " + c + "，缺失 " + p.missing());
            put(h, h.absolutePos(new BlockPos(4, 2, 0)), Blocks.AIR.defaultBlockState());
        });
        h.runAfterDelay(240, () -> {
            check(h, PlcBlock.PlcBlockEntity.dataPoint(be, "auto") == 1, "写 .heat=-1 后应交还默认控制器");
            h.succeed();
        });
    }

    /** 服务端配置 controllers.defaultMode = NEW_OFF 时，新建成的砖砌熔炉默认交给外部（.auto=0），不自动加热。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void defaultModeNewOffPreventsAutoHeating(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "brick_furnace", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -1, 0, 0);
        itemOut(h, ctrl, 1, 0, 0);
        var prev = MiServerConfig.defaultControllerMode;
        MiServerConfig.defaultControllerMode = MiServerConfig.DefaultControllerMode.NEW_OFF;
        try {
            form(h, be, "砖砌熔炉");
        } finally {
            MiServerConfig.defaultControllerMode = prev;
        }
        in.setItem(0, new ItemStack(MiItems.CRUSHED_IRON_ORE.get(), 4));
        in.setItem(1, new ItemStack(Items.COAL, 16));
        h.runAfterDelay(60, () -> {
            var logic = (ProcessMachineLogic) be.logic();
            double c = Temperature.toCelsius(logic.temperature());
            check(h, PlcBlock.PlcBlockEntity.dataPoint(be, "auto") == 0, "NEW_OFF 下新设施应为 auto=0");
            check(h, c < 25, "NEW_OFF 下不应自动点火加热，实际炉温 " + c);
            check(h, in.getItem(1).getCount() == 16, "NEW_OFF 下不应消耗燃料煤");
            h.succeed();
        });
    }

    /** 储罐安全阀整定 .relief 上限受罐体耐压约束（无法关保护），写低整定值（5 bar）提前起跳泄放；.sp / .heat 可写。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void fluidTankReliefSetpointAndHeaterControl(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "fluid_tank", ctrl, F, new int[]{1});
        FluidPortBlockEntity in = fluidIn(h, ctrl, -1, 0, 0);
        fluidOut(h, ctrl, 1, 0, 0);
        put(h, at(h, ctrl, F, 0, -1, 0), MiBlocks.SAFETY_VALVE.get().defaultBlockState());
        form(h, be, "储罐");
        be.setLabel("tank");
        var logic = (FluidTankLogic) be.logic();
        check(h, logic.writeControl("RELIEF", 999), "写 .relief 应被接受并钳制");
        check(h, PlcBlock.PlcBlockEntity.dataPoint(be, "relief") <= 16.01, "安全阀整定不应超过罐体耐压 16 bar");
        check(h, logic.writeControl("RELIEF", 5), "写 .relief=5 bar 应成功");
        check(h, logic.writeControl("SP", 120), "写 .sp=120 应成功");
        check(h, logic.writeControl("HEAT", 50), "写 .heat=50 应成功");
        check(h, PlcBlock.PlcBlockEntity.dataPoint(be, "sp") == 120, ".sp 应回读 120");
        check(h, PlcBlock.PlcBlockEntity.dataPoint(be, "auto") == 0, "接管后 .auto 应为 0");
        in.tank().fill(new TemperedFluid(MiFluids.COMPRESSED_AIR.get(), 1000, Temperature.ofCelsius(25)).withPressure(Units.bar(10)), false);
        h.succeedWhen(() -> check(h, logic.vented() > 0, "10 bar 气体进入 5 bar 整定安全阀应泄放"));
    }

    /** 断路器、齿轮箱、漏斗/传送带/机械臂过滤通过数据网络由工厂中控读写控制。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void breakerGearboxAndLogisticsFilterOverNetwork(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos fcPos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, fcPos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        for (int x = 3; x <= 7; x++) put(h, h.absolutePos(new BlockPos(x, 1, 2)), MiControl.DATA_CABLE.get().defaultBlockState());

        BlockPos brkPos = h.absolutePos(new BlockPos(3, 1, 3));
        put(h, brkPos, MiControl.LV_BREAKER.get().defaultBlockState());
        var brk = (BreakerBlock.BreakerBlockEntity) level.getBlockEntity(brkPos);
        brk.setLabel("brk");

        BlockPos gbxPos = h.absolutePos(new BlockPos(4, 1, 3));
        put(h, gbxPos, MiPower.GEARBOX.get().defaultBlockState());
        var gbx = (GearboxBlock.GearboxBlockEntity) level.getBlockEntity(gbxPos);
        gbx.setLabel("gbx");

        BlockPos fnlPos = h.absolutePos(new BlockPos(5, 1, 3));
        put(h, fnlPos, MiTransport.FUNNEL.get().defaultBlockState());
        var fnl = (FunnelBlock.FunnelBlockEntity) level.getBlockEntity(fnlPos);
        fnl.setLabel("fnl");

        BlockPos cnvPos = h.absolutePos(new BlockPos(6, 1, 3));
        put(h, cnvPos, MiTransport.CONVEYOR.get().defaultBlockState());
        var cnv = (ConveyorBlock.ConveyorBlockEntity) level.getBlockEntity(cnvPos);
        cnv.setLabel("cnv");

        BlockPos armPos = h.absolutePos(new BlockPos(7, 1, 3));
        put(h, armPos, MiTransport.ROBOTIC_ARM.get().defaultBlockState());
        var arm = (RoboticArmBlock.ArmBlockEntity) level.getBlockEntity(armPos);
        arm.setLabel("arm");

        var fc = (PlcBlock.PlcBlockEntity) level.getBlockEntity(fcPos);
        PlcGameTests.equipStandard(fc);
        fc.setProgram("""
                SCAN 2
                item := CALL("mi:item_id", ITEM := "minecraft:iron_ingot")
                brk.setting := 1
                gbx.ratio := 2
                [redstone = 0] -> (brk.open := 1) (fnl.filter := item.ID) (cnv.filter := item.ID) (arm.filter := item.ID)
                [redstone > 0] -> (brk.close := 1) (fnl.filter := 0) (cnv.filter := 0) (arm.filter := 0)
                """);
        check(h, fc.buildError().isEmpty() && fc.program().errors().isEmpty(), "程序应无错误 " + fc.buildError());
        int ironId = BuiltInRegistries.ITEM.getId(Items.IRON_INGOT);

        h.runAfterDelay(30, () -> {
            check(h, level.getBlockState(brkPos).getValue(BreakerBlock.SETTING) == 1, "断路器整定应改为 1 档");
            check(h, level.getBlockState(brkPos).getValue(BreakerBlock.OPEN), "断路器应遥控分闸");
            check(h, brk.readControl("CLOSED") == 0 && brk.readControl("TRIPPED") == 0, "遥控分闸不应记为故障跳闸");
            check(h, gbx.ratio() == 0.5 && gbx.readControl("RATIO") == 2, "齿轮箱变比应切到 2 档 (×1/2)");
            check(h, fnl.readControl("FILTER") == ironId, "漏斗过滤应设为铁锭 ID=" + ironId);
            check(h, cnv.readControl("FILTER") == ironId, "传送带过滤应设为铁锭");
            check(h, arm.readControl("FILTER") == ironId, "机械臂过滤应设为铁锭");
            put(h, h.absolutePos(new BlockPos(1, 1, 2)), Blocks.REDSTONE_BLOCK.defaultBlockState());
        });
        h.runAfterDelay(60, () -> {
            check(h, !level.getBlockState(brkPos).getValue(BreakerBlock.OPEN) && brk.readControl("CLOSED") == 1, "断路器应遥控合闸");
            check(h, fnl.readControl("FILTER") == 0 && cnv.readControl("FILTER") == 0 && arm.readControl("FILTER") == 0, "写 0 应清空三者过滤");
            h.succeed();
        });
    }

    /** 直流换流站：PLC 写 .inverting 在整流 / 逆变间切换（包括从整流态切换）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 20)
    public static void hvdcConverterInvertingFromControlPoint(GameTestHelper h) {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("reversible", true);
        tag.putString("current_in", "ac");
        tag.putString("current_out", "dc");
        PowerConversionLogic logic = new PowerConversionLogic(tag);
        check(h, !logic.inverting() && logic.currentIn() == CurrentType.AC && logic.currentOut() == CurrentType.DC, "初始应为整流");
        check(h, logic.writeControl("INVERTING", 1), "整流态下也应允许写 INVERTING=1");
        check(h, logic.inverting() && logic.currentIn() == CurrentType.DC && logic.currentOut() == CurrentType.AC, "应切换为逆变");
        check(h, logic.writeControl("INVERTING", 0), "应允许切回整流");
        check(h, !logic.inverting() && logic.currentIn() == CurrentType.AC && logic.currentOut() == CurrentType.DC, "应恢复整流");
        h.succeed();
    }
}
