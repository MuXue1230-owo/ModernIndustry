package io.github.muxue1230.mi.machines.gui;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/** Binary program transfers have no filename, text encoding or shared source buffer. */
public final class FirmwareTransfer {
    public static final int LIMIT = 256 * 1024;
    public static final int CHUNK = 16 * 1024;
    private static final AtomicInteger NEXT = new AtomicInteger();

    private FirmwareTransfer() {}

    public record Upload(int container, int id, int index, int length, byte[] bytes) implements CustomPacketPayload {
        public static final Type<Upload> TYPE = new Type<>(MiConstants.id("plc_upload"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Upload> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Upload::container, ByteBufCodecs.VAR_INT, Upload::id,
                ByteBufCodecs.VAR_INT, Upload::index, ByteBufCodecs.VAR_INT, Upload::length,
                ByteBufCodecs.byteArray(CHUNK), Upload::bytes, Upload::new);
        @Override public Type<Upload> type() { return TYPE; }
    }

    public record Download(int container, int id, int index, int length, byte[] bytes) implements CustomPacketPayload {
        public static final Type<Download> TYPE = new Type<>(MiConstants.id("plc_download"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Download> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Download::container, ByteBufCodecs.VAR_INT, Download::id,
                ByteBufCodecs.VAR_INT, Download::index, ByteBufCodecs.VAR_INT, Download::length,
                ByteBufCodecs.byteArray(CHUNK), Download::bytes, Download::new);
        @Override public Type<Download> type() { return TYPE; }
    }

    /** The transfer id includes the destination bank. A continuation cannot switch banks. */
    public static boolean isBios(int id) { return id < 0; }

    public static void send(ServerPlayer recipient, int container, byte[] image) {
        send(recipient, container, image, false);
    }

    public static void send(ServerPlayer recipient, int container, byte[] image, boolean bios) {
        if (image.length < 1 || image.length > LIMIT) throw new IllegalArgumentException("IMAGE_LENGTH");
        int id = (NEXT.incrementAndGet() & Integer.MAX_VALUE) | (bios ? Integer.MIN_VALUE : 0);
        for (int offset = 0; offset < image.length; offset += CHUNK) {
            byte[] bytes = Arrays.copyOfRange(image, offset, Math.min(offset + CHUNK, image.length));
            int index = offset / CHUNK;
            if (recipient == null) MiPlatform.get().sendToServer(new Upload(container, id, index, image.length, bytes));
            else MiPlatform.get().sendToPlayer(recipient, new Download(container, id, index, image.length, bytes));
        }
    }

    /** One ordered stream per open menu. Never allocate a buffer for a continuation or oversized start. */
    public static final class Receiver {
        private ByteArrayOutputStream data;
        private int id, length;

        public byte[] accept(int id, int index, int length, byte[] bytes) {
            if (index == 0 && length > 0 && length <= LIMIT) {
                this.id = id;
                this.length = length;
                data = new ByteArrayOutputStream(Math.min(length, CHUNK));
            }
            if (data == null || id != this.id || length != this.length || index != data.size() / CHUNK
                    || bytes.length != Math.min(CHUNK, length - data.size())) {
                data = null;
                throw new IllegalArgumentException("Invalid firmware transfer");
            }
            data.writeBytes(bytes);
            if (data.size() != length) return null;
            byte[] result = data.toByteArray();
            data = null;
            return result;
        }
    }
}
