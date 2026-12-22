package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Check the input/output plots in both Patchouli translations against the shipped programs. */
class GuideProgramTest {
    private static String example(String file) throws IOException {
        try (var stream = GuideProgramTest.class.getResourceAsStream("/examples/" + file)) {
            assertNotNull(stream, file);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @TestFactory
    List<DynamicTest> stationLabel() throws IOException {
        String text = example("station.st");
        return List.of(CpuModel.CISC_3, CpuModel.RISC_3).stream().map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var profiles = CpuProfiles.defaults();
            var build = PlcToolchain.compile(model.hardware, SourceLanguage.ST, text);
            var plc = new PlcMachine(PlcToolchainTest.boot(model, build.image()), profiles, false);
            assertNull(plc.scan(4, Map.of(), profiles).fault());
            assertEquals("A-水泵", plc.inspectText("name"));
            assertEquals(4, plc.inspect("n"));
            assertEquals(4, plc.inspect("pos"));
        })).toList();
    }

    @TestFactory
    List<DynamicTest> biosAndScrollingExercises() throws IOException {
        String policy = example("boot.c"), letters = example("scroll.c");
        var profiles = CpuProfiles.defaults();
        return Arrays.stream(CpuModel.values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var hw = new Hardware(model.hardware, 16384, List.of(65536), List.of());
            var main = PlcToolchain.compile(model.hardware, letters).image();
            var chip = PlcToolchain.compile(model.hardware, policy).image();
            var passing = BoardBios.reset(hw, 16384, chip, main, Bios.Options.BARE, profiles);
            assertFalse(passing.held());
            var strict = PlcToolchain.compile(model.hardware, policy.replace("65536", "131072")).image();
            var hold = BoardBios.reset(hw, 16384, strict, main, Bios.Options.BARE, profiles);
            assertEquals(64, hold.hold());

            var diagnostic = BoardBios.diagnosticSource(model.hardware);
            for (int first : new int[]{2, 13, 14}) {
                var listing = first == 14 ? diagnostic.replaceFirst("(?m)(?<=MOV R1, #|MOV AX, |MOV EAX, )13$", "14") : diagnostic;
                var startup = first == 2 ? passing : BoardBios.reset(hw, 16384,
                        PlcToolchain.compile(model.hardware, listing).image(), main, Bios.Options.BARE, profiles);
                var plc = new PlcMachine(Bios.post(hw, main).machine(), profiles, true);
                var panel = new BiosDisplay(hw, plc.bios(), startup);
                panel.present(plc.bios(), BiosDisplay.Pins.ON, startup.events());
                for (int n = 0; n < 26; n++) {
                    var scan = plc.scan((n + 1L) * plc.layout().scanTicks(), Map.of(), profiles);
                    assertTrue(scan.success(), () -> String.valueOf(scan.fault()));
                    var bytes = plc.bios().drainEvents();
                    assertEquals(List.of(new Bios.Event(16, 65 + n), new Bios.Event(16, 10)), bytes);
                    panel.present(plc.bios(), BiosDisplay.Pins.ON, bytes);
                }
                // Each exercise ends with a blank line. Draw the expected H/S/T ... Z without any scrolling.
                var expected = new BiosDisplay(hw);
                String log = String.join("\n", "ABCDEFGHIJKLMNOPQRSTUVWXYZ".substring(first + 5).split(""));
                expected.present(null, BiosDisplay.Pins.ON, log.chars().mapToObj(c -> new Bios.Event(16, c)).toList());
                int row = 1280, top = 320 + first * row;
                assertArrayEquals(Arrays.copyOfRange(expected.pixels(), 2880, 2880 + (22 - first) * row),
                        Arrays.copyOfRange(panel.pixels(), top, top + (22 - first) * row), "first row " + first);
                assertArrayEquals(new byte[]{0, 0, 21}, panel.registers());
            }
        })).toList();
    }

    @TestFactory
    List<DynamicTest> drainPlots() throws IOException {
        var tests = new ArrayList<DynamicTest>();
        var profiles = CpuProfiles.defaults();
        var languages = EnumSet.noneOf(SourceLanguage.class);
        for (var row : example("drain.csv").lines().skip(1).toList()) {
            String[] fields = row.split(",");
            var language = SourceLanguage.fromFile(fields[0]);
            languages.add(language);
            String source = example(fields[0]);
            for (var model : CpuModel.values()) {
                if (!language.accepts(model.hardware)) continue;
                if (!fields[1].equals("auto") && !fields[1].equals(model.id)) continue;
                tests.add(DynamicTest.dynamicTest(language + " " + model, () -> {
                    var build = PlcToolchain.compile(model.hardware, source);
                    var plc = new PlcMachine(PlcToolchainTest.boot(model, build.image()), profiles, false);
                    var observed = new StringBuilder();
                    for (int i = 0; i < fields[2].length(); i++) {
                        double wet = fields[2].charAt(i) == '1' ? 1 : 0;
                        var scan = plc.scan((i + 1L) * plc.layout().scanTicks(), Map.of("rig.FLOODED", wet), profiles);
                        assertTrue(scan.success(), () -> String.valueOf(scan.fault()));
                        var run = scan.outputs().get("drain.RUN");
                        assertNotNull(run, () -> "scan " + (observed.length() + 1) + " " + scan.outputs());
                        assertTrue(run == 0 || run == 1);
                        observed.append(run.intValue());
                    }
                    assertEquals(fields[3], observed.toString(), () -> "scan ticks " + plc.layout().scanTicks());
                }));
            }
        }
        assertEquals(EnumSet.allOf(SourceLanguage.class), languages);
        assertEquals(40, tests.size());
        return tests;
    }
}
