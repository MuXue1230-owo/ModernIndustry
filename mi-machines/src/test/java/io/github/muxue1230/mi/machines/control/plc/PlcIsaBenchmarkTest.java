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

    static Map<String, String> benchmarks() throws java.io.IOException {
        Map<String, String> programs = new LinkedHashMap<>();
        for (String name : M6BaselineTest.source("benchmarks/index.txt").lines().toList()) {
            programs.put(name, M6BaselineTest.source("benchmarks/" + name + ".mipl"));
        }
        return programs;
    }

    @Test
    void twelveProgramBenchmarkSatisfiesIsaTradeoffCriteria() throws java.io.IOException {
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
