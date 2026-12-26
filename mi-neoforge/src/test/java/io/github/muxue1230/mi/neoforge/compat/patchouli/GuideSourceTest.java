package io.github.muxue1230.mi.neoforge.compat.patchouli;

import com.google.gson.JsonParser;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Full drain programs are exercised on all physical CPU models in GuideProgramTest. */
class GuideSourceTest {
    @TestFactory
    List<DynamicTest> compileExerciseBodies() throws Exception {
        List<DynamicTest> tests = new ArrayList<>();
        var url = getClass().getResource("/assets/mi/patchouli_books");
        assertNotNull(url);
        try (var entries = Files.walk(Path.of(url.toURI()))) {
            for (var file : entries.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                var entry = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                if (!entry.has("pages")) continue;
                int i = 0;
                for (var value : entry.getAsJsonArray("pages")) {
                    i++;
                    var page = value.getAsJsonObject();
                    if (!"mi:plc_code".equals(page.get("type").getAsString())) continue;
                    String code = page.get("source").getAsString();
                    String language = page.get("language").getAsString();
                    if (code.startsWith("#!MI-PLC ") || language.equals("io") || language.equals("text") || language.equals("sh")) continue;
                    if (language.equals("c") && !code.contains("scan(") && !code.contains("main(")) continue; // header and include fragments
                    tests.add(DynamicTest.dynamicTest(file.subpath(file.getNameCount() - 4, file.getNameCount()) + " p" + i, () -> {
                        var normalized = switch (language) {
                            case "cisc_2_asm", "cisc_3_asm" -> "cisc_asm";
                            case "risc_3_asm" -> "risc_asm";
                            default -> language;
                        };
                        var lang = SourceLanguage.parse(normalized);
                        var cpu = switch (language) {
                            case "cisc_3_asm" -> CpuModel.CISC_3;
                            case "risc_3_asm" -> CpuModel.RISC_3;
                            default -> lang == SourceLanguage.CISC_ASM ? CpuModel.CISC_2 : CpuModel.RISC_2;
                        };
                        var build = PlcToolchain.compile(cpu.hardware, lang, code);
                        assertTrue(build.image().length > 0);
                    }));
                }
            }
        }
        assertFalse(tests.isEmpty());
        return tests;
    }
}
