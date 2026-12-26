package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.BoardBridge;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.image.Section;
import io.github.muxue1230.mi.plc.peripheral.ExpansionWindow;
import io.github.muxue1230.mi.plc.peripheral.Spi;
import io.github.muxue1230.mi.plc.peripheral.Peripherals;
import io.github.muxue1230.mi.plc.profile.CpuProfile;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.Binary;
import io.github.muxue1230.mi.plc.runtime.FaultTrace;
import io.github.muxue1230.mi.plc.runtime.ProgramLayout;
import io.github.muxue1230.mi.plc.runtime.MachineSnapshot;

import java.util.List;

/**
 * Removable B bank. The fixed reset stub at 0040 enters the selected MIRM at its linked
 * address. A SPI write suspends this CPU until a powered board clocks the card.
 * The guest controls the installed hardware and may pass SRAM to the MAIN loader.
 * It never receives a host callback or the application's command mailbox.
 */
public final class BoardBios {
    public static final int READ_MAIN = 0x14, INFO = 0x15, DECISION = 0x17, VIDEO_VECTOR = 0x18;
    public static final int INPUT_ENABLE = 0x16, INPUT_REPLY = 0x19;
    public static final int INPUT_SLOT = 14, INPUT_FRAME = 15;
    public static final int READ_LIB = 0x1d, KEEP_ADDRESS = 0x1e, KEEP_BYTES = 0x1f;
    /** Historical preview limits. A physical board can stay in its B bank indefinitely. */
    public static final int MAX_BOOT_CYCLES = 196608, MAX_FRAMES = 1024;

    /** Source lookup is optional. The original hardware fault remains authoritative. */
    public static final class BootFault extends IllegalArgumentException {
        private final CpuFault fault;
        private final int sourcePc;

        private BootFault(CpuFault fault, FaultTrace trace) {
            super("BIOS_" + fault.code().name() + " PC=0x" + Integer.toHexString(fault.pc()));
            this.fault = fault;
            sourcePc = trace == null ? fault.pc() : trace.locate(fault.pc());
        }

        public CpuFault fault() { return fault; }
        public int sourcePc() { return sourcePc; }
    }

    /** A suspended reset owns the CPU until the next powered clock or pending TX. */
    public static final class Result {
        private final String identity;
        private final long cycles;
        private final int programBytes, stackPeak, hold, frames;
        private final List<Bios.Event> events;
        private final Video video;
        private final BiosInput[] inputs;
        private final Session pending;
        private final int address;
        private byte[] carry;
        private final MemoryBus.Media media;
        private MemoryBus.State board;
        private int clock = -1;
        private Peripherals.State devices;

        private Result(Session run, boolean waiting) {
            var ctl = run.control;
            var bios = ctl.bios;
            var cpu = bios.cpu();
            identity = run.identity;
            cycles = cpu.ticks();
            programBytes = bios.layout().programBytes();
            stackPeak = cpu.stackUsed();
            hold = waiting ? 0 : ctl.hold;
            frames = run.frames;
            events = waiting ? bios.events() : bios.drainEvents();
            video = waiting || ctl.vector == 0 ? null : new Video(cpu, ctl.vector);
            inputs = waiting || hold != 0 ? null : ctl.inputs(ctl.inputMask);
            pending = waiting ? run : null;
            address = ctl.address;
            media = waiting ? null : cpu.bus().media();
            if (!waiting && hold == 0) {
                var bridge = cpu.bus().bridge();
                if ((bridge.control() & BoardBridge.KEEP_BOARD) != 0) {
                    board = cpu.bus().save();
                    devices = bios.devices().save();
                } else {
                    // A clock-only handoff leaves MAIN's DATA, IVT and mappings intact.
                    if ((bridge.control() & BoardBridge.KEEP_CLOCK) != 0) clock = bridge.clock();
                    if (ctl.length != 0) carry = cpu.bus().snapshot(address, ctl.length);
                }
            }
        }

