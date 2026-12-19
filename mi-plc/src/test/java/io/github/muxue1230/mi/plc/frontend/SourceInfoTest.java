package io.github.muxue1230.mi.plc.frontend;

import io.github.muxue1230.mi.plc.frontend.ParsedProgram.*;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Declaration;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Role;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SourceInfoTest {
    @Test
    void keepTypesScopesAndRetainedWholeInstancesWithoutChangingLegacyCells() {
        var p = ParsedProgram.compile("""
                FUNCTION 计价 : INT
                  VAR_INPUT 票号 : ID; END_VAR
                  VAR 临时 : INT := -2; END_VAR
                  计价 := 临时;
                END_FUNCTION
                FUNCTION_BLOCK 记录器
                  VAR_INPUT 开 : BOOL; END_VAR
                  VAR_OUTPUT 计 : COUNTER; END_VAR
                  VAR 采样 : REAL; END_VAR
                END_FUNCTION_BLOCK
                VAR RETAIN
                  甲, 乙 : ARRAY[-2..4] OF INT;
                  记录 : 记录器;
                END_VAR
                VAR_RETAIN 序号 : ORDER_HANDLE := 16777217; END_VAR
                VAR 普通 : BOOL := TRUE; END_VAR
                VAR 老值 := 3.5, RETAIN := 2
                """);
        assertEquals(List.of(), p.diagnostics());
        var d = p.sourceInfo().declarations();
        assertEquals(List.of(Role.RESULT, Role.INPUT, Role.LOCAL, Role.INPUT, Role.OUTPUT, Role.LOCAL),
                d.subList(0, 6).stream().map(Declaration::role).toList());
        assertEquals(List.of("INT", "ID", "INT", "BOOL", "COUNTER", "REAL", "INT", "INT", "记录器",
                "ORDER_HANDLE", "BOOL", "REAL", "REAL"), d.stream().map(Declaration::type).toList());
        assertEquals("计价", d.get(1).owner());
        assertEquals("记录器", d.get(3).owner());
        assertEquals("", d.get(6).owner());
        assertEquals(-2, d.get(2).initial());
        assertEquals(16_777_217, d.get(9).initial());
        assertEquals(List.of("甲", "乙", "记录", "序号"),
                d.stream().filter(Declaration::retain).map(Declaration::name).toList());
        assertEquals(new ArrayDecl(-2, 4), d.get(6).bounds());
        assertEquals(p.arrays().get("乙"), d.get(7).bounds());
        assertEquals("记录器", p.fbInstances().get("记录"));
        assertEquals(3.5, p.initialValues().get("老值"));
        assertEquals(1.0, p.initialValues().get("普通"));
        assertThrows(UnsupportedOperationException.class, d::clear);
    }

    @Test
    void distinguishEqualNodesAndMapColumnsBackThroughNestedComments() {
        String line = "  (* 外 (*角*) *)机.auto := 7; 机.auto := 7;";
        var p = ParsedProgram.compile("IF 1 THEN\r\n" + line + "\r\nEND_IF;");
        assertEquals(List.of(), p.diagnostics());
        var condition = (If) p.networks().getFirst().stmt();
        var arm = condition.bodies().getFirst();
        var left = (Assign) arm.getFirst();
        var right = (Assign) arm.getLast();
        var info = p.sourceInfo();
        assertEquals(new Span("", 1, 1, 3), info.at(condition));
        assertEquals(left, right);
        assertEquals(line.indexOf("机") + 1, info.at(left.target()).column());
        assertEquals(line.lastIndexOf("机") + 1, info.at(right.target()).column());
        assertEquals(line.lastIndexOf(" :=") + 1, info.at(right.target()).endColumn());
        assertEquals(line.lastIndexOf('7') + 1, info.at(right.value()).column());
        assertEquals(2, info.at(right).line());
    }

    @Test
    void originsSurviveAdapterAndPointToLibraryTaskSfcAndLadder() {
        String library = "FUNCTION 加一 : INT\nVAR_INPUT 值 : INT; END_VAR\n加一 := 值+1;\nEND_FUNCTION";
        var p = new ParsedProgram(ParsedProgram.compile("""
                #@use 数学
                [开] -> (灯.run)
                STEP 开始 INITIAL : x := 加一(2)
                TRANS 开始 -> 开始 : x
                TASK 检查 : BACKGROUND CONTINUOUS
                  YIELD;
                END_TASK
                """, name -> new LibrarySource(library, true)));
        assertEquals(List.of(), p.diagnostics());
        var info = p.sourceInfo();
        var body = (Assign) p.functions().get("加一").body().getFirst();
        assertEquals(new Span("数学", 3, 7, 10), info.at(body.value()));
        assertEquals("数学", info.declarations().getFirst().span().source());
        var rung = (Rung) p.networks().getFirst().stmt();
        assertEquals(2, info.at(rung.outputs().getFirst()).line());
        assertEquals(3, info.at(p.steps().getFirst()).line());
        assertEquals(4, info.at(p.transitions().getFirst()).line());
        assertEquals(5, info.at(p.tasks().getFirst()).line());
        assertEquals(6, info.at(p.tasks().getFirst().body().getFirst()).line());
    }
}
