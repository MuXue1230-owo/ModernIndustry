package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.cisc.CiscForm;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.isa.EncodingException;
import io.github.muxue1230.mi.plc.isa.InstructionSpec;
import io.github.muxue1230.mi.plc.risc.RiscCondition;
import io.github.muxue1230.mi.plc.risc.RiscOp;
import io.github.muxue1230.mi.plc.risc.RiscWord;

import java.util.ArrayList;
import java.util.List;

/** Lower a straight-line, fixed-cost prefix. All dynamic exits re-enter the interpreter
 * at an instruction boundary with its original budget. No guest branches enter JVM code. */
final class BlockCompiler {
    static final int MAX_INSTRUCTIONS = 64;
    private final Target target;
    private final Processor.Schedule schedule;
    private final int bits, ramBeat;
    private final boolean risc;
    private final BlockCode out;
    private final List<HotBlock.Exit> exits = new ArrayList<>();
    private long total;
    private boolean compare32;
    private int pc, backEdge = -1, link = HotBlock.NO_LINK;

    BlockCompiler(Target target, Processor.Schedule schedule, int waits) {
        ramBeat = 1 + waits;
        this.target = target;
        this.schedule = schedule;
        bits = target.bits();
        risc = target.isa() == Target.Isa.RISC;
        out = new BlockCode(risc);
    }

    HotBlock compile(byte[] code, int base, int entry) throws ReflectiveOperationException {
        if (entry < base || risc && (entry & 3) != 0) return null;
        pc = entry;
        while (pc - base < code.length && exits.size() < MAX_INSTRUCTIONS) {
            var mark = out.start();
            boolean emitted;
            try {
                emitted = risc ? risc(RiscWord.decode(code, pc - base), base)
                        : cisc(CiscInstruction.decode(target, code, pc - base), base);
            } catch (EncodingException malformed) {
                // Decode errors are visible only if execution reaches this PC.
                emitted = false;
            }
            if (!emitted || !out.finishInstruction(backEdge == entry)) {
                if (emitted) exits.removeLast();
                backEdge = -1;
                link = HotBlock.NO_LINK;
                out.rollback(mark);
                break;
            }
            if (backEdge >= 0 || link != HotBlock.NO_LINK) break;
            pc = exits.getLast().next();
        }
        if (exits.size() < 2) return null;
        return out.define(new HotBlock.Layout(out.length(), exits, backEdge, link));
    }

    private void retire(InstructionSpec op, int length, int literal, int bytes) {
        retire(op, length, literal, bytes, schedule.execute(op, bits, true, bytes != 0, 0));
    }

    private void retire(InstructionSpec op, int length, int literal, int bytes, long exec) {
        int fetch = Math.ceilDiv(length, target.busBytes());
        int transfer = Math.ceilDiv(bytes, target.busBytes());
        total = Math.addExact(total, Math.addExact(exec, fetch + transfer * ramBeat));
        exits.add(new HotBlock.Exit(pc, pc + length, op.code(), literal, fetch, exec, transfer, total));
    }

    // Aligned accesses to the ordinary low SRAM bank have a fixed cost. MMIO,
    // aliases, unaligned addresses and address-limit failures exit before any effect.
    private void load(int bytes, int base, int offset) {
        out.saveScratch();
        if (bytes == 4) out.loadWord();
        else {
            out.cpu();
            out.scratch();
            out.number(bytes);
            out.call("jitRead", "(II)J");
        }
        out.guardRead(base, offset, bytes);
    }

    private void store(int register, int bytes) {
        out.saveScratch();
        if (bytes == 4) out.storeWord(register);
        else {
            out.cpu();
            out.scratch();
            out.number(bytes);
            out.read(register);
            out.call("jitWrite", "(III)Z");
        }
        out.guard();
    }

    private void readOperand(int register) {
        if (register == 15) out.number(pc + 4);
        else out.read(register);
    }

    private void moveHalf(RiscWord w) {
        boolean upper = w.op() == RiscOp.MOVT;
        out.read(w.rd());
        out.number(upper ? 0xffff : 0xffff0000);
        out.and();
        out.number(upper ? w.immediate() << 16 : w.immediate());
        out.or();
        out.write(w.rd());
    }

