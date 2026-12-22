package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfile;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.frontend.SourceLanguage.ST;
import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class JobQueueTest {
    private static final CpuProfiles DEFAULTS = CpuProfiles.defaults();

    private static CpuProfiles budget(CpuModel model, int cycles) {
        var prices = new EnumMap<>(DEFAULTS.models());
        var p = prices.get(model);
        prices.put(model, new CpuProfile(model, cycles, p.centralBudget(), p.idleWatts(), p.fullWatts(), p.prices()));
        return DEFAULTS.replace(prices);
    }

    @Test
    void finalCycleDeterminesAdmissionAndChargesForEachScan() {
        for (var model : List.of(RISC_2, CISC_2, RISC_3, CISC_3)) {
            var image = PlcToolchain.compile(model.hardware, ST, "VAR out : INT; END_VAR\nout := 1;").image();
            var hardware = Hardware.minimum(model.hardware);
            var baseline = new PlcMachine(Bios.post(hardware, image).machine(), DEFAULTS, false);
            var boot = baseline.cpu.boot();
            var plan = SegmentPlan.forEntry(boot.firmware(), baseline.layout, model.defaults(), boot.entry());
            assertEquals(1, plan.all().size());
            int bound = Math.toIntExact(plan.at(boot.entry()).maximum());
            var first = baseline.scan(baseline.layout.scanTicks(), Map.of(), DEFAULTS);
            assertTrue(first.success());
            int exact = Math.toIntExact(first.cycles() + bound);
            for (int delta : new int[]{-1, 0}) {
                var price = budget(model, exact + delta);
                var machine = new PlcMachine(Bios.post(hardware, image).machine(), price, false);
                var result = JobQueue.measure(machine, price, 2, 1);
                assertEquals(2, result.completed());
                assertEquals(delta < 0 ? 2 : 1, result.scans(), () -> model + " " + plan.all() + " " + first + " " + result);
                assertEquals(first.cycles() * 2, result.cycles());
                var profile = price.models().get(model);
                double watts = profile.watts(result.cycles() / result.scans(), exact + delta);
                assertEquals(watts, result.watts(), 1e-8);
                assertEquals(watts * result.scans() * machine.layout.scanTicks() * .05, result.joules(), 1e-8);
            }
            var shortBudget = budget(model, bound - 1);
            var rejected = new PlcMachine(Bios.post(hardware, image).machine(), shortBudget, false);
            assertThrows(BuildException.class, () -> JobQueue.measure(rejected, shortBudget, 1, 1));
            assertEquals(0, rejected.inspect("out"));
        }
    }

    @Test
    void jobsShareOneBudgetButNotThePreviousJobsState() {
        var hardware = Hardware.minimum(RISC_2.hardware);
        var image = PlcToolchain.compile(RISC_2.hardware, ST, "VAR out : INT; END_VAR\nout := out + 1;").image();
        var machine = new PlcMachine(Bios.post(hardware, image).machine(), DEFAULTS, false);
        var result = JobQueue.measure(machine, DEFAULTS, 256, 1);
        assertTrue(result.scans() > 1 && result.scans() < 256);
        assertEquals(256, result.completed());
        assertEquals(1, machine.inspect("out"));
    }

    @Test
    void wrongResultsAndOpenEndedInputsCannotScore() {
        var hardware = Hardware.minimum(RISC_3.hardware);
        var image = PlcToolchain.compile(RISC_3.hardware, ST, "out := 7;").image();
        var machine = new PlcMachine(Bios.post(hardware, image).machine(), DEFAULTS, false);
        assertThrows(AssertionError.class, () -> JobQueue.measure(machine, DEFAULTS, 2, 8));
        var open = PlcToolchain.compile(RISC_3.hardware, ST, "out := externalInput;").image();
        var post = Bios.post(hardware, open, null, new byte[Region.IO_OUT.size()],
                new Bios.Options(f -> true, f -> true, null, null, null));
        var inputs = new PlcMachine(post.machine(), DEFAULTS, false);
        assertThrows(IllegalArgumentException.class, () -> JobQueue.measure(inputs, DEFAULTS, 1, 0));
    }
}
