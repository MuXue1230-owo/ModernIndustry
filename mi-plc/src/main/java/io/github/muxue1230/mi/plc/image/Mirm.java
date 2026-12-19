package io.github.muxue1230.mi.plc.image;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;

import static io.github.muxue1230.mi.plc.bus.Region.*;
import static io.github.muxue1230.mi.plc.image.Formats.*;
import static io.github.muxue1230.mi.plc.image.ImageException.Code.*;
import static io.github.muxue1230.mi.plc.image.Section.Type.*;

/** MIRM v1.4 修订布局。读取介质时先检查表和每个文件区间，再校验 CRC，最后解释物理布局。 */
public final class Mirm {
    private static final int TABLE = 0x14;
    private static final int CRC = 0x0e;
    public static final int MAX_BYTES = USER_ROM.size() + EXT_ROM.size();

    private Mirm() {}

    public static int crc16(byte[] input) { return crc16(input, input.length, false); }

    private static int crc16(byte[] input, int length, boolean image) {
        int crc = 0xffff;
        for (int i = 0; i < length; i++) {
            if (!image || (i != CRC && i != CRC + 1)) crc ^= (input[i] & 255) << 8;
            for (int j = 0; j < 8; j++) {
                crc = ((crc << 1) ^ ((crc & 0x8000) == 0 ? 0 : 0x1021)) & 0xffff;
            }
        }
        return crc;
    }

    /** 紧排文件，最终载荷不额外补齐。烧录时片尾的 FF 不参与校验。 */
    public static byte[] write(Firmware firmware) {
        validateLayout(firmware);
        var sections = firmware.sections();
        int[] offsets = new int[sections.size()];
        int length = metadataSize(sections.size());
        for (int i = 0; i < sections.size(); i++) {
            Section section = sections.get(i);
            if (section.type() == BSS) continue;
            offsets[i] = (length + 3) & ~3;
            length = offsets[i] + section.payloadSize();
            if (length > MAX_BYTES) throw new ImageException(ROM_INSUFFICIENT, "Image exceeds ROM windows");
        }
        var out = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(IMAGE_MAGIC).put((byte) firmware.arch()).put((byte) firmware.bits())
                .putShort((short) firmware.flags()).putShort((short) firmware.minRam16())
                .putInt(firmware.entry()).putShort((short) 0)
                .putShort((short) sections.size()).putShort((short) firmware.retainBytes());
        for (int i = 0; i < sections.size(); i++) {
            Section s = sections.get(i);
            out.put((byte) s.type().id).put((byte) s.flags()).putShort((short) 0)
                    .putInt(offsets[i]).putInt(s.address()).putInt(s.size());
            if (s.type() != BSS) out.put(offsets[i], s.bytes());
        }
        out.putInt(length);
        out.putShort(CRC, (short) crc16(out.array(), length, true));
        return out.array();
    }

    public static byte[] burn(Firmware firmware, int chipBytes) {
        byte[] image = write(firmware);
        if (chipBytes < image.length || chipBytes > MAX_BYTES) {
            throw new ImageException(ROM_INSUFFICIENT, "Media length " + chipBytes);
        }
        byte[] result = Arrays.copyOf(image, chipBytes);
        Arrays.fill(result, image.length, result.length, (byte) 0xff);
        return result;
    }

    public static Firmware read(byte[] media) {
        Firmware firmware = parse(media).firmware;
        validateLayout(firmware);
        return firmware;
    }

    record Parsed(Firmware firmware, int length) {}

    private static void require(boolean valid, int offset, String detail) {
        if (!valid) throw new ImageException(INVALID_FORMAT, offset, detail);
    }

