package io.github.muxue1230.mi.plc.peripheral;

import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.Region;

/** 每个普通向量一个边沿锁存位。RESET、FAULT 和同步 SVC 走处理器的独立路径。 */
public final class InterruptController {
    public static final int MASK = Region.SYS.base + 0x20;
    public static final int PENDING = Region.SYS.base + 0x24;
    public static final int ORDINARY = 0xffff & ~((1 << 0) | (1 << 4) | (1 << 5));
    private static final int[] PRIORITY = {2, 1, 3, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};

    private int mask;
    private int pending;

    public void attach(MemoryBus bus) {
        bus.register(MASK, 4, 0, this::mask, this::enable);
        bus.register(PENDING, 4, 0, this::pending, this::clear);
    }

    public int mask() { return mask; }
    public int pending() { return pending; }
    public void enable(int value) { mask = value & ORDINARY; }
    public void clear(int mask) { pending &= ~mask; }

    public void latch(int vector) {
        if (vector < 0 || vector > 15 || (ORDINARY & 1 << vector) == 0) {
            throw new IllegalArgumentException("Not an external IRQ " + vector);
        }
        pending |= 1 << vector;
    }

    public int next() {
        int ready = pending & mask;
        if (ready != 0) for (int vector : PRIORITY) if ((ready & 1 << vector) != 0) return vector;
        return -1;
    }

    public record State(int mask, int pending) {}

    void copyFrom(InterruptController src) {
        mask = src.mask;
        pending = src.pending;
    }

    public State save() { return new State(mask, pending); }
    public void restore(State state) {
        if (((state.pending | state.mask) & ~ORDINARY) != 0) throw new IllegalArgumentException("Invalid IRQ bits");
        mask = state.mask;
        pending = state.pending;
    }
}
