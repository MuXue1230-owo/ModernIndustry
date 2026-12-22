package io.github.muxue1230.mi.neoforge.client;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static io.github.muxue1230.mi.machines.control.plc.MatrixInput.*;
import static io.github.muxue1230.mi.plc.peripheral.SpiHid.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

class MatrixControlsTest {
    private final List<Request> sent = new ArrayList<>();
    private final MatrixControls pad = new MatrixControls(BlockPos.ZERO, sent::add);

    private long open() {
        pad.request();
        var request = sent.getLast();
        assertTrue(pad.waiting());
        assertEquals(OPEN, request.sequence());
        assertTrue(request.edges().isEmpty());
        pad.reply(new Reply(BlockPos.ZERO, request.session(), GRANTED));
        assertTrue(pad.active());
        return request.session();
    }

    @Test void anUnsolicitedOrDelayedGrantCannotStartCapture() {
        pad.reply(new Reply(BlockPos.ZERO, 0, GRANTED));
        assertFalse(pad.key(GLFW_KEY_A, GLFW_PRESS, 0));
        pad.button(1, true);
        pad.tick(true);
        assertTrue(sent.isEmpty());
        pad.request();
        long id = sent.getFirst().session();
        pad.reply(new Reply(BlockPos.ZERO.north(), id, GRANTED));
        pad.reply(new Reply(BlockPos.ZERO, id + 1, GRANTED));
        assertFalse(pad.active());
        pad.tick(false);
        assertEquals(CLOSE, sent.getLast().sequence());
        pad.reply(new Reply(BlockPos.ZERO, id, GRANTED));
        assertFalse(pad.active());
        assertFalse(pad.waiting());
    }

    @Test void releaseCancelsAnOpeningRequestBeforeTheServerResponds() {
        pad.request();
        long id = sent.getFirst().session();
        assertFalse(pad.key(GLFW_KEY_W, GLFW_PRESS, 0));
        assertTrue(pad.key(GLFW_KEY_Z, GLFW_PRESS, GLFW_MOD_CONTROL | GLFW_MOD_ALT));
        pad.reply(new Reply(BlockPos.ZERO, id, GRANTED));
        assertFalse(pad.active());
        assertFalse(pad.waiting());
        assertEquals(CLOSE, sent.getLast().sequence());
    }

    @Test void releaseIsLocalAndDropsTheEntirePendingFrame() {
        long id = open();
        pad.key(GLFW_KEY_LEFT_CONTROL, GLFW_PRESS, GLFW_MOD_CONTROL);
        pad.key(GLFW_KEY_RIGHT_ALT, GLFW_PRESS, GLFW_MOD_CONTROL | GLFW_MOD_ALT);
        pad.button(7, true);
        pad.toggleWin();
        assertTrue(pad.key(GLFW_KEY_Z, GLFW_PRESS, GLFW_MOD_CONTROL | GLFW_MOD_ALT | GLFW_MOD_SHIFT));
        assertFalse(pad.active());
        assertFalse(pad.win());
        assertFalse(pad.key(GLFW_KEY_Z, GLFW_RELEASE, 0));
        pad.reply(new Reply(BlockPos.ZERO, id, GRANTED));
        pad.tick(true);
        assertEquals(2, sent.size());
        assertEquals(CLOSE, sent.getLast().sequence());
        assertTrue(sent.getLast().edges().isEmpty());
        open();
        pad.tick(true);
        assertEquals(3, sent.size());
    }

    @Test void keysAndButtonChangesAreOrderedButMovementIsCoalesced() {
        open();
        pad.move(12, 13);
        pad.move(639, 359);
        pad.key(GLFW_KEY_ESCAPE, GLFW_PRESS, 0);
        pad.key(GLFW_KEY_ESCAPE, GLFW_REPEAT, 0);
        pad.key(GLFW_KEY_ESCAPE, GLFW_RELEASE, 0);
        pad.button(7, true);
        pad.wheel(1, -0.5);
        pad.wheel(0, -0.5);
        pad.button(7, false);
        pad.tick(true);
        var frame = sent.getLast();
        assertEquals(1, frame.sequence());
        assertEquals(639, frame.x());
        assertEquals(359, frame.y());
        assertEquals(List.of(DOWN | GLFW_KEY_ESCAPE, UP | GLFW_KEY_ESCAPE, BUTTONS | 128,
                HORIZONTAL | 1, WHEEL | 4095, BUTTONS), frame.edges());
        pad.tick(false);
        assertFalse(pad.active());
        assertEquals(CLOSE, sent.getLast().sequence());
    }

    @Test void guestShortcutsDoNotLiftTheOperatorsPhysicalModifiers() {
        open();
        pad.key(GLFW_KEY_LEFT_ALT, GLFW_PRESS, GLFW_MOD_ALT);
        pad.chord(GLFW_KEY_LEFT_ALT, GLFW_KEY_TAB);
        pad.toggleWin();
        pad.key(GLFW_KEY_LEFT_SUPER, GLFW_PRESS, GLFW_MOD_SUPER);
        pad.toggleWin();
        pad.key(GLFW_KEY_LEFT_SUPER, GLFW_RELEASE, 0);
        pad.key(GLFW_KEY_LEFT_ALT, GLFW_RELEASE, 0);
        pad.key(GLFW_KEY_RIGHT_SUPER, GLFW_PRESS, GLFW_MOD_SUPER);
        pad.key(GLFW_KEY_RIGHT_SUPER, GLFW_RELEASE, 0);
        pad.tick(true);
        assertEquals(List.of(DOWN | GLFW_KEY_LEFT_ALT, DOWN | GLFW_KEY_TAB, UP | GLFW_KEY_TAB,
                DOWN | GLFW_KEY_LEFT_SUPER, UP | GLFW_KEY_LEFT_SUPER, UP | GLFW_KEY_LEFT_ALT,
                DOWN | GLFW_KEY_RIGHT_SUPER, UP | GLFW_KEY_RIGHT_SUPER), sent.getLast().edges());
    }

    @Test void silenceAndBufferPressureFailClosed() {
        open();
        for (int i = 0; i < TIMEOUT; i++) pad.tick(true);
        assertFalse(pad.active());
        assertEquals(CLOSE, sent.getLast().sequence());
        open();
        for (int i = 0; i <= MAX_EVENTS; i++) pad.wheel(0, 1);
        assertFalse(pad.active());
        assertEquals(CLOSE, sent.getLast().sequence());
    }
}
