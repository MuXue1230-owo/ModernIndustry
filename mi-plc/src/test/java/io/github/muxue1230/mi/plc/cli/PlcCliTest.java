package io.github.muxue1230.mi.plc.cli;

import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Mirm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.github.muxue1230.mi.plc.profile.CpuModel.RISC_2;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class PlcCliTest {
    @TempDir Path dir;
    private String run(int expected, String... args) {
        var bytes = new ByteArrayOutputStream();
        var out = new PrintStream(bytes, true, UTF_8);
        assertEquals(expected, PlcCli.run(args, out, out), () -> bytes.toString(UTF_8));
        return bytes.toString(UTF_8);
    }

    @Test
    void gbrExampleRunsFromResetWithoutAMainImage() {
        String src = Path.of("examples", "boot-gbr.c").toString();
        String result = run(0, "test", src, "--cpu", "risc_3", "--ram", "1048576", "--scans", "24",
                "--expect", "@RESIDENT=1", "--expect", "@CPU_HZ=16000000", "--expect", "@VIDEO_FORMAT=2",
                "--expect", "@VIDEO_BASE=268500992");
        assertTrue(result.contains("POST=RESIDENT"));
        assertTrue(result.contains("video=gbr888"));
        assertTrue(result.contains("PC=0x"));
        assertTrue(result.contains("Board ticks=24"));
        assertFalse(result.contains("SPI frames="));
        run(0, "test", src, "--cpu", "risc_3", "--ram", "65536", "--expect", "@HOLD=1");
    }

    @Test
    void lastPageExampleChecksEachSkuBothAtCapacityAndWithMixedMemory() {
        String src = Path.of("examples", "clock-page.c").toString();
        for (var cpu : CpuModel.values()) {
            int hz = switch (cpu) {
                case RISC_1 -> 1_000_000;
                case RISC_2, CISC_2 -> 4_000_000;
                case RISC_3, CISC_3 -> 16_000_000;
            };
            run(0, "test", src, "--cpu", cpu.id, "--ram", "268435456", "--scans", "2",
                    "--expect", "capacity=268435456", "--expect", "passes=2", "--expect", "echo=2",
                    "--expect", "cpu_hz=" + hz, "--expect", "ram_hz=16000000");
            run(0, "test", src, "--cpu", cpu.id, "--ram", "67108864,8388608,1048576,262144", "--scans", "2",
                    "--expect", "capacity=76808192", "--expect", "echo=2",
                    "--expect", "cpu_hz=" + hz, "--expect", "ram_hz=1000000");
        }
    }

    @Test
    void cFirmwareControlsClockAndPagesOnTheActualCli() throws IOException {
        var source = dir.resolve("board.c");
        Files.writeString(source, """
                #!MI-PLC 2
                #@target bios
                #@language c
                #include <miplcstd.h>
                void scan(void) {
                    mi_reg_write(MI_CPU_HZ, mi_reg_read(MI_CPU_MAX));
                    mi_reg_write(0x9000, MI_RAM_BASE + mi_reg_read(MI_RAM_BYTES) - MI_PAGE_SIZE + 3);
                    mi_reg_write(MI_MMU, 0x9000);
                    mi_reg_write(MI_MMU + MI_PAGE_FIRST, 0xa000);
                    mi_reg_write(MI_MMU + MI_PAGE_COUNT, 1);
                    volatile uint8_t *last = (volatile uint8_t *)0xafff;
                    *last = 83;
                    mi_bios_hold(*last);
                }
                """);
        for (var id : List.of("risc_3", "cisc_3", "cisc_2", "risc_2", "risc_1")) {
            var text = run(0, "test", source.toString(), "--cpu", id, "--ram", "268435456",
                    "--expect", "@HOLD=83", "--expect", "@RAM_BYTES=268435456",
                    "--expect", "@RAM_HZ=16000000", "--expect", "@CPU_HZ="
                            + (id.endsWith("3") ? 16000000 : id.endsWith("2") ? 4000000 : 1000000));
            assertTrue(text.contains("POST=HOLD"));
        }
        run(0, "test", source.toString(), "--cpu", "risc_3", "--ram", "67108864,1048576,8388608",
                "--expect", "@RAM_HZ=4000000", "--expect", "@HOLD=83");
        run(1, "test", source.toString(), "--ram", "268451840", "--expect", "@HOLD=83");
    }

    @Test
    void outputIsMirmAndFailuresLeaveSourceAndOldBinaryAlone() throws IOException {
        Path src = dir.resolve("控制.st");
        String text = "VAR x : INT := 16777216; END_VAR\ny := 0.1;\n";
        Files.writeString(src, text);
        String file = src.toString();
        assertTrue(run(0, "ir", file).contains("SCAN"));
        assertTrue(run(0, "asm", file).contains("main:"));
        run(0, "check", file);
        Path image = dir.resolve("控制.mirm");
        assertFalse(Files.exists(image));
        run(0, "build", file, "--cpu", "risc_2");
        var old = Files.readAllBytes(image);
        assertArrayEquals(PlcToolchain.compile(RISC_2.hardware, SourceLanguage.ST, text).image(), old);
        assertTrue(run(0, "verify", image.toString()).contains("MIRM="));
        run(0, "test", image.toString(), "--expect", "x=16777216", "--expect", "y=0.1");
        run(2, "test", image.toString(), "--expect", "x=16777217");
        run(1, "build", file, "-o", dir.resolve("bad.txt").toString());
        run(1, "build", file, "--asm", file);
        assertEquals(text, Files.readString(src));
        Files.writeString(src, "x := ;");
        assertTrue(run(1, "build", file).contains(":1:"));
        assertArrayEquals(old, Files.readAllBytes(image));
        old[old.length - 1] ^= 1;
        Files.write(image, old);
        assertTrue(run(1, "verify", image.toString()).contains("POST_07_CRC_FAIL"));
    }

    @Test
    void combinedSimulationAndAssertionsMatchBothSegmentsOfTheBuiltImage() throws IOException {
        Path src = dir.resolve("input.st");
        Files.writeString(src, "VAR x : INT; END_VAR\nx := x + 1;");
        String both = "risc_2,cisc_2";
        run(0, "build", src.toString(), "--cpu", both);
        var image = Mirm.read(Files.readAllBytes(dir.resolve("input.mirm")));
        var risc = io.github.muxue1230.mi.plc.Target.Isa.RISC;
        var cisc = io.github.muxue1230.mi.plc.Target.Isa.CISC;
        assertFalse(java.util.Arrays.equals(image.text(risc).bytes(), image.text(cisc).bytes()));
        for (String cpu : both.split(",")) {
            var single = dir.resolve(cpu + ".mirm");
            run(0, "build", src.toString(), "--cpu", cpu, "-o", single.toString());
            var selected = cpu.startsWith("risc") ? risc : cisc;
            var standalone = Mirm.read(Files.readAllBytes(single));
            assertArrayEquals(standalone.text(selected).bytes(), image.text(selected).bytes());
            assertNull(standalone.text(selected == risc ? cisc : risc));
        }
        for (String cmd : List.of("simulate", "test", "analyze")) {
            String report = run(0, cmd, src.toString(), "--cpu", both, "--scans", "3", "--expect", "x=3");
            assertTrue(report.contains("risc_2 MIRM=") && report.contains("cisc_2 MIRM="));
            assertEquals(2, report.lines().filter(l -> l.startsWith("scans=3 ")).count());
            assertEquals(report, run(0, cmd, dir.resolve("input.mirm").toString(), "--cpu", both,
                    "--scans", "3", "--expect", "x=3"));
        }
        run(2, "test", src.toString(), "--cpu", both, "--expect", "x=0");
        run(1, "asm", src.toString(), "--cpu", both);
    }

    @Test
    void singleTargetAssemblersLinkAndExecuteImagesWithoutAnySource() throws IOException {
        for (var isa : List.of("r", "c")) {
            boolean risc = isa.equals("r");
            Path src = dir.resolve("rom.m" + isa + "asm");
            Files.writeString(src, ".global main\nmain:\n" + (risc ? "MOV R0, #42" : "MOV AX, 42") + "\nHLT\n");
            run(0, "assemble", src.toString());
            run(0, "link", dir.resolve("rom.m" + isa + "obj").toString());
            Path image = dir.resolve("rom.mirm");
            byte[] linked = Files.readAllBytes(image);
            run(0, "build", src.toString());
            assertArrayEquals(linked, Files.readAllBytes(image));
            Files.delete(src);
            assertTrue(run(0, "disasm", image.toString()).contains("HLT"));
            run(0, "test", image.toString(), "--expect", risc ? "@R0=42" : "@EAX=42");
            run(1, "simulate", image.toString(), "--cpu", risc ? "cisc_2" : "risc_2");
        }
    }

    @Test
    void offlinePinsMatchTheGamesFieldSpellingAndKeepTheDeviceLabel() throws IOException {
        Path source = dir.resolve("pins.mipl");
        Files.writeString(source, "pump.run := sensor.auto;");
        run(0, "build", source.toString(), "--cpu", "cisc_2,risc_2");
        String image = dir.resolve("pins.mirm").toString();
        assertEquals(2, run(0, "test", image, "--input", "sensor.auto=1", "--expect", "pump.rUn=1")
                .lines().filter(l -> l.equals("pump.rUn=1.0")).count());
        run(0, "test", source.toString(), "--input", "sensor.AuTo=0", "--expect", "pump.run=0");
        assertTrue(run(1, "simulate", image, "--input", "Sensor.auto=1").contains("Unknown input Sensor.auto"));
        assertTrue(run(1, "simulate", image, "--input", "sensor.auto=0", "--input", "sensor.AUTO=1")
                .contains("Duplicate input sensor.AUTO"));
        assertTrue(run(1, "test", image, "--expect", "pump.run=0", "--expect", "pump.RUN=0")
                .contains("Duplicate output pump.RUN"));
    }

    @Test
    void dualTargetAnalysisAndWatchdogAreBudgeted() throws IOException {
        var src = dir.resolve("dual.mipl");
        Files.writeString(src, "pump.run := sensor.auto;");
        run(0, "build", src.toString(), "--cpu", "cisc_2,risc_2");
        var rom = dir.resolve("dual.mirm");
        assertEquals(3, Mirm.read(Files.readAllBytes(rom)).arch());
        assertEquals(2, run(0, "test", rom.toString(), "--input", "sensor.AUTO=1", "--expect", "pump.RUN=1")
                .lines().filter(l -> l.equals("pump.RUN=1.0")).count());
        assertTrue(run(0, "analyze", rom.toString(), "--scans", "2").contains("scans=2"));
        Files.writeString(src, "WHILE 1 DO x := 1; END_WHILE;");
        assertTrue(run(2, "simulate", src.toString()).contains("FAULT_WATCHDOG"));
    }
    @Test void sharedMathFaultsReferToTheActualExpressionAndRetainTheHardwarePc() throws IOException {
        var src = dir.resolve("计量.st");
        Files.writeString(src, """
                VAR x, y, a, b : REAL; j, z, q : INT; END_VAR
                x := 2;
                y := x + x;
                a := x + y;
                b := y + a;
                j := 4;
                z := 0;
                q := j / z;
                """);
        for (var model : CpuModel.values()) {
            var message = run(2, "simulate", src.toString(), "--cpu", model.id, "--central");
            assertTrue(message.contains(src + ":8:6: FAULT_DIVIDE_BY_ZERO PC="), model.id + " " + message);
            var image = dir.resolve(model.id + ".mirm");
            run(0, "build", src.toString(), "--cpu", model.id, "--central", "-o", image.toString());
            var raw = run(2, "simulate", image.toString(), "--cpu", model.id, "--central");
            assertFalse(raw.contains(src.toString()));
            assertEquals(raw.lines().toList().getLast(), message.lines().toList().getLast());
            assertTrue(raw.lines().toList().getLast().matches("FAULT_DIVIDE_BY_ZERO PC=[0-9A-F]{6} address=-1 detail=0"));
        }
    }

    @Test void bootFaultReportsAHeaderSiteButOnlyTheRealPcForARawRom() throws IOException {
        var src = dir.resolve("reset.c");
        var hdr = dir.resolve("calc.h");
        var image = dir.resolve("reset.mirm");
        String code = "#!MI-PLC 2\n#@target bios\n#@language c\n#include \"calc.h\"\nint divisor, result;\n"
                + "void scan(void) { result = ratio(12, divisor); }";
        String helper = "static int ratio(int n, int d) {\n    return n / d;\n}\n";
        Files.writeString(src, code);
        Files.writeString(hdr, helper);
        for (var cpu : CpuModel.values()) {
            byte[] rom = PlcToolchain.compile(cpu.hardware, SourceLanguage.C, code,
                    io.github.muxue1230.mi.plc.ir.IoCatalog.offline(), java.util.Map.of(), key -> null,
                    java.util.Map.of("calc.h", helper)).image();
            Files.write(image, rom);
            var raw = run(1, "verify", image.toString(), "--cpu", cpu.id);
            assertFalse(raw.contains("calc.h"));
            assertTrue(raw.contains("BIOS_FAULT_DIVIDE_BY_ZERO PC=0x"), cpu.id + " " + raw);
            var listing = run(1, "build", src.toString(), "--cpu", cpu.id, "-I", dir.toString());
            assertTrue(listing.contains(hdr + ":2:14: BIOS_FAULT_DIVIDE_BY_ZERO PC="), cpu.id + " " + listing);
            assertTrue(listing.endsWith(raw), "Keep the raw hardware PC");
            assertArrayEquals(rom, Files.readAllBytes(image));
        }
    }

    @Test void sourceAndBinaryRunOneBoardResetWithTheSameDecision() throws IOException {
        var src = Path.of("examples", "boot.c");
        var image = dir.resolve("board.mirm");
        var both = "risc_2,cisc_2";
        run(0, "build", src.toString(), "--cpu", both, "-o", image.toString());
        for (var path : List.of(src, image)) {
            var held = run(0, "test", path.toString(), "--cpu", both, "--ram", "32768",
                    "--expect", "@HOLD=64", "--expect", "@VIDEO=0", "--expect", "@TTY_BYTES=9");
            assertEquals(2, held.lines().filter(l -> l.equals("POST=HOLD TTY=ADD SRAM\\x0a")).count());
            assertFalse(held.contains("scan="));
            var pass = run(0, "test", path.toString(), "--cpu", both, "--expect", "@HOLD=0");
            assertEquals(2, pass.lines().filter(l -> l.equals("POST=HANDOFF TTY=SRAM OK\\x0a")).count());
            run(2, "test", path.toString(), "--expect", "@HOLD=64");
        }
        var policy = dir.resolve("policy.c");
        Files.writeString(policy, """
                #!MI-PLC 2
                #@language c
                #@target bios
                #include <miplcstd.h>
                void scan(void) {
                    if (mi_bios_main(0) == 77 && mi_bios_rescue(1) == 73 &&
                        mi_bios_info(MI_HW_MAIN_CAPACITY) == 65536) mi_bios_hold(65539);
                }
                """);
        run(0, "test", policy.toString(), "--cpu", both, "--main-rom", image.toString(),
                "--rescue-rom", image.toString(), "--main-capacity", "65536", "--expect", "@HOLD=65539");
        var copy = Files.readAllBytes(image);
        run(1, "build", policy.toString(), "--main-rom", image.toString(), "-o", image.toString());
        assertArrayEquals(copy, Files.readAllBytes(image));
    }

    @Test void diagnosticListingIsExactlyTheInGameOneAndInvalidVectorsAreNeverWritten() throws IOException {
        for (var model : CpuModel.values()) {
            var source = run(0, "bios-example", model.id);
            assertEquals(BoardBios.diagnosticSource(model.hardware), source);
            var file = dir.resolve("console." + model.hardware.isa().sourceExtension);
            Files.writeString(file, source);
            run(0, "test", file.toString(), "--cpu", model.id, "--expect", "@VIDEO=1");
        }
        var file = dir.resolve("broken.mrasm");
        Files.writeString(file, """
                #!MI-PLC 2
                #@target bios
                .global main
                main: MOV R0, #draw
                SVC #24
                HLT
                draw: B draw
                """);
        assertTrue(run(1, "build", file.toString()).contains("BIOS_VIDEO"));
        assertFalse(Files.exists(dir.resolve("broken.mirm")));
    }

    @Test void stTextAssertionsRunOnSourcesAndOnTheSavedBinary() throws IOException {
        Path source = Files.writeString(dir.resolve("label.st"),
                "VAR name, blank : STRING[6]; END_VAR\nname := 'A-水🚂';");
        Path expected = Files.writeString(dir.resolve("label.txt"), "A-水🚂");
        run(0, "test", source.toString(), "--expect-text", "name=A-水🚂", "--expect-text", "blank=");
        run(0, "build", source.toString());
        String binary = dir.resolve("label.mirm").toString();
        run(0, "test", binary, "--expect-text-file", "name=" + expected);
        assertTrue(run(2, "test", binary, "--expect-text", "name=wrong").contains("text mismatch"));
        assertTrue(run(1, "test", binary, "--expect-text", "missing=").contains("Unknown STRING"));
    }

    @Test void stLibrariesMatchGamePackNamesAndDoNotExtractZipEntries() throws IOException {
        Path pack = dir.resolve("factory"), zip = dir.resolve("factory.zip");
        String root = "data/demo/mi/plc_library/st/";
        Path st = Files.createDirectories(pack.resolve(root));
        String base = "#@license CC0-1.0\nFUNCTION PlusOne : INT\nVAR_INPUT v : INT; END_VAR\nRETURN v+1;\nEND_FUNCTION";
        String wrap = "#@license CC0-1.0\n#@use demo:st/base\nFUNCTION Three : INT\nRETURN PlusOne(2);\nEND_FUNCTION";
        Path main = Files.writeString(dir.resolve("run.st"), "#@use demo:st/wrap\nn := Three();");
        Files.writeString(st.resolve("base.mipl"), base);
        Files.writeString(st.resolve("wrap.mipl"), wrap);
        run(0, "test", main.toString(), "--pack", pack.toString(), "--expect", "n=3");
        try (var archive = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            for (String name : List.of("base.mipl", "wrap.mipl")) {
                archive.putNextEntry(new java.util.zip.ZipEntry(root + name));
                archive.write(Files.readAllBytes(st.resolve(name)));
                archive.closeEntry();
            }
        }
        run(0, "test", main.toString(), "--pack", zip.toString(), "--expect", "n=3");
        assertFalse(Files.exists(dir.resolve("data")));
        Files.writeString(st.resolve("base.mipl"), base.substring(base.indexOf("FUNCTION")));
        String error = run(1, "check", main.toString(), "--pack", pack.toString());
        assertTrue(error.contains("wrap.mipl:2:1: mi.error.ir.missing_library demo:st/base"), error);
    }

    @Test void cProgramImportsLocalAndServerHeadersFromDirectoryOrZip() throws IOException {
        Path main = dir.resolve("controller.c");
        Files.writeString(main, """
                #include <factory:pump.h>
                #include "config.h"
                int target;
                void scan(void) { target = adjust(SPEED); }
                """);
        Path includes = Files.createDirectories(dir.resolve("include"));
        Path header = includes.resolve("config.h");
        Files.writeString(header, "#define SPEED 60");
        Path pack = dir.resolve("factory"), zip = dir.resolve("factory.zip");
        String path = "data/factory/mi/plc_include/pump.h";
        Files.createDirectories(pack.resolve(path).getParent());
        Files.writeString(pack.resolve(path), "static int adjust(int speed){return speed-4;}");
        try (var archive = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            archive.putNextEntry(new java.util.zip.ZipEntry(path));
            Files.copy(pack.resolve(path), archive);
            archive.closeEntry();
        }
        Path map = dir.resolve("release.map");
        run(0, "build", main.toString(), "--pack", pack.toString(), "-I", includes.toString(), "--map", map.toString());
        String manifest = Files.readString(map);
        assertTrue(manifest.contains("HEADER config.h ") && manifest.contains("HEADER factory:pump.h "));
        Path binary = dir.resolve("controller.mirm");
        byte[] first = Files.readAllBytes(binary);
        run(0, "build", main.toString(), "--pack", zip.toString(), "--header", "config.h=" + header);
        assertArrayEquals(first, Files.readAllBytes(binary));
        run(0, "test", binary.toString(), "--expect", "target=56");
        assertTrue(run(1, "build", main.toString(), "--pack", zip.toString()).contains("config.h"));
        assertArrayEquals(first, Files.readAllBytes(binary));
        Files.writeString(header, "#error choose operating speed");
        assertTrue(run(1, "check", main.toString(), "--pack", pack.toString(), "-I", includes.toString())
                .contains(header + ":1:"));
    }

    @Test
    void previewOnlyEnablesInstalledDriverSockets() throws IOException {
        String input = Path.of("examples", "boot-input.c").toString();
        run(0, "test", input, "--cpu", "risc_2,cisc_2", "--x0", "hid", "--expect", "@INPUT_MASK=1");
        run(0, "test", input, "--cpu", "risc_1,cisc_3", "--x0", "nic", "--x1", "hid",
                "--expect", "@INPUT_MASK=2");
        run(0, "test", input, "--cpu", "risc_3", "--expect", "@INPUT_MASK=0");
    }

    @Test
    void previewHidHasNoHostKeyboardOrPointer() throws IOException {
        var source = dir.resolve("input.c");
        Files.writeString(source, """
                #!MI-PLC 2
                #@language c
                #@target bios
                #include <miplcstd.h>
                void scan(void) {
                    if (mi_bios_spi(1, MI_SPI_ID) != MI_HID_ID ||
                        mi_bios_spi(1, MI_HID_STATUS) != 0 || mi_bios_spi(1, MI_HID_POP) != 0)
                        mi_bios_hold(8);
                }
                """);
        run(0, "test", source.toString(), "--cpu", "risc_2,cisc_3", "--x1", "hid",
                "--expect", "@FRAMES=3", "--expect", "@HOLD=0");
    }

    @Test
    void isolatedBiosBoardsUseRealRegistersWithoutTouchingAnotherMachine() throws IOException {
        var firmware = dir.resolve("ports.c");
        var image = dir.resolve("ports.mirm");
        var lib = dir.resolve("lib.mirm");
        Files.write(lib, new byte[]{77, 73, 82, 77});
        Files.writeString(firmware, """
                #!MI-PLC 2
                #@language c
                #@target bios
                #include <miplcstd.h>
                void scan(void) {
                    if (mi_bios_lib(1) != 73 || mi_bios_rescue(1) != -1) { mi_bios_hold(11); return; }
                    mi_bios_spi(1, MI_PWM_PERIOD | 8);
                    mi_bios_spi(1, MI_PWM_DUTY | 2047);
                    if (mi_bios_spi(1, MI_ADC_READ) != 2730) { mi_bios_hold(12); return; }
                    if (mi_bios_spi(0, MI_NIC_RATE) != 8192) { mi_bios_hold(13); return; }
                    mi_bios_spi(0, MI_NIC_ADDRESS | 1);
                    mi_bios_spi(0, MI_NIC_PEER | 2);
                    mi_bios_spi(0, MI_NIC_PUSH | 65);
                    if (mi_bios_spi(0, MI_NIC_SEND) == 0) mi_bios_hold(14);
                }
                """);
        String chips = "risc_2,cisc_3";
        var build = run(0, "build", firmware.toString(), "--cpu", chips, "--lib-rom", lib.toString(),
                "--x0", "fast-nic", "--x1", "adc=10", "-o", image.toString());
        assertEquals(2, build.lines().filter(l -> l.equals("POST=WAIT_HARDWARE")).count());
        var text = run(0, "test", image.toString(), "--cpu", chips, "--lib-rom", lib.toString(),
                "--x0", "fast-nic", "--x1", "adc=10", "--expect", "@FRAMES=8", "--expect", "@HOLD=14",
                "--expect", "@X1_DUTY=2047", "--expect", "@X1_PERIOD=8");
        assertEquals(2, text.lines().filter(l -> l.contains("SPI frames=8 (isolated)")).count());
        run(0, "test", image.toString(), "--lib-rom", lib.toString(), "--x0", "nic", "--x1", "adc=10",
                "--expect", "@FRAMES=4", "--expect", "@HOLD=13");
        run(0, "test", image.toString(), "--lib-rom", lib.toString(), "--x1", "adc=0",
                "--expect", "@FRAMES=3", "--expect", "@HOLD=12");
        run(1, "test", firmware.toString(), "--x1", "nic", "--expect", "@X1_DUTY=0");
        run(1, "check", firmware.toString(), "--x1", "adc=16");
        run(1, "check", firmware.toString(), "--x1", "nic", "--x1", "adc=14");
        run(1, "check", firmware.toString(), "--lib-rom", lib.toString(), "--rescue-rom", lib.toString());
        run(1, "build", firmware.toString(), "--lib-rom", lib.toString(), "-o", lib.toString());
        assertArrayEquals(new byte[]{77, 73, 82, 77}, Files.readAllBytes(lib));
    }
}
