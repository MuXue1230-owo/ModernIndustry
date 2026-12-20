package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.Linker;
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

    @Test void onlyTheLastUnaliasedOperandCanStayInTheAccumulator() {
        var use = new Compute(XOR, RESULT, TEMP, SET.b());
        assertTrue(candidates(null, SET, use).get(1));
        assertTrue(candidates(null, SET, new Compute(XOR, RESULT, SET.b(), TEMP)).get(1));
        assertFalse(candidates(null, SET, use, SAVE).get(1));
        assertFalse(candidates(TEMP, SET, use).get(1));
        assertFalse(candidates(null, SET, new Compute(XOR, RESULT, TEMP, TEMP)).get(1));
        assertFalse(candidates(null, SET, new Compute(AND, RESULT, TEMP, new Slot(FRAME, 1, BOOL, 1))).get(1));
        assertTrue(candidates(null, SET, new Boundary(Reason.YIELD), use).isEmpty());
        assertTrue(candidates(null, SET, new Label(3), use).isEmpty());
    }

    private static int loopWord(Instruction... code) {
        BitSet loop = new BitSet();
        loop.set(2, code.length);
        return FrameLiveness.loopWord(new Routine("scan", Kind.SCAN, List.of(), null, 16,
                Arrays.stream(code).map(i -> new Line(Span.UNKNOWN, i)).toList(), false), loop);
    }

    @Test void onlyUnaliasedLoopWordsWithADominatingInitializationCanUseASpareBankRegister() {
        var index = new Slot(FRAME, 0, INT, 4);
        var exposed = new Slot(RAM, 32768, INT, 4);
        var init = new Compute(MOVE, index, SET.a(), null);
        var use = new Compute(MOVE, exposed, index, null);
        var update = new Compute(ADD, index, index, SET.a());
        var head = new Label(1);
        var back = new Jump(1);
        assertEquals(0, loopWord(init, head, use, update, back));
        assertEquals(-1, loopWord(head, init, use, update, back));
        assertEquals(-1, loopWord(use, init, head, use, update, back));
        assertEquals(-1, loopWord(init, head, use, update, back, new Address(exposed, index)));
        assertEquals(-1, loopWord(init, head, use, update, back,
                new Compute(MOVE, exposed, new Slot(FRAME, 2, INT, 2), null)));
    }

    @Test void aForcedPublicLoopIndexStillAffectsBothTheBodyAndTheBackEdge() {
        var profiles = CpuProfiles.defaults();
        var image = PlcToolchain.compile(CpuModel.RISC_3.hardware, ST, """
                SCAN 1
                sum := 0;
                FOR i := 1 TO 512 DO sum := sum + i; END_FOR;
                frames := frames + 1;
                """);
        var cpu = new PlcMachine(boot(CpuModel.RISC_3, image.image()), profiles, false);
        assertTrue(cpu.scan(1, Map.of(), profiles).success());
        assertEquals(131328, cpu.inspect("sum"));
        cpu.forces(Map.of("i", 514d));
        assertTrue(cpu.scan(2, Map.of(), profiles).success());
        assertEquals(514, cpu.inspect("sum"));
        cpu.forces(Map.of());
        assertTrue(cpu.scan(3, Map.of(), profiles).success());
        assertEquals(131328, cpu.inspect("sum"));
        assertEquals(3, cpu.inspect("frames"));
    }

    private static BitSet carry(Instruction... rest) {
        Slot temp = new Slot(FRAME, 0, INT, 4), flag = new Slot(FRAME, 4, BOOL, 4);
        Slot published = new Slot(RAM, 32768, INDEX, 4);
        var code = new java.util.ArrayList<Instruction>(List.of(
                new Compute(MOVE, temp, SET.a(), null), new Label(1),
                new Compute(GT, flag, temp, SET.a()), new Branch(flag, true, 2),
                new Compute(MOVE, published, new Slot(FRAME, 0, INDEX, 4), null),
                new Compute(ADD, temp, new Slot(RAM, 32768, INT, 4), SET.a()),
                new Boundary(Reason.LOOP), new Jump(1), new Label(2)));
        code.addAll(List.of(rest));
        var carried = new BitSet();
        FrameLiveness.lastConsumers(new Routine("scan", Kind.SCAN, List.of(), null, 16,
                code.stream().map(i -> new Line(Span.UNKNOWN, i)).toList(), false), carried);
        return carried;
    }

    @Test void anotherIncomingJumpOrAnEscapingCounterRequiresARealFrameSlot() {
        assertArrayEquals(new int[]{0, 2, 5}, carry().stream().toArray());
        assertTrue(carry(new Jump(1)).isEmpty());
        assertTrue(carry(new Branch(RESULT, true, 1)).isEmpty());
        assertTrue(carry(new Compute(MOVE, new Slot(RAM, 32768, INT, 4), new Slot(FRAME, 2, INT, 2), null)).isEmpty());
        assertTrue(carry(new Address(new Slot(RAM, 32772, INT, 4), TEMP)).isEmpty());
    }

    @Test void chainsAndRightHandOperandsRetainOperandOrderOnEveryTarget() {
        var profiles = CpuProfiles.defaults();
        String source = """
                VAR x, y, left, rhs : INT; a, b, total, difference : REAL; ok : BOOL; END_VAR
                left := ((x + y) - y) + x;
                rhs := x - (x + y);
                total := a + (b + a);
                difference := a - (b + a);
                IF ((x + y) - x) = y THEN ok := TRUE; ELSE ok := FALSE; END_IF
                """;
        for (var model : CpuModel.values()) {
            var image = PlcToolchain.compile(model.hardware, ST, source);
            var cpu = new PlcMachine(boot(model, image.image()), profiles, false);
            assertTrue(cpu.preset("x", 100003));
            assertTrue(cpu.preset("a", 1.5));
            for (int y : new int[]{-70000, 0, 3, 65000}) {
                assertTrue(cpu.preset("y", y));
                assertTrue(cpu.preset("b", y + .25));
                var result = cpu.scan((cpu.bios().cpu().scan() + 1) * 4, Map.of(), profiles, 500_000, List.of());
                assertTrue(result.success(), result::toString);
                assertEquals(200006, cpu.inspect("left"), model.id);
                assertEquals(-y, cpu.inspect("rhs"), model.id);
                assertEquals(3.25 + y, cpu.inspect("total"), model.id);
                assertEquals(-y - .25, cpu.inspect("difference"), model.id);
                assertEquals(1, cpu.inspect("ok"), model.id);
            }
        }
    }

    private static boolean byteSpill(Instruction... code) {
        return FrameLiveness.bytePredicates(new Routine("case", Kind.SCAN, List.of(), null, 16,
                Arrays.stream(code).map(i -> new Line(Span.UNKNOWN, i)).toList(), false)).get(0);
    }

    @Test void aPrivateByteSpillEndsAtTheNextCompleteOverwriteOnEveryPath() {
        var intAlias = new Slot(FRAME, 0, INT, 4);
        var wordRead = new Compute(MOVE, new Slot(RAM, 32768, INT, 4), intAlias, null);
        var wordWrite = new Compute(MOVE, intAlias, SET.a(), null);
        assertTrue(byteSpill(SET, SAVE, wordWrite, wordRead));
        assertFalse(byteSpill(SET, SAVE, wordRead));
        assertFalse(byteSpill(SET, new Branch(TEMP, true, 2), wordWrite, new Label(2), wordRead));
        assertFalse(byteSpill(new Label(2), wordRead, SET, new Branch(TEMP, true, 2)));
        assertFalse(byteSpill(SET, new Compute(EQ, RESULT, RESULT, TEMP)));
        assertFalse(byteSpill(SET, SAVE, new Address(new Slot(FRAME, 4, INT, 4), TEMP)));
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

    @Test void onlyAnInRangeLocalBranchUsesTheShortEncoding() {
        for (var cpu : List.of(CpuModel.CISC_2, CpuModel.CISC_3)) {
            for (var jump : List.of("JMP", "JGE", "JE")) {
                for (int distance : new int[]{-129, -128, 127, 128}) {
                    String program = ".global main\nmain:\n" + (distance < 0
                            ? "HLT\n".repeat(-distance - 2) + jump + " main\n"
                            : jump + " end\n" + "HLT\n".repeat(distance) + "end:\nHLT\n");
                    var original = Assembler.assemble(cpu.hardware, "case", program);
                    var compact = CiscBranches.shorten(program, original);
                    assertEquals(distance >= -128 && distance < 128, compact.contains(jump + ".S "));
                    var linked = Assembler.assemble(cpu.hardware, "case", compact);
                    assertEquals(original.lines().size(), linked.lines().size());
                    Linker.link(List.of(linked));
                }
            }
            for (String jump : List.of("JR", "JNR", "JMP.L", "JGE.L", "CALL")) {
                String source = ".global main\nmain:\n" + jump + " main\n";
                assertEquals(source, CiscBranches.shorten(source, Assembler.assemble(cpu.hardware, "case", source)));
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