        public String identity() { return identity; }
        public long cycles() { return cycles; }
        public int programBytes() { return programBytes; }
        public int stackPeak() { return stackPeak; }
        public int hold() { return hold; }
        public boolean held() { return hold != 0; }
        public int frames() { return frames; }
        public List<Bios.Event> events() { return events; }
        public Video video() { return video; }
        public int videoEntry() { return video == null ? 0 : video.entry; }
        public boolean waiting() { return pending != null; }
        public Spi.Input input(int slot) { return inputs == null ? null : inputs[slot]; }
        public int inputMask() { return (input(0) == null ? 0 : 1) | (input(1) == null ? 0 : 2); }

        public Bios machine() {
            if (!waiting() || frames != pending.frames) throw new IllegalStateException("BIOS_NOT_WAITING");
            return pending.control.bios;
        }

        public boolean pendingTx() { return waiting() && pending.tx(); }
        public int busyCycles() { return waiting() ? pending.busy : 0; }
        public double busyWatts() { return waiting() ? pending.watts : 0; }
        public int cycleBudget() {
            return waiting() ? machine().cpu().bus().bridge().budget(pending.budget, 1) : 0;
        }

        public int boundaryLimit() { return MachineSnapshot.firmwareLimit(machine()); }

        /** Never serialize an unacknowledged output edge. ROMs and application
         * media are matched by content, not copied into a world checkpoint. */
        public byte[] saveBoundary() {
            var bios = machine();
            if (pending.tx()) throw new IllegalStateException("BIOS_TX_PENDING");
            var c = pending.control;
            return MachineSnapshot.firmware(bios, pending.mediaId(), new int[]{
                    c.hold, c.vector, c.address, c.length, c.inputMask, (int) pending.debt});
        }

        public Result resumeBoundary(byte[] record) {
            var bios = machine();
            int[] values = new int[6];
            var prior = bios.save();
            try {
                MachineSnapshot.restoreFirmware(bios, pending.mediaId(), record, values);
                var cpu = bios.cpu();
                if (pending.tx() || cpu.scan() > Integer.MAX_VALUE - 1 || cpu.request() != null
                        || values[3] != 0 && !cpu.bus().layout().inRam(values[2], values[3])
                        || (values[4] & ~3) != 0 || values[5] < 0 || values[5] > 800_000)
                    throw new IllegalArgumentException("BIOS_BOUNDARY");
            } catch (RuntimeException failure) {
                bios.restore(prior);
                throw new IllegalArgumentException("BIOS_BOUNDARY", failure);
            }
            var c = pending.control;
            c.hold = values[0];
            c.vector = values[1];
            c.address = values[2];
            c.length = values[3];
            c.inputMask = values[4];
            pending.debt = values[5];
            pending.frames = (int) bios.cpu().scan();
            bios.cpu().schedule(c.profile);
            return new Result(pending, true);
        }

        /** Resume only after the physical card accepted the latched write. Stale handles cannot replay it. */
        public Result resume(long tick) { return resume(tick, cycleBudget()); }

        public Result resume(long tick, int available) {
            var bios = machine();
            if (pending.tx()) throw new IllegalStateException("BIOS_TX_PENDING");
            if (available <= 0) throw new IllegalArgumentException("Unpowered board");
            bios.beginScan(++pending.frames, tick, 50);
            return pending.run(available);
        }

        /** The selected SRAM range survives POST at the same physical address. */
        public void handoff(Bios primary) {
            if (waiting() || held()) throw new IllegalStateException("BIOS_HANDOFF");
            var bus = primary.cpu().bus();
            media.attach(bus);
            if (board != null) {
                bus.inherit(board);
                primary.devices().restore(devices);
                board = null;
                devices = null;
            }
            if (clock >= 0) {
                bus.bridge().programClock(clock);
                clock = -1;
            }
            if (carry == null) return;
            if (!bus.layout().inRam(address, carry.length)) throw new IllegalArgumentException("BIOS_SRAM_RANGE");
            bus.initialize(address, carry);
            carry = null;
        }

