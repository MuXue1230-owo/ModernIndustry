package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.runtime.ScanCancellation;

import java.util.List;

/** Immutable class data. No CPU, bus, device or world is retained by a generated class. */
abstract class HotBlock {
    record Exit(int pc, int next, int opcode, int literal, int fetch, long execution, int transfer, long elapsed) {}
    static final int NO_LINK = -1, RETURN = -2;
    record Layout(int bytes, List<Exit> symbols, int backEdge, int link) {
        Layout { symbols = List.copyOf(symbols); }
    }

    final Layout layout;
    final Exit last;
    final boolean touchesRam;

    HotBlock(Layout layout) {
        this.layout = layout;
        last = layout.symbols.getLast();
        boolean ram = false;
        for (Exit exit : layout.symbols) ram |= exit.transfer() != 0;
        touchesRam = ram;
    }

    // One virtual call per block. Generated code receives live registers only
    // for the duration of this invocation. Never replay a partially executed block.
    // The host admits 1..1024 complete iterations. Count every retired instruction
    // across all iterations, including a possibly partial last one.
    abstract int run(Processor cpu, int[] registers, int admitted,
                     ScanCancellation token, MemoryBus.RamPort ram);

    final Class<?> hiddenClass() { return getClass(); }
}
