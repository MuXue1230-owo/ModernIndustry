package io.github.muxue1230.mi.plc.image;

import io.github.muxue1230.mi.plc.Target;

import java.util.List;

import static io.github.muxue1230.mi.plc.bus.Region.NVRAM;
import static io.github.muxue1230.mi.plc.image.Formats.*;
import static io.github.muxue1230.mi.plc.image.ImageException.Code.INVALID_FORMAT;
import static io.github.muxue1230.mi.plc.image.Section.Type.*;

/** 逻辑镜像。入口、架构和能力从唯一的 TEXT 或两个互斥的 TEXT 推导。 */
public record Firmware(int flags, int minRam16, int retainBytes, List<Section> sections) {
    public static final int NEED_FPU = 1;
    public static final int NEED_NVRAM = 2;
    public static final int MAILBOX = 4;
    public static final int PROBES = 8;
    public static final int PERSIST_ALL = 32;
    static final int VALID_FLAGS = NEED_FPU | NEED_NVRAM | MAILBOX | PROBES | PERSIST_ALL | IMAGE_LAYOUT;

    public Firmware {
        sections = List.copyOf(sections);
        if (sections.isEmpty() || sections.size() > MAX_SECTIONS || minRam16 < 0 || minRam16 > 0xffff
                || retainBytes < 0 || retainBytes > 0xffff || (flags & ~VALID_FLAGS) != 0
                || (flags & IMAGE_LAYOUT) == 0) {
            throw new ImageException(INVALID_FORMAT, "Header");
        }
        int arch = 0;
        boolean fpu = false;
        for (Section s : sections) {
            if (s.type().text()) {
                if ((arch & s.type().id) != 0) throw new ImageException(INVALID_FORMAT, "Duplicate " + s.type());
                arch |= s.type().id;
                fpu |= s.target().fpu();
            }
        }
        if (arch == 0 || ((flags & NEED_FPU) != 0) != (arch != IMAGE_FAT && fpu)) {
            throw new ImageException(INVALID_FORMAT, "TEXT capability");
        }
        if (retainBytes != requiredRetain(sections, flags) || (retainBytes != 0 && (flags & NEED_NVRAM) == 0)) {
            throw new ImageException(INVALID_FORMAT, 0x12, "Inconsistent retain size or flags");
        }
    }

    /** 自动生成主头派生字段。调用方只提供附加需求及链接后最低 SRAM 字节数。 */
    public static Firmware of(int options, int minRamBytes, List<Section> sections) {
        int flags = IMAGE_LAYOUT | options;
        int retain = requiredRetain(sections, flags);
        if (retain != 0) flags |= NEED_NVRAM;
        var text = sections.stream().filter(s -> s.type().text()).toList();
        if (text.size() == 1 && text.getFirst().target().fpu()) flags |= NEED_FPU;
        for (Section s : sections) {
            if (s.type() == MBOX_SYMTAB) flags |= MAILBOX;
            if (s.type() == DEBUG_PROBES) flags |= PROBES;
        }
        return new Firmware(flags, minRamUnits(minRamBytes), retain, sections);
    }

    /** 显式保持段按 NVRAM 高水位保留空洞。PersistAll 在其后按段表顺序紧排用户 DATA/BSS。 */
    static int requiredRetain(List<Section> sections, int flags) {
        int explicit = 0, mirrored = 0;
        for (Section s : sections) {
            if (s.type() == RETAIN_INIT) explicit = Math.max(explicit, s.end() - NVRAM.base);
            if ((flags & PERSIST_ALL) != 0 && s.type().ram()) mirrored = Math.addExact(mirrored, s.size());
        }
        return Math.addExact(explicit, mirrored);
    }

    public Section text(Target.Isa isa) {
        for (Section s : sections) if (s.type().id == isa.id) return s;
        return null;
    }

    public int arch() {
        return (text(Target.Isa.RISC) == null ? 0 : 1) | (text(Target.Isa.CISC) == null ? 0 : 2);
    }

    public int bits() { return arch() == IMAGE_FAT ? 0 : text(Target.Isa.fromId(arch())).target().bits(); }
    public int entry() { return arch() == IMAGE_FAT ? 0 : text(Target.Isa.fromId(arch())).address(); }
    public int minRamBytes() { return minRam16 * MIN_RAM_UNIT; }
    public boolean has(int flag) { return (flags & flag) != 0; }
}
