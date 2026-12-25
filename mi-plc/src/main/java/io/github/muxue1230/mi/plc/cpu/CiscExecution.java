package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.bus.MemoryLayout;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscCondition;
import io.github.muxue1230.mi.plc.cisc.CiscForm;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;

import java.util.function.IntUnaryOperator;

import static io.github.muxue1230.mi.plc.bus.MemoryBus.Access.*;
import static io.github.muxue1230.mi.plc.cisc.CiscForm.*;
import static io.github.muxue1230.mi.plc.cpu.Arithmetic.*;
import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;

/** MI-CISC Tier-0。读取和合并子寄存器均使用指令的实际操作数宽度。 */
final class CiscExecution {
    private final Processor cpu;
    private final IntUnaryOperator registers;
    // As for RISC, keep two entries at each index. CISC also tags each decode by mode.
    private record Decoded(int pc, CiscInstruction insn, int otherPc, CiscInstruction other) {
        Decoded(int pc, CiscInstruction insn, Decoded old) {
            this(pc, insn, old == null ? -1 : old.pc, old == null ? null : old.insn);
        }

        CiscInstruction lookup(int address, int bits) {
            if (address == pc && insn.bits() == bits) return insn;
            return address == otherPc && other != null && other.bits() == bits ? other : null;
        }
    }
    private final Decoded[] decoded = new Decoded[512];
    private CiscInstruction insn;
    private CiscForm form;
    private int bits, bytes, code;
    private long address;

    CiscExecution(Processor cpu) {
        this.cpu = cpu;
        registers = i -> cpu.r[i];
    }

    CiscInstruction decode() {
        int pc = cpu.pc;
        if (cpu.bus.bridge().paged()) return CiscInstruction.fetch(cpu.bus, pc);
        int index = pc & (decoded.length - 1);
        var hit = decoded[index];
        // Only immutable executable ROM is cached. A narrower CR_LIMIT must still fault on
        // the first inaccessible byte, so the miss path performs the normal incremental fetch.
        if (hit != null) {
            var cached = hit.lookup(pc, cpu.bits());
            if (cached != null && pc + cached.length() - 1 <= cpu.bus.addressLimit()) return cached;
        }
        var result = CiscInstruction.fetch(cpu.bus, pc);
        if (MemoryLayout.inUserRom(pc, result.length())) decoded[index] = new Decoded(pc, result, hit);
        return result;
    }

    void execute(CiscInstruction insn) {
        this.insn = insn;
        form = insn.op().form();
        bits = insn.operandBits();
        bytes = bits / 8;
        code = insn.op().code();
        address = insn.memory() ? insn.address(registers) : -1;
        run();
    }

    private int container(int i) { return form.byteOperand() ? i & 3 : i; }
    private int offset(int i) { return form.byteOperand() && i >= 4 ? 8 : 0; }
    private int reg(int i) { return low(cpu.r[container(i)] >>> offset(i), bits); }

    private int merge(int i, int value) {
        int shift = offset(i);
        int mask = low(-1, bits) << shift;
        return (cpu.r[container(i)] & ~mask) | ((value << shift) & mask);
    }

    private void reg(int i, int value) { cpu.write(container(i), merge(i, value)); }

    private int rm() { return insn.memory() ? cpu.load(address, bytes) : reg(insn.rm()); }

    private void rm(int value) {
        if (insn.memory()) cpu.store(address, bytes, value);
        else reg(insn.rm(), value);
    }

    private void checkUpdate() {
        if (insn.memory()) cpu.require(cpu.bus.estimate(address, bytes, READ) + cpu.bus.estimate(address, bytes, WRITE));
    }

    private boolean condition(int n) {
        return CiscCondition.of(n).test(cpu.negative(), cpu.zero(), cpu.parity(), cpu.carry(), cpu.overflow());
    }

