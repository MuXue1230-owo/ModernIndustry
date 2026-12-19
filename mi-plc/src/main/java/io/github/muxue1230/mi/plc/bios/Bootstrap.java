package io.github.muxue1230.mi.plc.bios;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.cisc.CiscAssembler;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.risc.RiscAssembler;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import static io.github.muxue1230.mi.plc.bus.Region.BIOS;
import static io.github.muxue1230.mi.plc.bus.Region.MASK_ROM;

/** 固定的复位入口和缺省中断处理器。用各自的汇编器生成，取指、跳转和模式切换均经过 Tier-0。 */
final class Bootstrap {
    static final int RETURN = 0x60, FAULT = 0x64, TEXT_POINTER = 0x68;

    private Bootstrap() {}

    static List<Processor.Step> reset(Processor cpu) {
        var target = cpu.boot().target();
        var bus = cpu.bus();
        int entry = cpu.boot().entry();
        boolean risc = target.isa() == Target.Isa.RISC;
        var rom = ByteBuffer.allocate(BIOS.size()).order(ByteOrder.LITTLE_ENDIAN);
        byte[] trap = risc ? RiscAssembler.encode(target, "TRAP #0").bytes() : CiscAssembler.encode(target, "TRAP").bytes();
        while (rom.hasRemaining()) rom.put(trap);
        rom.position(0);
        if (risc) {
            rom.put(RiscAssembler.encode(target, "B #" + ((entry - BIOS.base - 4) / 4)).bytes());
        } else {
            bus.setCiscBits(8);
            if (target.bits() != 8) {
                rom.put(CiscAssembler.encode(bus.target(), "MOV AL, " + (target.bits() == 16 ? 1 : 2)).bytes());
                rom.put(CiscAssembler.encode(bus.target(), "WRCR CR0, EAX").bytes());
                rom.put(CiscAssembler.encode(target, target.bits() == 16 ? "MOV AX, 0" : "MOV EAX, 0").bytes());
            }
            if (target.bits() == 32) {
                rom.put(CiscAssembler.encode(target, "JMP [" + TEXT_POINTER + "]").bytes());
                rom.putInt(TEXT_POINTER - BIOS.base, entry);
            } else {
                int delta = entry - (BIOS.base + rom.position() + 3);
                rom.put(CiscAssembler.encode(target, "JMP.L " + delta).bytes());
            }
        }
        rom.position(RETURN - BIOS.base);
        rom.put(risc ? RiscAssembler.encode(target, "IRET").bytes() : CiscAssembler.encode(target, "IRET").bytes());
        bus.initialize(BIOS.base, rom.array());
        byte[] mask = new byte[MASK_ROM.size()];
        for (int i = 0; i < mask.length; i += trap.length) System.arraycopy(trap, 0, mask, i, trap.length);
        bus.initialize(MASK_ROM.base, mask);
        if (risc) bus.initialize(MASK_ROM.base, MaskRom.code(target).code());
        for (int vector = 0; vector < 16; vector++) {
            cpu.installVector(vector, vector == 0 ? BIOS.base : vector == 4 ? FAULT : RETURN);
        }
        cpu.startAt(BIOS.base);
        var steps = new ArrayList<Processor.Step>();
        while (cpu.pc() != entry) {
            if (steps.size() == 4 || cpu.status() != Processor.Status.RUNNING) {
                throw new IllegalStateException("Invalid BIOS reset sequence " + steps);
            }
            steps.add(cpu.step(64));
        }
        return List.copyOf(steps);
    }
}
