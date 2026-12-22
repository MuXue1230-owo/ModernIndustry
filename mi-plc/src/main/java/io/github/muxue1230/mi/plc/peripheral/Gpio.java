package io.github.muxue1230.mi.plc.peripheral;

import io.github.muxue1230.mi.plc.bus.MemoryBus;

import static io.github.muxue1230.mi.plc.bus.Region.GPIO;

/** 32 位 GPIO。外部引脚在采集时冻结，输出只修改本机锁存器。 */
public final class Gpio {
    public record State(int direction, int input, int output, int enable, int rising, int falling, int pending) {}

    private final InterruptController irq;
    private int direction, input, output, enable, rising, falling, pending;

    public Gpio(MemoryBus bus, InterruptController irq) {
        this.irq = irq;
        int b = GPIO.base;
        bus.register(b, 4, 0, () -> direction, value -> direction = value);
        bus.register(b + 4, 4, 0, this::pins, null);
        bus.register(b + 8, 4, 0, () -> output, value -> output = value);
        bus.register(b + 12, 4, 0, null, value -> output |= value);
        bus.register(b + 16, 4, 0, null, value -> output &= ~value);
        bus.register(b + 20, 4, 0, () -> enable, value -> enable = value);
        bus.register(b + 24, 4, 0, () -> rising, value -> rising = value);
        bus.register(b + 28, 4, 0, () -> falling, value -> falling = value);
        bus.register(b + 32, 4, 0, () -> pending, value -> pending &= ~value);
    }

    public int driven() { return output & direction; }
    public int pins() { return (input & ~direction) | driven(); }

    public void sample(int value) {
        int changed = (((~input & value) & rising) | ((input & ~value) & falling)) & enable & ~direction;
        input = value;
        if (changed != 0) {
            pending |= changed;
            irq.latch(6);
        }
    }

    void copyFrom(Gpio src) {
        direction = src.direction;
        input = src.input;
        output = src.output;
        enable = src.enable;
        rising = src.rising;
        falling = src.falling;
        pending = src.pending;
    }

    public State save() { return new State(direction, input, output, enable, rising, falling, pending); }

    public void restore(State state) {
        direction = state.direction;
        input = state.input;
        output = state.output;
        enable = state.enable;
        rising = state.rising;
        falling = state.falling;
        pending = state.pending;
    }
}
