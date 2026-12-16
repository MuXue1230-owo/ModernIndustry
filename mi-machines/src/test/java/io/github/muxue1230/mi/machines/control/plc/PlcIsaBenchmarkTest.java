package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.control.plc.vm.PlcCompiler;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M5e 验收基准（设计规格 §3.6.8）：
 * 12 个典型工厂参考程序在 RISC II（预算 768）与 CISC II（预算 512）上的同级对比：
 * <ul>
 *   <li>RISC 在至少 4 个程序上比 CISC 快 ≥20%（按同级预算占用比 {@code used / budget}）；</li>
 *   <li>CISC 在至少 4 个程序上比 RISC 快 ≥20%；</li>
 *   <li>ROM 占用上 CISC 平均比 RISC 少 ≥25%；</li>
 *   <li>三种架构对同一程序算出完全一致的业务结果。</li>
 * </ul>
 */
class PlcIsaBenchmarkTest {
    private static final PlcVm.Io NOP_IO = new PlcVm.Io() {
        @Override public double read(String device, String field) { return 50.0; }
        @Override public boolean write(String device, String field, double value) { return true; }
        @Override public PlcVm.CallStatus call(String command, Map<String, Object> args, Map<String, Object> state, Map<String, Double> out) {
            return PlcVm.CallStatus.DONE;
        }
    };