    private void run() {
        var op = insn.op();
        if (code >= 0x61 && code <= 0x63 || code == 0xf3a5 || code == 0xf3ab) {
            CiscBlocks.execute(cpu, insn);
            return;
        }
        boolean taken;
        if (op.conditionalJump()) taken = condition(code & 15);
        else if (code == 0x0f8c || code == 0x0f8d) taken = cpu.rlo() == (code == 0x0f8c);
        else if (code == 0xc9) taken = low(cpu.r[1] - 1, insn.addressBits()) != 0;
        else taken = true;
        cpu.charge(op, true, taken, insn.memory(), 0);
        if (op.needsFpu() && !cpu.boot.hardware().cpu().fpu()) throw new CpuFault.Stop(FAULT_CAPABILITY);

        if (code < 0x40 || code == 0x60) {
            alu();
        } else if (code <= 0x4f) {
            long result = code < 0x48 ? add(reg(insn.reg()), 1, 0, bits) : subtract(reg(insn.reg()), 1, 0, bits, false);
            reg(insn.reg(), value(result));
            cpu.flags(NZ | V | P, flags(result));
        } else if (code <= 0x57) {
            push(reg(insn.reg()));
        } else if (code <= 0x5f) {
            int value = peek();
            int sp = cpu.r[cpu.sp] + slot();
            int dest = insn.reg();
            int result = merge(dest, value);
            cpu.validateRegister(dest, result);
            cpu.write(cpu.sp, sp);
            cpu.write(dest, result);
        } else if (op.conditionalJump() || code == 0x0f8c || code == 0x0f8d || code == 0xc9) {
            if (taken) cpu.branch(insn.branchAddress(cpu.pc));
            if (code == 0xc9) {
                int mask = low(-1, insn.addressBits());
                cpu.r[1] = (cpu.r[1] & ~mask) | ((cpu.r[1] - 1) & mask);
            }
        } else if (form == FLOAT) {
            int a = reg(insn.reg()), b = rm();
            if (code == 0x0f15) cpu.flags(SZPCO, compareFloat(a, b, false));
            else reg(insn.reg(), floating(op.mnemonic(), a, b));
        } else if (form == BIT) {
            bit();
        } else if (form == FB) {
            FunctionBlocks.execute(cpu, code, address);
        } else {
            switch (code) {
                case 0x64, 0x65 -> {
                    if (address < 0 || address > 0xffffff || !Region.at((int) address).mmio()) {
                        throw new CpuFault.Stop(FAULT_SEGFAULT, address, 4);
                    }
                    if (code == 0x64) reg(insn.reg(), rm());
                    else rm(reg(insn.reg()));
                }
                case 0x66, 0x67, 0x68, 0x69, 0x6a, 0x6b -> math();
                case 0x86, 0x87 -> {
                    checkUpdate();
                    int left = rm(), right = reg(insn.reg());
                    cpu.validateRegister(container(insn.reg()), merge(insn.reg(), left));
                    rm(right);
                    reg(insn.reg(), left);
                }
                case 0x88, 0x89 -> rm(reg(insn.reg()));
                case 0x8a, 0x8b -> reg(insn.reg(), rm());
                case 0x8c -> {
                    if (address < 0 || address > cpu.bus.addressLimit()) {
                        throw new CpuFault.Stop(FAULT_SEGFAULT, address, 0);
                    }
                    reg(insn.reg(), (int) address);
                }
                case 0x8d -> reg(insn.rm(), insn.immediate());
                case 0xc2, 0xc3 -> {
                    long updated = (long) cpu.r[cpu.sp] + slot() + insn.immediate();
                    long destination = Integer.toUnsignedLong(peek());
                    cpu.branch(destination);
                    cpu.write(cpu.sp, (int) updated);
                    cpu.returned();
                }
                case 0xc4, 0xc5 -> {
                    long destination = code == 0xc4 ? insn.branchAddress(cpu.pc) : Integer.toUnsignedLong(rm());
                    cpu.checkCall(destination);
                    push(cpu.next);
                    cpu.call((int) destination);
                }
                case 0xc6, 0xc7 -> cpu.branch(insn.branchAddress(cpu.pc));
                case 0xc8 -> cpu.branch(Integer.toUnsignedLong(rm()));
                case 0xca, 0xcd -> cpu.service(insn.immediate());
                case 0xcb -> cpu.interruptReturn();
                case 0xcc -> throw new CpuFault.Stop(FAULT_TRAP);
                case 0xce, 0xf4 -> cpu.halt(code == 0xce);
                case 0x0f01 -> control();
                case 0x0f89 -> push(cpu.rlo() ? 1 : 0);
                case 0x0f8a -> {
                    int value = peek();
                    cpu.write(cpu.sp, cpu.r[cpu.sp] + slot());
                    cpu.flags(RLO, (value & 1) != 0 ? RLO : 0);
                }
                case 0x0f8b -> cpu.flags(RLO, condition(insn.immediate()) ? RLO : 0);
                case 0x0ff0 -> cpu.probe(insn.immediate());
                default -> throw new CpuFault.Stop(FAULT_ILLEGAL_INSTRUCTION);
            }
        }
    }

