package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.image.Section;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.Binary;
import io.github.muxue1230.mi.plc.runtime.FaultTrace;
import io.github.muxue1230.mi.plc.runtime.ProgramLayout;

import java.util.List;

/**
 * Removable B bank. The fixed reset stub at 0040 enters the selected MIRM at its linked
 * address. Only the boot decision, optional video vector and output FIFO cross the handoff.
 * The main image then gets its own POST and initialised SRAM. No second program runs in
 * parallel, and an untrusted boot image has no world, device output or mailbox authority.
 */
public final class BoardBios {
    public static final int READ_MAIN = 0x14, INFO = 0x15, DECISION = 0x17, VIDEO_VECTOR = 0x18;
    public static final int MAX_BOOT_CYCLES = 196608;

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

    public record Result(String identity, long cycles, int programBytes, int stackPeak,
                         int hold, List<Bios.Event> events, Video video) {
        public Result { events = List.copyOf(events); }
        public boolean held() { return hold != 0; }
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
        var hw = new Hardware(board.cpu(), capacity, board.ram(), board.nvram());
        var result = Bios.post(hw, image, null, new byte[Region.IO_OUT.size()], options);
        if (!result.ready()) throw result.failure();
        return start(result.machine(), board.romBytes(), main, profiles, traceFaults);
    }

    /** Consume the fresh B-bank POST once. The CLI uses this path after inspecting the target type. */
    public static Result start(Bios bios, int mainCapacity, byte[] main, CpuProfiles profiles) {
        return start(bios, mainCapacity, main, profiles, false);
    }

    public static Result start(Bios bios, int mainCapacity, byte[] main, CpuProfiles profiles, boolean traceFaults) {
        var program = bios.layout();
        var cpu = bios.cpu();
        var metadata = cpu.boot().metadata();
        if (!program.contract().target().equals("bios")) throw new IllegalArgumentException("TARGET_MISMATCH bios");
        if (!program.contract().bindings().isEmpty() || !program.libraries().isEmpty() || !program.tasks().isEmpty()
                || !program.commands().isEmpty() || !metadata.io().isEmpty() || !metadata.mailboxes().isEmpty()
                || cpu.boot().firmware().retainBytes() != 0) throw new IllegalArgumentException("BIOS_BOOT_LAYOUT");

        var control = new Control(bios, mainCapacity, main);
        cpu.services(control::invoke);
        var profile = profiles.select(cpu.boot().hardware().cpu()).profile();
        cpu.schedule(profile);
        var trace = traceFaults ? new FaultTrace(bios) : null;
        long cycles = cpu.run(Math.min(profile.budget(true), MAX_BOOT_CYCLES));
        if (cpu.status() != Processor.Status.HALTED || cpu.inHandler()) {
            if (cpu.fault() != null) throw new BootFault(cpu.fault(), trace);
            throw new IllegalArgumentException("BIOS_HANDOFF");
        }
        Video video = control.vector == 0 ? null : new Video(cpu, control.vector);
        return new Result(Binary.digest(Mirm.write(cpu.boot().firmware())), cycles, program.programBytes(),
                cpu.stackUsed(), control.hold, bios.drainEvents(), video);
    }

    private static final class Control {
        private final Bios bios;
        private final int mainCapacity;
        private final byte[] main;
        private int hold, vector;

        Control(Bios bios, int mainCapacity, byte[] main) {
            this.bios = bios;
            this.mainCapacity = mainCapacity;
            this.main = main;
        }

        private void invoke(Processor cpu, int number) {
            int arg = Bios.argument(cpu, number == READ_MAIN || number == DECISION);
            switch (number) {
                case INFO -> {
                    if (arg == 10) Bios.result(cpu, mainCapacity);
                    else if (arg == 11) Bios.result(cpu, main.length);
                    else bios.service(cpu, number);
                }
                case READ_MAIN -> Bios.result(cpu, arg < 0 || arg >= main.length ? -1 : main[arg] & 255);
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
