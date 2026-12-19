package io.github.muxue1230.mi.plc.cpu;

import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;

/** 两套执行器共用的位运算。标志写掩码、进借位极性和子寄存器语义由各自 ISA 决定。 */
final class Arithmetic {
    static final int N = 1, Z = 2, C = 4, V = 8, P = 16, RLO = 32, I = 64;
    static final int NZ = N | Z, NZCV = NZ | C | V, SZPCO = NZCV | P;

    record Result(int value, int flags) {}

    private Arithmetic() {}

    static int low(int n, int bits) { return n & (-1 >>> (32 - bits)); }
    static int signed(int n, int bits) { return n << (32 - bits) >> (32 - bits); }
    static long unsigned(int n, int bits) { return Integer.toUnsignedLong(low(n, bits)); }

    static int nzp(int n, int bits) {
        int value = low(n, bits);
        return (value == 0 ? Z : 0) | (signed(value, bits) < 0 ? N : 0)
                | ((Integer.bitCount(value & 255) & 1) == 0 ? P : 0);
    }

    static Result logic(int value, int bits) { return new Result(low(value, bits), nzp(value, bits)); }

    static Result add(int a, int b, int carry, int bits) {
        long sum = unsigned(a, bits) + unsigned(b, bits) + carry;
        int value = low((int) sum, bits);
        boolean overflow = (~(a ^ b) & (a ^ value) & (1 << (bits - 1))) != 0;
        return new Result(value, nzp(value, bits) | (sum >>> bits != 0 ? C : 0) | (overflow ? V : 0));
    }

    static Result subtract(int a, int b, int borrow, int bits, boolean risc) {
        long delta = unsigned(a, bits) - unsigned(b, bits) - borrow;
        int value = low((int) delta, bits);
        boolean overflow = ((a ^ b) & (a ^ value) & (1 << (bits - 1))) != 0;
        return new Result(value, nzp(value, bits) | ((delta < 0) != risc ? C : 0) | (overflow ? V : 0));
    }

    static Result divide(int a, int b, int bits, boolean signed) {
        if (low(b, bits) == 0) throw new CpuFault.Stop(FAULT_DIVIDE_BY_ZERO);
        return logic(signed ? signed(a, bits) / signed(b, bits) :
                Integer.divideUnsigned(low(a, bits), low(b, bits)), bits);
    }

    /** kind 0..3 对应 LSL、LSR、ASR、ROR。零移位保留原进位。 */
    static Result shift(int raw, int kind, int amount, int bits, boolean previousCarry) {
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
        return new Result(value, nzp(value, bits) | (carry ? C : 0));
    }

    static float finite(int bits) {
        float value = Float.intBitsToFloat(bits);
        if (!Float.isFinite(value)) throw new CpuFault.Stop(FAULT_NON_FINITE);
        return value;
    }

    static int bits(float value) {
        if (!Float.isFinite(value)) throw new CpuFault.Stop(FAULT_NON_FINITE);
        return Float.floatToRawIntBits(value);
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

    static int compareFloat(int x, int y, boolean risc) {
        float a = finite(x), b = finite(y);
        if (risc) return a < b ? N : a == b ? Z | C : C;
        return a < b ? N | C : a == b ? Z : 0;
    }
}
