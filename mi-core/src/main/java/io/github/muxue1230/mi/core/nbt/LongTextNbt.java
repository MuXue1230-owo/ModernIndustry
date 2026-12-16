package io.github.muxue1230.mi.core.nbt;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.nio.charset.StandardCharsets;

/**
 * 安全读写超长 UTF-8 文本到 NBT（修补原版 {@code DataOutput.writeUTF} 的 65,535 字节硬上限）：
 * 短文本直接存单个 {@code StringTag}（完全兼容旧存档）；
 * UTF-8 字节数超过 {@link #CHUNK_UTF8_LIMIT} 时按字符边界切分为 {@code ListTag<StringTag>} 存于 {@code key + "_chunks"}。
 */
public final class LongTextNbt {
    /** 单片上限（UTF-8 字节），远低于 NBT 单字符串 65,535 字节上限。 */
    public static final int CHUNK_UTF8_LIMIT = 16_000;

    private LongTextNbt() {}

    public static void write(CompoundTag tag, String key, String text) {
        String chunksKey = key + "_chunks";
        tag.remove(key);
        tag.remove(chunksKey);
        if (text == null || text.isEmpty()) return;
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= CHUNK_UTF8_LIMIT) {
            tag.putString(key, text);
            return;
        }
        ListTag list = new ListTag();
        int start = 0;
        int accBytes = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            int cpBytes = utf8Length(cp);
            if (accBytes + cpBytes > CHUNK_UTF8_LIMIT && i > start) {
                list.add(StringTag.valueOf(text.substring(start, i)));
                start = i;
                accBytes = 0;
            }
            accBytes += cpBytes;
            i += charCount;
        }
        if (start < text.length()) {
            list.add(StringTag.valueOf(text.substring(start)));
        }
        tag.put(chunksKey, list);
    }

    public static String read(CompoundTag tag, String key) {
        String chunksKey = key + "_chunks";
        if (tag.contains(chunksKey, Tag.TAG_LIST)) {
            ListTag list = tag.getList(chunksKey, Tag.TAG_STRING);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < list.size(); i++) {
                sb.append(list.getString(i));
            }
            return sb.toString();
        }
        return tag.getString(key);
    }

    public static boolean contains(CompoundTag tag, String key) {
        return tag.contains(key, Tag.TAG_STRING) || tag.contains(key + "_chunks", Tag.TAG_LIST);
    }

    private static int utf8Length(int cp) {
        if (cp <= 0x7F) return 1;
        if (cp <= 0x7FF) return 2;
        if (cp <= 0xFFFF) return 3;
        return 4;
    }
}
