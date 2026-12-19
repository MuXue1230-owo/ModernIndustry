package io.github.muxue1230.mi.plc.cisc;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.isa.EncodingException;
import io.github.muxue1230.mi.plc.link.Encoding;
import io.github.muxue1230.mi.plc.link.Relocation;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static io.github.muxue1230.mi.plc.cisc.CiscForm.*;
import static io.github.muxue1230.mi.plc.link.Relocation.Kind.*;

/** 按编码表选择操作数形式。可以强制方向、宽度和位移长度，默认符号跳转使用长形式。 */
public final class CiscAssembler {
    private static final Pattern ADDRESS = Pattern.compile(
            "([A-Za-z]+)(?:\\+([A-Za-z]+)(?:\\*([1248]))?)?([+-](?:0[xX][0-9a-fA-F]+|[0-9]+))?(?::(8|16))?");

    private final Target target;
    private final CiscOp op;
    private final CiscForm form;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream(7);
    private final List<Relocation> relocations = new ArrayList<>(1);

    private CiscAssembler(Target target, CiscOp op) {
        this.target = target;
        this.op = op;
        form = op.form();
    }

    public static Encoding encode(Target target, String line) {
        if (target.isa() != Target.Isa.CISC) throw new EncodingException("Expected CISC target");
        String[] parts = line.strip().split("\\s+", 2);
        String mnemonic = parts[0].toUpperCase(Locale.ROOT);
        String rest = parts.length == 2 ? parts[1].strip() : "";
        if (mnemonic.equals("REP")) {
            mnemonic = "REP " + rest.toUpperCase(Locale.ROOT);
            rest = "";
        }
        if (mnemonic.equals("JZ")) mnemonic = "JE";
        if (mnemonic.equals("JNZ")) mnemonic = "JNE";
        String[] args = rest.isEmpty() ? new String[0] : rest.split("\\s*,\\s*", -1);
        List<CiscOp> candidates = CiscOp.named(mnemonic);
        if (candidates.isEmpty()) throw new EncodingException("Unknown CISC mnemonic " + mnemonic);
        String error = "Invalid operands";
        for (CiscOp candidate : candidates) {
            if (candidate.form() == REL8 && candidates.size() > 1 && args.length == 1 && symbol(args[0])) {
                continue;
            }
            try {
                return new CiscAssembler(target, candidate).emit(mnemonic, args);
            } catch (IllegalArgumentException ex) {
                error = ex.getMessage();
            }
        }
        throw new EncodingException(mnemonic + " " + error);
    }

    private static boolean symbol(String value) {
        return Relocation.validName(value) && !CiscRegisters.isRegister(value);
    }

    private Encoding emit(String mnemonic, String[] args) {
        if (op.needsFpu() && !target.fpu()) throw new EncodingException("FPU required");
        if (op.code() > 255) out.write(op.code() >>> 8);
        out.write(op.code());
        int count = switch (form) {
            case NONE -> 0;
            case REG, RM, BIT, FB, REL8, REL16, IMM8, IMM16, CONDITION -> 1;
            default -> 2;
        };
        if (args.length != count) throw new EncodingException("Expected " + count + " operands");
        int width = form.immediateBytes(target.bits());
        switch (form) {
            case NONE -> { }
            case REG -> {
                if ((op.code() & 7) != register(args[0])) throw new EncodingException("Register mismatch");
            }
            case MW, M8, MMIO_WRITE -> rm(register(args[1]), args[0]);
            case RW, R8, MMIO_READ, FLOAT, LEA -> rm(register(args[0]), args[1]);
            case RM, BIT, FB -> rm(0, args[0]);
            case A8, AW, I8, IW -> {
                int dest = register(args[0]);
                if (form == A8 || form == AW) {
                    if (dest != 0) throw new EncodingException("Accumulator required");
                } else out.write(0xc0 | dest);
                if (symbol(args[1])) {
                    if (width == 1) throw new EncodingException("Address does not fit byte");
                    relocation(width == 2 ? C_IMM16 : C_IMM32, args[1]);
                } else number(args[1], width, -(1L << (width * 8 - 1)), (1L << (width * 8)) - 1);
            }
            case IMM8, IMM16 -> number(args[0], width, 0, (1 << (width * 8)) - 1);
            case REL8, REL16 -> {
                if (symbol(args[0])) relocation(width == 1 ? C_REL8 : C_REL16, args[0]);
                else signed(args[0], width);
            }
            case CONDITION -> out.write(CiscCondition.valueOf(args[0].toUpperCase(Locale.ROOT)).ordinal());
            case CONTROL -> {
                boolean write = mnemonic.equals("WRCR");
                String cr = args[write ? 0 : 1].toUpperCase(Locale.ROOT);
                int field = switch (cr) {
                    case "CR0" -> 0;
                    case "CR_LIMIT" -> 1;
                    default -> throw new EncodingException("Invalid control register");
                };
                out.write(0xc0 | (write ? 16 : 0) | field << 3 | register(args[write ? 1 : 0]));
            }
        }
        if (out.size() > 7) throw new EncodingException("CISC length exceeds seven bytes");
        byte[] bytes = out.toByteArray();
        var decoded = CiscInstruction.decode(target, bytes, 0);
        if (decoded.length() != bytes.length || !decoded.op().equals(op)) throw new EncodingException("Operand length");
        return new Encoding(bytes, relocations);
    }

