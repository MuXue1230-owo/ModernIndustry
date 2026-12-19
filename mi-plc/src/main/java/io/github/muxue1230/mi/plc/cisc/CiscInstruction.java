package io.github.muxue1230.mi.plc.cisc;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.isa.EncodingException;

import java.util.function.IntUnaryOperator;

import static io.github.muxue1230.mi.plc.cisc.CiscForm.*;
import static io.github.muxue1230.mi.plc.cisc.CiscRegisters.name;

/** 顺序、按需解码。取指不会预读下一条指令，也不会在寄存器 RM=4 时读 SIB。 */
public record CiscInstruction(CiscOp op, int bits, int modrm, int sib, int displacement, int immediate, int length) {
    private static final class Input {
        private final IntUnaryOperator read;
        private int count;

        Input(IntUnaryOperator read) { this.read = read; }

        int next() {
            if (count >= 7) throw new EncodingException("CISC length exceeds seven bytes");
            return read.applyAsInt(count++);
        }

        int number(int bytes, boolean signed) {
            int result = 0;
            for (int i = 0; i < bytes; i++) result |= next() << (8 * i);
            int shift = 32 - 8 * bytes;
            return signed && bytes > 0 ? result << shift >> shift : result;
        }
    }

    public static CiscInstruction decode(Target target, byte[] code, int offset) {
        if (target.isa() != Target.Isa.CISC) throw new EncodingException("Expected CISC target");
        return decode(target.bits(), i -> {
            if (offset < 0 || offset >= code.length - i) throw new EncodingException("Truncated CISC instruction");
            return code[offset + i] & 255;
        });
    }

    public static CiscInstruction fetch(MemoryBus bus, int pc) {
        if (bus.target().isa() != Target.Isa.CISC) throw new EncodingException("Expected CISC bus");
        return decode(bus.target().bits(), i -> bus.fetchByte(pc, i));
    }

    private static CiscInstruction decode(int bits, IntUnaryOperator read) {
        var in = new Input(read);
        int code = in.next();
        if (code == 0x0f || code == 0xf3) code = code << 8 | in.next();
        CiscOp op = CiscOp.fromCode(code);
        var form = op.form();
        int modrm = -1, sib = -1, disp = 0;
        if (form.hasModRm()) {
            modrm = in.next();
            form.validate(modrm);
            int mode = modrm >>> 6, rm = modrm & 7;
            if (mode != 3) {
                if (rm == 4) {
                    sib = in.next();
                    if ((sib >>> 3 & 7) == 4 && sib >>> 6 != 0) throw new EncodingException("Unused SIB scale");
                }
                if (mode == 0 && rm == 5) disp = in.number(bits == 32 ? 3 : 2, false);
                if (mode == 1 || mode == 2) disp = in.number(mode, true);
            }
        }
        int immediate = in.number(form.immediateBytes(bits), form.relative());
        if (form == CONDITION && immediate > 15) throw new EncodingException("Invalid condition");
        return new CiscInstruction(op, bits, modrm, sib, disp, immediate, in.count);
    }

    public int mode() { return modrm >>> 6; }
    public int reg() { return op.form() == REG ? op.code() & 7 : modrm >>> 3 & 7; }
    public int rm() { return modrm & 7; }
    public boolean memory() { return modrm != -1 && mode() != 3; }
    public boolean absolute() { return memory() && mode() == 0 && rm() == 5; }
    public int addressBits() { return bits == 32 ? 32 : 16; }
    public int base() { return sib == -1 ? rm() : sib & 7; }
    public int index() { return sib == -1 || (sib >>> 3 & 7) == 4 ? -1 : sib >>> 3 & 7; }
    public int scale() { return sib == -1 ? 1 : 1 << (sib >>> 6); }

    public int operandBits() {
        return switch (op.form()) {
            case MMIO_READ, MMIO_WRITE, FLOAT, CONTROL -> 32;
            default -> op.form().byteOperand() ? 8 : bits;
        };
    }

    /** 使用长整数保留进位，交给总线检查有效地址与完整访问区间。 */
    public long address(IntUnaryOperator registers) {
        if (!memory()) throw new IllegalStateException("Register operand has no address");
        if (absolute()) return displacement;
        long mask = bits == 32 ? 0xffffffffL : 0xffff;
        long result = (registers.applyAsInt(base()) & mask) + displacement;
        if (index() >= 0) result += (registers.applyAsInt(index()) & mask) * scale();
        return result;
    }

    public long branchAddress(int pc) {
        if (!op.form().relative()) throw new IllegalStateException("Not relative");
        return (long) pc + length + immediate;
    }

    private String register(int r) { return name(r, operandBits(), op.form().byteOperand()); }

    private String rmText() {
        if (!memory()) return register(rm());
        if (absolute()) return "[" + displacement + "]";
        var out = new StringBuilder("[");
        if (sib >= 0 && index() < 0 && base() != 4) out.append("SIB:");
        out.append(name(base(), addressBits(), false));
        if (index() >= 0) out.append('+').append(name(index(), addressBits(), false)).append('*').append(scale());
        if (mode() != 0) {
            if (displacement >= 0) out.append('+');
            out.append(displacement).append(':').append(mode() * 8);
        }
        return out.append(']').toString();
    }

    /** 显式保留方向、宽度及位移长度，使合法的非最短编码也能逐字节回装。 */
    public String assembly() {
        String name = op.spelling();
        if (op.form() == CONTROL) {
            String cr = (reg() & 1) == 0 ? "CR0" : "CR_LIMIT";
            return reg() < 2 ? "RDCR " + register(rm()) + ", " + cr : "WRCR " + cr + ", " + register(rm());
        }
        String args = switch (op.form()) {
            case NONE -> "";
            case REG -> register(reg());
            case M8, MW, MMIO_WRITE -> rmText() + ", " + register(reg());
            case R8, RW, MMIO_READ, FLOAT, LEA -> register(reg()) + ", " + rmText();
            case A8, AW -> register(0) + ", " + Integer.toUnsignedString(immediate);
            case I8, IW -> register(rm()) + ", " + Integer.toUnsignedString(immediate);
            case RM, BIT, FB -> rmText();
            case REL8, REL16, IMM8, IMM16 -> Integer.toString(immediate);
            case CONDITION -> CiscCondition.of(immediate).name();
            case CONTROL -> throw new AssertionError();
        };
        return args.isEmpty() ? name : name + " " + args;
    }
}
