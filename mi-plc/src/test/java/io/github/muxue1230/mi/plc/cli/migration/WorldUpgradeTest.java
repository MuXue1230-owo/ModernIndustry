package io.github.muxue1230.mi.plc.cli.migration;

import io.github.muxue1230.mi.plc.cli.PlcCli;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.runtime.RetainChip;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

import static io.github.muxue1230.mi.plc.cli.migration.Nbt.*;
import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class WorldUpgradeTest {
    @TempDir Path temp;
    private static final String SOURCE = "SCAN 1\ny := 1 + 2;\n";
    private static final String DATA = "minecraft:custom_data";
    private static final PrintStream QUIET = new PrintStream(OutputStream.nullOutputStream());

    private static Tag tag(Object... pairs) {
        Tag t = new Tag();
        for (int i = 0; i < pairs.length; i += 2) t.put((String) pairs[i], pairs[i + 1]);
        return t;
    }

    private static Values list(Object... elements) { return new Values(COMPOUND, List.of(elements)); }
    private static Tag item(int slot, String id) { return tag("Slot", (byte) slot, "count", 1, "id", "mi:" + id); }
    private static Tag rom(String source) {
        var rom = item(0, "rom_1");
        rom.put("components", tag(DATA, tag("mi_rom_program", source, "mi_rom_cost", 22, "extra", 5L)));
        return rom;
    }
    private static Tag contents(Tag item) { return item.compound("components").compound(DATA); }

    private static Tag controller(String src) {
        return tag("id", "mi:programmable_controller", "hw_v", 1, "x", -1, "y", 32, "z", 9,
                "Items", list(rom(src), item(1, "ram_1"), item(2, "cpu_1")),
                "energy", 1234L, "running", (byte) 1, "signal", 15, "memory", tag("y", 55.0),
                "task_states", tag("pc", 5), "forced", tag("z", 12.0), "orders", tag("id", "unchanged"),
                "4c", 13, "4d", tag("state", 21L), "4e", new int[]{1, 2, 3});
    }

    private Path world(Tag data) throws IOException {
        Path p = Files.createDirectory(temp.resolve("source"));
        Files.write(p.resolve("level.dat"), Nbt.write(new Root("Level", data), true));
        return p;
    }

    private static Tag level(Path p) throws IOException { return Nbt.read(Files.readAllBytes(p.resolve("level.dat"))).value(); }
    private Path migrate(Path source, String to) throws IOException {
        Path dest = temp.resolve(to);
        WorldUpgrade.run(source, dest, null, Map.of(), QUIET);
        return dest;
    }

    @Test void stopResetArchiveAndRepeatedConversionConserveItemsOrdersAndImages() throws IOException {
        Tag a = controller(SOURCE);
        a.put("pending_drop_fast_cpu", (byte) 1);
        var old = tag("id", "mi:programmable_controller", "program", SOURCE, "fast_cpu", (byte) 1);
        var src = world(tag("one", a, "two", old, "card", item(2, "program_card")));
        byte[] original = Files.readAllBytes(src.resolve("level.dat"));
        var bytes = new ByteArrayOutputStream();
        var out = new PrintStream(bytes, true, UTF_8);
        assertEquals(0, PlcCli.run(new String[]{"world-check", src.toString()}, out, out));
        assertTrue(bytes.toString(UTF_8).contains("pending_program"));
        try (var stream = Files.list(src)) { assertEquals(1, stream.count()); }
        var dest = migrate(src, "first");
        Tag result = level(dest);
        Tag first = result.compound("one");
        assertEquals(2, first.number("hw_v"));
        assertFalse(first.flag("running"));
        assertTrue(first.flag("migration_stop"));
        assertEquals(0, first.number("signal"));
        assertEquals(1234L, first.get("energy"));
        assertEquals(3, first.list("Items").size());
        assertEquals(a.compound("orders"), first.compound("orders"));
        assertEquals(13, first.get("4c"));
        assertEquals(21L, first.compound("4d").get("state"));
        assertArrayEquals(new int[]{1, 2, 3}, (int[]) first.get("4e"));
        assertTrue(first.flag("pending_drop_fast_cpu"));
        for (String key : List.of("memory", "task_states", "forced", "pc", "plc_boundary")) assertFalse(first.containsKey(key));
        Tag fw = contents((Tag) first.list("Items").getFirst());
        assertEquals(5L, fw.get("extra"));
        assertFalse(fw.containsKey("mi_rom_program"));
        assertArrayEquals(PlcToolchain.compile(RISC_1.hardware, SOURCE).image(), fw.bytes("mi_rom_image", 16384));
        assertEquals(SOURCE, ProgramText.decompressSource(fw.bytes("mi_rom_source", 65536)));
        assertTrue(result.compound("two").flag("pending_drop_fast_cpu"));
        assertTrue(result.compound("two").list("Items").isEmpty());
        assertEquals(SOURCE, result.compound("two").source("pending_program"));
        var backup = Nbt.read(Files.readAllBytes(dest.resolve(".mi-upgrade/run-1/original-1.nbt")));
        assertArrayEquals(Nbt.write(new Root("", a), false), Nbt.write(backup, false));
        var second = migrate(dest, "second");
        migrate(src, "first");
        assertArrayEquals(original, Files.readAllBytes(src.resolve("level.dat")));
        assertEquals(-1, Files.mismatch(dest.resolve("level.dat"), second.resolve("level.dat")));
        assertFalse(Files.readString(second.resolve(".mi-upgrade/run-2/report.tsv")).contains("CREDIT"));
    }

    @Test void beforeAndAfterCreditImageAndReceiptInterruptionNeverPublishesAPartialWorld() throws IOException {
        Tag t = controller(SOURCE);
        t.put("pending_drop_fast_cpu", (byte) 1);
        Path src = world(t);
        Path reference = migrate(src, "reference");
        for (String step : List.of("before-credit", "after-credit", "before-image", "after-image", "before-receipt", "after-receipt")) {
            Path output = temp.resolve(step);
            var failure = assertThrows(IOException.class, () -> WorldUpgrade.run(src, output, null, Map.of(), QUIET,
                    stage -> { if (stage.equals(step)) throw new IOException(step); }));
            assertTrue(failure.getMessage().endsWith(step), failure.getMessage());
            assertFalse(Files.exists(output));
            migrate(src, step);
            assertEquals(-1, Files.mismatch(reference.resolve("level.dat"), output.resolve("level.dat")));
            assertEquals(-1, Files.mismatch(reference.resolve(".mi-upgrade/run-1/report.tsv"), output.resolve(".mi-upgrade/run-1/report.tsv")));
        }
        try (var files = Files.list(temp)) { assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith(".mi-"))); }
    }

    @Test void conflictingProgramsBrokenSourceAndMissingLibraryDoNotOverwriteMedia() throws IOException {
        var conflict = controller(SOURCE);
        conflict.put("program", "x := 5;");
        Tag bad = controller("x := ;");
        Tag lib = controller("#!MI-PLC 1\n#@use mi:unknown\nx := F(5);");
        Tag src = tag("conflict", conflict, "bad", bad, "lib", lib);
        Tag data = level(migrate(world(src), "copied"));
        for (String key : src.keySet()) {
            assertEquals(src.compound(key).get("Items"), data.compound(key).get("Items"));
            assertTrue(data.compound(key).flag("migration_stop"));
        }
        assertEquals("x := 5;", data.compound("conflict").source("pending_program"));
    }

    @Test void retainedScalarsGoOnlyToRealChipsAndTransientVariablesStayArchived() throws IOException {
        String code = "VAR RETAIN counter : INT; drift : REAL; END_VAR\nx := counter + 1;";
        Tag regular = controller(code);
        Tag rack = controller(code);
        rack.put("memory", tag("counter", 42d, "drift", 0.0002d, "x", 13d));
        rack.put("Items", list(rom(code), item(1, "ram_1"), item(2, "cpu_1"), item(3, "plc_backplane"), item(8, "eeprom_1")));
        Path output = migrate(world(tag("rack", rack, "empty", regular)), "retained");
        Tag data = level(output);
        String report = Files.readString(output.resolve(".mi-upgrade/run-1/report.tsv"));
        assertEquals(regular.get("Items"), data.compound("empty").get("Items"), report);
        var items = data.compound("rack").list("Items");
        assertEquals(5, items.size());
        Tag memory = contents((Tag) items.get(4));
        var chip = RetainChip.load(RetainChip.Kind.EEPROM, 1024, memory.bytes("mi_nvram", RetainChip.MAX_RECORD));
        assertEquals(42, ByteBuffer.wrap(chip.contents()).order(ByteOrder.LITTLE_ENDIAN).getInt(), report);
        assertEquals(0.0002f, ByteBuffer.wrap(chip.contents()).order(ByteOrder.LITTLE_ENDIAN).getFloat(4), report);
        assertEquals(1, chip.writes(0));
        assertEquals(-1, Files.mismatch(output.resolve("level.dat"), migrate(output, "again").resolve("level.dat")));
    }

    @Test void inventoryRequiresExplicitTargetAndPreservesCardsAndBlueprints() throws IOException {
        var card = item(2, "program_card");
        var blueprint = tag("mi_config_only", (byte) 1, "id", "mi:programmable_controller", "program", SOURCE);
        var lib = rom("#!MI-PLC 1\n#@name math\nFUNCTION Add : INT\n Add := 1;\nEND_FUNCTION");
        var source = world(tag("Inventory", list(rom(SOURCE), card, lib), "layout", blueprint));
        var noCpu = migrate(source, "noCpu");
        assertEquals(-1, Files.mismatch(source.resolve("level.dat"), noCpu.resolve("level.dat")));
        Path dst = temp.resolve("cisc");
        assertEquals(0, PlcCli.run(new String[]{"migrate", source.toString(), "-o", dst.toString(), "--cpu", "cisc_2"}, QUIET, QUIET));
        Tag result = level(dst);
        assertEquals(blueprint, result.get("layout"));
        var items = result.list("Inventory");
        assertEquals(card, items.get(1));
        assertEquals(lib, items.get(2));
        byte[] code = contents((Tag) items.getFirst()).bytes("mi_rom_image", 16384);
        assertNotNull(Mirm.read(code).text(CISC_2.hardware.isa()));
        assertThrows(IOException.class, () -> migrate(source, "cisc"));
    }

    private static void region(Path p, Tag chunk, int code) throws IOException {
        Files.createDirectories(p.getParent());
        var root = new Root("", chunk);
        byte[] body = (code & 127) == 2 ? Anvil.encode(root) : Nbt.write(root, code == 1);
        if ((code & 128) != 0) {
            Files.write(p.resolveSibling("c.-1.0.mcc"), body);
            body = new byte[0];
        }
        byte[] file = new byte[12288];
        var buf = ByteBuffer.wrap(file);
        buf.putInt(31 * 4, 513);
        buf.putInt(4096 + 31 * 4, 1000000);
        buf.position(8192).putInt(body.length + 1).put((byte) code).put(body);
        Files.write(p, file);
    }

    private static Tag chunk(Path p) throws IOException {
        Tag[] t = new Tag[1];
        Anvil.walk(p, null, "test", (where, root) -> {
            assertEquals("test [-1,0]", where);
            t[0] = root.value();
            return false;
        });
        return t[0];
    }

    @Test void nativeRegionAndExternalSidecarWorkAcrossDimensionsWithEntityDeduplication() throws IOException {
        Path source = world(new Tag());
        var dropped = tag("id", "minecraft:item", "Item", item(0, "high_speed_processor"),
                "Pos", new Values(6, List.of(-0.75d, 32.2d, 9d)));
        var old = tag("id", "mi:programmable_controller", "x", -1, "y", 32, "z", 9, "fast_cpu", (byte) 1,
                "pending_drop_fast_cpu", (byte) 1);
        var installed = controller(SOURCE);
        installed.put("pending_drop_fast_cpu", (byte) 1);
        installed.put("Items", list(rom(SOURCE), item(1, "ram_1"), item(2, "high_speed_processor")));
        var states = new long[256];
        states[9] = 1L << 60;
        var section = tag("Y", (byte) 2, "block_states", tag("palette", list(tag("Name", "minecraft:air"),
                tag("Name", "mi:programmable_controller")), "data", states));
        var body = tag("sections", list(section), "block_entities", list(old, installed));
        String file = "region/r.-1.0.mca";
        region(source.resolve(file), body, 2);
        region(source.resolve("entities/r.-1.0.mca"), tag("Entities", list(dropped)), 1);
        region(source.resolve("DIM-1/" + file), body, 130);
        region(source.resolve("DIM1/" + file), body, 3);
        Path dest = migrate(source, "converted");
        Path twice = migrate(dest, "twice");
        for (String dim : List.of("", "DIM-1/", "DIM1/")) {
            var region = dest.resolve(dim + file);
            assertEquals(-1, Files.mismatch(region, twice.resolve(dim + file)));
            assertEquals(1000000, ByteBuffer.wrap(Files.readAllBytes(region)).getInt(4096 + 31 * 4));
            var list = chunk(region).list("block_entities");
            assertEquals(!dim.isEmpty(), ((Tag) list.getFirst()).flag("pending_drop_fast_cpu"));
            assertFalse(((Tag) list.getLast()).flag("pending_drop_fast_cpu"));
            assertEquals(3, ((Tag) list.getLast()).list("Items").size());
        }
        String sidecar = "DIM-1/region/c.-1.0.mcc";
        assertEquals(-1, Files.mismatch(dest.resolve(sidecar), twice.resolve(sidecar)));
        assertNotEquals(-1, Files.mismatch(source.resolve(sidecar), dest.resolve(sidecar)));
    }

    @Test void wholeWorldPublicationRefusesLockedNestedExistingOrCorruptInput() throws IOException {
        Path src = world(controller(SOURCE));
        var dst = temp.resolve("out");
        try (var channel = FileChannel.open(src.resolve("session.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = channel.lock()) {
            assertThrows(IOException.class, () -> migrate(src, "out"));
        }
        assertThrows(IOException.class, () -> migrate(src, "source"));
        assertThrows(IOException.class, () -> migrate(src, "source/subdir"));
        Files.createDirectory(temp.resolve("existing"));
        assertThrows(IOException.class, () -> migrate(src, "existing"));
        Files.write(src.resolve("r.0.0.mca"), new byte[64]);
        assertThrows(IOException.class, () -> migrate(src, "out"));
        assertFalse(Files.exists(dst));
        assertEquals(1, level(src).number("hw_v"));
        assertNotEquals(0, PlcCli.run(new String[]{"world-check", src.toString(), "-o", dst.toString()}, QUIET, QUIET));
        assertNotEquals(0, PlcCli.run(new String[]{"migrate", src.toString()}, QUIET, QUIET));
    }

    @Test void nbtPreservesRawNumbersEmptyListTypesAndModifiedUtf8() throws IOException {
        var root = new Root("存档", tag("long", 2L, "short", (short) -3, "int", 44, "byte", (byte) 9,
                "bytes", new byte[]{7, -1}, "int64", new long[]{Long.MIN_VALUE}, "int32", new int[]{42},
                "float", Float.intBitsToFloat(0x7fc00003), "dbl", Double.longBitsToDouble(0x7ff8000000000001L),
                "text", "泵\0🔧", "empty", new Values(1, List.of()), "nested", list(tag("x", 4))));
        for (boolean gzip : new boolean[]{true, false}) {
            byte[] encoded = Nbt.write(root, gzip);
            assertArrayEquals(encoded, Nbt.write(Nbt.read(encoded), gzip));
            assertThrows(IOException.class, () -> Nbt.read(Arrays.copyOf(encoded, encoded.length - 4)));
        }
        assertThrows(IOException.class, () -> Nbt.read(new byte[]{10, 0, 0, 7, 0, 0, 127, -1, -1, -1, 0}));
    }
}
