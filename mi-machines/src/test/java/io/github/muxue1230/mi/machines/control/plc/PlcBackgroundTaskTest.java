package io.github.muxue1230.mi.machines.control.plc;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** M5d：跨扫描后台任务（ON / CONTINUOUS / YIELD / START / STOP / TIMEOUT / 轮转调度 / NBT 续跑与哈希复位）单元测试。 */
class PlcBackgroundTaskTest {
    private static final PlcVm.Io NOP_IO = new PlcVm.Io() {
        @Override public double read(String device, String field) { return Double.NaN; }
        @Override public boolean write(String device, String field, double value) { return true; }
        @Override public PlcVm.CallStatus call(String command, Map<String, Object> args, Map<String, Object> state, Map<String, Double> out) {
            return PlcVm.CallStatus.FAILED;
        }
    };

    private static final String SUM_2000_PROG = """
            VAR 仓库 : ARRAY[0..1999] OF REAL; END_VAR
            tick_cnt := tick_cnt + 1;
            TASK 库存盘点 : BACKGROUND ON 开始盘点
              总数 := 0;
              FOR i := 0 TO 1999 DO
                总数 := 总数 + 仓库[i];
              END_FOR
            END_TASK
            """;

    @Test
    void sums2000ElementsAcrossScansWithoutWatchdogAndSurvivesNbtReload() {
        PlcProgram p = PlcProgram.parse(SUM_2000_PROG);
        assertTrue(p.errors().isEmpty(), "errors: " + p.errors());

        PlcVm vm = new PlcVm();
        vm.setInstructionLimit(256); // 通用 CPU I 预算
        vm.setRamLimits(4096, 32);
        vm.load(p);
        // 用一段初始化或直接写入数组：仓库[k] = k，总和 = 1999 * 2000 / 2 = 1_999_000
        String initSrc = """
                VAR 仓库 : ARRAY[0..1999] OF REAL; END_VAR
                TASK init : BACKGROUND ON go
                  FOR i := 0 TO 1999 DO 仓库[i] := i; END_FOR
                END_TASK
                """;
        PlcProgram pInit = PlcProgram.parse(initSrc);
        PlcVm filler = new PlcVm();
        filler.setInstructionLimit(256);
        filler.setRamLimits(4096, 32);
        filler.load(pInit);
        filler.memory().put("go", 1.0);
        for (int s = 0; s < 200 && filler.memory().getOrDefault("init.DONE", 0.0) < 0.5; s++) {
            filler.scan(NOP_IO, 0.2);
        }
        assertEquals(1.0, filler.memory().get("init.DONE"));
        CompoundTag filledArrays = filler.saveArrays();

        vm.loadArrays(filledArrays);
        vm.memory().put("开始盘点", 1.0);

        // 跑 5 次扫描后应处于挂起中（busy=1, done=0）
        for (int s = 0; s < 5; s++) {
            vm.scan(NOP_IO, 0.2);
            assertFalse(vm.watchdogTripped(), "后台任务不应触发看门狗");
            assertTrue(vm.lastUsed() <= 265, "每扫描实际开销应受限于预算，实际 " + vm.lastUsed());
        }
        assertEquals(1.0, vm.memory().get("库存盘点.BUSY"), "5 次扫描后应仍在跨扫描运行中");
        assertEquals(0.0, vm.memory().get("库存盘点.DONE"));
        assertEquals(1, vm.activeTaskCount());

        // 中途存盘并读档到全新的 PlcVm
        CompoundTag savedMem = new CompoundTag();
        vm.memory().forEach(savedMem::putDouble);
        CompoundTag savedArrays = vm.saveArrays();
        CompoundTag savedTasks = vm.saveTaskStates();

        PlcVm vm2 = new PlcVm();
        vm2.setInstructionLimit(256);
        vm2.setRamLimits(4096, 32);
        vm2.load(p);
        for (String k : savedMem.getAllKeys()) vm2.memory().put(k, savedMem.getDouble(k));
        vm2.loadArrays(savedArrays);
        vm2.loadTaskStates(savedTasks);
        assertEquals(1, vm2.activeTaskCount(), "读档后挂起任务应仍为 busy");

        // 继续扫描直到完成
        for (int s = 0; s < 200 && vm2.memory().getOrDefault("库存盘点.DONE", 0.0) < 0.5; s++) {
            vm2.scan(NOP_IO, 0.2);
            assertFalse(vm2.watchdogTripped());
        }
        assertEquals(1.0, vm2.memory().get("库存盘点.DONE"));
        assertEquals(0.0, vm2.memory().get("库存盘点.BUSY"));
        assertEquals(1_999_000.0, vm2.memory().get("总数"), 1e-3);
        assertTrue(vm2.memory().get("库存盘点.SCANS") > 10, "应跨多次扫描完成");

        // 程序被修改（哈希变化）时，加载旧任务 NBT 应自动复位
        PlcProgram pModified = PlcProgram.parse(SUM_2000_PROG + "\nextra := 1;\n");
        PlcVm vm3 = new PlcVm();
        vm3.load(pModified);
        vm3.loadTaskStates(savedTasks);
        assertEquals(0, vm3.activeTaskCount(), "程序哈希变化后应复位所有后台任务");
        assertEquals(0.0, vm3.memory().get("库存盘点.BUSY"));
    }

