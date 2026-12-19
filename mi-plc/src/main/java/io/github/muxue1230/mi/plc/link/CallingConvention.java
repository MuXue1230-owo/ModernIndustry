package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.plc.Target;

import java.util.List;

/** 内部 ABI。寄存器使用各架构的编码编号，-1 表示返回地址入栈。 */
public record CallingConvention(List<Integer> arguments, int result, List<Integer> callerSaved,
                                List<Integer> calleeSaved, int sp, int linkRegister, int slotBytes) {
    public CallingConvention {
        arguments = List.copyOf(arguments);
        callerSaved = List.copyOf(callerSaved);
        calleeSaved = List.copyOf(calleeSaved);
    }

    public static CallingConvention forTarget(Target target) {
        return switch (target.isa()) {
            case RISC -> new CallingConvention(List.of(0, 1, 2, 3), 0, List.of(0, 1, 2, 3, 12),
                    List.of(4, 5, 6, 7, 8, 9, 10, 11), 13, 14, 4);
            case CISC -> new CallingConvention(List.of(), 0, List.of(0, 1, 2),
                    List.of(3, 6, 7, 5), 4, -1, target.stackBytes());
        };
    }

    public int returnBytes() { return linkRegister == -1 ? slotBytes : 0; }

    /** 按调用方从右向左压入的顺序，在被调方入口以 SP 为基准定位参数。 */
    public int stackOffset(int index) {
        if (index < arguments.size()) throw new IllegalArgumentException("Not a stack argument");
        return Math.addExact(returnBytes(), Math.multiplyExact(index - arguments.size(), slotBytes));
    }
}
