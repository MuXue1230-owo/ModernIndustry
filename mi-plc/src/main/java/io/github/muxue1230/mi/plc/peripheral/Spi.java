package io.github.muxue1230.mi.plc.peripheral;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import java.util.List;
import java.util.Map;
import static io.github.muxue1230.mi.api.plc.PlcExpansionCard.Access.*;

/**
 * One SPI master per populated EXT socket, mode 0, MSB first. Writing TX clocks one
 * 16-bit frame at one quarter of the CPU clock. The reply becomes visible after Post.
 * The write latch holds the last frame of a scan. The slave is never run by a worker.
 */
public final class Spi {
    public static final int ID = 0, TX = 2, RX = 4, STATUS = 6, IRQ_ENABLE = 8;
    public static final int CLOCKS = 16 * 4;
    public static final int BASE_RATE = 1024, FAST_RATE = 8192;
    public static final int READY = 1, ERROR = 2;
    public static final int ADC_PWM = 0x1101, NETWORK = 0x2101, FAST_NETWORK = 0x2102, HID = 0x3101;

    /** Native word view for CPUs that cannot transfer a halfword with one instruction. */
    public static final int WIDE = 0x100;

    private Spi() {}

    public static boolean matches(PlcExpansionCard card) {
        if (card.registers().isEmpty()) return false;
        int id = card.registers().getFirst().resetValue();
        return (id == ADC_PWM || id == NETWORK || id == FAST_NETWORK || id == HID) && card.equals(card(card.id(), id));
    }

    public static PlcExpansionCard card(String name, int id) {
        return new PlcExpansionCard(name, List.of(
                new PlcExpansionCard.Register(ID, 2, id, 0, READ),
                new PlcExpansionCard.Register(TX, 2, 0, CLOCKS, WRITE),
                new PlcExpansionCard.Register(RX, 2, 0, 0, READ),
                new PlcExpansionCard.Register(STATUS, 2, 0, 0, W1C),
                new PlcExpansionCard.Register(IRQ_ENABLE, 2, 0, 0, READ_WRITE)));
    }

    /** Immutable input captured before a worker can see the board. */
    public record Pins(int signal, int rate, int members, int queued, int sent) {
        public Pins {
            if (signal < 0 || signal > 15 || rate < 0 || rate > 65535) throw new IllegalArgumentException("SPI input");
        }
    }

    /** The reset CPU has a direct wire. After handoff only the installed B-bank service drives it. */
    @FunctionalInterface
    public interface Input {
        int exchange(SpiHid device, int frame);
    }

    /** A negative return is an invalid opcode. The wire carries 0xffff and sets STATUS.ERROR. */
    public static final class Slave {
        private int period = 20, duty;
        private long origin;
        private boolean interrupt;
        private final SpiNic nic = new SpiNic();
        private final SpiNic.Channel channel;
        private SpiHid hid;

        public Slave() { this(null); }
        public Slave(SpiNic.Channel channel) { this.channel = channel; }
        public SpiNic nic() { return nic; }
        public SpiHid hid() {
            if (hid == null) hid = new SpiHid();
            return hid;
        }

        public void reset() {
            period = 20;
            duty = 0;
            origin = 0;
            interrupt = false;
            nic.reset();
            if (hid != null) hid.disconnect();
        }

        public int period() { return period; }
        public int duty() { return duty; }
        public boolean output(long tick) {
            return (long) Math.floorMod(tick - origin, period) * 4095 < (long) duty * period;
        }

        public int transfer(int type, int frame, Pins pins, long now) {
            return transfer(type, frame, pins, now, SpiHid::transfer);
        }

        public int transfer(int type, int frame, Pins pins, long now, Input input) {
            if (frame < 0 || frame > 0xffff) return -1;
            int op = frame >>> 12, data = frame & 4095;
            if (op == 0 && data == 0) return type;
            if (type == NETWORK || type == FAST_NETWORK) {
                if (op >= 6) return nic.transfer(frame, channel);
                if (data != 0) return -1;
                return switch (op) {
                    case 1 -> pins.rate;
                    case 2 -> pins.members;
                    case 3 -> pins.queued;
                    case 4 -> pins.sent & 0xffff;
                    case 5 -> pins.sent >>> 16;
                    default -> -1;
                };
            }
            if (type == HID) return input == null ? -1 : input.exchange(hid(), frame);
            if (type != ADC_PWM) return -1;
            return switch (op) {
                case 1 -> data == 0 ? pins.signal * 273 : -1;
                case 2 -> {
                    if (data < 2) yield -1;
                    if (period != data) origin = now;
                    yield period = data;
                }
                case 3 -> duty = data;
                case 4 -> data == 0 ? period : -1;
                case 5 -> data == 0 ? duty : -1;
                default -> -1;
            };
        }

        public Integer commit(ExpansionWindow window, int type, Pins pins, long now) {
            return commit(window, type, pins, now, SpiHid::transfer);
        }

        public Integer commit(ExpansionWindow window, int type, Pins pins, long now, Input input) {
            var writes = window.drainOutputs();
            if (writes.containsKey(IRQ_ENABLE)) interrupt = (writes.get(IRQ_ENABLE) & 1) != 0;
            var tx = writes.get(TX);
            if (tx == null) return null;
            int result = transfer(type, tx, pins, now, input);
            reply(window, result);
            return result;
        }

        public void reply(ExpansionWindow window, int result) {
            window.sample(Map.of(RX, result & 0xffff, STATUS, result < 0 ? ERROR : READY), interrupt);
        }
    }
}
