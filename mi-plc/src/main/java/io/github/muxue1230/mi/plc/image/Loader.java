package io.github.muxue1230.mi.plc.image;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;

import java.util.Arrays;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static io.github.muxue1230.mi.plc.bus.Region.*;
import static io.github.muxue1230.mi.plc.image.Firmware.*;
import static io.github.muxue1230.mi.plc.image.ImageException.Code.*;
import static io.github.muxue1230.mi.plc.image.Section.Type.*;

/** 事务式冷启动。只在预检全部通过后构造一块新总线，上层可在成功后整体替换旧实例。 */
public final class Loader {
    private Loader() {}

    public record Boot(Firmware firmware, Hardware hardware, MemoryBus bus, int entry, int stackBottom,
                       int imageBytes, Metadata metadata) {
        public Target target() { return bus.configured(); }
        public int stackTop() { return LOW_RAM.end; }

        /** Rebuild private banks from the same decoded image, without retaining host predicates or NVRAM. */
        public Boot sibling() {
            return map(hardware, hardware.layout(), firmware, firmware.text(target().isa()),
                    stackBottom, imageBytes, metadata, null);
        }
    }

    /** 无外部依赖的裸机镜像。含 IO_MAP 的镜像须由主机提供绑定检查。 */
    public static Boot load(Hardware hardware, byte[] media) {
        return load(hardware, media, null, f -> f.sections().stream().noneMatch(s -> s.type() == IO_MAP), f -> true);
    }

    /**
     * committed 为主机已按同一镜像、布局和版本匹配的 NVRAM 提交值，首次启动传 null。
     * 回调只校验冻结的配置与依赖，不注册外设、不提交输出。
     */
    public static Boot load(Hardware hardware, byte[] media, byte[] committed,
                            Predicate<Firmware> bindings, Predicate<Firmware> libraries) {
        return load(hardware, media, committed, bindings, libraries, ignored -> {});
    }

    /** 只有可信的 IO_MAP 可替换主机已有的安全值。此处只提供描述，不执行世界写入。 */
    public static Boot load(Hardware hardware, byte[] media, byte[] committed,
                            Predicate<Firmware> bindings, Predicate<Firmware> libraries,
                            Consumer<Metadata> validated) {
        MemoryLayout layout = hardware.layout();
        if (media == null) throw new ImageException(POST_03_NO_ROM, "No main media");
        Mirm.Parsed parsed = Mirm.parse(media);
        Firmware firmware = parsed.firmware();
        Section text = firmware.text(hardware.cpu().isa());
        if (text == null) throw new ImageException(POST_04_ARCH_MISMATCH, hardware.cpu().isa().name());
        Target target = text.target();
        if (!target.runsOn(hardware.cpu())) throw new ImageException(POST_05_BIT_UNSUPPORTED, target.toString());
        if (media.length > hardware.romBytes()) throw new ImageException(ROM_INSUFFICIENT, "Main ROM");
        if (layout.ramBytes() < firmware.minRamBytes()) {
            throw new ImageException(POST_06_RAM_INSUFFICIENT, "minRam16");
        }
        if (layout.nvramBytes() < firmware.retainBytes() || (firmware.has(NEED_NVRAM) && layout.nvramBytes() == 0)
                || (committed != null && committed.length != firmware.retainBytes())) {
            throw new ImageException(POST_08_RETAIN_INSUFFICIENT, "NVRAM layout");
        }
        Metadata metadata = Mirm.validateLayout(firmware);
        int bottom = LOW_RAM.base;
        for (Section s : firmware.sections()) {
            if (!s.type().ram()) continue;
            if (!layout.inRam(s.address(), s.size())) {
                throw new ImageException(POST_06_RAM_INSUFFICIENT, "Uninstalled SRAM");
            }
            if (LOW_RAM.contains(s.address(), s.size())) bottom = Math.max(bottom, s.end());
        }
        int alignment = target.stackBytes();
        bottom = Math.ceilDiv(bottom, alignment) * alignment;
        validated.accept(metadata);
        if (!bindings.test(firmware)) throw new ImageException(BINDING_MISMATCH, "IO_MAP");
        if (!libraries.test(firmware)) throw new ImageException(MISSING_LIBRARY, "Library ROM");

        return map(hardware, layout, firmware, text, bottom, parsed.length(), metadata, committed);
    }

    private static Boot map(Hardware hardware, MemoryLayout layout, Firmware firmware, Section text,
                            int bottom, int imageBytes, Metadata metadata, byte[] committed) {
        var bus = new MemoryBus(text.target(), layout);
        bus.initialize(IO_OUT.base, metadata.safeOutputs());
        bus.mapRom(text.address(), text.bytes(), true);
        int mirror = Firmware.requiredRetain(firmware.sections(), 0);
        for (Section s : firmware.sections()) {
            switch (s.type()) {
                case RODATA -> bus.mapRom(s.address(), s.bytes(), false);
                case RETAIN_INIT -> bus.initialize(s.address(), restored(s, committed, s.address() - NVRAM.base));
                case DATA_INIT, BSS -> {
                    if (firmware.has(PERSIST_ALL)) {
                        byte[] bytes = restored(s, committed, mirror);
                        bus.initialize(s.address(), bytes);
                        bus.initialize(NVRAM.base + mirror, bytes);
                        mirror += s.size();
                    } else if (s.type() == DATA_INIT) {
                        bus.initialize(s.address(), s.bytes());
                    } // 新总线的 BSS 初值为零。
                }
                default -> { } // 非活动 TEXT 与元数据无客户地址映射。
            }
        }
        return new Boot(firmware, hardware, bus, text.address(), bottom, imageBytes, metadata);
    }

    private static byte[] restored(Section section, byte[] committed, int offset) {
        if (committed != null) return Arrays.copyOfRange(committed, offset, offset + section.size());
        return section.type() == BSS ? new byte[section.size()] : section.bytes();
    }
}
