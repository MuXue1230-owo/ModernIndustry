package io.github.muxue1230.mi.plc.risc;

import io.github.muxue1230.mi.plc.isa.EncodingException;

/** variable 为低 22 位中可变的字段，fixed 为必须置位的字段。 */
public enum RiscForm {
    NONE('A', "", 0, 0),
    MOVE('A', "Rd, Rm [, shift]", 0x3e1ffc, 0),
    ALU('A', "Rd, Rn, Rm [, shift]", 0x3ffffc, 0),
    COMPARE('A', "Rn, Rm [, shift]", 0x01fffc, 1 << 21),
    INTEGER('A', "Rd, Rn, Rm", 0x3ffe00, 0),
    THREE('A', "Rd, Rn, Rm", 0x1ffe00, 0),
    TWO('A', "Rd, Rm", 0x1e1e00, 0),
    TEST('A', "Rn, Rm", 0x01fe00, 0),
    MEMORY('B', "Rd, [Rn, #s13]", 0x1fffff, 0),
    ID('B', "#u13", 0x001fff, 0),
    HALF('C', "Rd, #u16", 0x3ffffc, 0),
    RELATIVE('D', "#s22", 0x3fffff, 0),
    STACK('E', "{reglist}", 0x01fffe, (13 << 18) | (1 << 17));

    public final char format;
    public final String operands;
    public final int variable;
    public final int fixed;

    RiscForm(char format, String operands, int variable, int fixed) {
        this.format = format;
        this.operands = operands;
        this.variable = variable;
        this.fixed = fixed;
    }

    public boolean optionalFlags() { return this == MOVE || this == ALU || this == INTEGER; }

    void validate(int word) {
        if ((word & 0x3fffff & ~variable) != fixed) {
            throw new EncodingException("Invalid " + format + " fields in " + Integer.toHexString(word));
        }
        if (this == STACK && ((word & variable) == 0 || (word & (1 << 14)) != 0)) {
            throw new EncodingException("Stack list must be nonempty and exclude SP");
        }
    }
}
