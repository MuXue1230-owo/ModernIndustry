package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.control.DataNetwork;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.peripheral.Spi;
import io.github.muxue1230.mi.plc.peripheral.SpiNic;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

/** Host-side pins. Pre samples redstone, Post latches a frame only after epoch/CPU validation. */
final class PlcSpiRack {
    private final PlcBlockEntity host;
    private final Spi.Slave[] cards = { new Spi.Slave(this::transmit), new Spi.Slave(this::transmit) };
    private final Spi.Pins[] pins = new Spi.Pins[2];
    private final boolean[] sent = new boolean[2], high = new boolean[2];
    private final int[] type = new int[2];
    private final MatrixInput.Port[] keyboards = new MatrixInput.Port[2];
    private final Spi.Input[] drivers = new Spi.Input[2];

    PlcSpiRack(PlcBlockEntity host) {
        this.host = host;
        for (int slot = 0; slot < 2; slot++) {
            if (host.getItem((slot == 0 ? PlcSocket.X0 : PlcSocket.X1).ordinal()).getItem() instanceof PlcSpiItem item)
                type[slot] = item.type();
            if (type[slot] == Spi.HID) keyboards[slot] = new MatrixInput.Port(cards[slot].hid());
        }
    }

    void handoff(@Nullable BoardBios.Result boot) {
        for (int i = 0; i < drivers.length; i++) {
            drivers[i] = boot == null ? null : boot.input(i);
            if (keyboards[i] != null && drivers[i] == null) keyboards[i].release();
        }
    }

    @Nullable MatrixInput.Port keyboard() {
        for (int i = 0; i < keyboards.length; i++)
            if (keyboards[i] != null && (host.booting() || drivers[i] != null)) return keyboards[i];
        return null;
    }

    boolean populated() { return type[0] != 0 || type[1] != 0; }

    int networkRate() {
        return type[0] == Spi.FAST_NETWORK || type[1] == Spi.FAST_NETWORK ? DataNetwork.FAST : DataNetwork.BASE;
    }

    /** One opaque packet, in the level thread. A packet is never a service-port command. */
    private boolean transmit(SpiNic source, byte[] payload) {
        if (!(host.getLevel() instanceof ServerLevel level) || host.onlineRack(level) != this) return false;
        for (var card : cards) {
            var nic = card.nic();
            if (nic != source && (nic.local() == source.local() || nic.local() == source.peer())) return false;
        }
        SpiNic receiver = null;
        PlcBlockEntity target = null;
        for (var peer : DataNetwork.controllers(level, host.getBlockPos())) {
            var other = peer.onlineRack(level);
            if (other == null) continue;
            for (var card : other.cards) {
                var nic = card.nic();
                if (nic.local() == source.local()) return false;
                if (nic.local() != source.peer()) continue;
                if (receiver != null || !nic.accepts(source)) return false;
                receiver = nic;
                target = peer;
            }
        }
        if (receiver == null) return false;
        var route = DataNetwork.route(level, host, target);
        return route != null && route.connected(level) && route.sendFrame(level, payload.length)
                && receiver.receive(source, payload);
    }

    void capture(ServerLevel level) {
        for (int i = 0; i < cards.length; i++) {
            if (type[i] == 0) continue;
            var face = i == 0 ? Direction.NORTH : Direction.SOUTH;
            var at = host.getBlockPos().relative(face);
            int signal = level.isLoaded(at) ? level.getSignal(at, face) : 0;
            pins[i] = new Spi.Pins(signal, type[i] == Spi.FAST_NETWORK ? DataNetwork.FAST : DataNetwork.BASE,
                    host.room().memberCount(), host.room().pendingCount(), host.room().sentBytes());
            sent[i] = false;
        }
    }

    void commit(PlcRuntime active, long now) {
        commit(active.machine().bios(), now, false);
    }

    void commitReset(Bios bios, long now) {
        commit(bios, now, true);
    }

    private void commit(Bios bios, long now, boolean reset) {
        for (int i = 0; i < cards.length; i++) {
            if (type[i] == 0 || pins[i] == null) continue;
            var window = bios.devices().slot(i);
            if (window == null) continue;
            sent[i] = reset ? cards[i].commit(window, type[i], pins[i], now) != null
                    : cards[i].commit(window, type[i], pins[i], now, drivers[i]) != null;
        }
    }

    CompoundTag exchange(int slot, int frame, long now) {
        if (slot < 0 || slot > 1 || type[slot] == 0 || pins[slot] == null || host.runtime() == null)
            throw new IllegalArgumentException("SPI_NO_CARD");
        if (sent[slot]) throw new IllegalArgumentException("SPI_BUSY");
        var window = host.runtime().machine().bios().devices().slot(slot);
        if (window == null) throw new IllegalArgumentException("SPI_NO_CARD");
        sent[slot] = true;
        int rx = cards[slot].transfer(type[slot], frame, pins[slot], now, drivers[slot]);
        cards[slot].reply(window, rx);
        if (rx < 0) throw new IllegalArgumentException("SPI_FRAME");
        var reply = new CompoundTag();
        reply.putDouble("rx", rx);
        reply.putDouble("clocks", Spi.CLOCKS);
        reply.putDouble("card", type[slot]);
        return reply;
    }

    void reset() {
        for (var keyboard : keyboards) if (keyboard != null) keyboard.release();
        for (var card : cards) card.reset();
        if (host.getLevel() instanceof ServerLevel level) tick(level, 0, false);
    }

    void tick(ServerLevel level, long now, boolean running) {
        for (var keyboard : keyboards) if (keyboard != null) keyboard.tick(level);
        boolean changed = false;
        for (int i = 0; i < high.length; i++) {
            boolean on = running && type[i] == Spi.ADC_PWM && cards[i].output(now);
            if (high[i] != on) {
                high[i] = on;
                changed = true;
            }
        }
        if (changed) level.updateNeighborsAt(host.getBlockPos(), host.getBlockState().getBlock());
    }

    int signal(Direction face, int fallback) {
        int slot = face == Direction.WEST ? 0 : face == Direction.EAST ? 1 : -1;
        return slot < 0 || type[slot] != Spi.ADC_PWM ? fallback : high[slot] ? 15 : 0;
    }
}
