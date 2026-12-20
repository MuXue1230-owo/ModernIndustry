package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.c.CHeaders;
import io.github.muxue1230.mi.plc.c.CProject;
import io.github.muxue1230.mi.plc.cpu.CpuFault;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.Binary;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Stream;

import static io.github.muxue1230.mi.plc.codegen.PlcToolchainTest.boot;
import static org.junit.jupiter.api.Assertions.*;

class ProgramSourceMapTest {
    private static final CpuProfiles PROFILES = CpuProfiles.defaults();
    private static final String ST = """
            VAR a, b, c, d : INT; END_VAR
            a := 9;
            b := a / 3;
            c := 0;
            d := b / c;
            """;
    private static final String HEADER = "static int ratio(int n, int d) {\n    return n / d;\n}\n";
    private static final String APP = "#include \"calc.h\"\nint zero, result;\nvoid scan(void) { result = ratio(12, zero); }";

    @TestFactory
    Stream<DynamicTest> bothIsasTraceOnlyTheFailedCallEvenOnAWorkerCopy() {
        return Arrays.stream(CpuModel.values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var source = new CProject(APP, Map.of("calc.h", HEADER)).pack();
            var c = PlcToolchain.compile(model.hardware, SourceLanguage.C, source);
            var where = locate(model, source, c);
            assertEquals(new ProgramSourceMap.Site(ProgramSourceMap.project(source), "calc.h",
                    CHeaders.digest(HEADER), 2, 14, 15), where);
            var st = PlcToolchain.compile(model.hardware, SourceLanguage.ST, ST);
            var line = locate(model, ST, st);
            assertEquals("", line.source());
            assertEquals(5, line.line());
            assertEquals(6, line.column());
        }));
    }

    private static ProgramSourceMap.Site locate(CpuModel model, String text, NativeProgram program) {
        byte[] image = program.image();
        byte[] map = ProgramSourceMap.encode(program, image, text);
        assertTrue(map.length > 0 && map.length <= ProgramSourceMap.LIMIT);
        assertArrayEquals(map, ProgramSourceMap.encode(program, image, text));
        assertArrayEquals(image, program.image());
        var machine = new PlcMachine(boot(model, image), PROFILES, false);
        var plain = machine.detached(null, PROFILES);
        machine.traceFaults();
        var worker = machine.detached(null, PROFILES);
        assertArrayEquals(plain.save(), worker.save());
        var result = worker.scan(4, Map.of(), PROFILES);
        assertEquals(CpuFault.Code.FAULT_DIVIDE_BY_ZERO, result.fault().code());
        assertEquals(plain.scan(4, Map.of(), PROFILES), result);
        assertEquals(result.fault().pc(), plain.faultSourcePc());
        assertNull(machine.fault());
        var site = ProgramSourceMap.locate(map, machine.identity(), text, worker.faultSourcePc());
        assertNotNull(site);
        return site;
    }

    @Test void sharedHeadersIdentifyTheExactVersionUsedAtBuildTime() {
        var model = CpuModel.CISC_2;
        String source = APP.replace("\"calc.h\"", "<demo:calc.h>");
        var program = PlcToolchain.compile(model.hardware, SourceLanguage.C, source, IoCatalog.offline(),
                Map.of(), name -> null, Map.of("demo:calc.h", HEADER));
        var site = locate(model, source, program);
        assertEquals("demo:calc.h", site.source());
        assertEquals(CHeaders.digest(HEADER), site.fileDigest());
        assertNotEquals(CHeaders.digest("// changed\n" + HEADER), site.fileDigest());
    }

    @Test void oldLineTablesRemainUsableButNeverFabricateAMapHash() {
        var prior = new Binary.Writer(256);
        String id = Binary.digest(new byte[]{42});
        prior.u8(1);
        prior.string(id);
        prior.string(ProgramSourceMap.project(ST));
        prior.u8(1);
        prior.string("");
        prior.string("");
        prior.u16(1);
        prior.i32(4096);
        prior.i32(4100);
        prior.u8(0);
        prior.u16(3);
        prior.u16(6);
        prior.u16(7);
        byte[] bytes = Binary.checked(prior.finish());
        var legacy = ProgramSourceMap.locate(bytes, id, ST, 4097);
        assertNotNull(legacy);
        assertEquals(3, legacy.line());
        assertEquals("", ProgramSourceMap.mapDigest(bytes, id, ST));
    }

    @Test void aHeaderCommentCanChangeTheMapWithoutChangingTheExecutableImage() {
        var model = CpuModel.CISC_2;
        String app = APP.replace("\"calc.h\"", "<demo:calc.h>");
        var first = PlcToolchain.compile(model.hardware, SourceLanguage.C, app, IoCatalog.offline(), Map.of(),
                name -> null, Map.of("demo:calc.h", HEADER));
        var second = PlcToolchain.compile(model.hardware, SourceLanguage.C, app, IoCatalog.offline(), Map.of(),
                name -> null, Map.of("demo:calc.h", HEADER + "// note\n"));
        assertArrayEquals(first.image(), second.image());
        assertFalse(Arrays.equals(first.symbolMap(), second.symbolMap()));
        String id = Binary.digest(first.image());
        var lines = ProgramSourceMap.encode(first, first.image(), app);
        assertEquals(Binary.digest(first.symbolMap()), ProgramSourceMap.mapDigest(lines, id, app));
        assertEquals("", ProgramSourceMap.mapDigest(lines, id, app + " "));
        assertEquals("", ProgramSourceMap.mapDigest(lines, Binary.digest(new byte[0]), app));
        var truncated = Arrays.copyOf(lines, lines.length - 5);
        assertEquals("", ProgramSourceMap.mapDigest(Binary.checked(truncated), id, app));
        lines[0] ^= 1;
        assertEquals("", ProgramSourceMap.mapDigest(lines, id, app));
    }

    @Test void corruptStaleAndOutOfRangeMapsDoNotGiveFalseLocations() {
        var program = PlcToolchain.compile(CpuModel.RISC_2.hardware, SourceLanguage.ST, ST);
        byte[] image = program.image();
        String id = Binary.digest(image);
        byte[] map = ProgramSourceMap.encode(program, image, ST);
        int first = program.entries().get("scan");
        assertNotNull(ProgramSourceMap.locate(map, id, ST, first));
        assertNull(ProgramSourceMap.locate(map, id, ST + " ", first));
        assertNull(ProgramSourceMap.locate(map, Binary.digest(new byte[0]), ST, first));
        assertNull(ProgramSourceMap.locate(map, id, ST, first - 1));
        assertNull(ProgramSourceMap.locate(map, id, ST, first + program.programBytes()));
        assertNull(ProgramSourceMap.locate(new byte[ProgramSourceMap.LIMIT + 1], id, ST, first));
        for (int i = 0; i < map.length - 4; i++) {
            byte[] cut = Arrays.copyOf(map, i);
            assertNull(ProgramSourceMap.locate(cut, id, ST, first));
            assertNull(ProgramSourceMap.locate(Binary.checked(cut), id, ST, first));
        }
        map[map.length - 1] ^= 1;
        assertNull(ProgramSourceMap.locate(map, id, ST, first));
        byte[] body = Arrays.copyOf(map, map.length - 4);
        body[body.length - 1] = body[body.length - 2] = 0;
        assertNull(ProgramSourceMap.locate(Binary.checked(body), id, ST, first));
    }
}
