package io.github.muxue1230.mi.machines.env;

import io.github.muxue1230.mi.api.MiConstants;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * 服务端 → 客户端：玩家周围水体污染达到轻度以上的区块（主规格 8.9「水体变色」）。
 * 每次发的是玩家周围一圈的全部，客户端整体替换；{@code levels} 与 {@code chunks} 一一对应，取值 1–3。
 */
public record WaterTintPayload(ResourceLocation dimension, List<Long> chunks, byte[] levels) implements CustomPacketPayload {
    public static final Type<WaterTintPayload> TYPE = new Type<>(MiConstants.id("water_tint"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WaterTintPayload> CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, WaterTintPayload::dimension,
            ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()), WaterTintPayload::chunks,
            ByteBufCodecs.BYTE_ARRAY, WaterTintPayload::levels,
            WaterTintPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
