package io.github.muxue1230.mi.plc.cisc;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;
import io.github.muxue1230.mi.plc.isa.EncodingException;
import io.github.muxue1230.mi.plc.link.Relocation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;

import static io.github.muxue1230.mi.plc.Target.Isa.*;
import static io.github.muxue1230.mi.plc.link.Relocation.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class CiscEncodingTest {
    private static final Target C1 = new Target(CISC, 8, false);
    private static final Target C2 = new Target(CISC, 16, false);
    private static final Target C3 = new Target(CISC, 32, true);

    private static byte[] bytes(String hex) { return HexFormat.of().parseHex(hex); }

    private static void check(Target t, String hex, String source) {
        byte[] expected = bytes(hex);
        var actual = CiscAssembler.encode(t, source);
        assertArrayEquals(expected, actual.bytes(), source);
        assertTrue(actual.relocations().isEmpty(), source);
        var decoded = CiscInstruction.decode(t, expected, 0);
        assertEquals(expected.length, decoded.length());
        assertArrayEquals(expected, CiscAssembler.encode(t, decoded.assembly()).bytes(), decoded.assembly());
    }

    @Test
    void verifiesEveryPrimaryAndPrefixedEncodingAndEachTruncatedPrefix() throws IOException {
        var seen = new HashSet<Integer>();
        try (var vectors = getClass().getResourceAsStream("/isa/cisc-v1.txt")) {
            assertNotNull(vectors);
            for (String line : new String(vectors.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] cells = line.split(" ", 3);
                byte[] input = bytes(cells[0]);
                var decoded = CiscInstruction.decode(C3, input, 0);
                assertTrue(seen.add(decoded.op().code()), line);
                assertEquals(cells[2], decoded.assembly(), line);
                check(C3, cells[0], cells[2]);
                assertEquals(Long.parseLong(cells[1]), decoded.op().fee().cycles(32, true, decoded.memory(), 3), line);
                for (int i = 0; i < input.length; i++) {
                    var cut = Arrays.copyOf(input, i);
                    assertThrows(EncodingException.class, () -> CiscInstruction.decode(C3, cut, 0), line);
                }
            }
        }
        assertEquals(204, seen.size());
        assertEquals(seen.size(), CiscOp.all().size());
        for (int prefix : new int[]{0, 15, 243}) {
            for (int i = 0; i < 256; i++) {
                int code = prefix << 8 | i;
                if (seen.contains(code) || prefix == 0 && (i == 15 || i == 243)) continue;
                byte[] illegal = prefix == 0 ? new byte[]{(byte) i, 0, 0} : new byte[]{(byte) prefix, (byte) i, 0};
                assertThrows(EncodingException.class, () -> CiscInstruction.decode(C3, illegal, 0));
            }
        }
    }

    @Test
    void widthModeAndModRmFourAreIndependent() {
        check(C1, "60c42a", "ADC SPL, 42");
        check(C2, "60c42a00", "ADC SP, 42");
        check(C3, "60c42a000000", "ADC ESP, 42");
        check(C1, "8ac4", "MOV.R8 AL, AH");
        check(C1, "8bc4", "MOV.RW AL, SPL");
        check(C2, "8bc4", "MOV.RW AX, SP");
        check(C3, "8bc4", "MOV.RW EAX, ESP");
        check(C2, "640540f2", "MMIO.R32 EAX, [0xf240]");
        check(C1, "650540f2", "MMIO.W32 [0xf240], EAX");
        check(C3, "640540f200", "MMIO.R32 EAX, [0xf240]");
        check(C3, "0f01db", "WRCR CR_LIMIT, EBX");
        check(C1, "0f01d0", "WRCR CR0, EAX");
        check(C2, "8dc33412", "MOV BX, 0x1234");
        check(C3, "8b4304", "MOV EAX, [EBX + 4]");
        check(C3, "894308", "MOV [EBX + 8], EAX");
        check(C3, "3d64000000", "CMP EAX, 100");
        check(C3, "c5c3", "CALL EBX");
        var bus = new MemoryBus(C2, new MemoryLayout(16384, 0));
        bus.mapRom(0x1000, bytes("8bc4"), true);
        assertEquals(2, CiscInstruction.fetch(bus, 0x1000).length());
        bus.mapRom(0x1002, bytes("0f"), true);
        bus.mapRom(0x1003, bytes("89"), true);
        assertThrows(MemoryBus.Fault.class, () -> CiscInstruction.fetch(bus, 0x1002));
    }

    @Test
    void effectiveAddressesRetainCarryAndExplicitWidths() {
        check(C3, "0f10848b0080", "FADD EAX, [EBX+ECX*4-32768]");
        check(C3, "8b0424", "MOV EAX, [ESP]");
        check(C3, "8b4500", "MOV EAX, [EBP]");
        check(C3, "8b810100", "MOV EAX, [ECX+1:16]");
        check(C3, "8b05ffffff", "MOV EAX, [16777215]");
        check(C2, "8b05ffff", "MOV AX, [65535]");
        var decoded = CiscInstruction.decode(C3, bytes("8b448bfe"), 0);
        assertEquals(3, decoded.base());
        assertEquals(1, decoded.index());
        assertEquals(4, decoded.scale());
        assertEquals(0xffffffffL * 5 - 2, decoded.address(r -> -1));
        assertEquals(65536, CiscInstruction.decode(C2, bytes("8b4301"), 0).address(r -> -1));
        assertEquals(0x100, CiscInstruction.decode(C3, bytes("0f7ffcfe"), 0).branchAddress(0x200));
        assertEquals(0x80, CiscInstruction.decode(C3, bytes("7080"), 0).branchAddress(0xfe));
        assertEquals(List.of(new Relocation(2, C_REL16, "目标", 0)),
                CiscAssembler.encode(C3, "JG 目标").relocations());
        assertEquals(List.of(new Relocation(1, C_REL8, "done", 0)),
                CiscAssembler.encode(C3, "JMP.S done").relocations());
        assertEquals(List.of(new Relocation(2, C_ABS16, "value", 0)),
                CiscAssembler.encode(C2, "MOV AX, [value]").relocations());
        assertEquals(List.of(new Relocation(2, C_IMM32, "value", 0)),
                CiscAssembler.encode(C3, "MOV EDX, value").relocations());
    }

    @Test
    void rejectsReservedFieldsImpossibleOperandsAndOverflow() {
        for (String hex : List.of("0f", "f3", "0f8e", "0f8f", "cf", "0fff", "f3f3", "f3a4", "0f8b10",
                "600000000000", "60c800000000", "0f01e0", "0f0100", "8cc0", "64c3", "65c3", "8b0464",
                "8b44", "0f90c0", "0f9008", "0f80c8", "c5c8", "c8ff", "0f10848b00")) {
            assertThrows(EncodingException.class, () -> CiscInstruction.decode(C3, bytes(hex), 0), hex);
        }
        for (String line : List.of("JMP.S 128", "JMP.L 32768", "JG.S -129", "JL.L -32769",
                "ADC.IW [EBX], 7", "REP", "MOV EAX, [EBX+32768]", "MOV EAX, [EBX-129:8]",
                "MOV EAX, [EBX+ESP*2]", "MOV EAX, [0x1000000]", "MOV EAX, [EBX+ESI*3]",
                "LEA EAX, EBX", "MMIO.R32 EAX, EBX", "HW.TON ECX", "INT 256", "RET -1",
                "ADC AL, 256", "MOV EAX, 0x100000000", "SETCC XX", "POP R0", "WRCR EAX, CR0")) {
            assertThrows(EncodingException.class, () -> CiscAssembler.encode(C3, line), line);
        }
        for (String line : List.of("MOV AX, [65536]", "MOV AX, [EBX]", "MOV AX, EAX", "MOV AX, 65536",
                "FADD EAX, EBX", "MMIO.R32 AX, [BX]")) {
            assertThrows(EncodingException.class, () -> CiscAssembler.encode(C2, line), line);
        }
        assertThrows(EncodingException.class, () -> CiscAssembler.encode(new Target(RISC, 16, false), "HLT"));
    }

    @Test
    void roundTripsAllModRmAndSibFieldsAcrossEveryMode() {
        var random = new Random(141);
        for (int bits : List.of(8, 16, 32)) {
            Target t = new Target(CISC, bits, true);
            for (int modrm = 0; modrm < 256; modrm++) {
                int count = (modrm & 7) == 4 && modrm < 192 ? 256 : 1;
                for (int sib = 0; sib < count; sib++) {
                    byte[] raw = new byte[7];
                    random.nextBytes(raw);
                    raw[0] = (byte) 0x8b;
                    raw[1] = (byte) modrm;
                    if (count > 1) {
                        raw[2] = (byte) sib;
                        if ((sib >> 3 & 7) == 4 && sib >= 64) {
                            assertThrows(EncodingException.class, () -> CiscInstruction.decode(t, raw, 0));
                            continue;
                        }
                    }
                    var insn = CiscInstruction.decode(t, raw, 0);
                    String assembly = insn.assembly();
                    assertArrayEquals(Arrays.copyOf(raw, insn.length()),
                            CiscAssembler.encode(t, assembly).bytes(), assembly);
                }
            }
        }
    }
}
