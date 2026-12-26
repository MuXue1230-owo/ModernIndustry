package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Hardware;

import java.util.Deque;
import java.util.List;

import static io.github.muxue1230.mi.plc.bus.Region.*;

/**
 * Board-side video interface. No private framebuffer. The two DMA descriptors point at the
 * very same low/extended SRAM that instructions, stack writes and snapshots access.
 * The BIOS runs only against the accepted machine, never a speculative worker.
 */
public final class BiosDisplay {
    public static final int WIDTH = 640, HEIGHT = 360, BYTES = WIDTH * HEIGHT / 8;
    /** Row-major, left to right, then top to bottom. One byte each G, B, R. */
    public static final int COLOR_BYTES = WIDTH * HEIGHT * 3;
    public static final int TTY = 0x10, VIDEO = 0x12;
    static final int APERTURE = 0x4000;
    private static final int PAGE = 128;

    /** Raw input pins and counters, sampled at a scan boundary. */
    public record Pins(boolean connected, boolean debug, boolean running, int fault, int missing,
                       int cycles, int budget, int watts, int temperature, int used, int stack) {
        public static final Pins ON = new Pins(true, true, false, 0, 0, 0, 0, 0, 0, 0, 0);
        public static final Pins OFF = new Pins(false, false, false, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    public record Plane(int high, int highBytes, int low, int lowBytes) {
        static final Plane OFF = new Plane(0, 0, 0, 0);
        public int bytes() { return highBytes + lowBytes; }
    }

    private final Hardware hardware;
    private final Processor supervisor;
    private final MemoryBus service;
    private final int lowStart, highEnd, minRam, highStart;
    private MemoryBus physical;
    private Plane plane = Plane.OFF;
    private boolean direct;
    private long cycles;

    public BiosDisplay(Bios boot) {
        this(boot.cpu().boot().hardware(), boot, null);
    }

    /** Even a blank or rejected main ROM can reach the onboard console. */
    public BiosDisplay(Hardware hardware) {
        this(hardware, null, null);
    }

    public BiosDisplay(Hardware hardware, Bios boot, BoardBios.Result startup) {
        this.hardware = hardware;
        var image = boot == null ? null : boot.cpu().boot();
        var layout = image == null ? new MemoryLayout(hardware.ram().stream().mapToInt(i -> i).sum(), 0)
                : image.bus().layout();
        physical = image == null ? new MemoryBus(hardware.cpu(), layout) : image.bus();
        lowStart = image == null ? LOW_RAM.base : (image.stackBottom() + 3) & ~3;
        highEnd = EXT_RAM.base + layout.extendedRam();
        minRam = image == null ? 0 : image.firmware().minRamBytes();
        int ext = EXT_RAM.base;
        if (image != null) for (var section : image.firmware().sections()) {
            if (section.type().ram() && section.address() >= EXT_RAM.base) ext = Math.max(ext, section.end());
        }
        highStart = ext;
        var video = startup == null ? null : startup.video();
        supervisor = DisplayRom.context(hardware, layout, video);
        service = supervisor.bus();
        pin(88, startup != null && startup.held() ? 1 : 0);
        service.register(SYS.base + 0x40, 1, 0, () -> plane.bytes() / PAGE, this::latch);
    }

    /** Only the control latches need saving. All pixels already belong to the ordinary SRAM snapshot. */
    public byte[] registers() { return service.snapshot(IO_OUT.base, 3); }

    public void resume(byte[] registers) {
        if (registers.length != 3) throw new IllegalArgumentException("Wrong video register count");
        service.initialize(IO_IN.base + 81, registers);
        pin(80, 1);
    }

    public Plane plane() { return plane; }
    public long cycles() { return cycles; }
    public boolean active() { return plane.bytes() != 0; }
    public boolean direct() { return direct; }

    /** Firmware writes page counts to the hardware descriptors and strobes the latch.
     * Bounds here describe installed chips and panel resolution only, never program ownership. */
    private void latch(int strobe) {
        int high = service.inspect(IO_OUT.base + 6, 1) * PAGE;
        int low = service.inspect(IO_OUT.base + 7, 1) * PAGE;
        if (active()) {
            if (plane.highBytes != 0) service.unmapSram(APERTURE);
            if (plane.lowBytes != 0) service.unmapSram(APERTURE + plane.highBytes);
        }
        plane = Plane.OFF;
        if (strobe == 0 || high + low != BYTES || highEnd - high < EXT_RAM.base || lowStart + low > LOW_RAM.end) return;
        plane = new Plane(highEnd - high, high, lowStart, low);
        counter(84, plane.high);
        map();
    }

    private void map() {
        if (plane.highBytes != 0) service.mapSram(APERTURE, physical, plane.high, plane.highBytes);
        if (plane.lowBytes != 0) service.mapSram(APERTURE + plane.highBytes, physical, plane.low, plane.lowBytes);
    }

    /** Raw scanout in raster order. No reads from the program, stack or other banks outside the descriptors. */
    public byte[] pixels() {
        byte[] image = new byte[plane.bytes()];
        if (direct && image.length != 0) {
            physical.bridge().scanout(image);
            return image;
        }
        if (plane.highBytes != 0) service.copy(APERTURE, image, 0, plane.highBytes);
        if (plane.lowBytes != 0) service.copy(APERTURE + plane.highBytes, image, plane.highBytes, plane.lowBytes);
        return image;
    }

    private void pin(int index, int value) { service.supply(IO_IN.base + index, 1, value); }
    private void counter(int index, int value) { service.supply(IO_IN.base + index, 4, value); }
    private static int pages(int bytes) { return Math.clamp(bytes / PAGE, 0, 255); }

    public void present(Bios boot, Pins pins, List<Bios.Event> events) {
        validate(events);
        var cpu = boot == null ? null : boot.cpu();
        if (cpu != null && physical != cpu.bus()) {
            if (!hardware.equals(cpu.boot().hardware())) throw new IllegalArgumentException("Video hardware changed");
            physical = cpu.bus();
            if (!direct) map();
        }
        // An explicit display register takes the video ROM off the bus. No
        // reservations or writes, even when a debug pin or TTY event changes.
        physical.bridge().panel(pins.connected, pins.debug);
        int mode = physical.bridge().video();
        if (mode != 0) {
            if (!direct && active()) latch(0);
            direct = true;
            int bytes = !pins.connected || mode == 3 ? 0 : mode == 2 ? COLOR_BYTES : BYTES;
            plane = bytes == 0 ? Plane.OFF : new Plane(physical.bridge().frame(), bytes, 0, 0);
            cycles = 0;
            if (boot != null) boot.video(plane);
            return;
        }
        // The stock ROM and its TTY/SVC interface only drive the 1-bit plane.
        if (direct) {
            direct = false;
            plane = Plane.OFF;
        }
        var stop = cpu == null ? null : cpu.fault();
        pin(0, pins.connected ? 1 : 0);
        pin(1, pins.debug ? 1 : 0);
        pin(2, pages(LOW_RAM.end - lowStart));
        pin(3, pages(highEnd - highStart));
        pin(4, pages(physical.layout().ramBytes() - minRam));
        pin(5, hardware.cpu().isa().id);
        pin(6, hardware.cpu().bits());
        pin(7, cpu != null ? 1 : 0);
        pin(8, pins.running ? 1 : 0);
        pin(9, stop == null ? 0 : stop.code().ordinal() + 1);
        pin(10, pins.fault);
        pin(11, Math.min(255, pins.missing));
        counter(12, stop != null ? stop.pc() : cpu == null ? 0 : cpu.pc());
        counter(16, cpu == null ? 0 : (int) cpu.scan());
        counter(20, pins.cycles);
        counter(24, pins.budget);
        counter(28, physical.layout().ramBytes());
        counter(32, pins.used);
        counter(36, pins.stack);
        counter(40, hardware.romBytes());
        counter(44, cpu == null ? 0 : cpu.boot().imageBytes());
        counter(48, cpu == null ? 0 : cpu.flags());
        counter(52, stop == null ? 0 : (int) stop.address());
        counter(56, pins.watts);
        counter(60, pins.temperature);
        counter(64, cpu == null ? 0 : cpu.stackPointer());
        counter(68, lowStart);
        counter(72, highEnd);
        counter(76, cpu == null ? 0 : cpu.callDepth());
        int index = 256;
        for (int i = 0; i < events.size();) {
            int svc = events.get(i).service();
            pin(index++, svc);
            int bytes = svc == VIDEO ? 8 : 1;
            for (int n = 0; n < bytes; n++) pin(index++, events.get(i++).value());
        }
        pin(index, 0);
        supervisor.enterTask(supervisor.boot().entry());
        // The slowest SKU can rotate 22 rows on a single byte. Bound both ROMs by the
        // same service watchdog, from 524288 cycles empty to 1048576 for a full FIFO.
        cycles = supervisor.run(524_288 + events.size() * 2_048);
        if (supervisor.status() != Processor.Status.HALTED) {
            throw new IllegalStateException("Video BIOS did not return " + supervisor.fault());
        }
        pin(80, 0);
        if (boot != null) boot.video(plane);
    }

    // The transport is a 256-byte FIFO. SVC/INT 12h takes four little-endian 16-bit registers.
    static int queue(Processor cpu, Deque<Bios.Event> output) {
        if (output.size() + 8 > Bios.MAX_EVENTS) return -1;
        for (int i = 0; i < 4; i++) if ((cpu.register(i) & ~65535) != 0) return -1;
        for (int i = 0; i < 4; i++) {
            int word = cpu.register(i);
            output.addLast(new Bios.Event(VIDEO, word & 255));
            output.addLast(new Bios.Event(VIDEO, word >>> 8));
        }
        return 0;
    }

    static void validate(List<Bios.Event> batch) {
        if (batch.size() > Bios.MAX_EVENTS) throw new IllegalArgumentException("Too many BIOS events");
        for (int i = 0; i < batch.size();) {
            var e = batch.get(i);
            int size = switch (e.service()) {
                case TTY, 0x11 -> 1;
                case VIDEO -> 8;
                default -> 0;
            };
            if (size == 0 || i + size > batch.size()) throw new IllegalArgumentException("Invalid BIOS command");
            for (int j = 0; j < size; j++) {
                var b = batch.get(i++);
                if (b.service() != e.service() || (b.value() & ~255) != 0) {
                    throw new IllegalArgumentException("Invalid BIOS byte");
                }
            }
        }
    }
}
