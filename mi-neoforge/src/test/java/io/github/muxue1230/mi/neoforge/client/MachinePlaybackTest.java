package io.github.muxue1230.mi.neoforge.client;

import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

import static io.github.muxue1230.mi.neoforge.client.MachinePlayback.Cue.*;
import static org.junit.jupiter.api.Assertions.*;

class MachinePlaybackTest {
    private final MachinePlayback machine = new MachinePlayback();

    @Test void arrivalAndReloadJoinAWorkingMachineWithoutAnArtificialStart() {
        assertEquals(NONE, machine.update(true, true, 7));
        assertTrue(machine.loop());
        assertEquals(NONE, machine.update(true, false, 7));
        assertFalse(machine.loop());
        assertEquals(NONE, machine.update(true, true, 7));
        assertTrue(machine.loop());
        assertEquals(NONE, machine.update(false, false, 7));
        assertFalse(machine.loop());
        assertEquals(NONE, machine.update(true, true, 7));
        assertTrue(machine.loop());
    }

    @Test void everyPoweredMachineGetsItsOwnContinuousCycle() {
        var bank = Stream.generate(MachinePlayback::new).limit(64).toList();
        for (var motor : bank) {
            motor.update(false, true, 7);
            assertEquals(START, motor.update(true, true, 7));
            assertFalse(motor.loop());
            for (int i = 1; i <= 1200; i++) {
                assertEquals(NONE, motor.update(true, true, 7));
                assertEquals(i >= 7, motor.loop());
            }
        }
        for (int i = 0; i < bank.size(); i++) {
            assertEquals(STOP, bank.get(i).update(false, true, 7));
            assertEquals(bank.size() - i - 1, bank.stream().filter(MachinePlayback::loop).count());
        }
    }

    @Test void evenRapidPowerEdgesAreIndependentAndCancelThePendingLoop() {
        machine.update(false, true, 14);
        for (int i = 0; i < 10; i++) {
            assertEquals(START, machine.update(true, true, 14));
            assertEquals(STOP, machine.update(false, true, 14));
            assertFalse(machine.loop());
        }
        for (int i = 0; i < 100; i++) assertEquals(NONE, machine.update(false, true, 14));
        assertFalse(machine.loop());
    }
}
