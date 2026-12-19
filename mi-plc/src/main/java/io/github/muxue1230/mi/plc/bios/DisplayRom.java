package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Loader;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.LinkScript;
import io.github.muxue1230.mi.plc.link.Linker;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static io.github.muxue1230.mi.plc.bus.Region.*;

/** ROM bank selected on entry to the video BIOS. The monitor runs the board's ISA even
 * when a CISC III user image is running in compatibility mode. No host drawing callbacks. */
final class DisplayRom {
    private static final Map<Target, Firmware> CACHE = new ConcurrentHashMap<>();

    private DisplayRom() {}

    static Processor context(Hardware board, MemoryLayout layout, BoardBios.Video video) {
        var rom = video == null ? CACHE.computeIfAbsent(board.cpu(), DisplayRom::assemble) : video.rom;
        var text = rom.text(board.cpu().isa());
        Target target = text.target();
        if (!target.runsOn(board.cpu())) throw new IllegalArgumentException("BIOS_VIDEO_ISA");
        var bus = MemoryBus.service(target, layout);
        for (var s : rom.sections()) {
            if (s.type().metadata() || s.type().text() && s != text) continue;
            if (s.end() > BiosDisplay.APERTURE) throw new IllegalStateException("Video ROM exceeds window");
            bus.mapRom(s.address(), s.bytes(), s.type().text());
        }
        int entry = video == null ? text.address() : video.entry;
        return new Processor(new Loader.Boot(rom, board, bus, entry, LOW_RAM.end - 256, 0, Metadata.EMPTY));
    }

    private static Firmware assemble(Target target) {
        String path = "basic." + target.isa().sourceExtension;
        var module = Assembler.assemble(target, path, listing(target, "basic"));
        return Linker.link(List.of(module), "main", LinkScript.standard().withRodata(0x3000)).firmware();
    }

    static String listing(Target target, String name) {
        String ext = "." + target.isa().sourceExtension;
        String code = source(name + ext) + "\n" + source("display" + ext);
        if (target.isa() == Target.Isa.CISC && target.bits() == 32) {
            code = code.replaceAll("\\b(AX|CX|DX|BX|SP|BP|SI|DI)\\b", "E$1");
        }
        return code + "\n" + source("display.inc") + "\n" + source(name + ".inc");
    }

    private static String source(String name) {
        try (var stream = DisplayRom.class.getResourceAsStream(name)) {
            if (stream == null) throw new IllegalStateException("Missing " + name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
