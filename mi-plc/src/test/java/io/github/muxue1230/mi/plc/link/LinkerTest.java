package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.ImageException;
import io.github.muxue1230.mi.plc.image.Loader;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.risc.RiscWord;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.plc.FormatContractTest.fixture;
import static io.github.muxue1230.mi.plc.Target.Isa.*;
import static io.github.muxue1230.mi.plc.link.Relocation.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

public class LinkerTest {
    private static final Target R2 = new Target(RISC, 16, false);
    private static final Target C2 = new Target(CISC, 16, false);
    private static final Target C3 = new Target(CISC, 32, true);
    private static final Path REPLAY = Path.of("build", "ic2-replay");

    private static ObjectFile program(Target target, String source) {
        return Assembler.assemble(target, "demo." + target.isa().sourceExtension, ".global main\nmain:\n" + source);
    }

    private static LinkedProgram link(Target target, String source) {
        return Linker.link(List.of(program(target, source)));
    }

    private static List<ObjectFile> sampleObjects(Target target) throws IOException {
        var result = new ArrayList<ObjectFile>();
        for (String name : List.of("main", "lib")) {
            String unit = name + "." + target.isa().sourceExtension;
            try (var in = LinkerTest.class.getResourceAsStream("/link/" + unit)) {
                assertNotNull(in);
                var obj = Assembler.assemble(target, unit, new String(in.readAllBytes(), StandardCharsets.UTF_8));
                var bytes = ObjectCodec.write(obj);
                var decoded = ObjectCodec.read(bytes, target.isa());
                assertArrayEquals(bytes, ObjectCodec.write(decoded));
                assertThrows(IllegalArgumentException.class, () -> ObjectCodec.read(bytes, target.isa() == CISC ? RISC : CISC));
                result.add(decoded);
            }
        }
        return result;
    }

    public static Linker.Fat sample() throws IOException {
        return Linker.linkFat(sampleObjects(R2), sampleObjects(C2), "main", LinkScript.standard());
    }

    @Test
    void twoActualAssemblersReproduceTheHandmadeImages() throws IOException {
        var r = link(R2, "HLT");
        var c = link(C2, "HLT");
        assertArrayEquals(fixture("risc"), r.image());
        assertArrayEquals(fixture("cisc"), c.image());
        assertArrayEquals(fixture("fat"), Linker.pack(r, c).image());
    }

    @Test
    void assemblesObjectsLinksAcrossModulesAndProducesReplayArtifacts() throws IOException {
        Files.createDirectories(REPLAY);
        var fat = sample();
        assertArrayEquals(fat.image(), sample().image());
        assertEquals(0, fat.firmware().entry());
        Files.write(REPLAY.resolve("shared.mirm"), fat.image());
        for (var linked : List.of(fat.risc(), fat.cisc())) {
            var target = linked.target();
            var isa = target.isa();
            for (var obj : sampleObjects(target)) {
                String basename = obj.source().split("\\.")[0];
                Files.write(REPLAY.resolve(basename + "." + isa.objectExtension), ObjectCodec.write(obj));
            }
            Files.writeString(REPLAY.resolve(isa + ".map"), linked.map());
            Files.write(REPLAY.resolve(isa + ".mirm"), linked.image());
            var hw = new Hardware(target, 16384, List.of(16384), List.of(1024));
            var boot = Loader.load(hw, fat.image());
            var bus = boot.bus();
            var symbols = linked.exports();
            assertEquals(0x1000, symbols.get("main"));
            assertEquals(0x8000, symbols.get("value"));
            assertEquals(0x8004, symbols.get("buffer"));
            assertEquals(0xc000, symbols.get("retained"));
            assertEquals(0x8010, linked.stackBottom());
            assertEquals(linked.stackBottom(), boot.stackBottom());
            assertEquals(1, bus.read(symbols.get("constant"), 4));
            assertEquals(41, bus.read(symbols.get("value"), 4));
            assertEquals(0, bus.read(symbols.get("buffer"), 4));
            assertEquals(513, bus.read(symbols.get("retained"), 2));
            int function = symbols.get("increase");
            assertEquals("lib." + isa.sourceExtension, linked.locate(function).source());
            assertEquals(4, linked.locate(function).line().number());
            assertNull(linked.locate(0xfff));
            assertNull(linked.locate(symbols.get("constant")));
            if (isa == RISC) {
                assertEquals(0x8000, new RiscWord(bus.fetchWord(0x1000)).immediate());
                assertEquals(function, new RiscWord(bus.fetchWord(0x100c)).branchAddress(0x100c));
                assertEquals(symbols.get("constant"), new RiscWord(bus.fetchWord(function)).immediate());
            } else {
                assertEquals(0x8000, CiscInstruction.fetch(bus, 0x1000).displacement());
                assertEquals(function, CiscInstruction.fetch(bus, 0x1005).branchAddress(0x1005));
            }
        }
        assertEquals(fat.risc().exports().get("constant"), fat.cisc().exports().get("constant"));
        try (var in = getClass().getResourceAsStream("/link/replay-v1.txt")) {
            assertNotNull(in);
            var files = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
            assertEquals(7, files.size());
            for (String line : files) {
                var fields = line.split(" ", 2);
                byte[] expected = HexFormat.of().parseHex(fields[1]);
                assertArrayEquals(expected, Files.readAllBytes(REPLAY.resolve(fields[0])), fields[0]);
            }
        }
    }

