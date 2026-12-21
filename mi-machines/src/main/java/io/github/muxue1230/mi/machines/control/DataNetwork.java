package io.github.muxue1230.mi.machines.control;

import io.github.muxue1230.mi.api.control.DataLabeled;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.plc.peripheral.Spi;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Loaded blocks only. Slow telemetry and firmware uploads use the same physical connectivity. */
public final class DataNetwork {
    public static final int MAX_CABLES = 4096;
    public static final int BASE = Spi.BASE_RATE, RADIO = 4096, FAST = Spi.FAST_RATE;
    private static final AtomicLong VERSION = new AtomicLong();
    private static final Direction[] SIDES = Direction.values();

    private DataNetwork() {}

    public static long version() { return VERSION.get(); }
    public static void changed() { VERSION.incrementAndGet(); }

    private record Node(BlockPos pos, BlockState state, Node previous, boolean radio) {
        boolean port() { return state.getBlock() instanceof NetworkLinkBlock wire && wire.port(); }
        int rate() { return speed(state); }
    }

    private static int speed(BlockState state) {
        if (state.getBlock() instanceof NetworkLinkBlock wire) return wire.rate();
        if (state.getBlock() instanceof MicrowaveRelayBlock bridge) return bridge.rate();
        return state.getBlock() instanceof DataCableBlock ? BASE : 0;
    }

    // Shared half-duplex budget for simultaneous uploads. No world or block entity is kept in a value.
    private static final Map<ServerLevel, Traffic> TRAFFIC = new WeakHashMap<>();
    private static final class Traffic {
        long tick = Long.MIN_VALUE;
        final Long2IntOpenHashMap used = new Long2IntOpenHashMap();
    }

    /** The path is fixed at confirmation. A disappearing segment cannot silently redirect a pending write. */
    public static final class Route {
        private final List<Node> links = new ArrayList<>();
        private final int rate;
        private final boolean radio;

        private Route(Node end, int rate) {
            this.rate = rate;
            boolean wireless = false;
            for (var n = end; n.previous != null; n = n.previous) {
                links.add(n);
                wireless |= n.radio;
            }
            radio = wireless;
        }

        public int rate() { return rate; }
        public int hops() { return links.size(); }
        public boolean wireless() { return radio; }

        public boolean connected(ServerLevel level) {
            for (var n : links) {
                if (!level.isLoaded(n.pos) || level.getBlockState(n.pos) != n.state) return false;
                if (n.radio && !n.pos.equals(MicrowaveRelayBlock.peer(level, n.previous.pos, n.previous.state)))
                    return false;
            }
            return true;
        }

        /** Called on the level thread in stable controller order, once per tick and active transfer. */
        public int send(ServerLevel level, int bytes) {
            return reserve(level, bytes, false);
        }

        /** Datagram delivery is all-or-nothing. Busy links never spend a partial credit. */
        public boolean sendFrame(ServerLevel level, int bytes) {
            return bytes > 0 && reserve(level, bytes, true) == bytes;
        }

        private int reserve(ServerLevel level, int bytes, boolean atomic) {
            var traffic = TRAFFIC.computeIfAbsent(level, ignored -> new Traffic());
            if (traffic.tick != level.getGameTime()) {
                traffic.used.clear();
                traffic.tick = level.getGameTime();
            }
            int grant = Math.min(bytes, rate);
            for (var n : links) grant = Math.min(grant, n.rate() - traffic.used.get(n.pos.asLong()));
            if (grant <= 0 || atomic && grant != bytes) return 0;
            for (var n : links) traffic.used.addTo(n.pos.asLong(), grant);
            return grant;
        }
    }

    /** Prefer the widest path and then the fewest hops. An adjacent port supplies an external NIC. */
    public static Route route(ServerLevel level, PlcBlockEntity from, PlcBlockEntity to) {
        return routes(level, from, List.of(to)).get(to);
    }

