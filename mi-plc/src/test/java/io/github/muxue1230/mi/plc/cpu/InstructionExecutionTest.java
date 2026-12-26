package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.risc.RiscWord;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;
import static io.github.muxue1230.mi.plc.cpu.ProcessorTest.*;
import static org.junit.jupiter.api.Assertions.*;

class InstructionExecutionTest {
    private static List<String> vectors(String isa) throws IOException {
        try (var source = InstructionExecutionTest.class.getResourceAsStream("/isa/" + isa + "-v1.txt")) {
            assertNotNull(source);
            return new String(source.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(s -> !s.startsWith("#") && !s.isBlank()).toList();
        }
    }

    private static void interrupt(Processor cpu) {
        cpu.installVector(1, 0x1000);
        cpu.interrupts().enable(2);
        cpu.interrupts().latch(1);
        cpu.startAt(0x1004);
    }

    @Test
    void allRiscInstructionsReachTheirExecutionHandlers() throws IOException {
        List<String> vectors = vectors("risc");
        assertEquals(53, vectors.size());
        for (String line : vectors) {
            String[] fields = line.split(" ", 4);
            byte[] code = Arrays.copyOf(HexFormat.of().parseHex(fields[1]), 12);
            int op = Integer.parseInt(fields[0], 16);
            var cpu = raw(R3, code);
            cpu.services((p, n) -> p.setRegister(0, n));
            cpu.setRegister(2, 0x8004);
            cpu.setRegister(3, 1);
            if (op == 0x23) cpu.setRegister(13, 0xbff8);
            if (op == 0x31) interrupt(cpu);
            if (RiscWord.decode(code, 0).op().needsFpu()) {
                cpu.setRegister(2, Float.floatToIntBits(4));
                cpu.setRegister(3, Float.floatToIntBits(2));
            }
            var result = cpu.step(1024);
            assertEquals(op, result.opcode(), line);
            assertEquals(1, result.cycles().fetch(), line);
            assertEquals(Integer.parseInt(fields[2].split(",")[2]), result.cycles().execute(), line);
            if (op == 0x25) assertEquals(FAULT_TRAP, result.fault().code());
            else assertNull(result.fault(), line);
            if (op == 0x24) assertEquals(16, cpu.register(0));
        }
    }

    @Test
    void everyCiscOpcodeExecutesOrTakesItsSpecifiedTrap() throws IOException {
        List<String> vectors = vectors("cisc");
        assertEquals(204, vectors.size());
        for (String line : vectors) {
            String[] fields = line.split(" ", 3);
            byte[] code = Arrays.copyOf(HexFormat.of().parseHex(fields[0]), 16);
            var insn = CiscInstruction.decode(C3, code, 0);
            int op = insn.op().code();
            var cpu = raw(C3, code);
            cpu.services((p, n) -> p.setRegister(0, n));
            cpu.setRegister(1, 3);
            cpu.setRegister(3, 0x8000);
            cpu.setRegister(6, 0x8100);
            cpu.setRegister(7, 0x8200);
            if (insn.op().needsFpu()) {
                cpu.setRegister(1, Float.floatToIntBits(4));
                cpu.setRegister(3, Float.floatToIntBits(2));
            }
            if (op == 0x64 || op == 0x65) cpu.setRegister(3, 0xf020);
            if (op == 0xc5 || op == 0xc8) cpu.setRegister(3, 0x1000);
            if (op >= 0x61 && op <= 0x63) {
                int[] descriptor = {0x8300, 0x8400, 3, 4};
                for (int i = 0; i < 4; i++) cpu.bus().write(0x8100 + i * 4, 4, descriptor[i]);
            }
            if (op >= 0x58 && op < 0x60 || op == 0x0f8a || op == 0xc2 || op == 0xc3) {
                cpu.setRegister(4, 0xbff4);
                cpu.bus().write(0xbff4, 4, op == 0x5c ? 0xbff8 : 0x1000);
            }
            if (op == 0xcb) interrupt(cpu);
            var result = cpu.step(1024);
            assertEquals(op, result.opcode(), line);
            assertEquals(Math.ceilDiv(insn.length(), 4), result.cycles().fetch(), line);
            if (op == 0xcc) assertEquals(FAULT_TRAP, result.fault().code());
            else if (op == 0x44 || op == 0x4c) {
                assertNull(result.fault(), line);
                assertEquals(op == 0x44 ? 0xc001 : 0xbfff, cpu.register(4));
            }
            else assertNull(result.fault(), line);
            if (op == 0xca || op == 0xcd) assertEquals(16, cpu.register(0));
            long fee = Integer.parseInt(fields[1]);
            if (insn.op().conditionalJump() || op == 0x0f8c || op == 0x0f8d) {
                fee = cpu.pc() == 0x1000 + insn.length() ? 1 : 2;
            }
            assertEquals(fee, result.cycles().execute(), line);
        }
    }

    @Test
    void fullWidthBlockHelpersMatchTheInterpreterAcrossCarryOverflowAndParity() {
        int[] edges = {0, 1, -1, 127, 128, 255, 256, 0xffff, Integer.MIN_VALUE, Integer.MAX_VALUE};
        for (int a : edges) for (int b : edges) checkAlu32(a, b);
        var random = new java.util.SplittableRandom(0x43505533);
        for (int i = 0; i < 16384; i++) checkAlu32(random.nextInt(), random.nextInt());
    }

    private static void checkAlu32(int a, int b) {
        assertEquals(Arithmetic.add(a, b, 0, 32), Arithmetic.add32(a, b));
        assertEquals(Arithmetic.subtract(a, b, 0, 32, true), Arithmetic.subtract32(a, b, true));
        assertEquals(Arithmetic.subtract(a, b, 0, 32, false), Arithmetic.subtract32(a, b, false));
        assertEquals(Arithmetic.logic(a, 32), Arithmetic.logic32(a));
        long previous = (long) b << 32 | 0xffff_ffffL;
        assertEquals(Arithmetic.increment(a, 32, true, previous), Arithmetic.increment32(a, true, previous));
        assertEquals(Arithmetic.increment(a, 32, false, previous), Arithmetic.increment32(a, false, previous));
    }

    @Test
    void exhaustsEightBitInputsAndBothBorrowConventions() {
        for (int a = 0; a < 256; a++) for (int b = 0; b < 256; b++) for (int c = 0; c <= 1; c++) {
            var add = Arithmetic.add(a, b, c, 8);
            int sum = a + b + c, signedSum = (byte) a + (byte) b + c;
            assertEquals(sum & 255, Arithmetic.value(add));
            assertEquals(sum > 255, (Arithmetic.flags(add) & Arithmetic.C) != 0);
            assertEquals(signedSum != (byte) signedSum, (Arithmetic.flags(add) & Arithmetic.V) != 0);
            var risc = Arithmetic.subtract(a, b, c, 8, true);
            var cisc = Arithmetic.subtract(a, b, c, 8, false);
            int delta = a - b - c, signedDelta = (byte) a - (byte) b - c;
            assertEquals(delta & 255, Arithmetic.value(risc));
            assertEquals(Arithmetic.value(risc), Arithmetic.value(cisc));
            assertEquals(delta < 0, (Arithmetic.flags(cisc) & Arithmetic.C) != 0);
            assertEquals(delta >= 0, (Arithmetic.flags(risc) & Arithmetic.C) != 0);
            assertEquals(signedDelta != (byte) signedDelta, (Arithmetic.flags(risc) & Arithmetic.V) != 0);
            assertEquals(Arithmetic.C, Arithmetic.flags(risc) ^ Arithmetic.flags(cisc));
        }
        assertEquals(0x80000000, Arithmetic.value(Arithmetic.divide(0x80000000, -1, 32, true)));
        assertEquals(0x7fffffff, Arithmetic.value(Arithmetic.divide(-1, 2, 32, false)));
        assertEquals(0x80, Arithmetic.value(Arithmetic.shift(1, 3, 1, 8, false)));
        assertEquals(0xff, Arithmetic.value(Arithmetic.shift(0x80, 2, 16, 8, false)));
        assertEquals(0, Arithmetic.value(Arithmetic.shift(0x80, 1, 16, 8, false)));
    }
}
