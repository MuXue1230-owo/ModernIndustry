package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.cpu.Processor.Continuation;
import io.github.muxue1230.mi.plc.cpu.Processor.Request;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.peripheral.*;
import io.github.muxue1230.mi.plc.runtime.Binary.Reader;
import io.github.muxue1230.mi.plc.runtime.Binary.Writer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import static io.github.muxue1230.mi.plc.bus.Region.*;

/** World-only, versioned scan boundary. Never stored on a ROM, program card or configuration copier. */
public final class MachineSnapshot {
    private MachineSnapshot() {}
    private static final int MAGIC = 0x5350494d; // MIPS (MI PLC state)
    private static final int VERSION = 3;
    static final int LIMIT = 1 << 20;
    static int limit(MemoryLayout layout) {
        return LIMIT + 256 + Math.ceilDiv(layout.highRam(), 4096) * 4100;
    }

    private static final Region[] BANKS = {IVT, LOW_RAM, EXT_RAM, NVRAM, IO_IN, IO_OUT};

    private static int size(MemoryLayout layout, Region bank) {
        return switch (bank) {
            case EXT_RAM -> layout.extendedRam();
            case NVRAM -> layout.nvramBytes();
            default -> bank.size();
        };
    }

    static void continuation(Writer w, Continuation state) {
        w.i32(state.pc());
        w.i32(state.flags());
        w.u16(state.depth());
        w.i32(state.lowestSp());
        w.bool(state.checkpoint());
        w.u8(state.status().ordinal());
        Request request = state.request();
        w.bool(request != null);
        if (request != null) {
            w.i32(request.instance());
            w.i32(request.command());
            w.i64(request.sequence());
            w.i64(request.scan());
            w.i32(request.arg0());
            w.i32(request.arg1());
        }
        int[] registers = state.registers();
        w.u8(registers.length);
        for (int value : registers) w.i32(value);
        w.blob(state.stack());
    }

    static Continuation continuation(Reader r) {
        int pc = r.i32(), flags = r.i32(), depth = r.u16(), lowest = r.i32();
        boolean checkpoint = r.bool();
        var status = r.choice(Processor.Status.values());
        var request = r.bool() ? new Request(r.i32(), r.i32(), r.i64(), r.i64(), r.i32(), r.i32()) : null;
        int[] registers = new int[r.u8()];
        for (int i = 0; i < registers.length; i++) registers[i] = r.i32();
        return new Continuation(pc, flags, depth, lowest, checkpoint, status, request, registers,
                r.blob(LOW_RAM.size()));
    }

    private static void values(Writer w, List<Integer> values) {
        w.u16(values.size());
        values.forEach(w::i32);
    }

    private static List<Integer> values(Reader r, int max) {
        int size = r.u16();
        if (size > max) throw new IllegalArgumentException("Too many register values");
        var values = new ArrayList<Integer>(size);
        for (int i = 0; i < size; i++) values.add(r.i32());
        return values;
    }

    private static void timer(Writer w, Timers.ChannelState t) {
        w.i32(t.count());
        w.i32(t.reload());
        w.i32(t.control());
        w.bool(t.expired());
    }

    private static Timers.ChannelState timer(Reader r) {
        return new Timers.ChannelState(r.i32(), r.i32(), r.i32(), r.bool());
    }

    private static void card(Writer w, ExpansionWindow.State slot) {
        w.bool(slot != null);
        if (slot == null) return;
        w.string(slot.card().id());
        w.u16(slot.card().registers().size());
        for (var reg : slot.card().registers()) {
            w.u16(reg.offset());
            w.u8(reg.width());
            w.i32(reg.resetValue());
            w.i32(reg.waitCycles());
            w.u8(reg.access().ordinal());
        }
        values(w, slot.values());
        values(w, slot.dirty());
    }

    private static ExpansionWindow.State card(Reader r, ExpansionWindow slot) {
        if (r.bool() != (slot != null)) throw new IllegalArgumentException("Expansion slot changed");
        if (slot == null) return null;
        var card = slot.save().card();
        int size = card.registers().size();
        if (!card.id().equals(r.name()) || r.u16() != size) throw new IllegalArgumentException("Expansion card changed");
        for (var reg : card.registers()) {
            if (r.u16() != reg.offset() || r.u8() != reg.width() || r.i32() != reg.resetValue()
                    || r.i32() != reg.waitCycles() || r.u8() != reg.access().ordinal()) {
                throw new IllegalArgumentException("Expansion register changed");
            }
        }
        return new ExpansionWindow.State(card, values(r, size), values(r, size));
    }

