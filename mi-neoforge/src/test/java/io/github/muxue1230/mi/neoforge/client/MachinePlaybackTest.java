package io.github.muxue1230.mi.neoforge.client;

import org.junit.jupiter.api.Test;

import static io.github.muxue1230.mi.neoforge.client.MachinePlayback.Cue.*;
import static org.junit.jupiter.api.Assertions.*;

class MachinePlaybackTest {
    private final MachinePlayback cell = new MachinePlayback();

    @Test void approachSelectionAndReloadJoinAWorkingMotorWithoutRestartingIt() {
        assertEquals(NONE, cell.update(true, false, false, true, 7));
        assertTrue(cell.loop());
        assertEquals(NONE, cell.update(true, false, false, false, 7));
        assertFalse(cell.loop());
        assertEquals(NONE, cell.update(true, false, false, true, 7));
        assertTrue(cell.loop());
        assertEquals(NONE, cell.update(false, false, false, false, 7));
        assertFalse(cell.loop());
        assertEquals(NONE, cell.update(true, false, false, true, 7));
        assertTrue(cell.loop());
    }

    @Test void aRealPowerCycleEmitsOneAttackAndOneReleaseWithOverlap() {
        cell.update(false, false, false, true, 7);
        assertEquals(START, cell.update(true, true, false, true, 7));
        assertFalse(cell.loop());
        for (int i = 1; i <= 1200; i++) {
            assertEquals(NONE, cell.update(true, false, false, true, 7));
            assertEquals(i >= 7, cell.loop());
        }
        assertEquals(STOP, cell.update(false, false, true, true, 7));
        assertFalse(cell.loop());
        assertEquals(NONE, cell.update(false, false, false, true, 7));
    }

    @Test void startingOrStoppingOneOfSeveralMotorsDoesNotRestartTheCell() {
        cell.update(true, false, false, true, 8);
        assertEquals(NONE, cell.update(true, true, false, true, 8));
        assertEquals(NONE, cell.update(true, true, true, true, 8));
        assertEquals(NONE, cell.update(true, false, true, true, 8));
        assertTrue(cell.loop());
        assertEquals(STOP, cell.update(false, false, true, true, 8));
    }

    @Test void rapidShutdownCancelsThePendingLoopAndContactBounceDoesNotStackStarts() {
        assertEquals(START, cell.update(true, true, false, true, 14));
        assertEquals(STOP, cell.update(false, false, true, true, 14));
        assertFalse(cell.loop());
        assertEquals(NONE, cell.update(true, true, false, true, 14));
        assertTrue(cell.loop());
        for (int i = 0; i < 100; i++) cell.update(false, false, false, true, 14);
        assertFalse(cell.loop());
        assertEquals(START, cell.update(true, true, false, true, 14));
    }

    @Test void aDistantStopOrAReplacedChunkMakesNoRelease() {
        cell.update(true, false, false, true, 9);
        assertEquals(NONE, cell.update(false, false, true, false, 9));
        cell.update(true, true, false, false, 9);
        assertEquals(NONE, cell.update(false, false, true, true, 9));
        cell.update(true, false, false, true, 9);
        assertEquals(NONE, cell.update(false, false, false, true, 9));
        assertFalse(cell.loop());
    }
}
