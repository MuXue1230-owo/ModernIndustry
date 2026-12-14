package io.github.muxue1230.mi.machines.control.plc;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlcVmTest {
    /** 假设备：读数表 + 写入记录。 */
    static final class FakeIo implements PlcVm.Io {
        final Map<String, Double> values = new HashMap<>();
        final Map<String, Double> writes = new HashMap<>();
        int pendingLeft;

        @Override
        public double read(String device, String field) {
            return values.getOrDefault(field == null ? device : device + "." + field, Double.NaN);
        }

        @Override
        public boolean write(String device, String field, double value) {
            writes.put(device + "." + field, value);
            return device.isEmpty() || values.containsKey(device);
        }

        @Override
        public PlcVm.CallStatus call(String command, Map<String, Object> args, Map<String, Object> state, Map<String, Double> out) {
            if (!command.equals("test:double")) return PlcVm.CallStatus.FAILED;
            if (pendingLeft-- > 0) return PlcVm.CallStatus.PENDING;
            out.put("RESULT", ((Double) args.get("x")) * 2);
            return PlcVm.CallStatus.DONE;
        }
    }

    static PlcVm vm(String src) {
        PlcProgram p = PlcProgram.parse(src);
        assertTrue(p.errors().isEmpty(), () -> "解析错误：" + p.errors());
        PlcVm vm = new PlcVm();
        vm.load(p);
        return vm;
    }

    @Test
    void sealInRungLatchesUntilStop() {
        PlcVm vm = vm("([启动] | [运行]) [/停止] -> (运行) (泵.run)");
        FakeIo io = new FakeIo();
        io.values.put("启动", 1.0);
        io.values.put("停止", 0.0);
        io.values.put("泵", 0.0);
        vm.scan(io, 0.2);
        assertEquals(1.0, vm.memory().get("运行"));
        assertEquals(1.0, io.writes.get("泵.RUN"));
        io.values.put("启动", 0.0);
        vm.scan(io, 0.2);
        assertEquals(1.0, vm.memory().get("运行"), "自锁");
        io.values.put("停止", 1.0);
        vm.scan(io, 0.2);
        assertEquals(0.0, vm.memory().get("运行"));
        assertEquals(0.0, io.writes.get("泵.RUN"));
    }

    @Test
    void tonDelaysAndResets() {
        PlcVm vm = vm("[罐.level < 1000] -> {TON 延时 PT := 1s}\n[延时.Q] -> (补水)");
        FakeIo io = new FakeIo();
        io.values.put("罐.LEVEL", 500.0);
        for (int i = 0; i < 4; i++) vm.scan(io, 0.2);
        assertEquals(0.0, vm.memory().get("补水"));
        vm.scan(io, 0.2);
        assertEquals(1.0, vm.memory().get("补水"), "满 1 秒后输出");
        io.values.put("罐.LEVEL", 2000.0);
        vm.scan(io, 0.2);
        assertEquals(0.0, vm.memory().get("补水"));
        assertEquals(0.0, vm.memory().get("延时.ET"));
    }

    @Test
    void counterAndEdges() {
        PlcVm vm = vm("计数 := CTU(CU := 按钮, R := 复位, PV := 3)\n满 := 计数.Q");
        FakeIo io = new FakeIo();
        io.values.put("复位", 0.0);
        for (int i = 0; i < 3; i++) {
            io.values.put("按钮", 1.0);
            vm.scan(io, 0.2);
            vm.scan(io, 0.2); // 按住不算第二次
            io.values.put("按钮", 0.0);
            vm.scan(io, 0.2);
        }
        assertEquals(3.0, vm.memory().get("计数.CV"));
        assertEquals(1.0, vm.memory().get("满"));
        io.values.put("复位", 1.0);
        vm.scan(io, 0.2);
        assertEquals(0.0, vm.memory().get("计数.CV"));
    }

    @Test
    void pidDrivesFirstOrderPlantToSetpoint() {
        PlcVm vm = vm("温控 := PID(PV := 炉温, SP := 300, KP := 0.5, KI := 0.2)\n燃料.open := 温控.OUT");
        FakeIo io = new FakeIo();
        io.values.put("燃料", 0.0);
        double temp = 20;
        for (int i = 0; i < 4000; i++) {
            io.values.put("炉温", temp);
            vm.scan(io, 0.2);
            double u = io.writes.getOrDefault("燃料.OPEN", 0.0);
            temp += (20 + u * 5 - temp) * 0.02; // 开度 100% 时稳态 520 °C
        }
        assertEquals(300, temp, 2.0);
    }

    @Test
    void sfcStepsThroughSequenceAndResetsActions() {
        PlcVm vm = vm("""
                STEP 进料 INITIAL : 进料阀.open := 100
                STEP 加热 : 加热器.run := 1
                TRANS 进料 -> 加热 : 罐 >= 8000
                TRANS 加热 -> 进料 : 加热.T >= 1s
                """);
        FakeIo io = new FakeIo();
        io.values.put("罐", 0.0);
        io.values.put("进料阀", 0.0);
        io.values.put("加热器", 0.0);
        vm.scan(io, 0.2);
        assertEquals(100.0, io.writes.get("进料阀.OPEN"));
        io.values.put("罐", 9000.0);
        vm.scan(io, 0.2);
        assertEquals(0.0, io.writes.get("进料阀.OPEN"), "离开步时非保持动作复位");
        assertEquals(1.0, io.writes.get("加热器.RUN"));
        assertEquals(1.0, vm.memory().get("加热.X"));
        io.values.put("罐", 0.0);
        for (int i = 0; i < 6; i++) vm.scan(io, 0.2);
        assertEquals(1.0, vm.memory().get("进料.X"));
        assertEquals(0.0, io.writes.get("加热器.RUN"));
    }

    @Test
    void alarmLatchesUntilAcknowledgedAndCleared() {
        PlcVm vm = vm("故障 := ALARM(IN := 温度 > 450, ACK := 确认)");
        FakeIo io = new FakeIo();
        io.values.put("确认", 0.0);
        io.values.put("温度", 500.0);
        vm.scan(io, 0.2);
        io.values.put("温度", 300.0);
        vm.scan(io, 0.2);
        assertEquals(1.0, vm.memory().get("故障.Q"), "条件消失后仍保持");
        assertEquals(1.0, vm.memory().get("故障.UNACK"));
        io.values.put("确认", 1.0);
        vm.scan(io, 0.2);
        assertEquals(0.0, vm.memory().get("故障.Q"));
    }

    @Test
    void callRunsAcrossScans() {
        PlcVm vm = vm("查询 := CALL(\"test:double\", x := 21)");
        FakeIo io = new FakeIo();
        io.pendingLeft = 2;
        vm.scan(io, 0.2);
        assertEquals(1.0, vm.memory().get("查询.BUSY"));
        vm.scan(io, 0.2);
        vm.scan(io, 0.2);
        assertEquals(1.0, vm.memory().get("查询.DONE"));
        assertEquals(42.0, vm.memory().get("查询.RESULT"));
    }

    @Test
    void functionsAndMissingDevices() {
        PlcVm vm = vm("x := LIMIT(0, a * 2 + 1, 10)\ny := MUX(2, 5, 6, 7)\nz := SCALE(50, 0, 100, 4, 20)\nw := 不存在");
        FakeIo io = new FakeIo();
        io.values.put("a", 7.0);
        vm.scan(io, 0.2);
        assertEquals(10.0, vm.memory().get("x"));
        assertEquals(7.0, vm.memory().get("y"));
        assertEquals(12.0, vm.memory().get("z"));
        assertTrue(vm.missing().contains("不存在"));
    }

    @Test
    void parseErrorsAndDirectives() {
        PlcProgram p = PlcProgram.parse("SCAN 2\n[a] -> \nx := TON(IN := 1)\ny := FOO(1)\n# 注释\nVAR k := 5");
        assertEquals(2, p.scanTicks());
        assertEquals(2, p.errors().size(), () -> p.errors().toString());
        assertEquals(5.0, p.initialValues().get("k"));
        assertFalse(p.networks().isEmpty());
        assertTrue(PlcProgram.parse("STEP a : x := 1").errors().stream().anyMatch(e -> e.message().contains("need_initial")));
    }

    @Test
    void parsesCallBoxesAndDataCommands() {
        PlcProgram p = PlcProgram.parse("""
                SCAN 4
                单 := CALL("mi:order_read", INDEX := 0)
                配 := CALL("mi:recipe_query", ITEM := 单.ITEM, RECIPE := 0)
                库 := CALL("mi:inventory_count", DEVICE := "原料仓", ITEM := "minecraft:raw_iron")
                [P 开工] [库.AVAILABLE >= 8] -> {CALL 派单 CMD := "mi:dispatch" DEVICE := "破碎机" RECIPE := 0 QTY := 4}
                """);
        assertTrue(p.errors().isEmpty(), () -> "README 示例应能解析：" + p.errors());
    }

    // ---------------- 结构化文本（ST） ----------------

    @Test
    void stIfElsifElse() {
        PlcVm vm = vm("""
                IF 罐.level < 1000 THEN
                    档 := 1;
                ELSIF 罐.level < 5000 THEN
                    档 := 2;
                ELSE
                    档 := 3;
                    泵.run := 0;
                END_IF
                """);
        FakeIo io = new FakeIo();
        io.values.put("泵", 0.0);
        for (double[] c : new double[][]{{500, 1}, {3000, 2}, {9000, 3}}) {
            io.values.put("罐.LEVEL", c[0]);
            vm.scan(io, 0.2);
            assertEquals(c[1], vm.memory().get("档"), "液位 " + c[0]);
        }
        assertEquals(0.0, io.writes.get("泵.RUN"));
    }

    @Test
    void stCaseWithRangesAndElse() {
        PlcVm vm = vm("""
                CASE 模式 OF
                    0: 速度 := 0;
                    1, 2: 速度 := 50;
                    3..5: 速度 := 100;
                ELSE
                    速度 := -1;
                END_CASE
                """);
        FakeIo io = new FakeIo();
        for (double[] c : new double[][]{{0, 0}, {2, 50}, {4, 100}, {9, -1}}) {
            vm.memory().put("模式", c[0]);
            vm.scan(io, 0.2);
            assertEquals(c[1], vm.memory().get("速度"), "模式 " + c[0]);
        }
    }

    @Test
    void stLoopsAndExit() {
        PlcVm vm = vm("""
                VAR 和, 积, n, k
                和 := 0
                FOR i := 1 TO 10 DO 和 := 和 + i; END_FOR
                积 := 1
                FOR j := 5 TO 1 BY -1 DO
                    积 := 积 * j;
                END_FOR
                n := 0
                WHILE n < 100 DO
                    n := n + 7;
                    IF n > 30 THEN EXIT; END_IF
                END_WHILE
                k := 0
                REPEAT k := k + 1; UNTIL k >= 3 END_REPEAT
                """);
        vm.scan(new FakeIo(), 0.2);
        assertEquals(55.0, vm.memory().get("和"));
        assertEquals(120.0, vm.memory().get("积"));
        assertEquals(35.0, vm.memory().get("n"), "EXIT 跳出 WHILE");
        assertEquals(3.0, vm.memory().get("k"));
        assertFalse(vm.watchdogTripped());
    }

    @Test
    void stWatchdogStopsRunawayLoop() {
        PlcVm vm = vm("x := 0\nWHILE TRUE DO x := x + 1; END_WHILE\ny := 1");
        vm.scan(new FakeIo(), 0.2);
        assertTrue(vm.watchdogTripped());
        assertTrue(vm.memory().get("x") < PlcProgram.MAX_INSTRUCTIONS, "预算内就停");
        assertEquals(null, vm.memory().get("y"), "看门狗中止本次扫描");
    }

    @Test
    void stMixesWithLadderAndReportsErrors() {
        PlcVm vm = vm("[启动] -> (运行)\nIF 运行 THEN 泵.run := 1; ELSE 泵.run := 0; END_IF");
        FakeIo io = new FakeIo();
        io.values.put("启动", 1.0);
        io.values.put("泵", 0.0);
        vm.scan(io, 0.2);
        assertEquals(1.0, io.writes.get("泵.RUN"));
        assertTrue(PlcProgram.parse("IF a THEN\nx := 1").errors().stream().anyMatch(e -> e.message().contains("st_unclosed")));
        assertTrue(PlcProgram.parse("END_IF").errors().stream().anyMatch(e -> e.message().contains("st_unexpected")));
        assertTrue(PlcProgram.parse("EXIT").errors().stream().anyMatch(e -> e.message().contains("st_exit")));
        assertTrue(PlcProgram.parse("CASE a OF\nx := 1\nEND_CASE").errors().stream().anyMatch(e -> e.message().contains("st_case_label")));
        assertTrue(PlcProgram.parse("x := 2.5 + .5").errors().isEmpty(), "小数照常解析");
    }

    @Test
    void stArraysFillAndSum() {
        PlcVm vm = vm("""
                FOR i := 0 TO 7 DO
                    产量[i] := i * 10;
                END_FOR
                合计 := 0;
                FOR i := 0 TO 7 DO
                    合计 := 合计 + 产量[i];
                END_FOR
                末 := 产量[3 + 4];
                """);
        FakeIo io = new FakeIo();
        vm.scan(io, 0.2);
        assertFalse(vm.indexFault());
        assertEquals(30.0, vm.memory().get("产量[3]"));
        assertEquals(280.0, vm.memory().get("合计"));
        assertEquals(70.0, vm.memory().get("末"));
    }

    @Test
    void arrayNamedLikeActionWordIsAssignable() {
        // RECIPE 是动作词，但后面跟 [ 时应当是数组赋值
        PlcVm vm = vm("""
                Recipe[0] := 400
                Recipe[1] := 250
                Sum := Recipe[0] + Recipe[1]
                """);
        FakeIo io = new FakeIo();
        vm.scan(io, 0.2);
        assertFalse(vm.indexFault());
        assertEquals(650.0, vm.memory().get("Sum"));
    }

    @Test
    void stArrayOutOfRangeAbortsScan() {
        PlcVm vm = vm("""
                标记 := 1;
                FOR i := 0 TO 64 DO
                    表[i] := 1;
                END_FOR
                标记 := 2;
                """);
        vm.setInstructionLimit(10_000);
        vm.scan(new FakeIo(), 0.2);
        assertTrue(vm.indexFault(), "下标 64 越界");
        assertFalse(vm.watchdogTripped());
        assertEquals(1.0, vm.memory().get("标记"), "越界后这次扫描中止");
        assertEquals(1.0, vm.memory().get("表[63]"));
        assertTrue(PlcProgram.parse("x := 表[1].q").errors().stream().anyMatch(e -> e.message().contains("array_field")));
    }

    /** 强制变量（主规格 8.2）：强制输入点盖过设备读数，强制的内存变量不被程序改写，解除后恢复。 */
    @Test
    void forcedVariablesOverrideReadsAndWrites() {
        PlcVm vm = vm("([启动] | [运行]) [/停止] -> (运行) (泵.run)\n计数 := 计数 + 1");
        FakeIo io = new FakeIo();
        io.values.put("启动", 0.0);
        io.values.put("停止", 0.0);
        io.values.put("泵", 0.0);
        vm.force("启动", 1);
        vm.scan(io, 0.2);
        assertEquals(1.0, vm.memory().get("运行"), "强制的启动按钮应让回路得电");
        assertEquals(1.0, io.writes.get("泵.RUN"));
        vm.force("泵.run", 0);
        vm.scan(io, 0.2);
        assertEquals(0.0, io.writes.get("泵.RUN"), "强制的输出点应送强制值");
        vm.force("计数", 5);
        vm.scan(io, 0.2);
        vm.scan(io, 0.2);
        assertEquals(5.0, vm.memory().get("计数"), "程序写不动强制的变量");
        assertTrue(vm.release("计数"));
        vm.scan(io, 0.2);
        assertEquals(6.0, vm.memory().get("计数"), "解除后照常计数");
        vm.releaseAll();
        assertTrue(vm.forced().isEmpty());
        assertFalse(vm.release("启动"));
        assertEquals("泵.RUN", PlcVm.forceKey(" 泵.run "));
    }
}
