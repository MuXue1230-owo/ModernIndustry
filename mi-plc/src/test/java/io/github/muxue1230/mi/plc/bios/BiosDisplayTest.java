package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.Linker;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Random;

import static io.github.muxue1230.mi.plc.bios.BiosDisplay.*;
import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class BiosDisplayTest {
    private static Hardware board(CpuModel model, int... chips) {
        return new Hardware(model.hardware, 65536, Arrays.stream(chips).boxed().toList(), List.of());
    }

    private static Bios boot(CpuModel model, String body, int... chips) {
        var unit = Assembler.assemble(model.hardware, "display", ".global main\nmain:\n" + body);
        var post = Bios.post(board(model, chips), Linker.link(List.of(unit)).image());
        assertTrue(post.ready(), () -> String.valueOf(post.failure()));
        return post.machine();
    }

    private static void packet(List<Bios.Event> events, int command, int x, int y, int end) {
        for (int w : new int[]{command, x, y, end}) {
            events.add(new Bios.Event(VIDEO, w & 255));
            events.add(new Bios.Event(VIDEO, w >>> 8));
        }
    }

    private static List<Bios.Event> text(String line) {
        var events = new ArrayList<Bios.Event>();
        for (byte b : line.getBytes(java.nio.charset.StandardCharsets.UTF_8)) events.add(new Bios.Event(TTY, b & 255));
        return events;
    }

    @Test void rawScanoutReadsTheSameSramWithoutRunningTheConsoleRom() {
        var bios = boot(RISC_3, "HLT", 1 << 20);
        var display = new BiosDisplay(bios);
        var bus = bios.cpu().bus();
        display.present(bios, Pins.ON, List.of());
        assertEquals(BYTES, display.plane().bytes());
        int first = 0x1001_0000;
        bus.write(0xf374, 4, first);
        bus.write(0xf370, 4, 2);
        bus.write(0x9000, 4, first | 3);
        bus.write(0x9004, 4, first + (COLOR_BYTES - 1 & -4096) | 3);
        bus.write(0xf300, 4, 0x9000);
        bus.write(0xf304, 4, 0xa000);
        bus.write(0xf308, 4, 2);
        bus.write(0xa000, 4, 0x6e1f7bff);
        bus.write(0xb000 + (COLOR_BYTES - 1 & 4095), 1, 205);
        display.present(bios, Pins.ON, text("raw output belongs to firmware"));
        assertEquals(0, display.cycles());
        assertEquals(new Plane(first, COLOR_BYTES, 0, 0), bios.video());
        var pixels = display.pixels();
        assertArrayEquals(new byte[]{-1, 123, 31, 110}, Arrays.copyOf(pixels, 4));
        assertEquals(205, pixels[COLOR_BYTES - 1] & 255);
        // Remap the display without changing the CPU's translation. The final
        // page is missing, so the entire frame (even its first pixel) is black.
        bus.write(0xf320, 4, 0x9000);
        bus.write(0xf324, 4, first);
        bus.write(0xf328, 4, 2);
        assertArrayEquals(new byte[COLOR_BYTES], display.pixels());
        assertEquals(first + 8192, bus.read(0xf350, 4));
        assertEquals(2, bus.read(0xf354, 4) >>> 16);
        assertEquals(0x6e1f7bff, bus.read(0xa000, 4));
        bus.write(0xf328, 4, 0);
        bus.write(0xf370, 4, 1);
        display.present(bios, Pins.ON, List.of());
        assertEquals(BYTES, display.pixels().length);
        assertEquals(-1, display.pixels()[0]);
        bus.write(0xf370, 4, 3);
        display.present(bios, Pins.ON, List.of());
        assertFalse(display.active());
        assertEquals(0x6e1f7bff, bus.read(0xa000, 4));
        bus.write(0xf370, 4, 0);
        display.present(bios, Pins.ON, List.of());
        assertEquals(BYTES, display.plane().bytes());
        assertTrue(display.cycles() > 0);
    }

    @Test void stockConsoleOnlyEverClocksOneBitPerDotEvenWithFourLargeBanks() {
        for (var model : values()) {
            var bios = boot(model, "HLT", 64 << 20, 64 << 20, 64 << 20, 64 << 20);
            var display = new BiosDisplay(bios);
            var bus = bios.cpu().bus();
            for (int line = 0; line < 25; line++) {
                display.present(bios, Pins.ON, text("MI " + line + "\n"));
                assertFalse(display.direct());
                assertEquals(0, bus.bridge().video());
                assertEquals(28_800, display.plane().bytes());
            }
            assertEquals(28_800, display.pixels().length);
            assertEquals(3, bus.read(0xf394, 4));
            display.present(bios, new Pins(true, false, false, 0, 0, 0, 0, 0, 0, 0, 0), List.of());
            assertEquals(1, bus.read(0xf394, 4));
            assertEquals(0, display.plane().bytes());
            display.present(bios, Pins.ON, List.of());
            assertEquals(28_800, display.pixels().length);
        }
    }

    @Test void bootAndSwitchUseTheInstalledChips() {
        for (var model : values()) {
            for (var ram : List.of(new int[]{16384}, new int[]{32768}, new int[]{32768, 16384}, new int[]{65536})) {
                var bios = boot(model, "HLT", ram);
                var display = new BiosDisplay(bios);
                display.present(bios, Pins.ON, List.of());
                boolean on = ram.length == 2 || ram[0] == 65536;
                assertEquals(on, display.active(), model.id);
                assertEquals(on ? BYTES : 0, display.pixels().length);
                assertEquals(display.plane(), bios.video());
                if (!on) continue;
                assertTrue(BitSet.valueOf(display.pixels()).cardinality() > 500, model.id);
                var bus = bios.cpu().bus();
                var plane = display.plane();
                assertEquals(5120, plane.lowBytes());
                assertEquals(BYTES, plane.bytes());
                assertEquals(plane.high(), bus.read(0xf040, 4));
                assertEquals(plane.low(), bus.read(0xf048, 4));
                bus.write(plane.low(), 1, 0x55);
                display.present(bios, Pins.ON, List.of());
                assertEquals(0x55, display.pixels()[plane.highBytes()]);
                display.present(bios, new Pins(true, false, true, 0,0,0,0,0,0,0,0), List.of());
                assertFalse(display.active());
                assertEquals(0, bios.video().bytes());
                assertEquals(0x55, bus.read(plane.low(), 1));
                bus.write(plane.low(), 1, 0xaa);
                display.present(bios, Pins.OFF, List.of());
                assertEquals(0xaa, bus.read(plane.low(), 1));
            }
        }
    }

    @Test void nativeScrollMovesPixelsAndPreservesTheHeader() {
        for (var model : values()) {
            var hw = board(model, 65536);
            var bios = boot(model, "HLT", 65536);
            var cartridge = BoardBios.reset(hw, 16384,
                    io.github.muxue1230.mi.plc.codegen.PlcToolchain.compile(model.hardware,
                            io.github.muxue1230.mi.plc.frontend.SourceLanguage.MIXED,
                            BoardBios.diagnosticSource(model.hardware)).image(), new byte[0],
                    Bios.Options.BARE, io.github.muxue1230.mi.plc.profile.CpuProfiles.defaults());
            for (int origin : new int[]{0, 2, 13}) {
                var display = new BiosDisplay(hw, bios, origin == 13 ? cartridge : null);
                int rows = 22 - origin;
                String letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
                var initial = new ArrayList<Bios.Event>();
                if (origin == 0) packet(initial, 1, 0, 0, 0);
                for (int i = 0; i < rows; i++) initial.addAll(text((i == 0 ? "" : "\n") + letters.charAt(i)));
                display.present(bios, Pins.ON, initial);
                var before = display.pixels();
                int top = 320 + 1280 * origin;
                int last = 320 + 1280 * 21;
                display.present(bios, Pins.ON, text("\n"));
                var after = display.pixels();
                assertArrayEquals(Arrays.copyOf(before, top), Arrays.copyOf(after, top), model.id);
                assertArrayEquals(Arrays.copyOfRange(before, top + 1280, last + 1280),
                        Arrays.copyOfRange(after, top, last), model.id + " scroll " + origin);
                assertTrue(BitSet.valueOf(Arrays.copyOfRange(after, last, last + 1280)).isEmpty());
                assertArrayEquals(new byte[]{(byte) (origin == 0 ? 1 : 0), 0, 21}, display.registers());
                display.present(bios, Pins.ON, text("A\nB\nC\nD"));
                after = display.pixels();
                assertArrayEquals(Arrays.copyOfRange(before, top, top + 4 * 1280),
                        Arrays.copyOfRange(after, last - 3 * 1280, last + 1280), model.id + " batch");
                var burst = text("\n".repeat(rows * 2) + "A");
                packet(burst, 3, 639, 359, 0);
                display.present(bios, Pins.ON, burst);
                after = display.pixels();
                assertTrue(BitSet.valueOf(Arrays.copyOfRange(after, top, last)).isEmpty(), model.id + " erase");
                assertArrayEquals(Arrays.copyOfRange(before, top, top + 1280), Arrays.copyOfRange(after, last, last + 1280));
                assertEquals(128, after[BYTES - 1] & 255, "graphics after scroll");
            }
        }
    }

    @Test void mixedBurstsMatchIndividualFirmwareCalls() {
        for (var model : values()) {
            var batched = new BiosDisplay(board(model, 65536));
            var separate = new BiosDisplay(board(model, 65536));
            var prefix = text("Retain this when a plot is invalid\n");
            batched.present(null, Pins.ON, prefix);
            separate.present(null, Pins.ON, prefix);
            var burst = new ArrayList<Bios.Event>();
            for (int[] args : new int[][]{{5, 0, 1, 640}, {6, 2, 0, 1}, {3, 3, 360, 1}, {9, 3, 1, 1}}) {
                var command = new ArrayList<Bios.Event>();
                packet(command, args[0], args[1], args[2], args[3]);
                separate.present(null, Pins.ON, command);
                burst.addAll(command);
                var mark = text("x");
                separate.present(null, Pins.ON, mark);
                burst.addAll(mark);
            }
            batched.present(null, Pins.ON, burst);
            assertArrayEquals(separate.pixels(), batched.pixels(), model.id + " rejected plots");
            assertEquals(0, batched.registers()[0]);
            burst.clear();
            for (int i = 0; i < 6; i++) {
                var command = new ArrayList<Bios.Event>();
                packet(command, 5, i, i, 639);
                separate.present(null, Pins.ON, command);
                burst.addAll(command);
                var phrase = text(i == 5 ? "\n".repeat(26) + "B\nC" : "A\n");
                separate.present(null, Pins.ON, phrase);
                burst.addAll(phrase);
            }
            batched.present(null, Pins.ON, burst);
            assertArrayEquals(separate.pixels(), batched.pixels(), model.id + " implicit page switch");
            assertArrayEquals(separate.registers(), batched.registers(), model.id);
            assertEquals(1, batched.registers()[0]);
        }
    }

    @Test void realPushOverwritesPixelsThenStaticData() {
        for (var model : values()) {
            boolean risc = model.hardware.isa() == Target.Isa.RISC;
            String push = risc ? "PUSH {R0}" : model == CISC_2 ? "PUSH AX" : "PUSH EAX";
            var bios = boot(model, push + "\nHLT\n.data\n.word 0", 65536);
            var display = new BiosDisplay(bios);
            display.present(bios, Pins.ON, List.of());
            var cpu = bios.cpu();
            var p = display.plane();
            int width = cpu.bus().target().stackBytes();
            for (int start : new int[]{p.low() + p.lowBytes(), p.low()}) {
                cpu.startAt(cpu.boot().entry());
                cpu.setRegister(risc ? 13 : 4, start);
                cpu.setRegister(0, 0x125634ab);
                cpu.run(256);
                assertEquals(Processor.Status.HALTED, cpu.status());
                assertEquals(0xab, cpu.bus().read(start - width, 1));
                assertDoesNotThrow(() -> cpu.resume(cpu.suspend()));
            }
            assertEquals(0xab, display.pixels()[BYTES - width] & 255);
        }
    }

    @Test void fullFifoAndDamagedLatchesCannotStallTheConsole() {
        for (var model : values()) {
            var bios = boot(model, "HLT", 65536);
            var display = new BiosDisplay(bios);
            display.resume(new byte[]{1, -1, -1});
            display.present(bios, Pins.ON, List.of());
            assertEquals(0, display.registers()[0], model.id);
            assertTrue(BitSet.valueOf(display.pixels()).cardinality() > 500, model.id);
            display.present(bios, Pins.ON, text("\f".repeat(Bios.MAX_EVENTS)));
            assertEquals(1, display.registers()[0], model.id);
            assertTrue(BitSet.valueOf(display.pixels()).isEmpty(), model.id);
            for (String line : List.of("W", "\n", "\t", "\b")) {
                display.present(bios, Pins.ON, text(line.repeat(Bios.MAX_EVENTS)));
                assertTrue(display.active(), model.id);
            }
            var batch = new ArrayList<Bios.Event>();
            for (int i = 0; i < Bios.MAX_EVENTS / 8; i++) packet(batch, 2, 0, 0, 0);
            display.present(bios, Pins.ON, batch);
            assertTrue(BitSet.valueOf(display.pixels()).isEmpty(), model.id);
            batch.clear();
            for (int i = 0; i < Bios.MAX_EVENTS / 8; i++) packet(batch, 5, 0, i, 639);
            display.present(bios, Pins.ON, batch);
            assertEquals(WIDTH * (Bios.MAX_EVENTS / 8), BitSet.valueOf(display.pixels()).cardinality(), model.id);
            var at = display.plane();
            if (model == CISC_2) bios.cpu().bus().supply(at.high(), 1, 0x18);
            else bios.cpu().bus().write(at.high(), 1, 0x18);
            assertEquals(0x18, display.pixels()[0]);
            assertEquals(0xff, display.pixels()[1] & 255);
        }
    }

    @Test void commandAndTerminalPixelsAreIdenticalOnEverySku() {
        byte[] reference = null;
        for (var model : values()) {
            var bios = boot(model, "HLT", 65536);
            var display = new BiosDisplay(bios);
            var batch = new ArrayList<Bios.Event>();
            packet(batch, 1, 0, 0, 0);
            batch.addAll(text("A\tB\nMIR\bI\rP\nCafé / 中文"));
            display.present(bios, Pins.ON, batch);
            assertEquals(0xf0, display.pixels()[320] & 255);
            assertEquals(0x03, display.pixels()[321] & 255);
            if (reference == null) reference = display.pixels();
            else assertArrayEquals(reference, display.pixels(), model.id);
            var expected = new BitSet();
            var rng = new Random(1234);
            for (int i = 0; i < 10; i++) {
                batch.clear();
                if (i == 0) packet(batch, 2, 0, 0, 0);
                for (int j = 0; j < 30; j++) {
                    int op = 3 + rng.nextInt(4), x = rng.nextInt(640), y = rng.nextInt(360);
                    int end = op < 5 ? x : x + rng.nextInt(640 - x);
                    packet(batch, op, x, y, end);
                    expected.set(y * WIDTH + x, y * WIDTH + end + 1, (op & 1) != 0);
                }
                display.present(bios, Pins.ON, batch);
                assertEquals(expected, BitSet.valueOf(display.pixels()), model.id);
            }
            batch.clear();
            for (int[] bad : List.of(new int[]{640,0,640}, new int[]{1,360,1}, new int[]{1,65535,5},
                    new int[]{5,0,4}, new int[]{0,0,65535}, new int[]{65535,0,0})) {
                packet(batch, 5, bad[0], bad[1], bad[2]);
            }
            display.present(bios, Pins.ON, batch);
            assertEquals(expected, BitSet.valueOf(display.pixels()));
        }
    }
}