    private static Map<String, String> benchmarks() {
        Map<String, String> m = new LinkedHashMap<>();
        // --- 6 个偏工艺控制 / 功能块 / 梯形图 / 数组块 / 递归（CISC 优势） ---
        m.put("01_pid_furnace_bank", """
                p1 := PID(PV := 480, SP := 500, KP := 1.2, KI := 0.1)
                p2 := PID(PV := 890, SP := 900, KP := 1.5, KI := 0.08)
                p3 := PID(PV := 1180, SP := 1200, KP := 0.9, KI := 0.05)
                p4 := PID(PV := 310, SP := 300, KP := 2.0, KI := 0.2)
                p5 := PID(PV := 640, SP := 650, KP := 1.1, KI := 0.1)
                p6 := PID(PV := 1420, SP := 1450, KP := 0.8, KI := 0.04)
                out := p1.OUT + p2.OUT + p3.OUT + p4.OUT + p5.OUT + p6.OUT;
                """);
        m.put("02_batch_dosing_timers", """
                t1 := TON(IN := 1, PT := 5s)
                t2 := TON(IN := 1, PT := 10s)
                t3 := TOF(IN := 1, PT := 3s)
                c1 := CTU(CU := 1, PV := 10)
                a1 := ALARM(IN := 0, ACK := 0)
                a2 := ALARM(IN := 1, ACK := 0)
                r1 := RAMP(IN := 100, RATE := 5)
                v1 := AVG(IN := 42)
                out := t1.Q + c1.CV + a2.Q + r1.OUT + v1.OUT;
                """);
        m.put("03_ladder_safety_interlock", """
                VAR a := 1, b := 1, c := 0, d := 1, e := 1, f := 0
                [a] [b] [/c] [d] [e] [/f] -> (ok1) (s1 := 1)
                ([a] | [c]) [b] [d] [/f] [e] -> (ok2) (s2 := 2)
                [a] [/c] [e] [d] [b] [/f] -> (ok3) (s3 := 3)
                [b] [d] [e] [/c] [/f] [a] -> (ok4) (s4 := 4)
                ([a] | [b]) ([d] | [e]) [/c] [/f] -> (ok5)
                out := ok1 + ok2 + ok3 + ok4 + ok5;
                """);
        m.put("04_array_inventory_rollup", """
                VAR src : ARRAY[0..63] OF REAL; dst : ARRAY[0..63] OF REAL; END_VAR
                src[0] := 10; src[1] := 20; src[15] := 99; src[63] := 5;
                copied := ARR_COPY(dst, 0, src, 0, 64);
                total := ARR_SUM(dst, 0, 64);
                pos := ARR_FIND(dst, 0, 64, 99);
                out := total + pos + copied;
                """);
        m.put("05_recursive_bom_cost", """
                FUNCTION bom : REAL
                  VAR_INPUT lv : REAL; END_VAR
                  IF lv <= 1 THEN bom := 3; ELSE bom := 2 + bom(lv - 1); END_IF
                END_FUNCTION
                out := bom(6) + bom(5) + bom(4);
                """);
        m.put("06_fb_cascade_controllers", """
                FUNCTION clamp : REAL
                  VAR_INPUT x, lo, hi : REAL; END_VAR
                  clamp := MIN(MAX(x, lo), hi);
                END_FUNCTION
                p1 := PID(PV := 90, SP := 100, KP := 1, KI := 0.1)
                p2 := PID(PV := 210, SP := 200, KP := 1, KI := 0.1)
                t1 := TON(IN := 1, PT := 2s)
                t2 := TON(IN := 1, PT := 4s)
                ([t1.Q] | [p1.OUT > 0]) [p2.OUT >= 0] -> (run1)
                out := clamp(p1.OUT + p2.OUT, 0, 100) + run1;
                """);

        // --- 6 个偏标量运算 / 分支排产 / 搜索 / 求解（RISC 优势） ---
        m.put("07_order_scheduler_sort", """
                VAR q : ARRAY[0..11] OF REAL; END_VAR
                q[0] := 9; q[1] := 3; q[2] := 7; q[3] := 1; q[4] := 8; q[5] := 2;
                q[6] := 6; q[7] := 4; q[8] := 5; q[9] := 0;
                FOR i := 0 TO 8 DO
                  FOR j := 0 TO 8 - i DO
                    IF q[j] > q[j + 1] THEN
                      tmp := q[j];
                      q[j] := q[j + 1];
                      q[j + 1] := tmp;
                    END_IF
                  END_FOR
                END_FOR
                out := q[0] + q[9];
                """);
        m.put("08_grid_path_search", """
                VAR dist : ARRAY[0..15] OF REAL; END_VAR
                FOR i := 0 TO 15 DO dist[i] := 999; END_FOR
                dist[0] := 0;
                FOR pass := 1 TO 4 DO
                  FOR i := 0 TO 14 DO
                    cand := dist[i] + 1 + (i % 3);
                    IF cand < dist[i + 1] THEN
                      dist[i + 1] := cand;
                    END_IF
                  END_FOR
                END_FOR
                out := dist[15];
                """);
        m.put("09_material_balance_solver", """
                ore := 120; coke := 40; flux := 18;
                FOR iter := 1 TO 20 DO
                  need := ore * 0.35 + flux * 0.2;
                  err := need - coke;
                  IF err > 0.5 THEN
                    coke := coke + err * 0.4;
                  ELSIF err < -0.5 THEN
                    coke := coke + err * 0.25;
                  ELSE
                    flux := flux + 0.1;
                  END_IF
                END_FOR
                out := ROUND(coke * 10);
                """);
        m.put("10_power_dispatch_branches", """
                total := 0;
                FOR k := 1 TO 25 DO
                  load := (k * 37) % 100;
                  IF load > 85 THEN
                    total := total + load * 3;
                  ELSIF load > 60 THEN
                    total := total + load * 2;
                  ELSIF load > 30 THEN
                    total := total + load + 10;
                  ELSE
                    total := total + 5;
                  END_IF
                END_FOR
                out := total;
                """);
        m.put("11_recipe_yield_estimator", """
                acc := 1;
                FOR k := 1 TO 30 DO
                  r := (k * 1.15 + 3.2) / (k + 2.0);
                  loss := r * 0.08 + 0.01 * k;
                  net := r - loss;
                  IF net > 0.5 THEN
                    acc := acc + net * 2.0;
                  ELSE
                    acc := acc + net;
                  END_IF
                END_FOR
                out := ROUND(acc * 100);
                """);
        m.put("12_shift_production_planner", """
                lineA := 0; lineB := 0; lineC := 0;
                FOR job := 1 TO 24 DO
                  w := (job * 13 + 7) % 19;
                  IF lineA <= lineB AND lineA <= lineC THEN
                    lineA := lineA + w;
                  ELSIF lineB <= lineC THEN
                    lineB := lineB + w;
                  ELSE
                    lineC := lineC + w;
                  END_IF
                END_FOR
                out := lineA + lineB + lineC;
                """);
        return m;
    }

