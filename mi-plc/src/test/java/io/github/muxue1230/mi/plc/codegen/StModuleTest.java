package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram.LibrarySource;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.IrCompiler;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StModuleTest {
    private static final String LIMIT = """
            FUNCTION Clip : INT
                VAR_INPUT x : INT; hi : INT := 9; END_VAR
                IF x > hi THEN RETURN hi; END_IF
                Clip := x;
                RETURN;
                Clip := -1;
            END_FUNCTION
            """;
    private static final String CALL = """
            #@use scale
            #@use fallback
            VAR a, b, d : INT; block : Hold; END_VAR
            a := doubled(20);
            b := clip(12, hi := 11);
            block(x := b);
            block(x := 0);
            d := block.last;
            """;

    @TestFactory
    List<DynamicTest> diamondIncludesCompileOnceAndExecuteOnEachCpu() {
        var cases = new ArrayList<DynamicTest>();
        for (var model : CpuModel.values()) cases.add(DynamicTest.dynamicTest(model.id, () -> {
            var reads = new ArrayList<String>();
            var libs = Map.of("clamp", new LibrarySource(LIMIT, false),
                    "scale", new LibrarySource("""
                            #@use clamp
                            FUNCTION doubled : INT
                                VAR_INPUT n : INT; END_VAR
                                RETURN 2 * Clip(n);
                            END_FUNCTION
                            """, false),
                    "fallback", new LibrarySource("""
                            #@use clamp
                            FUNCTION_BLOCK Hold
                                VAR_INPUT x : INT; END_VAR
                                VAR_OUTPUT last : INT; END_VAR
                                IF x = 0 THEN RETURN; END_IF
                                last := Clip(x, 20);
                            END_FUNCTION_BLOCK
                            """, false));
            var program = PlcToolchain.compile(model.hardware, SourceLanguage.ST, CALL,
                    IoCatalog.offline(), Map.of(), name -> { reads.add(name); return libs.get(name); });
            assertEquals(List.of("scale", "clamp", "fallback"), reads);
            var profiles = CpuProfiles.defaults();
            var plc = new PlcMachine(PlcToolchainTest.boot(model, program.image()), profiles, false);
            var scan = plc.scan(plc.layout().scanTicks(), Map.of(), profiles);
            assertNull(scan.fault(), scan::toString);
            assertEquals(18, plc.inspect("a"));
            assertEquals(11, plc.inspect("b"));
            assertEquals(11, plc.inspect("d"));
        }));
        return cases;
    }

    @Test
    void explicitConversionsRoundBeforeNarrowing() {
        var model = CpuModel.RISC_2;
        var program = PlcToolchain.compile(model.hardware, SourceLanguage.ST, """
                VAR scaled, n : INT; END_VAR
                n := 18;
                scaled := REAL_TO_INT(INT_TO_REAL(n) / 5);
                """);
        assertTrue(program.ir().warnings().isEmpty());
        var profiles = CpuProfiles.defaults();
        var plc = new PlcMachine(PlcToolchainTest.boot(model, program.image()), profiles, false);
        assertNull(plc.scan(1, Map.of(), profiles).fault());
        assertEquals(4, plc.inspect("scaled"));
    }

    @Test
    void cyclesMissingDependenciesAndDepthAreReportedInTheImportingLibrary() {
        var cycle = ParsedProgram.compile("#@use one", name -> new LibrarySource(name.equals("one")
                ? "#@use two" : "#@name second\n#@use one", false)).diagnostics().getFirst();
        assertEquals("mi.error.st_import_cycle", cycle.code());
        assertEquals("two", cycle.source());
        assertEquals(2, cycle.line());
        var missing = ParsedProgram.compile("#@use app\na := unknown(1)",
                name -> name.equals("app") ? new LibrarySource("#@name test\n#@use base", false) : null);
        var error = assertThrows(IrCompiler.Failure.class,
                () -> IrCompiler.compile(missing, IoCatalog.offline(), Map.of())).diagnostics().getFirst();
        assertEquals("mi.error.ir.missing_library", error.code());
        assertEquals("app", error.source());
        assertEquals(2, error.line());
        var deep = ParsedProgram.compile("#@use a", name -> new LibrarySource("#@use " + name + "a", false));
        assertEquals("mi.error.st_import_limit", deep.diagnostics().getFirst().code());
    }

    @Test
    void duplicateExportsAndAmbiguousArgumentsAreNeverSilentlyReplaced() {
        assertEquals("mi.error.st_duplicate_routine", ParsedProgram.compile("#@use first\n#@use next",
                name -> new LibrarySource(LIMIT + "# " + name, false)).diagnostics().getFirst().code());
        assertEquals("mi.error.st_duplicate_input",
                ParsedProgram.compile(LIMIT + "a := clip(x:=1, X:=2);").diagnostics().getFirst().code());
        assertEquals("mi.error.st_positional_input",
                ParsedProgram.compile(LIMIT + "a := clip(hi:=1, 2);").diagnostics().getFirst().code());
        assertEquals("mi.error.st_return", ParsedProgram.compile("RETURN;").diagnostics().getFirst().code());
        assertEquals("mi.error.st_return_value", ParsedProgram.compile(
                "FUNCTION_BLOCK f\nRETURN 1;\nEND_FUNCTION_BLOCK").diagnostics().getFirst().code());
        assertTrue(ParsedProgram.compile("return := 2;").diagnostics().isEmpty());
    }
}
