package io.github.muxue1230.mi.plc.risc;

import io.github.muxue1230.mi.plc.isa.EncodingException;
import io.github.muxue1230.mi.plc.isa.Fee;
import io.github.muxue1230.mi.plc.isa.InstructionSpec;

import static io.github.muxue1230.mi.plc.isa.Fee.*;
import static io.github.muxue1230.mi.plc.risc.RiscForm.*;

/** 首版 RISC 编码表。保留项在索引中为空。 */
public enum RiscOp implements InstructionSpec {
    NOP(0x00, NONE, ONE),
    MOV(0x01, MOVE, ONE, "S:NZC"),
    MVN(0x02, MOVE, ONE, "S:NZC"),
    ADD(0x03, ALU, ONE, "S:NZCV"),
    ADC(0x04, ALU, ONE, "S:NZCV"),
    SUB(0x05, ALU, ONE, "S:NZCV"),
    SBC(0x06, ALU, ONE, "S:NZCV"),
    AND(0x07, ALU, ONE, "S:NZC"),
    ORR(0x08, ALU, ONE, "S:NZC"),
    EOR(0x09, ALU, ONE, "S:NZC"),
    BIC(0x0a, ALU, ONE, "S:NZC"),
    CMP(0x0b, COMPARE, ONE, "NZCV"),
    CMN(0x0c, COMPARE, ONE, "NZCV"),
    TST(0x0d, COMPARE, ONE, "NZC"),
    TEQ(0x0e, COMPARE, ONE, "NZC"),
    MUL(0x0f, INTEGER, Fee.MUL, "S:NZ"),
    SDIV(0x10, INTEGER, DIV, "S:NZ", "divide"),
    UDIV(0x11, INTEGER, DIV, "S:NZ", "divide"),
    LSL(0x12, INTEGER, ONE, "S:NZC"),
    LSR(0x13, INTEGER, ONE, "S:NZC"),
    ASR(0x14, INTEGER, ONE, "S:NZC"),
    ROR(0x15, INTEGER, ONE, "S:NZC"),
    LDRB(0x16, MEMORY, ONE),
    LDRSB(0x17, MEMORY, ONE),
    LDRH(0x18, MEMORY, ONE),
    LDRSH(0x19, MEMORY, ONE),
    LDR(0x1a, MEMORY, ONE),
    STRB(0x1b, MEMORY, ONE),
    STRH(0x1c, MEMORY, ONE),
    STR(0x1d, MEMORY, ONE),
    MOVW(0x1e, HALF, ONE),
    MOVT(0x1f, HALF, ONE),
    B(0x20, RELATIVE, BRANCH),
    BL(0x21, RELATIVE, Fee.TWO),
    PUSH(0x22, STACK, Fee.TWO),
    POP(0x23, STACK, Fee.TWO),
    SVC(0x24, ID, FOUR, "—", "service"),
    TRAP(0x25, ID, FOUR, "—", "trap"),
    WFI(0x26, NONE, ONE),
    HLT(0x27, NONE, ONE),
    FADD(0x28, THREE, FOUR, "—", "fpu"),
    FSUB(0x29, THREE, FOUR, "—", "fpu"),
    FMUL(0x2a, THREE, FIVE, "—", "fpu"),
    FDIV(0x2b, THREE, TWELVE, "—", "fpu"),
    FSQRT(0x2c, RiscForm.TWO, SIXTEEN, "—", "fpu"),
    FCMP(0x2d, TEST, FOUR, "NZCV", "fpu"),
    I2F(0x2e, RiscForm.TWO, FOUR, "—", "fpu"),
    F2I(0x2f, RiscForm.TWO, FOUR, "—", "fpu"),
    FROUND(0x30, RiscForm.TWO, FOUR, "—", "fpu"),
    IRET(0x31, NONE, FOUR, "restore", "irq"),
    ADDA(0x32, THREE, ONE, "—", "address"),
    SUBA(0x33, THREE, ONE, "—", "address"),
    PROBE(0x3f, ID, ZERO);

    private final int code;
    public final RiscForm form;
    private final Fee fee;
    private final String flags;
    private final String traps;

    RiscOp(int code, RiscForm form, Fee fee) { this(code, form, fee, "—"); }

    RiscOp(int code, RiscForm form, Fee fee, String flags) {
        this(code, form, fee, flags, switch (form) {
            case MEMORY, RELATIVE -> "address";
            case STACK -> "stack";
            default -> "—";
        });
    }

    RiscOp(int code, RiscForm form, Fee fee, String flags, String traps) {
        this.code = code;
        this.form = form;
        this.fee = fee;
        this.flags = flags;
        this.traps = traps;
    }

    public int code() { return code; }
    public String mnemonic() { return name(); }
    public String operands() { return form.operands; }
    public String flags() { return flags; }
    public String traps() { return traps; }
    public Fee fee() { return fee; }
    public boolean needsFpu() { return code >= 0x28 && code <= 0x30; }

    private static final RiscOp[] BY_CODE = new RiscOp[64];
    static {
        for (RiscOp op : values()) {
            if (BY_CODE[op.code] != null) throw new ExceptionInInitializerError("Duplicate RISC opcode");
            BY_CODE[op.code] = op;
        }
    }

    public static RiscOp fromWord(int word) {
        int code = word >>> 22 & 63;
        RiscOp op = BY_CODE[code];
        if (op == null) throw new EncodingException("Unassigned RISC opcode " + code);
        return op;
    }
}
