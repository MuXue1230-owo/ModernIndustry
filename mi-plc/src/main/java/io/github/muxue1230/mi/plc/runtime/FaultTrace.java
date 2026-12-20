package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cpu.Processor;

import java.util.Arrays;

/**
 * Report the calling expression when arithmetic faults inside a runtime helper.
 * Kept outside guest memory and snapshots. A boot attempt, worker and live scan
 * each observe their own processor. This never changes the faulting PC.
 */
public final class FaultTrace implements Processor.CallObserver {
    private final Processor cpu;
    private final int first, helpers, end;
    private final int[] caller = {-1, -1};

    public FaultTrace(Bios bios) {
        cpu = bios.cpu();
        var text = cpu.boot().firmware().text(cpu.boot().target().isa());
        first = text.address();
        helpers = first + bios.layout().programBytes();
        end = first + text.size();
        cpu.observeCalls(this);
    }

    private boolean helper(int pc) {
        return (pc >= helpers && pc < end) || Region.MASK_ROM.contains(pc, 1);
    }

    @Override
    public void called(int from, int to) {
        if (from >= first && from < helpers) caller[cpu.inHandler() ? 1 : 0] = helper(to) ? from : -1;
    }

    void clear() { Arrays.fill(caller, -1); }

    public int locate(int pc) {
        int from = caller[cpu.inHandler() ? 1 : 0];
        return from >= 0 && helper(pc) ? from : pc;
    }
}
