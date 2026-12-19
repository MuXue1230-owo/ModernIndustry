package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import io.github.muxue1230.mi.plc.runtime.ScanBatch;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.*;
import java.util.function.BooleanSupplier;

/** Only the level thread owns the registry, physical media and world I/O. One bounded pool per server. */
public final class PlcScans {
    private static final Map<MinecraftServer, PlcScans> SERVERS = new IdentityHashMap<>();
    private final Map<ServerLevel, World> worlds = new IdentityHashMap<>();
    private final Map<UUID, BooleanSupplier> quarantine = new HashMap<>();
    private final ScanBatch<PlcMachine.Scan> pool = new ScanBatch<>();

    private PlcScans() {}

    public static void register() {
        var events = MiPlatform.get().events();
        events.onLevelTickStart(level -> {
            var server = SERVERS.get(level.getServer());
            if (server == null || !level.tickRateManager().runsNormally()) return;
            server.quarantine.values().removeIf(BooleanSupplier::getAsBoolean);
            var world = server.worlds.get(level);
            if (world != null) world.pre(level);
        });
        events.onLevelTickEnd(level -> {
            var server = SERVERS.get(level.getServer());
            if (server == null) return;
            var world = server.worlds.get(level);
            if (world != null) world.post(level);
        });
        events.onChunkLoad((level, chunk) -> {
            if (chunk instanceof net.minecraft.world.level.chunk.LevelChunk full) {
                for (var entity : full.getBlockEntities().values()) {
                    if (entity instanceof PlcBlockEntity plc) join(level, plc);
                }
            }
        });
        events.onChunkUnload((level, chunk) -> {
            if (chunk instanceof net.minecraft.world.level.chunk.LevelChunk full) {
                for (var entity : full.getBlockEntities().values()) {
                    if (entity instanceof PlcBlockEntity plc) leave(level, plc);
                }
            }
        });
        events.onLevelUnload(level -> {
            var server = SERVERS.get(level.getServer());
            if (server == null) return;
            var world = server.worlds.remove(level);
            if (world != null) world.cancel();
        });
        events.onServerStopped(key -> {
            var server = SERVERS.remove(key);
            if (server == null) return;
            server.worlds.values().forEach(World::cancel);
            server.pool.close();
        });
    }

    static void join(ServerLevel level, PlcBlockEntity plc) {
        var server = SERVERS.computeIfAbsent(level.getServer(), key -> new PlcScans());
        server.worlds.computeIfAbsent(level, key -> server.new World()).loaded.add(plc);
    }

    static void leave(ServerLevel level, PlcBlockEntity plc) {
        var server = SERVERS.get(level.getServer());
        if (server == null) return;
        var world = server.worlds.get(level);
        if (world != null) world.loaded.remove(plc);
    }

    static boolean quarantined(ServerLevel level, UUID id) {
        var server = SERVERS.get(level.getServer());
        if (server == null) return false;
        var exited = server.quarantine.get(id);
        return exited != null && !exited.getAsBoolean();
    }

    private static boolean ticking(ServerLevel level, PlcBlockEntity plc) {
        return !plc.isRemoved() && plc.getLevel() == level && level.shouldTickBlocksAt(plc.getBlockPos())
                && level.getChunkSource().getChunkNow(plc.getBlockPos().getX() >> 4, plc.getBlockPos().getZ() >> 4) != null
                && level.getBlockEntity(plc.getBlockPos()) == plc;
    }

    private final class World {
        final Set<PlcBlockEntity> loaded = new LinkedHashSet<>();
        final List<PlcBlockEntity> active = new ArrayList<>();
        final Map<UUID, PlcBlockEntity.Prepared> scans = new HashMap<>();
        ScanBatch<PlcMachine.Scan>.Pending pending;

        void pre(ServerLevel level) {
            if (pending != null) cancel();
            if (loaded.isEmpty()) return;
            active.clear();
            for (var plc : loaded) if (ticking(level, plc)) active.add(plc);
            active.sort(Comparator.comparing(PlcBlockEntity::chassisId));
            long now = level.getGameTime();
            for (var plc : active) plc.powerTick(level, now);
            var jobs = new ArrayList<ScanBatch.Job<PlcMachine.Scan>>();
            for (var plc : active) {
                if (!plc.due(now) || !ticking(level, plc)) continue;
                var scan = plc.prepare(level, now);
                if (scan == null) continue;
                if (scans.putIfAbsent(scan.job().id(), scan) != null) {
                    plc.trip("DUPLICATE_CHASSIS");
                    continue;
                }
                jobs.add(scan.job());
            }
            if (!jobs.isEmpty()) pending = pool.pre(jobs);
        }

        void post(ServerLevel level) {
            if (pending != null) {
                for (var result : pending.post()) {
                    var scan = scans.get(result.event().id());
                    var plc = scan.plc();
                    if (!result.exited().getAsBoolean()) quarantine.put(result.event().id(), result.exited());
                    if (ticking(level, plc)) plc.complete(scan, result);
                }
                pending = null;
                scans.clear();
            }
            for (var plc : active) if (ticking(level, plc)) plc.checkpoint();
            active.clear();
        }

        void cancel() {
            if (pending != null) pending.cancel();
            pending = null;
            active.clear();
            scans.clear();
        }
    }
}