        /** A restored MAIN boundary has already consumed its boot effects. Never replay TX or copy SRAM over it. */
        public Result completed(String digest, int count, long ticks, int peak, int entry) {
            return completed(digest, count, ticks, peak, entry, 0);
        }

        public Result completed(String digest, int count, long ticks, int peak, int entry, int mask) {
            var cpu = machine().cpu();
            if (!identity.equals(digest) || count < 1 || ticks < cycles
                    || peak < stackPeak || peak > Region.LOW_RAM.size())
                throw new IllegalArgumentException("BIOS_BOUNDARY");
            return new Result(this, count, ticks, peak, entry == 0 ? null : new Video(cpu, entry),
                    pending.control.inputs(mask));
        }

        private Result(Result first, int count, long ticks, int peak, Video restored, BiosInput[] inputs) {
            identity = first.identity;
            media = first.machine().cpu().bus().media();
            programBytes = first.programBytes;
            frames = count;
            cycles = ticks;
            stackPeak = peak;
            video = restored;
            this.inputs = inputs;
            hold = address = 0;
            events = List.of();
            pending = null;
        }
    }

    /** A banked ROM interrupt routine. No writable sections persist past boot. */
    public static final class Video {
        final Firmware rom;
        final int entry;

        private Video(Processor cpu, int entry) {
            this.entry = entry;
            rom = ProgramLayout.withoutDirectory(cpu.boot().firmware());
            var text = rom.text(cpu.boot().target().isa());
            if (entry < text.address() || entry >= text.end()) throw new IllegalArgumentException("BIOS_VIDEO_ENTRY");
            var code = text.bytes();
            int pos = 0;
            while (pos < entry - text.address()) {
                pos += text.target().isa() == Target.Isa.RISC ? 4 : CiscInstruction.decode(text.target(), code, pos).length();
            }
            if (pos != entry - text.address()) throw new IllegalArgumentException("BIOS_VIDEO_ENTRY");
            for (var section : rom.sections()) {
                if (section.type().metadata() || section.type().text() && section != text) continue;
                if (!(section.type().text() || section.type() == Section.Type.RODATA)
                        || section.address() < Region.USER_ROM.base || section.end() > BiosDisplay.APERTURE) {
                    throw new IllegalArgumentException("BIOS_VIDEO_LAYOUT");
                }
            }
        }
    }

    private BoardBios() {}

    /** Complete, editable user program. The onboard firmware never assembles or selects this listing. */
    public static String diagnosticSource(Target cpu) {
        String language = cpu.isa() == Target.Isa.RISC ? "risc_asm" : "cisc_asm";
        return "#!MI-PLC 2\n#@target bios\n#@language " + language
                + "\n#@name MI Diagnostics\n" + DisplayRom.listing(cpu, "diagnostic");
    }

    /** Exercise the two connector states on scratch SRAM before a game or offline burn. */
    public static void checkConsole(Hardware board, Result startup) {
        if (startup.video() == null) return;
        try {
            var probe = new BiosDisplay(board, null, startup);
            probe.present(null, BiosDisplay.Pins.ON, startup.events());
            probe.present(null, BiosDisplay.Pins.OFF, List.of());
        } catch (IllegalStateException failed) {
            throw new IllegalArgumentException("BIOS_VIDEO " + failed.getMessage(), failed);
        }
    }

    /** Execute exactly one reset. A return code of zero requests the main bank. */
    public static Result reset(Hardware board, int capacity, byte[] image, byte[] main, Bios.Options options,
                               CpuProfiles profiles) {
        return reset(board, capacity, image, main, options, profiles, false);
    }

    public static Result reset(Hardware board, int capacity, byte[] image, byte[] main, Bios.Options options,
                               CpuProfiles profiles, boolean traceFaults) {
        return reset(board, capacity, image, main, new byte[0], options, profiles, traceFaults);
    }

