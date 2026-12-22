package io.github.muxue1230.mi.plc.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class ClusterBenchTest {
    @TempDir Path dir;

    private String run(int expected, String... args) {
        var bytes = new ByteArrayOutputStream();
        var out = new PrintStream(bytes, true, UTF_8);
        assertEquals(expected, PlcCli.run(args, out, out), () -> bytes.toString(UTF_8));
        return bytes.toString(UTF_8);
    }

    private Path file(String name, String contents) throws IOException {
        return Files.writeString(dir.resolve(name), contents);
    }

    private String cluster(int expected, String source) throws IOException {
        return run(expected, "cluster", file("rack.micluster", source).toString());
    }

    @Test void shippedExampleRunsInBothOrdersAndAsActualRomMedia() throws IOException {
        Path rack = Path.of("examples", "rack.micluster");
        var plan = Files.readString(rack);
        var message = run(0, "cluster", rack.toString());
        assertTrue(message.contains("stations=64 images=4 wires=63 ticks=16 scans=268 assertions=192"), message);
        assertTrue(message.contains("tick=5 scan=5 relay.out:drain.RUN=1"), message);
        StringBuilder declarations = new StringBuilder();
        for (var row : plan.lines().filter(l -> l.startsWith("station ")).toList()) {
            var parts = row.split(" ");
            var src = rack.resolveSibling(parts[3]);
            String binary = parts[1].replace('[', '_').replace(']', '_').replace('.', '_') + ".mirm";
            run(0, "build", src.toString(), "--cpu", parts[2], "-o", dir.resolve(binary).toString());
            declarations.insert(0, row.replace(parts[3], binary) + "\n");
            plan = plan.replace(row, "");
        }
        assertEquals(message, cluster(0, declarations + plan));
    }

    @Test void modulesLinkToBothAssemblyAndCEntriesWithoutLosingIo() throws IOException {
        var tag = "#!MI-PLC 2\n#@bind drain : pump\n#@output 0 drain.RUN BOOL\n";
        var asm = file("main.mrasm", tag + ".global main\nmain:\nBL enabled\nMOV R1, #59392\nSTR R0, [R1]\nHLT\n");
        var cisc = file("main.mcasm", tag + ".global main\nmain:\nCALL enabled\nMOV [59392], AX\nHLT\n");
        var riscModule = file("state.mrasm", ".global enabled\nenabled:\nPUSH {LR}\nMOV R0, #1\nPOP {PC}\n");
        var ciscModule = file("state.mcasm", ".global enabled\nenabled:\nMOV AX, 1\nMOV DX, 0\nRET\n");
        file("probe.c", "extern int enabled(void);\nint x;\nvoid scan(void) { x = enabled(); }");
        run(0, "test", asm.toString(), "--module", riscModule.toString(), "--expect", "drain.RUN=1");
        run(0, "test", cisc.toString(), "--module", ciscModule.toString(), "--expect", "drain.RUN=1");
        run(1, "build", cisc.toString(), "--module", riscModule.toString());
        var plan = """
                ticks 4
                station east risc_2 main.mrasm
                station west cisc_2 main.mcasm
                station meter cisc_2 probe.c
                module west state.mcasm
                module east state.mrasm
                module meter state.mcasm
                expect 4 east.out:drain.RUN 1
                expect 4 west.out:drain.RUN 1
                expect 4 meter.x 1
                """;
        assertTrue(cluster(0, plan).contains("assertions=3"));
        assertTrue(cluster(1, plan + "module west state.mcasm").contains("Duplicate"));
        assertTrue(cluster(1, plan + "module west ../outside.mcasm").contains("path"));
    }

    @Test void stationRamIsPrivateAndUtf8ChecksAreExact() throws IOException {
        var source = file("泵 组.st", """
                #!MI-PLC 2
                #@bind rig : mi:mining_rig
                VAR tag : STRING[8]; n : INT; END_VAR
                IF rig.FLOODED <> 0 THEN n := n + 1; END_IF
                tag := 'A-泵';
                """);
        var plan = """
                station pump[1..2] risc_3 泵 组.st
                ticks 8
                input 1 pump1.rig.FLOODED 1
                input 1 pump2.rig.FLOODED 0
                input 5 pump1.rig.FLOODED off
                expect 4 pump1.n 1
                expect 8 pump1.n 1
                expect 8 pump1.in:rig.FLOODED off
                expect 8 pump2.in:rig.FLOODED 0
                expect 8 pump2.n 0
                expect-text 8 pump*.tag 'A-泵'
                watch 8 pump*.tag
                """;
        String result = cluster(0, plan);
        assertTrue(result.contains("pump2.tag=“A-泵”"), result);
        String zero = plan.replace("input 5 pump1.rig.FLOODED off", "input 5 pump1.rig.FLOODED 0");
        assertTrue(cluster(2, zero).contains("expected=off got=0"));
        assertTrue(cluster(2, plan.replace("'A-泵'", "'A-泵 '")).contains("tick=8 station=pump2"));
        assertTrue(cluster(2, plan.replace("pump2.n 0", "pump2.n 1")).contains("expected=1 got=0"));
        assertTrue(cluster(2, plan.replace("pump2.n 0", "pump2.miss 0")).contains("got=—"));
        assertTrue(Files.readString(source).contains("A-泵"));
    }

    @Test void checksSourceLocationsOnFailuresAndStopsAtTheFaultingTick() throws IOException {
        var bad = file("fault.st", "VAR n, d : INT; END_VAR\nd := 0;\nn := 4 / d;\n");
        String error = cluster(2, "ticks 8\nstation west cisc_3 fault.st\nwatch 8 west.n\n");
        assertTrue(error.contains("tick=4 station=west") && error.contains("FAULT_DIVIDE_BY_ZERO")
                && error.contains(bad + ":3:"), error);
        assertFalse(error.contains("tick=8"));
        file("fault.st", "VAR n : INT; END_VAR n := invalid(2);");
        assertTrue(cluster(1, "ticks 8\nstation west cisc_3 fault.st\nwatch 8 west.n").contains(bad.toString()));
    }

    @Test void rejectsEscapeAmbiguityUnboundedPlansAndMultiDriverPins() throws IOException {
        var path = dir.resolve("rack.micluster").toString();
        Files.copy(Path.of("examples/drain.st"), dir.resolve("drain.st"));
        String base = "station a risc_2 drain.st\nticks 4\nwatch 4 a.out:drain.RUN\n";
        for (String extra : List.of("station a risc_2 drain.st", "station b[1..64] risc_2 drain.st",
                "ticks 9", "input 0 a.rig.FLOODED 1", "input 5 a.rig.FLOODED 1", "input 1 z*.rig.FLOODED 1",
                "wire a.drain.RUN a.rig.FLOODED\ninput 2 a.rig.FLOODED off",
                "input 2 a.rig.FLOODED 1\nwire a.drain.RUN a.rig.FLOODED",
                "input 2 a.rig.FLOODED 1\ninput 2 a.rig.FLOODED 0",
                "wire a.rig.FLOODED a.rig.FLOODED", "input 1 a.rig.FLOODED NaN",
                "wire a.drain.RUN a.rig.FLOODED\nwire a.drain.RUN a.rig.FLOODED",
                "expect 4 a.drain.RUN nope", "expect-text 4 a.s 'oops", "watch 4 a.$internal",
                "station b risc_2 ../drain.st", "station b risc_2 C:/outside.st",
                "station b risc_2 /elsewhere.st", "station b risc_2 sub\\..\\drain.st"))
            assertTrue(cluster(1, base + extra).contains(path + ":"), extra);
        run(1, "cluster", path, "--cpu", "risc_2");
        run(1, "cluster", path, "--scans", "2");
        run(1, "cluster", path, "-o", dir.resolve("out.mirm").toString());
        assertFalse(Files.exists(dir.resolve("out.mirm")));
        assertTrue(cluster(1, base.replace("ticks 4", "ticks 4097")).contains("4096"));
    }

    @Test void editorUsesTheOpenBufferAsAReadOnlyScenario() throws IOException {
        var file = file("station.st", "j := 1;");
        String name = dir.resolve("test.micluster").toString();
        String plan = "ticks 4\nstation a risc_2 station.st\nexpect 4 a.j 2\n";
        String[] command = {"cluster", name};
        assertArrayEquals(command, EditorBridge.command(new ByteArrayInputStream(String.join("\0", command).getBytes(UTF_8))));
        byte[] data = String.join("\0", "mi-editor-1", plan, "1", file.toString(), "j := 2;", "cluster", name)
                .getBytes(UTF_8);
        var request = new ByteArrayOutputStream();
        new DataOutputStream(request).writeInt(data.length);
        request.write(data);
        var reply = new ByteArrayOutputStream();
        EditorBridge.serve(new ByteArrayInputStream(request.toByteArray()), reply);
        var frame = new DataInputStream(new ByteArrayInputStream(reply.toByteArray()));
        String[] response = new String(frame.readNBytes(frame.readInt()), UTF_8).split("\0", -1);
        assertEquals("0", response[1], response[3]);
        assertTrue(response[2].contains("assertions=1"));
        assertEquals("j := 1;", Files.readString(file));
        assertFalse(Files.exists(Path.of(name)));
    }
}
