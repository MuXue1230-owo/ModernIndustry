package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** M5d：跨扫描后台任务（通用 CPU I 下 2000 格求和 + 中途 NBT 重载续跑 + RAM 任务数上限 + TIMEOUT 隔离）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcTaskGameTests {
    private PlcTaskGameTests() {}

    @GameTest(template = TEMPLATE, timeoutTicks = 240)
    public static void backgroundTaskSums2000AndResumesAfterNbtReload(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc); // ROM I, RAM I, CPU I (256)
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get())); // 4096 格、4 任务

        plc.writeProgramToRom("""
                SCAN 1
                VAR buf : ARRAY[0..1999] OF REAL; END_VAR
                TASK 盘点 : BACKGROUND ON go
                  sum := 0;
                  FOR i := 0 TO 1999 DO
                    buf[i] := 1;
                    sum := sum + buf[i];
                  END_FOR
                END_TASK
                """);
        check(h, plc.program().errors().isEmpty(), "程序应无错：" + plc.program().errors());
        plc.vm().memory().put("go", 1.0);

        boolean[] reloaded = {false};
        h.runAfterDelay(10, () -> {
            check(h, plc.fault() == null, "跨扫描任务运行中不应报故障：" + plc.fault());
            check(h, plc.vm().memory().getOrDefault("盘点.BUSY", 0.0) == 1.0, "10 tick 时后台任务应仍在运行中");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "tasks_used") == 1.0, ".tasks_used 应为 1");

            // 模拟中途存盘与重新读档
            var regs = h.getLevel().registryAccess();
            CompoundTag saved = plc.saveWithFullMetadata(regs);
            plc.vm().reset();
            plc.loadWithComponents(saved, regs);
            check(h, plc.vm().activeTaskCount() == 1, "重载 NBT 后挂起任务应恢复为 busy");
            reloaded[0] = true;
        });

        h.succeedWhen(() -> {
            check(h, reloaded[0], "等待中途重载完成");
            check(h, plc.fault() == null, "完成后应无故障：" + plc.fault());
            check(h, plc.vm().memory().getOrDefault("盘点.DONE", 0.0) == 1.0, "盘点.DONE 应置 1");
            check(h, plc.vm().memory().getOrDefault("sum", 0.0) == 2000.0,
                    "2000 格求和应为 2000，实际 " + plc.vm().memory().get("sum"));
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void taskCountLimitAndTimeoutFaultIsolation(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc); // RAM I: maxTasks = 1

        plc.writeProgramToRom("""
                SCAN 2
                hb := hb + 1;
                TASK t1 : BACKGROUND ON go1 TIMEOUT := 2
                  FOR i := 1 TO 1000 DO a := a + 1; END_FOR
                END_TASK
                TASK t2 : BACKGROUND ON go2
                  b := 7;
                END_TASK
                """);
        check(h, "mi.plc.fault.ram".equals(plc.fault()) && ReasonCode.HARDWARE.equals(plc.reasonCode()),
                "2 个后台任务在 RAM I(上限 1) 下应报内存不足，实际 " + plc.fault());

        // 换装 RAM II (上限 4) 后运行
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
        plc.setRunning(true);
        plc.vm().memory().put("go1", 1.0);
        plc.vm().memory().put("go2", 1.0);

        h.runAfterDelay(25, () -> {
            check(h, plc.fault() == null, "单个后台任务超时不应让整台 PLC 停机，实际 " + plc.fault());
            check(h, plc.vm().memory().getOrDefault("t1.FAULT", 0.0) == 1.0, "t1 应因 TIMEOUT 置 FAULT=1");
            check(h, plc.vm().memory().getOrDefault("t2.DONE", 0.0) == 1.0 && plc.vm().memory().getOrDefault("b", 0.0) == 7.0,
                    "t2 不受 t1 超时影响应正常完成");
            check(h, plc.vm().memory().getOrDefault("hb", 0.0) >= 5.0, "周期任务应持续运行");
            h.succeed();
        });
    }
}
