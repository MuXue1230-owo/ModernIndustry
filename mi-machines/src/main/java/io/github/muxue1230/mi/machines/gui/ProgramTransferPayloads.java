package io.github.muxue1230.mi.machines.gui;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.control.ProgramCardItem;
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

    /** S2C kind 常量。 */
    public static final byte S2C_SOURCE = 0;
    public static final byte S2C_LIBRARY_BODY = 1;
    public static final byte S2C_LIBRARY_META = 2;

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
        String clipped = text.length() > ProgramCardItem.MAX_LENGTH ? text.substring(0, ProgramCardItem.MAX_LENGTH) : text;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < clipped.length(); i += CHUNK_CHARS) {
            out.add(clipped.substring(i, Math.min(clipped.length(), i + CHUNK_CHARS)));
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
        private record Pending(String[] parts, int received) {}
        private final Map<Integer, Pending> sessions = new HashMap<>();

        public @Nullable String accept(int transferId, int index, int total, String chunk) {
            if (total <= 0 || total > MAX_CHUNKS || index < 0 || index >= total) return null;
            if (total == 1) {
                return chunk.length() > ProgramCardItem.MAX_LENGTH ? chunk.substring(0, ProgramCardItem.MAX_LENGTH) : chunk;
            }
            if (sessions.size() > 32) sessions.clear();
            Pending cur = sessions.get(transferId);
            String[] arr = cur != null && cur.parts.length == total ? cur.parts : new String[total];
            int rec = cur != null && cur.parts.length == total ? cur.received : 0;
            if (arr[index] == null) rec++;
            arr[index] = chunk;
            if (rec < total) {
                sessions.put(transferId, new Pending(arr, rec));
                return null;
            }
            sessions.remove(transferId);
            StringBuilder sb = new StringBuilder();
            for (String p : arr) {
                if (p != null) sb.append(p);
                if (sb.length() > ProgramCardItem.MAX_LENGTH) {
                    return sb.substring(0, ProgramCardItem.MAX_LENGTH);
                }
            }
            return sb.toString();
        }
    }
}
