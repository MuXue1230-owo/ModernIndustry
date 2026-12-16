package io.github.muxue1230.mi.machines.control.plc;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** M5c：(* ... *) 块注释、自定义 FUNCTION / FUNCTION_BLOCK、显式帧栈递归与 STACK 故障、#@use 单元测试。 */
class PlcSubroutineTest {
    private static final PlcVm.Io NOP_IO = new PlcVm.Io() {
        @Override public double read(String device, String field) { return Double.NaN; }
        @Override public boolean write(String device, String field, double value) { return true; }
        @Override public PlcVm.CallStatus call(String command, Map<String, Object> args, Map<String, Object> state, Map<String, Double> out) {
            return PlcVm.CallStatus.FAILED;
        }
    };

    @Test
    void blockCommentsAndFunctionAndStatefulFunctionBlockWork() {
        String src = """
                (* 多行块注释：测试
                   (* 嵌套注释 *) 规格 §3.6.3 经典温控示例 *)
                FUNCTION 限幅 : REAL
                  VAR_INPUT x, lo, hi : REAL; END_VAR
                  限幅 := MIN(MAX(x, lo), hi);
                END_FUNCTION

                FUNCTION_BLOCK 恒温
                  VAR_INPUT pv, sp : REAL; END_VAR
                  VAR_OUTPUT heat : REAL; END_VAR
                  VAR 积分 : REAL; END_VAR
                  积分 := 限幅(积分 + (sp - pv) * 0.01, 0, 1);
                  heat := 限幅((sp - pv) * 0.05 + 积分, 0, 1);
                END_FUNCTION_BLOCK

                VAR 高炉A, 高炉B : 恒温; END_VAR
                高炉A(pv := 1490, sp := 1500);
                高炉B(pv := 1500, sp := 1500);
                outA := 高炉A.heat;
                outB := 高炉B.heat;
                (* 命名参数调用 FUNCTION *)
                clamped := 限幅(hi := 10, x := 25, lo := 0);
                """;
        PlcProgram p = PlcProgram.parse(src);
        assertTrue(p.errors().isEmpty(), "errors: " + p.errors());
        assertEquals(1, p.functions().size());
        assertEquals(1, p.functionBlocks().size());

        PlcVm vm = new PlcVm();
        vm.setInstructionLimit(512);
        vm.load(p);
        vm.scan(NOP_IO, 0.2);
        // 首次扫描: err=10 -> 积分=0.1, heat=min(10*0.05+0.1, 1)=0.6
        assertEquals(0.6, vm.memory().get("outA"), 1e-6);
        assertEquals(0.0, vm.memory().get("outB"), 1e-6);
        assertEquals(10.0, vm.memory().get("clamped"), 1e-6);

        // 第二次扫描: 高炉A 积分累加到 0.2 -> heat = 0.7，高炉B 保持 0（实例隔离）
        vm.scan(NOP_IO, 0.2);
        assertEquals(0.7, vm.memory().get("outA"), 1e-6);
        assertEquals(0.0, vm.memory().get("outB"), 1e-6);
    }

    @Test
    void ladderBoxCallsCustomFunctionBlock() {
        String src = """
                FUNCTION_BLOCK 累加
                  VAR_INPUT step : REAL; END_VAR
                  VAR_OUTPUT total : REAL; END_VAR
                  total := total + step;
                END_FUNCTION_BLOCK

                VAR acc : 累加; END_VAR
                [en] -> {FB acc step := 5}
                [en] -> {累加 acc2 step := 3}
                """;
        PlcProgram p = PlcProgram.parse(src);
        assertTrue(p.errors().isEmpty(), "errors: " + p.errors());

        PlcVm vm = new PlcVm();
        vm.load(p);
        vm.memory().put("en", 0.0);
        vm.scan(NOP_IO, 0.2);
        assertEquals(0.0, vm.memory().getOrDefault("acc.TOTAL", 0.0), 1e-6);
        assertEquals(0.0, vm.memory().getOrDefault("acc2.TOTAL", 0.0), 1e-6);

        vm.memory().put("en", 1.0);
        vm.scan(NOP_IO, 0.2);
        vm.scan(NOP_IO, 0.2);
        assertEquals(10.0, vm.memory().get("acc.TOTAL"), 1e-6);
        assertEquals(6.0, vm.memory().get("acc2.TOTAL"), 1e-6);
    }

    @Test
    void recursiveFunctionUsesExplicitFrameStackAndTriggersStackFault() {
        String src = """
                FUNCTION fact : REAL
                  VAR_INPUT n : REAL; END_VAR
                  IF n <= 1 THEN
                    fact := 1;
                  ELSE
                    fact := n * fact(n - 1);
                  END_IF
                END_FUNCTION

                res := fact(arg);
                """;
        PlcProgram p = PlcProgram.parse(src);
        assertTrue(p.errors().isEmpty(), "errors: " + p.errors());

        PlcVm vm = new PlcVm();
        vm.setInstructionLimit(2048);
        vm.setRamLimits(512, 8); // RAM I: maxCallDepth = 8
        vm.load(p);

        vm.memory().put("arg", 5.0);
        vm.scan(NOP_IO, 0.2);
        assertFalse(vm.stackFault());
        assertFalse(vm.watchdogTripped());
        assertEquals(120.0, vm.memory().get("res"), 1e-6);

        // 深度 12 超过 RAM I 的 8 层上限 -> 触发显式 STACK 故障而非 Java StackOverflowError
        vm.memory().put("arg", 12.0);
        vm.scan(NOP_IO, 0.2);
        assertTrue(vm.stackFault(), "depth 12 should trigger stackFault under maxCallDepth=8");

        // 换 RAM II（maxCallDepth=32）后成功算出 10! = 3628800
        vm.setRamLimits(4096, 32);
        vm.memory().put("arg", 10.0);
        vm.scan(NOP_IO, 0.2);
        assertFalse(vm.stackFault());
        assertEquals(3628800.0, vm.memory().get("res"), 1e-6);
    }

    @Test
    void externalLibraryRomDoesNotAddToMainRomCost() {
        String lib = """
                FUNCTION doubleIt : REAL
                  VAR_INPUT x : REAL; END_VAR
                  doubleIt := x * 2;
                END_FUNCTION
                """;
        String main = """
                #!MI-PLC 1
                #@use math_lib
                y := doubleIt(21);
                """;
        PlcProgram inlined = PlcProgram.parse(main, ref -> new PlcProgram.LibrarySource(lib, false));
        PlcProgram external = PlcProgram.parse(main, ref -> new PlcProgram.LibrarySource(lib, true));
        assertTrue(inlined.errors().isEmpty() && external.errors().isEmpty());
        assertTrue(external.usesExternalRom());
        assertTrue(external.cost() < inlined.cost(), "库 ROM 定义不应计入主 ROM：ext=" + external.cost() + " inl=" + inlined.cost());

        PlcVm vm = new PlcVm();
        vm.load(external);
        vm.scan(NOP_IO, 0.2);
        assertEquals(42.0, vm.memory().get("y"), 1e-6);
    }
}