    /** POST 在格式和 CRC 通过后先选架构和容量，再调用 validateLayout。 */
    static Parsed parse(byte[] media) {
        require(media.length >= TABLE && media.length <= MAX_BYTES, 0, "Media length");
        byte[] copy = media.clone();
        var in = ByteBuffer.wrap(copy).order(ByteOrder.LITTLE_ENDIAN);
        require(in.getInt() == IMAGE_MAGIC, 0, "Magic");
        int arch = in.get() & 255, bits = in.get() & 255, flags = in.getShort() & 0xffff;
        if ((flags & IMAGE_LAYOUT) == 0) throw new ImageException(UNMARKED_IMAGE, 6, "Offline conversion required");
        require((flags & ~Firmware.VALID_FLAGS) == 0, 6, "Reserved header flags");
        require(arch >= 1 && arch <= 3, 4, "Architecture");
        int minRam = in.getShort() & 0xffff, entry = in.getInt(), expectedCrc = in.getShort() & 0xffff;
        require((entry & 0xff000000) == 0, 10, "Entry address");
        int count = in.getShort() & 0xffff, retain = in.getShort() & 0xffff;
        require(count >= 1 && count <= MAX_SECTIONS, 16, "Section count");
        int headerSize = metadataSize(count);
        require(headerSize <= copy.length, TABLE, "Truncated section table");
        int length = in.getInt(headerSize - 4);
        require(length >= headerSize && length <= copy.length, headerSize - 4, "ImageBytes");
        var occupied = new BitSet(length);
        var sections = new ArrayList<Section>(count);
        for (int i = 0; i < count; i++) {
            int pos = in.position();
            int typeId = in.get() & 255, attrs = in.get() & 255;
            require(in.getShort() == 0, pos + 2, "Reserved field");
            int offset = in.getInt(), address = in.getInt(), size = in.getInt();
            require((address & 0xff000000) == 0, pos + 8, "Target address");
            require(size > 0 && size <= 0x1000000, pos + 12, "Memory size");
            require(typeId >= 1 && typeId <= 10, pos, "Section type");
            Section.Type type = Section.Type.fromId(typeId);
            if (type.metadata()) require(address == 0, pos + 8, "Metadata target");
            byte[] data;
            if (type == BSS) {
                require(offset == 0, pos + 4, "BSS file offset");
                data = new byte[0];
            } else {
                require(offset >= headerSize && (offset & 3) == 0 && offset <= length - size,
                        pos + 4, "File range");
                int next = occupied.nextSetBit(offset);
                require(next == -1 || next >= offset + size, pos + 4, "Overlapping file payloads");
                occupied.set(offset, offset + size);
                data = Arrays.copyOfRange(copy, offset, offset + size);
            }
            try {
                sections.add(new Section(type, attrs, address, size, data));
            } catch (IllegalArgumentException ex) {
                throw new ImageException(INVALID_FORMAT, pos + 1, ex.getMessage());
            }
        }
        for (int i = occupied.nextClearBit(headerSize); i < length; i = occupied.nextClearBit(i + 1)) {
            require(copy[i] == 0, i, "Nonzero internal padding");
        }
        for (int i = length; i < copy.length; i++) require(copy[i] == -1, i, "Non-FF tail");
        Firmware firmware = new Firmware(flags, minRam, retain, sections);
        require(firmware.arch() == arch, 4, "TEXT architecture");
        require(firmware.bits() == bits, 5, "TEXT width");
        require(firmware.entry() == entry, 10, "TEXT entry");
        if (crc16(copy, length, true) != expectedCrc) throw new ImageException(POST_07_CRC_FAIL, CRC, "CRC-16");
        return new Parsed(firmware, length);
    }

    static Metadata validateLayout(Firmware firmware) {
        for (Target.Isa isa : Target.Isa.values()) {
            Section active = firmware.text(isa);
            if (active == null) continue;
            Target target = active.target();
            var visible = new ArrayList<Section>();
            var sections = firmware.sections();
            for (int i = 0; i < sections.size(); i++) {
                Section s = sections.get(i);
                if (s.type().metadata() || (s.type().text() && s != active)) continue;
                int a = s.address(), n = s.size(), pos = TABLE + 16 * i + 8;
                boolean valid = switch (s.type()) {
                    case TEXT_RISC -> ((a | n) & 3) == 0 && MemoryLayout.inUserRom(a, n);
                    case TEXT_CISC, RODATA -> MemoryLayout.inUserRom(a, n);
                    case DATA_INIT, BSS -> LOW_RAM.contains(a, n) || EXT_RAM.contains(a, n);
                    case RETAIN_INIT -> NVRAM.contains(a, n);
                    default -> false;
                };
                if (!valid || !MemoryLayout.reachable(target, a, n)) {
                    throw new ImageException(INVALID_RANGE, pos, "Unreachable " + s.type() + " on " + target);
                }
                for (Section other : visible) {
                    if (a < other.end() && other.address() < s.end()) {
                        throw new ImageException(INVALID_RANGE, pos, s.type() + " overlaps " + other.type());
                    }
                }
                visible.add(s);
            }
        }
        return Metadata.read(firmware);
    }
}