    private boolean riscStack(RiscWord w) {
        int mask = w.regList(), count = Integer.bitCount(mask), bytes = count * 4;
        boolean push = w.op() == RiscOp.PUSH;
        // Updating SP from the frame, validating a restored LR and saving PC
        // use the interpreter. Other frames move full words on every SKU.
        if (count == 0 || (mask & (1 << 13)) != 0 || (mask & (push ? 0x8000 : 0x4000)) != 0)
            return false;
        // No partial frame can escape: for multiple words this proves every
        // access below will succeed before the first register or RAM update.
        if (count > 1) out.guardFrame(count, push);
        if ((mask & 0x8000) != 0) {
            // PC is the final word. Check it first while all caller registers
            // and SP still have their original values, even for a bad link.
            out.read(13);
            out.number(bytes - 4);
            out.add();
            load(4, 13, bytes - 4);
            stackReturn();
            mask &= 0x7fff;
        }
        int offset = push ? -bytes : 0;
        for (int m = mask; m != 0; m &= m - 1, offset += 4) {
            int register = Integer.numberOfTrailingZeros(m);
            out.read(13);
            if (offset != 0) { out.number(offset); out.add(); }
            if (push) store(register, 4);
            else {
                load(4, 13, offset);
                out.scratch();
                out.write(register);
            }
        }
        if (push) out.forgetWords();
        out.read(13);
        out.number(push ? -bytes : bytes);
        out.add();
        out.write(13);
        accountStack(13);
        retire(w.op(), 4, w.word(), bytes, schedule.execute(w.op(), bits, true, false, 0));
        return true;
    }

    private void stackReturn() {
        link = HotBlock.RETURN;
        out.cpu();
        out.scratch();
        out.call("jitReturn", "(I)Z");
        out.guard();
    }

