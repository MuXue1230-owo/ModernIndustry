package io.github.muxue1230.mi.plc.image;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static io.github.muxue1230.mi.plc.image.Formats.*;
import static io.github.muxue1230.mi.plc.image.ImageException.Code.*;

/**
 * 仅供离线工具显式调用。转换容器布局，不猜测机器码版本或 LegacyPersist 语义。
 * 调用者须指明原始布局，以及排除芯片 FF 填充后的确切有效长度。
 */
public final class OfflineImageConverter {
    public enum Layout { WITH_LENGTH, WITHOUT_LENGTH }

    private OfflineImageConverter() {}

    public static byte[] convert(byte[] media, Layout layout, int validBytes) {
        if (layout == null || validBytes < 20 || validBytes > media.length || media.length > Mirm.MAX_BYTES) {
            throw new ImageException(INVALID_FORMAT, "Original media length");
        }
        byte[] old = Arrays.copyOf(media, validBytes);
        for (int i = validBytes; i < media.length; i++) {
            if (media[i] != -1) throw new ImageException(INVALID_FORMAT, i, "Original media tail");
        }
        var in = ByteBuffer.wrap(old).order(ByteOrder.LITTLE_ENDIAN);
        int count = in.getShort(16) & 65535;
        int flags = in.getShort(6) & 65535;
        if (in.getInt(0) != IMAGE_MAGIC || count < 1 || count > MAX_SECTIONS
                || (flags & ~(Firmware.VALID_FLAGS & ~IMAGE_LAYOUT)) != 0) {
            throw new ImageException(INVALID_FORMAT, "Incompatible original header");
        }
        int insert = layout == Layout.WITHOUT_LENGTH ? 4 : 0;
        int tableEnd = metadataSize(count) - 4;
        int dataStart = tableEnd + 4 - insert;
        if (validBytes < dataStart || validBytes + insert > Mirm.MAX_BYTES
                || (insert == 0 && in.getInt(tableEnd) != validBytes)) {
            throw new ImageException(INVALID_FORMAT, "Original table size");
        }
        for (int i = 0; i < count; i++) {
            int entry = 20 + 16 * i, file = in.getInt(entry + 4), size = in.getInt(entry + 12);
            if ((in.get(entry) & 255) == Section.Type.BSS.id) {
                if (file != 0) throw new ImageException(INVALID_FORMAT, entry + 4, "BSS offset");
            } else if (size < 1 || file < dataStart || file > validBytes - size) {
                throw new ImageException(INVALID_FORMAT, entry + 4, "Original file range");
            }
        }
        int crc = in.getShort(14) & 65535;
        in.putShort(14, (short) 0);
        if (Mirm.crc16(old) != crc) throw new ImageException(POST_07_CRC_FAIL, 14, "Original CRC");
        var out = ByteBuffer.allocate(validBytes + insert).order(ByteOrder.LITTLE_ENDIAN);
        out.put(old, 0, tableEnd).putInt(validBytes + insert).put(old, dataStart, validBytes - dataStart);
        out.putShort(6, (short) (flags | IMAGE_LAYOUT));
        for (int i = 0; i < count; i++) {
            int at = 24 + 16 * i;
            int offset = out.getInt(at);
            if (offset != 0) out.putInt(at, offset + insert);
        }
        out.putShort(14, (short) Mirm.crc16(out.array()));
        Mirm.read(out.array());
        return out.array();
    }
}
