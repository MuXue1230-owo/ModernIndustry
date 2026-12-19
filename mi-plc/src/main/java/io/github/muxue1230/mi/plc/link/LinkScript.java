package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.image.Section;

import java.util.List;
import java.util.Map;

/** 段地址填零时自动放置。绝对符号可引用 BIOS、Mask ROM 和已声明的设备窗口。 */
public record LinkScript(int text, int rodata, int data, int bss, int retain, int stackBytes, int flags,
                         Map<String, Integer> absolute, List<Section> metadata) {
    public LinkScript {
        absolute = Map.copyOf(absolute);
        metadata = List.copyOf(metadata);
        for (int base : List.of(text, rodata, data, bss, retain)) {
            if (base < 0 || base > 0xffffff || (base & 3) != 0) {
                throw new IllegalArgumentException("Invalid section alignment or range");
            }
        }
        if (stackBytes < 0 || stackBytes > Region.LOW_RAM.size()) throw new IllegalArgumentException("Stack size");
        if (metadata.stream().anyMatch(s -> !s.type().metadata())) throw new IllegalArgumentException("Metadata only");
        for (var entry : absolute.entrySet()) {
            int address = entry.getValue();
            if (!Relocation.validName(entry.getKey()) || address < 0 || address > 0xffffff) {
                throw new IllegalArgumentException("Invalid absolute symbol " + entry.getKey());
            }
        }
    }

    public static LinkScript standard() {
        return new LinkScript(0, 0, 0, 0, 0, 16, 0, Map.of(), List.of());
    }

    public LinkScript withRodata(int base) {
        return new LinkScript(text, base, data, bss, retain, stackBytes, flags, absolute, metadata);
    }
}
