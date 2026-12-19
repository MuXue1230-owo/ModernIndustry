package io.github.muxue1230.mi.plc.isa;

import io.github.muxue1230.mi.plc.cisc.CiscOp;
import io.github.muxue1230.mi.plc.risc.RiscOp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;

/** 文档和运行时使用相同的编码表。输出不包含时间、目录或默认区域设置。 */
public final class InstructionManual {
    private InstructionManual() {}

    public static String markdown() {
        var out = new StringBuilder("""
                # MI 指令编码与执行费

                本页由 `:mi-plc:generatePlcIsa` 从汇编和解码表生成。编码按十六进制书写。参见[操作数与标志](plc-isa-v1.md)和[物理地址及周期组成](plc-v1.4-reference.md)。

                执行费以周期计，取指、数据传输、外设等待和扩展另计。W 为当前位宽，N 为元素数。条件不成立收取指和 1 周期。故障列标出额外检查，所有指令仍受取指权限、保留位、地址范围及预算限制。

                ## RISC

                S 表示仅在 .S 时更新。每条占 4 B，分支数字是相对下一条的字位移。

                """);
        header(out);
        for (var op : RiscOp.values()) row(out, op, op.name(), String.valueOf(op.form.format));
        out.append("""

                ## CISC

                显式后缀保留可选方向和宽度。M 为 r/m 在左，R 为寄存器在左，A 为累加器立即数，I 为寄存器立即数。短跳 .S、长跳 .L 的位移均按字节计。低模式 rW 和显式 r8 的别名按开发约定选择。0F 01 的读写助记符分别为 RDCR 和 WRCR。

                """);
        header(out);
        CiscOp.all().stream().sorted(Comparator.comparingInt(CiscOp::code)).forEach(op ->
                row(out, op, op.spelling(), op.form().name()));
        return out.toString();
    }

    private static void header(StringBuilder out) {
        out.append("| 编码 | 助记符 | 格式 | 操作数 | 标志 | 执行费 | 额外检查 |\n")
                .append("|---|---|---|---|---|---|---|\n");
    }

    private static void row(StringBuilder out, InstructionSpec op, String spelling, String format) {
        String code = String.format(Locale.ROOT, op.code() > 255 ? "%04X" : "%02X", op.code());
        out.append("| ").append(code).append(" | ").append(spelling).append(" | ").append(format)
                .append(" | ").append(op.operands()).append(" | ").append(op.flags())
                .append(" | ").append(op.fee().formula()).append(" | ").append(op.traps()).append(" |\n");
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected output path");
        Files.writeString(Path.of(args[0]), markdown());
    }
}
