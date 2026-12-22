package io.github.muxue1230.mi.plc.peripheral;

import io.github.muxue1230.mi.plc.bus.MemoryBus;

import java.util.ArrayDeque;
import java.util.List;

import static io.github.muxue1230.mi.plc.bus.Region.UART;

/** 一路 8N1 UART。主机只在扫描边界注入或取出完整帧，执行线程不接触真实端点。 */
public final class Uart {
    public static final int CAPACITY = 16;
    public static final int RX_READY = 1, TX_SPACE = 2, TX_EMPTY = 4, RX_FULL = 8, TX_FULL = 16;
    public static final int RX_EVENT = 1, TX_EVENT = 2, RX_OVERRUN = 4, TX_OVERRUN = 8;

    private final InterruptController irq;
    private final ArrayDeque<Integer> rx = new ArrayDeque<>(CAPACITY);
    private final ArrayDeque<Integer> tx = new ArrayDeque<>(CAPACITY);
    private final ArrayDeque<Integer> sent = new ArrayDeque<>(CAPACITY);
    private boolean enabled;
    private int divisor = 1, irqEnable, events, receiving = -1;
    private long rxRemaining, txRemaining;

    public Uart(MemoryBus bus, InterruptController irq) {
        this.irq = irq;
        int b = UART.base;
        bus.register(b, 1, 0, () -> rx.isEmpty() ? 0 : rx.removeFirst(), this::send);
        bus.register(b + 4, 4, 0, this::status, null);
        bus.register(b + 8, 4, 0, () -> enabled ? 1 : 0, value -> enabled = (value & 1) != 0);
        bus.register(b + 12, 4, 0, () -> divisor, value -> divisor = value == 0 ? 1 : value);
        bus.register(b + 16, 4, 0, () -> irqEnable, value -> irqEnable = value & 3);
        bus.register(b + 20, 4, 0, () -> events, value -> events &= ~value);
    }

    public int status() {
        return (rx.isEmpty() ? 0 : RX_READY) | (rx.size() == CAPACITY ? RX_FULL : 0)
                | (tx.isEmpty() ? TX_EMPTY : 0) | (tx.size() < CAPACITY ? TX_SPACE : TX_FULL);
    }

    private long frameCycles() { return Integer.toUnsignedLong(divisor) * 10; }

    /** 线忙或已关闭时不接收新帧，调用者可在下一次边界重试。 */
    public boolean receive(int value) {
        if ((value & ~255) != 0) throw new IllegalArgumentException("Invalid UART byte");
        if (!enabled || receiving != -1) return false;
        receiving = value;
        rxRemaining = frameCycles();
        return true;
    }

    /** 无外部端点时仅保留最近 16 个已发送字节。 */
    public int pollTransmitted() { return sent.isEmpty() ? -1 : sent.removeFirst(); }

    private void send(int value) {
        if (!enabled) return;
        if (tx.size() == CAPACITY) {
            events |= TX_OVERRUN;
            return;
        }
        if (tx.isEmpty()) txRemaining = frameCycles();
        tx.addLast(value);
    }

    public void advance(long cycles) {
        if (cycles < 0) throw new IllegalArgumentException("Negative clock delta");
        if (!enabled || cycles == 0) return;
        if (receiving >= 0) {
            if (cycles < rxRemaining) rxRemaining -= cycles;
            else {
                if (rx.size() < CAPACITY) rx.addLast(receiving);
                else events |= RX_OVERRUN;
                receiving = -1;
                rxRemaining = 0;
                events |= RX_EVENT;
                if ((irqEnable & RX_EVENT) != 0) irq.latch(8);
            }
        }
        while (!tx.isEmpty()) {
            if (cycles < txRemaining) {
                txRemaining -= cycles;
                break;
            }
            cycles -= txRemaining;
            if (sent.size() == CAPACITY) sent.removeFirst();
            sent.addLast(tx.removeFirst());
            events |= TX_EVENT;
            if ((irqEnable & TX_EVENT) != 0) irq.latch(9);
            txRemaining = tx.isEmpty() ? 0 : frameCycles();
        }
    }

    public record State(boolean enabled, int divisor, int irqEnable, int events, int receiving,
                        long rxRemaining, long txRemaining, List<Integer> rx, List<Integer> tx, List<Integer> sent) {
        public State {
            rx = checked(rx);
            tx = checked(tx);
            sent = checked(sent);
            if (divisor == 0 || (irqEnable & ~3) != 0 || (events & ~15) != 0
                    || receiving < -1 || receiving > 255 || (receiving == -1) != (rxRemaining == 0)
                    || tx.isEmpty() != (txRemaining == 0) || rxRemaining < 0 || txRemaining < 0
                    || rxRemaining > 0xffffffffL * 10 || txRemaining > 0xffffffffL * 10) {
                throw new IllegalArgumentException("Invalid UART state");
            }
        }

        private static List<Integer> checked(List<Integer> values) {
            if (values.isEmpty()) return List.of();
            if (values.size() > CAPACITY || values.stream().anyMatch(n -> (n & ~255) != 0)) {
                throw new IllegalArgumentException("Invalid UART FIFO");
            }
            return List.copyOf(values);
        }
    }

    void copyFrom(Uart src) {
        enabled = src.enabled;
        divisor = src.divisor;
        irqEnable = src.irqEnable;
        events = src.events;
        receiving = src.receiving;
        rxRemaining = src.rxRemaining;
        txRemaining = src.txRemaining;
        rx.clear();
        tx.clear();
        sent.clear();
        if (!src.rx.isEmpty()) rx.addAll(src.rx);
        if (!src.tx.isEmpty()) tx.addAll(src.tx);
        if (!src.sent.isEmpty()) sent.addAll(src.sent);
    }

    public State save() {
        return new State(enabled, divisor, irqEnable, events, receiving, rxRemaining, txRemaining,
                List.copyOf(rx), List.copyOf(tx), List.copyOf(sent));
    }

    public void restore(State state) {
        enabled = state.enabled;
        divisor = state.divisor;
        irqEnable = state.irqEnable;
        events = state.events;
        receiving = state.receiving;
        rxRemaining = state.rxRemaining;
        txRemaining = state.txRemaining;
        rx.clear();
        rx.addAll(state.rx);
        tx.clear();
        tx.addAll(state.tx);
        sent.clear();
        sent.addAll(state.sent);
    }
}
