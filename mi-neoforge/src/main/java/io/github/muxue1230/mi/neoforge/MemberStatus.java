package io.github.muxue1230.mi.neoforge;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.gui.FacilitySync;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.world.StructureInstance;
import io.github.muxue1230.mi.multiblock.world.StructureWorld;
import io.github.muxue1230.mi.multiblock.world.StructureWorlds;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 准星对着多方块里任意一格时查它属于哪个结构：客户端（Jade）按格子问服务端，服务端回控制器位置、结构名
 * 和与控制器 Jade 提示同一份的设施状态。只有已成型的结构有回答；问得很频繁的格子会节流。
 */
public final class MemberStatus {
    private MemberStatus() {}

    /** 客户端 → 服务端：这一格属于哪个结构。 */
    public record Request(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(MiConstants.id("member_status_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Request::pos, Request::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 服务端 → 客户端：{@code nameKey} 为空表示这一格不属于任何已成型的结构。 */
    public record Reply(BlockPos pos, BlockPos controller, String nameKey, CompoundTag facility) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(MiConstants.id("member_status"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Reply::pos, BlockPos.STREAM_CODEC, Reply::controller,
                ByteBufCodecs.STRING_UTF8, Reply::nameKey, ByteBufCodecs.COMPOUND_TAG, Reply::facility, Reply::new);

        public boolean member() {
            return !nameKey.isEmpty();
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    static void register() {
        MiPlatform.get().registerServerbound(Request.TYPE, Request.CODEC, MemberStatus::handle);
        MiPlatform.get().registerClientbound(Reply.TYPE, Reply.CODEC);
    }

    /** 服务端：查索引，不在已成型结构里就回空。 */
    public static Reply lookup(ServerLevel level, BlockPos pos) {
        StructureWorld world = StructureWorlds.getIfPresent(level);
        StructureInstance inst = world == null ? null : world.structureAt(pos);
        ControllerBlockEntity be = inst == null ? null : inst.controller();
        if (be == null || be.isRemoved() || be.definitionId() == null) return new Reply(pos, pos, "", new CompoundTag());
        return new Reply(pos, be.getBlockPos(), ControllerBlockEntity.structureNameKey(be.definitionId()), FacilitySync.build(be));
    }

    private static void handle(Request r, ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        BlockPos pos = r.pos();
        if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 64 * 64 || !level.isLoaded(pos)) return;
        MiPlatform.get().sendToPlayer(player, lookup(level, pos));
    }

    // ---------------- 客户端缓存 ----------------

    private record Cached(Reply reply, long time) {}

    private static final long REFRESH_MS = 500;
    private static final long EXPIRE_MS = 3000;
    private static final Map<BlockPos, Cached> CACHE = new ConcurrentHashMap<>();
    private static final Map<BlockPos, Long> REQUESTED = new ConcurrentHashMap<>();

    public static void accept(Reply r) {
        CACHE.put(r.pos(), new Cached(r, System.currentTimeMillis()));
    }

    /** 客户端：这一格最近的回答；过了半秒再问一次，3 秒没更新就当不知道。 */
    public static @Nullable Reply get(BlockPos pos) {
        long now = System.currentTimeMillis();
        Cached c = CACHE.get(pos);
        if (c == null || now - c.time() > REFRESH_MS) {
            Long last = REQUESTED.get(pos);
            if (last == null || now - last > REFRESH_MS) {
                BlockPos key = pos.immutable();
                REQUESTED.put(key, now);
                MiPlatform.get().sendToServer(new Request(key));
            }
        }
        if (CACHE.size() > 256) CACHE.values().removeIf(x -> now - x.time() > EXPIRE_MS);
        if (REQUESTED.size() > 256) REQUESTED.values().removeIf(t -> now - t > EXPIRE_MS);
        return c == null || now - c.time() > EXPIRE_MS ? null : c.reply();
    }
}
