package io.github.muxue1230.mi.plc.cli;

import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.runtime.Binary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static io.github.muxue1230.mi.plc.profile.CpuModel.RISC_2;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class EditorBridgeTest {
    @TempDir Path dir;

    private static void request(DataOutputStream stream, String... fields) throws IOException {
        byte[] payload = String.join("\0", fields).getBytes(UTF_8);
        stream.writeInt(payload.length);
        stream.write(payload);
    }

    private static String[] answer(DataInputStream stream) throws IOException {
        return new String(stream.readNBytes(stream.readInt()), UTF_8).split("\0", -1);
    }

    @Test void explicitCommandsCarryUnicodePathsAndPointNamesAndCannotSelectMigration() throws IOException {
        String[] args = {"test", "控制 台/泵.c", "--input", "液位=1", "--expect", "泵.RUN=1"};
        assertArrayEquals(args, EditorBridge.command(new ByteArrayInputStream(String.join("\0", args).getBytes(UTF_8))));
        assertThrows(IOException.class, () -> EditorBridge.command(new ByteArrayInputStream("migrate\0world".getBytes(UTF_8))));
        assertThrows(IOException.class, () -> EditorBridge.command(new ByteArrayInputStream(new byte[] {(byte) 0xff})));
        assertThrows(IOException.class, () -> EditorBridge.command(new ByteArrayInputStream(new byte[1048577])));
    }

    @Test void usesTheMatchingModuleOverlayForEachArchitectureInAFatImage() throws IOException {
        var requests = new ByteArrayOutputStream();
        var replies = new ByteArrayOutputStream();
        var out = new DataOutputStream(requests);
        String program = "extern int value(void);\nint x;\nvoid scan(void) { x = value(); }";
        Path r = dir.resolve("fn.mrasm"), c = dir.resolve("fn.mcasm");
        Files.writeString(r, "not yet saved");
        Files.writeString(c, "not yet saved");
        request(out, "mi-editor-1", program, "2",
                r.toString(), ".global value\nvalue:\nPUSH {LR}\nMOV R0, #7\nPOP {PC}\n",
                c.toString(), ".global value\nvalue:\nMOV AX, 7\nMOV DX, 0\nRET\n",
                "simulate", dir.resolve("plant.c").toString(), "--cpu", "risc_2,cisc_2",
                "--module", r.toString(), "--module", c.toString(), "--expect", "x=7");
        EditorBridge.serve(new ByteArrayInputStream(requests.toByteArray()), replies);
        var answer = answer(new DataInputStream(new ByteArrayInputStream(replies.toByteArray())));
        assertEquals("0", answer[1], answer[3]);
        assertEquals(2, answer[2].lines().filter(s -> s.startsWith("scan=1 ")).count());
        assertEquals("not yet saved", Files.readString(r));
        assertEquals("not yet saved", Files.readString(c));
    }

    @Test void headerIndexUsesCompilerPacksAndUnsavedFilesWithoutExtractingAnything() throws IOException {
        var pack = dir.resolve("plant.zip");
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(pack))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("data/plant/mi/plc_include/control/p.h"));
            zip.write("#define P 4\n".getBytes(UTF_8));
            zip.closeEntry();
        }
        var header = dir.resolve("units.h");
        Files.writeString(header, "#error original");
        var requests = new ByteArrayOutputStream();
        var replies = new ByteArrayOutputStream();
        var out = new DataOutputStream(requests);
        request(out, "mi-editor-1", "", "1", header.toString(), "#define U 1", "headers",
                dir.resolve("test.c").toString(), "-I", dir.toString(), "--pack", pack.toString());
        EditorBridge.serve(new ByteArrayInputStream(requests.toByteArray()), replies);
        var result = answer(new DataInputStream(new ByteArrayInputStream(replies.toByteArray())));
        assertEquals("0", result[1], result[3]);
        var lines = result[2].lines().map(s -> s.split("\t", -1))
                .collect(java.util.stream.Collectors.toMap(x -> x[0], x -> x));
        assertEquals("sdk", lines.get("miplcstd.h")[1]);
        assertEquals("pack", lines.get("plant:control/p.h")[1]);
        assertEquals("file", lines.get("units.h")[1]);
        var decoder = java.util.Base64.getDecoder();
        assertEquals("#define U 1", new String(decoder.decode(lines.get("units.h")[3]), UTF_8));
        assertEquals("#define P 4\n", new String(decoder.decode(lines.get("plant:control/p.h")[3]), UTF_8));
        assertEquals("#error original", Files.readString(header));
        assertFalse(Files.exists(dir.resolve("data")));
    }

    @Test void arithmeticFaultInUnsavedCHeaderPointsToTheOperatorOnEveryCpu() throws IOException {
        var requests = new ByteArrayOutputStream();
        var replies = new ByteArrayOutputStream();
        var out = new DataOutputStream(requests);
        Path header = dir.resolve("calc.h");
        Files.writeString(header, "#error on disk");
        String overlay = "static int ratio(int n, int d) {\n    return n / d;\n}\n";
        String app = "#include \"calc.h\"\nint divisor, result;\nvoid scan(void) { result = ratio(12, divisor); }";
        var targets = io.github.muxue1230.mi.plc.profile.CpuModel.values();
        for (var model : targets) {
            request(out, "mi-editor-1", app, "1", header.toString(), overlay,
                    "simulate", dir.resolve("panel.c").toString(), "-I", dir.toString(), "--cpu", model.id);
        }
        EditorBridge.serve(new ByteArrayInputStream(requests.toByteArray()), replies);
        var in = new DataInputStream(new ByteArrayInputStream(replies.toByteArray()));
        for (var model : targets) {
            var answer = answer(in);
            assertEquals("2", answer[1], model.id + " " + answer[3]);
            assertEquals(header.toString(), answer[5], model.id);
            assertEquals("2", answer[6]);
            assertEquals("14", answer[7]);
            assertEquals("15", answer[8]);
            assertEquals("FAULT_DIVIDE_BY_ZERO", answer[9]);
            assertTrue(answer[10].matches("PC=[0-9A-F]{6}"));
        }
        assertEquals("#error on disk", Files.readString(header));
    }

    @Test void unsavedBootHeaderHasTheSameFaultRangeAsAnApplicationHeader() throws IOException {
        var input = new ByteArrayOutputStream();
        var replies = new ByteArrayOutputStream();
        var out = new DataOutputStream(input);
        Path header = dir.resolve("boot.h");
        Files.writeString(header, "#error old");
        String text = "#!MI-PLC 2\n#@target bios\n#@language c\n#include \"boot.h\"\n"
                + "int x, result;\nvoid scan(void) { result = ratio(12, x); }";
        String overlay = "static int ratio(int n, int d) {\n    return n / d;\n}\n";
        request(out, "mi-editor-1", text, "1", header.toString(), overlay,
                "check", dir.resolve("boot.c").toString(), "-I", dir.toString(), "--cpu", "cisc_2");
        EditorBridge.serve(new ByteArrayInputStream(input.toByteArray()), replies);
        var result = answer(new DataInputStream(new ByteArrayInputStream(replies.toByteArray())));
        assertEquals("1", result[1]);
        assertEquals(11, result.length, result[3]);
        assertEquals(header.toString(), result[5]);
        assertEquals("2", result[6]);
        assertEquals("14", result[7]);
        assertEquals("15", result[8]);
        assertEquals("BIOS_FAULT_DIVIDE_BY_ZERO", result[9]);
        assertTrue(result[10].matches("PC=[0-9A-F]{6}"));
        assertEquals("#error old", Files.readString(header));
    }

    @Test void overlaysAndFaultsHaveExactPositionsAcrossBuildsWithoutWritingFiles() throws IOException {
        var requests = new ByteArrayOutputStream();
        var replies = new ByteArrayOutputStream();
        var out = new DataOutputStream(requests);
        String app = dir.resolve("plant.c").toString();
        Path header = dir.resolve("x.h");
        Files.writeString(header, "#define RATE 0");
        String text = "#include \"x.h\"\nint n;\nvoid scan(void) { n = RATE; }\n";
        String overlay = "#define RATE 123";
        request(out, "mi-editor-1", text, "1", header.toString(), overlay, "check", app, "-I", dir.toString());
        request(out, "mi-editor-1", text, "1", header.toString(), "\n#error no", "check", app, "-I", dir.toString());
        request(out, "mi-editor-1", text, "0", "build", app);
        request(out, "mi-editor-1", "int data[3], index = 9;\nvoid scan(void) { data[index] = 1; }", "0", "simulate", app);
        request(out, "mi-editor-1", "int n;\nvoid scan(void) { n = 2; }", "0", "simulate", app);
        EditorBridge.serve(new ByteArrayInputStream(requests.toByteArray()), replies);
        var in = new DataInputStream(new ByteArrayInputStream(replies.toByteArray()));
        var good = answer(in);
        assertEquals("0", good[1], good[3]);
        var game = PlcToolchain.compile(RISC_2.hardware, SourceLanguage.C, text, IoCatalog.offline(),
                Map.of(), k -> null, Map.of("x.h", overlay));
        assertTrue(good[2].contains("MIRM_SHA256=" + Binary.digest(game.image())));
        var broken = answer(in);
        assertEquals("error", broken[4]);
        assertEquals(header.toString(), broken[5]);
        assertEquals("2", broken[6]);
        assertEquals("8", broken[7]);
        assertEquals("10", broken[8]);
        assertEquals("c.error", broken[9]);
        assertEquals("1", answer(in)[1]);
        assertFalse(Files.exists(dir.resolve("plant.mirm")));
        assertEquals("#define RATE 0", Files.readString(header));
        var fault = answer(in);
        assertEquals("2", fault[1]);
        assertEquals(app, fault[5]);
        assertEquals("2", fault[6]);
        assertTrue(fault[10].contains("PC="));
        var last = answer(in);
        assertEquals("0", last[1]);
        assertTrue(last[2].contains("peakStack="));
        assertEquals(0, in.available());
    }
}
