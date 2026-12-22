package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.Binary;
import io.github.muxue1230.mi.plc.runtime.JobQueue;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static io.github.muxue1230.mi.plc.codegen.PlcToolchainTest.boot;
import static io.github.muxue1230.mi.plc.codegen.PlcToolchainTest.fixture;
import static io.github.muxue1230.mi.plc.frontend.SourceLanguage.MIXED;
import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Compare the original M6 jobs under the real scan budget. Never divide a cycle total by a budget
 * to manufacture a completion time. Keep the historical one-shot watchdog and 32-round
 * YIELD workloads alongside a throughput measurement of the unmodified linked images.
 */
public final class IsaBenchmark {
    private static final CpuProfiles PROFILES = CpuProfiles.defaults();
    private static final int BATCH = 32;
    private static final int JOBS = 128;
    private enum Trial {
        PERIODIC("frozen"), QUEUE("queue-" + JOBS), YIELD("batch-" + BATCH);
        final String label;
        Trial(String label) { this.label = label; }
    }
    private static final int LIMIT = 4096;
    private static final double[] FIRST = {93.2, 45, 5, 213, 33, 11.2, 9, 30, 454, 2221, 5942, 211};
    private record Run(String status, int scans, long cycles, int bytes, int shared, int image,
                       int budget, int stack, double watts, double joules, double out, String sha) {
        boolean done() { return status.equals("OK"); }

        String csv() {
            return String.format(Locale.ROOT, "%s,%d,%d,%d,%d,%d,%d,%d,%.4f,%.6f,%s,%s",
                    status, scans, cycles, bytes, shared, image, budget, stack, watts, joules, out, sha);
        }
    }

    private static String wrap(String source) {
        // Rungs are not legal in an ST task. Run these programs for 32 normal scan boundaries instead.
        if (source.contains("->")) return source;
        int start = 0;
        if (source.startsWith("FUNCTION ")) start = source.indexOf('\n', source.indexOf("END_FUNCTION")) + 1;
        if (source.startsWith("VAR ")) start = source.indexOf('\n') + 1;
        return source.substring(0, start) + "\nVAR miRound, miCompleted : INT; END_VAR\n"
                + "TASK workload : BACKGROUND ON miStart TIMEOUT := " + LIMIT + "\n"
                + "FOR miRound := 1 TO " + BATCH + " DO\n"
                // Timer instances only consume DT once per scan. Do not collapse two jobs into a single timer sample.
                + source.substring(start) + "\nmiCompleted := miCompleted + 1;\n"
                + "IF miCompleted < " + BATCH + " THEN YIELD; END_IF\nEND_FOR\nEND_TASK\n";
    }

    private static PlcMachine cold(CpuModel cpu, NativeProgram image) {
        return new PlcMachine(boot(cpu, image.image()), PROFILES, false);
    }

    // Used exclusively as an output oracle for the repeated work. No cycles from this run are scored.
    private static double reference(String source, double first) {
        var machine = cold(RISC_3, PlcToolchain.compile(RISC_3.hardware, MIXED, source));
        for (int i = 1; i <= BATCH; i++) {
            var s = machine.scan((long) i * machine.layout().scanTicks(), Map.of(), PROFILES);
            if (!s.success()) throw new AssertionError(s);
            if (i == 1) check(machine.inspect("out"), first);
        }
        return machine.inspect("out");
    }

    private static void check(double result, double expected) {
        if (!Double.isFinite(result) || Math.abs(result - expected) > 0.0005)
            throw new AssertionError("Expected " + expected + " got " + result);
    }

