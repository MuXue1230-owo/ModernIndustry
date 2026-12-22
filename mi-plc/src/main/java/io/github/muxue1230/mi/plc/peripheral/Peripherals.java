package io.github.muxue1230.mi.plc.peripheral;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.plc.cpu.Processor;

import java.util.Objects;

/** 一个处理器对应一个独立设备组。设备时间只随已消费的逻辑周期推进。 */
public final class Peripherals implements java.util.function.LongConsumer {
    public record State(InterruptController.State irq, Gpio.State gpio, Timers.State timers, Uart.State uart,
                        ExpansionWindow.State first, ExpansionWindow.State second) {
        public State {
            Objects.requireNonNull(irq);
            Objects.requireNonNull(gpio);
            Objects.requireNonNull(timers);
            Objects.requireNonNull(uart);
        }
    }

    private final InterruptController irq;
    private final Gpio gpio;
    private final Timers timers;
    private final Uart uart;
    private final ExpansionWindow[] slots = new ExpansionWindow[2];

    public Peripherals(Processor cpu) {
        this(cpu, null, null);
    }

    public Peripherals(Processor cpu, PlcExpansionCard first, PlcExpansionCard second) {
        irq = cpu.interrupts();
        gpio = new Gpio(cpu.bus(), irq);
        timers = new Timers(cpu.bus(), irq);
        uart = new Uart(cpu.bus(), irq);
        if (first != null) slots[0] = new ExpansionWindow(cpu.bus(), irq, 0, first);
        if (second != null) slots[1] = new ExpansionWindow(cpu.bus(), irq, 1, second);
        cpu.clock(this);
    }

    public Gpio gpio() { return gpio; }
    public Timers timers() { return timers; }
    public Uart uart() { return uart; }
    public ExpansionWindow slot(int index) { return slots[index]; }

    @Override public void accept(long cycles) { advance(cycles); }

    public void advance(long cycles) {
        timers.advance(cycles);
        uart.advance(cycles);
    }

    /** Copy an already validated live boundary without constructing a persistent save image.
     * Check both cards before changing any device. Interrupt wiring always stays on this bus. */
    public void copyBoundaryFrom(Peripherals src) {
        if (this == src) throw new IllegalArgumentException("Same devices");
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == null ? src.slots[i] != null
                    : src.slots[i] == null || !slots[i].card().equals(src.slots[i].card()))
                throw new IllegalArgumentException("Expansion card changed");
        }
        irq.copyFrom(src.irq);
        gpio.copyFrom(src.gpio);
        timers.copyFrom(src.timers);
        uart.copyFrom(src.uart);
        for (int i = 0; i < slots.length; i++) if (slots[i] != null) slots[i].copyFrom(src.slots[i]);
    }

    public State save() {
        return new State(irq.save(), gpio.save(), timers.save(), uart.save(),
                slots[0] == null ? null : slots[0].save(), slots[1] == null ? null : slots[1].save());
    }

    public void restore(State state) {
        checkSlot(0, state.first);
        checkSlot(1, state.second);
        irq.restore(state.irq);
        gpio.restore(state.gpio);
        timers.restore(state.timers);
        uart.restore(state.uart);
        if (slots[0] != null) slots[0].restore(state.first);
        if (slots[1] != null) slots[1].restore(state.second);
    }

    private void checkSlot(int index, ExpansionWindow.State state) {
        if (slots[index] != null) slots[index].check(state);
        else if (state != null) throw new IllegalArgumentException("Missing card in slot " + index);
    }
}