    @Test
    void yieldStartStopAndTimeoutIsolateFaultFromCyclicTask() {
        String src = """
                heartbeat := heartbeat + 1;
                IF cmd_stop > 0 THEN STOP(worker); END_IF
                IF cmd_start > 0 THEN START(worker); END_IF
                TASK worker : BACKGROUND CONTINUOUS
                  step_a := step_a + 1;
                  YIELD;
                  step_b := step_b + 1;
                END_TASK
                TASK slow : BACKGROUND ON trigger_slow TIMEOUT := 2
                  FOR i := 1 TO 1000 DO
                    acc := acc + 1;
                  END_FOR
                END_TASK
                """;
        PlcProgram p = PlcProgram.parse(src);
        assertTrue(p.errors().isEmpty(), "errors: " + p.errors());

        PlcVm vm = new PlcVm();
        vm.setInstructionLimit(128);
        vm.load(p);

        // Scan 1: worker runs step_a then YIELD -> step_b still 0!
        vm.scan(NOP_IO, 0.2);
        assertEquals(1.0, vm.memory().get("step_a"));
        assertEquals(0.0, vm.memory().getOrDefault("step_b", 0.0));

        // Scan 2: worker resumes after YIELD -> step_b becomes 1!
        vm.scan(NOP_IO, 0.2);
        assertEquals(1.0, vm.memory().get("step_b"));

        // STOP(worker) pauses continuous task
        vm.memory().put("cmd_stop", 1.0);
        vm.scan(NOP_IO, 0.2);
        double frozenA = vm.memory().get("step_a");
        vm.memory().put("cmd_stop", 0.0);
        vm.scan(NOP_IO, 0.2);
        assertEquals(frozenA, vm.memory().get("step_a"), "STOP(worker) 后不应继续推进");

        // Trigger slow task with TIMEOUT := 2 -> after 3 scans slow.FAULT == 1, heartbeat still ticking!
        vm.memory().put("trigger_slow", 1.0);
        for (int s = 0; s < 4; s++) vm.scan(NOP_IO, 0.2);
        assertEquals(1.0, vm.memory().get("slow.FAULT"), "超时后应仅置 slow.FAULT=1");
        assertEquals(0.0, vm.memory().get("slow.BUSY"));
        assertFalse(vm.watchdogTripped(), "后台任务超时不应触发整机看门狗");
        assertEquals(8.0, vm.memory().get("heartbeat"), "周期任务应照常每扫描递增");
    }
}
