package io.github.muxue1230.mi.plc.isa;

/** 汇编、解码、费用覆盖和手册共用的指令描述。操作码包含前缀，按书写次序排列。 */
public interface InstructionSpec {
    int code();
    String mnemonic();
    String operands();
    String flags();
    String traps();
    Fee fee();
}