    private static void devices(Writer w, Peripherals.State state) {
        w.i32(state.irq().mask());
        w.i32(state.irq().pending());
        var g = state.gpio();
        w.i32(g.direction());
        w.i32(g.input());
        w.i32(g.output());
        w.i32(g.enable());
        w.i32(g.rising());
        w.i32(g.falling());
        w.i32(g.pending());
        timer(w, state.timers().first());
        timer(w, state.timers().second());
        var u = state.uart();
        w.bool(u.enabled());
        w.i32(u.divisor());
        w.i32(u.irqEnable());
        w.i32(u.events());
        w.i32(u.receiving());
        w.i64(u.rxRemaining());
        w.i64(u.txRemaining());
        values(w, u.rx());
        values(w, u.tx());
        values(w, u.sent());
        card(w, state.first());
        card(w, state.second());
    }

    private static Peripherals.State devices(Reader r, Peripherals onBoard) {
        return new Peripherals.State(new InterruptController.State(r.i32(), r.i32()),
                new Gpio.State(r.i32(), r.i32(), r.i32(), r.i32(), r.i32(), r.i32(), r.i32()),
                new Timers.State(timer(r), timer(r)),
                new Uart.State(r.bool(), r.i32(), r.i32(), r.i32(), r.i32(), r.i64(), r.i64(),
                        values(r, 16), values(r, 16), values(r, 16)),
                card(r, onBoard.slot(0)), card(r, onBoard.slot(1)));
    }

    private static void hardware(Writer w, Hardware hw) {
        w.u8(hw.cpu().isa().id);
        w.u8(hw.cpu().bits());
        w.bool(hw.cpu().fpu());
        w.i32(hw.romBytes());
        values(w, hw.ram());
        values(w, hw.nvram());
    }

    static byte[] write(PlcMachine machine, TaskScheduler tasks, boolean central) {
        return write(machine.bios(), machine.identity(), machine.stackPeak(), tasks, central, null);
    }

    public static int firmwareLimit(Bios bios) { return limit(bios.cpu().bus().layout()); }

    public static byte[] firmware(Bios bios, String identity, int[] controls) {
        return write(bios, identity, bios.cpu().stackUsed(), null, false, controls);
    }

    private static final int BOOT = 0x4250494d; // MIPB, standalone B bank, no application task queue.

    private static byte[] write(Bios bios, String identity, int peak, TaskScheduler tasks, boolean central,
                                int[] controls) {
        var w = new Writer(LIMIT - 4);
        var cpu = bios.cpu();
        var bus = cpu.bus();
        w.i32(tasks == null ? BOOT : MAGIC);
        w.u16(VERSION);
        w.string(identity);
        w.string(bios.rescueDigest());
        w.bool(central);
        hardware(w, cpu.boot().hardware());
        w.i32(peak);
        w.i64(cpu.scan());
        w.i32(cpu.dtMs());
        w.i64(cpu.ticks());
        w.i64(cpu.commandSequence());
        w.u8(bus.target().bits());
        w.i32(bus.addressLimit());
        if (tasks == null) {
            w.i32(cpu.savedInterruptFlags());
            for (int value : controls) w.i32(value);
            continuation(w, cpu.suspendBoard());
        } else continuation(w, cpu.suspend());

        // The bank sizes are known from the installed hardware. A shorter
        // record stores only nonzero blocks. Dense data never grows on disk.
        byte[] header = w.finish();
        var layout = bus.layout();
        int fixed = header.length + 4;
        int[] lengths = new int[BANKS.length];
        for (int i = 0; i < BANKS.length; i++) {
            lengths[i] = Math.min(size(layout, BANKS[i]), bus.sparseBank(BANKS[i], null));
            fixed += Integer.BYTES + lengths[i];
        }
        if (fixed > LIMIT) throw new IllegalArgumentException("Binary record too large");
        w = new Writer(LIMIT - fixed);
        devices(w, bios.devices().save());
        w.i32(bios.worldTick());
        var pending = bios.events();
        w.u16(pending.size());
        for (var event : pending) {
            w.u8(event.service());
            w.u8(event.value());
        }
        if (tasks != null) tasks.save(w);
        byte[] tail = w.finish();
        int size = fixed + tail.length + bus.extensionSize();
        if (size > limit(layout)) throw new IllegalArgumentException("Board record too large");
        var record = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        record.put(header);
        for (int i = 0; i < BANKS.length; i++) {
            record.putInt(lengths[i]);
            if (lengths[i] == size(layout, BANKS[i])) bus.copySavedBank(BANKS[i], record);
            else if (lengths[i] != 0 && bus.sparseBank(BANKS[i], record) != lengths[i])
                throw new IllegalStateException("Bank changed during save");
        }
        bus.writeExtension(record);
        record.put(tail);
        return Binary.finishChecked(record);
    }

