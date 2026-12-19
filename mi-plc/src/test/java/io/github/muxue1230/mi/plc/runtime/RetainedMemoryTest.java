package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.image.Metadata.Field;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static io.github.muxue1230.mi.plc.runtime.RetainChip.Kind.*;
import static org.junit.jupiter.api.Assertions.*;

class RetainedMemoryTest {
    private static final String A = "ab".repeat(32), B = "01".repeat(32);
    private static final Field LEVEL = new Field("level", "REAL", 0, 4, 1, true);
    private static final Field TOTAL = new Field("total", "INT", 4, 4, 1, false);
    private static final List<Field> FIELDS = List.of(LEVEL, TOTAL);

    private static byte[] values(float level, int count) {
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(level).putInt(count).array();
    }

    @Test
    void sharedPageSuppressesDriftButCommitsChangedIntegerOnlyOnce() {
        var chip = new RetainChip(EEPROM, 1024);
        var memory = new RetainedMemory(A, FIELDS, values(0, 0), List.of(chip));
        assertTrue(memory.commit(values(.001f, 5), true, false).isEmpty());
        assertArrayEquals(values(0, 0), memory.committed());
        assertTrue(memory.commit(values(.001f, 5), false, true).get(0));
        assertArrayEquals(values(0, 5), memory.committed());
        assertEquals(1, chip.writes(0));
        assertTrue(memory.commit(values(.0009f, 5), true, true).isEmpty());
        assertEquals(1, chip.writes(0));
        memory.commit(values(.0011f, 7), true, true);
        assertArrayEquals(values(.0011f, 7), memory.committed());
        assertEquals(2, chip.writes(0));
        assertEquals(0, chip.writes(1));
        memory.commit(values(.0018f, 8), true, false);
        var reinserted = RetainChip.load(EEPROM, 1024, chip.save());
        assertArrayEquals(values(.0011f, 7), new RetainedMemory(A, FIELDS, new byte[8], List.of(reinserted)).committed());
        assertEquals(2, reinserted.writes(0));
    }

    @Test
    void twoTechnologiesHaveIndependentCommitSchedules() {
        var slow = new RetainChip(EEPROM, 1024);
        var fast = new RetainChip(FRAM, 1024);
        var ram = new RetainedMemory(A, List.of(new Field("fast", "REAL", 1024, 4, 1, true)),
                new byte[1032], List.of(slow, fast));
        var live = new byte[1032];
        live[0] = 1;
        System.arraycopy(values(.00001f, 3), 0, live, 1024, 8);
        assertEquals(List.of(1), ram.commit(live, true, false).stream().boxed().toList());
        assertEquals(0, ram.committed()[0]);
        assertArrayEquals(values(.00001f, 3), java.util.Arrays.copyOf(fast.contents(), 8));
        assertEquals(List.of(0), ram.commit(live, false, true).stream().boxed().toList());
        assertArrayEquals(live, ram.committed());
        assertEquals(RetainChip.ENDURANCE, fast.remaining());
        assertEquals(1, slow.writes(0));
    }

    @Test
    void newImageMigratesCompatibleFieldsByNameEvenIfTheirAddressChanged() {
        var chip = new RetainChip(FRAM, 1024);
        new RetainedMemory(A, FIELDS, new byte[8], List.of(chip)).commit(values(2, 9), true, false);
        var moved = new Field("total", "INT", 0, 4, 1, false);
        byte[] expected = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(9).putInt(0).array();
        assertArrayEquals(expected, new RetainedMemory(B, List.of(moved), new byte[8], List.of(chip)).committed());
        for (var bad : List.of(new Field("other", "INT", 0, 4, 1, false), new Field("total", "UINT", 0, 4, 1, false),
                new Field("total", "INT", 0, 2, 1, false), new Field("total", "INT", 0, 4, 2, false))) {
            assertArrayEquals(new byte[8], new RetainedMemory(B, List.of(bad), new byte[8], List.of(chip)).committed());
        }
    }

    @Test
    void splitInstanceIsAllOrNothingOnMigration() {
        var first = new RetainChip(EEPROM, 1024);
        var second = new RetainChip(EEPROM, 1024);
        var whole = new Field("controller", "FB:PID", 1020, 8, 1, false);
        var ram = new RetainedMemory(A, List.of(whole), new byte[1028], List.of(first, second));
        var live = new byte[1028];
        System.arraycopy(values(3, 4), 0, live, 1020, 8);
        ram.commit(live, false, true);
        assertEquals(1, first.writes(63));
        assertEquals(1, second.writes(0));
        assertArrayEquals(live, new RetainedMemory(B, List.of(whole), new byte[1028], List.of(first, second)).committed());
        assertArrayEquals(new byte[1028], new RetainedMemory(A, List.of(whole), new byte[1028],
                List.of(first, new RetainChip(EEPROM, 1024))).committed());
    }

    @Test
    void enduranceFollowsTheChipAcrossInsertionsAndFailedWrites() {
        var chip = new RetainChip(EEPROM, 1024);
        byte[] value = new byte[1];
        for (int i = 1; i <= RetainChip.ENDURANCE; i++) {
            value[0]++;
            chip.apply(A, 0, value, 1, List.of());
            if (i == 899999) assertFalse(chip.warning());
            if (i == 900000) assertTrue(chip.warning());
        }
        var restored = RetainChip.load(EEPROM, 1024, chip.save());
        assertTrue(restored.readOnly());
        assertThrows(IllegalStateException.class, () -> restored.apply(B, 0, new byte[1], 1, List.of()));
        assertThrows(IllegalStateException.class, () -> new RetainedMemory(B, List.of(), new byte[1], List.of(restored)));
        assertEquals(value[0], restored.contents()[0]);
        assertThrows(IllegalArgumentException.class, () -> RetainChip.load(FRAM, 1024, chip.save()));
        byte[] corrupt = chip.save();
        corrupt[30] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> RetainChip.load(EEPROM, 1024, corrupt));
    }
}