    private boolean risc(RiscWord w, int base) {
        if (w.condition() != RiscCondition.AL) {
            boolean move = w.op() == RiscOp.MOV && !w.setFlags() && w.shiftCount() == 0;
            if ((move || w.op() == RiscOp.MOVW || w.op() == RiscOp.MOVT) && w.rd() < 13) {
                long active = schedule.execute(w.op(), bits, true, false, 0);
                int skip = out.beginMove(w.word(), active == 1);
                if (move) {
                    readOperand(w.rm());
                    out.write(w.rd());
                } else moveHalf(w);
                out.endMove(skip);
                retire(w.op(), 4, w.word(), 0, active);
                return true;
            }
            // Inactive branches and service calls cost one cycle with no side
            // effects. A taken transfer must re-enter Tier 0 before the instruction.
            if (w.op() != RiscOp.B && w.op() != RiscOp.SVC) return false;
            out.requireFallthrough(w.word());
            retire(w.op(), 4, w.word(), 0, 1);
            return true;
        }
        int rd = w.rd(), bytes = 0;
        var op = w.op();
        switch (op) {
            case NOP -> { }
            case B -> {
                // Only an aligned target in this same immutable executable mapping
                // is known to pass checkPc. End the block at the branch and let
                // the dispatcher check IRQ, cancellation and budget on re-entry.
                long destination = w.branchAddress(pc);
                if (destination < base || destination > pc || (destination & 3) != 0) return false;
                backEdge = (int) destination;
            }
            case BL -> {
                long destination = w.branchAddress(pc);
                if (destination < 0 || destination > 0xffffff || pc + 4 > 0xffffff) return false;
                link = (int) destination;
                out.cpu();
                out.number(link);
                out.call("jitLink", "(I)Z");
                out.guard();
                out.number(pc + 4);
                out.write(14);
            }
            case PUSH, POP -> { return riscStack(w); }
            case MOVW, MOVT -> {
                if (rd >= 13) return false;
                moveHalf(w);
            }
            case LDR, LDRH, LDRB, STR, STRH, STRB -> {
                if (rd >= 13) return false;
                bytes = switch (op) {
                    case LDR, STR -> 4;
                    case LDRH, STRH -> 2;
                    default -> 1;
                };
                // A 13-bit signed displacement cannot wrap an invalid base into LOW_RAM.
                boolean write = op == RiscOp.STR || op == RiscOp.STRH || op == RiscOp.STRB;
                if (write || !out.forward(w.rn(), w.immediate(), bytes)) {
                    readOperand(w.rn());
                    out.number(w.immediate());
                    out.add();
                    if (write) {
                        store(rd, bytes);
                        out.rememberStore(rd, w.rn(), w.immediate(), bytes);
                    } else load(bytes, w.rn(), w.immediate());
                }
                if (!write) { out.scratch(); out.write(rd); }
            }
            case ADDA, SUBA -> {
                if (rd == 15) return false;
                readOperand(w.rn());
                readOperand(w.rm());
                out.number(op == RiscOp.SUBA ? 1 : 0);
                out.arithmetic("tryAddress", "(IIZ)I");
                out.checkedInt();
                out.write(rd);
                if (rd == 13) accountStack(13);
            }
            case FCMP -> {
                if (!target.fpu()) return false;
                readOperand(w.rn());
                readOperand(w.rm());
                out.compareFloats();
            }
            case FADD, FSUB, FMUL, I2F -> {
                if (rd >= 13 || !floating(op.name(), w.rn(), w.rm())) return false;
                out.write(rd);
            }
            case MOV -> {
                if (rd == 15 && w.rm() == 14 && !w.setFlags() && w.shiftCount() == 0) {
                    link = HotBlock.RETURN;
                    out.cpu();
                    out.read(14);
                    out.call("jitReturn", "(I)Z");
                    out.guard();
                    break;
                }
                if (rd >= 13 || w.setFlags() && w.shiftCount() != 0) return false;
                readOperand(w.rm());
                if (w.shiftCount() != 0) {
                    out.number(w.shiftCount());
                    switch (w.shift()) {
                        case LSL -> out.shl();
                        case LSR -> out.shr();
                        default -> { return false; }
                    }
                }
                if (w.setFlags()) {
                    out.previous();
                    out.arithmetic("moveFlags", "(IJ)J");
                    out.result(true);
                }
                out.write(rd);
            }
            case ADD, SUB, ADC, SBC, CMP, CMN, AND, EOR, ORR, MUL -> {
                boolean compare = op == RiscOp.CMP || op == RiscOp.CMN;
                if (!compare && rd >= 13 || w.shiftCount() != 0) return false;
                readOperand(w.rn());
                readOperand(w.rm());
                if (w.setFlags()) {
                    switch (op) {
                        case ADD, ADC, CMN -> add(op == RiscOp.ADC);
                        case SUB, SBC, CMP -> subtract(op == RiscOp.SBC);
                        default -> { return false; }
                    }
                    out.result(!compare);
                } else {
                    switch (op) {
                        case ADD -> out.add();
                        case SUB -> out.sub();
                        case AND -> out.and();
                        case EOR -> out.xor();
                        case ORR -> out.or();
                        case MUL -> out.multiply();
                        default -> { return false; }
                    }
                    out.narrow(bits);
                }
                if (!compare) out.write(rd);
            }
            default -> { return false; }
        }
        retire(op, 4, w.word(), bytes);
        return true;
    }

    private void floatSource(int operand) {
        if (operand < 0) out.scratch(); // CISC r/m32, guarded ordinary SRAM only
        else readOperand(operand);
    }

    // For +, - and * a non-finite input necessarily produces a non-finite
    // result. Reject that result (including finite overflow) before retirement,
    // so Tier 0 raises the original fault at its exact PC. Division and conversions
    // that can trap require different guards and stay in the interpreter.
    private boolean floating(String op, int left, int right) {
        if (!target.fpu() || bits != 32) return false;
        if (op.equals("I2F")) {
            floatSource(right);
            out.convertInt();
            out.floatBits();
            return true;
        }
        readOperand(left);
        out.asFloat();
        floatSource(right);
        out.asFloat();
        switch (op) {
            case "FADD" -> out.floatAdd();
            case "FSUB" -> out.floatSubtract();
            case "FMUL" -> out.floatMultiply();
            default -> { return false; }
        }
        out.floatBits();
        out.guardFiniteBits();
        return true;
    }

    private void add(boolean carry) {
        if (bits == 32 && !carry) {
            out.arithmetic("add32", "(II)J");
            return;
        }
        if (carry) out.carry();
        else out.number(0);
        out.number(bits);
        out.arithmetic("add", "(IIII)J");
    }

