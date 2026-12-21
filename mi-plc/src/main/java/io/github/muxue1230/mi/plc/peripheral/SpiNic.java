package io.github.muxue1230.mi.plc.peripheral;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * A volatile, data-only NIC. Each end must select the other address locally.
 * Payloads are opaque to the board. Nothing here can execute code or grant authority.
 */
public final class SpiNic {
    public static final int MTU = 256, DEPTH = 4;
    public static final int ADDRESS = 0x6000, PEER = 0x7000, PUSH = 0x8000, SEND = 0x9000,
            LENGTH = 0xa000, POP = 0xb000, DROP = 0xc000, ABORT = 0xd000, COUNT = 0xe000;
    private final byte[] tx = new byte[MTU];
    private final ArrayDeque<byte[]> rx = new ArrayDeque<>();
    private int local, peer, used, cursor;

    @FunctionalInterface
    public interface Channel {
        boolean send(SpiNic source, byte[] frame);
    }

    public int local() { return local; }
    public int peer() { return peer; }
    public int queued() { return rx.size(); }
    public boolean accepts(SpiNic source) {
        return source != this && peer != 0 && local != 0 && local != peer
                && source.local == peer && source.peer == local && rx.size() < DEPTH;
    }

    public boolean receive(SpiNic source, byte[] frame) {
        if (frame.length == 0 || frame.length > MTU || !accepts(source)) return false;
        rx.addLast(frame.clone());
        return true;
    }

    public void reset() {
        local = peer = used = cursor = 0;
        rx.clear();
    }

    public int transfer(int frame, Channel channel) {
        if (frame < 0 || frame > 0xffff) return -1;
        int op = frame & 0xf000, data = frame & 0xfff;
        if (data != 0 && op != ADDRESS && op != PEER && op != PUSH) return -1;
        return switch (op) {
            case ADDRESS, PEER -> {
                if (data != 0 && data == (op == ADDRESS ? peer : local)) yield -1;
                if (data != (op == ADDRESS ? local : peer)) {
                    // Never carry a partial TX or an old RX through an address change.
                    used = cursor = 0;
                    rx.clear();
                    if (op == ADDRESS) local = data;
                    else peer = data;
                }
                yield data;
            }
            case PUSH -> {
                if (data > 0xff || used == MTU) yield -1;
                tx[used++] = (byte) data;
                yield used;
            }
            case SEND -> {
                if (used == 0 || local == 0 || peer == 0) yield -1;
                if (channel == null || !channel.send(this, Arrays.copyOf(tx, used))) yield 0;
                int length = used;
                used = 0;
                yield length;
            }
            case LENGTH -> rx.isEmpty() ? 0 : rx.getFirst().length - cursor;
            case POP -> {
                if (rx.isEmpty()) yield -1;
                var head = rx.getFirst();
                int value = head[cursor++] & 255;
                if (cursor == head.length) drop();
                yield value;
            }
            case DROP -> {
                if (!rx.isEmpty()) drop();
                yield rx.size();
            }
            case ABORT -> used = 0;
            case COUNT -> rx.size();
            default -> -1;
        };
    }

    private void drop() {
        rx.removeFirst();
        cursor = 0;
    }
}