    private int register(String operand) {
        int bits = switch (form) {
            case MMIO_READ, MMIO_WRITE, FLOAT, CONTROL -> 32;
            default -> target.bits();
        };
        return CiscRegisters.parse(operand, bits, form.byteOperand());
    }

    private void rm(int reg, String operand) {
        if (!operand.startsWith("[") || !operand.endsWith("]")) {
            out.write(0xc0 | reg << 3 | register(operand));
            return;
        }
        String raw = operand.substring(1, operand.length() - 1).replaceAll("\\s+", "");
        boolean sib = raw.regionMatches(true, 0, "SIB:", 0, 4);
        if (sib) raw = raw.substring(4);
        var m = ADDRESS.matcher(raw);
        int addrBits = target.bits() == 32 ? 32 : 16;
        if (!m.matches() || !CiscRegisters.isRegister(m.group(1))) {
            if (sib) throw new EncodingException("SIB requires base register");
            out.write(reg << 3 | 5);
            int width = addrBits == 32 ? 3 : 2;
            if (symbol(raw)) relocation(width == 3 ? C_ABS24 : C_ABS16, raw);
            else number(raw, width, 0, target.addressLimit());
            return;
        }
        int base = CiscRegisters.parse(m.group(1), addrBits, false);
        int index = 4, scale = 0;
        if (m.group(2) != null) {
            index = CiscRegisters.parse(m.group(2), addrBits, false);
            if (index == 4) throw new EncodingException("Stack pointer cannot be SIB index");
            if (m.group(3) != null) scale = Integer.numberOfTrailingZeros(Integer.parseInt(m.group(3)));
        }
        sib |= base == 4 || index != 4;
        long displacement = m.group(4) == null ? 0 : parseNumber(m.group(4));
        int mode;
        if (m.group(5) != null) mode = Integer.parseInt(m.group(5)) / 8;
        else if (displacement == 0 && (base != 5 || sib)) mode = 0;
        else mode = displacement >= -128 && displacement <= 127 ? 1 : 2;
        out.write(mode << 6 | reg << 3 | (sib ? 4 : base));
        if (sib) out.write(scale << 6 | index << 3 | base);
        if (mode != 0) signed(Long.toString(displacement), mode);
    }

    private void relocation(Relocation.Kind kind, String name) {
        relocations.add(new Relocation(out.size(), kind, name, 0));
        for (int i = 0; i < kind.bytes; i++) out.write(0);
    }

    private void signed(String raw, int bytes) {
        long limit = 1L << (bytes * 8 - 1);
        number(raw, bytes, -limit, limit - 1);
    }

    private static long parseNumber(String raw) {
        boolean negative = raw.startsWith("-");
        String digits = negative || raw.startsWith("+") ? raw.substring(1) : raw;
        if (digits.startsWith("-") || digits.startsWith("+")) throw new EncodingException("Invalid sign");
        long n = digits.startsWith("0x") || digits.startsWith("0X")
                ? Long.parseLong(digits.substring(2), 16) : Long.parseLong(digits, 10);
        return negative ? -n : n;
    }

    private void number(String raw, int bytes, long min, long max) {
        long n = parseNumber(raw);
        if (n < min || n > max) throw new EncodingException("Out of range " + raw);
        for (int i = 0; i < bytes; i++) out.write((int) (n >>> (8 * i)));
    }
}
