package io.github.muxue1230.mi.plc.cpu;

import java.util.List;

/** Immutable class data. No CPU, bus, device or world is retained by a generated class. */
abstract class HotBlock {
    record Exit(int pc, int next, int opcode, int literal, int fetch, long execution, int transfer, long elapsed) {}
    record Layout(int bytes, List<Exit> symbols, int backEdge) {
        Layout { symbols = List.copyOf(symbols); }
    }

    final Layout layout;
    final Exit last;

    HotBlock(Layout layout) {
        this.layout = layout;
        last = layout.symbols.getLast();
    }

    // One virtual call per block. Generated code receives live registers only
    // for the duration of this invocation. Never replay a partially executed block.
    // The host admits 1..1024 complete iterations. Count every retired instruction
    // across all iterations, including a possibly partial last one.
    abstract int run(Processor cpu, int[] registers, int admitted);

    final Class<?> hiddenClass() { return getClass(); }
}