    public static Result reset(Hardware board, int capacity, byte[] image, byte[] main, byte[] library,
                               Bios.Options options, CpuProfiles profiles, boolean traceFaults) {
        var hw = new Hardware(board.cpu(), capacity, board.ram(), board.nvram());
        var result = Bios.post(hw, image, null, new byte[Region.IO_OUT.size()], options);
        if (!result.ready()) throw result.failure();
        return start(result.machine(), board.romBytes(), main, library, profiles, traceFaults);
    }

    /** Consume the fresh B-bank POST once. The CLI uses this path after inspecting the target type. */
    public static Result start(Bios bios, int mainCapacity, byte[] main, CpuProfiles profiles) {
        return start(bios, mainCapacity, main, profiles, false);
    }

    public static Result start(Bios bios, int mainCapacity, byte[] main, CpuProfiles profiles, boolean traceFaults) {
        return start(bios, mainCapacity, main, new byte[0], profiles, traceFaults);
    }

    public static Result start(Bios bios, int mainCapacity, byte[] main, byte[] library, CpuProfiles profiles,
                               boolean traceFaults) {
        var program = bios.layout();
        var cpu = bios.cpu();
        if (!program.contract().target().equals("bios")) throw new IllegalArgumentException("TARGET_MISMATCH bios");
        cpu.bus().mount(BoardBridge.MAIN, main);
        cpu.bus().mount(BoardBridge.LIB, library);

        var profile = profiles.select(cpu.boot().hardware().cpu()).profile();
        var control = new Control(bios, mainCapacity, main, library, profile);
        cpu.services(control::invoke);
        cpu.schedule(profile);
        return new Session(control, profile.budget(true), traceFaults).run(Integer.MAX_VALUE);
    }

    private static final class Session {
        final Control control;
        final int budget;
        final String identity;
        final FaultTrace trace;
        final ExpansionWindow first, second;
        int frames, busy;
        double watts;
        long debt;

        Session(Control control, int budget, boolean traceFaults) {
            this.control = control;
            this.budget = budget;
            var bios = control.bios;
            identity = Binary.digest(Mirm.write(bios.cpu().boot().firmware()));
            trace = traceFaults ? new FaultTrace(bios) : null;
            first = spi(bios.devices().slot(0));
            second = spi(bios.devices().slot(1));
        }

        private static ExpansionWindow spi(ExpansionWindow slot) {
            return slot != null && Spi.matches(slot.card()) ? slot : null;
        }

        private String mediaIdentity;

        String mediaId() {
            if (mediaIdentity == null) mediaIdentity = identity + "/" + control.mainCapacity + "/"
                    + Binary.digest(control.main) + "/" + Binary.digest(control.library);
            return mediaIdentity;
        }

        boolean tx() {
            return first != null && first.pending(Spi.TX) || second != null && second.pending(Spi.TX);
        }

        Result run(int available) {
            var cpu = control.bios.cpu();
            var registers = cpu.bus().bridge();
            // Reset firmware retains the legacy per-frame allowance until it
            // selects an oscillator frequency. An instruction straddling a tick
            // retires once and the excess is debited from the next tick.
            int clock = registers.clock();
            int nominal = registers.budget(budget, 1);
            int allowance = Math.min(available, nominal);
            long start = cpu.ticks();
            long end = start + allowance - debt;
            cpu.prepareScan(control.profile, -1);
            while (cpu.runnable() && cpu.ticks() < end) {
                cpu.runFirmwareStep(end - cpu.ticks());
                if (cpu.fault() != null) throw new BootFault(cpu.fault(), trace);
                if (tx()) break;
            }
            // Carry only work, never clock cycles slept in WFI/HLT, into the heat and power sample.
            busy = (int) Math.min(allowance, debt + cpu.ticks() - start);
            watts = control.profile.watts(busy, clock == 0 ? allowance : nominal, clock);
            debt = Math.max(0, cpu.ticks() - end);
            if (tx() || cpu.runnable()) return new Result(this, true);
            if (cpu.status() == Processor.Status.WAITING || (registers.control() & BoardBridge.RESIDENT) != 0) {
                if (cpu.request() != null) throw new IllegalArgumentException("BIOS_NO_MAILBOX");
                if (cpu.ticks() < end) cpu.idle(end - cpu.ticks());
                return new Result(this, true);
            }
            if (cpu.inHandler()) throw new IllegalArgumentException("BIOS_HANDOFF");
            return new Result(this, false);
        }
    }

