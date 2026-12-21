package io.github.muxue1230.mi.machines.research;

import org.junit.jupiter.api.Test;

import static io.github.muxue1230.mi.machines.research.Experiment.*;
import static io.github.muxue1230.mi.machines.research.Prototype.Mode.*;
import static io.github.muxue1230.mi.machines.research.Prototype.Subject.*;
import static org.junit.jupiter.api.Assertions.*;

class ExperimentTest {
    @Test void allFiniteControlsAndAcceptanceEnvelopesMatchTheBench() {
        int[][] expected = {{44828, 122, 5804}, {14, 2, 4}, {113, 25, 4}, {48, 5, 5, 3}, {3, 6}};
        for (var subject : Prototype.Subject.values()) {
            var modes = subject.modes();
            int[] pass = new int[modes.size()];
            for (int i = 0; i < subject.combinations; i++) {
                var design = new Prototype(subject, i);
                if (i < 128 || i % 4096 == 0) {
                    assertEquals(design, Prototype.parse(design.share()));
                    for (int n = 0; n < subject.controls(); n++) {
                        assertEquals(design, design.cycle(n, subject.options(n)));
                    }
                }
                for (int m = 0; m < modes.size(); m++) if (run(design, modes.get(m)).pass()) pass[m]++;
            }
            assertArrayEquals(expected[subject.ordinal()], pass, subject.name());
        }
    }

    @Test void pulseVoltageRecordsTheFirstFailureAndTheLaterPeakSeparately() {
        var sample = CELL.original();
        var base = run(sample, STANDARD);
        assertEquals(4, base.failure().step());
        assertEquals(3, base.failure().probe());
        assertEquals(68 * 2, base.sample(4, 3));
        assertEquals(72 * 2, base.sample(4, 1));
        var intense = run(sample, FAST);
        assertTrue(intense.failure().observed() > intense.failure().value());
        var reroute = sample.with(9, 1).with(10, 1).with(11, 1);
        assertTrue(run(reroute, STANDARD).pass());
        assertEquals(75 * 2, run(reroute, FAST).failure().value());
        assertEquals(165, run(reroute.with(12, 1).with(13, 1), FAST).sample(5, 0));
        assertTrue(run(reroute.with(0, 1).with(2, 2).with(3, 1).with(5, 2), ECO).pass());
    }

    @Test void overlapWrapsAtTheFrameEdgeAndAnExcessGapLosesDelivery() {
        var raw = run(IGBT.original(), STANDARD);
        assertEquals(39, raw.failure().step());
        assertEquals(1, raw.sample(39, 1));
        assertEquals(1, raw.sample(39, 2));
        var exact = Prototype.of(IGBT, 1, 2, 0, 0);
        assertTrue(run(exact, STANDARD).pass());
        assertEquals(15, run(exact, STANDARD).sample(79, 3));
        assertEquals(Metric.DELIVERY, run(IGBT.original().with(0, 5), STANDARD).failure().metric());
        assertTrue(run(Prototype.of(IGBT, 1, 1, 0, 1), FAST).pass());
        assertFalse(run(Prototype.of(IGBT, 1, 1, 0, 1), ECO).pass());
    }

    @Test void feedSupportAndClearanceAffectDifferentReadings() {
        var raw = run(SPINDLE.original(), STANDARD);
        assertEquals(3, raw.failure().step());
        assertEquals(4, raw.a(3));
        assertEquals(2, raw.b(3));
        assertEquals(34, run(SPINDLE.original().with(3, 1), STANDARD).failure().value());
        var high = run(Prototype.of(SPINDLE, 1, 2, 1, 0, 2, 1), FAST);
        assertTrue(high.pass());
        assertEquals(24, high.sample(18, 1));
    }

    @Test void networkConservesDataThroughBackpressureAndRadioFades() {
        var wired = Prototype.of(NETWORK, 2, 3, 2, 1, 0);
        var radio = Prototype.of(NETWORK, 1, 1, 1, 1, 1);
        assertTrue(run(wired, STANDARD).pass());
        assertEquals(9, run(wired, STANDARD).length());
        assertFalse(run(wired.with(3, 0), STANDARD).pass());
        assertTrue(run(radio, FAST).pass());
        assertFalse(run(radio.with(4, 0), FAST).pass());
        for (int k = 0; k < NETWORK.combinations; k++) for (var mode : NETWORK.modes()) {
            var trace = run(new Prototype(NETWORK, k), mode);
            for (int t = 0; t < trace.length(); t++) {
                int count = 0;
                for (int i = 0; i < 4; i++) count += trace.sample(t, i);
                assertEquals(64, count);
            }
        }
    }

    @Test void pipelineUsesExactIdsPressureWindowsAndDependentWrites() {
        assertEquals(64, run(CPU.original(), STANDARD).failure().value());
        var pipe = CPU.original().with(0, 1);
        assertTrue(run(pipe, STANDARD).pass());
        assertEquals(29, run(pipe, STANDARD).length() - 1);
        var high = run(Prototype.of(CPU, 1, 0, 3, 1, 1), STRESS);
        assertTrue(high.pass());
        assertEquals(44, high.length() - 1);
        int next = FIRST_ID;
        for (int i = 0; i < high.length(); i++) {
            assertEquals((i >= 9 && i <= 12 || i >= 23 && i <= 24) ? 1 : 0, high.sample(i, 3));
            if ((high.flags(i) & STORED) != 0) assertEquals(next++, high.b(i));
        }
        assertEquals(FIRST_ID + 16, next);
        var dropped = run(Prototype.of(CPU, 1, 0, 0, 0, 0), STRESS);
        assertEquals(Metric.WRITEBACK, dropped.failure().metric());
        assertTrue((dropped.flags(dropped.failure().step()) & LOST) != 0);
        assertThrows(IllegalArgumentException.class, () -> run(CPU.original(), FAST));
        assertThrows(IllegalArgumentException.class, () -> Prototype.parse("MI-LAB1/igbt_module/84"));
        assertThrows(IllegalArgumentException.class, () -> Prototype.parse("MI-LAB1/high_speed_processor/5/paid"));
    }
}
