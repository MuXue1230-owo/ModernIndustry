package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.machine.MachineStatus;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.reason;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 阶段 4d：可编程控制器。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcGameTests {
    private PlcGameTests() {}

    /** 为测试 PLC / 工厂中控装入标准 ROM/RAM/CPU 并预充 LV 缓冲电量。 */
    static void equipStandard(PlcBlock.PlcBlockEntity p) {
        p.setItem(p.mainRomSlot(), new ItemStack(p.central() ? MiItems.ROM_2.get() : MiItems.ROM_1.get()));
        p.setItem(p.ramSlot1(), new ItemStack(p.central() ? MiItems.RAM_2.get() : MiItems.RAM_1.get()));
        p.setItem(p.cpuSlot(), new ItemStack(MiItems.CPU_1.get()));
        p.accept(20_000, 0);
    }

    static PlcBlock.PlcBlockEntity plc(GameTestHelper h, BlockPos rel, String program) {
        put(h, h.absolutePos(rel), MiControl.PLC.get().defaultBlockState());
        var p = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(rel));
        equipStandard(p);
        check(h, p.writeProgramToRom(program), "PLC 烧录失败 " + p.buildError());
        check(h, p.program().errors().isEmpty(), "程序应无错误：" + p.program().errors());
        return p;
    }

    /** 功能块图 + 梯形图：超温 1 秒（TON）后关阀、输出红石；程序图能生成。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void plcDelaysValveTripWithTimer(GameTestHelper h) {
        var level = h.getLevel();
        FluidPortBlockEntity port = place(h, h.absolutePos(new BlockPos(5, 1, 1)), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        port.tank().fill(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(90)), false);
        put(h, h.absolutePos(new BlockPos(4, 1, 1)), MiControl.TEMPERATURE_SENSOR.get().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.EAST));
        put(h, h.absolutePos(new BlockPos(3, 1, 1)), MiControl.DATA_CABLE.get().defaultBlockState());
        put(h, h.absolutePos(new BlockPos(2, 1, 1)), MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos valvePos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, valvePos, MiLogistics.VALVE.get().defaultBlockState());
        var valve = (io.github.muxue1230.mi.logistics.pipe.ValveBlock.ValveBlockEntity) level.getBlockEntity(valvePos);
        valve.setLabel("inlet");
        valve.setOpening(100);
        var p = plc(h, new BlockPos(1, 1, 1), """
                SCAN 2
                过热 := TON(IN := temperature > 80, PT := 1s)
                [过热.Q] -> (inlet.open := 0) (SIGNAL 15)
                [/过热.Q] -> (inlet.open := 100) (SIGNAL 0)
                """);
        var w = new io.github.muxue1230.mi.core.gui.GuiWriter(level.registryAccess());
        p.writeGui(w);
        check(h, w.build().toString().contains("diagram"), "界面应带程序图");
        h.runAfterDelay(10, () -> check(h, valve.opening() == 100, "延时未到不应关阀"));
        h.runAfterDelay(40, () -> {
            check(h, valve.opening() == 0, "超温 1 秒后应关阀，实际 " + valve.opening() + "，缺 " + p.missing());
            check(h, p.signal() == 15, "应输出 15 级红石");
            h.succeed();
        });
    }

    /** 顺序功能图：红石到来进「运行」步开机，撤掉回「停机」步停机。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void plcSequenceStartsAndStopsMachine(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity be = build(h, "fluid_tank", ctrl, F, new int[]{1});
        fluidIn(h, ctrl, -1, 0, 0);
        fluidOut(h, ctrl, 1, 0, 0);
        form(h, be, "储罐");
        be.setLabel("tank");
        put(h, at(h, ctrl, F, 0, 0, -1), MiControl.DATA_CABLE.get().defaultBlockState());
        var p = plc(h, new BlockPos(4, 2, 1), """
                STEP 停机 INITIAL : STOP tank
                STEP 运行 : START tank
                TRANS 停机 -> 运行 : redstone > 0
                TRANS 运行 -> 停机 : redstone = 0
                """);
        BlockPos rs = h.absolutePos(new BlockPos(4, 2, 0));
        h.runAfterDelay(20, () -> {
            check(h, be.machine().status() == MachineStatus.OFF, "初始步应停机，实际 " + reason(be));
            put(h, rs, Blocks.REDSTONE_BLOCK.defaultBlockState());
        });
        h.runAfterDelay(40, () -> {
            check(h, be.machine().status() != MachineStatus.OFF, "红石到来应进运行步开机，活动步 " + p.variables());
            put(h, rs, Blocks.AIR.defaultBlockState());
        });
        h.runAfterDelay(60, () -> {
            check(h, be.machine().status() == MachineStatus.OFF, "撤掉红石应回停机步");
            h.succeed();
        });
    }
}
