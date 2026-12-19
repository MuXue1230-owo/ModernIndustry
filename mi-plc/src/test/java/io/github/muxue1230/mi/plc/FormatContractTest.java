package io.github.muxue1230.mi.plc;

import io.github.muxue1230.mi.plc.image.Formats;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;

import static io.github.muxue1230.mi.plc.Target.Isa.*;
import static org.junit.jupiter.api.Assertions.*;

public class FormatContractTest {
    public static byte[] fixture(String name) throws IOException {
        try (var stream = FormatContractTest.class.getResourceAsStream("/image/" + name + "-ii-halt.hex")) {
            assertNotNull(stream, name);
            return HexFormat.of().parseHex(new String(stream.readAllBytes(), StandardCharsets.US_ASCII).replaceAll("\\s", ""));
        }
    }

    @Test
    void standaloneAndFatHeadersShareTheSameTextFlags() throws IOException {
        for (String name : List.of("risc", "cisc", "fat")) {
            var bytes = ByteBuffer.wrap(fixture(name)).order(ByteOrder.LITTLE_ENDIAN);
            int arch = name.equals("fat") ? 3 : name.equals("cisc") ? 2 : 1;
            assertEquals(Formats.IMAGE_MAGIC, bytes.getInt());
            assertEquals(arch, bytes.get());
            assertEquals(arch == 3 ? 0 : 16, bytes.get());
            assertEquals(Formats.IMAGE_LAYOUT, bytes.getShort());
            assertEquals(Formats.minRamUnits(16), bytes.getShort());
            assertEquals(arch == 3 ? 0 : 0x1000, bytes.getInt());
            assertEquals(switch (arch) {
                case 1 -> 0x66f5;
                case 2 -> 0x3d45;
                default -> 0x6658;
            }, Short.toUnsignedInt(bytes.getShort()));
            int count = bytes.getShort();
            assertEquals(arch == 3 ? 2 : 1, count);
            assertEquals(0, bytes.getShort());
            for (int i = 0; i < count; i++) {
                int type = arch == 3 ? i + 1 : arch;
                assertEquals(type, bytes.get());
                var target = Target.fromTextFlags(Target.Isa.fromId(type), bytes.get());
                assertEquals(16, target.bits());
                assertFalse(target.fpu());
                assertEquals(0, bytes.getShort());
                int offset = bytes.getInt();
                assertEquals(Formats.metadataSize(count) + i * 4, offset);
                assertEquals(0x1000, bytes.getInt());
                assertEquals(type == 1 ? 4 : 1, bytes.getInt());
                if (type == 1) assertEquals(0xe9c0_0000, bytes.getInt(offset));
                else assertEquals(0xf4, Byte.toUnsignedInt(bytes.get(offset)));
            }
            assertEquals(bytes.capacity(), bytes.getInt());
        }
    }

    @Test
    void rejectsUnusedBitsAndIncompatibleExecutionModes() {
        for (int flags = 0; flags < 256; flags++) {
            int value = flags;
            if (List.of(2, 4, 6, 10, 12, 14).contains(flags)) {
                assertEquals(flags, Target.fromTextFlags(CISC, flags).textFlags());
            } else assertThrows(IllegalArgumentException.class, () -> Target.fromTextFlags(CISC, value));
        }
        assertFalse(new Target(RISC, 8, false).runsOn(new Target(RISC, 16, false)));
        assertTrue(new Target(CISC, 8, false).runsOn(new Target(CISC, 16, false)));
        assertFalse(new Target(CISC, 16, true).runsOn(new Target(CISC, 16, false)));
        assertFalse(new Target(RISC, 16, false).runsOn(new Target(CISC, 16, false)));
        assertEquals(0xffff, new Target(CISC, 16, false).addressLimit());
        assertEquals(0xffffff, new Target(RISC, 8, false).addressLimit());
        assertEquals(2, Formats.minRamUnits(17));
        assertThrows(IllegalArgumentException.class, () -> Formats.minRamUnits(1 << 20));
        assertThrows(IllegalArgumentException.class, () -> Formats.metadataSize(0));
        assertThrows(IllegalArgumentException.class, () -> Formats.metadataSize(65));
    }
}