    private static Run execute(CpuModel model, NativeProgram build, Trial trial, double expected) {
        boolean batch = trial == Trial.YIELD;
        boolean background = batch && !build.layout().tasks().isEmpty();
        var image = build.image();
        var budget = model.defaults().budget(false);
        var hash = Binary.digest(image);
        if (trial == Trial.QUEUE) {
            var machine = cold(model, build);
            var q = JobQueue.measure(machine, PROFILES, JOBS, expected);
            if (q.completed() != JOBS || q.cycles() > (long) q.scans() * budget) throw new AssertionError(q);
            return new Run("OK", q.scans(), q.cycles(), build.programBytes(), build.sharedBytes(), image.length,
                    budget, q.stack(), q.watts(), q.joules(), machine.inspect("out"), hash);
        }
        int n = 0, peak = 0;
        long cycles = 0;
        double watts = 0, energy = 0, result = Double.NaN;
        String state = "UNFINISHED";
        try {
            var cpu = cold(model, build);
            Map<String, Double> inputs = background ? Map.of("miStart", 1d) : Map.of();
            for (int i = 1; i <= (background ? LIMIT : batch ? BATCH : 1); i++) {
                int period = cpu.layout().scanTicks();
                var scan = cpu.scan((long) i * period, inputs, PROFILES);
                n++;
                if (scan.cycles() > budget || scan.budget() != budget) throw new AssertionError(scan);
                cycles += scan.cycles();
                peak = Math.max(peak, scan.stackPeak());
                energy += scan.watts() * period * 0.05;
                watts += scan.watts();
                if (!scan.success()) {
                    state = scan.fault().code().name() + "@0x" + Integer.toHexString(scan.fault().pc());
                    break;
                }
                if (batch && !background && n < BATCH) continue;
                if (background) {
                    var task = cpu.layout().tasks().getFirst();
                    if (cpu.inspect(task.fault()) != 0) { state = "TASK_FAULT"; break; }
                    if (cpu.inspect(task.done()) == 0) continue;
                    check(cpu.inspect("miCompleted"), BATCH);
                }
                if (cpu.activeTasks() != 0 || cpu.bios().cpu().status() != Processor.Status.HALTED) break;
                result = cpu.inspect("out");
                check(result, expected);
                state = "OK";
                break;
            }
        } catch (BuildException rejected) {
            if (!batch || !rejected.diagnostic.code().equals("task.segment_budget")) throw rejected;
            state = rejected.diagnostic.code();
        }
        return new Run(state, n, cycles, build.programBytes(), build.sharedBytes(), image.length,
                budget, peak, n > 0 ? watts / n : 0, energy, result, hash);
    }

    static boolean wins(int mine, int other) {
        return mine > 0 && other > 0 && (long) mine * 5 <= (long) other * 4;
    }

