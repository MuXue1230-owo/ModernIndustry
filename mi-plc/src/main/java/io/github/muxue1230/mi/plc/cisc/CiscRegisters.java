package io.github.muxue1230.mi.plc.cisc;

import io.github.muxue1230.mi.plc.isa.EncodingException;

/** 显式 r8 使用高字节别名，Mode 0 的 rW 使用所有容器的低字节。 */
public final class CiscRegisters {
    private CiscRegisters() {}

    private static final String[] FULL = {"EAX", "ECX", "EDX", "EBX", "ESP", "EBP", "ESI", "EDI"};
    private static final String[] WORD = {"AX", "CX", "DX", "BX", "SP", "BP", "SI", "DI"};
    private static final String[] LOW = {"AL", "CL", "DL", "BL", "SPL", "BPL", "SIL", "DIL"};
    private static final String[] BYTE = {"AL", "CL", "DL", "BL", "AH", "CH", "DH", "BH"};

    public static String name(int reg, int bits, boolean explicitByte) {
        if (explicitByte) return BYTE[reg];
        return switch (bits) {
            case 8 -> LOW[reg];
            case 16 -> WORD[reg];
            case 32 -> FULL[reg];
            default -> throw new EncodingException("Invalid mode " + bits);
        };
    }

    static int parse(String raw, int bits, boolean explicitByte) {
        for (int i = 0; i < 8; i++) if (name(i, bits, explicitByte).equalsIgnoreCase(raw)) return i;
        throw new EncodingException("Invalid register " + raw);
    }

    static boolean isRegister(String raw) {
        for (int i = 0; i < 8; i++) {
            if (FULL[i].equalsIgnoreCase(raw) || WORD[i].equalsIgnoreCase(raw)
                    || LOW[i].equalsIgnoreCase(raw) || BYTE[i].equalsIgnoreCase(raw)) return true;
        }
        return false;
    }
}
