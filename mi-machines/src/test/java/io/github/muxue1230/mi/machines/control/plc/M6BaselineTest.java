package io.github.muxue1230.mi.machines.control.plc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import io.github.muxue1230.mi.machines.control.plc.vm.PlcCompiler;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** M6 的记录只写 build。日常构建读取已审核的轨迹，不能随解释器一起更新期望。 */
class M6BaselineTest {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();

    static String source(String name) throws IOException {
        return resource("/plc/m6/" + name);
    }

    private static String resource(String path) throws IOException {
        try (var in = M6BaselineTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    private static String digest(String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private record Frame(Map<String, Double> inputs, List<String> reads, List<String> writes,
                         Map<String, Double> memory, Set<String> missing, int used, String fault) {}

    private record Run(String cpu, int romInstructions, List<Frame> scans) {}

    private record Sample(String file, String sha256, Map<String, String> libraries,
                          Map<String, Double> constants, int ticks, List<Run> runs) {}

    @Test
    void reviewedSamplesHaveNotChanged() throws Exception {
        var manifest = JSON.fromJson(source("manifest.json"), JsonObject.class);
        var samples = manifest.getAsJsonObject("samples");
        assertEquals(9, samples.size());
        for (var entry : samples.entrySet()) {
            assertEquals(entry.getValue().getAsJsonObject().get("sha256").getAsString(),
                    digest(source(entry.getKey())), entry.getKey());
        }
        var scans = source("scans.jsonl").lines().map(line -> JSON.fromJson(line, Sample.class)).toList();
        var counts = samples.getAsJsonObject("scans.jsonl");
        assertEquals(counts.get("programs").getAsInt(), scans.stream().map(Sample::file).distinct().count());
        assertEquals(counts.get("scans").getAsInt(), scans.stream().flatMap(s -> s.runs.stream())
                .mapToInt(run -> run.scans.size()).sum());
    }

    private static Frame scan(PlcVm vm, int ticks, Map<String, Double> inputs) {
        List<String> reads = new ArrayList<>(), writes = new ArrayList<>();
        vm.scan(new PlcVm.Io() {
            @Override public double read(String device, String field) {
                String key = field == null ? device : device + "." + field;
                reads.add(key);
                return inputs.getOrDefault(key, Double.NaN);
            }

            @Override public boolean write(String device, String field, double value) {
                writes.add(device + "." + field + "=" + value);
                return true;
            }
        }, ticks * 0.05);
        String fault = vm.indexFault() ? "INDEX" : vm.stackFault() ? "STACK" : vm.watchdogTripped() ? "WATCHDOG" : "";
        return new Frame(new TreeMap<>(inputs), reads, writes, new TreeMap<>(vm.memory()),
                new TreeSet<>(vm.missing()), vm.lastUsed(), fault);
    }

    private static Sample capture(String file, List<Map<String, Double>> inputs) throws Exception {
        String text = source(file);
        if (file.startsWith("examples/")) {
            assertEquals(text, resource("/plc/bundled/" + file.substring("examples/".length())), file);
        }
        var pkg = ProgramPackage.parse(text);
        var libraries = new TreeMap<String, String>();
        var hashes = new TreeMap<String, String>();
        for (String name : pkg.uses()) {
            String lib = source("libraries/" + name + ".mipl");
            libraries.put(name, lib);
            hashes.put(name, digest(lib));
        }
        var program = PlcProgram.parse(text, name -> new PlcProgram.LibrarySource(libraries.get(name), true));
        var offline = ParsedProgram.compile(text, name -> new ParsedProgram.LibrarySource(libraries.get(name), true));
        assertEquals(offline.networks(), program.networks(), file);
        assertEquals(offline.steps(), program.steps(), file);
        assertEquals(offline.transitions(), program.transitions(), file);
        assertEquals(offline.functions(), program.functions(), file);
        assertEquals(offline.functionBlocks(), program.functionBlocks(), file);
        assertEquals(offline.tasks(), program.tasks(), file);
        assertEquals(offline.unresolvedUses(), program.unresolvedUses(), file);
        assertEquals(offline.usesExternalRom(), program.usesExternalRom(), file);
        var header = ProgramText.parse(text);
        assertEquals(header.name(), pkg.name(), file);
        assertEquals(header.uses(), pkg.uses(), file);
        assertEquals(header.binds(), pkg.binds(), file);
        assertEquals(header.params(), pkg.params(), file);
        assertTrue(program.errors().isEmpty(), file + " " + program.errors());
        assertTrue(program.unresolvedUses().isEmpty(), file);
        Map<String, Double> overrides = file.equals("boundary/binding.mipl") ? Map.of("SP", 700.0) : Map.of();
        Map<String, Double> constants = new TreeMap<>(pkg.resolveParams(overrides));
        List<Run> runs = new ArrayList<>();
        for (var isa : PlcHardware.Isa.values()) {
            PlcVm vm = new PlcVm();
            vm.setInstructionLimit(10_000);
            vm.setRamLimits(4096, 32);
            vm.load(program, isa);
            vm.setConstants(constants);
            List<Frame> scans = new ArrayList<>();
            for (var input : inputs) scans.add(scan(vm, program.scanTicks(), input));
            runs.add(new Run(PlcCpuProfiles.of(isa).id(), PlcCompiler.estimateRomInstructions(program, isa), scans));
        }
        return new Sample(file, digest(text), hashes, constants, program.scanTicks(), runs);
    }

    private static List<Map<String, Double>> values(String key, double... values) {
        return Arrays.stream(values).mapToObj(v -> Map.of(key, v)).toList();
    }

    @Test
    void replayM6Scans() throws Exception {
        Map<String, List<Map<String, Double>>> cases = new LinkedHashMap<>();
        for (var name : PlcIsaBenchmarkTest.benchmarks().keySet()) {
            cases.put("benchmarks/" + name + ".mipl", List.of(Map.of(), Map.of()));
        }
        assertEquals(12, cases.size());
        String controllers = "examples/default_controllers/";
        cases.put(controllers + "furnace_thermostat.mipl", values("furnace.TEMP", 1450, 1480, 1510));
        cases.put(controllers + "gas_turbine_load.mipl", values("gt.RPM", 2600, 3000, 3400));
        cases.put(controllers + "tank_heater.mipl", values("tank.TEMP", 119, 120, 121));
        cases.put(controllers + "turbine_governor.mipl", values("turbine.RPM", 2700, 3000, 3300));
        cases.put("examples/tutorials/auto_maintenance.mipl", List.of(
                Map.of("crusher.JAW_PLATE.REMAINING", 0.07, "crusher.JAW_PLATE.SPARES", 2.0, "crusher.MAINT", 0.0),
                Map.of("crusher.JAW_PLATE.REMAINING", 0.08, "crusher.JAW_PLATE.SPARES", 0.0, "crusher.MAINT", 0.0)));
        cases.put("examples/tutorials/mining_rig_drain.mipl", List.of(
                Map.of("rig.FLOODED", 1.0, "rig.CUTTER_PICK.REMAINING", 0.04, "rig.CUTTER_PICK.SPARES", 4.0),
                Map.of("rig.FLOODED", 0.0, "rig.CUTTER_PICK.REMAINING", 0.05, "rig.CUTTER_PICK.SPARES", 4.0)));
        for (String name : List.of("eager", "lazy", "arrays", "bounds", "declared_bounds", "numeric", "library")) {
            cases.put("boundary/" + name + ".mipl", List.of(Map.of()));
        }
        cases.put("boundary/sfc.mipl", values("level", 0, 50, 50, 0));
        cases.put("boundary/timers.mipl", values("en", 1, 1, 0));
        cases.put("boundary/task.mipl", values("go", 1, 1, 0));
        cases.put("boundary/binding.mipl", values("炉.TEMP", 675, 701));

        List<String> lines = new ArrayList<>();
        for (var entry : cases.entrySet()) {
            Sample sample = capture(entry.getKey(), entry.getValue());
            lines.add(JSON.toJson(sample));
        }
        String output = System.getProperty("mi.recordM6");
        if (output != null) {
            Files.writeString(Files.createDirectories(Path.of(output)).resolve("scans.jsonl"), String.join("\n", lines) + "\n");
        } else {
            var expected = source("scans.jsonl").lines().toList();
            assertEquals(expected.size(), lines.size());
            for (int i = 0; i < lines.size(); i++) assertEquals(expected.get(i), lines.get(i), "scans.jsonl:" + (i + 1));
        }
    }
}