    private void alu() {
        int group = code == 0x60 ? 1 : code >>> 3;
        boolean destRm = form == M8 || form == MW;
        if (destRm && group != 7) checkUpdate();
        int dest = switch (form) {
            case A8, AW -> 0;
            case I8, IW -> insn.rm();
            default -> insn.reg();
        };
        int a = destRm ? rm() : reg(dest);
        int b = switch (form) {
            case A8, AW, I8, IW -> insn.immediate();
            case M8, MW -> reg(insn.reg());
            default -> rm();
        };
        int carry = cpu.carry() ? 1 : 0;
        long result = switch (group) {
            case 0 -> add(a, b, 0, bits);
            case 1 -> add(a, b, carry, bits);
            case 2, 7 -> subtract(a, b, 0, bits, false);
            case 3 -> subtract(a, b, carry, bits, false);
            case 4 -> logic(a & b, bits);
            case 5 -> logic(a | b, bits);
            case 6 -> logic(a ^ b, bits);
            default -> throw new AssertionError();
        };
        if (group != 7) {
            if (destRm) rm(value(result));
            else reg(dest, value(result));
        }
        cpu.flags(SZPCO, flags(result));
    }

    private void math() {
        int a = reg(insn.reg()), b = rm();
        if (code >= 0x69 && (b & 31) == 0) return;
        long result = switch (code) {
            case 0x66 -> logic(a * b, bits);
            case 0x67, 0x68 -> divide(a, b, bits, code == 0x67);
            default -> shift(a, code - 0x69, b, bits, cpu.carry());
        };
        reg(insn.reg(), value(result));
        cpu.flags(NZ | P | (code >= 0x69 ? C : 0), flags(result));
    }

    private void bit() {
        if (code <= 0x0f85) {
            boolean input = (rm() & 1) != 0;
            if ((code & 1) != 0) input = !input;
            boolean next = switch (code & 6) {
                case 0 -> input;
                case 2 -> cpu.rlo() && input;
                case 4 -> cpu.rlo() || input;
                default -> throw new AssertionError();
            };
            cpu.flags(RLO, next ? RLO : 0);
        } else if (code == 0x0f86) rm(cpu.rlo() ? 1 : 0);
        else if (cpu.rlo()) rm(code == 0x0f87 ? 1 : 0);
    }

    private int slot() { return cpu.bus.target().stackBytes(); }

    private void push(int value) {
        int address = cpu.r[cpu.sp] - slot();
        cpu.store(address, slot(), value);
        cpu.write(cpu.sp, address);
    }

    private int peek() {
        int address = cpu.r[cpu.sp];
        return cpu.load(address, slot());
    }

    private void control() {
        int reg = insn.rm();
        switch (insn.reg()) {
            case 0 -> cpu.write(reg, cpu.bits() == 8 ? 0 : cpu.bits() == 16 ? 1 : 2);
            case 1 -> cpu.write(reg, cpu.bus.addressLimit());
            case 2 -> {
                int mode = cpu.r[reg];
                if (mode < 0 || mode > 2 || (8 << mode) > cpu.bus.configured().bits()
                        || (mode < 2 && cpu.next > 65535)) {
                    throw new CpuFault.Stop(FAULT_CAPABILITY);
                }
                if ((8 << mode) != cpu.bits()) cpu.bus.setCiscBits(8 << mode);
            }
            case 3 -> {
                int limit = cpu.r[reg];
                if (cpu.bits() != 32 || limit < 0 || limit > 0xffffff) throw new CpuFault.Stop(FAULT_CAPABILITY);
                cpu.bus.setAddressLimit(limit);
            }
            default -> throw new CpuFault.Stop(FAULT_ILLEGAL_INSTRUCTION);
        }
    }
}
