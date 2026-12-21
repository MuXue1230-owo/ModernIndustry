package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.risc.RiscCondition;
import io.github.muxue1230.mi.plc.risc.RiscForm;
import io.github.muxue1230.mi.plc.risc.RiscOp;
import io.github.muxue1230.mi.plc.risc.RiscWord;

import static io.github.muxue1230.mi.plc.bus.MemoryBus.Access.*;
import static io.github.muxue1230.mi.plc.cpu.Arithmetic.*;
import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;
import static io.github.muxue1230.mi.plc.risc.RiscOp.*;

/** MI-RISC Tier-0。特殊寄存器和 MOV 搬运整个容器，普通 ALU 只产生低 W 位。 */
final class RiscExecution {
    private RiscExecution() {}

    private static int read(Processor cpu, int index) { return index == 15 ? cpu.next : cpu.r[index]; }

    static void execute(Processor cpu, RiscWord word) {
        RiscOp op = word.op();
        var condition = word.condition();
        boolean active = condition == RiscCondition.AL || condition.test(cpu.negative(), cpu.zero(), cpu.carry(), cpu.overflow());
        cpu.chargeRisc(op, active, op.form == RiscForm.MEMORY);
        if (!active) return;
        if (op.needsFpu() && !cpu.boot.hardware().cpu().fpu()) throw new CpuFault.Stop(FAULT_CAPABILITY);
        switch (op) {
            case NOP -> { }
            case MOVW -> cpu.write(word.rd(), (read(cpu, word.rd()) & 0xffff0000) | word.immediate());
            case MOVT -> cpu.write(word.rd(), (read(cpu, word.rd()) & 0xffff) | word.immediate() << 16);
            case B -> cpu.branch(word.branchAddress(cpu.pc));
            case BL -> {
                long address = word.branchAddress(cpu.pc);
                cpu.checkCall(address);
                cpu.write(14, cpu.next);
                cpu.call((int) address);
            }
            case PUSH, POP -> stack(cpu, word);
            case LDR -> cpu.write(word.rd(), cpu.load(effective(cpu, word), 4));
            case STR -> cpu.store(effective(cpu, word), 4, read(cpu, word.rd()));
            case LDRB, LDRSB, LDRH, LDRSH, STRB, STRH -> memory(cpu, word);
            case SVC -> cpu.service(word.immediate());
            case TRAP -> throw new CpuFault.Stop(FAULT_TRAP, -1, word.immediate());
            case WFI, HLT -> cpu.halt(op == WFI);
            case IRET -> cpu.interruptReturn();
            case PROBE -> cpu.probe(word.immediate());
            case ADDA, SUBA -> {
                long base = address(read(cpu, word.rn())), offset = address(read(cpu, word.rm()));
                long result = op == ADDA ? base + offset : base - offset;
                if (result < 0 || result > 0xffffff) throw new CpuFault.Stop(FAULT_SEGFAULT, result, 0);
                cpu.write(word.rd(), (int) result);
            }
            case FCMP -> cpu.flags(NZCV, compareFloat(read(cpu, word.rn()), read(cpu, word.rm()), true));
            case FADD, FSUB, FMUL, FDIV, FSQRT, I2F, F2I, FROUND ->
                    cpu.write(word.rd(), floating(op.name(), read(cpu, word.rn()), read(cpu, word.rm())));
            default -> integer(cpu, word);
        }
    }

