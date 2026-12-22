package io.github.muxue1230.mi.energy;

import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class LineFlowTest {
    @Test void seriesAndUnloadedBranches() {
        var circuit = new LineFlow(new int[]{-1, 0, 1, 1, 3}, new int[0], new int[0]);
        circuit.terminal(0, 1);
        circuit.terminal(2, -1);
        circuit.solve(new double[]{.8, 1.6, 1, 10, 10});
        for (int i = 0; i < 5; i++) {
            assertEquals(i < 3 ? 1 : 0, circuit.squared(i), 1e-12);
            assertEquals(i < 3 ? 1 : 0, circuit.share(i), 1e-12);
        }
        circuit.reset();
        circuit.terminal(0, 1);
        circuit.terminal(2, -.75);
        circuit.terminal(4, -.25);
        circuit.solve(new double[]{1, 1, 1, 1, 1});
        assertEquals(.75 * .75, circuit.squared(2), 1e-12);
        assertEquals(.25 * .25, circuit.squared(3), 1e-12);
        assertEquals(.25, circuit.share(4), 1e-12);
        assertEquals((1 + .75 * .75 + .25 * .25) / 2, circuit.squared(1), 1e-12);
    }

    @Test void ringSharesByResistance() {
        var circuit = new LineFlow(new int[]{-1, 0, 0, 1}, new int[]{2}, new int[]{3});
        circuit.terminal(0, 1);
        circuit.terminal(3, -1);
        circuit.solve(new double[]{1, 1, 5, 1}); // path resistances 2 and 6 Ω
        assertEquals(.75, circuit.share(1), 1e-12);
        assertEquals(.25, circuit.share(2), 1e-12);
        assertEquals(.0625, circuit.squared(2), 1e-12);
        assertEquals(2.5, circuit.squared(0) + circuit.squared(1) + 5 * circuit.squared(2) + circuit.squared(3), 1e-12);
    }

    @Test void longRunsDoNotRecurse() {
        int[] parent = new int[65_536];
        double[] values = new double[parent.length];
        for (int i = 0; i < parent.length; i++) { parent[i] = i - 1; values[i] = 1; }
        var circuit = new LineFlow(parent, new int[]{0}, new int[]{65535});
        circuit.terminal(0, 1);
        circuit.terminal(32768, -1);
        circuit.solve(values);
        assertEquals(.5, circuit.share(16384), 1e-10);
    }

    @Test void subJouleLossesAndRejectedLoads() {
        var grid = new LineBudget();
        long spent = 0;
        for (int i = 0; i < 1000; i++) {
            var p = grid.settle(100, 10, .125);
            assertEquals(.125, p.heat(), 1e-12);
            spent += p.debited();
            assertEquals(0, grid.settle(200, 0, 100).heat());
        }
        assertEquals(10_125, spent);
        assertEquals(75, grid.affordable(100, 150, 100, true));
        assertEquals(80, grid.affordable(100, 160, 40, false));
        assertEquals(0, grid.settle(100, 100, 1).heat(), 1e-10);
    }

    @Test void randomDispatchConservesEnergy() {
        var rng = new Random(832391);
        var grid = new LineBudget();
        double balance = 0;
        for (int i = 0; i < 10_000; i++) {
            long supply = rng.nextInt(100_000), request = rng.nextInt(100_000);
            double loss = rng.nextDouble() * request;
            boolean electric = rng.nextBoolean();
            long allowed = grid.affordable(supply, request, loss, electric);
            assertTrue(allowed <= supply && allowed <= request && allowed >= 0);
            long actual = (long) (allowed * rng.nextDouble());
            double f = actual / (double) Math.max(1, request);
            double actualLoss = loss * f * (electric ? f : 1);
            var p = grid.settle(supply, actual, actualLoss);
            assertTrue(p.debited() <= supply);
            assertEquals(actualLoss, p.heat(), 1e-8);
            balance += p.debited() - actual - p.heat();
            assertTrue(balance >= -1e-7 && balance < 1 + 1e-7);
        }
    }
}
