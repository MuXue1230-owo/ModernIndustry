package io.github.muxue1230.mi.plc.cli;

import io.github.muxue1230.mi.api.plc.PlcExpansionCard;
import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.peripheral.Spi;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;

import java.io.IOException;
import java.io.PrintStream;
import java.util.Locale;

/** One cold reset of a removable B chip. The main and rescue chips are read-only inputs. */
final class BiosPreview {
    private BiosPreview() {}

    /** The CLI owns fresh isolated chips for every CPU. No channel can reach another process or a world. */
    record Socket(int type, Spi.Pins pins) {
        static Socket parse(String value) {
            if (value.matches("adc=([0-9]|1[0-5])"))
                return new Socket(Spi.ADC_PWM, new Spi.Pins(Integer.parseInt(value.substring(4)), 0, 0, 0, 0));
            return switch (value) {
                case "hid" -> new Socket(Spi.HID, new Spi.Pins(0, 0, 0, 0, 0));
                case "nic" -> new Socket(Spi.NETWORK, new Spi.Pins(0, Spi.BASE_RATE, 0, 0, 0));
                case "fast-nic" -> new Socket(Spi.FAST_NETWORK, new Spi.Pins(0, Spi.FAST_RATE, 0, 0, 0));
                default -> throw new IllegalArgumentException("Expected hid, nic, fast-nic or adc=0..15");
            };
        }

        PlcExpansionCard card() {
            return Spi.card(switch (type) {
                case Spi.HID -> "mi:spi_hid_card";
                case Spi.NETWORK -> "mi:network_card";
                case Spi.FAST_NETWORK -> "mi:fast_network_card";
                default -> "mi:spi_analog_card";
            }, type);
        }
    }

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
        var library = opts.libRom == null ? new byte[0] : Options.bytes(opts.libRom, 262144);
        var result = BoardBios.start(loaded, capacity, main, library, profiles, traceFaults);
        var cards = new Spi.Slave[]{new Spi.Slave(), new Spi.Slave()};
        if (result.waiting() && (action.equals("build") || action.equals("check") || action.equals("verify"))) {
            out.println("POST=WAIT_HARDWARE");
            return true;
        }
        int clocks = opts.scanCountSpecified ? opts.scans : BoardBios.MAX_FRAMES;
        int transactions = 0;
        while (result.waiting() && result.frames() < clocks) {
            if (!result.pendingTx() && !opts.scanCountSpecified && result.frames() > 0) break;
            if (result.pendingTx()) transactions++;
            int tick = result.frames() + 1;
            for (int i = 0; i < cards.length; i++) {
                var spec = opts.sockets[i];
                if (spec != null) cards[i].commit(loaded.devices().slot(i), spec.type(), spec.pins(), tick);
            }
            result = result.resume(tick);
        }
        if (result.frames() > 0) out.println("Board ticks=" + result.frames() + " (isolated)");
        if (transactions > 0) out.println("SPI frames=" + transactions + " (isolated)");
        BoardBios.checkConsole(board, result);
        var bridge = loaded.cpu().bus().bridge();
        String video = switch (bridge.video()) {
            case 1 -> "mono";
            case 2 -> "gbr888";
            case 3 -> "off";
            default -> result.video() == null ? "basic" : "custom";
        };
        out.printf(Locale.ROOT, "%s MIRM=%d B TEXT=%d B user=%d B BIOS cycles=%d hold=%d video=%s main=%d/%d B peakStack=%d B inputMask=%d PC=0x%X cpuHz=%d ramHz=%d%n",
                model.id, image.length, boot.firmware().text(model.hardware.isa()).size(), loaded.layout().programBytes(),
                result.cycles(),
                result.hold(), video, main.length, capacity, result.stackPeak(),
                result.inputMask(), loaded.cpu().pc(), bridge.clock(), bridge.ramClock());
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
        out.println("POST=" + (result.waiting() ? "RESIDENT" : result.held() ? "HOLD" : "HANDOFF") + " TTY=" + text);
        for (var e : opts.expected.entrySet()) {
            if (e.getKey().matches("@X[01]_(DUTY|PERIOD)")) {
                var spec = opts.sockets[e.getKey().charAt(2) - '0'];
                if (spec == null || spec.type() != Spi.ADC_PWM)
                    throw new IllegalArgumentException("No analog card for " + e.getKey());
            }
            int actual = switch (e.getKey()) {
                case "@RESIDENT" -> result.waiting() ? 1 : 0;
                case "@PC" -> loaded.cpu().pc();
                case "@BOARD_CONTROL" -> bridge.control();
                case "@CPU_HZ" -> bridge.clock();
                case "@RAM_HZ" -> bridge.ramClock();
                case "@RAM_BYTES" -> loaded.cpu().bus().layout().ramBytes();
                case "@VIDEO_FORMAT" -> bridge.video();
                case "@VIDEO_BASE" -> bridge.frame();
                case "@HOLD" -> result.hold();
                case "@INPUT_MASK" -> result.inputMask();
                case "@FRAMES" -> result.frames();
                case "@X0_DUTY" -> cards[0].duty();
                case "@X1_DUTY" -> cards[1].duty();
                case "@X0_PERIOD" -> cards[0].period();
                case "@X1_PERIOD" -> cards[1].period();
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
