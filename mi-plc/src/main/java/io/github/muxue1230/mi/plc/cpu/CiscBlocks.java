package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;

import static io.github.muxue1230.mi.plc.bus.MemoryBus.Access.*;
import static io.github.muxue1230.mi.plc.cpu.Arithmetic.*;
import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;

/** 原子块在第一次写前验证描述符、完整源/目标以及剩余预算。块内不访问 MMIO。 */
final class CiscBlocks {
    private CiscBlocks() {}

    static void execute(Processor cpu, CiscInstruction insn) {
        int code = insn.op().code();
        if (code == 0xf3a5 || code == 0xf3ab) {
            repeat(cpu, insn);
            return;
        }
        long descriptor = unsigned(cpu.r[6], insn.addressBits());
        if (descriptor > 0xffffff || !Region.at((int) descriptor).contains((int) descriptor, 16)) {
            throw new CpuFault.Stop(FAULT_SEGFAULT, descriptor, 16);
        }
        cpu.require(cpu.bus.estimateBlock(descriptor, 4, 4, READ));
        long source = Integer.toUnsignedLong(cpu.bus.read(descriptor, 4));
        int argument = cpu.bus.read(descriptor + 4, 4);
        int n = cpu.bus.read(descriptor + 8, 4);
        int width = cpu.bus.read(descriptor + 12, 4);
        if (n < 0 || n > 256 || (width != 1 && width != 2 && width != 4)) {
            throw new CpuFault.Stop(FAULT_INDEX, descriptor, n);
        }
        cpu.charge(insn.op(), true, true, true, n);
        long destination = Integer.toUnsignedLong(argument);
        long cost = cpu.bus.estimateBlock(source, width, n, READ);
        if (code == 0x63) cost += cpu.bus.estimateBlock(destination, width, n, WRITE);
        cpu.require(cost);
        int result = code == 0x62 ? -1 : 0;
        int[] copy = code == 0x63 ? new int[n] : null;
        for (int i = 0; i < n; i++) {
            int value = cpu.bus.read(source + (long) i * width, width);
            if (code == 0x61) result += value;
            else if (code == 0x62) {
                if (result == -1 && value == low(argument, width * 8)) result = i;
            } else copy[i] = value;
        }
        if (copy != null) {
            for (int i = 0; i < n; i++) cpu.bus.write(destination + (long) i * width, width, copy[i]);
        } else cpu.r[0] = result;
    }

    private static void repeat(Processor cpu, CiscInstruction insn) {
        boolean move = insn.op().code() == 0xf3a5;
        long n = Integer.toUnsignedLong(cpu.r[1]);
        cpu.charge(insn.op(), true, true, true, n);
        if (n == 0) return;
        long src = unsigned(cpu.r[6], insn.addressBits());
        long dst = unsigned(cpu.r[7], insn.addressBits());
        long cost = cpu.bus.estimateBlock(dst, 4, n, WRITE);
        if (move) cost += cpu.bus.estimateBlock(src, 4, n, READ);
        cpu.require(cost);
        for (long i = 0; i < n; i++) {
            int value = move ? cpu.bus.read(src + i * 4, 4) : cpu.r[0];
            cpu.bus.write(dst + i * 4, 4, value);
        }
        int mask = low(-1, insn.addressBits());
        if (move) cpu.r[6] = (cpu.r[6] & ~mask) | ((int) (src + n * 4) & mask);
        cpu.r[7] = (cpu.r[7] & ~mask) | ((int) (dst + n * 4) & mask);
        cpu.r[1] = 0;
    }
}
