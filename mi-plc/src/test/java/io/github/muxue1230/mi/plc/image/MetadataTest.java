package io.github.muxue1230.mi.plc.image;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.LinkScript;
import io.github.muxue1230.mi.plc.link.Linker;
import io.github.muxue1230.mi.plc.link.LinkedProgram;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.Target.Isa.*;
import static io.github.muxue1230.mi.plc.image.Metadata.*;
import static io.github.muxue1230.mi.plc.image.Section.Type.*;
import static io.github.muxue1230.mi.plc.ir.Scalar.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class MetadataTest {
    private static final Target CPU = new Target(CISC, 16, false);
    private static final Section TEXT = Section.text(CPU, 0x1000, new byte[]{(byte) 0x8b, (byte) 0xc1, -12});
    private static final Io IN = new Io("设备.运行", 0, false, BOOL, 0, 1, 0);
    private static final Io OUT = new Io("设备.运行", 0, true, BOOL, 0, 1, 1);
    private static final Field RETAINED = new Field("温度", "REAL", 4, 4, 1, true);
    private static final Probe PROBE = new Probe(CISC, 9, 0x1002, "例程.st", 2, 3, 5);

    @Test
    void validatesSlotNamesDirectionAndSafeValueType() {
        var io = new Metadata(List.of(IN, OUT), List.of(), List.of(), List.of());
        assertEquals(0xe000, IN.address());
        assertEquals(0xe800, OUT.address());
        assertEquals(1, io.safeOutputs()[0]);
        assertTrue(OUT.accepts(0));
        assertThrows(IllegalArgumentException.class, () -> OUT.accepts(2));
        assertThrows(IllegalArgumentException.class, () -> new Io("超界", 512, false, INT, -1, 10, 0));
        assertThrows(IllegalArgumentException.class, () -> new Io("量程", 1, true, INT, 1, 100, 0));
        assertThrows(IllegalArgumentException.class, () -> new Io("无穷", 1, true, REAL, 0, 0x7f800000, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new Metadata(List.of(IN, IN), List.of(), List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Metadata(List.of(),
                List.of(new Mailbox("甲", 0), new Mailbox("乙", 0)), List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () ->
                new Metadata(List.of(), List.of(), List.of(), List.of(PROBE, PROBE)));
    }

    @Test
    void retainedFieldsNeedDeclaredStorageAndAnEligibleSection() {
        var meta = new Metadata(List.of(), List.of(), List.of(RETAINED), List.of(PROBE));
        var sections = new ArrayList<>(meta.sections());
        sections.add(TEXT);
        sections.add(new Section(RETAIN_INIT, 1, 0xc004, 4, new byte[4]));
        var fw = Firmware.of(0, 16, sections);
        assertEquals(meta, Metadata.read(Mirm.read(Mirm.write(fw))));
        var shifted = new Field("温度", "REAL", 0, 4, 1, false);
        assertTrue(shifted.compatible(RETAINED));
        assertFalse(shifted.compatible(new Field("温度", "REAL", 0, 4, 2, false)));
        assertFalse(shifted.compatible(new Field("温度", "INT", 0, 4, 1, false)));
        assertFalse(shifted.compatible(new Field("其他", "REAL", 0, 4, 1, false)));
        assertThrows(IllegalArgumentException.class, () -> new Metadata(List.of(), List.of(),
                List.of(RETAINED, new Field("id", "INT", 2, 4, 1, false)), List.of()));
        sections.set(3, Section.data(RETAIN_INIT, 0xc004, new byte[4]));
        assertThrows(ImageException.class, () -> Mirm.write(Firmware.of(0, 16, sections)));
        sections.set(3, new Section(RETAIN_INIT, 1, 0xc000, 4, new byte[4]));
        assertThrows(ImageException.class, () -> Mirm.write(Firmware.of(0, 16, sections)));
        sections.set(3, new Section(DATA_INIT, 1, 0x8000, 8, new byte[8]));
        assertEquals(meta, Metadata.read(Firmware.of(Firmware.PERSIST_ALL, 16, sections)));
    }

    @Test
    void rejectsTruncatedTablesReservedTagsAndInvalidUtf8() {
        var metadata = new Metadata(List.of(IN), List.of(new Mailbox("命令", 65535)), List.of(RETAINED), List.of(PROBE));
        for (var s : metadata.sections()) {
            for (int i = 1; i < s.size(); i++) {
                var partial = Section.data(s.type(), 0, Arrays.copyOf(s.bytes(), i));
                assertThrows(IllegalArgumentException.class, () -> MetadataCodec.decode(List.of(partial)));
            }
            for (int offset : new int[]{0, 2, s.size() - 1}) {
                byte[] data = s.bytes();
                data[offset] = -1;
                assertThrows(IllegalArgumentException.class, () ->
                        MetadataCodec.decode(List.of(Section.data(s.type(), 0, data))));
            }
            var extra = Section.data(s.type(), 0, Arrays.copyOf(s.bytes(), s.size() + 1));
            assertThrows(IllegalArgumentException.class, () -> MetadataCodec.decode(List.of(extra)));
        }
        for (int pos : List.of(6, 7)) {
            var raw = metadata.sections().getFirst().bytes();
            raw[pos] = 100;
            assertThrows(IllegalArgumentException.class, () ->
                    MetadataCodec.decode(List.of(Section.data(IO_MAP, 0, raw))));
        }
    }

    private static LinkedProgram withProbe(Target t) {
        var probe = new Probe(t.isa(), 1, 0x1000, "程序", 1, 1, 4);
        var meta = new Metadata(List.of(), List.of(), List.of(), List.of(probe));
        var script = new LinkScript(0, 0, 0, 0, 0, 16, 0, Map.of(), meta.sections());
        var object = Assembler.assemble(t, "程序", ".global main\nmain: HLT");
        return Linker.link(List.of(object), "main", script);
    }

    @Test
    void fatRetainsIndependentDebugTablesAndRejectsProbeInsideInstruction() {
        var fat = Linker.pack(withProbe(new Target(RISC, 16, false)), withProbe(CPU));
        var boot = Loader.load(Hardware.minimum(CPU), fat.image());
        assertEquals(List.of(RISC, CISC), boot.metadata().probes().stream().map(Probe::isa).toList());
        for (int pc : List.of(0x1001, 0x1003, 0x8000)) {
            Probe probe = new Probe(CISC, 1, pc, "", 1, 1, 2);
            var meta = new Metadata(List.of(), List.of(), List.of(), List.of(probe));
            var fw = Firmware.of(0, 0, List.of(TEXT, meta.sections().getFirst()));
            assertThrows(ImageException.class, () -> Mirm.write(fw));
        }
    }
}
