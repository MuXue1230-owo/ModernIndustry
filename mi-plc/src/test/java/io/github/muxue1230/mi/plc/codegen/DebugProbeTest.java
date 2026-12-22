package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.DebugProbe;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.runtime.DebugProbe.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class DebugProbeTest {
    @Test void onlyNamedWatchesCanReachTheRuntime() {
        assertTrue(DebugProbe.parse(" ").names().isEmpty());
        assertEquals(List.of("n", "tag", "输入[-1]", "out:pump.RUN"),
                DebugProbe.parse(" n，tag 输入[-1],out:pump.RUN ").names());
        for (var bad : List.of("a,b,c,d,e", "a,a", "$tmp", "addr:10", "0xdead", "x[", "x[bad]", "a+b",
                "x,y,", "a".repeat(65), " ".repeat(161)))
            assertThrows(IllegalArgumentException.class, () -> DebugProbe.parse(bad), bad);
    }

    @Test void readsDoNotDriveOrResampleTheHardware() {
        var profiles = CpuProfiles.defaults();
        var source = """
                #!MI-PLC 2
                #@language st
                #@bind rig : mi:mining_rig
                #@bind drain : pump
                VAR
                  n : INT;
                  realValue : REAL;
                  tag : STRING[8];
                  a : ARRAY[-1..2] OF INT;
                END_VAR
                n := n + 1;
                a[-1] := -3;
                realValue := -1.25;
                tag := 'P-泵';
                drain.RUN := rig.FLOODED <> 0;
                """;
        for (var model : List.of(CpuModel.RISC_3, CpuModel.CISC_3)) {
            var image = PlcToolchain.compile(model.hardware, SourceLanguage.ST, source).image();
            var plc = new PlcMachine(PlcToolchainTest.boot(model, image), profiles, false);
            var scan = plc.scan(4, Map.of("rig.FLOODED", 1d), profiles);
            assertNull(scan.fault());
            assertEquals(1d, scan.outputs().get("drain.RUN"));
            int pc = plc.bios().cpu().pc();
            for (int i = 0; i < 3; i++) {
                assertEquals("1", DebugProbe.read(plc, "n").value());
                assertEquals("-3", DebugProbe.read(plc, "a[-1]").value());
                assertEquals("-1.25", DebugProbe.read(plc, "realValue").value());
                assertEquals("“P-泵”", DebugProbe.read(plc, "tag").preview());
                assertEquals("1", DebugProbe.read(plc, "in:rig.flooded").value());
                assertEquals("1", DebugProbe.read(plc, "out:drain.RUN").value());
                for (String bad : List.of("b", "a[3]", "a[9999999999]", "a[-2]", "in:drain.RUN", "out:Drain.RUN"))
                    assertEquals(ABSENT, DebugProbe.read(plc, bad).kind(), bad);
            }
            assertEquals(pc, plc.bios().cpu().pc());
            assertEquals(1, plc.bios().cpu().scan());
            assertEquals(0d, plc.scan(8, Map.of("rig.FLOODED", 0d), profiles).outputs().get("drain.RUN"));
            assertEquals("2", DebugProbe.read(plc, "n").value());
            assertEquals("0", DebugProbe.read(plc, "out:drain.RUN").value());
            assertEquals("0", DebugProbe.read(plc, "in:rig.FLOODED").value());
            assertTrue(plc.scan(12, Map.of(), profiles).success());
            assertEquals(OFFLINE, DebugProbe.read(plc, "in:rig.FLOODED").kind());
        }
    }

    @Test void textPreviewsStayOnOneLineAndTruncateBetweenCodePoints() {
        var sample = new DebugProbe.Reading(TEXT, "§\t\n" + "🛠".repeat(250));
        assertEquals("“���" + "🛠".repeat(44) + "…”", sample.preview());
        assertEquals(253, sample.value().codePointCount(0, sample.value().length()));
    }
}