    private void subtract(boolean borrow) {
        if (bits == 32 && !borrow) {
            out.number(risc ? 1 : 0);
            out.arithmetic("subtract32", "(IIZ)J");
            return;
        }
        if (borrow) {
            out.carry();
            if (risc) { out.number(1); out.xor(); }
        } else out.number(0);
        out.number(bits);
        out.number(risc ? 1 : 0);
        out.arithmetic("subtract", "(IIIIZ)J");
    }

    private void accountStack(int register) {
        out.cpu();
        out.read(register);
        out.call("accountStack", "(I)V");
    }

    private void writeCisc(int dest) {
        if (bits < 32) {
            out.narrow(bits);
            out.read(dest);
            out.number(-1 << bits);
            out.and();
            out.or();
        }
        out.write(dest);
        if (dest == 4) accountStack(4);
    }

    private void checkedAddress(CiscInstruction i) {
        out.cpu();
        if (i.absolute()) out.number(0);
        else { out.read(i.base()); out.narrow(i.addressBits()); }
        if (i.index() < 0) out.number(0);
        else { out.read(i.index()); out.narrow(i.addressBits()); }
        out.number(i.scale());
        out.number(i.displacement());
        out.call("jitAddress", "(IIII)I");
    }

    // Indexed operands are guarded but never forwarded. Register 15 never
    // denotes a stable base (PC on RISC, no such register on CISC).
    private void memory(CiscInstruction i, int origin, int bytes, boolean write) {
        if (!write && out.forward(origin, i.displacement(), bytes)) return;
        if (i.index() >= 0) checkedAddress(i);
        else if (i.absolute()) out.number(i.displacement());
        else {
            // The signed 16-bit displacement cannot wrap into LOW_RAM.
            out.read(i.base());
            out.narrow(i.addressBits());
            out.number(i.displacement());
            out.add();
        }
        if (!write) load(bytes, origin, i.displacement());
    }

    private void storeValue(int width, Runnable emitValue) {
        out.saveScratch();
        out.cpu();
        out.scratch();
        out.number(width);
        emitValue.run();
        out.call("jitWrite", "(III)Z");
        out.guard();
        out.forgetWords();
    }

    private boolean ciscStack(CiscInstruction i) {
        int code = i.op().code(), slot = target.stackBytes();
        boolean call = code == 0xc4, ret = code == 0xc2 || code == 0xc3;
        boolean push = call || code >= 0x50 && code <= 0x57;
        // POP SP merges into the old SP and can account two stack levels.
        if (bits < 16 || !ret && !push && i.reg() == 4) return false;
        if (call) {
            long destination = i.branchAddress(pc);
            if (destination < 0 || destination > target.addressLimit()) return false;
            link = (int) destination;
            out.cpu();
            out.number(link);
            out.call("jitLink", "(I)Z");
            out.guard();
        }
        out.read(4);
        if (push) {
            out.number(slot);
            out.sub();
            if (call) storeValue(slot, () -> out.number(pc + i.length()));
            else {
                store(i.reg(), slot);
                out.forgetWords();
            }
            out.scratch();
        } else {
            load(slot, 4, 0);
            if (ret) stackReturn();
            else {
                out.scratch();
                writeCisc(i.reg());
            }
            out.read(4);
            out.number(slot + (ret ? i.immediate() : 0));
            out.add();
        }
        // SP is a full address even on a 16-bit part. The tap observes each
        // committed intermediate depth, including a push popped in this block.
        out.write(4);
        accountStack(4);
        retire(i.op(), i.length(), i.immediate(), slot, schedule.execute(i.op(), bits, true, false, 0));
        return true;
    }