    /** Resolve a whole roster in at most three walks, without caching stale routes across ticks. */
    public static Map<PlcBlockEntity, Route> routes(ServerLevel level, PlcBlockEntity from,
                                                    Collection<PlcBlockEntity> terminals) {
        if (from.getLevel() != level || !level.isLoaded(from.getBlockPos())
                || level.getBlockEntity(from.getBlockPos()) != from) return Map.of();
        var remaining = new Long2ObjectOpenHashMap<PlcBlockEntity>();
        for (var p : terminals) {
            if (p != null && p != from && p.getLevel() == level && level.isLoaded(p.getBlockPos())
                    && level.getBlockEntity(p.getBlockPos()) == p) remaining.put(p.getBlockPos().asLong(), p);
        }
        if (remaining.isEmpty()) return Map.of();
        var out = new HashMap<PlcBlockEntity, Route>();
        for (int rate : new int[]{ FAST, RADIO, BASE }) {
            traverse(level, from.getBlockPos(), from.networkRate(), rate, (at, pos) -> {
                var target = remaining.get(pos.asLong());
                if (target == null || !at.port() && target.networkRate() < rate) return false;
                remaining.remove(pos.asLong());
                out.put(target, new Route(at, rate));
                return remaining.isEmpty();
            });
            if (remaining.isEmpty()) break;
        }
        return out;
    }

    @FunctionalInterface
    private interface Endpoint {
        boolean visit(Node at, BlockPos position);
    }

    /** Discovery order is stable and independent of the player's upgrade tier. */
    public static List<DataLabeled> collect(ServerLevel level, BlockPos origin) {
        var out = new LinkedHashSet<DataLabeled>();
        if (level.isLoaded(origin)) traverse(level, origin, BASE, BASE, (at, pos) -> {
            if (level.getBlockEntity(pos) instanceof DataLabeled device) out.add(device);
            return false;
        });
        return new ArrayList<>(out);
    }

    /** An incomplete walk cannot establish that both NIC addresses are unique. */
    public static Set<PlcBlockEntity> controllers(ServerLevel level, BlockPos origin) {
        var found = new LinkedHashSet<PlcBlockEntity>();
        boolean complete = traverse(level, origin, BASE, BASE, (at, pos) -> {
            if (level.getBlockEntity(pos) instanceof PlcBlockEntity p && p.central()) found.add(p);
            return false;
        });
        return complete ? found : Set.of();
    }

    private static boolean traverse(ServerLevel level, BlockPos origin, int sourceRate, int minimum, Endpoint endpoint) {
        var seen = new LongOpenHashSet();
        var queue = new ArrayDeque<Node>();
        var start = new Node(origin.immutable(), level.getBlockState(origin), null, false);
        queue.add(start);
        seen.add(origin.asLong());
        int count = 0;
        // A hand-held monitor can start on a bridge or a port rather than on a PLC.
        if (start.state.getBlock() instanceof MicrowaveRelayBlock) {
            var peer = MicrowaveRelayBlock.peer(level, origin, start.state);
            if (peer != null && seen.add(peer.asLong())) {
                queue.add(new Node(peer, level.getBlockState(peer), start, true));
                count++;
            }
        }
        while (!queue.isEmpty()) {
            var at = queue.remove();
            boolean terminal = at.port() && at != start && at.previous != start;
            for (Direction side : SIDES) {
                if (!NetworkLinkBlock.connects(at.state, side)) continue;
                var pos = at.pos.relative(side);
                if (seen.contains(pos.asLong()) || !level.isLoaded(pos)) continue;
                var state = level.getBlockState(pos);
                if (!NetworkLinkBlock.connects(state, side)) continue;
                int rate = speed(state);
                if (rate == 0) {
                    if (state.hasBlockEntity() && (at != start || sourceRate >= minimum)
                            && endpoint.visit(at, pos)) return true;
                    continue;
                }
                if (terminal || rate < minimum) continue;
                boolean port = state.getBlock() instanceof NetworkLinkBlock link && link.port();
                if (at == start && !port && sourceRate < minimum) continue;
                if (++count > MAX_CABLES) return false;
                seen.add(pos.asLong());
                var next = new Node(pos, state, at, false);
                queue.add(next);
                if (!(state.getBlock() instanceof MicrowaveRelayBlock)) continue;
                var peer = MicrowaveRelayBlock.peer(level, pos, state);
                if (peer == null || seen.contains(peer.asLong())) continue;
                var other = level.getBlockState(peer);
                if (speed(other) < minimum) continue;
                if (++count > MAX_CABLES) return false;
                seen.add(peer.asLong());
                queue.add(new Node(peer, other, next, true));
            }
        }
        return true;
    }
}