    @Test
    void symbolsDoNotLeakBetweenObjectsOrArchitectures() {
        var caller = program(R2, "    BL other\nHLT");
        var missing = assertThrows(BuildException.class, () -> Linker.link(List.of(caller)));
        assertEquals("link.undefined_symbol", missing.diagnostic.code());
        assertEquals("demo.mrasm", missing.diagnostic.source());
        assertEquals(3, missing.diagnostic.line());
        assertEquals(5, missing.diagnostic.column());
        assertEquals(13, missing.diagnostic.endColumn());
        var privateLib = Assembler.assemble(R2, "lib", "other: RET");
        assertThrows(BuildException.class, () -> Linker.link(List.of(caller, privateLib)));
        var wrongLib = Assembler.assemble(C2, "lib", ".global other\nother: RET");
        assertEquals("link.cross_isa", assertThrows(BuildException.class,
                () -> Linker.link(List.of(caller, wrongLib))).diagnostic.code());
        assertThrows(BuildException.class, () -> Linker.link(List.of(caller, caller)));
        assertThrows(BuildException.class, () -> Linker.link(List.of(caller, program(new Target(RISC, 8, false), "HLT"))));
        assertThrows(BuildException.class, () -> Assembler.assemble(R2, "missing", ".global absent\nHLT"));
        assertThrows(BuildException.class, () -> Assembler.assemble(R2, "dup", "x: HLT\nx: HLT"));
        var bad = assertThrows(BuildException.class, () -> Assembler.assemble(C2, "定位", "; 行一\n标签:   MOV AX, [65536]"));
        assertEquals(2, bad.diagnostic.line());
        assertEquals(7, bad.diagnostic.column());
        assertEquals("asm.invalid_operand", bad.diagnostic.code());
    }

    @Test
    void requiresCompatibleSharedLayoutAndExecutableBranchDestinations() {
        var r = link(R2, "HLT\n.data\n.word 1");
        var c = link(C2, "HLT\n.data\n.word 2");
        assertEquals("link.fat_layout_mismatch", assertThrows(BuildException.class,
                () -> Linker.pack(r, c)).diagnostic.code());
        assertArrayEquals(r.image(), Mirm.write(Mirm.read(r.image())));
        for (String src : List.of("JMP 1\nMOV AX, 0x1234\nHLT", "JMP.S -1", "CALL value\n.data\nvalue: .word 0")) {
            assertThrows(BuildException.class, () -> link(C2, src), src);
        }
        assertThrows(BuildException.class, () -> link(R2, "BL data\n.data\ndata: .word 1"));
        assertThrows(BuildException.class, () -> link(R2, "B #0"));
        var displacement = "JMP.S done\n" + "HLT\n".repeat(128) + "done: HLT";
        assertEquals("link.relative_overflow", assertThrows(BuildException.class,
                () -> link(C2, displacement)).diagnostic.code());
        var tooLong = "CALL done\n" + "HLT\n".repeat(32768) + "done: HLT";
        assertEquals("link.relative_overflow", assertThrows(BuildException.class,
                () -> link(C3, tooLong)).diagnostic.code());
        var near = link(C2, "JMP.S done\n" + "HLT\n".repeat(127) + "done: HLT");
        assertEquals(127, near.firmware().text(CISC).bytes()[1]);
    }

