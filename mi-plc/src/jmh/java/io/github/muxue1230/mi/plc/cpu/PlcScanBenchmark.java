package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.openjdk.jmh.annotations.*;

import java.util.Map;
import java.util.concurrent.TimeUnit;

/** The same counting, summing and frame update as the 64-board test. One op is one full guest scan. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
@State(Scope.Thread)
public class PlcScanBenchmark {
    @Param({"RISC_1", "RISC_2", "CISC_2", "RISC_3", "CISC_3"}) public CpuModel model;
    @Param({"false", "true"}) public boolean jit;
    private int expected;
    private Processor cpu;
    private PlcMachine machine;
    private int budget;
    private long cycles, frames;

    @Setup
    public void setup() {
        // RISC I has a smaller stock budget. Compare the same eight-term image in both engines.
        int terms = model == CpuModel.RISC_1 ? 8 : 16;
        expected = terms * (terms + 1) / 2;
        var image = PlcToolchain.compile(model.hardware, SourceLanguage.ST, """
                SCAN 5
                VAR sum, i, frames : INT; END_VAR
                sum := 0;
                FOR i := 1 TO %d DO
                    sum := sum + i;
                END_FOR;
                frames := frames + 1;
                """.formatted(terms)).image();
        var profiles = CpuProfiles.defaults();
        machine = new PlcMachine(Bios.post(Hardware.minimum(model.hardware), image).machine(), profiles, false);
        cpu = machine.bios().cpu();
        cpu.acceleration(jit);
        budget = model.defaults().budget(false);
        var first = machine.scan(5, Map.of(), profiles);
        if (!first.success() || machine.inspect("sum") != expected) throw new AssertionError(first);
        cycles = first.cycles();
        frames = 1;
    }

    @Benchmark
    public long execute() {
        cpu.startAt(cpu.boot().entry());
        long elapsed = cpu.run(budget);
        if (elapsed != cycles || cpu.status() != Processor.Status.HALTED) throw new AssertionError(cpu.pc());
        frames++;
        return elapsed;
    }

    @TearDown
    public void check() {
        if (jit != (cpu.compiledInstructions() > 0)) throw new AssertionError("Unexpected execution tier");
        if (machine.inspect("frames") != frames || machine.inspect("sum") != expected)
            throw new AssertionError("Guest state diverged");
    }
}
