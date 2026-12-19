package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ParsedProgramTest {
    private static String sample(String file) throws IOException {
        try (var input = ParsedProgramTest.class.getResourceAsStream("/plc/m6/" + file)) {
            assertNotNull(input, file);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    @Test
    void compilesRealProgramsWithoutLoadingTheGame() throws IOException {
        var benchmarks = sample("benchmarks/index.txt").lines().toList();
        assertEquals(12, benchmarks.size());
        for (String name : benchmarks) {
            var program = ParsedProgram.compile(sample("benchmarks/" + name + ".mipl"));
            assertTrue(program.diagnostics().isEmpty(), () -> name + program.diagnostics());
            assertTrue(program.written().contains("out"), name);
            assertFalse(program.networks().isEmpty(), name);
        }
        var drain = ParsedProgram.compile(sample("examples/tutorials/mining_rig_drain.mipl"));
        assertEquals(List.of(), drain.diagnostics());
        assertEquals(10, drain.scanTicks());
        assertEquals(2, drain.networks().size());
        var branch = assertInstanceOf(ParsedProgram.If.class, drain.networks().getFirst().stmt());
        var action = assertInstanceOf(ParsedProgram.Assign.class, branch.bodies().getFirst().getFirst());
        assertEquals("drain.RUN", action.target().key());
        assertEquals(new ParsedProgram.Num(1), action.value());
        var task = ParsedProgram.compile(sample("boundary/task.mipl"));
        assertEquals("3b794d697bb60e1f", task.programHash());
        assertInstanceOf(ParsedProgram.Yield.class, task.tasks().getFirst().body().get(1));
    }

    @Test
    void headersClipboardAndBindingsKeepTheirOrder() throws IOException {
        String text = sample("boundary/binding.mipl");
        String exported = ProgramText.exportWithBindings(text, "plc",
                Map.of("炉", "西炉", "泵", "南泵"), Map.of("SP", 700.0));
        assertEquals(exported, ProgramText.decodeClipboard(ProgramText.encodeShareCode(exported)));
        var pkg = ProgramText.parse(exported);
        assertEquals(List.of("炉", "泵"), pkg.binds().stream().map(ProgramText.BindSpec::alias).toList());
        assertEquals(Map.of("SP", 700.0), pkg.resolveParams(Map.of("未知", 0.0)));
        assertEquals(Map.of("SP", 0.0), pkg.resolveParams(Map.of("SP", 0.0)));
        var matches = ProgramText.autoMatch(pkg.binds(), List.of(
                new ProgramText.DeviceInfo("南泵", "pump"), new ProgramText.DeviceInfo("西炉", "mi:furnace")));
        assertEquals(List.of("炉", "泵"), List.copyOf(matches.keySet()));
        assertEquals(Map.of("炉", "西炉", "泵", "南泵"), matches);
        assertEquals(0, ProgramText.parse("无头 := 1;").formatVersion());
    }

    @Test
    void declarationAndArgumentOrderAreStableAndFrozen() {
        var program = ParsedProgram.compile("""
                FUNCTION z : REAL
                  z := 1;
                END_FUNCTION
                FUNCTION a : REAL
                  a := z();
                END_FUNCTION
                p := PID(SP := 20, PV := 10, KP := 1)
                STEP 预热 INITIAL : x := 1
                """);
        assertEquals(List.of(), program.diagnostics());
        assertEquals(List.of("Z", "A"), List.copyOf(program.functions().keySet()));
        var fb = assertInstanceOf(ParsedProgram.FbCall.class, program.networks().getFirst().stmt());
        assertEquals(List.of("SP", "PV", "KP"), List.copyOf(fb.args().keySet()));
        assertThrows(UnsupportedOperationException.class, fb.args()::clear);
        assertThrows(UnsupportedOperationException.class, program.steps().getFirst().actions()::clear);
    }

    @Test
    void libraryFailuresIdentifySourceAndDoNotLeakParserState() throws IOException {
        String main = sample("boundary/library.mipl");
        assertEquals(List.of("温控库"), ParsedProgram.compile(main).unresolvedUses());
        String lib = sample("libraries/温控库.mipl");
        var program = ParsedProgram.compile(main, name -> new ParsedProgram.LibrarySource(lib, true));
        assertEquals(List.of(), program.diagnostics());
        assertTrue(program.functions().get("限幅").externalRom());
        assertTrue(program.usesExternalRom());

        var bad = ParsedProgram.compile("#@use 旧库\nSCAN 1\nx := 17;", name ->
                new ParsedProgram.LibrarySource("FUNCTION f : REAL\n IF 1 THEN\n  x := 23xx;", false));
        assertEquals(3, bad.diagnostics().size());
        assertEquals(new PlcDiagnostic("旧库", 3, 8, 12, "mi.error.unknown_unit", List.of("23xx")),
                bad.diagnostics().getFirst());
        assertTrue(bad.diagnostics().stream().allMatch(d -> d.source().equals("旧库")));
        assertEquals(1, bad.scanTicks());
        assertEquals(1, bad.networks().size());
        assertEquals(3, bad.networks().getFirst().line());
    }

    @Test
    void rangesReferToOriginalUtf16ColumnsEvenAfterNestedComments() {
        String line = "  (* 注 (* 文 *) *)  值 := 未定义(1);";
        var bad = ParsedProgram.compile("(* 标题 *)\r\n" + line + "\r\n   SCAN 21\r\n   EXIT");
        int start = line.indexOf("未定义") + 1;
        assertEquals(List.of(
                new PlcDiagnostic("", 2, start, start + 3, "mi.error.unknown_function", List.of("未定义")),
                new PlcDiagnostic("", 3, 9, 11, "mi.error.scan_range", List.of()),
                new PlcDiagnostic("", 4, 4, 8, "mi.error.st_exit", List.of())), bad.diagnostics());
        var transition = ParsedProgram.compile("STEP 进料 INITIAL : x := 1\nTRANS 进料 -> 未知 : 1");
        assertEquals(new PlcDiagnostic("", 2, 13, 15, "mi.error.no_to_step", List.of("未知")),
                transition.diagnostics().getFirst());
        var incomplete = ParsedProgram.compile("  x :=");
        var end = incomplete.diagnostics().getFirst();
        assertEquals(7, end.column());
        assertEquals(end.column(), end.endColumn());
    }

    @Test
    void explicitAndImplicitArraysAndLegacyCommentsCompileIdentically() throws IOException {
        var a = ParsedProgram.compile(sample("boundary/arrays.mipl"));
        assertTrue(a.diagnostics().isEmpty());
        assertEquals(new ParsedProgram.ArrayDecl(0, 63), a.arrays().get("临时"));
        assertEquals(new ParsedProgram.ArrayDecl(3, 5), a.arrays().get("数据"));
        String original = "a := 1;\r\nb := 2;";
        var commented = ParsedProgram.compile("a (*注(*内*)释*):= 1;\r\nb := 2;");
        assertEquals(ParsedProgram.compile(original).programHash(), commented.programHash());
        assertEquals(ParsedProgram.compile(original).networks(), commented.networks());
        assertEquals("msg := '(*text*)';", new SourceUnit("", "msg := '(*text*)';", false).stripped);
    }
}
