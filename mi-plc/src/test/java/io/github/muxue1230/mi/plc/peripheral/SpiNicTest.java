package io.github.muxue1230.mi.plc.peripheral;

import org.junit.jupiter.api.Test;

import static io.github.muxue1230.mi.plc.peripheral.SpiNic.*;
import static org.junit.jupiter.api.Assertions.*;

final class SpiNicTest {
    private final SpiNic a = new SpiNic(), b = new SpiNic();

    private void pair() {
        assertEquals(1, a.transfer(ADDRESS | 1, null));
        assertEquals(2, a.transfer(PEER | 2, null));
        assertEquals(2, b.transfer(ADDRESS | 2, null));
        assertEquals(1, b.transfer(PEER | 1, null));
    }

    @Test void opaquePayloadAndFifoBackpressure() {
        pair();
        for (int i = 0; i < MTU; i++) assertEquals(i + 1, a.transfer(PUSH | i, null));
        assertEquals(-1, a.transfer(PUSH, null));
        assertEquals(MTU, a.transfer(SEND, b::receive));
        for (int i = 1; i < DEPTH; i++) {
            a.transfer(PUSH | 0xa0 | i, null);
            assertEquals(1, a.transfer(SEND, b::receive));
        }
        assertEquals(DEPTH, b.transfer(COUNT, null));
        a.transfer(PUSH | 0x5a, null);
        assertEquals(0, a.transfer(SEND, b::receive));
        for (int i = 0; i < MTU; i++) {
            assertEquals(MTU - i, b.transfer(LENGTH, null));
            assertEquals(i, b.transfer(POP, null));
        }
        assertEquals(1, a.transfer(SEND, b::receive));
        assertEquals(-1, a.transfer(SEND, b::receive));
        for (int i = 1; i < DEPTH; i++) assertEquals(0xa0 | i, b.transfer(POP, null));
        assertEquals(0x5a, b.transfer(POP, null));
        assertEquals(-1, b.transfer(POP, null));
        assertEquals(0, b.transfer(LENGTH, null));
    }

    @Test void bothEndsMustOptInAndPowerOrAddressChangesFlushTheQueues() {
        pair();
        assertEquals(-1, a.transfer(PEER | 1, null));
        assertEquals(-1, a.transfer(ADDRESS | 2, null));
        assertEquals(-1, a.transfer(PUSH | 256, null));
        assertEquals(-1, a.transfer(COUNT | 1, null));
        assertEquals(-1, a.transfer(0xf000, null));
        a.transfer(PUSH | 7, null);
        b.transfer(PEER, null);
        assertEquals(0, a.transfer(SEND, b::receive));
        assertEquals(0, b.queued());
        b.transfer(PEER | 1, null);
        assertEquals(1, a.transfer(SEND, b::receive));
        b.transfer(PUSH | 9, null);
        b.transfer(ADDRESS | 3, null);
        assertEquals(-1, b.transfer(SEND, a::receive));
        assertEquals(0, b.queued());
        pair();
        byte[] input = { -1, 2 };
        assertTrue(b.receive(a, input));
        input[0] = 0;
        assertEquals(255, b.transfer(POP, null));
        assertEquals(0, b.transfer(DROP, null));
        assertFalse(b.receive(a, new byte[MTU + 1]));
        assertFalse(b.receive(a, new byte[0]));
        assertTrue(b.receive(a, input));
        b.transfer(PUSH, null);
        b.transfer(ABORT, null);
        assertEquals(-1, b.transfer(SEND, a::receive));
        b.reset();
        assertEquals(0, b.local());
        assertEquals(0, b.peer());
        assertEquals(0, b.queued());
        assertFalse(b.receive(a, input));
    }
}
