package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.Linker;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 不依赖 FPU 的原生工业函数。冷启动与链接器共用同一份只读符号表。 */
public final class MaskRom {
    private static final Map<Integer, Linker.MaskCode> CACHE = new ConcurrentHashMap<>();

    private MaskRom() {}

    public static Linker.MaskCode code(Target target) {
        if (target.isa() != Target.Isa.RISC) throw new IllegalArgumentException("RISC only");
        return CACHE.computeIfAbsent(target.bits(), MaskRom::assemble);
    }

    private static Linker.MaskCode assemble(int bits) {
        var target = new Target(Target.Isa.RISC, bits, false);
        var text = new StringBuilder();
        try (var in = MaskRom.class.getResourceAsStream("industrial.mrasm")) {
            if (in == null) throw new IllegalStateException("Missing industrial.mrasm");
            text.append(new String(in.readAllBytes(), StandardCharsets.UTF_8)).append('\n');
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        arithmetic(text, bits, true);
        arithmetic(text, bits, false);
        compare(text, bits, true);
        compare(text, bits, false);
        text.append("""
                less: MOV R0, #-1
                RET
                greater: MOV R0, #1
                RET
                """);
        return Linker.linkMask(Assembler.assemble(target, "industrial.mrasm", text.toString()), "mi_trigp");
    }

    /** 从小端低字向上进位。MOV 和 STR 不改标志，栈上的一个字保存已拼接的结果。 */
    private static void arithmetic(StringBuilder out, int bits, boolean add) {
        String first = add ? "ADD" : "SUB";
        out.append(add ? "mi_add32:\n" : "mi_sub32:\n");
        if (bits == 32) {
            out.append(first).append(" R0, R0, R1\nRET\n");
            return;
        }
        out.append("PUSH {R0}\n");
        for (int shift = 0; shift < 32; shift += bits) {
            out.append("MOV R2, R0, LSR #").append(shift).append('\n');
            out.append("MOV R3, R1, LSR #").append(shift).append('\n');
            out.append(shift == 0 ? first : add ? "ADC" : "SBC").append(".S R2, R2, R3\n");
            out.append(bits == 8 ? "STRB" : "STRH").append(" R2, [SP, #").append(shift / 8).append("]\n");
        }
        out.append("POP {R0}\nRET\n");
    }

    /** 高字先比较，只有有符号比较的最高字按补码解释。 */
    private static void compare(StringBuilder out, int bits, boolean signed) {
        out.append(signed ? "mi_cmp32:\n" : "mi_ucmp32:\n");
        for (int shift = 32 - bits; shift >= 0; shift -= bits) {
            if (shift != 0) {
                out.append("MOV R2, R0, LSR #").append(shift).append('\n');
                out.append("MOV R3, R1, LSR #").append(shift).append("\nCMP R2, R3\n");
            } else out.append("CMP R0, R1\n");
            out.append(signed && shift == 32 - bits ? "BLT less\nBGT greater\n" : "BCC less\nBHI greater\n");
        }
        out.append("MOV R0, #0\nRET\n");
    }
}
