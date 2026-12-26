package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.bus.BoardBridge;
import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.ImageException;
import io.github.muxue1230.mi.plc.image.Loader;
import io.github.muxue1230.mi.plc.image.Section;
import io.github.muxue1230.mi.plc.peripheral.Peripherals;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.ProgramLayout;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

import static io.github.muxue1230.mi.plc.bus.Region.*;
import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;

/** 内置 BIOS。POST 返回可提交的安全输出，宿主在主线程执行提交。 */
public final class Bios {
    /** 绑定与库检查只在 POST 调用，绝不交给 CPU。恢复片只能由 13h 服务逐字节读取。 */
    public record Options(Predicate<Firmware> bindings, Predicate<Firmware> libraries,
                          byte[] rescue, PlcExpansionCard first, PlcExpansionCard second) {
        public static final Options BARE = new Options(
                f -> f.sections().stream().noneMatch(s -> s.type() == Section.Type.IO_MAP), f -> true, null, null, null);

        public Options {
            Objects.requireNonNull(bindings);
            Objects.requireNonNull(libraries);
            if (rescue != null && rescue.length > 262144) throw new IllegalArgumentException("Rescue ROM too large");
            rescue = rescue == null ? new byte[0] : rescue.clone();
        }

        @Override public byte[] rescue() { return rescue.clone(); }
    }

    public record Post(Bios machine, ImageException failure, byte[] outputs) {
        public Post {
            if ((machine == null) == (failure == null) || outputs.length != IO_OUT.size()) {
                throw new IllegalArgumentException("Invalid POST result");
            }
            outputs = outputs.clone();
        }

        @Override public byte[] outputs() { return outputs.clone(); }
        public boolean ready() { return machine != null; }
    }

    public record Event(int service, int value) {}
    static final int MAX_EVENTS = 256;

    private final PlcExpansionCard first, second;
    private final Processor cpu;
    private final ProgramLayout layout;
    private final Peripherals devices;
    private final List<Processor.Step> resetTrace;
    private final byte[] rescue;
    private final ArrayDeque<Event> events = new ArrayDeque<>();
    private int worldTick;
    private BiosDisplay.Plane video = BiosDisplay.Plane.OFF;
    private CpuProfiles.Selection selection;

    public static Post post(Hardware hardware, byte[] media) {
        return post(hardware, media, null, new byte[IO_OUT.size()], Options.BARE);
    }

    /** 早期失败沿用主机上次校验的 IO_MAP。镜像通过全部布局校验后才准许采用新安全值。 */
    public static Post post(Hardware hardware, byte[] media, byte[] committed, byte[] safe, Options options) {
        if (safe.length != IO_OUT.size()) throw new IllegalArgumentException("Wrong output table size");
        byte[] outputs = safe.clone();
        try {
            var boot = Loader.load(hardware, media, committed, options.bindings, options.libraries,
                    m -> System.arraycopy(m.safeOutputs(), 0, outputs, 0, outputs.length));
            var bios = new Bios(boot, options, ProgramLayout.read(boot));
            boot.bus().mount("bios".equals(bios.layout.contract().target()) ? BoardBridge.BOOT : BoardBridge.MAIN, media);
            boot.bus().mount(BoardBridge.RESCUE, options.rescue);
            return new Post(bios, null, outputs);
        } catch (ImageException failure) {
            return new Post(null, failure, outputs);
        }
    }

