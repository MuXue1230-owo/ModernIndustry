package io.github.muxue1230.mi.machines.control.plc;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** M5b 声明式大数组与硬件功耗公式单元测试。 */
class PlcHardwareAndArrayTest {
    private static final PlcVm.Io NOP_IO = new PlcVm.Io() {
        @Override public double read(String device, String field) { return Double.NaN; }
        @Override public boolean write(String device, String field, double value) { return true; }
        @Override public PlcVm.CallStatus call(String command, Map<String, Object> args, Map<String, Object> state, Map<String, Double> out) {
            return PlcVm.CallStatus.FAILED;
        }
    };

    @Test
    void declarativeLargeArrayReadsWritesBoundsAndPersists() {
        String src = """
                VAR
                  buf : ARRAY[0..1999] OF REAL;
                  off : ARRAY[10..19] OF REAL;
                  acc : REAL := 5;
                END_VAR
                buf[1500] := acc + 72;
                off[15] := buf[1500] * 2;
                out := off[15];
                """;
        PlcProgram p = PlcProgram.parse(src);
        assertTrue(p.errors().isEmpty(), "errors: " + p.errors());
        assertEquals(2000, p.arrays().get("buf").size());
        assertEquals(10, p.arrays().get("off").size());
        assertTrue(p.staticRamCells() >= 2010, "staticRamCells=" + p.staticRamCells());

        PlcVm vm = new PlcVm();
        vm.load(p);
        vm.scan(NOP_IO, 0.2);
        assertFalse(vm.indexFault());
        assertEquals(77.0, vm.readArrayValue("buf", 1500));
        assertEquals(154.0, vm.memory().get("out"));
        assertTrue(vm.usedRamCells() >= 2010);

        CompoundTag saved = vm.saveArrays();
        PlcVm vm2 = new PlcVm();
        vm2.load(p);
        vm2.loadArrays(saved);
        assertEquals(77.0, vm2.readArrayValue("buf", 1500));
    }

    @Test
    void declarativeArrayOutOfBoundsTripsIndexFault() {
        PlcProgram p = PlcProgram.parse("""
                VAR a : ARRAY[10..19] OF REAL; END_VAR
                x := a[9];
                """);
        assertTrue(p.errors().isEmpty(), "errors: " + p.errors());
        PlcVm vm = new PlcVm();
        vm.load(p);
        vm.scan(NOP_IO, 0.2);
        assertTrue(vm.indexFault(), "accessing below lo should trigger indexFault");
    }

    @Test
    void cpuDynamicPowerInterpolatesAndClamps() {
        PlcHardware.CpuSpec c1 = PlcHardware.CPU_RISC_1;
        assertEquals(100.0, c1.watts(false, 0), 1e-6);
        assertEquals(300.0, c1.watts(false, 2048), 1e-6);
        assertEquals(500.0, c1.watts(false, 4096), 1e-6);
        assertEquals(500.0, c1.watts(false, 10000), 1e-6);

        assertTrue(PlcHardware.CPU_CISC_2.fullWatts() > PlcHardware.CPU_RISC_2.fullWatts());
        assertTrue(PlcHardware.CPU_CISC_3.fullWatts() > PlcHardware.CPU_RISC_3.fullWatts());
    }
}
