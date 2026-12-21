package io.github.muxue1230.mi.plc.cli;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;

import java.io.IOException;
import java.io.PrintStream;
import java.util.Locale;

/** One cold reset of a removable B chip. The main and rescue chips are read-only inputs. */
final class BiosPreview {
    private BiosPreview() {}

    static boolean run(String action, CpuModel model, byte[] image, Bios loaded, Options opts,
                       CpuProfiles profiles, PrintStream out, PrintStream err, boolean traceFaults) throws IOException {
        if (!opts.readings.isEmpty()) throw new IllegalArgumentException("The B socket has no application inputs");
        if (action.equals("test") && opts.expected.isEmpty()) throw new IllegalArgumentException("Missing --expect");
        byte[] main = opts.mainRom == null ? new byte[0] : Options.bytes(opts.mainRom, 262144);
        int capacity = opts.mainCapacity;
        if (opts.mainRom != null && capacity == 0) {
            capacity = 16384;
            while (capacity < main.length) capacity *= 2;
        }
        if (capacity < main.length || capacity != 0 && (capacity < 16384 || capacity > 262144
                || Integer.bitCount(capacity) != 1)) throw new IllegalArgumentException("Invalid --main-capacity");
        var boot = loaded.cpu().boot();
        var board = new Hardware(model.hardware, capacity, boot.hardware().ram(), boot.hardware().nvram());
        var result = BoardBios.start(loaded, capacity, main, profiles, traceFaults);
        if (result.waiting()) {
            out.println("POST=WAIT_HARDWARE");
            return action.equals("build") || action.equals("check") || action.equals("verify");
        }
        BoardBios.checkConsole(board, result);
        out.printf(Locale.ROOT, "%s MIRM=%d B TEXT=%d B user=%d B BIOS cycles=%d/%d hold=%d video=%s main=%d/%d B peakStack=%d B%n",
                model.id, image.length, boot.firmware().text(model.hardware.isa()).size(), loaded.layout().programBytes(),
                result.cycles(), Math.min(model.defaults().budget(true), BoardBios.MAX_BOOT_CYCLES),
                result.hold(), result.video() == null ? "basic" : "custom", main.length, capacity, result.stackPeak());
        if (action.equals("build") || action.equals("check") || action.equals("verify")) return true;

        // Never forward firmware control sequences to the user's terminal.
        StringBuilder text = new StringBuilder();
        int count = 0;
        for (var event : result.events()) {
            if (event.service() != BiosDisplay.TTY) continue;
            count++;
            int c = event.value();
            if (c >= 32 && c < 127 && c != '\\') text.append((char) c);
            else text.append(String.format(Locale.ROOT, "\\x%02x", c));
        }
        out.println("POST=" + (result.held() ? "HOLD" : "HANDOFF") + " TTY=" + text);
        for (var e : opts.expected.entrySet()) {
            int actual = switch (e.getKey()) {
                case "@HOLD" -> result.hold();
                case "@VIDEO" -> result.video() == null ? 0 : 1;
                case "@TTY_BYTES" -> count;
                default -> throw new IllegalArgumentException("Unknown BIOS observation " + e.getKey());
            };
            if (actual != e.getValue()) {
                err.println(e.getKey() + " expected " + e.getValue() + " got " + actual);
                return false;
            }
            out.println(e.getKey() + "=" + actual);
        }
        return true;
    }
}
