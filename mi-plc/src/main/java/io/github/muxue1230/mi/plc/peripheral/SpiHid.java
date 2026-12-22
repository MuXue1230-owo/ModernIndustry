package io.github.muxue1230.mi.plc.peripheral;

import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import java.util.Arrays;
import java.util.BitSet;

/** Host-side SPI keyboard and pointer. Only the level thread owns the live input.
 * No physical devices, character stream, session or pending events are persisted. */
public final class SpiHid {
    public static final int DOWN = 0x1000, UP = 0x2000, BUTTONS = 0x3000, WHEEL = 0x4000, HORIZONTAL = 0x5000;
    public static final int RELEASE_ALL = 0x6000, RESYNC = 0x6001, ACTIVE = 0x8000, OVERFLOW = 0x4000;
    public static final int CAPACITY = 64;
    private final int[] queue = new int[CAPACITY];
    private final BitSet held = new BitSet(349);
    private int x, y, buttons, head, count;
    private boolean connected, overflow;

    public static boolean position(int x, int y) {
        return x >= 0 && x < BiosDisplay.WIDTH && y >= 0 && y < BiosDisplay.HEIGHT;
    }

    // Stable GLFW key tokens, not a platform scan code or a Unicode character.
    private static boolean key(int k) {
        return k == 32 || k == 39 || k >= 44 && k <= 57 || k == 59 || k == 61 || k >= 65 && k <= 93
                || k == 96 || k == 161 || k == 162 || k >= 256 && k <= 269 || k >= 280 && k <= 284
                || k >= 290 && k <= 314 || k >= 320 && k <= 336 || k >= 340 && k <= 348;
    }

    public static boolean valid(int word) {
        int data = word & 4095;
        return switch (word >>> 12) {
            case 1, 2 -> key(data);
            case 3 -> data <= 255;
            case 4, 5 -> data != 0;
            default -> false;
        };
    }

    public void connect() {
        disconnect();
        connected = true;
    }

    public void disconnect() {
        connected = overflow = false;
        x = y = buttons = head = 0;
        held.clear();
        Arrays.fill(queue, 0);
        queue[0] = RELEASE_ALL;
        count = 1;
    }

    public void move(int x, int y) {
        if (!connected || !position(x, y)) return;
        // Motion is sampled separately, so a fast mouse cannot starve key releases.
        this.x = x;
        this.y = y;
    }

    public void offer(int word) {
        if (!connected || !valid(word)) return;
        int data = word & 4095;
        switch (word & 0xf000) {
            case DOWN, UP -> {
                boolean down = (word & 0xf000) == DOWN;
                if (held.get(data) == down) return;
                held.set(data, down);
            }
            case BUTTONS -> {
                if (buttons == data) return;
                buttons = data;
            }
        }
        if (count == CAPACITY) {
            // Retain the current physical state. Report the lost history explicitly.
            Arrays.fill(queue, 0);
            overflow = true;
            head = 0;
            count = 1;
            queue[0] = RESYNC;
            return;
        }
        queue[(head + count++) % CAPACITY] = word;
    }

    private int poll() {
        if (count == 0) return 0;
        int word = queue[head];
        queue[head] = 0;
        head = (head + 1) % CAPACITY;
        count--;
        if (word == RESYNC) overflow = false;
        return word;
    }

    int transfer(int frame) {
        int value = sample(frame);
        if (value >= 0) acknowledge(frame);
        return value;
    }

    /** A B-bank service may fault after a read. Delay the destructive edge until it returns. */
    public int sample(int frame) {
        if (frame < 0 || frame > 0xffff) return -1;
        return switch (frame) {
            case 0 -> Spi.HID;
            case 0x1000 -> count == 0 ? 0 : queue[head];
            case 0x2000 -> (connected ? ACTIVE : 0) | (overflow ? OVERFLOW : 0) | count;
            case 0x4000 -> buttons;
            case 0x5000 -> x;
            case 0x6000 -> y;
            default -> (frame & 0xf000) == 0x3000 && key(frame & 4095) ? (held.get(frame & 4095) ? 1 : 0) : -1;
        };
    }

    public void acknowledge(int frame) {
        if (frame == 0x1000) poll();
    }
}
