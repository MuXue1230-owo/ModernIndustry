package io.github.muxue1230.mi.plc.cisc;

import io.github.muxue1230.mi.plc.isa.EncodingException;

/** 每种操作数格式统一指定 ModR/M 约束与尾部立即数长度，-1 表示随模式取 W。 */
public enum CiscForm {
    NONE("", Mod.NONE, 0),
    REG("rW", Mod.NONE, 0),
    M8("r/m8, r8", Mod.EITHER, 0),
    MW("r/mW, rW", Mod.EITHER, 0),
    R8("r8, r/m8", Mod.EITHER, 0),
    RW("rW, r/mW", Mod.EITHER, 0),
    A8("AL, imm8", Mod.NONE, 1),
    AW("AccW, immW", Mod.NONE, -1),
    I8("r8, imm8", Mod.REGISTER, 1),
    IW("rW, immW", Mod.REGISTER, -1),
    RM("r/mW", Mod.EITHER, 0),
    BIT("r/m8", Mod.EITHER, 0),
    LEA("rW, m", Mod.MEMORY, 0),
    MMIO_READ("r32, m", Mod.MEMORY, 0),
    MMIO_WRITE("m, r32", Mod.MEMORY, 0),
    FLOAT("r32, r/m32", Mod.EITHER, 0),
    FB("m", Mod.MEMORY, 0),
    CONTROL("r32, CRx / CRx, r32", Mod.REGISTER, 0),
    REL8("rel8", Mod.NONE, 1),
    REL16("rel16", Mod.NONE, 2),
    IMM8("imm8", Mod.NONE, 1),
    IMM16("imm16", Mod.NONE, 2),
    CONDITION("cc", Mod.NONE, 1);

    private enum Mod { NONE, EITHER, REGISTER, MEMORY }

    public final String operands;
    private final Mod mod;
    private final int immediate;

    CiscForm(String operands, Mod mod, int immediate) {
        this.operands = operands;
        this.mod = mod;
        this.immediate = immediate;
    }

    public int immediateBytes(int bits) { return immediate < 0 ? bits / 8 : immediate; }
    public boolean hasModRm() { return mod != Mod.NONE; }
    public boolean relative() { return this == REL8 || this == REL16; }
    public boolean byteOperand() { return this == M8 || this == R8 || this == A8 || this == I8 || this == BIT; }

    void validate(int modrm) {
        int reg = modrm >>> 3 & 7;
        int mode = modrm >>> 6;
        if ((mod == Mod.REGISTER && mode != 3) || (mod == Mod.MEMORY && mode == 3)) {
            throw new EncodingException("Invalid addressing mode for " + this);
        }
        if ((this == CONTROL && reg > 3)
                || (reg != 0 && (this == I8 || this == IW || this == RM || this == BIT || this == FB))) {
            throw new EncodingException("Reserved REG field for " + this);
        }
    }
}
