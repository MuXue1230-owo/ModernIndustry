package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.runtime.TimerBlock;

import static io.github.muxue1230.mi.plc.bus.MemoryBus.Access.*;
import static io.github.muxue1230.mi.plc.cpu.Arithmetic.*;
import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;

/** CISC 工业功能块。一个实例在同一已安装 SRAM 或 NVRAM 区间内，按 4 B 槽读写。 */
public final class FunctionBlocks {
    private FunctionBlocks() {}

    public static int words(int opcode) {
        return switch (opcode) {
            case 0x0f90, 0x0f91, 0x0f9e, 0x0f9f -> 3;
            case 0x0f92, 0x0f93, 0x0f94, 0x0f9b, 0x0f9c -> 7;
            case 0x0f95, 0x0f96, 0x0f9d -> 10;
            case 0x0f97 -> 15;
            case 0x0f98, 0x0f99, 0x0f9a -> 6;
            default -> throw new IllegalArgumentException("Invalid function block opcode");
        };
    }

    static void execute(Processor cpu, int opcode, long address) {
        int n = words(opcode);
        if (address < 0 || address > 0xffffff || (address & 3) != 0
                || !(cpu.bus.layout().inRam((int) address, n * 4)
                || cpu.bus.layout().inNvram((int) address, n * 4))) {
            throw new CpuFault.Stop(FAULT_SEGFAULT, address, n * 4);
        }
        long writeCycles = cpu.bus.estimateBlock(address, 4, n, WRITE);
        cpu.require(cpu.bus.estimateBlock(address, 4, n, READ) + writeCycles);
        int[] x = new int[n];
        for (int i = 0; i < n; i++) x[i] = cpu.bus.read(address + 4L * i, 4);
        boolean in = x[0] != 0;
        float dt = cpu.dtMs() * 0.001f;
        switch (opcode) {
            case 0x0f90, 0x0f91 -> {
                x[1] = bit(in == (opcode == 0x0f90) && in != (x[2] != 0));
                x[2] = bit(in);
            }
            case 0x0f92, 0x0f93, 0x0f94 -> timer(cpu, opcode, x);
            case 0x0f95, 0x0f96, 0x0f9d -> counter(opcode, x);
            case 0x0f97 -> pid(x, dt);
            case 0x0f98 -> {
                if (in && x[3] == 0) {
                    x[1] = 1;
                    x[4] = 0;
                }
                x[3] = bit(in);
                if (x[2] != 0 && x[1] != 0) x[4] = 1;
                if (!in && x[4] != 0) x[1] = 0;
                x[5] = bit(x[1] != 0 && x[4] == 0);
            }
            case 0x0f99 -> {
                float target = finite(x[2]), change = Math.abs(finite(x[3])) * dt, out = finite(x[4]);
                if (in) out = out < target ? Math.min(target, checked(out + change)) : Math.max(target, checked(out - change));
                x[4] = bits(out);
                x[1] = bit(Math.abs(checked(out - target)) < 1e-9f);
            }
            case 0x0f9a -> {
                float value = finite(x[2]), t = Math.max(dt, finite(x[3])), out = x[5] == 0 ? value : finite(x[4]);
                if (in) out += (value - out) * Math.min(1f, dt / t);
                x[4] = bits(out);
                x[5] = 1;
                x[1] = bit(in);
            }
            case 0x0f9b -> {
                float lo = finite(x[2]), hi = finite(x[3]), outLo = finite(x[4]), outHi = finite(x[5]);
                float t = hi == lo ? 0 : checked(finite(x[0]) - lo) / checked(hi - lo);
                x[6] = bits(outLo + t * (outHi - outLo));
                x[1] = 1;
            }
            case 0x0f9c -> {
                if (in) {
                    cpu.request((int) address, x[2], x[3], x[4], writeCycles);
                    x[0] = x[1] = 0;
                    x[5] = 1;
                }
            }
            case 0x0f9e -> x[1] = bit(in || (x[1] != 0 && x[2] == 0));
            case 0x0f9f -> x[1] = bit(x[2] == 0 && (in || x[1] != 0));
            default -> throw new CpuFault.Stop(FAULT_ILLEGAL_INSTRUCTION);
        }
        for (int i = 0; i < n; i++) cpu.bus.write(address + 4L * i, 4, x[i]);
        cpu.flags(RLO, x[1] == 0 ? 0 : RLO);
    }

    private static int bit(boolean value) { return value ? 1 : 0; }

    private static void timer(Processor cpu, int opcode, int[] x) {
        long encoded = (long) x[6] << 32 | Integer.toUnsignedLong(x[5]);
        if (x[2] < 0 || x[3] < 0 || encoded < 0 || encoded > cpu.scan() + 1) {
            throw new CpuFault.Stop(FAULT_CONVERSION);
        }
        var kind = TimerBlock.Kind.values()[opcode - 0x0f92];
        var state = new TimerBlock(kind, x[4] != 0, x[1] != 0, x[3], encoded - 1);
        var result = state.update(cpu.scan(), cpu.dtMs(), x[0] != 0, x[2]);
        x[1] = bit(result.output());
        x[3] = result.elapsedMs();
        x[4] = bit(result.input());
        x[5] = (int) (result.lastScan() + 1);
        x[6] = (int) ((result.lastScan() + 1) >>> 32);
    }

    private static void counter(int opcode, int[] x) {
        boolean cu = opcode != 0x0f96 && x[0] != 0;
        boolean cd = opcode == 0x0f96 ? x[0] != 0 : opcode == 0x0f9d && x[2] != 0;
        if (opcode != 0x0f96 && x[3] != 0) x[6] = 0;
        else if (opcode != 0x0f95 && x[4] != 0) x[6] = x[5];
        else x[6] += bit(cu && x[7] == 0) - bit(cd && x[8] == 0);
        x[7] = bit(cu);
        x[8] = bit(cd);
        x[9] = bit(x[6] <= 0);
        x[1] = opcode == 0x0f96 ? x[9] : bit(x[6] >= x[5]);
    }

    private static void pid(int[] x, float dt) {
        float pv = finite(x[2]), sp = finite(x[3]), min = finite(x[4]), max = finite(x[5]);
        float e = x[9] == 0 ? sp - pv : pv - sp;
        x[10] = bits(e);
        if (x[0] == 0) {
            x[11] = 0;
            x[14] = bits(min);
        } else {
            // 逐次校验和 RISC 展开的算术一致，禁止限幅把中间溢出掩盖成有限结果。
            float increment = checked(finite(x[7]) * e) * dt;
            float sum = Math.max(min, Math.min(max, checked(finite(x[11]) + increment)));
            float derivative = x[13] != 0 ? (e - finite(x[12])) / dt : 0;
            x[11] = bits(sum);
            float out = checked(finite(x[6]) * e + sum + finite(x[8]) * derivative);
            x[14] = bits(Math.max(min, Math.min(max, out)));
        }
        x[1] = bit(x[0] != 0);
        x[12] = x[10];
        x[13] = 1;
    }
}
