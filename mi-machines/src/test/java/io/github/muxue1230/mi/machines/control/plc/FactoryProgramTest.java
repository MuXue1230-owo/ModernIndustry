package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Exercise the shipped examples as linked ROMs with the normal CPU budgets. */
class FactoryProgramTest {
    private static final CpuProfiles PROFILES = CpuProfiles.defaults();

    private static PlcMachine load(String name, CpuModel model) throws IOException {
        try (var in = FactoryProgramTest.class.getResourceAsStream("/plc/bundled/tutorials/" + name + ".mipl")) {
            assertNotNull(in, name);
            var build = PlcToolchain.compile(model.hardware, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            var hw = Hardware.minimum(model.hardware);
            var post = Bios.post(hw, build.image(), null, new byte[2048],
                    new Bios.Options(device -> true, library -> true, null, null, null));
            assertTrue(post.ready(), () -> String.valueOf(post.failure()));
            return new PlcMachine(post.machine(), PROFILES, false);
        }
    }

    @Test void drainageAndMiningUseIndependentInterlocks() throws IOException {
        for (var model : List.of(CpuModel.RISC_2, CpuModel.CISC_2)) {
            var plc = load("mining_pit_interlock", model);
            int tick = 0;
            for (int flags = 0; flags < 16; flags++) {
                boolean armed = (flags & 1) != 0, formed = (flags & 2) != 0;
                boolean dry = (flags & 4) != 0, flooded = (flags & 8) != 0;
                for (double life : new double[]{0.049, 0.05, 1}) for (int spare : new int[]{3, 4}) {
                    var scan = plc.scan(tick += 5, Map.of(
                            "drain.DRAIN_ARMED", armed ? 1d : 0d, "rig.FORMED", formed ? 1d : 0d,
                            "drain.DRY", dry ? 1d : 0d, "rig.FLOODED", flooded ? 1d : 0d,
                            "rig.CUTTER_PICK.REMAINING", life, "rig.CUTTER_PICK.SPARES", (double) spare), PROFILES);
                    assertNull(scan.fault(), scan::toString);
                    assertTrue(scan.missing().isEmpty(), scan::toString);
                    assertEquals(armed && formed && (!dry || flooded) ? 1d : 0d, scan.outputs().get("drain.RUN"));
                    assertEquals(armed && formed && dry && !flooded && life >= 0.05 ? 1d : 0d, scan.outputs().get("rig.RUN"));
                    assertEquals(life < 0.05 && spare >= 4 ? 1d : 0d,
                            scan.outputs().getOrDefault("rig.CUTTER_PICK.REPLACE", 0d));
                }
            }
        }
    }

    @Test void turbineHoldsForSparesAndServicesOneSetAtATime() throws IOException {
        for (var model : List.of(CpuModel.RISC_2, CpuModel.CISC_2)) {
            var plc = load("turbine_service", model);
            // MAINT=2/3 records the last unsuccessful attempt. Only 1 means a swap is in progress.
            for (int flags = 0; flags < 128; flags++) {
                int status = flags & 3;
                boolean busy = status == 1, running = (flags & 4) != 0;
                boolean blades = (flags & 8) != 0, coil = (flags & 16) != 0;
                boolean enoughBlades = (flags & 32) != 0, enoughCoils = (flags & 64) != 0;
                var scan = plc.scan(10L * (flags + 1), Map.of(
                        "drive.MAINT", (double) status, "drive.RUNNING", running ? 1d : 0d,
                        "drive.BLADES.REMAINING", blades ? 0.03 : 1d, "drive.BLADES.SPARES", enoughBlades ? 16d : 15d,
                        "drive.GENERATOR.REMAINING", coil ? 0.03 : 1d, "drive.GENERATOR.SPARES", enoughCoils ? 8d : 7d), PROFILES);
                assertNull(scan.fault(), scan::toString);
                assertTrue(scan.missing().isEmpty(), scan::toString);
                assertEquals(!busy && !blades && !coil ? 1d : 0d, scan.outputs().get("drive.RUN"));
                assertEquals(!busy && !running && blades && enoughBlades ? 1d : 0d,
                        scan.outputs().getOrDefault("drive.BLADES.REPLACE", 0d));
                assertEquals(!busy && !running && !blades && coil && enoughCoils ? 1d : 0d,
                        scan.outputs().getOrDefault("drive.GENERATOR.REPLACE", 0d));
            }
        }
    }
}
