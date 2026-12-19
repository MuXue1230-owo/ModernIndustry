package io.github.muxue1230.mi.plc.image;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.ir.Scalar;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static io.github.muxue1230.mi.plc.FormatContractTest.fixture;
import static io.github.muxue1230.mi.plc.Target.Isa.*;
import static io.github.muxue1230.mi.plc.image.Firmware.*;
import static io.github.muxue1230.mi.plc.image.ImageException.Code.*;
import static io.github.muxue1230.mi.plc.image.Section.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class MirmTest {
    private static final Target R2 = new Target(RISC, 16, false);
    private static final Target C2 = new Target(CISC, 16, false);
    private static final Target C3 = new Target(CISC, 32, true);
    private static final Section R = Section.text(R2, 0x1000, new byte[]{0, 0, -64, -23});
    private static final Section C = Section.text(C2, 0x1000, new byte[]{-12});
    private static final Hardware INSTALLED = new Hardware(C3, 16384, List.of(32768), List.of(1024));

    @Test
    void reproducesThreeIndependentMediaAndChecksStandardCrc() throws IOException {
        assertEquals(0x29b1, Mirm.crc16("123456789".getBytes(StandardCharsets.US_ASCII)));
        for (String name : List.of("risc", "cisc", "fat")) {
            List<Section> sections = switch (name) {
                case "risc" -> List.of(R);
                case "cisc" -> List.of(C);
                default -> List.of(R, C);
            };
            byte[] bytes = fixture(name);
            var firmware = Firmware.of(0, 16, sections);
            assertArrayEquals(bytes, Mirm.write(firmware));
            assertEquals(firmware, Mirm.read(bytes));
            byte[] media = Mirm.burn(firmware, 16384);
            assertArrayEquals(bytes, Arrays.copyOf(media, bytes.length));
            for (int j = bytes.length; j < media.length; j++) assertEquals(-1, media[j]);
            assertEquals(firmware, Mirm.read(media));
            for (Section expected : sections) {
                var boot = Loader.load(Hardware.minimum(expected.target()), media);
                assertEquals(bytes.length, boot.imageBytes());
                assertEquals(0x1000, boot.entry());
                assertEquals(0x8000, boot.stackBottom());
                if (expected == C) {
                    assertEquals(0xf4, boot.bus().fetchByte(boot.entry(), 0));
                    assertThrows(MemoryBus.Fault.class, () -> boot.bus().read(0x1001, 1));
                } else assertEquals(0xe9c00000, boot.bus().fetchWord(boot.entry()));
            }
        }
    }

    private static ByteBuffer little(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    @Test
    void conversionRequiresAnExplicitOldLayoutAndPreservesTheOriginal() throws IOException {
        var current = fixture("risc");
        for (var layout : OfflineImageConverter.Layout.values()) {
            boolean insert = layout == OfflineImageConverter.Layout.WITHOUT_LENGTH;
            byte[] legacy = Arrays.copyOf(current, insert ? 40 : 44);
            if (insert) {
                System.arraycopy(current, 40, legacy, 36, 4);
                little(legacy).putInt(24, 36);
            }
            byte[] original = change(legacy, 6, 2, 0);
            byte[] media = Arrays.copyOf(original, 16384);
            Arrays.fill(media, original.length, media.length, (byte) -1);
            reject(UNMARKED_IMAGE, original);
            assertArrayEquals(current, OfflineImageConverter.convert(media, layout, original.length));
            assertArrayEquals(original, Arrays.copyOf(media, original.length));
            byte[] obsolete = change(original, 6, 2, 16);
            assertThrows(ImageException.class, () -> OfflineImageConverter.convert(obsolete, layout, obsolete.length));
            media[original.length - 1] ^= 1;
            assertEquals(POST_07_CRC_FAIL, assertThrows(ImageException.class,
                    () -> OfflineImageConverter.convert(media, layout, original.length)).code);
        }
        assertThrows(ImageException.class, () -> OfflineImageConverter.convert(
                current, OfflineImageConverter.Layout.WITH_LENGTH, current.length));
    }

    private static byte[] change(byte[] original, int offset, int width, int value) {
        var out = little(original.clone());
        for (int i = 0; i < width; i++) out.put(offset + i, (byte) (value >>> (8 * i)));
        out.putShort(14, (short) 0);
        out.putShort(14, (short) Mirm.crc16(out.array()));
        return out.array();
    }

    private static void reject(ImageException.Code code, byte[] bytes) {
        byte[] before = bytes.clone();
        assertEquals(code, assertThrows(ImageException.class, () -> Mirm.read(bytes)).code);
        assertArrayEquals(before, bytes);
    }

    @Test
    void rejectsBrokenTablesEvenWithFreshChecksums() throws IOException {
        byte[] one = fixture("risc"), fat = fixture("fat");
        reject(UNMARKED_IMAGE, change(one, 6, 2, 0));
        for (int bit : List.of(4, 7, 8, 9, 10, 11, 12, 13, 14, 15)) {
            reject(INVALID_FORMAT, change(one, 6, 2, 64 | (1 << bit)));
        }
        for (int[] patch : new int[][]{
                {0, 1, 0}, {4, 1, 0}, {4, 1, 2}, {5, 1, 32}, {6, 1, 65}, {10, 4, 0x1004},
                {10, 4, 0x1001000}, {16, 2, 0}, {16, 2, 65}, {16, 2, 2}, {18, 2, 1},
                {20, 1, 0}, {20, 1, 11}, {21, 1, 5}, {21, 1, 0}, {21, 1, 20}, {22, 2, 1},
                {24, 4, 36}, {24, 4, 41}, {24, 4, 0x7ffffffc}, {24, 4, -4}, {28, 4, 0x1001000},
                {32, 4, 0}, {32, 4, 5}, {32, 4, -1}, {36, 4, 39}, {36, 4, 45}, {36, 4, -1}}) {
            reject(INVALID_FORMAT, change(one, patch[0], patch[1], patch[2]));
        }
        for (int[] patch : new int[][]{
                {5, 1, 16}, {6, 1, 65}, {10, 4, 4096}, {36, 1, 1}, {40, 4, 56}, {40, 4, 57}}) {
            reject(INVALID_FORMAT, change(fat, patch[0], patch[1], patch[2]));
        }
        for (int length = 0; length < fat.length; length++) {
            reject(INVALID_FORMAT, Arrays.copyOf(fat, length));
        }
        one[40] ^= 1;
        reject(POST_07_CRC_FAIL, one);
        reject(INVALID_FORMAT, Arrays.copyOf(fat, 64));
    }

    @Test
    void validatesBssMetadataAndInternalPadding() {
        var map = metadata().sections().getFirst();
        var fw = Firmware.of(0, 17, List.of(C, map, Section.bss(0x8000, 4000)));
        var bytes = Mirm.write(fw);
        assertEquals(2, fw.minRam16());
        assertEquals(76 + map.size(), bytes.length);
        assertEquals(0, little(bytes).getInt(56));
        assertEquals(4000, little(bytes).getInt(64));
        assertEquals(fw, Mirm.read(bytes));
        reject(INVALID_FORMAT, change(bytes, 56, 4, 76));
        reject(INVALID_FORMAT, change(bytes, 44, 4, 1));
        reject(INVALID_FORMAT, change(bytes, 37, 1, 2));
        reject(INVALID_FORMAT, change(bytes, 73, 1, 1));
        reject(INVALID_RANGE, change(bytes, 60, 4, 0xbfff));
        reject(INVALID_RANGE, change(bytes, 60, 4, 0x10000));
        reject(INVALID_RANGE, change(bytes, 60, 4, 0xe000));
        assertThrows(ImageException.class, () -> Mirm.burn(fw, 77));
        assertThrows(ImageException.class, () -> Loader.load(INSTALLED, bytes));
    }

    @Test
    void acceptsExactlySixtyFourDisjointSectionsAndRejectsTheNextOne() {
        var sections = new ArrayList<>(List.of(C));
        for (int i = 0; i < 63; i++) sections.add(Section.bss(0x8000 + i, 1));
        var firmware = Firmware.of(0, 63, sections);
        var bytes = Mirm.write(firmware);
        assertEquals(1049, bytes.length);
        assertEquals(firmware, Mirm.read(bytes));
        reject(INVALID_RANGE, change(bytes, 20 + 63 * 16 + 8, 4, 0x8000));
        sections.add(Section.bss(0x8040, 1));
        assertThrows(ImageException.class, () -> Firmware.of(0, 64, sections));
    }

    @Test
    void validatesBothFatLayoutsAndKeepsSharedDataReadOnly() {
        byte[] values = {7, 6, 5};
        var shared = Section.data(RODATA, 0x1004, values);
        var sections = new ArrayList<>(List.of(R, C, shared));
        var firmware = Firmware.of(0, 16, sections);
        sections.clear();
        values[0] = 99;
        shared.bytes()[1] = 99;
        var bytes = Mirm.write(firmware);
        assertEquals(firmware, Mirm.read(bytes));
        for (Target cpu : List.of(R2, C3)) {
            MemoryBus bus = Loader.load(Hardware.minimum(cpu), bytes).bus();
            assertEquals(0x0607, bus.read(0x1004, 2));
            assertThrows(MemoryBus.Fault.class, () -> bus.fetchByte(0x1004, 0));
            assertThrows(MemoryBus.Fault.class, () -> bus.write(0x1004, 1, 1));
        }
        reject(INVALID_RANGE, change(bytes, 60, 4, 0x1001)); // 仅与 RISC 重叠
        reject(INVALID_RANGE, change(bytes, 60, 4, 0xb0000)); // CISC II 不可达
        reject(INVALID_RANGE, change(bytes, 28, 4, 0x1011)); // RISC 未对齐
        reject(INVALID_RANGE, change(bytes, 28, 4, 0x8000));
        reject(INVALID_RANGE, change(bytes, 44, 4, 0xc000));
        reject(INVALID_RANGE, change(bytes, 60, 4, 0x7fff));
        var c3 = Section.text(C3, 0xb0000, new byte[]{-12});
        var capable = Firmware.of(0, 16, List.of(R, c3, Section.bss(0x10000, 256)));
        assertFalse(capable.has(NEED_FPU));
        assertEquals(0xb0000, Loader.load(INSTALLED, Mirm.write(capable)).entry());
        assertEquals(POST_05_BIT_UNSUPPORTED, assertThrows(ImageException.class,
                () -> Loader.load(Hardware.minimum(new Target(CISC, 32, false)), Mirm.write(capable))).code);
    }

    private static Metadata metadata() {
        return new Metadata(List.of(new Metadata.Io("泵.heat", 511, true, Scalar.Type.INT, -1, 100, -1)),
                List.of(new Metadata.Mailbox("order", 7)),
                List.of(new Metadata.Field("程序.值", "BOOL[2]", 1, 2, 1, false)),
                List.of(new Metadata.Probe(CISC, 5, 0x1000, "程序.st", 1, 1, 5)));
    }

    @Test
    void coldBootInitializesAllTenSectionKindsAndOnlyDeclaredStateSurvives() {
        var sections = new ArrayList<>(List.of(R, C, Section.data(RODATA, 0x1010, new byte[]{1}),
                Section.data(DATA_INIT, 0x8000, new byte[]{1, 2}), Section.bss(0x8010, 3),
                new Section(RETAIN_INIT, 1, 0xc001, 2, new byte[]{3, 4})));
        sections.addAll(metadata().sections());
        var fw = Firmware.of(PERSIST_ALL, 16, sections);
        assertEquals(8, fw.retainBytes());
        assertEquals(64 | PERSIST_ALL | PROBES | MAILBOX | NEED_NVRAM, fw.flags());
        byte[] file = Mirm.write(fw);
        var boot = Loader.load(INSTALLED, file, null, f -> f.equals(fw), f -> true);
        assertEquals(C2, boot.target());
        assertEquals(metadata(), boot.metadata());
        assertEquals(-1, boot.bus().read(0xeffc, 4));
        assertEquals(0x8014, boot.stackBottom());
        assertEquals(0xc000, boot.stackTop());
        assertEquals(0x201, boot.bus().read(0x8000, 2));
        assertEquals(0, boot.bus().read(0x8010, 4));
        assertEquals(0x403, boot.bus().read(0xc001, 2));
        assertEquals(0x201, boot.bus().read(0xc003, 2));
        byte[] retained = {99, 10, 11, 12, 13, 14, 15, 16};
        var reload = Loader.load(INSTALLED, file, retained, f -> true, f -> true).bus();
        Arrays.fill(retained, (byte) 0);
        assertEquals(0, reload.read(0xc000, 1));
        assertEquals(0xb0a, reload.read(0xc001, 2));
        assertEquals(0xd0c, reload.read(0x8000, 2));
        assertEquals(0x100f0e, reload.read(0x8010, 4));
        assertEquals(0, reload.read(0xbffc, 4));
        assertEquals(0, reload.read(0xe800, 4));
        var overflow = Firmware.of(PERSIST_ALL, 0, List.of(C, Section.bss(0x8000, 1025)));
        assertEquals(POST_08_RETAIN_INSUFFICIENT, assertThrows(ImageException.class,
                () -> Loader.load(INSTALLED, Mirm.write(overflow))).code);
    }

    @Test
    void postOrdersChecksAndFailureDoesNotTouchTheRunningMachineOrMedia() throws IOException {
        byte[] valid = fixture("risc"), bad = valid.clone();
        bad[40] ^= 1;
        var old = Loader.load(Hardware.minimum(R2), valid).bus();
        old.write(0x8000, 4, -1);
        old.write(0xe800, 4, 42);
        var absent = new Hardware(null, 0, List.of(), List.of());
        assertEquals(POST_01_NO_CPU, assertThrows(ImageException.class, () -> Loader.load(absent, bad)).code);
        assertEquals(POST_02_NO_RAM, assertThrows(ImageException.class,
                () -> Loader.load(new Hardware(C2, 0, List.of(), List.of()), bad)).code);
        assertEquals(POST_03_NO_ROM, assertThrows(ImageException.class,
                () -> Loader.load(new Hardware(C2, 0, List.of(16384), List.of()), bad)).code);
        assertEquals(POST_07_CRC_FAIL, assertThrows(ImageException.class, () -> Loader.load(INSTALLED, bad)).code);
        assertEquals(POST_04_ARCH_MISMATCH, assertThrows(ImageException.class,
                () -> Loader.load(INSTALLED, valid)).code);
        var moreRam = Mirm.write(Firmware.of(0, 32769, List.of(C)));
        assertEquals(POST_06_RAM_INSUFFICIENT, assertThrows(ImageException.class,
                () -> Loader.load(INSTALLED, moreRam)).code);
        assertEquals(ROM_INSUFFICIENT, assertThrows(ImageException.class,
                () -> Loader.load(INSTALLED, Mirm.burn(Firmware.of(0, 1, List.of(C)), 32768))).code);
        var calls = new ArrayList<String>();
        assertEquals(BINDING_MISMATCH, assertThrows(ImageException.class, () ->
                Loader.load(Hardware.minimum(R2), valid, null, f -> !calls.add("io"), f -> calls.add("lib"))).code);
        assertEquals(List.of("io"), calls);
        assertEquals(MISSING_LIBRARY, assertThrows(ImageException.class, () ->
                Loader.load(Hardware.minimum(R2), valid, null, f -> calls.add("io"), f -> !calls.add("lib"))).code);
        assertEquals(List.of("io", "io", "lib"), calls);
        assertEquals(-1, old.read(0x8000, 4));
        assertEquals(42, old.read(0xe800, 4));
        assertArrayEquals(fixture("risc"), valid);
    }

    @Test
    void checksPhysicalChipsAndUsesTheHighestTierForDepth() {
        var full = new Hardware(R2, 262144, List.of(262144, 262144, 131072, 16384), List.of(4096, 2048, 1024, 1024));
        assertEquals(640 * 1024, full.layout().extendedRam());
        assertEquals(8192, full.layout().nvramBytes());
        assertEquals(16, full.taskLimit());
        assertEquals(128, full.callLimit());
        for (var bad : List.of(new Hardware(R2, 16384, List.of(262144, 262144, 262144), List.of()),
                new Hardware(R2, 16384, List.of(16384), List.of(8192, 1024)),
                new Hardware(R2, 16384, List.of(16384), List.of(1024, 1024, 1024, 1024, 1024)),
                new Hardware(R2, 16384, List.of(16384, 16384, 16384, 16384, 16384), List.of()),
                new Hardware(R2, 16384, List.of(24576), List.of()), new Hardware(R2, 65535, List.of(32768), List.of()))) {
            assertEquals(INVALID_HARDWARE, assertThrows(ImageException.class, bad::layout).code);
        }
        var extended = Mirm.write(Firmware.of(0, 1, List.of(R, Section.bss(0xaffff, 1))));
        assertEquals(0, Loader.load(full, extended).bus().read(0xaffff, 1));
        assertEquals(POST_06_RAM_INSUFFICIENT, assertThrows(ImageException.class,
                () -> Loader.load(Hardware.minimum(R2), extended)).code);
    }

    @Test
    void arbitraryHeaderMutationsAndEverySingleBitErrorFailWithoutLowLevelExceptions() throws IOException {
        var random = new Random(20261219);
        for (String name : List.of("risc", "cisc", "fat")) {
            var original = fixture(name);
            for (int bit = 0; bit < original.length * 8; bit++) {
                var changed = original.clone();
                changed[bit / 8] ^= (byte) (1 << (bit % 8));
                assertThrows(ImageException.class, () -> Mirm.read(changed));
            }
            for (int i = 0; i < 1000; i++) {
                int pos = random.nextInt(original.length - 3);
                byte[] changed = change(original, pos, 4, random.nextInt());
                try {
                    var result = Mirm.read(changed);
                    assertEquals(result, Mirm.read(Mirm.write(result)));
                } catch (ImageException expected) {
                    assertNotNull(expected.code);
                }
            }
        }
    }
}