    @Test
    void twelveProgramBenchmarkSatisfiesIsaTradeoffCriteria() {
        int riscBudget = PlcCpuProfiles.DEFAULT_RISC_2.plcBudget(); // 768
        int ciscBudget = PlcCpuProfiles.DEFAULT_CISC_2.plcBudget(); // 512

        int riscWins20 = 0;
        int ciscWins20 = 0;
        double romSavingsSum = 0.0;
        int count = 0;

        for (var e : benchmarks().entrySet()) {
            String name = e.getKey();
            PlcProgram prog = PlcProgram.parse(e.getValue());
            assertTrue(prog.errors().isEmpty(), name + " parse errors: " + prog.errors());

            int riscRom = PlcCompiler.estimateRomInstructions(prog, PlcHardware.Isa.RISC);
            int ciscRom = PlcCompiler.estimateRomInstructions(prog, PlcHardware.Isa.CISC);
            double romSave = 1.0 - (double) ciscRom / Math.max(1, riscRom);
            romSavingsSum += romSave;
            count++;

            // 分别在 Generic / RISC II / CISC II 上扫描 1 次（给足预算避免触发看门狗，只比真实周期耗时）
            PlcVm vmGen = new PlcVm();
            vmGen.setInstructionLimit(10_000);
            vmGen.setRamLimits(4096, 32);
            vmGen.load(prog, PlcHardware.Isa.GENERIC);
            vmGen.scan(NOP_IO, 0.2);

            PlcVm vmRisc = new PlcVm();
            vmRisc.setInstructionLimit(10_000);
            vmRisc.setRamLimits(4096, 32);
            vmRisc.load(prog, PlcHardware.Isa.RISC);
            vmRisc.scan(NOP_IO, 0.2);

            PlcVm vmCisc = new PlcVm();
            vmCisc.setInstructionLimit(10_000);
            vmCisc.setRamLimits(4096, 32);
            vmCisc.load(prog, PlcHardware.Isa.CISC);
            vmCisc.scan(NOP_IO, 0.2);

            // 语义一致性：三种架构算出完全相同的 out
            assertFalse(vmGen.indexFault() || vmRisc.indexFault() || vmCisc.indexFault(), name + " indexFault");
            assertEquals(vmGen.memory().get("out"), vmRisc.memory().get("out"), 1e-4, name + " RISC out mismatch");
            assertEquals(vmGen.memory().get("out"), vmCisc.memory().get("out"), 1e-4, name + " CISC out mismatch");

            double riscUtil = (double) vmRisc.lastUsed() / riscBudget;
            double ciscUtil = (double) vmCisc.lastUsed() / ciscBudget;
            if (riscUtil * 1.20 <= ciscUtil) riscWins20++;
            if (ciscUtil * 1.20 <= riscUtil) ciscWins20++;
        }

        double avgRomSaving = romSavingsSum / count;
        assertEquals(12, count);
        assertTrue(riscWins20 >= 4, "RISC 应至少在 4 个程序上比 CISC 快 ≥20%，实际 " + riscWins20);
        assertTrue(ciscWins20 >= 4, "CISC 应至少在 4 个程序上比 RISC 快 ≥20%，实际 " + ciscWins20);
        assertTrue(avgRomSaving >= 0.25, "CISC 平均 ROM 节省应 ≥25%，实际 " + String.format("%.1f%%", avgRomSaving * 100));
    }

    @Test
    void arrayBlockBuiltinsRejectMoreThan256Elements() {
        PlcProgram p = PlcProgram.parse("""
                VAR a : ARRAY[0..299] OF REAL; END_VAR
                x := ARR_SUM(a, 0, 257);
                """);
        assertTrue(p.errors().isEmpty(), "errors: " + p.errors());
        PlcVm vm = new PlcVm();
        vm.setInstructionLimit(4096);
        vm.setRamLimits(4096, 32);
        vm.load(p, PlcHardware.Isa.CISC);
        vm.scan(NOP_IO, 0.2);
        assertTrue(vm.indexFault(), "单次数组块操作超过 256 格应报越界故障");
    }
}
