package io.github.muxue1230.mi.plc.peripheral;

import io.github.muxue1230.mi.plc.bus.MemoryBus;

import static io.github.muxue1230.mi.plc.bus.Region.TIMER;

/** 两路 32 位无符号倒计时器，共享向量 7，各自保留到期状态。 */
public final class Timers {
    public static final int ENABLE = 1, PERIODIC = 2, IRQ = 4;
    public record ChannelState(int count, int reload, int control, boolean expired) {
        public ChannelState {
            if ((control & ~7) != 0) throw new IllegalArgumentException("Invalid timer flags");
        }
    }
    public record State(ChannelState first, ChannelState second) {
        public State {
            if (first == null || second == null) throw new IllegalArgumentException("Missing channel");
        }
    }

    private final Channel[] channels = new Channel[2];

    public Timers(MemoryBus bus, InterruptController irq) {
        for (int i = 0; i < 2; i++) channels[i] = new Channel(bus, TIMER.base + i * 16, irq);
    }

    public void advance(long cycles) {
        if (cycles < 0) throw new IllegalArgumentException("Negative clock delta");
        if (cycles == 0 || ((channels[0].control | channels[1].control) & ENABLE) == 0) return;
        channels[0].tick(cycles);
        channels[1].tick(cycles);
    }

    void copyFrom(Timers src) {
        for (int i = 0; i < channels.length; i++) {
            var from = src.channels[i];
            var to = channels[i];
            to.count = from.count;
            to.reload = from.reload;
            to.control = from.control;
            to.expired = from.expired;
        }
    }

    public State save() { return new State(channels[0].save(), channels[1].save()); }

    public void restore(State state) {
        channels[0].restore(state.first);
        channels[1].restore(state.second);
    }

    private static final class Channel {
        final InterruptController irq;
        int count, reload, control;
        boolean expired;

        Channel(MemoryBus bus, int base, InterruptController irq) {
            this.irq = irq;
            bus.register(base, 4, 0, () -> count, value -> count = value);
            bus.register(base + 4, 4, 0, () -> reload, value -> reload = value);
            bus.register(base + 8, 4, 0, () -> control, value -> {
                control = value & (ENABLE | PERIODIC | IRQ);
                if ((control & ENABLE) != 0 && count == 0) count = reload;
            });
            bus.register(base + 12, 4, 0, () -> expired ? 1 : 0, value -> {
                if ((value & 1) != 0) expired = false;
            });
        }

        void tick(long cycles) {
            if ((control & ENABLE) == 0 || count == 0) return;
            long now = Integer.toUnsignedLong(count);
            if (cycles < now) {
                count = (int) (now - cycles);
                return;
            }
            expired = true;
            if ((control & IRQ) != 0) irq.latch(7);
            if ((control & PERIODIC) == 0 || reload == 0) {
                count = 0;
                control &= ~ENABLE;
            } else {
                long period = Integer.toUnsignedLong(reload);
                count = (int) (period - (cycles - now) % period);
            }
        }

        ChannelState save() { return new ChannelState(count, reload, control, expired); }

        void restore(ChannelState state) {
            count = state.count;
            reload = state.reload;
            control = state.control;
            expired = state.expired;
        }
    }
}