    private Bios(Loader.Boot boot, Options options, ProgramLayout layout) {
        this.layout = layout;
        if (options == Options.BARE && !layout.libraries().isEmpty()) {
            throw new ImageException(ImageException.Code.MISSING_LIBRARY, layout.libraries().keySet().toString());
        }
        first = options.first;
        second = options.second;
        rescue = options.rescue;
        cpu = new Processor(boot);
        devices = new Peripherals(cpu, options.first, options.second);
        cpu.services(this::service);
        int sys = SYS.base;
        var bus = cpu.bus();
        bus.register(sys, 4, 0, () -> worldTick, null);
        bus.register(sys + 4, 4, 0, cpu::dtMs, null);
        bus.register(sys + 8, 4, 0, () -> (int) cpu.scan(), null);
        bus.register(sys + 12, 4, 0, () -> (int) (cpu.scan() >>> 32), null);
        bus.register(sys + 16, 4, 0, () -> (int) cpu.ticks(), null);
        bus.register(sys + 20, 4, 0, () -> (int) (cpu.ticks() >>> 32), null);
        bus.register(sys + 24, 4, 0, () -> (int) (cpu.scan() + 1), null);
        bus.register(sys + 28, 4, 0, () -> (int) ((cpu.scan() + 1) >>> 32), null);
        bus.register(sys + 0x40, 4, 0, () -> video.high(), null);
        bus.register(sys + 0x44, 4, 0, () -> video.highBytes(), null);
        bus.register(sys + 0x48, 4, 0, () -> video.low(), null);
        bus.register(sys + 0x4c, 4, 0, () -> video.lowBytes(), null);
        resetTrace = Bootstrap.reset(cpu);
    }

    void video(BiosDisplay.Plane plane) { video = plane; }
    public BiosDisplay.Plane video() { return video; }
    public ProgramLayout layout() { return layout; }
    public Processor cpu() { return cpu; }
    public Peripherals devices() { return devices; }
    public List<Processor.Step> resetTrace() { return resetTrace; }

    public static final class State {
        private final Processor.State processor;
        private final Peripherals.State devices;
        private final byte[] rescue;
        private final int worldTick;
        private final BiosDisplay.Plane video;
        private final List<Event> events;
        private final CpuProfiles.Selection selection;

        private State(Bios machine) {
            processor = machine.cpu.save();
            devices = machine.devices.save();
            rescue = machine.rescue;
            worldTick = machine.worldTick;
            video = machine.video;
            events = List.copyOf(machine.events);
            selection = machine.selection;
        }

        public Processor.State processor() { return processor; }
        public Peripherals.State devices() { return devices; }
    }

    /** Allocate a private second execution context once; never transfer the host's POST predicates. */
    public Bios sibling() {
        // Only the validated, immutable description and the physical ROM chips are shared.
        // A real boot with different media still goes through post(), including all host checks.
        var copy = new Bios(cpu.boot().sibling(), new Options(fw -> true, fw -> true, rescue, first, second), layout);
        cpu.bus().media().attach(copy.cpu.bus());
        return copy;
    }

    public State save() { return new State(this); }

    /** 必须先在目标机器上通过 POST。硬件、固件、备用片或卡声明变化时不修改任何现场。 */
    public void restore(State state) {
        if (!state.processor.compatible(cpu.boot()) || !Arrays.equals(state.rescue, rescue)) {
            throw new IllegalArgumentException("Incompatible machine snapshot");
        }
        devices.restore(state.devices);
        cpu.restore(state.processor);
        restoreConsole(state.events, state.worldTick, state.video, state.selection);
    }

    /** Copy from a quiescent controller before dispatch. Persistent save states remain immutable. */
    public void copyBoundaryFrom(Bios source) {
        if (source == this || !cpu.compatible(source.cpu) || !Arrays.equals(rescue, source.rescue)) {
            throw new IllegalArgumentException("Incompatible worker machine");
        }
        devices.copyBoundaryFrom(source.devices);
        cpu.copyBoundaryFrom(source.cpu);
        restoreConsole(source.events, source.worldTick, source.video, source.selection);
    }

    private void restoreConsole(Collection<Event> queued, int tick, BiosDisplay.Plane plane, CpuProfiles.Selection profile) {
        events.clear();
        if (!queued.isEmpty()) events.addAll(queued);
        worldTick = tick;
        video = plane;
        if (selection != null || profile != null) {
            selection = profile;
            cpu.schedule(selection == null ? Processor.STANDARD : selection.profile(),
                    selection == null ? -1 : selection.version());
        }
    }

    public void beginScan(long scan, long tick, int dtMs) {
        if (selection != null && scan == cpu.scan()) throw new IllegalStateException("Profile already locked");
        cpu.scanEntry(scan, dtMs);
        if (selection != null) {
            cpu.schedule(Processor.STANDARD);
            selection = null;
        }
        worldTick = (int) tick;
        cpu.interrupts().latch(1);
    }

