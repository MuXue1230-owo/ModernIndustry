package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.plc.runtime.TimerBlock;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 依据修订稿独立手算的业务断言，不依赖 M6 采样器。 */
class PlcLanguageContractTest {
    private static final class Ports implements PlcVm.Io {
        final List<String> events = new ArrayList<>();
        Map<String, Double> inputs = Map.of();

        @Override public double read(String device, String field) {
            String key = field == null ? device : device + "." + field;
            events.add(key);
            return inputs.getOrDefault(key, Double.NaN);
        }

        @Override public boolean write(String device, String field, double value) {
            events.add(device + "." + field + "=" + value);
            return true;
        }
    }

    private static PlcVm loaded(String source) {
        var program = PlcProgram.parse(source);
        assertTrue(program.errors().isEmpty(), () -> program.errors().toString());
        PlcVm vm = new PlcVm();
        vm.load(program);
        return vm;
    }

    private static PlcVm sample(String id) throws IOException {
        return loaded(M6BaselineTest.source("boundary/" + id + ".mipl"));
    }

    @Test
    void logicalOperandsAndParallelBranchesAlwaysReadButSelectionIsLazy() throws IOException {
        var ports = new Ports();
        var eager = sample("eager");
        eager.scan(ports, 0.2);
        assertEquals(List.of("probe.ONE", "probe.TWO", "probe.THREE", "probe.FOUR"), ports.events);
        assertEquals(Map.of("a", 0.0, "b", 1.0, "c", 0.0, "d", 1.0), eager.memory());

        ports.events.clear();
        var lazy = sample("lazy");
        lazy.scan(ports, 0.2);
        assertTrue(ports.events.isEmpty());
        assertFalse(lazy.indexFault());
        assertEquals(10.0, lazy.memory().get("x"));
        assertEquals(20.0, lazy.memory().get("y"));
        assertEquals(20.0, lazy.memory().get("z"));
        for (String id : List.of("bounds", "declared_bounds")) {
            var invalid = sample(id);
            invalid.scan(ports, 0.2);
            assertTrue(invalid.indexFault(), id);
        }
    }

    @Test
    void sfcOnlyTransitionsOnceAndClearsOutputsBeforeEnteringNextStep() throws IOException {
        var vm = sample("sfc");
        var p = new Ports();
        p.inputs = Map.of("level", 0.0);
        vm.scan(p, 0.2);
        assertEquals(List.of("level", "阀.OPEN=80.0"), p.events);
        p.inputs = Map.of("level", 50.0);
        p.events.clear();
        vm.scan(p, 0.2);
        assertEquals(List.of("level", "阀.OPEN=0.0", "泵.RUN=1.0"), p.events);
        p.events.clear();
        vm.scan(p, 0.2);
        assertEquals(List.of("level", "泵.RUN=0.0", "风机.RUN=1.0"), p.events);
    }

    @Test
    void timerRepeatIsAnIntentionalChangeFromM6() {
        var vm = loaded("t := TON(IN := 1, PT := 0.4s)\nt := TON(IN := 1, PT := 0.4s)");
        vm.scan(new Ports(), 0.2);
        assertEquals(0.4, vm.memory().get("t.ET"), "M6 charged both calls");
        var updated = TimerBlock.reset(TimerBlock.Kind.TON).update(1, 200, true, 400).update(1, 200, true, 400);
        assertEquals(200, updated.elapsedMs());
        assertFalse(updated.output());
        assertTrue(updated.update(2, 200, true, 400).output());
    }

    @Test
    void distinctFbCallSyntaxSharesBehaviorButNotInstanceState() {
        var vm = loaded("""
                FUNCTION_BLOCK 累加
                  VAR_INPUT step : REAL; END_VAR
                  VAR_OUTPUT total : REAL; END_VAR
                  total := total + step;
                END_FUNCTION_BLOCK
                VAR st, ld : 累加; END_VAR
                st(step := 2);
                [1] -> {FB ld step := 3}
                a := st.total;
                b := ld.total;
                """);
        for (int n = 1; n <= 3; n++) {
            vm.scan(new Ports(), 0.2);
            assertEquals(2.0 * n, vm.memory().get("a"));
            assertEquals(3.0 * n, vm.memory().get("b"));
        }
    }
}
