package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.peripheral.Spi;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class BoardBiosTest {
    private static Hardware hardware(CpuModel model) {
        return new Hardware(model.hardware, 32768, List.of(65536), List.of());
    }

    private static BoardBios.Result start(CpuModel model, byte[] chip) {
        return BoardBios.reset(hardware(model), 16384, chip, new byte[]{77, 73, 82, 77},
                new Bios.Options(f -> true, f -> true, new byte[]{0, 9}, null, null), CpuProfiles.defaults());
    }

    private static BoardBios.Result risc(String body) {
        var code = "#!MI-PLC 2\n#@target bios\n.global main\nmain:\n" + body;
        return start(RISC_2, PlcToolchain.compile(RISC_2.hardware, SourceLanguage.RISC_ASM, code).image());
    }

    @TestFactory
    Stream<DynamicTest> fullDiagnosticsOnlyComeFromAnEditableCartridge() {
        return Arrays.stream(values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var hw = hardware(model);
            var panel = new BiosDisplay(hw);
            panel.present(null, BiosDisplay.Pins.ON, List.of());
            var basic = BitSet.valueOf(panel.pixels());
            assertFalse(basic.isEmpty());
            assertTrue(basic.length() <= 36 * BiosDisplay.WIDTH, "basic POST must leave the console free");
            var source = BoardBios.diagnosticSource(model.hardware);
            assertTrue(source.length() <= ProgramText.MAX_LENGTH);
            var lang = model.hardware.isa() == Target.Isa.RISC ? SourceLanguage.RISC_ASM : SourceLanguage.CISC_ASM;
            var image = PlcToolchain.compile(model.hardware, lang, source).image();
            var cartridge = start(model, image);
            assertNotNull(cartridge.video());
            assertFalse(cartridge.held());
            assertTrue(cartridge.cycles() > 0);
            var display = new BiosDisplay(hw, null, cartridge);
            display.present(null, BiosDisplay.Pins.ON, cartridge.events());
            assertTrue(BitSet.valueOf(display.pixels()).length() > 192 * BiosDisplay.WIDTH);
            for (int page : new int[]{1, 0}) {
                var terminal = new ArrayList<Bios.Event>();
                terminal.add(new Bios.Event(18, page));
                terminal.addAll(Collections.nCopies(7, new Bios.Event(18, 0)));
                terminal.addAll(Collections.nCopies(21, new Bios.Event(16, '\n')));
                display.present(null, BiosDisplay.Pins.ON, terminal);
                display.present(null, BiosDisplay.Pins.ON, List.of(new Bios.Event(16, '\n')));
                assertEquals(21, display.registers()[2]);
            }
            // Worst-case payloads are legal on the replaceable console too.
            for (int c : new int[]{'W', '\n', '\t', '\f'}) {
                display.present(null, BiosDisplay.Pins.ON, Collections.nCopies(Bios.MAX_EVENTS, new Bios.Event(16, c)));
                assertTrue(display.active());
            }
            var batch = new ArrayList<Bios.Event>();
            while (batch.size() + 9 <= Bios.MAX_EVENTS) {
                batch.add(new Bios.Event(16, '\n'));
                for (int value : new int[]{3, 0, 1, 0, 1, 0, 0, 0}) batch.add(new Bios.Event(18, value));
            }
            display.present(null, BiosDisplay.Pins.ON, batch);
            assertEquals(1, BitSet.valueOf(display.pixels()).cardinality());
            assertTrue(BitSet.valueOf(display.pixels()).get(BiosDisplay.WIDTH + 1));
            for (var pair : List.of("W\n", "\n\n\nX", "\n".repeat(21) + "X", "\n".repeat(30))) {
                var events = pair.repeat(Bios.MAX_EVENTS / pair.length()).chars().mapToObj(c -> new Bios.Event(16, c)).toList();
                display.present(null, BiosDisplay.Pins.ON, events);
                assertEquals(21, display.registers()[2]);
                assertEquals(pair.endsWith("X") ? 1 : 0, display.registers()[1]);
                assertTrue(display.cycles() < 262144, "skip lines already beyond the top of the log");
            }
            display.present(null, BiosDisplay.Pins.OFF, List.of());
            assertFalse(display.active());
        }));
    }

    @TestFactory
    Stream<DynamicTest> bootPoliciesFromCReadBothChips() {
        return Arrays.stream(values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var fw = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                    #!MI-PLC 2
                    #@target bios
                    #@language c
                    #include <miplcstd.h>
                    void scan(void) {
                        if (mi_bios_info(MI_HW_INSTALLED_RAM) == 65536 &&
                            mi_bios_info(MI_HW_MAIN_BYTES) == 4 &&
                            mi_bios_info(MI_HW_MAIN_CAPACITY) == 32768 &&
                            mi_bios_main(0) == 77 && mi_bios_main(4) == -1 &&
                            mi_bios_rescue(1) == 9) {
                            mi_print("OK");
                            mi_bios_hold(7);
                        }
                    }
                    """);
            var boot = start(model, fw.image());
            assertEquals(7, boot.hold());
            assertEquals(List.of(new Bios.Event(16, 79), new Bios.Event(16, 75)), boot.events());
        }));
    }

    @TestFactory
    Stream<DynamicTest> applicationCanReadFullWidthHardwareValues() {
        return Arrays.stream(values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var fw = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                    #include <miplcstd.h>
                    void scan(void) {
                        if (mi_bios_info(MI_HW_INSTALLED_RAM) == 65536 &&
                            mi_bios_info(MI_HW_RAM_BYTES) == 65536 &&
                            mi_bios_info(MI_HW_MAIN_BYTES) == -1 &&
                            mi_bios_rescue(1) == 9 && mi_bios_rescue(65537) == -1)
                            mi_putc(65);
                    }
                    """);
            var post = Bios.post(hardware(model), fw.image(), null, new byte[2048],
                    new Bios.Options(f -> true, f -> true, new byte[]{0, 9}, null, null));
            assertTrue(post.ready(), () -> String.valueOf(post.failure()));
            var profiles = CpuProfiles.defaults();
            var plc = new PlcMachine(post.machine(), profiles, false);
            var scan = plc.scan(4, Map.of(), profiles);
            assertTrue(scan.success(), () -> String.valueOf(scan.fault()));
            assertEquals(List.of(new Bios.Event(16, 65)), plc.bios().drainEvents());
        }));
    }

    @TestFactory
    Stream<DynamicTest> keyboardCardIsReadableFromBiosBeforeMainStarts() {
        return Arrays.stream(values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var firmware = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                    #!MI-PLC 2
                    #@target bios
                    #@language c
                    #include <miplcstd.h>
                    void scan(void) {
                        if (mi_bios_spi(0, MI_SPI_ID) != MI_HID_ID ||
                            mi_bios_spi(0, MI_HID_POP) != MI_HID_RELEASE_ALL ||
                            mi_bios_spi(0, MI_HID_POP) != (MI_HID_DOWN | 65) ||
                            mi_bios_spi(0, MI_HID_KEY | 65) != 1 ||
                            mi_bios_spi(0, MI_HID_X) != 452 ||
                            mi_bios_spi(0, MI_HID_Y) != 13) { mi_bios_hold(9); return; }
                        mi_putc(65);
                    }
                    """);
            var options = new Bios.Options(f -> true, f -> true, null, Spi.card("mi:spi_hid_card", Spi.HID), null);
            var boot = BoardBios.reset(hardware(model), 32768, firmware.image(), new byte[0], new byte[0],
                    options, CpuProfiles.defaults(), true);
            var chip = new Spi.Slave();
            chip.hid().connect();
            chip.hid().offer(0x1041);
            chip.hid().move(452, 13);
            for (int i = 1; i <= 6; i++) {
                assertTrue(boot.waiting());
                var slot = boot.machine().devices().slot(0);
                assertNotNull(chip.commit(slot, Spi.HID, new Spi.Pins(0, 0, 0, 0, 0), i));
                boot = boot.resume(i);
            }
            assertFalse(boot.waiting());
            assertEquals(0, boot.hold());
            assertEquals(List.of(new Bios.Event(16, 65)), boot.events());
        }));
    }

    @TestFactory
    Stream<DynamicTest> aRealBChipCanClockBothSocketsAndPassSramToMain() {
        return Arrays.stream(values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var firmware = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                    #!MI-PLC 2
                    #@target bios
                    #@language c
                    #include <miplcstd.h>
                    void scan(void) {
                        int card = mi_bios_spi(0, MI_SPI_ID);
                        int sample = mi_bios_spi(1, MI_ADC_READ);
                        if (card != 0x2101 || sample != 4095 || mi_bios_spi(1, 0xffff) != -1 ||
                            mi_bios_info(MI_HW_LIB_BYTES) != 2 || mi_bios_lib(1) != 66 ||
                            mi_bios_lib(2) != -1 || mi_bios_main(0) != 77) {
                            mi_bios_hold(9);
                            return;
                        }
                        volatile uint16_t *buffer = (volatile uint16_t *)0x9000;
                        buffer[0] = (uint16_t)sample;
                        buffer[1] = 42;
                        mi_bios_keep(0x9000, 2);
                        mi_putc(mi_bios_lib(1));
                    }
                    """);
            var options = new Bios.Options(f -> true, f -> true, null, Spi.card("mi:nic", Spi.NETWORK),
                    Spi.card("mi:adc", Spi.ADC_PWM));
            var profiles = CpuProfiles.defaults();
            byte[] main = {77}, lib = {1, 66};
            var boot = BoardBios.reset(hardware(model), 32768, firmware.image(), main, lib, options, profiles, true);
            main[0] = lib[1] = 0;
            assertTrue(boot.waiting());
            assertEquals(0, boot.frames());
            var first = boot;
            assertThrows(IllegalStateException.class, () -> first.resume(1));
            var pins = new Spi.Pins(15, 1024, 0, 0, 0);
            var nic = new Spi.Slave();
            var adc = new Spi.Slave();
            int[] expect = {Spi.NETWORK, 4095, -1};
            for (int i = 0; i < expect.length; i++) {
                var bios = boot.machine();
                var window = bios.devices().slot(i == 0 ? 0 : 1);
                assertTrue(window.pending(Spi.TX));
                int rx = (i == 0 ? nic : adc).commit(window, i == 0 ? Spi.NETWORK : Spi.ADC_PWM, pins, i + 1);
                assertEquals(expect[i], rx);
                boot = boot.resume(i + 1);
                assertThrows(IllegalStateException.class, () -> first.resume(9));
            }
            assertFalse(boot.waiting());
            assertEquals(3, boot.frames());
            assertEquals(0, boot.hold());
            assertEquals(List.of(new Bios.Event(16, 66)), boot.events());
            var loader = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                    #include <miplcstd.h>
                    void scan(void) {
                        volatile uint16_t *data = (volatile uint16_t *)0x9000;
                        if (data[0] == 4095 && data[1] == 0 && mi_bios_info(MI_HW_LIB_BYTES) == -1) mi_putc(76);
                    }
                    """);
            var cpu = Bios.post(hardware(model), loader.image(), null, new byte[2048], options).machine();
            boot.handoff(cpu);
            var plc = new PlcMachine(cpu, profiles, true);
            assertTrue(plc.scan(4, Map.of(), profiles).success());
            assertEquals(List.of(new Bios.Event(16, 76)), plc.bios().drainEvents());
        }));
    }

    @Test void handoffCannotTurnARamCopyIntoRomMmioOrAnOutOfRangeAccess() {
        for (String range : List.of("0x7fff,2", "0xbfff,2", "0xc000,1", "0xf400,2", "0x1c000,1",
                "0x8000,-1", "0x8000,2147483647")) {
            var code = "#!MI-PLC 2\n#@target bios\n#@language c\n#include <miplcstd.h>\n"
                    + "void scan(void) { mi_bios_keep(" + range + "); }";
            byte[] image = PlcToolchain.compile(RISC_2.hardware, SourceLanguage.C, code).image();
            var error = assertThrows(BoardBios.BootFault.class, () -> start(RISC_2, image), range);
            assertTrue(error.getMessage().contains("CAPABILITY"), error.getMessage());
        }
    }

    @TestFactory
    Stream<DynamicTest> ordinaryCStillCannotWriteTheDeviceWindowByPointer() {
        return Arrays.stream(values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var code = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                    #include <miplcstd.h>
                    void scan(void) {
                        volatile uint16_t *port = (volatile uint16_t *)0xf400;
                        port[1] = 0x9000;
                    }
                    """);
            var options = new Bios.Options(f -> true, f -> true, null, Spi.card("mi:nic", Spi.NETWORK), null);
            var bios = Bios.post(hardware(model), code.image(), null, new byte[2048], options).machine();
            var profiles = CpuProfiles.defaults();
            var app = new PlcMachine(bios, profiles, true);
            var scan = app.scan(4, Map.of(), profiles);
            assertFalse(scan.success());
            assertEquals("FAULT_INDEX", scan.fault().code().name());
            assertFalse(bios.devices().slot(0).pending(Spi.TX));
        }));
    }

    @Test void aBusyFirmwareLoopCannotRefillTheBootBudgetByClockingACard() {
        var fw = PlcToolchain.compile(RISC_2.hardware, SourceLanguage.C, """
                #!MI-PLC 2
                #@target bios
                #@language c
                #include <miplcstd.h>
                void scan(void) {
                    while (1) mi_bios_spi(0, MI_NIC_COUNT);
                }
                """);
        var options = new Bios.Options(f -> true, f -> true, null, Spi.card("mi:nic", Spi.NETWORK), null);
        var first = BoardBios.reset(hardware(RISC_2), 32768, fw.image(), new byte[0], options, CpuProfiles.defaults());
        var pins = new Spi.Pins(0, 1024, 0, 0, 0);
        var card = new Spi.Slave();
        var error = assertThrows(IllegalArgumentException.class, () -> {
            var boot = first;
            for (int tick = 1; tick <= BoardBios.MAX_FRAMES; tick++) {
                assertTrue(boot.waiting());
                card.commit(boot.machine().devices().slot(0), Spi.NETWORK, pins, tick);
                boot = boot.resume(tick);
            }
        });
        assertTrue(error.getMessage().contains("WATCHDOG"), error.getMessage());
    }

    @Test void bootCodeDecidesWhetherToHandOff() {
        var boot = risc("""
                MOV R0, #0
                SVC #20
                SVC #16
                MOV R0, #1
                SVC #19
                SVC #23
                HLT
                """);
        assertEquals(9, boot.hold());
        assertEquals(List.of(new Bios.Event(16, 77)), boot.events());
        assertFalse(risc("HLT").held());
        assertThrows(IllegalArgumentException.class, () -> risc("MOV R0, #1\nSVC #24\nHLT"));
        var err = assertThrows(IllegalArgumentException.class, () -> risc("B main"));
        assertTrue(err.getMessage().contains("WATCHDOG"), err.getMessage());
        var ordinary = PlcToolchain.compile(RISC_2.hardware, SourceLanguage.RISC_ASM, ".global main\nmain: HLT").image();
        assertThrows(IllegalArgumentException.class, () -> start(RISC_2, ordinary));
    }
}