    public static void main(String... args) throws IOException {
        var dir = Files.createDirectories(Path.of(args[0]));
        var names = fixture("benchmarks/index.txt").lines().toList();
        if (names.size() != FIRST.length) throw new AssertionError(names);
        var csv = new ArrayList<String>();
        csv.add("workload,case,source_sha256,model,profile,status,scans,cycles,user_text,shared_text,mirm,budget,peak_stack,mean_w,joules,out,image_sha256");
        var report = new ArrayList<String>();
        boolean pass = true, textPass = true;
        var summary = new ArrayList<>(List.of(
                "### Native PLC benchmark",
                "",
                "Each ISA needs at least four wins of 20% or more by completed scan count. "
                        + "The CISC executable TEXT target is a mean saving of at least 25%.",
                "",
                "Queue throughput runs " + JOBS + " independent instances of each original image. "
                        + "Every completed job must halt with the expected result. All jobs in a scan share one SKU budget. "
                        + "The scheduler can defer an entire segment to the next scan.",
                "",
                "The original periodic probe has one scan or a watchdog fault, so it cannot measure a 20% lead. "
                        + "The 32-round control retains its forced yields and persistent state. Both remain in the CSV.",
                "",
                "| Workload | Tier | RISC wins | CISC wins | Ties | Incomplete pairs | CISC TEXT saved | Scan target | TEXT target |",
                "|:--|:--|--:|--:|--:|--:|--:|:--|:--|"));
        var originals = new HashMap<String, NativeProgram>();
        var periodic = new HashMap<String, Run>();
        for (var trial : Trial.values()) {
            boolean batch = trial == Trial.YIELD, scored = trial == Trial.QUEUE;
            String kind = trial.label;
            var results = new EnumMap<CpuModel, List<Run>>(CpuModel.class);
            for (int i = 0; i < names.size(); i++) {
                var name = names.get(i);
                var original = fixture("benchmarks/" + name + ".mipl").replace("\r\n", "\n");
                var program = batch ? wrap(original) : original;
                var target = batch ? reference(original, FIRST[i]) : FIRST[i];
                var digest = Binary.digest(program.getBytes(UTF_8));
                for (var cpu : List.of(RISC_2, CISC_2, RISC_3, CISC_3)) {
                    try {
                        // Use exactly the periodic probe's firmware for throughput, including linked helpers.
                        String id = cpu.id + "/" + digest;
                        var build = batch ? PlcToolchain.compile(cpu.hardware, MIXED, program)
                                : originals.computeIfAbsent(id, key -> PlcToolchain.compile(cpu.hardware, MIXED, program));
                        var run = execute(cpu, build, trial, target);
                        if (!run.done() && (trial != Trial.PERIODIC || !run.status.startsWith("FAULT_WATCHDOG@")))
                            throw new AssertionError(run);
                        if (trial == Trial.PERIODIC) periodic.put(id, run);
                        if (scored) {
                            Run single = Objects.requireNonNull(periodic.get(id));
                            if (!single.sha.equals(run.sha) || single.budget != run.budget
                                    || single.done() && single.cycles * JOBS != run.cycles)
                                throw new AssertionError("Throughput changed the periodic job " + name);
                        }
                        results.computeIfAbsent(cpu, c -> new ArrayList<>()).add(run);
                        String mode = batch ? (program.equals(original) ? "periodic-" : "background-") + BATCH : kind;
                        csv.add(mode + "," + name + "," + digest + "," + cpu.id + "," + PROFILES.version() + "," + run.csv());
                    } catch (RuntimeException | AssertionError error) {
                        throw new AssertionError(kind + " " + cpu + " " + name, error);
                    }
                }
            }
            for (int tier : List.of(2, 3)) {
                var risc = results.get(tier == 2 ? RISC_2 : RISC_3);
                var cisc = results.get(tier == 2 ? CISC_2 : CISC_3);
                int rw = 0, cw = 0, tied = 0, failed = 0;
                double total = 0;
                for (int i = 0; i < names.size(); i++) {
                    var r = risc.get(i);
                    var c = cisc.get(i);
                    total += 1.0 - (double) c.bytes / r.bytes;
                    if (!r.done() || !c.done()) { failed++; continue; }
                    if (wins(r.scans, c.scans)) rw++;
                    if (wins(c.scans, r.scans)) cw++;
                    if (r.scans == c.scans) tied++;
                }
                double mean = total / names.size();
                boolean speed = failed == 0 && rw >= 4 && cw >= 4, text = mean >= .25;
                boolean met = speed && text;
                if (scored) pass &= met;
                if (!batch) textPass &= text;
                summary.add(String.format(Locale.ROOT, "| %s | %s | %d | %d | %d | %d | %.4f%% | %s | %s |",
                        kind, tier == 2 ? "II" : "III", rw, cw, tied, failed, mean * 100,
                        !scored ? "Diagnostic" : speed ? "Met" : "**Unmet**",
                        batch ? "Supplemental" : text ? "Met" : "**Unmet**"));
                report.add(String.format(Locale.ROOT, "%s tier=%d RISC>=20%%=%d CISC>=20%%=%d tied=%d incompletePairs=%d CISC_TEXT_SAVING=%.4f%% %s",
                        kind, tier, rw, cw, tied, failed, mean * 100, !scored ? "DIAGNOSTIC" : met ? "PASS" : "NOT_MET"));
            }
        }
        summary.add("");
        summary.add("Only the twelve original jobs per tier count towards throughput and TEXT targets. "
                + "Watchdog faults earn no win. The queue measures throughput, not periodic scan latency. "
                + "The CSV includes budgets, cycles, watts, energy, stack use, linked library size and image digests.");
        Files.write(dir.resolve("isa.csv"), csv, UTF_8);
        Files.write(dir.resolve("summary.txt"), report, UTF_8);
        Files.write(dir.resolve("summary.md"), summary, UTF_8);
        report.forEach(System.out::println);
        if (!pass && Arrays.asList(args).contains("--require-targets")) throw new AssertionError("IC-6 targets not met");
        if (!textPass && Arrays.asList(args).contains("--require-text")) throw new AssertionError("CISC TEXT target not met");
    }
}