    /** 按实际安装的 CPU 选表，低模式的 CISC III 仍使用 III 的功率和预算。 */
    public CpuProfiles.Selection beginScan(long scan, long tick, int dtMs, CpuProfiles profiles) {
        if (selection != null && scan == cpu.scan()) {
            if (worldTick != (int) tick || cpu.dtMs() != dtMs) throw new IllegalArgumentException("Scan clock changed");
            return selection;
        }
        var active = cpu.boot().hardware().cpu();
        var next = selection;
        if (next == null || next.version() != profiles.version() || next.profile() != profiles.profile(active))
            next = profiles.select(active);
        beginScan(scan, tick, dtMs);
        selection = next;
        cpu.schedule(next.profile(), next.version());
        return next;
    }

    public String rescueDigest() { return io.github.muxue1230.mi.plc.runtime.Binary.digest(rescue); }
    public int worldTick() { return worldTick; }
    public List<Event> events() { return List.copyOf(events); }
    public boolean hasEvents() { return !events.isEmpty(); }

    public void restoreBoundary(int tick, List<Event> pending) {
        BiosDisplay.validate(pending);
        worldTick = tick;
        events.clear();
        events.addAll(pending);
        selection = null;
        cpu.schedule(Processor.STANDARD);
    }

    public List<Event> drainEvents() {
        var result = List.copyOf(events);
        events.clear();
        return result;
    }

    private static boolean narrow(Processor cpu) {
        var target = cpu.boot().target();
        return target.isa() == Target.Isa.CISC && target.bits() == 16;
    }

    // CISC II passes full-width ROM offsets and integers in DX:AX. Selectors fit in AX.
    static int argument(Processor cpu, boolean wide) {
        int value = cpu.register(0);
        return narrow(cpu) ? (value & 0xffff) | (wide ? cpu.register(2) << 16 : 0) : value;
    }

    static void result(Processor cpu, int value) {
        cpu.setRegister(0, value);
        if (narrow(cpu)) cpu.setRegister(2, value >>> 16);
    }

    void service(Processor processor, int number) {
        int value = processor.register(0);
        switch (number) {
            case BiosDisplay.VIDEO -> processor.setRegister(0, BiosDisplay.queue(processor, events));
            case BiosDisplay.TTY, 0x11 -> {
                if (events.size() == MAX_EVENTS) {
                    processor.setRegister(0, -1);
                    return;
                }
                events.addLast(new Event(number, value & 255));
                processor.setRegister(0, 0);
            }
            case 0x13 -> {
                int offset = argument(processor, true);
                result(processor, offset < 0 || offset >= rescue.length ? -1 : rescue[offset] & 255);
            }
            case BoardBios.INFO -> result(processor, hardware(argument(processor, false)));
            case 0x1a -> processor.setRegister(0, worldTick);
            case 0x21 -> processor.mailbox(value);
            case 0xf0 -> processor.trap(FAULT_CONVERSION, value);
            case 0xf1 -> processor.trap(FAULT_DIVIDE_BY_ZERO, value);
            case 0xf2 -> processor.trap(FAULT_NON_FINITE, value);
            case 0xf3 -> processor.trap(FAULT_INDEX, value);
            default -> processor.trap(FAULT_TRAP, number);
        }
    }

    private int hardware(int selector) {
        var hw = cpu.boot().hardware();
        return switch (selector) {
            case 0 -> hw.cpu().isa().id;
            case 1 -> hw.cpu().bits();
            case 2 -> hw.cpu().fpu() ? 1 : 0;
            case 3 -> hw.romBytes();
            case 4 -> cpu.bus().layout().ramBytes() - video.bytes();
            case 5 -> cpu.bus().layout().nvramBytes();
            case 6 -> rescue.length;
            case 7 -> (devices.slot(0) == null ? 0 : 1) | (devices.slot(1) == null ? 0 : 2);
            case 8 -> cpu.bus().layout().ramBytes();
            case 9 -> video.bytes();
            default -> -1;
        };
    }
}