    private static void integer(Processor cpu, RiscWord word) {
        var op = word.op();
        int bits = op == MOV ? 32 : cpu.bits();
        int a = read(cpu, word.rn()), b = read(cpu, word.rm());
        int carry = cpu.carry() ? 1 : 0;
        // Plain register operands never need to synthesize shifter flags for arithmetic.
        // An unshifted MOV still transfers all 32 bits on narrow machines and may return via LR.
        int count = word.shiftCount();
        if (!word.setFlags() && count == 0) {
            switch (op) {
                case MOV -> {
                    cpu.write(word.rd(), b);
                    if (word.rd() == 15 && word.rm() == 14) cpu.returned();
                    return;
                }
                case ADD, SUB -> {
                    cpu.write(word.rd(), low(op == ADD ? a + b : a - b, bits));
                    return;
                }
            }
        }
        if (op == CMP && count == 0) {
            cpu.flags(NZCV, flags(subtract(a, b, 0, bits, true)));
            return;
        }
        var shifted = shift(b, word.shift().ordinal(), count, bits, cpu.carry());
        int right = value(shifted);
        long result = switch (op) {
            case MOV -> shifted;
            case MVN -> logic(~right, bits);
            case ADD, CMN -> add(a, right, 0, bits);
            case ADC -> add(a, right, carry, bits);
            case SUB, CMP -> subtract(a, right, 0, bits, true);
            case SBC -> subtract(a, right, 1 - carry, bits, true);
            case AND, TST -> logic(a & right, bits);
            case ORR -> logic(a | right, bits);
            case EOR, TEQ -> logic(a ^ right, bits);
            case BIC -> logic(a & ~right, bits);
            case MUL -> logic(a * b, bits);
            case SDIV, UDIV -> divide(a, b, bits, op == SDIV);
            case LSL, LSR, ASR, ROR -> shift(a, op.code() - LSL.code(), b, bits, cpu.carry());
            default -> throw new CpuFault.Stop(FAULT_ILLEGAL_INSTRUCTION);
        };
        if (op.form != RiscForm.COMPARE) {
            cpu.write(word.rd(), value(result));
            if (op == MOV && word.rd() == 15 && word.rm() == 14 && word.shiftCount() == 0) cpu.returned();
        }
        if (word.setFlags()) {
            switch (op) {
                case ADD, ADC, SUB, SBC, CMN, CMP -> cpu.flags(NZCV, flags(result));
                case MUL, SDIV, UDIV -> cpu.flags(NZ, flags(result));
                case LSL, LSR, ASR, ROR -> cpu.flags(NZ | C, flags(result));
                default -> cpu.flags(NZ | C, flags(result) | (flags(shifted) & C));
            }
        }
    }

    private static long address(int value) {
        if (value < 0 || value > 0xffffff) throw new CpuFault.Stop(FAULT_SEGFAULT, Integer.toUnsignedLong(value), 0);
        return value;
    }

    private static long effective(Processor cpu, RiscWord word) {
        return address(read(cpu, word.rn())) + word.immediate();
    }

    private static void memory(Processor cpu, RiscWord word) {
        long a = effective(cpu, word);
        int rd = word.rd();
        switch (word.op()) {
            case LDRB -> cpu.write(rd, cpu.load(a, 1));
            case LDRSB -> cpu.write(rd, (byte) cpu.load(a, 1));
            case LDRH -> cpu.write(rd, cpu.load(a, 2));
            case LDRSH -> cpu.write(rd, (short) cpu.load(a, 2));
            case STRB -> cpu.store(a, 1, read(cpu, rd));
            case STRH -> cpu.store(a, 2, read(cpu, rd));
            default -> throw new AssertionError();
        }
    }

    private static void stack(Processor cpu, RiscWord word) {
        boolean push = word.op() == PUSH;
        int mask = word.regList(), count = Integer.bitCount(mask);
        int old = cpu.r[13], updated = old + (push ? -4 : 4) * count;
        int base = push ? updated : old;
        cpu.require(cpu.bus.estimateBlock(base, 4, count, push ? WRITE : READ));
        int[] restored = cpu.popScratch;
        int cursor = base;
        for (int bits = mask; bits != 0; bits &= bits - 1) {
            int i = Integer.numberOfTrailingZeros(bits);
            if (push) cpu.bus.write(cursor, 4, read(cpu, i));
            else {
                restored[i] = cpu.bus.read(cursor, 4);
                cpu.validateRegister(i, restored[i]);
            }
            cursor += 4;
        }
        cpu.write(13, updated);
        if (!push) {
            for (int bits = mask; bits != 0; bits &= bits - 1) {
                int i = Integer.numberOfTrailingZeros(bits);
                cpu.write(i, restored[i]);
            }
            if ((mask & 0x8000) != 0) cpu.returned();
        }
    }
}
