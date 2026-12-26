package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.peripheral.ExpansionWindow;
import io.github.muxue1230.mi.plc.peripheral.InterruptController;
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

    private static BoardBios.Result inputFirmware(CpuModel model, String body) {
        var firmware = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                #!MI-PLC 2
                #@target bios
                #@language c
                #include <miplcstd.h>
                void scan(void) {
                    int slot = mi_bios_info(MI_HW_INPUT_SLOT);
                    if (slot < 0) {
                        mi_bios_input_enable(MI_INPUT_X0 | MI_INPUT_X1);
                        return;
                    }
                    int frame = mi_bios_info(MI_HW_INPUT_FRAME);
                    %s
                }
                """.formatted(body));
        var options = new Bios.Options(f -> true, f -> true, null, Spi.card("mi:spi_adc_card", Spi.ADC_PWM),
                Spi.card("mi:spi_hid_card", Spi.HID));
        return BoardBios.reset(hardware(model), 32768, firmware.image(), new byte[0], new byte[0],
                options, CpuProfiles.defaults(), true);
    }

    @TestFactory
    Stream<DynamicTest> onlyTheGuestInputServiceChoosesThePhysicalFrameAndTheMainReply() {
        return Arrays.stream(values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var boot = inputFirmware(model, """
                    if (frame == 7) { mi_bios_input_reply(0xbeef); return; }
                    int word = mi_bios_spi(slot, frame == 8 ? MI_HID_POP : frame);
                    if (word == (MI_HID_DOWN | 65)) word = MI_HID_DOWN | 66;
                    mi_bios_input_reply(word);
                    """);
            assertFalse(boot.waiting());
            assertEquals(2, boot.inputMask());
            assertNull(boot.input(0));
            var port = boot.input(1);
            var card = new Spi.Slave();
            var hid = card.hid();
            hid.connect();
            hid.offer(0x1041);
            hid.move(550, 270);
            var pins = new Spi.Pins(0, 0, 0, 0, 0);
            assertEquals(-1, card.transfer(Spi.HID, 0x1000, pins, 0, null));
            assertEquals(0xbeef, card.transfer(Spi.HID, 7, pins, 0, port),
                    () -> "Input service fault " + ((BiosInput) port).fault());
            assertEquals(0x8002, port.exchange(hid, 0x2000),
                    () -> "Input service fault " + ((BiosInput) port).fault());
            assertEquals(0x6000, port.exchange(hid, 0x1000));
            assertEquals(0x1042, port.exchange(hid, 8));
            assertEquals(0, port.exchange(hid, 8));
            assertEquals(550, port.exchange(hid, 0x5000));
            assertEquals(270, port.exchange(hid, 0x6000));
            assertEquals(-1, port.exchange(hid, 0x7000));
        }));
    }

    @Test
    void narrowAndWideApplicationRegistersCannotBypassTheBChip() {
        var boot = inputFirmware(RISC_2, "mi_bios_input_reply(mi_bios_spi(slot, MI_HID_POP) + 1);");
        var bus = new MemoryBus(RISC_2.hardware, new MemoryLayout(65536, 0));
        var irq = new InterruptController();
        var window = new ExpansionWindow(bus, irq, 1, Spi.card("mi:spi_hid_card", Spi.HID));
        var card = new Spi.Slave();
        var pins = new Spi.Pins(0, 0, 0, 0, 0);
        card.hid().connect();
        card.hid().offer(0x1041);
        int base = Region.EXT_1.base;
        bus.write(base + Spi.IRQ_ENABLE, 2, 1);
        bus.write(base + Spi.TX, 2, 0x1000);
        assertEquals(-1, card.commit(window, Spi.HID, pins, 1, null));
        assertEquals(0xffff, bus.read(base + Spi.RX, 2));
        assertEquals(Spi.ERROR, bus.read(base + Spi.STATUS, 2));
        assertEquals(0x8002, card.hid().sample(0x2000));
        irq.clear(0xffff);
        bus.write(base + Spi.STATUS, 2, Spi.ERROR);
        bus.write(base + Spi.WIDE + Spi.TX * 2, 4, 0x1000);
        assertEquals(0x6001, card.commit(window, Spi.HID, pins, 2, boot.input(1)));
        assertEquals(Spi.READY, bus.read(base + Spi.WIDE + Spi.STATUS * 2, 4));
        assertEquals(1 << 11, irq.pending());
        bus.write(base + Spi.TX, 2, 0x1000);
        assertEquals(0x1042, card.commit(window, Spi.HID, pins, 3, boot.input(1)));
        assertEquals(0x1042, bus.read(base + Spi.RX, 2));
        assertEquals(0x8000, card.hid().sample(0x2000));
    }

    @Test
    void failedDriverCallsNeverReturnRawDataOrConsumeAnEvent() {
        var card = new Spi.Slave();
        var hid = card.hid();
        hid.connect();
        hid.offer(0x1041);
        for (String body : List.of("", "mi_bios_input_reply(65536);", "mi_bios_input_reply(23); mi_bios_input_reply(42);",
                "mi_bios_input_reply(mi_bios_spi(slot, frame));", "while (frame > 0) { frame = frame + 1; }",
                "mi_bios_input_enable(1);", "mi_bios_input_reply(mi_bios_spi(0, 4096));")) {
            var service = inputFirmware(RISC_2, "int word = mi_bios_spi(slot, MI_HID_POP); " + body).input(1);
            assertEquals(-1, service.exchange(hid, 0x1000), body);
            assertEquals(0x8002, hid.sample(0x2000));
        }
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
    Stream<DynamicTest> ordinaryCAndAssemblySeeTheSameWiredRegisters() {
        return Arrays.stream(values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var code = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                    #include <miplcstd.h>
                    void scan(void) {
                        if (mi_bios_info(MI_HW_BITS) == 32) {
                            volatile uint32_t *port = (volatile uint32_t *)0xf500;
                            port[1] = 0x9000;
                        } else {
                            volatile uint16_t *port = (volatile uint16_t *)0xf400;
                            port[1] = 0x9000;
                        }
                        *(volatile uint32_t *)0xf380 = 1000000;
                    }
                    """);
            var options = new Bios.Options(f -> true, f -> true, null, Spi.card("mi:nic", Spi.NETWORK), null);
            var bios = Bios.post(hardware(model), code.image(), null, new byte[2048], options).machine();
            var profiles = CpuProfiles.defaults();
            var app = new PlcMachine(bios, profiles, true);
            var scan = app.scan(4, Map.of(), profiles);
            assertTrue(scan.success(), () -> String.valueOf(scan.fault()));
            assertEquals(1_000_000, bios.cpu().bus().bridge().clock());
            assertEquals(Map.of(Spi.TX, 0x9000), bios.devices().slot(0).drainOutputs());
        }));
    }

    @Test void residentFirmwareSamplesItsOwnOscillatorBeforeHandoff() {
        var fw = PlcToolchain.compile(RISC_3.hardware, SourceLanguage.C, """
                #!MI-PLC 2
                #@target bios
                #@language c
                #include <miplcstd.h>
                void scan(void) {
                    mi_reg_write(MI_CPU_HZ, mi_reg_read(MI_CPU_RATED) + 1000000);
                    while (1) { mi_reg_read(MI_CPU_HZ); }
                }
                """);
        var boot = BoardBios.reset(hardware(RISC_3), 32768, fw.image(), new byte[0], Bios.Options.BARE, CpuProfiles.defaults());
        assertTrue(boot.waiting());
        assertEquals(800_000, boot.cycleBudget());
        assertEquals(RISC_3.defaults().fullWatts(), boot.busyWatts());
        var hot = boot.resume(1);
        assertEquals(800_000, hot.busyCycles());
        assertEquals(RISC_3.defaults().watts(800_000, 800_000, 16_000_000), hot.busyWatts());
        var half = hot.resume(2, 400_000);
        assertEquals(400_000, half.busyCycles());
        assertEquals(RISC_3.defaults().watts(400_000, 800_000, 16_000_000), half.busyWatts());
    }

    @Test void aResidentFirmwareClocksOnlyOneSpiFramePerPoweredTick() {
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
        var boot = first;
        for (int tick = 1; tick <= 2048; tick++) {
            assertTrue(boot.pendingTx());
            card.commit(boot.machine().devices().slot(0), Spi.NETWORK, pins, tick);
            boot = boot.resume(tick);
        }
        assertEquals(2048, boot.frames());
        assertTrue(boot.cycles() > 196608);
    }

    @Test void ramChainloaderStartsWithoutParsingTheSecondImageOrHandoff() {
        var t = RISC_3.hardware;
        var image = PlcToolchain.compile(t, SourceLanguage.RISC_ASM, """
                #!MI-PLC 2
                #@target bios
                .global main
                main:
                MOV R1, #0xf360
                MOV R2, #0x01000000
                STR R2, [R1]
                MOV R3, #0x9000
                STR R3, [R1, #4]
                MOV R2, #12
                STR R2, [R1, #8]
                STR R2, [R1, #12]
                MOV PC, R3
                """).image();
        var media = java.nio.ByteBuffer.allocate(12);
        for (var op : List.of("MOVW R0, #37", "SVC #23", "HLT"))
            media.put(io.github.muxue1230.mi.plc.risc.RiscAssembler.encode(t, op).bytes());
        var result = BoardBios.reset(hardware(RISC_3), 32768, image, media.array(), Bios.Options.BARE,
                CpuProfiles.defaults());
        assertEquals(37, result.hold());
    }

    @Test void waitResumesAtTheNextInstructionAndUnloadedFirmwareDoesNotRestart() {
        var code = """
                MOVW R0, #2
                MOVW R1, #0xf020
                STR R0, [R1]
                MOVW R1, #0x9000
                MOVW R0, #37
                STR R0, [R1]
                WFI
                LDR R0, [R1]
                SVC #23
                HLT
                """;
        var initial = risc(code);
        assertTrue(initial.waiting());
        assertFalse(initial.pendingTx());
        initial.machine().cpu().bus().write(0x9000, 4, 62);
        var saved = initial.saveBoundary();
        var reloaded = risc(code).resumeBoundary(saved);
        assertEquals(62, reloaded.resume(25).hold());
        assertThrows(IllegalArgumentException.class, () -> risc("WFI\nHLT").resumeBoundary(saved));
    }

    @TestFactory
    Stream<DynamicTest> clockLatchDoesNotCarryTheBootStackOrEraseTheApplicationData() {
        return Arrays.stream(values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var hw = hardware(model);
            var profiles = CpuProfiles.defaults();
            var image = PlcToolchain.compile(model.hardware, SourceLanguage.MIXED, """
                    VAR a := 1, b := 1, c := 0, d := 1, e := 1, f := 0
                    [a] [b] [/c] [d] [e] [/f] -> (ok)
                    out := ok;
                    """).image();
            var firmware = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                    #!MI-PLC 2
                    #@target bios
                    #@language c
                    #include <miplcstd.h>
                    void scan(void) {
                        mi_reg_write(0x8000, 0);
                        mi_reg_write(0x9000, 42);
                        mi_bios_keep(0x9000, 4);
                        mi_reg_write(MI_CPU_HZ, mi_reg_read(MI_CPU_MAX));
                        mi_reg_write(MI_VIDEO_FORMAT, MI_VIDEO_OFF);
                        mi_reg_write(MI_BOARD_CONTROL, MI_KEEP_CLOCK);
                    }
                    """).image();
            var b = BoardBios.reset(hw, 16384, firmware, image, Bios.Options.BARE, profiles);
            var primary = Bios.post(hw, image).machine();
            var bus = primary.cpu().bus();
            int max = bus.read(0xf384, 4);
            assertEquals(0, bus.bridge().clock());
            b.handoff(primary);
            assertEquals(max, bus.bridge().clock());
            assertEquals(0, bus.bridge().video());
            assertEquals(0, bus.bridge().control());
            assertEquals(42, bus.inspect(0x9000, 4));
            var plc = new PlcMachine(primary, profiles, false);
            var scan = plc.scan(plc.layout().scanTicks(), Map.of(), profiles);
            assertTrue(scan.success(), () -> String.valueOf(scan.fault()));
            assertEquals(max / 20 * plc.layout().scanTicks(), scan.budget());
            assertEquals(1, plc.inspect("out"));
        }));
    }

    @Test void requestedHandoffKeepsBoardIncludingVectorsPagingAndClock() {
        var b = risc("""
                MOVW R1, #0xf390
                MOVW R0, #2
                STR R0, [R1]
                MOVW R1, #0x9000
                MOVW R0, #0xa007
                STR R0, [R1]
                MOVW R2, #0xf300
                STR R1, [R2]
                MOVW R1, #0x8000
                STR R1, [R2, #4]
                MOVW R1, #1
                STR R1, [R2, #8]
                MOVW R1, #0xf380
                MOVW R0, #60000
                STR R0, [R1]
                MOVW R1, #0x8000
                MOVW R0, #51
                STR R0, [R1]
                MOVW R1, #0x0004
                MOVW R0, #0x9000
                STR R0, [R1]
                HLT
                """);
        var image = PlcToolchain.compile(RISC_2.hardware, SourceLanguage.RISC_ASM, ".global main\nmain: HLT").image();
        var next = Bios.post(hardware(RISC_2), image).machine();
        b.handoff(next);
        var bus = next.cpu().bus();
        assertEquals(60000, bus.bridge().clock());
        assertEquals(0x9000, bus.inspect(4, 4));
        assertEquals(51, bus.read(0x8000, 4));
        assertEquals(51, bus.inspect(0xa000, 4));
        assertTrue(bus.read(0xf3a8, 4) > 0);
        assertEquals(image.length, bus.read(0xf3a0, 4));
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
        var busy = risc("B main");
        assertTrue(busy.waiting());
        assertFalse(busy.pendingTx());
        long before = busy.cycles();
        var next = busy.resume(1);
        assertTrue(next.cycles() > before && next.cycles() - before <= RISC_2.defaults().budget(true) + 16);
        var ordinary = PlcToolchain.compile(RISC_2.hardware, SourceLanguage.RISC_ASM, ".global main\nmain: HLT").image();
        assertThrows(IllegalArgumentException.class, () -> start(RISC_2, ordinary));
    }
}
