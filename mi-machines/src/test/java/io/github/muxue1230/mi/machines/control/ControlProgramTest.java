package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.machines.control.plc.BasicFirmware;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ControlProgramTest {
    private static List<Map.Entry<String, Double>> run(String src, Map<String, Double> sensors) {
        var done = new ArrayList<Map.Entry<String, Double>>();
        var program = BasicFirmware.compile(src);
        var missing = program.scan(10, name -> sensors.getOrDefault(name, Double.NaN),
                (name, value) -> done.add(Map.entry(name, value)));
        assertTrue(missing.isEmpty(), missing::toString);
        assertTrue(program.cycles() > 0 && program.bytes() == program.image().length);
        return done;
    }

    @Test
    void thenAndElse() {
        String src = "IF temp > 300 THEN STOP boiler ELSE START boiler";
        assertEquals(Map.entry("boiler.RUN", 0d), run(src, Map.of("temp", 350.0)).getFirst());
        assertEquals(Map.entry("boiler.RUN", 1d), run(src, Map.of("temp", 250.0)).getFirst());
    }

    @Test
    void chineseKeywordsAndMultipleActions() {
        var a = run("如果 液位<1000 并且 redstone=0 则 阀门 inlet 100；启动 pump", Map.of("液位", 500.0, "redstone", 0.0));
        assertEquals(2, a.size());
        assertEquals(Map.entry("inlet.OPEN", 100d), a.get(0));
        assertEquals(Map.entry("pump.RUN", 1d), a.get(1));
    }

    @Test
    void orChainsLeftToRight() {
        assertEquals(1, run("IF a > 1 OR b > 1 THEN SIGNAL 15", Map.of("a", 0.0, "b", 2.0)).size());
        assertEquals(0, run("IF a > 1 AND b > 1 THEN SIGNAL 15", Map.of("a", 0.0, "b", 2.0)).size());
    }

    @Test
    void reportsErrorsPerLine() {
        var p = ControlProgram.parse("# 注释\nIF x ~ 3 THEN STOP a\nIF x > 3 STOP a\nIF x > 3 THEN VALVE a 150\nIF x > 3 THEN STOP a");
        assertEquals(3, p.errors().size());
        assertEquals(2, p.errors().get(0).line());
        assertEquals(1, p.rules().size());
        assertEquals(3, p.cost());
    }

    @Test
    void missingSensorSkipsRule() {
        var program = BasicFirmware.compile("IF nope > 1 THEN STOP a ELSE START a");
        var missing = program.scan(10, key -> Double.NaN, (key, value) -> { throw new AssertionError(key); });
        assertEquals(List.of("nope"), missing);
    }
}
