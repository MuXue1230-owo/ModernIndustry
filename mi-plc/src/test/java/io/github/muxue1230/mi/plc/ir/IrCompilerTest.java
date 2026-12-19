package io.github.muxue1230.mi.plc.ir;

import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static io.github.muxue1230.mi.plc.ir.IrCompiler.compile;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class IrCompilerTest {
    static String sample(String name) {
        try (var stream = IrCompilerTest.class.getResourceAsStream("/plc/m6/" + name)) {
            assertNotNull(stream, name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new AssertionError(ex);
        }
    }

    static MiIr example(String path) {
        String text = sample(path + ".mipl");
        var p = ParsedProgram.compile(text, lib -> new ParsedProgram.LibrarySource(sample("libraries/" + lib + ".mipl"), true));
        return compile(p, IoCatalog.offline(), ProgramText.parse(text).resolveParams(Map.of()));
    }

    @Test
    void lowerAllLegacyProgramsAndCheckBranchTargets() {
        var files = sample("benchmarks/index.txt").lines().map(s -> "benchmarks/" + s)
                .collect(Collectors.toCollection(java.util.ArrayList::new));
        for (String name : List.of("turbine_governor", "tank_heater", "gas_turbine_load", "furnace_thermostat")) {
            files.add("examples/default_controllers/" + name);
        }
        files.add("examples/tutorials/auto_maintenance");
        files.add("examples/tutorials/mining_rig_drain");
        for (String name : List.of("arrays", "binding", "bounds", "declared_bounds", "eager", "lazy", "library", "numeric",
                "sfc", "task", "timers")) files.add("boundary/" + name);
        assertEquals(29, files.size());
        for (String name : files) {
            var ir = assertDoesNotThrow(() -> example(name), name);
            assertEquals(ir, example(name), name);
            assertEquals(Kind.SCAN, ir.routines().getFirst().kind());
            for (var fn : ir.routines()) {
                Set<Integer> ids = fn.code().stream().map(Line::instruction).filter(Label.class::isInstance)
                        .map(a -> ((Label) a).id()).collect(Collectors.toSet());
                for (Line line : fn.code()) {
                    if (line.instruction() instanceof Branch br) assertTrue(ids.contains(br.target()), name);
                    if (line.instruction() instanceof Jump j) assertTrue(ids.contains(j.target()), name);
                }
            }
        }
    }

    @Test
    void verifyIoAgainstFrozenDescriptionsWithDirectionsAndSourceRanges() {
        var device = IoCatalog.builder()
                .add("炉", "auto", IoCatalog.Point.input(BOOL))
                .add("炉", "heat", IoCatalog.Point.range(-1, 100, 0, true));
        var catalog = device.snapshot();
        device.add("炉", "温度", IoCatalog.Point.input(REAL));
        assertNull(catalog.resolve("炉", "温度"));
        var ir = compile(ParsedProgram.compile("IF 炉.auto THEN 炉.heat := -1; END_IF;"), catalog, Map.of());
        assertEquals(List.of("炉.AUTO", "炉.HEAT"), ir.metadata().io().stream().map(Metadata.Io::name).toList());
        Metadata.Io heat = ir.metadata().io().getLast();
        assertEquals(0, heat.slot());
        assertTrue(heat.output());
        assertTrue(heat.accepts(Float.floatToIntBits(-1)));
        assertFalse(heat.accepts(Float.floatToIntBits(-2)));
        var bad = assertThrows(IrCompiler.Failure.class, () -> compile("x := 1;\n (*测试*) 炉.auto := 0;"));
        var diag = bad.diagnostics().getFirst();
        assertEquals("mi.error.ir.read_only", diag.code());
        assertEquals(2, diag.line());
        assertEquals(9, diag.column());
        rejects("炉.heat := -2", "output_range");
        rejects("pump.unknown := 1", "read_only");
        rejects("VAR x : BAD; END_VAR", "type");
        assertThrows(IrCompiler.Failure.class, () -> compile(ParsedProgram.compile("x := 炉.温度"), catalog, Map.of()));
    }

    @Test
    void integerDomainsAreDistinctAndRetainedByWholeInstance() {
        var ir = compile("""
                VAR RETAIN
                  订单 : ORDER_HANDLE := 16777217;
                  序号 : ID := 16777218;
                  计时 : TON;
                  记录 : ARRAY[2..5] OF INT;
                END_VAR
                VAR 温度 : REAL := 0.1; END_VAR
                计时 := TON(IN := 订单 = 16777217, PT := 0.4s)
                out := 计时.Q;
                """);
        var fields = ir.metadata().fields();
        assertEquals(4, fields.size());
        assertEquals(7 * 4, fields.stream().filter(f -> f.name().equals("计时")).findFirst().orElseThrow().length());
        assertEquals(Space.RETAIN, ir.symbols().get("计时.ET").space());
        assertEquals(Space.RAM, ir.symbols().get("温度").space());
        assertEquals(16_777_217, ir.initial().getFirst().bits());
        assertEquals(ORDER_HANDLE, ir.initial().getFirst().slot().type());
        assertEquals(ID, ir.initial().get(1).slot().type());
        assertFalse(ir.warnings().isEmpty());
        rejects("VAR x : ID; END_VAR\ny := x;", "conversion");
        rejects("VAR x : ID; y : ORDER_HANDLE; END_VAR\nx := y;", "conversion");
        rejects("VAR x : INT := 1.25; END_VAR", "literal");
        rejects("VAR RETAIN a : ARRAY[0..2048] OF INT; END_VAR", "retain_capacity");
        rejects("VAR x : INT; x : INT; END_VAR", "duplicate");
    }

    @Test
    void functionsGetFramesBlocksGetDistinctAddressesCallsHaveBothBoundaries() {
        var ir = compile("""
                FUNCTION 倍增 : INT
                  VAR_INPUT a : INT; END_VAR
                  VAR temp : INT := 1; END_VAR
                  temp := 2 * a;
                  倍增 := temp;
                END_FUNCTION
                FUNCTION_BLOCK 累计
                  VAR_INPUT x : INT; END_VAR
                  VAR_OUTPUT y : INT; END_VAR
                  y := y + 倍增(x);
                END_FUNCTION_BLOCK
                VAR RETAIN A : 累计; END_VAR
                VAR B : 累计; END_VAR
                A(1);
                B(x := 2);
                out := A.y + B.y;
                """);
        assertEquals(List.of("scan", "fn:倍增", "fb:A", "fb:B"), ir.routines().stream().map(Routine::name).toList());
        assertEquals(Space.RETAIN, ir.symbols().get("A.Y").space());
        assertEquals(Space.RAM, ir.symbols().get("B.Y").space());
        assertEquals(8, ir.metadata().fields().getFirst().length());
        assertFalse(ir.symbols().containsKey("temp"));
        assertEquals(Space.FRAME, ir.routines().get(1).arguments().getFirst().space());
        var scan = ir.routines().getFirst().code();
        assertEquals(List.of(Reason.CALL, Reason.RETURN, Reason.CALL, Reason.RETURN), scan.stream()
                .map(Line::instruction).filter(Boundary.class::isInstance).map(op -> ((Boundary) op).reason()).toList());
    }

    @Test
    void commandAndTaskMetadataDoNotContainWorldObjects() {
        var ir = compile("""
                TASK 读单 : BACKGROUND ON go TIMEOUT := 30
                  单 := CALL("mi:order_read", INDEX := 0)
                  YIELD;
                  配 := CALL("mi:recipe_query", ITEM := 单.ITEM, RECIPE := 0)
                END_TASK
                """);
        assertEquals(30, ir.tasks().getFirst().timeout());
        assertEquals(2, ir.commands().size());
        assertEquals(2, ir.metadata().mailboxes().size());
        assertEquals(INDEX, ir.commands().getFirst().inputs().get("INDEX").type());
        assertEquals(ID, ir.commands().getFirst().outputs().get("ITEM").type());
        assertEquals(ID, ir.commands().getLast().inputs().get("ITEM").type());
        assertTrue(ir.routines().getLast().code().stream().anyMatch(i -> i.instruction().equals(new Boundary(Reason.YIELD))));
    }

    @Test
    void basicRulesAreLeftAssociativeAndKeepSourceLines() {
        String text = """
                # 规则表
                如果 A = 1 或者 B = 1 并且 C != 1 则 启动 泵；阀门 阀 自动 否则 停止 泵
                IF 压力 > 3 THEN REPLACE 机组 cutter_pick; SIGNAL 5
                """;
        var ir = IrCompiler.basic(text, 10, IoCatalog.offline());
        assertEquals(10, ir.scanTicks());
        var code = ir.routines().getFirst().code();
        assertEquals(2, code.getFirst().at().line());
        assertEquals(List.of(Op.OR, Op.AND), code.stream().map(Line::instruction).filter(Compute.class::isInstance)
                .map(op -> ((Compute) op).op()).filter(op -> op == Op.OR || op == Op.AND).toList());
        assertEquals(List.of("泵.RUN", "阀.OPEN", "机组.CUTTER_PICK.REPLACE", ".SIGNAL"),
                ir.metadata().io().stream().filter(Metadata.Io::output).map(Metadata.Io::name).toList());
        for (String bad : List.of("IF a = NaN THEN SIGNAL 1", "IF x > 1 AND THEN STOP a",
                "IF level < 100 ELSE START pump THEN STOP pump")) {
            assertThrows(IrCompiler.Failure.class, () -> IrCompiler.basic(bad, 10, IoCatalog.offline()));
        }
    }

    private static void rejects(String text, String code) {
        var error = assertThrows(IrCompiler.Failure.class, () -> compile(text), text);
        assertEquals("mi.error.ir." + code, error.diagnostics().getFirst().code(), text);
    }
}
