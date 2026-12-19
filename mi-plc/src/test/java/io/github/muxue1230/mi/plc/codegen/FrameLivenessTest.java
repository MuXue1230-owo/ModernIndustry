package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.codegen.PlcToolchainTest.boot;
import static io.github.muxue1230.mi.plc.frontend.SourceLanguage.ST;
import static io.github.muxue1230.mi.plc.ir.MiIr.Op.*;
import static io.github.muxue1230.mi.plc.ir.MiIr.Space.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class FrameLivenessTest {
    private static final Slot TEMP = new Slot(FRAME, 0, BOOL, 4);
    private static final Slot RESULT = new Slot(RAM, 32768, BOOL, 4);
    private static final Compute SET = new Compute(NE, TEMP, new Literal(Scalar.integer(INT, 1)),
            new Literal(Scalar.integer(INT, 0)));
    private static final Compute SAVE = new Compute(MOVE, RESULT, TEMP, null);

    private static BitSet candidates(Slot result, Instruction... code) {
        return FrameLiveness.lastConsumers(new Routine("case", Kind.FUNCTION, List.of(), result, 16,
                Arrays.stream(code).map(i -> new Line(Span.UNKNOWN, i)).toList(), false));
    }

    @Test void bothPathsReturnAndLoopCarriedUsesKeepTheFrameWordAlive() {
        var branch = new Branch(TEMP, true, 7);
        var end = new Label(7);
        assertTrue(candidates(null, SET, SAVE).get(1));
        assertTrue(candidates(null, SET, branch, end).get(1));
        assertFalse(candidates(null, SET, branch, SAVE, end).get(1));
        assertFalse(candidates(null, SET, branch, SET, end, SAVE).get(1));
        assertFalse(candidates(TEMP, SET, branch, end).get(1));
        assertFalse(candidates(null, end, SAVE, SET, branch).get(3));
        assertFalse(candidates(null, SET, SAVE, new Address(new Slot(FRAME, 4, INT, 4), TEMP)).get(1));
        var byteWrite = new Compute(MOVE, new Slot(FRAME, 0, BOOL, 1), SET.a(), null);
        assertFalse(candidates(null, SET, SAVE, byteWrite, SAVE).get(1));
    }

    @Test void nativeSignedAndFloatBranchesMatchStoredPredicatesOnEveryCpu() {
        var profiles = CpuProfiles.defaults();
        var cases = List.of(new int[]{-65536, -1}, new int[]{-1, 0}, new int[]{42, 42}, new int[]{0, -42},
                new int[]{65536, 65535}, new int[]{Integer.MIN_VALUE, Integer.MAX_VALUE});
        for (var model : CpuModel.values()) {
            for (String type : List.of("INT","REAL")) {
                for (String op : List.of("<",">","<=",">=","=","<>")) {
                    String source = "VAR x, y : " + type + "; saved : BOOL; taken : INT; END_VAR\n"
                            + "saved := x " + op + " y;\nIF x " + op + " y THEN taken := 1; ELSE taken := 0; END_IF";
                    var image = PlcToolchain.compile(model.hardware, ST, source);
                    var cpu = new PlcMachine(boot(model, image.image()), profiles, false);
                    for (int[] pair : cases) {
                        assertTrue(cpu.preset("x", pair[0]));
                        assertTrue(cpu.preset("y", pair[1]));
                        var scan = cpu.scan((cpu.bios().cpu().scan() + 1) * 4, Map.of(), profiles, 100_000, List.of());
                        assertTrue(scan.success(), scan::toString);
                        int cmp = type.equals("REAL") ? Float.compare(pair[0], pair[1]) : Integer.compare(pair[0], pair[1]);
                        boolean truth = switch (op) {
                            case "<" -> cmp < 0; case ">" -> cmp > 0; case "<=" -> cmp <= 0;
                            case ">=" -> cmp >= 0; case "=" -> cmp == 0; default -> cmp != 0;
                        };
                        assertEquals(truth ? 1 : 0, cpu.inspect("taken"), model + " " + type + op + Arrays.toString(pair));
                        assertEquals(cpu.inspect("saved"), cpu.inspect("taken"));
                    }
                }
            }
        }
    }

    @Test void oneScanTiesAndUnfinishedRunsCannotWinTheSpeedGate() {
        assertFalse(IsaBenchmark.wins(1, 1));
        assertFalse(IsaBenchmark.wins(0, 1));
        assertTrue(IsaBenchmark.wins(4, 5));
        assertFalse(IsaBenchmark.wins(5, 6));
    }
}
