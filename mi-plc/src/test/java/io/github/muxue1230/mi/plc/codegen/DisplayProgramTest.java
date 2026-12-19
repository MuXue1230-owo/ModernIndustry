package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class DisplayProgramTest {
    @TestFactory
    Stream<DynamicTest> terminalAndGraphicsReachTheBios() {
        return Arrays.stream(CpuModel.values()).map(model -> DynamicTest.dynamicTest(model.id, () -> {
            var build = PlcToolchain.compile(model.hardware, SourceLanguage.C, """
                    #include <miplcstd.h>
                    void scan(void) {
                        mi_print("SCAN ");
                        mi_putc(49);
                        mi_screen(MI_SCREEN_CLEAR);
                        mi_hline(0, 0, 639, true);
                        mi_pixel(13, 0, false);
                        mi_pixel(639, 359, true);
                        mi_pixel(65536, 0, false);
                    }
                    """);
            var profiles = CpuProfiles.defaults();
            var plc = new PlcMachine(PlcToolchainTest.boot(model, build.image()), profiles, false);
            var result = plc.scan(4, Map.of(), profiles);
            assertTrue(result.success(), () -> String.valueOf(result.fault()));
            var panel = new BiosDisplay(plc.bios());
            var snapshot = plc.save();
            var events = plc.bios().drainEvents();
            assertFalse(plc.bios().hasEvents());
            plc.restore(snapshot);
            assertEquals(events, plc.bios().drainEvents());
            panel.present(plc.bios(), BiosDisplay.Pins.ON, events);
            assertTrue(panel.active());
            assertTrue(panel.cycles() > 0);
            var expected = new BitSet();
            expected.set(0, 640);
            expected.clear(13);
            expected.set(640 * 360 - 1);
            assertEquals(expected, BitSet.valueOf(panel.pixels()));
        }));
    }
}
