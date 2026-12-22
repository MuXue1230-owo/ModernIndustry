package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.frontend.SourceLanguage.*;
import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class PlcToolchainTest {
    static final Bios.Options IO = new Bios.Options(f -> true, f -> true, null, null, null);

    static Bios boot(CpuModel model, byte[] image) {
        var hardware = new Hardware(model.hardware, 262144, List.of(65536), List.of(8192));
        var post = Bios.post(hardware, image, null, new byte[Region.IO_OUT.size()], IO);
        assertTrue(post.ready(), () -> model + " " + post.failure());
        return post.machine();
    }

    static double result(Processor cpu, NativeProgram build, String name) {
        var s = build.ir().symbols().get(name);
        assertNotNull(s, name);
        int bits = cpu.bus().read(s.offset(), s.bytes());
        return s.type() == Scalar.Type.REAL ? (double) Float.intBitsToFloat(bits) : bits;
    }

    static void scan(Bios bios, NativeProgram program, int i, Map<String, Double> input) {
        assertEquals(program.layout(), bios.layout());
        Processor cpu = bios.cpu();
        int ticks = program.ir() == null ? 4 : program.ir().scanTicks();
        bios.beginScan(i, (long) ticks * i, ticks * 50);
        for (var io : cpu.boot().metadata().io()) {
            if (io.output()) continue;
            double n = io.validity() ? (input.containsKey(io.sampleName()) ? 1 : 0)
                    : input.getOrDefault(io.name(), 0.0);
            int bits = io.type() == Scalar.Type.REAL ? Float.floatToIntBits((float) n) : (int) n;
            cpu.bus().initialize(io.address(), ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bits).array());
        }
        cpu.startAt(cpu.boot().entry());
        cpu.run(100_000_000);
        assertNull(cpu.fault(), () -> cpu.fault() + " " + program.linked().locate(cpu.fault().pc()));
        assertEquals(Processor.Status.HALTED, cpu.status());
        assertEquals(0, cpu.callDepth());
        assertEquals(cpu.boot().stackTop(), cpu.register(program.linked().target().isa().name().equals("RISC") ? 13 : 4));
    }

    static String fixture(String file) {
        try (var input = PlcToolchainTest.class.getResourceAsStream("/plc/m6/" + file)) {
            assertNotNull(input, file);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new AssertionError(ex);
        }
    }

    @Test
    void coldBootBothAssemblyLanguagesWithoutSource() {
        for (CpuModel m : CpuModel.values()) {
            boolean risc = m.hardware.isa() == io.github.muxue1230.mi.plc.Target.Isa.RISC;
            String code = "#!MI-PLC 2\n.global main\nmain:\n" + (risc ? "MOV R0, #42" :
                    "MOV " + (m.hardware.bits() == 16 ? "AX" : "EAX") + ", 42") + "\nHLT";
            var lang = risc ? RISC_ASM : CISC_ASM;
            assertEquals(lang, SourceLanguage.fromFile("path/app." + lang.extension()));
            var build = PlcToolchain.compile(m.hardware, lang, code);
            byte[] media = build.image();
            assertArrayEquals(media, Mirm.write(Mirm.read(media)));
            var cpu = boot(m, media).cpu();
            cpu.run(200);
            assertNull(cpu.fault());
            assertEquals(42, cpu.register(0));
            assertEquals(Processor.Status.HALTED, cpu.status());
            assertThrows(BuildException.class, () -> PlcToolchain.compile(m.hardware, risc ? CISC_ASM : RISC_ASM, code));
        }
    }

    @Test
    void allSourceEntriesProduceAssemblyAndExecutableBytes() {
        Map<SourceLanguage, String> examples = Map.of(
                BASIC, "如果 液位 > 3 则 启动 泵 否则 停止 泵",
                LADDER, "[1] [1] -> (x)",
                FBD, "t := CTU(CU := 1, PV := 1)\nx := t.Q;",
                SFC, "STEP 起始 INITIAL : x := 1\nSTEP 空闲 : x := 0\nTRANS 起始 -> 空闲 : 0",
                ST, "x := 1;",
                MIXED, "[1] -> (a)\nx := a;");
        for (var model : CpuModel.values()) {
            examples.forEach((language, source) -> {
                var build = PlcToolchain.compile(model.hardware, language, source);
                assertTrue(build.assembly().contains(".global main\nmain:"));
                assertArrayEquals(build.image(), PlcToolchain.compile(model.hardware, language, source).image());
                var bios = boot(model, build.image());
                scan(bios, build, 1, Map.of("液位", 4d));
                if (language == BASIC) {
                    var pump = bios.cpu().boot().metadata().io().stream().filter(p -> p.output()).findFirst().orElseThrow();
                    assertEquals("泵.RUN", pump.name());
                    assertEquals(1, bios.cpu().bus().read(pump.address(), 4));
                } else assertEquals(1, result(bios.cpu(), build, "x"), model + " " + language);
            });
        }
    }

    @Test
    void realRemainderDoesNotNarrowQuotientEvenOnFpuMachines() {
        for (var model : CpuModel.values()) {
            var build = PlcToolchain.compile(model.hardware, ST, "a := -107374182400.0; x := a MOD 3.0;");
            var bios = boot(model, build.image());
            scan(bios, build, 1, Map.of());
            assertEquals(-107374182400.0f % 3.0f, result(bios.cpu(), build, "x"), model.name());
        }
    }

    @TestFactory
    List<DynamicTest> executeActualImagesForEachPhysicalCpu() {
        List<DynamicTest> tests = new ArrayList<>();
        for (CpuModel m : CpuModel.values()) {
            tests.add(DynamicTest.dynamicTest(m + " mining", () -> {
                var build = PlcToolchain.compile(m.hardware, ST, fixture("examples/tutorials/mining_rig_drain.mipl"));
                var bios = boot(m, build.image());
                for (int i = 1; i <= 2; i++) {
                    scan(bios, build, i, Map.of("rig.FLOODED", i == 1 ? 1d : 0d, "rig.CUTTER_PICK.REMAINING", .04,
                            "rig.CUTTER_PICK.SPARES", 4d));
                    for (var io : bios.cpu().boot().metadata().io()) {
                        if (!io.output()) continue;
                        int expected = switch (io.name()) {
                            case "drain.RUN" -> 2 - i;
                            case "rig.RUN" -> 0;
                            case "rig.CUTTER_PICK.REPLACE" -> 1;
                            default -> throw new AssertionError(io);
                        };
                        assertEquals(expected, bios.cpu().bus().read(io.address(), 4), io.name());
                    }
                }
            }));
            tests.add(DynamicTest.dynamicTest(m + " word arithmetic", () -> {
                var b = PlcToolchain.compile(m.hardware, ST, """
                        VAR a : INT := -123456789; b : INT := 12345;
                        sum, diff, prod, quot, rem : INT;
                        id1 : ID := 16777217; id2 : ID := 16777216;
                        ordered, distinct : BOOL; END_VAR
                        sum := a + b;
                        diff := a - b;
                        prod := a * b;
                        quot := a / b;
                        rem := a MOD b;
                        ordered := a < b AND id1 > id2;
                        distinct := id1 <> id2;
                        """);
                var bios = boot(m, b.image());
                scan(bios, b, 1, Map.of());
                int a = -123456789, v = 12345;
                assertEquals(a + v, result(bios.cpu(), b, "sum"));
                assertEquals(a - v, result(bios.cpu(), b, "diff"));
                assertEquals(a * v, result(bios.cpu(), b, "prod"));
                assertEquals(a / v, result(bios.cpu(), b, "quot"));
                assertEquals(a % v, result(bios.cpu(), b, "rem"));
                assertEquals(1, result(bios.cpu(), b, "ordered"));
                assertEquals(1, result(bios.cpu(), b, "distinct"));
            }));
            for (String shortName : List.of("lazy", "arrays", "bounds", "declared_bounds", "timers")) {
                tests.add(DynamicTest.dynamicTest(m + " " + shortName, () -> {
                    var b = PlcToolchain.compile(m.hardware, MIXED, fixture("boundary/" + shortName + ".mipl"));
                    var bios = boot(m, b.image());
                    if (shortName.endsWith("bounds")) {
                        bios.cpu().run(50000);
                        assertEquals(CpuFault.Code.FAULT_INDEX, bios.cpu().fault().code());
                        return;
                    }
                    scan(bios, b, 1, Map.of("en", 1d));
                    switch (shortName) {
                        case "lazy" -> {
                            assertEquals(10, result(bios.cpu(), b, "x"));
                            assertEquals(20, result(bios.cpu(), b, "y"));
                            assertEquals(20, result(bios.cpu(), b, "z"));
                        }
                        case "arrays" -> assertEquals(31, result(bios.cpu(), b, "out"));
                        case "timers" -> {
                            assertEquals(0, result(bios.cpu(), b, "out"));
                            scan(bios, b, 2, Map.of("en", 1d));
                            assertEquals(2, result(bios.cpu(), b, "out"));
                            scan(bios, b, 3, Map.of("en", 0d));
                            assertEquals(0, result(bios.cpu(), b, "out"));
                        }
                    }
                }));
            }
        }
        return tests;
    }

    @Test
    void previouslySuccessfulPeriodicJobsStillMeetTheStockWatchdog() {
        var profiles = CpuProfiles.defaults();
        var common = List.of("02_batch_dosing_timers", "03_ladder_safety_interlock", "06_fb_cascade_controllers");
        for (var name : fixture("benchmarks/index.txt").lines().toList()) {
            for (var model : List.of(RISC_2, CISC_2, RISC_3, CISC_3)) {
                if (model == RISC_2 && !common.contains(name)) continue;
                if (model == CISC_2 && !common.contains(name) && !name.equals("01_pid_furnace_bank")) continue;
                var source = fixture("benchmarks/" + name + ".mipl");
                var image = PlcToolchain.compile(model.hardware, MIXED, source).image();
                var machine = new PlcMachine(boot(model, image), profiles, false);
                var first = machine.scan(machine.layout().scanTicks(), Map.of(), profiles);
                assertTrue(first.success(), () -> model + " " + name + " " + first);
                assertEquals(Processor.Status.HALTED, machine.bios().cpu().status());
            }
        }
    }

    @TestFactory
    List<DynamicTest> legacyBenchmarks() {
        List<DynamicTest> tests = new ArrayList<>();
        double[] first = {93.2, 45, 5, 213, 33, 11.2, 9, 30, 454, 2221, 5942, 211};
        double[] second = {94.4, 46, 5, 213, 33, 11.4, 9, 30, 454, 2221, 5942, 211};
        for (var name : fixture("benchmarks/index.txt").lines().toList()) {
            int index = Integer.parseInt(name.substring(0, 2)) - 1;
            for (var m : List.of(RISC_2, CISC_2, RISC_3, CISC_3)) {
                tests.add(DynamicTest.dynamicTest(m + " " + name, () -> {
                    var b = PlcToolchain.compile(m.hardware, MIXED, fixture("benchmarks/" + name + ".mipl"));
                    var bios = boot(m, b.image());
                    for (int i = 1; i <= 2; i++) {
                        scan(bios, b, i, Map.of());
                        assertEquals(i == 1 ? first[index] : second[index], result(bios.cpu(), b, "out"), 0.0005);
                    }
                }));
            }
        }
        return tests;
    }
}
