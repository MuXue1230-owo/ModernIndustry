package io.github.muxue1230.mi.machines.control.plc;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlcSupplyTest {
    @Test
    void sustainedOverclockNeedsMoreCoolingOnAHighPowerCiscRack() {
        var cisc = io.github.muxue1230.mi.plc.profile.CpuModel.CISC_3.defaults();
        var risc = io.github.muxue1230.mi.plc.profile.CpuModel.RISC_3.defaults();
        double rated = 20, overclock = 20, cooled = 20, lowerPower = 20;
        for (int i = 0; i < 2400; i++) {
            rated = PlcSupply.nextTemperature(rated, 20, cisc.watts(700_000, 700_000, 14_000_000));
            overclock = PlcSupply.nextTemperature(overclock, 20, cisc.watts(800_000, 800_000, 16_000_000));
            cooled = PlcSupply.nextTemperature(cooled, 8, cisc.watts(800_000, 800_000, 16_000_000));
            lowerPower = PlcSupply.nextTemperature(lowerPower, 20, risc.watts(800_000, 800_000, 16_000_000));
        }
        assertTrue(overclock > rated && rated > lowerPower);
        assertEquals(700_000, PlcSupply.cycles(700_000, rated));
        assertEquals(400_000, PlcSupply.cycles(800_000, overclock));
        assertEquals(800_000, PlcSupply.cycles(800_000, cooled));
        assertEquals(800_000, PlcSupply.cycles(800_000, lowerPower));
    }

    @Test
    void thresholdIsInclusiveAndBackupCannotMintEnergy() {
        assertEquals(new PlcSupply(true, 80, 0), PlcSupply.draw(100, 80, 0, false));
        assertEquals(new PlcSupply(false, 0, 20), PlcSupply.draw(100, 79, 20, true));
        assertEquals(new PlcSupply(true, 79, 0), PlcSupply.draw(100, 79, 21, true));
        assertEquals(new PlcSupply(true, 0, 50), PlcSupply.draw(100, 0, 150, true));
        assertEquals(new PlcSupply(true, 300, 200), PlcSupply.draw(100, 20_000, 0, true));
        for (int charge : new int[]{0, 450, 99990, 100000}) {
            for (long input : new long[]{0, 50, 79, 100, 10_150, 20_000}) {
                var supply = PlcSupply.draw(100, input, charge, true);
                assertTrue(supply.mainDraw() <= input);
                assertTrue(supply.backupAfter() <= PlcUpsItem.CAPACITY);
                assertEquals(supply.powered() ? 100 : 0, supply.mainDraw() + charge - supply.backupAfter());
            }
        }
    }

    @Test
    void thermalShutdownTakesPrecedenceOverDerating() {
        assertEquals(8192, PlcSupply.cycles(8192, 85));
        assertEquals(4096, PlcSupply.cycles(8192, 85.01));
        assertEquals(4096, PlcSupply.cycles(8192, 105));
        assertEquals(0, PlcSupply.cycles(8192, 105.01));
        assertEquals(0, PlcSupply.cycles(8192, Double.NaN));
        double t = 20;
        for (int i = 0; i < 2000; i++) t = PlcSupply.nextTemperature(t, 20, 8000);
        assertEquals(84, t, .05);
        for (int i = 0; i < 2000; i++) t = PlcSupply.nextTemperature(t, 125, 8000);
        assertTrue(t > 105);
    }
}