    @Test
    void rejectsBadLayoutsAndChecksLowModeIndependentlyOfTheChip() {
        String oversized = "HLT\n.rodata\n.space 28672";
        assertEquals("link.unreachable", assertThrows(BuildException.class, () -> link(C2, oversized)).diagnostic.code());
        var large = link(C3, oversized);
        assertEquals(0xb0000, large.firmware().sections().get(1).address());
        assertThrows(ImageException.class, () -> Loader.load(Hardware.minimum(C3), large.image()));
        var low = link(C2, "HLT\n.rodata\n.space 20000");
        assertThrows(ImageException.class, () -> Loader.load(Hardware.minimum(C2), low.image()));
        assertEquals(C2, Loader.load(new Hardware(C2, 32768, List.of(16384), List.of()), low.image()).target());
        assertThrows(BuildException.class, () -> link(C2, "HLT\n.bss\n.space 16384"));
        var r = link(R2, "MOV R0, #big\nHLT\n.bss\nbig: .space 16384");
        assertEquals(32768, r.firmware().minRamBytes());
        assertEquals(1, RiscWord.decode(r.firmware().text(RISC).bytes(), 4).immediate());
        var s = new LinkScript(0, 0, 0xbffc, 0, 0, 16, 0, Map.of(), List.of());
        assertEquals("link.stack_overlap", assertThrows(BuildException.class, () ->
                Linker.link(List.of(program(C3, "HLT\n.data\n.word 42")), "main", s)).diagnostic.code());
        var ext = new LinkScript(0, 0, 0, 0, 0, 16, 0, Map.of("timer", 0xf280, "mask", 0x800), List.of());
        var absolute = Linker.link(List.of(program(C2, "MMIO.R32 EAX, [timer]\nCALL mask\nHLT")), "main", ext);
        var bus = Loader.load(Hardware.minimum(C2), absolute.image()).bus();
        assertEquals(0xf280, CiscInstruction.fetch(bus, 0x1000).displacement());
        assertEquals(0x800, CiscInstruction.fetch(bus, 0x1004).branchAddress(0x1004));
    }

    private static byte[] patch(byte[] bytes, int index, int value) {
        var out = bytes.clone();
        out[index] = (byte) value;
        int crc = Mirm.crc16(Arrays.copyOf(out, out.length - 2));
        ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).putShort(out.length - 2, (short) crc);
        return out;
    }

    @Test
    void objectReaderRejectsVersionDriftMalformedRowsAndIncompatibleRelocations() {
        var obj = program(R2, "B loop\nloop: HLT");
        byte[] bytes = ObjectCodec.write(obj);
        for (int i : List.of(0, 4, 5, 6, 7, 8, 15, 19, 23, 27, 31, 35, 39, 43, 45, 46)) {
            assertThrows(IllegalArgumentException.class, () -> ObjectCodec.read(patch(bytes, i, 0xff), RISC), "byte " + i);
        }
        for (int i = 0; i < bytes.length; i++) {
            byte[] cut = Arrays.copyOf(bytes, i);
            assertThrows(IllegalArgumentException.class, () -> ObjectCodec.read(cut, RISC));
        }
        for (var r : List.of(new Relocation(0, C_REL16, "loop", 0), new Relocation(1, R_BRANCH22, "loop", 0),
                new Relocation(0, R_HI16, "loop", 0), new Relocation(4, R_BRANCH22, "loop", 0))) {
            assertThrows(IllegalArgumentException.class, () -> new ObjectFile(R2, "bad", obj.text(), obj.rodata(),
                    obj.data(), obj.bss(), obj.retain(), obj.symbols(), List.of(r), obj.lines()));
        }
        bytes[45] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> ObjectCodec.read(bytes, RISC));
        var reference = obj.text();
        obj.text()[0]++;
        assertArrayEquals(reference, obj.text());
        var c = program(C3, "MOV ECX, value\nHLT\n.data\nvalue: .word 0");
        assertEquals(C_IMM32, c.relocations().getFirst().kind());
        assertEquals(0x8000, CiscInstruction.decode(C3, Linker.link(List.of(c)).firmware().text(CISC).bytes(), 0).immediate());
    }

    @Test
    void abiPreservesRegistersAndPlacesArgumentsAboveTheReturnAddress() {
        for (int width : List.of(8, 16, 32)) {
            var r = CallingConvention.forTarget(new Target(RISC, width, false));
            assertEquals(List.of(0, 1, 2, 3), r.arguments());
            assertEquals(List.of(4, 5, 6, 7, 8, 9, 10, 11), r.calleeSaved());
            assertEquals(14, r.linkRegister());
            assertEquals(0, r.returnBytes());
            assertThrows(IllegalArgumentException.class, () -> r.stackOffset(3));
            assertEquals(0, r.stackOffset(4));
            assertEquals(4, r.stackOffset(5));
            var c = CallingConvention.forTarget(new Target(CISC, width, false));
            assertEquals(List.of(3, 6, 7, 5), c.calleeSaved());
            assertEquals(List.of(0, 1, 2), c.callerSaved());
            assertEquals(width == 32 ? 4 : 2, c.returnBytes());
            assertEquals(c.returnBytes(), c.stackOffset(0));
            assertEquals(2 * c.returnBytes(), c.stackOffset(1));
        }
    }
}
