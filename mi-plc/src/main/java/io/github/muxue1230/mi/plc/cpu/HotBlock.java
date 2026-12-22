package io.github.muxue1230.mi.plc.cpu;

import java.lang.invoke.MethodHandle;
import java.util.List;

/** Immutable class data. No CPU, bus, device or world is retained by a generated class. */
final class HotBlock {
    record Exit(int pc, int next, int opcode, int literal, int fetch, long execution, int transfer, long elapsed) {}
    record Layout(int bytes, List<Exit> symbols, int backEdge) {
        Layout { symbols = List.copyOf(symbols); }
    }

    final Layout layout;
    private final MethodHandle run;
    final Exit last;

    HotBlock(Layout layout, MethodHandle run) {
        this.layout = layout;
        this.run = run;
        last = layout.symbols.getLast();
    }

    int execute(Processor cpu) {
        try {
            return (int) run.invokeExact(cpu, cpu.r);
        } catch (RuntimeException | Error failure) {
            // The method can already have committed RAM writes. Never replay after an unexpected failure.
            throw failure;
        } catch (Throwable failure) {
            throw new AssertionError(failure);
        }
    }

    Class<?> hiddenClass() { return java.lang.invoke.MethodHandles.lookup().revealDirect(run).getDeclaringClass(); }
}
