package io.github.muxue1230.mi.plc.cpu;

import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;

/** 两套执行器共用的位运算。标志写掩码、进借位极性和子寄存器语义由各自 ISA 决定。 */
final class Arithmetic {
    static final int N = 1, Z = 2, C = 4, V = 8, P = 16, RLO = 32, I = 64;
    static final int NZ = N | Z, NZCV = NZ | C | V, SZPCO = NZCV | P;

    // The ALU hands two 32-bit values to the instruction. Keep both in a primitive even when
    // the JVM cannot inline a large opcode switch. Negative results must not extend into flags.
    private static long result(int value, int flags) { return (long) flags << 32 | Integer.toUnsignedLong(value); }
    static int value(long result) { return (int) result; }
    static int flags(long result) { return (int) (result >>> 32); }

    private Arithmetic() {}

    static int low(int n, int bits) { return n & (-1 >>> (32 - bits)); }
    static int signed(int n, int bits) { return n << (32 - bits) >> (32 - bits); }
    static long unsigned(int n, int bits) { return Integer.toUnsignedLong(low(n, bits)); }

    static int nzp(int n, int bits) {
        int value = low(n, bits);
        return (value == 0 ? Z : 0) | (signed(value, bits) < 0 ? N : 0)
                | ((Integer.bitCount(value & 255) & 1) == 0 ? P : 0);
    }

    // Unshifted MOV.S uses the full register and preserves the old C and V.
    static long moveFlags(int value, long previous) {
        return result(value, (nzp(value, 32) & NZ) | (flags(previous) & (C | V)));
    }

    static long increment(int value, int bits, boolean add, long previous) {
        long result = add ? add(value, 1, 0, bits) : subtract(value, 1, 0, bits, false);
        return result(value(result), (flags(result) & ~C) | (flags(previous) & C));
    }

    static long logic(int value, int bits) { return result(low(value, bits), nzp(value, bits)); }

    // Full-width block templates have no truncation, carry-in or borrow-in.
    // Shift the sign, bit 32 of the wide result and signed overflow directly
    // into N (bit 0), C (bit 2) and V (bit 3), even before host inlining.
    private static int nzp32(int value) {
        return (value >>> 31) | (value == 0 ? Z : 0) | ((~Integer.bitCount(value & 255) & 1) << 4);
    }

    static long add32(int a, int b) {
        long sum = Integer.toUnsignedLong(a) + Integer.toUnsignedLong(b);
        int value = (int) sum;
        int carry = (int) (sum >>> 30) & C;
        int overflow = (~(a ^ b) & (a ^ value)) >>> 28 & V;
        return result(value, nzp32(value) | carry | overflow);
    }

    static long subtract32(int a, int b, boolean risc) {
        long delta = Integer.toUnsignedLong(a) - Integer.toUnsignedLong(b);
        int value = (int) delta;
        int carry = ((int) (delta >>> 30) & C) ^ (risc ? C : 0);
        int overflow = ((a ^ b) & (a ^ value)) >>> 28 & V;
        return result(value, nzp32(value) | carry | overflow);
    }

    static long logic32(int value) { return result(value, nzp32(value)); }

    static long increment32(int value, boolean add, long previous) {
        int n = value + (add ? 1 : -1);
        int overflow = (add ? value == Integer.MAX_VALUE : value == Integer.MIN_VALUE) ? V : 0;
        return result(n, nzp32(n) | overflow | (flags(previous) & C));
    }

    static long add(int a, int b, int carry, int bits) {
        long sum = unsigned(a, bits) + unsigned(b, bits) + carry;
        int value = low((int) sum, bits);
        boolean overflow = (~(a ^ b) & (a ^ value) & (1 << (bits - 1))) != 0;
        return result(value, nzp(value, bits) | (sum >>> bits != 0 ? C : 0) | (overflow ? V : 0));
    }

