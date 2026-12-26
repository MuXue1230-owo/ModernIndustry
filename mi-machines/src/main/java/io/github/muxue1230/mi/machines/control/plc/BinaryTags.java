package io.github.muxue1230.mi.machines.control.plc;

import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.Arrays;

/** Fixed-size chunks. Bound the allocation using the consumer's limit, never an untrusted length. */
final class BinaryTags {
    static final int CHUNK = 16 * 1024;

    private BinaryTags() {}

    static void put(CompoundTag tag, String key, byte[] data, int limit) {
        put(tag, key, data, limit, false);
    }

    /** Only for a freshly serialized boundary whose array has no other owner. */
    static void putOwned(CompoundTag tag, String key, byte[] data, int limit) {
        put(tag, key, data, limit, true);
    }

    private static void put(CompoundTag tag, String key, byte[] data, int limit, boolean owned) {
        if (data.length > limit) throw new IllegalArgumentException("Oversized " + key);
        if (data.length == 0) {
            tag.remove(key);
            return;
        }
        ListTag chunks = new ListTag();
        if (owned && data.length <= CHUNK) chunks.add(new ByteArrayTag(data));
        else for (int offset = 0; offset < data.length; offset += CHUNK) {
            chunks.add(new ByteArrayTag(Arrays.copyOfRange(data, offset, Math.min(offset + CHUNK, data.length))));
        }
        tag.put(key, chunks);
    }

    static int size(CompoundTag tag, String key, int limit) {
        if (!tag.contains(key)) return 0;
        ListTag chunks = tag.getList(key, Tag.TAG_BYTE_ARRAY);
        if (chunks.isEmpty() || chunks.size() > Math.ceilDiv(limit, CHUNK)) throw invalid(key);
        int last = chunks.size() - 1;
        int end = ((ByteArrayTag) chunks.get(last)).getAsByteArray().length;
        int count = last * CHUNK + end;
        if (end <= 0 || end > CHUNK || count > limit) throw invalid(key);
        for (int i = 0; i < last; i++) if (((ByteArrayTag) chunks.get(i)).getAsByteArray().length != CHUNK) throw invalid(key);
        return count;
    }

    static byte[] get(CompoundTag tag, String key, int limit) {
        int size = size(tag, key, limit);
        byte[] data = new byte[size];
        ListTag chunks = tag.getList(key, Tag.TAG_BYTE_ARRAY);
        for (int i = 0; i < chunks.size(); i++) {
            byte[] chunk = ((ByteArrayTag) chunks.get(i)).getAsByteArray();
            System.arraycopy(chunk, 0, data, i * CHUNK, chunk.length);
        }
        return data;
    }

    private static IllegalArgumentException invalid(String key) {
        return new IllegalArgumentException("Invalid binary chunks: " + key);
    }
}
