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
                # PLC 汇编指令速查

                [CPU 选型](plc.md) · [RISC 排水示例](../mi-plc/examples/drain.mrasm) · [CISC II 排水示例](../mi-plc/examples/drain.mcasm) · [CISC III 排水示例](../mi-plc/examples/drain32.mcasm)

                从 `.global main` 和 `main:` 开始，每次扫描用 `HLT` 结束。输入、输出各有 512 个 4 字节槽。第 n 个输入地址是 `0xE000 + 4 × n`，输出是 `0xE800 + 4 × n`。在文件头用 `#@input 0 rig.FLOODED REAL` 和 `#@output 0 drain.RUN BOOL` 绑定示例中的第 0 号槽。

                编码一列用十六进制表示。

                执行费以周期计，取指、数据传输、外设等待和扩展另计。W 为当前位宽，N 为元素数。条件不成立收取指和 1 周期。故障列标出额外检查，所有指令仍受取指权限、保留位、地址范围及预算限制。

                ## RISC

                常用寄存器为 R0–R12，R13 是 SP，R14 是 LR，R15 是 PC。加 .S 更新条件标志，加 .EQ 或 .NE 按相等或不等执行。每条占 4 B，分支数字是相对下一条的字位移。

                """);
        header(out);
        for (var op : RiscOp.values()) row(out, op, op.name(), String.valueOf(op.form.format));
        out.append("""

                ## CISC

                显式后缀保留可选方向和宽度。M 为 r/m 在左，R 为寄存器在左，A 为累加器立即数，I 为寄存器立即数。短跳 .S、长跳 .L 的位移均按字节计。16 位模式用 AX、CX、DX、BX，32 位模式用 EAX、ECX、EDX、EBX。0F 01 的读写助记符分别为 RDCR 和 WRCR。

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
