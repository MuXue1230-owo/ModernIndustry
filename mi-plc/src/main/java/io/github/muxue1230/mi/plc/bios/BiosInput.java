package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Loader;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.image.Section;
import io.github.muxue1230.mi.plc.peripheral.ExpansionWindow;
import io.github.muxue1230.mi.plc.peripheral.Spi;
import io.github.muxue1230.mi.plc.peripheral.SpiHid;
import io.github.muxue1230.mi.plc.profile.CpuProfile;

import java.util.Map;

/**
 * A banked call into the player's B ROM. Only the accepted board's Post can enter here.
 * The guest chooses which physical frame to clock and what, if anything, MAIN receives.
 * No services, application memory, other cards or host callbacks are inherited from POST.
 */
final class BiosInput implements Spi.Input {
    private final int slot, mainBytes, budget;
    private final Processor cpu;
    private final ExpansionWindow port;
    private final ExpansionWindow.State reset;
    private int request, reply;
    private boolean replied;

    BiosInput(Bios bios, int slot, int mainBytes, CpuProfile profile) {
        this.slot = slot;
        budget = Math.min(8192, profile.budget(true));
        this.mainBytes = mainBytes;
        var boot = bios.cpu().boot();
        var rom = boot.firmware();
        var bus = MemoryBus.serviceWithMaskRom(boot.bus());
        var code = rom.text(boot.target().isa());
        for (var section : rom.sections()) {
            if (section == code || section.type() == Section.Type.RODATA)
                bus.mapRom(section.address(), section.bytes(), section == code);
        }
        cpu = new Processor(new Loader.Boot(rom, boot.hardware(), bus, boot.entry(),
                Region.LOW_RAM.end - 256, boot.imageBytes(), Metadata.EMPTY));
        cpu.schedule(profile);
        cpu.services(this::invoke);
        port = new ExpansionWindow(bus, cpu.interrupts(), slot, bios.devices().slot(slot).card());
        reset = port.save();
    }

    CpuFault fault() { return cpu.fault(); }

    private void invoke(Processor guest, int number) {
        if (number == BoardBios.INFO) {
            Bios.result(guest, switch (Bios.argument(guest, false)) {
                case 7 -> 1 << slot;
                case 11 -> mainBytes;
                case 13 -> guest.boot().target().bits();
                case BoardBios.INPUT_SLOT -> slot;
                case BoardBios.INPUT_FRAME -> request;
                default -> -1;
            });
        } else if (number == BoardBios.INPUT_REPLY && !replied) {
            reply = Bios.argument(guest, true);
            replied = true;
        } else guest.trap(CpuFault.Code.FAULT_CAPABILITY, number);
    }

    @Override public int exchange(SpiHid device, int frame) {
        if (cpu.fault() != null || cpu.inHandler() || frame < 0 || frame > 65535) return -1;
        request = frame;
        replied = false;
        reply = -1;
        port.restore(reset);
        cpu.interrupts().enable(0);
        cpu.interrupts().clear(0xffff);
        cpu.bus().clearServiceScratch();
        cpu.enterTask(cpu.boot().entry());
        int command = -1;
        long end = cpu.ticks() + budget;
        while (cpu.runnable()) {
            cpu.runInstruction(end - cpu.ticks());
            if (!port.pending(Spi.TX)) continue;
            if (command != -1 || cpu.fault() != null) return -1;
            command = port.drainOutputs().get(Spi.TX);
            int word = device.sample(command);
            port.sample(Map.of(Spi.RX, word & 0xffff, Spi.STATUS, word < 0 ? Spi.ERROR : Spi.READY), false);
        }
        if (cpu.status() != Processor.Status.HALTED || cpu.inHandler() || !replied || (reply & ~0xffff) != 0)
            return -1;
        if (command != -1) device.acknowledge(command);
        return reply;
    }
}
