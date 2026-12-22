package io.github.muxue1230.mi.plc.peripheral;

import org.junit.jupiter.api.Test;

import static io.github.muxue1230.mi.plc.peripheral.SpiHid.*;
import static org.junit.jupiter.api.Assertions.*;

class SpiHidTest {
    private final Spi.Slave slave = new Spi.Slave();
    private final SpiHid hid = slave.hid();

    private int read(int tx) {
        return slave.transfer(Spi.HID, tx, new Spi.Pins(0, 0, 0, 0, 0), 0);
    }

    @Test void pointerMotionDoesNotDisplaceKeyboardAndWheelEdges() {
        assertTrue(Spi.matches(Spi.card("mi:spi_hid_card", Spi.HID)));
        assertEquals(0x3101, read(0));
        assertEquals(0, read(0x2000));
        hid.offer(DOWN | 65);
        hid.connect();
        assertEquals(RELEASE_ALL, read(0x1000));
        for (int i = 0; i < 2000; i++) {
            hid.move(i % 640, i % 360);
            hid.offer(DOWN | 343);
        }
        hid.move(639, 359);
        hid.move(640, -1);
        hid.offer(BUTTONS | 129);
        hid.offer(WHEEL | 4095);
        hid.offer(HORIZONTAL | 1);
        assertEquals(639, read(0x5000));
        assertEquals(359, read(0x6000));
        assertEquals(1, read(0x3000 | 343));
        assertEquals(0, read(0x3000 | 347));
        assertEquals(129, read(0x4000));
        assertEquals(ACTIVE | 4, read(0x2000));
        for (int event : new int[]{DOWN | 343, BUTTONS | 129, WHEEL | 4095, HORIZONTAL | 1})
            assertEquals(event, read(0x1000));
        assertEquals(0, read(0x1000));
        hid.offer(UP | 343);
        assertEquals(0, read(0x3000 | 343));
        assertEquals(UP | 343, read(0x1000));
    }

    @Test void lostEdgesRequestResyncAndDisconnectDropsBufferedDataAndHeldKeys() {
        hid.connect();
        assertEquals(RELEASE_ALL, read(0x1000));
        for (int i = 0; i < CAPACITY; i++) hid.offer(WHEEL | 1);
        hid.offer(DOWN | 65);
        assertEquals(ACTIVE | OVERFLOW | 1, read(0x2000));
        assertEquals(RESYNC, read(0x1000));
        assertEquals(ACTIVE, read(0x2000));
        assertEquals(1, read(0x3000 | 65));
        hid.offer(BUTTONS | 3);
        hid.offer(DOWN | 66);
        hid.move(1, 1);
        slave.reset();
        hid.offer(DOWN | 65);
        assertEquals(RELEASE_ALL, read(0x1000));
        for (int op : new int[]{0x1000, 0x2000, 0x3000 | 65, 0x3000 | 66, 0x4000, 0x5000, 0x6000})
            assertEquals(0, read(op));
    }

    @Test void malformedEventsCannotInjectReleaseMarkersOrConsumeAnEvent() {
        hid.connect();
        for (int bad : new int[]{0, -1, DOWN, DOWN | 349, UP | 0xfff, BUTTONS | 256, WHEEL, HORIZONTAL,
                RELEASE_ALL, RESYNC, 0x11041}) {
            assertFalse(valid(bad));
            hid.offer(bad);
        }
        for (int bad : new int[]{0x1001, 0x2001, 0x3000, 0x4001, 0x7000, 0xffff}) assertEquals(-1, read(bad));
        assertEquals(RELEASE_ALL, read(0x1000));
        assertEquals(0, read(0x1000));
    }
}
