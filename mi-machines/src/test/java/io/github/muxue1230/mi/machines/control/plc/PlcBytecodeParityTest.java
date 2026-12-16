package io.github.muxue1230.mi.machines.control.plc;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M5a 双跑对比回归门禁：将新栈式字节码 {@link PlcVm} 与旧 AST 解释器 {@link LegacyPlcVm}
 * 在全部核心语言特性与边界条件下逐扫描对拍，断言 memory / missing / writes / watchdog / indexFault / lastUsed 100% 一致。
 */
class PlcBytecodeParityTest {
    private static final class DualIo implements PlcVm.Io {
        final Map<String, Double> values = new LinkedHashMap<>();
        final Map<String, Double> writes = new LinkedHashMap<>();
        int pendingLeft;

        DualIo copy() {
            DualIo d = new DualIo();
            d.values.putAll(values);
            d.pendingLeft = pendingLeft;
            return d;
        }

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
            if (!command.equals("test:accum")) return PlcVm.CallStatus.FAILED;
            CompoundTag tag = (CompoundTag) state.computeIfAbsent("$tag", k -> new CompoundTag());
            int step = tag.getInt("step");
            if (step < pendingLeft) {
                tag.putInt("step", step + 1);
                return PlcVm.CallStatus.PENDING;
            }
            out.put("SUM", ((Double) args.get("X")) + step * 10);
            return PlcVm.CallStatus.DONE;
        }
    }

    private static void assertParity(String src, int limit, DualIo[] steps, double dt) {
        PlcProgram prog = PlcProgram.parse(src);
        assertTrue(prog.errors().isEmpty(), () -> "Parse errors: " + prog.errors());
        PlcVm neo = new PlcVm();
        LegacyPlcVm leg = new LegacyPlcVm();
        neo.setInstructionLimit(limit);
        leg.setInstructionLimit(limit);
        neo.load(prog);
        leg.load(prog);

        for (int s = 0; s < steps.length; s++) {
            DualIo ioNeo = steps[s].copy();
            DualIo ioLeg = steps[s].copy();
            neo.scan(ioNeo, dt);
            leg.scan(ioLeg, dt);

            int scanNo = s;
            assertEquals(leg.watchdogTripped(), neo.watchdogTripped(), "scan " + scanNo + " watchdog");
            assertEquals(leg.indexFault(), neo.indexFault(), "scan " + scanNo + " indexFault");
            assertEquals(leg.lastUsed(), neo.lastUsed(), "scan " + scanNo + " used budget");
            assertEquals(leg.missing(), neo.missing(), "scan " + scanNo + " missing devices");
            assertEquals(ioLeg.writes, ioNeo.writes, "scan " + scanNo + " io writes");
            assertEquals(leg.memory().keySet(), neo.memory().keySet(), "scan " + scanNo + " memory keys");
            for (var e : leg.memory().entrySet()) {
                assertEquals(e.getValue(), neo.memory().get(e.getKey()), 1e-9,
                        "scan " + scanNo + " mem[" + e.getKey() + "]");
            }
        }
    }

    @Test
    void nestedLoopsZeroLoopsExitAndWatchdogParity() {
        String src = """
                VAR total := 0
                FOR i := 1 TO 4 DO
                    FOR j := 1 TO 3 DO
                        total := total + i * 10 + j;
                        IF j = 2 THEN
                            EXIT;
                        END_IF;
                    END_FOR;
                END_FOR;
                zero_ran := 0;
                FOR k := 5 TO 1 DO
                    zero_ran := 1;
                END_FOR;
                w := 0;
                WHILE w < 3 DO
                    w := w + 1;
                END_WHILE;
                r := 0;
                REPEAT
                    r := r + 2;
                UNTIL r >= 6 END_REPEAT;
                """;
        DualIo io = new DualIo();
        assertParity(src, 256, new DualIo[]{io, io}, 0.2);

        // 看门狗精确边界测试
        String dogSrc = """
                x := 0;
                WHILE x < 1000 DO
                    x := x + 1;
                END_WHILE;
                """;
        assertParity(dogSrc, 32, new DualIo[]{io}, 0.2);
    }

    @Test
    void nonShortCircuitAndLazySelIfMuxParity() {
        // 梯形图串联禁止短路：即使第一个触点为假，后面的沿触点 P 依然要更新边沿状态
        String ldSrc = """
                [a] [P b] -> (out1)
                ([c] | [P d]) -> (out2)
                e := (a AND missing_r) OR (c OR missing_r2);
                """;
        DualIo s0 = new DualIo();
        s0.values.put("a", 0.0); s0.values.put("b", 1.0); s0.values.put("c", 1.0); s0.values.put("d", 1.0);
        DualIo s1 = new DualIo();
        s1.values.put("a", 1.0); s1.values.put("b", 1.0); s1.values.put("c", 0.0); s1.values.put("d", 0.0);
        assertParity(ldSrc, 256, new DualIo[]{s0, s1}, 0.2);

        // 懒求值 SEL / IF / MUX：未选中分支里的越界下标与缺失设备不能被求值
        String lazySrc = """
                arr[0] := 10;
                arr[1] := 20;
                x := SEL(flag, arr[0], arr[999]);
                y := IF(flag, missing_true, arr[1]);
                z := MUX(idx, arr[0], arr[1], arr[999]);
                """;
        DualIo lz = new DualIo();
        lz.values.put("flag", 0.0);
        lz.values.put("idx", 1.0);
        assertParity(lazySrc, 256, new DualIo[]{lz}, 0.2);
    }

    @Test
    void sfcAndCaseAndAllBuiltinFbsParity() {
        String src = """
                STEP s0 INITIAL : v.open := 80; mode_out := 1
                STEP s1 : pump.run := 1; mode_out := 2
                TRANS s0 -> s1 : level >= 50
                TRANS s1 -> s0 : s1.T >= 0.4

                CASE sel OF
                    1: c_out := 10;
                    2..4, 7: c_out := 25;
                ELSE
                    c_out := 99;
                END_CASE;

                t1 := TON(IN := en, PT := 0.4s);
                t2 := TOF(IN := en, PT := 0.4s);
                t3 := TP(IN := en, PT := 0.4s);
                c1 := CTU(CU := en, R := rst, PV := 2);
                c2 := CTD(CD := en, LD := rst, PV := 2);
                c3 := CTUD(CU := en, CD := rst, PV := 2);
                rt := R_TRIG(CLK := en);
                ft := F_TRIG(CLK := en);
                sr1 := SR(S1 := en, R := rst);
                rs1 := RS(S := en, R1 := rst);
                p1 := PID(PV := pv, SP := 100, KP := 1, KI := 0.5, KD := 0.1);
                al := ALARM(IN := en, ACK := rst);
                rm := RAMP(IN := 10, RATE := 5);
                av := AVG(IN := pv, T := 1);
                """;
        DualIo[] steps = new DualIo[6];
        for (int i = 0; i < steps.length; i++) {
            DualIo d = new DualIo();
            d.values.put("v", 0.0);
            d.values.put("pump", 0.0);
            d.values.put("level", i >= 1 ? 60.0 : 20.0);
            d.values.put("sel", (double) (i + 1));
            d.values.put("en", (i % 2 == 0) ? 1.0 : 0.0);
            d.values.put("rst", i == 4 ? 1.0 : 0.0);
            d.values.put("pv", 50.0 + i * 10);
            steps[i] = d;
        }
        assertParity(src, 256, steps, 0.2);
    }

    @Test
    void arrayBoundsAndForcedAndCallStatePersistence() {
        String oobSrc = "arr[idx] := 5;";
        DualIo bad = new DualIo();
        bad.values.put("idx", 64.0);
        assertParity(oobSrc, 256, new DualIo[]{bad}, 0.2);

        // CALL 跨扫描挂起 + saveCallStates / loadCallStates 持久化验证
        String callSrc = """
                c := CALL("test:accum", X := 7);
                """;
        PlcProgram prog = PlcProgram.parse(callSrc);
        PlcVm vm = new PlcVm();
        vm.load(prog);
        DualIo io = new DualIo();
        io.pendingLeft = 2;
        vm.scan(io, 0.2);
        assertEquals(1.0, vm.memory().get("c.BUSY"));
        assertEquals(0.0, vm.memory().get("c.DONE"));

        // 模拟存盘/读盘到一台新 VM
        CompoundTag savedCs = vm.saveCallStates();
        assertFalse(savedCs.isEmpty(), "挂起中的 CALL 状态应写入 NBT");
        PlcVm restored = new PlcVm();
        restored.load(prog);
        restored.memory().putAll(vm.memory());
        restored.loadCallStates(savedCs);

        restored.scan(io, 0.2); // step 1 -> 2 (still pending)
        assertEquals(1.0, restored.memory().get("c.BUSY"));
        restored.scan(io, 0.2); // step 2 == pendingLeft -> DONE, SUM = 7 + 20 = 27
        assertEquals(0.0, restored.memory().get("c.BUSY"));
        assertEquals(1.0, restored.memory().get("c.DONE"));
        assertEquals(27.0, restored.memory().get("c.SUM"));
    }
}
