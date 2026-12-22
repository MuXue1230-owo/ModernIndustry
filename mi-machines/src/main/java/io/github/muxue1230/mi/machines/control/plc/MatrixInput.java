package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.plc.peripheral.SpiHid;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Local console of a powered controller. Only a player's explicit request can open a port.
 * An input batch neither invokes PLC commands nor receives access to other network stations. */
public final class MatrixInput {
    public static final int OPEN = 0, CLOSE = -1, MAX_EVENTS = 24, TIMEOUT = 40;
    public static final int GRANTED = 1, DENIED = 0, BUSY = 2, CLOSED = 3;

    private MatrixInput() {}

    public record Request(BlockPos pos, long session, int sequence, int x, int y, List<Integer> edges)
            implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(MiConstants.id("matrix_input"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Request::pos, ByteBufCodecs.VAR_LONG, Request::session,
                ByteBufCodecs.VAR_INT, Request::sequence, ByteBufCodecs.VAR_INT, Request::x,
                ByteBufCodecs.VAR_INT, Request::y, ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(MAX_EVENTS)),
                Request::edges, Request::new);

        public Request {
            edges = List.copyOf(edges);
        }

        @Override public Type<Request> type() { return TYPE; }

        private boolean valid() {
            if (session == 0 || sequence < CLOSE || !SpiHid.position(x, y)
                    || edges.size() > MAX_EVENTS || sequence <= OPEN && !edges.isEmpty()) return false;
            for (int edge : edges) if (!SpiHid.valid(edge)) return false;
            return true;
        }
    }

    public record Reply(BlockPos pos, long session, int state) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(MiConstants.id("matrix_input_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Reply::pos, ByteBufCodecs.VAR_LONG, Reply::session,
                ByteBufCodecs.VAR_INT, Reply::state, Reply::new);

        @Override public Type<Reply> type() { return TYPE; }
    }

    public static void register() {
        MiPlatform.get().registerClientbound(Reply.TYPE, Reply.CODEC);
        MiPlatform.get().registerServerbound(Request.TYPE, Request.CODEC, (request, player) -> {
            int state = handle(player, request);
            if (request.sequence != CLOSE)
                MiPlatform.get().sendToPlayer(player, new Reply(request.pos, request.session, state));
        });
    }

    public static int handle(ServerPlayer player, Request request) {
        if (!request.valid()) return DENIED;
        var level = player.serverLevel();
        if (!request.pos.closerToCenterThan(player.position(), 8) || !level.isLoaded(request.pos)
                || !(level.getBlockEntity(request.pos) instanceof Panel panel)) return DENIED;
        var port = lookup(level, player, panel);
        return port == null ? DENIED : port.receive(level, player, panel, request);
    }

    private static @Nullable Port lookup(ServerLevel level, ServerPlayer player, Panel panel) {
        var pos = panel.getBlockPos();
        if (player.level() != level || !player.isAlive() || player.isRemoved() || player.isSpectator()
                || !player.mayBuild() || !pos.closerToCenterThan(player.position(), 8)
                || !level.isLoaded(pos) || level.getBlockEntity(pos) != panel || !panel.frame().connected()
                || !level.mayInteract(player, pos)) return null;
        var host = panel.controller(level);
        if (host == null || !host.debugEnabled() || !level.mayInteract(player, host.getBlockPos())) return null;
        var rack = host.onlineRack(level);
        return rack == null ? null : rack.keyboard();
    }

    /** One local operator, including when several panels share a chassis. Never saved or copied. */
    static final class Port {
        private final SpiHid hid;
        private ServerPlayer owner;
        private Panel screen;
        private long session, last;
        private int sequence, packets;

        Port(SpiHid hid) { this.hid = hid; }

        void release() {
            owner = null;
            screen = null;
            session = 0;
            sequence = packets = 0;
            hid.disconnect();
        }

        void tick(ServerLevel level) {
            if (owner != null && (level.getGameTime() - last >= TIMEOUT || lookup(level, owner, screen) != this))
                release();
        }

        private int receive(ServerLevel level, ServerPlayer player, Panel panel, Request request) {
            tick(level);
            long now = level.getGameTime();
            if (request.sequence == OPEN) {
                if (owner != null) return BUSY;
                owner = player;
                screen = panel;
                session = request.session;
                last = now;
                hid.connect();
            } else {
                if (owner != player || panel != screen || session != request.session) return DENIED;
                if (request.sequence == CLOSE) {
                    release();
                    return CLOSED;
                }
                if (request.sequence != sequence + 1) return DENIED;
                if (now != last) packets = 0;
                // Permit a short network burst, but bound the work per level tick.
                if (++packets > 4) {
                    release();
                    return DENIED;
                }
                last = now;
                sequence = request.sequence;
            }
            hid.move(request.x, request.y);
            for (int word : request.edges) hid.offer(word);
            return GRANTED;
        }
    }
}
