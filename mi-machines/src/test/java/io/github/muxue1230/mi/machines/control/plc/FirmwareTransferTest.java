package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.gui.FirmwareTransfer;
import io.github.muxue1230.mi.machines.gui.ProgramTransferPayloads;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

import static io.github.muxue1230.mi.machines.gui.FirmwareTransfer.CHUNK;
import static io.github.muxue1230.mi.machines.gui.FirmwareTransfer.LIMIT;
import static org.junit.jupiter.api.Assertions.*;

class FirmwareTransferTest {
    @Test
    void onlyOwnedSingleChunkSnapshotsTransferTheirArray() {
        var tag = new CompoundTag();
        for (int size : new int[]{0, 1, BinaryTags.CHUNK, BinaryTags.CHUNK + 1}) {
            var data = new byte[size];
            Arrays.fill(data, (byte) 79);
            BinaryTags.put(tag, "borrowed", data, LIMIT);
            BinaryTags.putOwned(tag, "state", data, LIMIT);
            assertArrayEquals(data, BinaryTags.get(tag, "state", LIMIT));
            if (size > 0) {
                var chunk = ((ByteArrayTag) ((ListTag) tag.get("state")).get(0)).getAsByteArray();
                if (size <= BinaryTags.CHUNK) assertSame(data, chunk);
                else assertNotSame(data, chunk);
                data[0] = 0;
                assertEquals(79, BinaryTags.get(tag, "borrowed", LIMIT)[0]);
            } else assertFalse(tag.contains("state"));
        }
        assertThrows(IllegalArgumentException.class, () -> BinaryTags.putOwned(tag, "state", new byte[8], 7));
    }

    @Test
    void draftIsAtomicAcrossChunkBoundariesAndSeparateMenus() {
        String source = "a".repeat(4089) + "🟢" + "泵".repeat(27909);
        var draft = new ProgramHost.Draft(source, Map.of("主泵", "东线"), Map.of("limit", 12.5));
        var parts = ProgramTransferPayloads.split(draft.encode());
        var receiver = new ProgramTransferPayloads.Assembler();
        var kind = ProgramTransferPayloads.C2S_INSTALL;
        assertEquals(4095, parts.getFirst().length());
        String value = null;
        for (int i = 0; i < parts.size(); i++) {
            assertNull(value);
            String part = new String(parts.get(i).getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
            value = receiver.accept(4, kind, 1, i, parts.size(), part);
            if (i == 0) {
                assertNull(receiver.accept(5, kind, 1, 0, 2, "other"));
                assertNull(receiver.accept(4, (byte) 0, 1, 0, 2, "partial"));
            }
        }
        assertEquals(draft, ProgramHost.Draft.decode(value));
        assertEquals("other!", receiver.accept(5, kind, 1, 1, 2, "!"));
        for (String bad : new String[]{"", "32001\n", "3\nx", "0\nP:p=NaN", "0\nP:x=1\nP:x=1", "0\nY:tag=test"}) {
            assertThrows(IllegalArgumentException.class, () -> ProgramHost.Draft.decode(bad));
        }
        assertThrows(IllegalArgumentException.class, () -> ProgramTransferPayloads.split("x".repeat(64001)));
    }

    @Test
    void everyByteSurvivesTheWireAndChipWithoutTextConversion() {
        for (int size : new int[]{1, CHUNK - 1, CHUNK, CHUNK + 1, LIMIT}) {
            byte[] image = new byte[size];
            new java.util.Random(size).nextBytes(image);
            var wire = new FirmwareTransfer.Receiver();
            byte[] received = null;
            for (int offset = 0; offset < size; offset += CHUNK) {
                assertNull(received);
                received = wire.accept(8, offset / CHUNK, size, Arrays.copyOfRange(image, offset, Math.min(size, offset + CHUNK)));
            }
            assertArrayEquals(image, received);
            var tag = new CompoundTag();
            BinaryTags.put(tag, "rom", received, LIMIT);
            Arrays.fill(received, (byte) 0);
            assertArrayEquals(image, BinaryTags.get(tag, "rom", LIMIT));
            assertThrows(IllegalArgumentException.class, () -> BinaryTags.get(tag, "rom", size - 1));
            BinaryTags.put(tag, "rom", new byte[0], LIMIT);
            assertFalse(tag.contains("rom"));
        }
    }

    @Test
    void rejectsMismatchedIdsGapsOversizedAndMalformedChunks() {
        var wire = new FirmwareTransfer.Receiver();
        byte[] part = new byte[CHUNK];
        assertThrows(IllegalArgumentException.class, () -> wire.accept(1, 0, LIMIT + 1, part));
        assertThrows(IllegalArgumentException.class, () -> wire.accept(1, 0, LIMIT, new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> wire.accept(1, 1, LIMIT, part));
        assertNull(wire.accept(1, 0, LIMIT, part));
        assertThrows(IllegalArgumentException.class, () -> wire.accept(2, 1, LIMIT, part));
        assertThrows(IllegalArgumentException.class, () -> wire.accept(1, 1, LIMIT, part));
        assertNull(wire.accept(2, 0, LIMIT, part));
        assertThrows(IllegalArgumentException.class, () -> wire.accept(2, 2, LIMIT, part));
        assertNull(wire.accept(3, 0, CHUNK + 1, part));
        assertEquals(CHUNK + 1, wire.accept(3, 1, CHUNK + 1, new byte[]{3}).length);
        assertThrows(IllegalArgumentException.class, () -> wire.accept(3, 1, CHUNK + 1, new byte[]{3}));
        var tag = new CompoundTag();
        tag.putString("rom", "not a chip");
        assertThrows(IllegalArgumentException.class, () -> BinaryTags.get(tag, "rom", LIMIT));
        var list = new ListTag();
        list.add(new ByteArrayTag(new byte[2]));
        list.add(new ByteArrayTag(new byte[1]));
        tag.put("rom", list);
        assertThrows(IllegalArgumentException.class, () -> BinaryTags.get(tag, "rom", LIMIT));
        assertThrows(IllegalArgumentException.class, () -> BinaryTags.put(tag, "rom", new byte[LIMIT + 1], LIMIT));
    }
}
