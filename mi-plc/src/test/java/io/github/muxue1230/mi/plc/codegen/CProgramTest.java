package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.c.CHeaders;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static io.github.muxue1230.mi.plc.frontend.SourceLanguage.C;
import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class CProgramTest {
    private static final CpuProfiles PROFILES = CpuProfiles.defaults();

    private static List<DynamicTest> machines(Consumer<CpuModel> check) {
        var tests = new ArrayList<DynamicTest>();
        for (CpuModel m : values()) tests.add(DynamicTest.dynamicTest(m.name(), () -> check.accept(m)));
        return tests;
    }

    private static PlcMachine cold(CpuModel model, NativeProgram build) {
        byte[] image = build.image();
        assertArrayEquals(image, Mirm.write(Mirm.read(image)));
        var bios = PlcToolchainTest.boot(model, image);
        assertEquals(build.layout(), bios.layout());
        return new PlcMachine(bios, PROFILES, true);
    }

    private static PlcMachine run(CpuModel model, String source) {
        var program = PlcToolchain.compile(model.hardware, C, source);
        var plc = cold(model, program);
        var scan = plc.scan(1, Map.of(), PROFILES, 1000000, List.of());
        assertTrue(scan.success(), () -> scan.fault() + " " + program.linked().locate(scan.fault().pc()));
        return plc;
    }

    @TestFactory
    List<DynamicTest> controlLibraryAndColdStart() {
        return machines(m -> {
            String text = """
                    #include <miplcstd.h>
                    MI_SCAN(2);
                    MI_RETAIN int starts;
                    static mi_edge edge;
                    static mi_timer delay;
                    void scan(void) {
                        bool wet = mi_valid("rig.flooded") && mi_read_bool("rig.flooded");
                        if (mi_rising(&edge, wet)) ++starts;
                        mi_write_bool("drain.run", mi_ton(&delay, wet, 4));
                    }
                    """;
            var build = PlcToolchain.compile(m.hardware, C, text);
            assertEquals(2, build.ir().scanTicks());
            assertEquals(3, build.headers().size());
            assertTrue(build.assembly().contains("HLT"));
            var plc = cold(m, build);
            for (int i = 0; i < 6; i++) {
                boolean wet = i != 0 && i != 3;
                var scan = plc.scan(i * 2L, wet ? Map.of("rig.FLOODED", 1d) : Map.of(), PROFILES);
                assertTrue(scan.success(), () -> scan.fault() + " " + build.linked().locate(scan.fault().pc()));
                assertEquals(i == 2 || i == 5 ? 1d : 0d, scan.outputs().get("drain.RUN"));
                assertEquals(i == 0 ? 0 : i <= 3 ? 1 : 2, plc.inspect("starts"));
                assertEquals(wet ? 1 : 0, plc.inspect("edge.previous"));
            }
        });
    }

    @TestFactory
    List<DynamicTest> smallIntegersStructArraysAndRecursion() {
        return machines(m -> {
            var plc = run(m, """
                    #include <miplcstd.h>
                    typedef struct { int8_t a; uint16_t b; int32_t c; } Sample;
                    _Static_assert(sizeof(Sample) == 8, "MI layout");
                    enum { N = 4 };
                    Sample record = { .b = 65530, .a = -11 };
                    int16_t data[N] = { 2, -3, [3] = 7 };
                    int result, visits, bytes;
                    static int fact(int n) { return n < 2 ? 1 : n * fact(n - 1); }
                    void scan(void) {
                        int matrix[2][2] = {{1, 2}, {3, 4}};
                        for (int i = 0; i < N; ++i) {
                            if (i == 2) continue;
                            record.c += data[i];
                            visits++;
                        }
                        int *p = &matrix[0][0];
                        *(p + 2) += 5;
                        bytes = sizeof(data) + sizeof(matrix) + sizeof(record);
                        result = fact(5) + record.a + record.b + matrix[1][0];
                    }
                    """);
            assertEquals(3, plc.inspect("visits"));
            assertEquals(6, plc.inspect("record.c"));
            assertEquals(-11, plc.inspect("record.a"));
            assertEquals(65530, plc.inspect("record.b"));
            assertEquals(32, plc.inspect("bytes"));
            assertEquals(65647, plc.inspect("result"));
        });
    }

    @TestFactory
    List<DynamicTest> preprocessorAndVirtualHeaders() {
        return machines(m -> {
            var source = ProgramText.withLanguage("""
                    #include <factory:plant/tank.h>
                    #include "tuning.h"
                    int answer;
                    int main(void) {
                        answer = adjust(MULT(MULT(2, 2), 3));
                        return 0;
                    }
                    """, C);
            var libs = Map.of("factory:plant/tank.h", """
                            #include "limits.hx.h"
                            static int adjust(int x) { return x + LIMIT; }
                            """,
                    "factory:plant/limits.hx.h", """
                            #if defined(__MI_CISC__) && __MI_BITS__ >= 16
                            #define LIMIT 10
                            #elif __MI_RISC__
                            #define LIMIT 20
                            #else
                            #error unknown target
                            #endif
                            """, "tuning.h", "#define MULT(a,b) ((a)*(b))", "unused.h", "#error unused");
            var program = PlcToolchain.compile(m.hardware, C, source, IoCatalog.offline(), Map.of(), k -> null, libs);
            assertEquals(3, program.headers().size());
            assertFalse(program.headers().containsKey("unused.h"));
            var plc = cold(m, program);
            assertTrue(plc.scan(1, Map.of(), PROFILES).success());
            assertEquals(m == CISC_2 || m == CISC_3 ? 22 : 32, plc.inspect("answer"));
        });
    }
    @TestFactory
    List<DynamicTest> integerFastPathsPreserveTheFullWordAndTheSignOfTheRemainder() {
        return machines(model -> {
            var program = PlcToolchain.compile(model.hardware, C, """
                    int a, b, product, q, r, uq, ur;
                    void scan(void) {
                        product = a * b;
                        q = a / b;
                        r = a % b;
                        uq = (unsigned)a / (unsigned)b;
                        ur = (unsigned)a % (unsigned)b;
                    }
                    """);
            var plc = cold(model, program);
            int[] edges = {0, 1, -1, 3, -7, 127, 128, 255, -255, 256, -256, 257,
                    32767, 32768, -32768, 65535, -65535, 65536, -65536, 65537,
                    0x80000001, 0x40000000, Integer.MIN_VALUE, Integer.MAX_VALUE};
            var random = new java.util.Random(0x41ace);
            int n = edges.length, pairs = n * n;
            for (int i = 0; i < pairs + 256; i++) {
                int a = i < pairs ? edges[i / n] : random.nextInt();
                int b = i < pairs ? edges[i % n] : random.nextInt();
                if (b == 0) continue;
                assertTrue(plc.preset("a", a) && plc.preset("b", b));
                var scan = plc.scan(i + 1L, Map.of(), PROFILES, 1_000_000, List.of());
                String context = model + " " + a + " / " + b;
                assertNull(scan.fault(), context);
                assertEquals(a * b, plc.inspect("product"), context);
                assertEquals(a / b, plc.inspect("q"), context);
                assertEquals(a % b, plc.inspect("r"), context);
                assertEquals(Integer.divideUnsigned(a, b), plc.inspect("uq"), context);
                assertEquals(Integer.remainderUnsigned(a, b), plc.inspect("ur"), context);
            }
            assertTrue(plc.preset("b", 0));
            var fault = plc.scan(999, Map.of(), PROFILES, 1_000_000, List.of()).fault();
            assertEquals(io.github.muxue1230.mi.plc.cpu.CpuFault.Code.FAULT_DIVIDE_BY_ZERO, fault.code());
        });
    }

    @TestFactory
    List<DynamicTest> unsignedAndNarrowPromotions() {
        return machines(m -> {
            var plc = run(m, """
                    #include <stdint.h>
                    uint32_t hi = UINT32_MAX - 10U, divisor = 50001;
                    int quotient, remainder, lt, mask, left, right, sign, mix;
                    int16_t word = -30123;
                    uint16_t uword = 65531;
                    uint8_t b = 251;
                    int8_t sb = -71;
                    int count = 7;
                    void scan(void) {
                        quotient = hi / divisor;
                        remainder = hi % divisor;
                        lt = divisor < hi && hi > 99u && hi >= hi && !(hi <= divisor);
                        mask = (hi ^ 0x78ab9876U) & 0x7f0ff00f;
                        left = hi << count;
                        right = hi >> count;
                        sign = (int) hi >> count;
                        int16_t *p = &word;
                        *p -= 30000;
                        uword += 10;
                        mix = word + uword + b + sb;
                    }
                    """);
            assertEquals(Integer.divideUnsigned(-11, 50001), plc.inspect("quotient"));
            assertEquals(Integer.remainderUnsigned(-11, 50001), plc.inspect("remainder"));
            assertEquals(1, plc.inspect("lt"));
            assertEquals((-11 ^ 0x78ab9876) & 0x7f0ff00f, plc.inspect("mask"));
            assertEquals(-11 << 7, plc.inspect("left"));
            assertEquals(-11 >>> 7, plc.inspect("right"));
            assertEquals(-1, plc.inspect("sign"));
            assertEquals(5, plc.inspect("uword"));
            assertEquals((short) -60123 + 5 + 251 - 71, plc.inspect("mix"));
        });
    }

    @TestFactory
    List<DynamicTest> branchesSideEffectsAndControlFlow() {
        return machines(m -> {
            var plc = run(m, """
                    #include <stdbool.h>
                    int probe, result, selected, stopped, n = 2;
                    static int bump(void) { return ++probe; }
                    void scan(void) {
                        int limit = 4;
                        do {
                            if (limit == n) continue;
                            result += limit;
                        } while (--limit > 0);
                        if (n == 2 || bump()) selected++;
                        if (n > 4 && bump()) selected = 99;
                        int q = sizeof(bump());
                        switch (n) {
                            case 0: break;
                            case 2: selected += 10;
                            case 3: selected += q; break;
                            default: selected = -10;
                        }
                        const char name[] = "OK";
                        while (name[stopped]) ++stopped;
                        goto finish;
                        selected = bump();
                        finish: result += n == 2 ? 1 : bump();
                    }
                    """);
            assertEquals(9, plc.inspect("result"));
            assertEquals(15, plc.inspect("selected"));
            assertEquals(0, plc.inspect("probe"));
            assertEquals(2, plc.inspect("stopped"));
        });
    }

    @TestFactory
    List<DynamicTest> pidAndRealArithmetic() {
        return machines(m -> {
            var plc = run(m, """
                    #include <miplcstd.h>
                    #include <math.h>
                    MI_SCAN(4);
                    static mi_pid_state pid;
                    unsigned value = 0xB0000000U;
                    float control, sample, rounded;
                    unsigned back;
                    void scan(void) {
                        control = mi_pid(&pid, 60.f, 50.f, 2.f, 0.5f, 0.1f, 0.f, 100.f);
                        sample = (float)value;
                        back = (unsigned) sample;
                        rounded = roundf(sqrtf(fabsf(-control)));
                    }
                    """);
            assertEquals(21, plc.inspect("control"), 1e-5);
            assertEquals(1, plc.inspect("pid.sum"), 1e-5);
            assertEquals(0xb0000000L, plc.inspect("sample"));
            assertEquals(0xb0000000L, plc.inspect("back"));
            assertEquals(5, plc.inspect("rounded"));
        });
    }

    @TestFactory
    List<DynamicTest> runtimeIndexAndPointerFaultsNeverCommitWrites() {
        return machines(m -> {
            for (String body : List.of("array[index] = 1;", "*(int *)0x1000 = 1;", "*(int *)0x800 = 1;")) {
                var program = PlcToolchain.compile(m.hardware, C, """
                        #include <miplcstd.h>
                        int index = -1, array[2];
                        void scan(void) {
                            mi_write_bool("motor.run", true);
                        """ + body + "}");
                var plc = cold(m, program);
                var scan = plc.scan(1, Map.of(), PROFILES);
                assertFalse(scan.success(), body);
                assertEquals(Map.of("motor.RUN", 0d), scan.outputs());
            }
        });
    }

    @Test
    void diagnosticsAndHeaderIsolation() {
        assertEquals(C, SourceLanguage.fromFile("plant.c"));
        String text = ProgramText.selectLanguage("", C);
        assertTrue(text.contains("#include <miplcstd.h>"));
        assertNotNull(PlcToolchain.compile(RISC_1.hardware, text));
        for (String src : List.of("int a[3]; void scan(void){a[3] = 2;}", "void scan(void){++z;}",
                "void scan(void){ mi_write_i32(\"rig.auto\", 1); }",
                "void scan(void){ mi_write_i32(\"rig.ratio\", 5); }",
                "void scan(void){ const int k = 1; k = 3; }",
                "void scan(void){ break; }", "MI_SCAN(0); void scan(void){}",
                "#include \"../../outside.h\"\nvoid scan(void){}",
                "#define EXPLODE(x) x x x x x x x x x x\nvoid scan(void){EXPLODE(EXPLODE(EXPLODE(EXPLODE(EXPLODE(1))))) }")) {
            assertThrows(BuildException.class, () -> PlcToolchain.compile(CISC_2.hardware, C,
                    "#include <miplcstd.h>\n" + src), src);
        }
        for (String bad : List.of("../a.h", "C:/read.h", "/read.h", "miplcstd.h", "server:read.h", "a\\b.h"))
            assertThrows(BuildException.class, () -> CHeaders.snapshot(Map.of(bad, ""), false));
        var failed = assertThrows(BuildException.class, () -> PlcToolchain.compile(CISC_2.hardware, C,
                "#include <server:a.h>\nvoid scan(void){}", IoCatalog.offline(), Map.of(), k -> null,
                Map.of("server:a.h", "#include \"local.h\"", "local.h", "#error should never see local")));
        assertEquals("c.include", failed.diagnostic.code());
        assertEquals("server:a.h", failed.diagnostic.source());
    }
    @TestFactory
    List<DynamicTest> cCallsAssemblyAndAssemblyCallsC() {
        return machines(m -> {
            String source = """
                    extern int via_asm(int x);
                    int increment(int x) { return x + 1; }
                    int result;
                    void scan(void) { result = via_asm(0x100ff); }
                    """;
            String code = switch (m) {
                case RISC_1, RISC_2, RISC_3 -> "PUSH {LR}\nBL increment\nPOP {PC}";
                case CISC_2 -> """
                        MOV AX, [SP+2]
                        MOV DX, [SP+4]
                        PUSH DX
                        PUSH AX
                        CALL increment
                        ADD SP, 4
                        RET
                        """;
                case CISC_3 -> "MOV EAX, [ESP+4]\nPUSH EAX\nCALL increment\nADD ESP, 4\nRET";
            };
            var module = io.github.muxue1230.mi.plc.link.Assembler.assemble(m.hardware, "module." + m.hardware.isa().sourceExtension,
                    ".global via_asm\nvia_asm:\n" + code);
            var build = PlcToolchain.compile(m.hardware, C, source, IoCatalog.offline(), Map.of(), k -> null,
                    Map.of(), List.of(module));
            var plc = cold(m, build);
            assertTrue(plc.scan(1, Map.of(), PROFILES).success());
            assertEquals(0x10100, plc.inspect("result"));
            assertTrue(build.entries().containsKey("via_asm"));
            assertTrue(build.entries().containsKey("increment"));
        });
    }

    @Test
    void headersTravelWithEditablePackageButNotItsImage() {
        String source = ProgramText.withLanguage("""
                #include "local.h"
                #include <factory:boost.h>
                int result;
                void scan(void) { result = RATE * BOOST; }
                """, C);
        var project = new io.github.muxue1230.mi.plc.c.CProject(source, Map.of("local.h", "#define RATE 7"));
        String shared = ProgramText.decodeShareCode(ProgramText.encodeShareCode(project.pack()));
        assertEquals(project, io.github.muxue1230.mi.plc.c.CProject.unpack(shared));
        var hw = RISC_2.hardware;
        var first = PlcToolchain.compile(hw, C, shared, IoCatalog.offline(), Map.of(), k -> null,
                Map.of("factory:boost.h", "#define BOOST 6"));
        var second = PlcToolchain.compile(hw, C, source, IoCatalog.offline(), Map.of(), k -> null,
                Map.of("factory:boost.h", "#define BOOST 6", "local.h", "#define RATE 7"));
        assertArrayEquals(first.image(), second.image());
        assertEquals(first.headers(), second.headers());
        assertThrows(BuildException.class, () -> PlcToolchain.compile(hw, C, shared));
        var machine = cold(RISC_2, first);
        assertTrue(machine.scan(0, Map.of(), PROFILES).success());
        assertEquals(42, machine.inspect("result"));
    }
    @TestFactory
    List<DynamicTest> structCopiesReturnSlotsAndVariableArguments() {
        return machines(m -> {
            var machine = run(m, """
                    #include <stdarg.h>
                    typedef struct { short stage; int setting; } Valve;
                    Valve ref = {1, 0x10003};
                    int result, phase;
                    float sample;
                    Valve tune(Valve in, int d) {
                        in.stage++;
                        in.setting += d;
                        return in;
                    }
                    int sum(int n, ...) {
                        va_list cursor, backup;
                        va_start(cursor, n);
                        va_copy(backup, cursor);
                        int s = 0;
                        for (int i = 0; i < n; ++i) s += va_arg(cursor, int);
                        sample = va_arg(cursor, float);
                        s += va_arg(backup, int);
                        va_end(backup);
                        va_end(cursor);
                        return s;
                    }
                    void scan(void) {
                        Valve adjusted = tune(ref, 12);
                        phase = adjusted.stage;
                        result = sum(3, (signed char)-8, adjusted.setting, 66, 2.5f);
                    }
                    """);
            assertEquals(0x10003, machine.inspect("ref.setting"));
            assertEquals(1, machine.inspect("ref.stage"));
            assertEquals(2, machine.inspect("phase"));
            assertEquals(0x10003 + 12 - 16 + 66, machine.inspect("result"));
            assertEquals(2.5, machine.inspect("sample"));
        });
    }
    @Test void macrosCanNamePointsAndSelectHeaders() {
        var program = PlcToolchain.compile(CISC_2.hardware, C, """
                #define CONTROL <miplcstd.h>
                #include CONTROL
                #define READ(p) mi_read(#p)
                #define VALVE(i) valve_##i
                int VALVE(4);
                void scan(void) { VALVE(4) = READ(tank.LEVEL) > 3.0f; }
                """);
        var machine = cold(CISC_2, program);
        var scan = machine.scan(0, Map.of("tank.LEVEL", 10d), PROFILES);
        assertTrue(scan.success());
        assertEquals(List.of("tank.LEVEL"), scan.reads());
        assertEquals(1, machine.inspect("valve_4"));
    }

    @TestFactory
    List<DynamicTest> cStationAndSpiCallsUseTheNativeMailboxOnEveryCpu() {
        return machines(model -> {
            var source = """
                    #include <miplcstd.h>
                    int adc, rate, wrote, running, refused, again;
                    void scan(void) {
                        mi_spi_reply v = mi_spi(0, MI_ADC_READ);
                        if (v.ok && v.clocks == 64) adc = v.rx;
                        mi_plc_reply s = mi_plc_status("line");
                        if (s.ok && s.control) rate = s.rate;
                        wrote = mi_plc_flash("line").accepted;
                        running = mi_plc_start("line").running;
                        refused = mi_plc_stop("line").err;
                        again = mi_plc_status("spare").rate;
                    }
                    """;
            var program = PlcToolchain.compile(model.hardware, C, source);
            var plc = cold(model, program);
            var names = List.of("mi:spi", "mi:plc_status", "mi:plc_flash", "mi:plc_start", "mi:plc_stop", "mi:plc_status");
            var receipts = List.<PlcMachine.Receipt>of();
            for (int i = 0; i < names.size(); i++) {
                var scan = plc.scan(i + 1, Map.of(), PROFILES, 100000, receipts);
                assertTrue(scan.success(), () -> "" + scan.fault());
                assertEquals(1, scan.requests().size());
                var call = scan.requests().getFirst();
                assertEquals(names.get(i), call.command());
                if (i == 0) assertEquals(Map.of("SLOT", 0d, "FRAME", 4096d), call.numbers());
                else assertEquals(Map.of("DEVICE", i == 5 ? "spare" : "line"), call.strings());
                var data = switch (i) {
                    case 0 -> Map.of("CLOCKS", 64d, "RX", 3003d);
                    case 1 -> Map.of("CONTROL", 1d, "RATE", 1024d);
                    case 2 -> Map.of("ACCEPTED", 1d);
                    case 3 -> Map.of("RUNNING", 1d);
                    case 5 -> Map.of("RATE", 8192d);
                    default -> Map.<String, Double>of();
                };
                receipts = List.of(new PlcMachine.Receipt(call.request(), i != 4, 0, data));
            }
            var end = plc.scan(7, Map.of(), PROFILES, 100000, receipts);
            assertTrue(end.success() && end.requests().isEmpty());
            assertEquals(3003, plc.inspect("adc"));
            assertEquals(1024, plc.inspect("rate"));
            assertEquals(1, plc.inspect("wrote"));
            assertEquals(1, plc.inspect("running"));
            assertEquals(1, plc.inspect("refused"));
            assertEquals(8192, plc.inspect("again"));
        });
    }

    @Test
    void cNetworkTargetMustBeAnExplicitNonemptyLabel() {
        for (String expression : List.of("name", "\"\"")) {
            assertThrows(BuildException.class, () -> PlcToolchain.compile(RISC_2.hardware, C,
                    "#include <miplcstd.h>\nvoid scan(void){char name[4]; mi_plc_start(" + expression + ");}"));
        }
    }
}
