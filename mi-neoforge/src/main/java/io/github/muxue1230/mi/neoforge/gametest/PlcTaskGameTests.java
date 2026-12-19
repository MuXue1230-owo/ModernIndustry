package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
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
        PlcGameTests.equipStandard(plc); // ROM I, RAM I, RISC I
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get())); // 64 KiB、4 任务
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));

        check(h, plc.writeProgramToRom("""
                SCAN 1
                VAR buf : ARRAY[0..1999] OF INT; sum, i : INT; END_VAR
                TASK 盘点 : BACKGROUND ON go
                  sum := 0;
                  FOR i := 0 TO 1999 DO
                    buf[i] := 1;
                    sum := sum + buf[i];
                  END_FOR
                END_TASK
                """), "后台程序烧录失败 " + plc.buildError());
        // One real PLC step per game tick. Test the guest checkpoint independently of host worker deadlines.
        plc.setRunning(false);
        check(h, plc.program().errors().isEmpty(), "程序应无错：" + plc.program().errors());
        check(h, plc.force("go", 1.0), "触发输入 go");
        sumStep(h, plc, 1);
    }

    private static void sumStep(GameTestHelper h, PlcBlock.PlcBlockEntity plc, int n) {
        long before = plc.scans();
        check(h, plc.step(h.getLevel()) && plc.scans() == before + 1 && plc.fault() == null,
                "后台任务第 " + n + " 次扫描失败 " + plc.bootFault());
        double sum = plc.variables().getOrDefault("sum", -1.0);
        if (n == 10) {
            check(h, plc.variables().getOrDefault("盘点.BUSY", 0.0) == 1.0 && sum > 0 && sum < 2000,
                    "保存时任务应仍在运行，部分和 " + sum);
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "tasks_used") == 1.0, ".tasks_used 应为 1");
            var regs = h.getLevel().registryAccess();
            plc.setRunning(true);
            CompoundTag saved = plc.saveWithFullMetadata(regs);
            plc.setRunning(false);
            plc.loadWithComponents(saved, regs);
            check(h, plc.running() && plc.activeTaskCount() == 1 && plc.variables().getOrDefault("sum", -1.0) == sum,
                    "读档应恢复 RUN、挂起的任务和部分和 " + sum);
            plc.setRunning(false);
        }
        if (plc.variables().getOrDefault("盘点.DONE", 0.0) == 1.0) {
            check(h, n > 10 && sum == 2000.0 && plc.activeTaskCount() == 0,
                    "重载后 2000 格求和应为 2000，实际 " + sum + "，扫描数 " + n);
            h.succeed();
            return;
        }
        h.runAfterDelay(1, () -> sumStep(h, plc, n + 1));
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void taskCountLimitAndTimeoutFaultIsolation(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc); // RAM I: maxTasks = 1

        String tasks = """
                SCAN 2
                hb := hb + 1;
                TASK t1 : BACKGROUND ON go1 TIMEOUT := 2
                  FOR i := 1 TO 1000 DO a := a + 1; END_FOR
                END_TASK
                TASK t2 : BACKGROUND ON go2
                  b := 7;
                END_TASK
                """;
        check(h, !plc.writeProgramToRom(tasks) && plc.buildError().contains("POST_06") && plc.romUsed() == 0,
                "RAM I 不允许两个任务且烧录失败不得改写 ROM " + plc.buildError());
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
        check(h, plc.writeProgramToRom(tasks), "RAM II 应可烧录 " + plc.buildError());
        plc.setRunning(true);
        check(h, plc.force("go1", 1.0) && plc.force("go2", 1.0), "两条触发输入");

        h.runAfterDelay(25, () -> {
            check(h, plc.fault() == null, "单个后台任务超时不应让整台 PLC 停机，实际 " + plc.fault());
            check(h, plc.variables().getOrDefault("t1.FAULT", 0.0) == 1.0, "t1 应因 TIMEOUT 置 FAULT=1");
            check(h, plc.variables().getOrDefault("t2.DONE", 0.0) == 1.0 && plc.variables().getOrDefault("b", 0.0) == 7.0,
                    "t2 不受 t1 超时影响应正常完成");
            check(h, plc.variables().getOrDefault("hb", 0.0) >= 5.0, "周期任务应持续运行");
            h.succeed();
        });
    }
}
