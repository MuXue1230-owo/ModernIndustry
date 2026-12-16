package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.transport.ConveyorBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** PLC 调试（主规格 8.2）：停机单步扫描、强制变量。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcDebugGameTests {
    private PlcDebugGameTests() {}

    /** 停机时程序不跑；按一次单步扫描一遍；强制红石输入后单步，传送带被 PLC 开起来；解除后再单步又停。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void plcSingleStepsWithForcedInput(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos beltPos = h.absolutePos(new BlockPos(3, 1, 1));
        put(h, beltPos, MiTransport.CONVEYOR.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        var belt = (ConveyorBlock.ConveyorBlockEntity) level.getBlockEntity(beltPos);
        belt.setLabel("带1");
        put(h, h.absolutePos(new BlockPos(3, 1, 2)), MiControl.DATA_CABLE.get().defaultBlockState());
        put(h, h.absolutePos(new BlockPos(2, 1, 2)), MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos plcPos = h.absolutePos(new BlockPos(1, 1, 2));
        put(h, plcPos, MiControl.PLC.get().defaultBlockState());
        var p = (PlcBlock.PlcBlockEntity) level.getBlockEntity(plcPos);
        PlcGameTests.equipStandard(p);
        p.setProgram("SCAN 2\n[redstone] -> (带1.run := 1)\n[/redstone] -> (带1.run := 0)\n计数 := 计数 + 1");
        check(h, p.program().errors().isEmpty(), "程序应无错误：" + p.program().errors());
        p.setRunning(false);
        long before = p.scans();
        h.runAfterDelay(20, () -> {
            check(h, p.scans() == before, "停机时不应扫描，扫了 " + (p.scans() - before) + " 次");
            check(h, p.step(level), "停机时单步应执行");
            check(h, p.scans() == before + 1, "单步应正好扫描一次");
            check(h, p.vm().memory().getOrDefault("计数", 0.0) == 1, "单步一次计数应为 1");
            check(h, belt.readControl("RUN") == 0, "没有红石时应停带");
            check(h, p.forceCommand("redstone=TRUE"), "强制命令应能识别");
            check(h, p.step(level), "第二次单步应执行");
            check(h, belt.readControl("RUN") == 1, "强制红石输入后单步应开带，缺 " + p.vm().missing());
            check(h, p.forceCommand("计数=10"), "强制内存变量");
            p.step(level);
            check(h, p.vm().memory().get("计数") == 10, "强制的计数不应被程序改写");
            check(h, p.forceCommand("-redstone") && p.forceCommand("-计数"), "解除强制");
            p.step(level);
            check(h, belt.readControl("RUN") == 0, "解除后单步应停带");
            check(h, p.vm().memory().get("计数") == 11, "解除后照常计数");
            p.setRunning(true);
            check(h, !p.step(level), "运行中单步不应动作");
            h.succeed();
        });
    }
}
