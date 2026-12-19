package io.github.muxue1230.mi.machines.gui;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 32,000 字符程序包分段网络传输与程序库按需拉取（设计规格 §3.4.2 / §3.4.4）。
 * 每片最多 {@link #CHUNK_CHARS} 字符，避免单包触碰 UTF-8 网络上限，同时让 10-tick 同步包不再携带完整程序源码。
 */
public final class ProgramTransferPayloads {
    public static final int CHUNK_CHARS = 4096;
    public static final int MAX_CHUNKS = 16;

    /** C2S kind 常量。 */
    public static final byte C2S_SAVE_SOURCE = 0;
    public static final byte C2S_SAVE_BINDINGS = 1;
    public static final byte C2S_REQUEST_SOURCE = 2;
    public static final byte C2S_REQUEST_LIBRARY_BODY = 3;
    public static final byte C2S_WRITE_LIBRARY_TO_CARD = 4;
    public static final byte C2S_INSTALL = 5;
    public static final byte C2S_EXPORT = 6;
    public static final byte C2S_LIBRARY = 7;
    public static final byte C2S_HEADERS = 8;
    public static final byte C2S_HEADER_BODY = 9;
    public static final byte C2S_REQUEST_BIOS = 10;
    public static final byte C2S_INSTALL_BIOS = 11;
    public static final byte C2S_EXPORT_BIOS = 12;

    /** S2C kind 常量。 */
    public static final byte S2C_SOURCE = 0;
    public static final byte S2C_LIBRARY_BODY = 1;
    public static final byte S2C_LIBRARY_META = 2;
    public static final byte S2C_RESULT = 3;
    public static final byte S2C_HEADERS = 4;
    public static final byte S2C_HEADER_BODY = 5;
    public static final byte S2C_BIOS_SOURCE = 6;
    public static final byte S2C_BIOS_RESULT = 7;

    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);

    private ProgramTransferPayloads() {}

    public record ProgramChunkC2SPayload(int containerId, int transferId, int index, int total, byte kind, String chunk)
            implements CustomPacketPayload {
        public static final Type<ProgramChunkC2SPayload> TYPE = new Type<>(MiConstants.id("program_chunk_c2s"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ProgramChunkC2SPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ProgramChunkC2SPayload::containerId,
                ByteBufCodecs.VAR_INT, ProgramChunkC2SPayload::transferId,
                ByteBufCodecs.VAR_INT, ProgramChunkC2SPayload::index,
                ByteBufCodecs.VAR_INT, ProgramChunkC2SPayload::total,
                ByteBufCodecs.BYTE, ProgramChunkC2SPayload::kind,
                ByteBufCodecs.stringUtf8(CHUNK_CHARS + 64), ProgramChunkC2SPayload::chunk,
                ProgramChunkC2SPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ProgramChunkS2CPayload(int containerId, int transferId, int index, int total, byte kind, String chunk)
            implements CustomPacketPayload {
        public static final Type<ProgramChunkS2CPayload> TYPE = new Type<>(MiConstants.id("program_chunk_s2c"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ProgramChunkS2CPayload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ProgramChunkS2CPayload::containerId,
                ByteBufCodecs.VAR_INT, ProgramChunkS2CPayload::transferId,
                ByteBufCodecs.VAR_INT, ProgramChunkS2CPayload::index,
                ByteBufCodecs.VAR_INT, ProgramChunkS2CPayload::total,
                ByteBufCodecs.BYTE, ProgramChunkS2CPayload::kind,
                ByteBufCodecs.stringUtf8(CHUNK_CHARS + 64), ProgramChunkS2CPayload::chunk,
                ProgramChunkS2CPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static List<String> split(String text) {
        if (text == null || text.isEmpty()) return List.of("");
        if (text.length() > 64000) throw new IllegalArgumentException("TRANSFER_LENGTH");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < text.length();) {
            int end = Math.min(text.length(), i + CHUNK_CHARS);
            if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            out.add(text.substring(i, end));
            i = end;
        }
        return out;
    }

    public static void sendToServer(int containerId, byte kind, String text) {
        int id = NEXT_ID.getAndIncrement();
        List<String> parts = split(text);
        for (int i = 0; i < parts.size(); i++) {
            MiPlatform.get().sendToServer(new ProgramChunkC2SPayload(containerId, id, i, parts.size(), kind, parts.get(i)));
        }
    }

    public static void sendToPlayer(ServerPlayer player, int containerId, byte kind, String text) {
        int id = NEXT_ID.getAndIncrement();
        List<String> parts = split(text);
        for (int i = 0; i < parts.size(); i++) {
            MiPlatform.get().sendToPlayer(player, new ProgramChunkS2CPayload(containerId, id, i, parts.size(), kind, parts.get(i)));
        }
    }

    /** 简单安全的分片重组器（按 transferId 聚合，校验长度上限与最大片数）。 */
    public static final class Assembler {
        private record Key(int container, int id, byte kind) {}
        private record Pending(String[] parts, int received) {}
        private final Map<Key, Pending> sessions = new HashMap<>();

        public @Nullable String accept(int id, int index, int total, String chunk) {
            return accept(0, (byte) 0, id, index, total, chunk);
        }

        public @Nullable String accept(int container, byte kind, int id, int index, int total, String chunk) {
            Key key = new Key(container, id, kind);
            if (total <= 0 || total > MAX_CHUNKS || index < 0 || index >= total
                    || chunk.length() > CHUNK_CHARS || chunk.isEmpty() && total > 1) {
                sessions.remove(key);
                return null;
            }
            if (total == 1) {
                sessions.remove(key);
                return chunk;
            }
            Pending old = sessions.remove(key);
            if (old != null && old.parts.length != total) return null;
            if (sessions.size() >= 16) sessions.clear();
            String[] values = old == null ? new String[total] : old.parts;
            if (values[index] != null && !values[index].equals(chunk)) return null;
            int received = (old == null ? 0 : old.received) + (values[index] == null ? 1 : 0);
            values[index] = chunk;
            if (received == total) return String.join("", values);
            sessions.put(key, new Pending(values, received));
            return null;
        }
    }
}
