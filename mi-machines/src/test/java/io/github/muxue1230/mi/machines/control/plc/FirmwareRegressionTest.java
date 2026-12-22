package io.github.muxue1230.mi.machines.control.plc;

import com.google.gson.Gson;
import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import io.github.muxue1230.mi.plc.runtime.ScanCancellation;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;
import java.util.stream.Collectors;

import static io.github.muxue1230.mi.machines.control.plc.M6BaselineTest.source;
import static org.junit.jupiter.api.Assertions.*;

/** Replay reviewed M6 fixtures, with no call to a legacy interpreter. Timing is checked independently. */
class FirmwareRegressionTest {
    @Test
    void interpreterWarmupChecksBothInstructionSetsWithoutALevel() {
        PlcScans.primeInterpreters();
        PlcScans.primeInterpreters();
    }

    @Test
    void warmupUsesAcceptedLocalScansEvenAfterRestoringAnOlderWorld() {
        var cpu = CpuModel.RISC_3.hardware;
        var image = PlcToolchain.compile(cpu, "SCAN 1\nframes := frames + 1;").image();
        var original = PlcRuntime.boot(Hardware.minimum(cpu), true, PROFILES, image, null, "", null);
        for (int i = 1; i <= 8; i++) {
            assertTrue(original.scan(i, Map.of(), PROFILES, 0, List.of()).success());
        }
        var runtime = PlcRuntime.boot(Hardware.minimum(cpu), true, PROFILES, image, null, "", null);
        runtime.machine().restore(original.machine().save());
        assertNull(runtime.warmingImage());
        for (int i = 1; i <= 6; i++) {
            var work = runtime.prepare(8 + i, Map.of(), PROFILES, 0, List.of());
            var scan = work.run(ScanCancellation.NONE);
            assertTrue(scan.success());
            assertEquals(8 + i, scan.number());
            assertEquals(i > 1 && i <= 4 ? runtime.identity() : null, runtime.warmingImage());
            runtime.accept(work, scan);
            assertEquals(i < 4 ? runtime.identity() : null, runtime.warmingImage());
        }
        assertEquals(14, runtime.memory().get("frames"));
    }

    private static final Gson JSON = new Gson();
    private static final CpuProfiles PROFILES = CpuProfiles.defaults();
    private static final Bios.Options FROZEN = new Bios.Options(f -> true, f -> true, null, null, null);

    private record Frame(Map<String, Double> inputs, List<String> reads, List<String> writes,
                         Map<String, Double> memory, Set<String> missing, String fault) {}
    private record Run(String cpu, List<Frame> scans) {}
    private record Sample(String file, Map<String, String> libraries,
                          Map<String, Double> constants, int ticks, List<Run> runs) {}

    @TestFactory
    List<DynamicTest> m6SemanticsOnEveryHardwareModel() throws IOException {
        List<DynamicTest> result = new ArrayList<>();
        for (var row : source("scans.jsonl").lines().toList()) {
            var sample = JSON.fromJson(row, Sample.class);
            var frames = sample.runs.getFirst().scans;
            assertEquals("generic_1", sample.runs.getFirst().cpu);
            for (var model : CpuModel.values()) {
                result.add(DynamicTest.dynamicTest(model + " " + sample.file, () -> replay(sample, model, frames)));
            }
        }
        assertEquals(29 * 5, result.size());
        return result;
    }

    private static void replay(Sample sample, CpuModel model, List<Frame> frames) throws IOException {
        var build = PlcToolchain.compile(model.hardware, SourceLanguage.MIXED, source(sample.file),
                IoCatalog.offline(), sample.constants, ref -> {
                    if (!sample.libraries.containsKey(ref)) return null;
                    try {
                        return new ParsedProgram.LibrarySource(source("libraries/" + ref + ".mipl"), true);
                    } catch (IOException ex) {
                        throw new UncheckedIOException(ex);
                    }
                });
        var hardware = new Hardware(model.hardware, 262144, List.of(65536), List.of(8192));
        var post = Bios.post(hardware, build.image(), null, new byte[2048], FROZEN);
        assertTrue(post.ready(), () -> String.valueOf(post.failure()));
        var plc = new PlcMachine(post.machine(), PROFILES, false);
        assertEquals(sample.libraries, plc.layout().libraries());
        assertEquals(sample.ticks, plc.layout().scanTicks());
        int i = 0;
        for (var frame : frames) {
            String at = sample.file + " #" + ++i + " ";
            var scan = plc.scan((long) i * sample.ticks, frame.inputs, PROFILES, 100_000_000, List.of());
            if (sample.file.equals("boundary/numeric.mipl")) {
                assertEquals(CpuFault.Code.FAULT_DIVIDE_BY_ZERO, scan.fault().code());
                assertEquals(16_777_216, plc.symbol("订单"));
                assertEquals(0, plc.symbol("差"));
                assertEquals((double) (0.1f + 0.2f), plc.symbol("温差"));
                continue;
            }
            if (frame.fault.equals("INDEX")) assertEquals(CpuFault.Code.FAULT_INDEX, scan.fault().code());
            else {
                assertEquals("", frame.fault);
                assertNull(scan.fault(), scan::toString);
            }
            assertEquals(frame.reads, scan.reads(), at + "reads");
            assertEquals(frame.missing, scan.missing().stream().map(key -> key.split("\\.", 2)[0])
                    .collect(Collectors.toSet()), at + "missing");
            var expected = new LinkedHashMap<String, Double>();
            for (var value : frame.writes) {
                int j = value.lastIndexOf('=');
                expected.put(value.substring(0, j), Double.parseDouble(value.substring(j + 1)));
            }
            assertEquals(List.copyOf(expected.keySet()), List.copyOf(scan.outputs().keySet()), at + "outputs");
            expected.forEach((k, n) -> assertEquals(n, scan.outputs().get(k), 0.0001, at + k));
            frame.memory.forEach((key, n) -> {
                if (key.contains(".$")) return; // private M6 block representation
                int j = key.indexOf('[');
                var slot = j < 0 ? plc.layout().symbols().get(key) : plc.layout().arrays().get(key.substring(0, j))
                        .element(Integer.parseInt(key.substring(j + 1, key.length() - 1)));
                assertNotNull(slot, at + key);
                double actual = plc.inspect(slot);
                if (key.endsWith(".ET") && slot.type() == Scalar.Type.INT) actual /= 1000.0;
                double tolerance = slot.type() == Scalar.Type.REAL ? Math.max(0.0001, 4 * Math.ulp(n.floatValue())) : 1e-9;
                assertEquals(n, actual, tolerance, at + key);
            });
        }
    }
}