    private static final class Control {
        private final Bios bios;
        private final int mainCapacity;
        private final CpuProfile profile;
        private final byte[] main, library;
        private int hold, vector, address, length, inputMask;

        Control(Bios bios, int mainCapacity, byte[] main, byte[] library, CpuProfile profile) {
            this.bios = bios;
            this.profile = profile;
            this.mainCapacity = mainCapacity;
            if (library.length > 262144) throw new IllegalArgumentException("BIOS_LIB_SIZE");
            this.main = main.clone();
            this.library = library.clone();
        }

        private int inputSlots() {
            int mask = 0;
            for (int i = 0; i < 2; i++) {
                var slot = Session.spi(bios.devices().slot(i));
                if (slot != null && slot.card().registers().getFirst().resetValue() == Spi.HID) mask |= 1 << i;
            }
            return mask;
        }

        private BiosInput[] inputs(int mask) {
            if (mask == 0) return null;
            if ((mask & ~inputSlots()) != 0) throw new IllegalArgumentException("BIOS_INPUT_SLOT");
            var services = new BiosInput[2];
            for (int i = 0; i < services.length; i++)
                if ((mask & (1 << i)) != 0) services[i] = new BiosInput(bios, i, main.length, profile);
            return services;
        }

        private void invoke(Processor cpu, int number) {
            int arg = Bios.argument(cpu, number == READ_MAIN || number == READ_LIB || number == DECISION
                    || number == KEEP_ADDRESS || number == KEEP_BYTES || number == INPUT_ENABLE);
            switch (number) {
                case INFO -> {
                    if (arg == 10) Bios.result(cpu, mainCapacity);
                    else if (arg == 11) Bios.result(cpu, main.length);
                    else if (arg == 12) Bios.result(cpu, library.length);
                    else if (arg == 13) Bios.result(cpu, cpu.boot().target().bits());
                    else bios.service(cpu, number);
                }
                case INPUT_ENABLE -> {
                    if ((arg & ~3) != 0) cpu.trap(CpuFault.Code.FAULT_CAPABILITY, number);
                    inputMask = arg & inputSlots();
                    Bios.result(cpu, inputMask);
                }
                case READ_MAIN -> Bios.result(cpu, arg < 0 || arg >= main.length ? -1 : main[arg] & 255);
                case READ_LIB -> Bios.result(cpu, arg < 0 || arg >= library.length ? -1 : library[arg] & 255);
                case KEEP_ADDRESS -> {
                    address = arg;
                    length = 0;
                    Bios.result(cpu, 0);
                }
                case KEEP_BYTES -> {
                    if (arg != 0 && (!cpu.bus().layout().inRam(address, arg)
                            || !MemoryLayout.reachable(cpu.boot().target(), address, arg))) {
                        cpu.trap(CpuFault.Code.FAULT_CAPABILITY, number);
                    }
                    length = arg;
                    Bios.result(cpu, length);
                }
                case DECISION -> {
                    hold = arg;
                    cpu.setRegister(0, 0);
                }
                case VIDEO_VECTOR -> {
                    vector = arg;
                    cpu.setRegister(0, 0);
                }
                case 0x21 -> cpu.trap(CpuFault.Code.FAULT_CAPABILITY, number);
                default -> bios.service(cpu, number);
            }
        }
    }
}
