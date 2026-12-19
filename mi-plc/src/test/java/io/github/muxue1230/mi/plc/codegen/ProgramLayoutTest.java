package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.image.*;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.runtime.Binary;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static io.github.muxue1230.mi.plc.codegen.PlcToolchainTest.*;
import static io.github.muxue1230.mi.plc.frontend.SourceLanguage.ST;
import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class ProgramLayoutTest {
    static final String PROGRAM = """
            SCAN 3
            VAR RETAIN
              给定 : REAL := 1.25;
              队列 : ARRAY[2..4] OF INT;
            END_VAR
            队列[2] := 1;
            TASK 读单 : BACKGROUND ON go TIMEOUT := 30
              单 := CALL("mi:order_read", INDEX := 0, LINE := "机组")
              YIELD;
              YIELD;
              配 := CALL("mi:recipe_query", ITEM := 单.ITEM, RECIPE := 0)
            END_TASK
            """;

    @Test
    void bothArchitecturesCanRecoverTheRuntimeLayoutFromOneChip() {
        var r = PlcToolchain.compile(RISC_2.hardware, ST, PROGRAM);
        var c = PlcToolchain.compile(CISC_2.hardware, ST, PROGRAM);
        byte[] image = PlcToolchain.pack(r, c).image();
        for (var cpu : List.of(RISC_2, CISC_2)) {
            var machine = boot(cpu, image);
            var layout = machine.layout();
            assertEquals((cpu == RISC_2 ? r : c).layout(), layout);
            assertEquals(3, layout.scanTicks());
            assertEquals(30, layout.tasks().getFirst().timeout());
            assertEquals("机组", layout.commands().getFirst().strings().get("LINE"));
            var field = machine.cpu().boot().metadata().fields().getFirst();
            assertTrue(field.deadband());
            assertEquals(1.25f, Float.intBitsToFloat(machine.cpu().bus().read(Region.NVRAM.base + field.offset(), 4)));
            assertEquals(3, layout.arrays().get("队列").count());
            int[] yields = layout.gates().stream().filter(g -> g.reason().name().equals("YIELD"))
                    .mapToInt(g -> g.pc()).toArray();
            assertEquals(2, yields.length);
            assertTrue(yields[0] < yields[1]);
        }
    }

    @Test
    void noSourceOrLibraryTextOnExecutableMediumAndNoBareBootWithoutExternalLibrary() {
        String source = fixture("boundary/library.mipl") + "\n# unique private source text\n";
        String library = fixture("libraries/温控库.mipl");
        for (CpuModel model : CpuModel.values()) {
            var build = PlcToolchain.compile(model.hardware, ST, source, IoCatalog.offline(),
                    Map.of(), ref -> new ParsedProgram.LibrarySource(library, true));
            byte[] image = build.image();
            var text = new String(image, StandardCharsets.UTF_8);
            assertFalse(text.contains("unique private source text"));
            assertFalse(text.contains(library));
            assertEquals(ImageException.Code.MISSING_LIBRARY, Bios.post(Hardware.minimum(model.hardware), image).failure().code);
            var bios = boot(model, image);
            assertEquals(Map.of("温控库", Binary.digest(library.getBytes(StandardCharsets.UTF_8))), bios.layout().libraries());
            scan(bios, build, 1, Map.of());
            assertEquals(100, result(bios.cpu(), build, "y"));
        }
    }

    @Test
    void malformedLayoutsAndOversubscribedTasksFailBeforeExecution() {
        var build = PlcToolchain.compile(CISC_2.hardware, ST, fixture("boundary/task.mipl"));
        var fw = build.linked().firmware();
        var sections = new ArrayList<>(fw.sections());
        var old = sections.removeLast();
        assertEquals(Section.Type.RODATA, old.type());
        for (int offset : List.of(4, 6, 7, 11, 12, old.size() - 1)) {
            byte[] copy = old.bytes();
            copy[offset] = (byte) 255;
            sections.add(Section.data(old.type(), old.address(), copy));
            byte[] changed = Mirm.write(Firmware.of(fw.flags(), fw.minRamBytes(), sections));
            sections.removeLast();
            var post = Bios.post(Hardware.minimum(CISC_2.hardware), changed, null, new byte[2048], IO);
            assertFalse(post.ready(), "offset " + offset);
            assertEquals(ImageException.Code.INVALID_FORMAT, post.failure().code);
        }
        var two = PlcToolchain.compile(RISC_3.hardware, ST, fixture("boundary/task.mipl") +
                "\nTASK second : BACKGROUND CONTINUOUS\n YIELD;\nEND_TASK\n");
        var post = Bios.post(Hardware.minimum(RISC_3.hardware), two.image(), null, new byte[2048], IO);
        assertEquals(ImageException.Code.POST_06_RAM_INSUFFICIENT, post.failure().code);
    }
}
