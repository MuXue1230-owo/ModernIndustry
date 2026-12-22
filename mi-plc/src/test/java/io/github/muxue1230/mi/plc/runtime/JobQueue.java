package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;

/** Offline throughput fixture. Each job has independent, freshly loaded inputs and FB state.
 * ROM, costs, control flow, scheduler gates and task admission are those of the actual target.
 * No periodic watchdog is relaxed. Closed, input-free jobs only, no simulated wall-time divisor. */
public final class JobQueue {
    private JobQueue() {}

    public record Result(int scans, long cycles, int stack, double watts, double joules, int completed) {}

    public static Result measure(PlcMachine machine, CpuProfiles profiles, int count, double expected) {
        var cpu = machine.cpu;
        var bios = machine.bios();
        var layout = machine.layout;
        if (count < 1 || !layout.tasks().isEmpty() || !layout.commands().isEmpty()
                || !cpu.boot().metadata().io().isEmpty()) throw new IllegalArgumentException("Independent jobs only");
        var profile = profiles.select(cpu.boot().hardware().cpu()).profile();
        var plan = SegmentPlan.forEntry(cpu.boot().firmware(), layout, profile, cpu.boot().entry());
        int limit = profile.budget(false);
        plan.requireFits(limit);
        var cold = bios.save();
        int scans = 0, completed = 0, peak = 0;
        long cycles = 0;
        double watts = 0;
        boolean yielded = false, fresh = true;
        while (completed < count) {
            scans++;
            int used = 0;
            while (completed < count && used < limit) {
                if (fresh) {
                    bios.restore(cold);
                    yielded = false;
                }
                bios.beginScan(scans, (long) scans * layout.scanTicks(), layout.scanTicks() * 50, profiles);
                if (fresh) cpu.startAt(cpu.boot().entry());
                long start = cpu.ticks();
                yielded = TaskScheduler.execute(cpu, plan, start + limit - used, yielded);
                used += Math.toIntExact(cpu.ticks() - start);
                peak = Math.max(peak, cpu.stackUsed());
                if (cpu.fault() != null || cpu.request() != null || used > limit)
                    throw new AssertionError("Job " + completed + " used " + used + "/" + limit + ", fault " + cpu.fault());
                fresh = cpu.status() == Processor.Status.HALTED;
                if (!fresh) break;
                double actual = machine.inspect("out");
                if (!Double.isFinite(actual) || Math.abs(actual - expected) > 0.0005)
                    throw new AssertionError("Job " + completed + " expected " + expected + " got " + actual);
                completed++;
            }
            if (used == 0 || scans > 4096L * count) throw new AssertionError("Stalled queue");
            cycles += used;
            watts += profile.watts(used, limit);
        }
        return new Result(scans, cycles, peak, watts / scans, watts * layout.scanTicks() * 0.05, completed);
    }
}
