package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
