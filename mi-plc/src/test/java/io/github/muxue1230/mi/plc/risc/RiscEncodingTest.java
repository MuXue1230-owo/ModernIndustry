package io.github.muxue1230.mi.plc.risc;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.isa.EncodingException;
import io.github.muxue1230.mi.plc.link.Relocation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;

import static io.github.muxue1230.mi.plc.Target.Isa.*;
import static io.github.muxue1230.mi.plc.link.Relocation.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class RiscEncodingTest {
    private static final Target CPU = new Target(RISC, 32, true);

    private static byte[] encode(String line) { return RiscAssembler.encode(CPU, line).bytes(); }

    private static RiscWord word(String line) { return RiscWord.decode(encode(line), 0); }

    @Test
    void everyAssignedOpcodeMatchesTheIndependentByteAndFeeTable() throws IOException {
        var seen = EnumSet.noneOf(RiscOp.class);
        try (var vectors = getClass().getResourceAsStream("/isa/risc-v1.txt")) {
            assertNotNull(vectors);
            for (String line : new String(vectors.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] cells = line.split(" ", 4);
                int op = Integer.parseInt(cells[0], 16);
                byte[] input = HexFormat.of().parseHex(cells[1]);
                var decoded = RiscWord.decode(input, 0);
                assertTrue(seen.add(decoded.op()), line);
                assertEquals(op, decoded.op().code(), line);
                assertEquals(cells[3], decoded.assembly(), line);
                assertArrayEquals(input, encode(cells[3]), line);
                for (int mode = 0; mode < 3; mode++) {
                    long expected = Long.parseLong(cells[2].split(",")[mode]);
                    assertEquals(expected, decoded.op().fee().cycles(8 << mode, true, false, 0), line);
                }
                for (int bit = 0; bit < 22; bit++) {
                    int mask = 1 << bit;
                    if ((decoded.op().form.variable & mask) == 0) {
                        assertThrows(EncodingException.class, () -> new RiscWord(decoded.word() ^ mask), line);
                    }
                }
            }
        }
        assertEquals(EnumSet.allOf(RiscOp.class), seen);
        assertEquals(53, seen.size());
        for (int i = 0x34; i <= 0x3e; i++) {
            int reserved = 0xe0000000 | i << 22;
            assertThrows(EncodingException.class, () -> new RiscWord(reserved));
        }
        for (int i = 0; i < 4; i++) {
            var bytes = new byte[i];
            assertThrows(EncodingException.class, () -> RiscWord.decode(bytes, 0));
        }
    }

    @Test
    void branchesAreSignedWordsFromNextPcAndOffsetsAreSignedBytes() {
        assertEquals(0x1000, word("B #-1").branchAddress(0x1000));
        assertEquals(0, word("B #-2097152").branchAddress(0x7ffffc));
        assertEquals(0x800000, word("BL #2097151").branchAddress(0));
        assertEquals(0x1000000L, word("B #0").branchAddress(0xfffffc));
        assertEquals(-4096, word("LDR R3, [SP, #-4096]").immediate());
        assertEquals(4095, word("STR R3, [SP, #4095]").immediate());
        assertEquals(0, word("LDRSB r3,[sp]").immediate());
        assertEquals(RiscCondition.GT, word("BGT #2").condition());
        assertEquals(RiscCondition.LS, word("BLS #2").condition());
        assertEquals(RiscCondition.NE, word("BLNE #-1").condition());
        assertEquals(List.of(new Relocation(0, R_BRANCH22, "中文标签", 0)),
                RiscAssembler.encode(CPU, "BL 中文标签").relocations());
        assertEquals(List.of(new Relocation(0, R_LO16, "数据", 0), new Relocation(4, R_HI16, "数据", 0)),
                RiscAssembler.encode(CPU, "MOV R5, #数据").relocations());
    }

    @Test
    void pseudoExpansionKeepsConditionAndRequiresAnExplicitScratch() {
        assertEquals(word("MOV PC, LR"), word("RET"));
        byte[] bytes = encode("CMP.EQ R1, #0xdeadbeef, R12");
        assertEquals(12, bytes.length);
        assertEquals("MOVW.EQ R12, #48879", RiscWord.decode(bytes, 0).assembly());
        assertEquals("MOVT.EQ R12, #57005", RiscWord.decode(bytes, 4).assembly());
        assertEquals("CMP.EQ R1, R12", RiscWord.decode(bytes, 8).assembly());
        assertEquals(8, encode("MOV R0,#0").length);
        assertEquals(65535, RiscWord.decode(encode("MOV R0,#-1"), 4).immediate());
        for (String line : List.of("CMP R0,#1", "TST R0,#1,R0", "CMN R0,#1,SP", "CMP R0,#1,LR",
                "MOV R0,#4294967296", "MOV.S R0,#1", "MOVT R0,#65536", "B #-2097153", "BL #2097152",
                "LDR R0,[R1,#4096]", "STR R0,[R1,#-4097]", "PUSH {}", "PUSH {SP}", "POP {R1,R1}",
                "MOV R16,R0", "ADD R0,R1,R2,LSR #32", "SVC #8192", "RET R1", "HLT.S", "IRET #1",
                "MUL R1,R2,R3,LSL #3", "ADDA.S R1,R2,R3", "FCMP R1,R2,R3", "TRAP #-1")) {
            assertThrows(IllegalArgumentException.class, () -> encode(line), line);
        }
        assertThrows(EncodingException.class, () -> RiscAssembler.encode(new Target(RISC, 16, false), "I2F R1,R2"));
        assertThrows(EncodingException.class, () -> RiscAssembler.encode(new Target(CISC, 16, false), "NOP"));
    }

    @Test
    void allConditionsAndVariableFieldsRoundTrip() {
        var random = new Random(142);
        for (RiscOp op : RiscOp.values()) {
            for (RiscCondition condition : RiscCondition.values()) {
                for (int i = 0; i < 8; i++) {
                    int bits = condition.ordinal() << 28 | op.code() << 22 | op.form.fixed
                            | random.nextInt() & op.form.variable;
                    if (op.form == RiscForm.STACK) bits = (bits & ~(1 << 14)) | 2;
                    var input = new RiscWord(bits);
                    assertEquals(input, word(input.assembly()), input.assembly());
                    assertEquals(condition, input.condition());
                }
            }
        }
        for (int stat = 0; stat < 16; stat++) {
            boolean n = (stat & 8) != 0, z = (stat & 4) != 0, c = (stat & 2) != 0, v = (stat & 1) != 0;
            var conditions = RiscCondition.values();
            for (int i = 0; i < conditions.length; i += 2) {
                assertNotEquals(conditions[i].test(n, z, c, v), conditions[i + 1].test(n, z, c, v));
            }
        }
    }
}
