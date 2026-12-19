package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.frontend.SourceLanguage.*;
import static io.github.muxue1230.mi.plc.profile.CpuModel.CISC_2;
import static io.github.muxue1230.mi.plc.profile.CpuModel.CISC_3;
import static org.junit.jupiter.api.Assertions.*;

class SourcePackageTest {
    @Test
    void sourceFreeImagesCarryOnlyPortableBindingRequirementsForBothIsas() {
        String header = "#!MI-PLC 2\n#@target plc\n#@license MIT\n#@bind 主 : pump = private_label\n";
        String asm = ".global main\nmain:\n    HLT";
        var risc = PlcToolchain.compile(CpuModel.RISC_2.hardware, RISC_ASM, header + asm);
        var cisc = PlcToolchain.compile(CISC_2.hardware, CISC_ASM, header + asm);
        byte[] both = Mirm.write(PlcToolchain.pack(risc, cisc).firmware());
        for (var model : List.of(CpuModel.RISC_2, CISC_2)) {
            var st = PlcToolchain.compile(model.hardware, ST, header + "v := 1;");
            for (var image : List.of(st.image(), model == CISC_2 ? cisc.image() : risc.image(), both)) {
                var contract = PlcToolchainTest.boot(model, image).layout().contract();
                assertEquals("plc", contract.target());
                assertEquals(Map.of("主", "pump"), contract.bindings());
                assertEquals("MIT", contract.license());
                assertFalse(new String(image, java.nio.charset.StandardCharsets.UTF_8).contains("private_label"));
            }
        }
        assertThrows(BuildException.class, () -> PlcToolchain.compile(CISC_2.hardware, ST, header + "#@bind 主 : valve\nv := 1;"));
    }

    @Test
    void basicRulesHandleMissingInputsWithoutTakingElseOrBlockingOtherRules() {
        String rules = "IF valve.open > 10 THEN STOP motor ELSE START motor\n如果 redstone > 0 则 信号 15 否则 信号 3";
        for (var model : CpuModel.values()) {
            var build = PlcToolchain.compile(model.hardware, BASIC, rules);
            var profiles = CpuProfiles.defaults();
            var plc = new PlcMachine(PlcToolchainTest.boot(model, build.image()), profiles, false);
            var missing = plc.scan(10, Map.of("redstone", 1d), profiles);
            assertTrue(missing.success(), () -> String.valueOf(missing.fault()));
            assertEquals(Map.of(".SIGNAL", 15d), missing.outputs());
            assertTrue(missing.missing().contains("valve.OPEN"));
            var connected = plc.scan(20, Map.of("redstone", 0d, "valve.OPEN", 0d), profiles);
            assertEquals(Map.of(".SIGNAL", 3d, "motor.RUN", 1d), connected.outputs());
        }
    }

    @Test
    void switchingLanguagesDoesNotDeleteAnAuthoredEntryPoint() {
        var body = ".global main\nmain:\n    HLT";
        var source = ProgramText.selectLanguage("", RISC_ASM);
        assertTrue(source.endsWith(body));
        assertTrue(ProgramText.selectLanguage(source, ST).endsWith(body));
        assertEquals(CISC_ASM, ProgramText.parse(ProgramText.selectLanguage(source, CISC_ASM)).sourceLanguage());
        var basic = ProgramText.exportWithBindings("IF a THEN START b", "basic", Map.of(), Map.of());
        assertEquals(BASIC, ProgramText.parse(basic).sourceLanguage());
    }

    @Test
    void legacyHeadersPlainTextAndClipboardRemainReadable() {
        String src = "#!MI-PLC 1\n#@target central\n#@param P := 2\n#@bind 主 : pump\n# comment\nx := P;\n";
        String v1 = "MIPLC1:" + ProgramText.encodeShareCode(src).substring("MIPLC2:".length());
        assertEquals(src, ProgramText.decodeClipboard(v1));
        String exported = ProgramText.exportWithBindings(src, "plc", Map.of("主", "东"), Map.of("P", 3d));
        assertTrue(exported.startsWith("#!MI-PLC 2\n#@language mixed\n#@isa auto\n"));
        assertFalse(exported.contains("#!MI-PLC 1"));
        var pkg = ProgramText.parse(exported);
        assertEquals("central", pkg.target());
        assertEquals("东", pkg.binds().getFirst().hintLabel());
        assertEquals(3, pkg.params().getFirst().defaultValue());
        assertEquals(exported, ProgramText.exportWithBindings(exported, "plc", Map.of(), Map.of()));
        for (var language : values()) {
            String changed = ProgramText.withLanguage(exported, language);
            assertEquals(changed, ProgramText.withLanguage(changed, language));
            String code = ProgramText.encodeShareCode(changed);
            assertTrue(code.startsWith("MIPLC2:"));
            var parsed = ProgramText.parse(ProgramText.decodeShareCode(code));
            assertEquals(language, parsed.sourceLanguage());
            assertEquals(language.isaId(), parsed.isa());
            assertTrue(changed.endsWith("# comment\nx := P;\n"));
        }
        assertEquals(MIXED, ProgramText.parse("x := 1;").sourceLanguage());
        assertThrows(IllegalArgumentException.class, () -> ProgramText.decodeClipboard("x".repeat(32001)));
        assertThrows(IllegalArgumentException.class, () -> ProgramText.withLanguage("x".repeat(32000), RISC_ASM));
    }

    @Test
    void handWrittenFirmwareReadsAndDrivesRealBoundSlots() {
        for (CpuModel model : CpuModel.values()) {
            var language = model == CISC_2 || model == CISC_3 ? CISC_ASM : RISC_ASM;
            String reg = model == CISC_2 ? "AX" : "EAX";
            String body = language == RISC_ASM
                    ? "MOV R1, #57344\nLDR R0, [R1]\nSTR R0, [R1, #2048]"
                    : "MOV " + reg + ", [57344]\nMOV [59392], " + reg;
            var source = ProgramText.withLanguage("""
                    #@input 0 sensor.auto BOOL
                    #@output 0 pump.run BOOL
                    # switch
                    .global main
                    main:
                    """ + body + "\nHLT", language);
            var build = PlcToolchain.compile(model.hardware, source);
            assertArrayEquals(build.image(), PlcToolchain.compile(model.hardware, MIXED, source).image());
            assertEquals(2, Mirm.read(build.image()).sections().size());
            var profiles = CpuProfiles.defaults();
            var plc = new PlcMachine(PlcToolchainTest.boot(model, build.image()), profiles, false);
            for (double value : List.of(1d, 0d)) {
                var scan = plc.scan(4, Map.of("sensor.AUTO", value), profiles);
                assertEquals(Map.of("pump.RUN", value), scan.outputs());
                assertEquals(List.of("sensor.AUTO"), scan.reads());
            }
            for (String invalid : List.of("pump.auto", "pump.run REAL", "0 bogus")) {
                assertThrows(BuildException.class, () -> PlcToolchain.compile(model.hardware, source.replace("pump.run", invalid)));
            }
            assertThrows(BuildException.class, () -> PlcToolchain.compile(model.hardware, ST, source));
            assertThrows(BuildException.class, () -> PlcToolchain.compile(model.hardware,
                    source.replace("#@isa " + language.isaId(), "#@isa " + (language == RISC_ASM ? "cisc" : "risc"))));
        }
    }
}