    private boolean cisc(CiscInstruction i, int base) {
        var op = i.op();
        var form = op.form();
        int code = op.code();
        boolean afterCompare = compare32;
        compare32 = false;
        if (op.conditionalJump() || code == 0x0f8c || code == 0x0f8d) {
            // CISC prices the untaken edge from the active profile. A taken edge
            // resumes in Tier 0 before the branch and its target checks.
            if (op.conditionalJump()) out.requireFallthrough(code & 15);
            else out.requireRloFallthrough(code == 0x0f8c);
            retire(op, i.length(), i.immediate(), 0, schedule.execute(op, bits, false, false, 0));
            return true;
        }
        if (code == 0xc6 || code == 0xc7) {
            long destination = i.branchAddress(pc);
            if (destination < base || destination > pc) return false;
            backEdge = (int) destination;
            retire(op, i.length(), i.immediate(), 0);
            return true;
        }
        if (code >= 0x50 && code <= 0x5f || code >= 0xc2 && code <= 0xc4) return ciscStack(i);
        if (code == 0x0f8b) {
            out.setCondition(i.immediate(), afterCompare);
            retire(op, i.length(), i.immediate(), 0);
            return true;
        }
        if (code == 0x8c) {
            checkedAddress(i);
            out.checkedInt();
            writeCisc(i.reg());
            // LEA pays the memory-form execution fee but transfers no data.
            retire(op, i.length(), i.immediate(), 0, schedule.execute(op, bits, true, true, 0));
            return true;
        }
        int origin = i.index() >= 0 ? 15 : i.absolute() ? -1 : i.base();
        if (form == CiscForm.BIT) {
            if (code > 0x0f86) return false;
            boolean store = code == 0x0f86;
            if (i.memory()) memory(i, origin, 1, store);
            if (!store) out.bitLogic(code, i.memory() ? -1 : i.rm());
            else if (i.memory()) storeValue(1, out::readRlo);
            else out.storeRlo(i.rm());
            retire(op, i.length(), i.immediate(), i.memory() ? 1 : 0);
            return true;
        }
        if (form.byteOperand()) return false;
        int bytes = i.memory() ? bits / 8 : 0;
        boolean write = i.memory() && code == 0x89;
        if (i.memory()) memory(i, origin, bytes, write);
        if (code == 0x0f15) {
            if (!target.fpu() || bits != 32) return false;
            out.read(i.reg());
            if (i.memory()) out.scratch();
            else out.read(i.rm());
            out.compareFloats();
        } else if (form == CiscForm.FLOAT) {
            if (i.reg() == 4 || !floating(op.mnemonic(), i.reg(), i.memory() ? -1 : i.rm())) return false;
            out.write(i.reg());
        } else if (write) {
            store(i.reg(), bytes);
            out.rememberStore(i.reg(), origin, i.displacement(), bytes);
        } else if (code == 0x89 || code == 0x8b || code == 0x8d) {
            int dest = code == 0x8b ? i.reg() : i.rm();
            if (code == 0x8d) out.number(i.immediate());
            else if (i.memory()) out.scratch();
            else out.read(code == 0x89 ? i.reg() : i.rm());
            writeCisc(dest);
        } else if (code >= 0x40 && code <= 0x4f) {
            out.read(i.reg());
            if (bits != 32) out.number(bits);
            out.number(code < 0x48 ? 1 : 0);
            out.previous();
            if (bits == 32) out.arithmetic("increment32", "(IZJ)J");
            else out.arithmetic("increment", "(IIZJ)J");
            out.result(true);
            writeCisc(i.reg());
        } else if (code < 0x40 || code == 0x60) {
            int group = code == 0x60 ? 1 : code >>> 3;
            int dest = switch (form) {
                case AW -> 0;
                case MW, IW -> i.rm();
                default -> i.reg();
            };
            // Keep read-modify-write memory operations and byte ALU operands in Tier 0.
            boolean leftMemory = form == CiscForm.MW && i.memory();
            if (group != 7 && leftMemory) return false;
            if (leftMemory) out.scratch();
            else out.read(dest);
            switch (form) {
                case AW, IW -> out.number(i.immediate());
                case MW -> out.read(i.reg());
                case RW -> {
                    if (i.memory()) out.scratch();
                    else out.read(i.rm());
                }
                default -> { return false; }
            }
            switch (group) {
                case 0, 1 -> add(group == 1);
                case 2, 3, 7 -> {
                    compare32 = group == 7 && bits == 32;
                    if (compare32) out.compareInputs();
                    subtract(group == 3);
                }
                case 4, 5, 6 -> {
                    if (group == 4) out.and();
                    if (group == 5) out.or();
                    if (group == 6) out.xor();
                    if (bits == 32) out.arithmetic("logic32", "(I)J");
                    else {
                        out.number(bits);
                        out.arithmetic("logic", "(II)J");
                    }
                }
                default -> throw new AssertionError();
            }
            out.result(group != 7);
            if (group != 7) writeCisc(dest);
        } else return false;
        retire(op, i.length(), i.immediate(), bytes);
        return true;
    }
}