    private static void readBank(Reader r, MemoryBus bus, Region bank, int count, int version) {
        int bytes = r.i32();
        if (bytes == count) {
            if (count != 0) bus.initialize(bank.base, r.raw(count));
            return;
        }
        if (version < 3 || bytes < 0 || bytes > count || bytes > r.remainder().remaining())
            throw new IllegalArgumentException("Bank size mismatch");
        if (bytes == 0) {
            bus.clearSavedBank(bank);
            return;
        }
        // Never allocate from an on-disk length. The installed chip bounds the
        // expansion. Require canonical order, including for a partial last block.
        byte[] data = new byte[count];
        int previous = -1;
        while (bytes > 0) {
            if (bytes < Short.BYTES) throw new IllegalArgumentException("Truncated bank index");
            int start = r.u16() * MemoryBus.SAVE_BLOCK;
            int n = Math.min(MemoryBus.SAVE_BLOCK, count - start);
            if (start <= previous || n <= 0 || bytes - Short.BYTES < n)
                throw new IllegalArgumentException("Invalid bank block");
            r.remainder().get(data, start, n);
            previous = start;
            bytes -= Short.BYTES + n;
        }
        bus.initialize(bank.base, data);
    }

    static int read(PlcMachine machine, TaskScheduler tasks, boolean central, byte[] bytes) {
        return read(machine.bios(), machine.identity(), tasks, central, bytes, null);
    }

    public static void restoreFirmware(Bios bios, String identity, byte[] bytes, int[] controls) {
        read(bios, identity, null, false, bytes, controls);
    }

    private static int read(Bios bios, String identity, TaskScheduler tasks, boolean central, byte[] bytes,
                            int[] controls) {
        var cpu = bios.cpu();
        var bus = cpu.bus();
        var r = Binary.verify(bytes, limit(bus.layout()));
        var hw = cpu.boot().hardware();
        if (r.i32() != (tasks == null ? BOOT : MAGIC)) throw new IllegalArgumentException("Invalid PLC boundary");
        int version = r.u16();
        if (version < (tasks == null ? 2 : 1) || version > VERSION || !identity.equals(r.name())
                || !bios.rescueDigest().equals(r.name()) || r.bool() != central
                || r.u8() != hw.cpu().isa().id || r.u8() != hw.cpu().bits() || r.bool() != hw.cpu().fpu()
                || r.i32() != hw.romBytes() || !hw.ram().equals(values(r, 4)) || !hw.nvram().equals(values(r, 4))) {
            throw new IllegalArgumentException("PLC snapshot or hardware mismatch");
        }
        int peak = r.i32();
        long scan = r.i64();
        int dt = r.i32();
        long ticks = r.i64(), sequence = r.i64();
        int bits = r.u8(), limit = r.i32();
        if (peak < 0 || peak > LOW_RAM.size()
                || scan > 0 && dt != (tasks == null ? 50 : bios.layout().scanTicks() * 50)) {
            throw new IllegalArgumentException("Invalid scan state");
        }
        if (bus.configured().isa() == io.github.muxue1230.mi.plc.Target.Isa.CISC) {
            bus.setCiscBits(bits);
            if (bits == 32) bus.setAddressLimit(limit);
        }
        if (bits != bus.target().bits() || limit != bus.addressLimit()) throw new IllegalArgumentException("Wrong CPU mode");
        int interrupt = -1;
        if (tasks == null) {
            interrupt = r.i32();
            for (int i = 0; i < controls.length; i++) controls[i] = r.i32();
            cpu.restoreInterruptFlags(-1);
        }
        var main = continuation(r);
        if (tasks != null && main.status() == Processor.Status.RUNNING && (scan != 0 || main.pc() != cpu.boot().entry())) {
            throw new IllegalArgumentException("Not a scan boundary");
        }
        var layout = bus.layout();
        for (var bank : BANKS) readBank(r, bus, bank, size(layout, bank), version);
        if (version == 1) bus.resetExtension();
        else {
            // The board precedes device and task continuations. They may resume
            // through mappings that do not exist on a cold reset.
            bus.readExtension(r.remainder());
        }
        cpu.restoreBoundary(scan, dt, ticks, sequence, main);
        bios.devices().restore(devices(r, bios.devices()));
        int tick = r.i32();
        var events = new ArrayList<Bios.Event>();
        int n = r.u16();
        if (n > 256) throw new IllegalArgumentException("Too many BIOS events");
        for (int i = 0; i < n; i++) events.add(new Bios.Event(r.u8(), r.u8()));
        bios.restoreBoundary(tick, events);
        if (tasks == null) cpu.restoreInterruptFlags(interrupt);
        else tasks.load(r);
        r.end();
        return peak;
    }
}
