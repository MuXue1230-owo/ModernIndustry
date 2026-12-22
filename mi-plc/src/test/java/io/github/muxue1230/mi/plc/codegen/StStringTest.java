package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.ir.IrCompiler;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class StStringTest {
    private static final CpuProfiles PROFILES = CpuProfiles.defaults();

    private static PlcMachine boot(CpuModel model, String source) {
        var build = PlcToolchain.compile(model.hardware, SourceLanguage.ST, source);
        return new PlcMachine(PlcToolchainTest.boot(model, build.image()), PROFILES, false);
    }

    private static void step(PlcMachine plc) {
        var run = plc.scan((plc.bios().cpu().scan() + 1) * plc.layout().scanTicks(), Map.of(), PROFILES);
        assertNull(run.fault(), run::toString);
    }

    @TestFactory
    List<DynamicTest> unicodeConcatenationAndRamImagesOnEachBoard() {
        return Arrays.stream(CpuModel.values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            String code = """
                    VAR s : STRING[6] := '水'; n : INT; END_VAR
                    s := s + '🚂';
                    n := LEN(s);
                    """;
            var plc = boot(model, code);
            step(plc);
            assertEquals("水🚂", plc.inspectText("s"));
            assertEquals(2, plc.inspect("n"));
            var next = boot(model, code);
            next.restore(plc.save());
            step(next);
            assertEquals("水🚂🚂", next.inspectText("s"));
            assertEquals(3, next.inspect("n"));
            assertThrows(IllegalArgumentException.class, () -> next.inspectText("n"));
            assertEquals(Map.of(), next.textPreview(0));
        })).toList();
    }

    @Test
    void recursiveResultsLiveOnSeparateFramesAndInputsDoNotAlias() {
        for (var model : List.of(CISC_3, RISC_3)) {
            var plc = boot(model, """
                    FUNCTION Mark : STRING[8]
                      VAR_INPUT n : INT; prefix : STRING[4] := '机'; END_VAR
                      IF n = 0 THEN RETURN prefix; END_IF
                      prefix := prefix + '组';
                      RETURN Mark(n - 1, prefix) + '!';
                    END_FUNCTION
                    VAR s : STRING(4) := '泵'; a, b : STRING[8]; END_VAR
                    a := Mark(2, prefix := s);
                    b := Mark(n := 1);
                    """);
            step(plc);
            assertEquals("泵组组!!", plc.inspectText("a"));
            assertEquals("机组!", plc.inspectText("b"));
            assertEquals("泵", plc.inspectText("s"));
        }
    }

    @Test
    void substringPositionsComparisonsEscapingAndCharacterAccess() {
        for (var model : List.of(CISC_3, RISC_3)) {
            var plc = boot(model, """
                    VAR
                      q : STRING := 'it''s "ok" #//(* *)'; # literal comment markers
                      s : STRING[6] := 'A水🚂Z';
                      a, b, c : STRING[6];
                      ok, lt, ne, gt, empty : BOOL;
                      found, none, p, missing, zero : INT;
                    END_VAR
                    a := MID(s, 2, 2);
                    b := CONCAT(LEFT(s, 1), a, RIGHT(s, 1));
                    c := IF(FALSE, CHR(-1 + missing), CHR(128642));
                    found := FIND(s, '水🚂');
                    none := FIND(s, 'a');
                    p := CODE_AT(a, 2);
                    missing := CODE_AT(s, 30);
                    zero := FIND(s, '');
                    ok := s = b;
                    lt := LEFT(s, 2) < s;
                    ne := '水' <> '泵';
                    gt := 'B' > 'AA';
                    empty := MID(s, 2, 0) = RIGHT(s, -1);
                    """);
            step(plc);
            assertEquals("it's \"ok\" #//(* *)", plc.inspectText("q"));
            assertEquals("水🚂", plc.inspectText("a"));
            assertEquals("A水🚂Z", plc.inspectText("b"));
            assertEquals("🚂", plc.inspectText("c"));
            for (String key : List.of("ok", "lt", "ne", "gt", "empty", "zero")) assertEquals(1, plc.inspect(key), key);
            assertEquals(2, plc.inspect("found"));
            assertEquals(0, plc.inspect("none"));
            assertEquals(128642, plc.inspect("p"));
            assertEquals(0, plc.inspect("missing"));
        }
    }

    @Test
    void functionBlockSwapsInputsBeforePublishingItsOutput() {
        for (var model : List.of(CISC_3, RISC_3)) {
            var plc = boot(model, """
                    FUNCTION_BLOCK Pair
                      VAR_INPUT a, b : STRING[2]; END_VAR
                      VAR_OUTPUT label : STRING[4]; n : INT; END_VAR
                      label := CONCAT(a, b);
                      n := n + 1;
                    END_FUNCTION_BLOCK
                    VAR unit : Pair; text : STRING[4]; n : INT; END_VAR
                    unit('A','乙');
                    unit(unit.b, unit.a);
                    unit();
                    text := unit.label;
                    n := unit.n;
                    """);
            step(plc);
            assertEquals("乙A", plc.inspectText("text"));
            assertEquals("乙A", plc.inspectText("unit.LABEL"));
            assertEquals(3, plc.inspect("n"));
        }
    }

    @Test
    void invalidTypesCapacityAndCodePointsFailBeforeRunning() {
        Map.of("VAR s : STRING[0]; END_VAR", "st_string_capacity",
                "VAR s : STRING[256]; END_VAR", "st_string_capacity",
                "VAR s : STRING[1] := '🚂A'; END_VAR", "ir.string_overflow",
                "VAR s : STRING[1]; END_VAR\ns := '🚂A';", "ir.string_overflow",
                "VAR s : STRING; END_VAR\ns := CHR(55296);", "ir.string_code",
                "VAR s : STRING; END_VAR\nn := s[0];", "ir.string_index",
                "VAR s : STRING; END_VAR\ns := 7;", "ir.string_required",
                "VAR s : STRING; END_VAR\nn := s;", "ir.string_value")
                .forEach((code, key) -> assertEquals("mi.error." + key,
                        assertThrows(IrCompiler.Failure.class, () -> IrCompiler.compile(code)).diagnostics().getFirst().code()));
    }

    @Test
    void dynamicOverflowAndInvalidCodePointDoNotOverwriteTheNextWord() {
        for (var model : List.of(CISC_3, RISC_3)) {
            for (String rhs : List.of("s + '🚂'", "CHR(n)")) {
                var plc = boot(model, "VAR s : STRING[2] := 'AB'; guard : INT := 37; n : INT := 55296; END_VAR\ns := " + rhs + ";");
                assertNotNull(plc.scan(1, Map.of(), PROFILES).fault(), rhs);
                assertEquals(37, plc.inspect("guard"));
                assertEquals("AB", plc.inspectText("s"));
            }
        }
    }
}
