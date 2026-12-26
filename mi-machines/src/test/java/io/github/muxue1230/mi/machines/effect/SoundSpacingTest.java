package io.github.muxue1230.mi.machines.effect;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SoundSpacingTest {
    @Test void nearbySynchronizedMachinesDoNotStackIdenticalCuesOrExtendTheCooldown() {
        var gate = new SoundSpacing<String>();
        assertTrue(gate.admit(12, 3, "arm", 10));
        assertFalse(gate.admit(12, 3, "arm", 10));
        assertTrue(gate.admit(12, 4, "arm", 10));
        assertTrue(gate.admit(12, 3, "press", 60));
        assertFalse(gate.admit(21, 3, "arm", 10));
        assertTrue(gate.admit(22, 3, "arm", 10));
        assertFalse(gate.admit(22, 3, "press", 60));
    }

    @Test void soundBudgetRecoversAfterExpiryAndWorldTimeChanges() {
        var gate = new SoundSpacing<String>();
        for (int i = 0; i < SoundSpacing.LIMIT; i++) assertTrue(gate.admit(80, i, "drill", 70));
        assertFalse(gate.admit(149, 32, "drill", 70));
        assertTrue(gate.admit(150, 32, "drill", 70));
        assertTrue(gate.admit(0, 32, "drill", 70));
    }
}
