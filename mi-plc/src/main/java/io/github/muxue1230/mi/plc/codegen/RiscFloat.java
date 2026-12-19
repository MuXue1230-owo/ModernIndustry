package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;

import java.util.Set;

/** R0、R1 传参。比较后使用 MI、EQ 和 PL 判断小于、相等和大于等于。 */
final class RiscFloat {
    private RiscFloat() {}

    static String instruction(Target target, SoftFloat.Op op, Set<SoftFloat.Op> library) {
        if (target.fpu() && op != SoftFloat.Op.FMOD) {
            if (op == SoftFloat.Op.FCMP) return "FCMP R0, R1";
            return op.name() + (op.binary ? " R0, R0, R1" : " R0, R0");
        }
        library.add(op);
        return "BL " + op.symbol() + (op == SoftFloat.Op.FCMP ? "\nMOV.S R0, R0" : "");
    }
}
