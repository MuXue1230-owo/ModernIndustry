package io.github.muxue1230.mi.plc.risc;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.isa.EncodingException;
import io.github.muxue1230.mi.plc.link.Encoding;
import io.github.muxue1230.mi.plc.link.Relocation;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static io.github.muxue1230.mi.plc.link.Relocation.Kind.*;
import static io.github.muxue1230.mi.plc.risc.RiscOp.*;

/** MI-RISC 单行汇编，指令语法与 CISC 隔离。 */
public final class RiscAssembler {
    private RiscAssembler() {}

    public static Encoding encode(Target target, String line) {
        if (target.isa() != Target.Isa.RISC) throw new EncodingException("Expected RISC target");
        String[] parts = line.strip().split("\\s+", 2);
        String[] suffixes = parts[0].toUpperCase(Locale.ROOT).split("\\.", -1);
        String name = suffixes[0];
        String args = parts.length == 1 ? "" : parts[1];
        boolean flags = false;
        RiscCondition condition = null;
        if (name.matches("BL?[A-Z]{2}") && !name.equals("BIC")) {
            condition = RiscCondition.valueOf(name.substring(name.length() - 2));
            name = name.substring(0, name.length() - 2);
        }
        for (int i = 1; i < suffixes.length; i++) {
            if (suffixes[i].equals("S") && !flags) flags = true;
            else if (condition == null) condition = RiscCondition.valueOf(suffixes[i]);
            else throw new EncodingException("Duplicate or invalid suffix");
        }
        if (condition == null) condition = RiscCondition.AL;
        if (name.equals("RET")) {
            if (!args.isEmpty() || flags) throw new EncodingException("RET takes no operands or S bit");
            name = "MOV";
            args = "PC, LR";
        }
        RiscOp op = RiscOp.valueOf(name);
        if (op.needsFpu() && !target.fpu()) throw new EncodingException("FPU required for " + op);
        if (flags && !op.form.optionalFlags()) throw new EncodingException("No S bit for " + op);
        int prefix = condition.ordinal() << 28;
        int word = prefix | op.code() << 22 | op.form.fixed | (flags ? 1 << 21 : 0);
        String[] a = args.isEmpty() ? new String[0] : args.split("\\s*,\\s*", -1);
        if (op == MOV && a.length == 2 && a[1].startsWith("#")) {
            if (flags) throw new EncodingException("MOV immediate cannot update flags");
            return load(prefix, register(a[0]), a[1]);
        }
        if (op.form == RiscForm.COMPARE && a.length >= 2 && a[1].startsWith("#")) {
            if (a.length != 3) throw new EncodingException("Immediate comparison requires an explicit scratch register");
            int rn = register(a[0]), scratch = register(a[2]);
            if (rn == scratch || scratch > 12) throw new EncodingException("Unsafe scratch register");
            Encoding preload = load(prefix, scratch, a[1]);
            byte[] out = Arrays.copyOf(preload.bytes(), 12);
            int last = word | rn << 13 | scratch << 9;
            System.arraycopy(new RiscWord(last).bytes(), 0, out, 8, 4);
            return new Encoding(out, preload.relocations());
        }
        switch (op.form) {
            case NONE -> arity(a, 0);
            case MOVE, TWO -> {
                word |= shift(a, 2, op.form == RiscForm.MOVE);
                word |= register(a[0]) << 17 | register(a[1]) << 9;
            }
            case ALU, THREE, INTEGER -> {
                word |= shift(a, 3, op.form == RiscForm.ALU);
                word |= register(a[0]) << 17 | register(a[1]) << 13 | register(a[2]) << 9;
            }
            case COMPARE, TEST -> {
                word |= shift(a, 2, op.form == RiscForm.COMPARE);
                word |= register(a[0]) << 13 | register(a[1]) << 9;
            }
            case MEMORY -> {
                if ((a.length != 2 && a.length != 3) || !a[1].startsWith("[") || !args.endsWith("]")) {
                    throw new EncodingException("Expected Rd, [Rn, #offset]");
                }
                a[a.length - 1] = a[a.length - 1].substring(0, a[a.length - 1].length() - 1).strip();
                word |= register(a[0]) << 17 | register(a[1].substring(1).strip()) << 13;
                if (a.length == 3) word |= immediate(a[2], -4096, 4095) & 0x1fff;
            }
            case ID -> {
                arity(a, 1);
                word |= immediate(a[0], 0, 8191);
            }
            case HALF -> {
                arity(a, 2);
                word |= register(a[0]) << 18 | immediate(a[1], 0, 65535) << 2;
            }
            case RELATIVE -> {
                arity(a, 1);
                if (Relocation.validName(a[0])) {
                    return new Encoding(new RiscWord(word).bytes(), List.of(new Relocation(0, R_BRANCH22, a[0], 0)));
                }
                word |= immediate(a[0], -2097152, 2097151) & 0x3fffff;
            }
            case STACK -> {
                if (!args.startsWith("{") || !args.endsWith("}")) throw new EncodingException("Expected register list");
                int mask = 0;
                for (String raw : args.substring(1, args.length() - 1).split(",", -1)) {
                    int bit = 1 << register(raw.strip());
                    if ((mask & bit) != 0) throw new EncodingException("Repeated register");
                    mask |= bit;
                }
                word |= mask << 1;
            }
        }
        return new Encoding(new RiscWord(word).bytes());
    }

    private static Encoding load(int prefix, int rd, String raw) {
        if (rd > 12) throw new EncodingException("Use R0–R12 for a two-instruction load");
        String name = raw.substring(1);
        boolean symbolic = Relocation.validName(name);
        int n = symbolic ? 0 : immediate(raw, Integer.MIN_VALUE, 0xffffffffL);
        int base = prefix | rd << 18;
        var code = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(base | MOVW.code() << 22 | (n & 65535) << 2)
                .putInt(base | MOVT.code() << 22 | n >>> 16 << 2);
        return new Encoding(code.array(), symbolic ? List.of(new Relocation(0, R_LO16, name, 0),
                new Relocation(4, R_HI16, name, 0)) : List.of());
    }

    private static void arity(String[] a, int expected) {
        if (a.length != expected) throw new EncodingException("Expected " + expected + " operands");
    }

    private static int shift(String[] a, int n, boolean allowed) {
        if (allowed && a.length == n + 1) {
            String[] fields = a[n].split("\\s+");
            if (fields.length != 2) throw new EncodingException("Invalid shift operand");
            var shift = RiscWord.Shift.valueOf(fields[0].toUpperCase(Locale.ROOT));
            return shift.ordinal() << 7 | immediate(fields[1], 0, 31) << 2;
        }
        arity(a, n);
        return 0;
    }

    private static int register(String raw) {
        String value = raw.toUpperCase(Locale.ROOT);
        return switch (value) {
            case "SP" -> 13;
            case "LR" -> 14;
            case "PC" -> 15;
            default -> {
                if (!value.matches("R([0-9]|1[0-5])")) throw new EncodingException("Invalid register " + raw);
                yield Integer.parseInt(value.substring(1));
            }
        };
    }

    private static int immediate(String raw, long min, long max) {
        if (!raw.startsWith("#")) throw new EncodingException("Missing # in " + raw);
        String value = raw.substring(1);
        long n = value.startsWith("0x") || value.startsWith("0X")
                ? Long.parseLong(value.substring(2), 16) : Long.parseLong(value, 10);
        if (n < min || n > max) throw new EncodingException("Immediate out of range " + raw);
        return (int) n;
    }
}