    static long subtract(int a, int b, int borrow, int bits, boolean risc) {
        long delta = unsigned(a, bits) - unsigned(b, bits) - borrow;
        int value = low((int) delta, bits);
        boolean overflow = ((a ^ b) & (a ^ value) & (1 << (bits - 1))) != 0;
        return result(value, nzp(value, bits) | ((delta < 0) != risc ? C : 0) | (overflow ? V : 0));
    }

    static long divide(int a, int b, int bits, boolean signed) {
        if (low(b, bits) == 0) throw new CpuFault.Stop(FAULT_DIVIDE_BY_ZERO);
        return logic(signed ? signed(a, bits) / signed(b, bits) :
                Integer.divideUnsigned(low(a, bits), low(b, bits)), bits);
    }

    /** kind 0..3 对应 LSL、LSR、ASR、ROR。零移位保留原进位。 */
    static long shift(int raw, int kind, int amount, int bits, boolean previousCarry) {
        int count = amount & 31;
        long x = unsigned(raw, bits);
        boolean carry = previousCarry;
        int value = (int) x;
        if (count != 0) {
            switch (kind) {
                case 0 -> {
                    carry = count <= bits && ((x >>> (bits - count)) & 1) != 0;
                    value = low((int) (x << count), bits);
                }
                case 1 -> {
                    carry = ((x >>> (count - 1)) & 1) != 0;
                    value = (int) (x >>> count);
                }
                case 2 -> {
                    int signed = signed(raw, bits);
                    carry = ((signed >> (count - 1)) & 1) != 0;
                    value = low(signed >> count, bits);
                }
                case 3 -> {
                    int n = count % bits;
                    value = low((int) ((x >>> n) | (x << (bits - n))), bits);
                    carry = signed(value, bits) < 0;
                }
                default -> throw new IllegalArgumentException("Invalid shift");
            }
        }
        return result(value, nzp(value, bits) | (carry ? C : 0));
    }

    static float finite(int bits) {
        return checked(Float.intBitsToFloat(bits));
    }

    static float checked(float value) {
        if (!Float.isFinite(value)) throw new CpuFault.Stop(FAULT_NON_FINITE);
        return value;
    }

    static int bits(float value) {
        return Float.floatToRawIntBits(checked(value));
    }

    static int floating(String op, int left, int right) {
        if (op.equals("I2F")) return bits((float) right);
        float b = finite(right);
        return switch (op) {
            case "FADD" -> bits(finite(left) + b);
            case "FSUB" -> bits(finite(left) - b);
            case "FMUL" -> bits(finite(left) * b);
            case "FDIV" -> {
                if (b == 0.0f) throw new CpuFault.Stop(FAULT_DIVIDE_BY_ZERO);
                yield bits(finite(left) / b);
            }
            case "FSQRT" -> bits((float) StrictMath.sqrt(b));
            case "FROUND" -> bits((float) StrictMath.rint(b));
            case "F2I" -> {
                if (b < -0x1p31f || b >= 0x1p31f) throw new CpuFault.Stop(FAULT_CONVERSION);
                yield (int) b;
            }
            default -> throw new CpuFault.Stop(FAULT_ILLEGAL_INSTRUCTION);
        };
    }

    // Negative means that the block must stop before the operation. Tier 0
    // owns the precise fault and its original instruction and memory costs.
    static int tryAddress(int base, int offset, boolean subtract) {
        if (((base | offset) & 0xff000000) != 0) return -1;
        int result = subtract ? base - offset : base + offset;
        return (result & 0xff000000) == 0 ? result : -1;
    }

    static int tryCompare(int x, int y, boolean risc) {
        float a = Float.intBitsToFloat(x), b = Float.intBitsToFloat(y);
        return Float.isFinite(a) && Float.isFinite(b) ? compare(a, b, risc) : -1;
    }

    static int compareFloat(int x, int y, boolean risc) {
        return compare(finite(x), finite(y), risc);
    }

    private static int compare(float a, float b, boolean risc) {
        if (risc) return a < b ? N : a == b ? Z | C : C;
        return a < b ? N | C : a == b ? Z : 0;
    }
}
