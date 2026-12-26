package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import io.github.muxue1230.mi.plc.runtime.ScanBatch;
import io.github.muxue1230.mi.plc.runtime.ScanCancellation;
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

    /** Optional level-thread telemetry. Pre is input capture; Post includes the shared barrier.
     * Worker time is summed across completed jobs and can overlap the server tick. */
    public record Sample(long preNanos, ScanBatch.Timing timing, long postNanos, long waitNanos,
                         int jobs, int queued, int timeouts, int failed, boolean direct, long cycles) {
        public long executionNanos() { return timing.executionNanos(); }
    }

    public static AutoCloseable observe(ServerLevel level, java.util.function.Consumer<Sample> observer) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Level thread required");
        var server = SERVERS.computeIfAbsent(level.getServer(), key -> new PlcScans());
        var world = server.worlds.computeIfAbsent(level, key -> server.new World());
        if (world.observer != null) throw new IllegalStateException("Already observing scans");
        world.observer = Objects.requireNonNull(observer);
        return () -> { if (world.observer == observer) world.observer = null; };
    }

    // Exercise both instruction sets and the separate soft-float paths before the
    // first level tick. No player ROM, data pack, device or world is used here.
    private static boolean primed;

    static synchronized void primeInterpreters() {
        if (primed) return;
        long start = System.nanoTime();
        // NeoForge transforms each nested class on first load. Resolve the queue
        // types and level-side records here, without starting workers or touching a world.
        int linked = ScanBatch.class.getDeclaredClasses().length
                + List.of(PlcBlockEntity.Prepared.class, PlcBlockEntity.Forecast.class, Early.class).size();
        var profiles = CpuProfiles.defaults();
        for (var model : CpuModel.values()) {
            // Small inputs keep the software multiply and add routines within
            // the slowest part's normal budget. Check the final sum and scan count.
            int terms = switch (model) {
                case RISC_1 -> 2;
                case CISC_2, RISC_2 -> 6;
                case CISC_3, RISC_3 -> 192;
            };
            int scans = model.hardware.fpu() ? 64 : 16;
            var program = PlcToolchain.compile(model.hardware, String.format(Locale.ROOT, """
                    SCAN 1
                    square := 0;
                    FOR k := 1 TO %d DO
                        square := square + k * 2 - 1;
                    END_FOR;
                    passes := passes + 1;
                    """, terms));
            var values = exercise(model, profiles, program.image(), scans);
            if (values.get("square") != terms * terms || values.get("passes") != scans)
                throw new IllegalStateException("PLC floating-point self-test failed for " + model);
            if (model.tier == 3) primeIntegers(model, profiles);
        }
        primed = true;
        com.mojang.logging.LogUtils.getLogger().info("PLC interpreters ready in {} ms ({} scan types preloaded)",
                (System.nanoTime() - start) / 1_000_000, linked);
    }

    private static Map<String, Double> exercise(CpuModel model, CpuProfiles profiles, byte[] image, int scans) {
        var vm = PlcRuntime.boot(Hardware.minimum(model.hardware), true, profiles, image, null, "", null);
        for (int tick = 1; tick <= scans; tick++) {
            var work = vm.prepare(tick, Map.of(), profiles, 0, List.of());
            var result = work.run(ScanCancellation.NONE);
            if (!result.success()) throw new IllegalStateException("PLC self-test " + model + " " + result.fault());
            vm.accept(work, result);
        }
        return vm.memory();
    }

    // The floating-point exercise never leaves the low SRAM fast path for a
    // device register. Cover that exit and the 32-bit integer helpers before
    // a real board first runs a long scan on a worker.
    private static void primeIntegers(CpuModel model, CpuProfiles profiles) {
        var program = PlcToolchain.compile(model.hardware, """
                #!MI-PLC 2
                #@language c
                #@target central
                #include <miplcstd.h>
                MI_SCAN(1);
                int checksum, capacity, passes;
                void scan(void) {
                    capacity = mi_reg_read(MI_RAM_BYTES);
                    int sample = 0;
                    int i;
                    checksum = 0;
                    for (i = 0; i < 257; i++) {
                        sample = (sample + 17) & 255;
                        checksum += sample;
                    }
                    passes++;
                }
                """);
        int scans = 128;
        var values = exercise(model, profiles, program.image(), scans);
        // A stride of 17 visits every byte once, then wraps to 17.
        if (values.get("checksum") != 255 * 256 / 2 + 17 || values.get("passes") != scans
                || values.get("capacity") != Hardware.minimum(model.hardware).layout().ramBytes())
            throw new IllegalStateException("PLC integer self-test failed for " + model);
    }

    public static void register() {
        var events = MiPlatform.get().events();
        events.onServerStarted(ignored -> {
            try {
                primeInterpreters();
            } catch (RuntimeException error) {
                // A failed warm-up must not prevent players from loading or recovering a world.
                com.mojang.logging.LogUtils.getLogger().error("PLC interpreter warm-up failed", error);
            }
        });
        events.onLevelTickStart(level -> {
            var server = SERVERS.get(level.getServer());
            if (server == null || !level.tickRateManager().runsNormally()) return;
            if (!server.quarantine.isEmpty()) server.quarantine.values().removeIf(BooleanSupplier::getAsBoolean);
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
        events.onServerTickEnd(key -> {
            var server = SERVERS.get(key);
            if (server == null) return;
            // No speculative work competes with the next dimension's normal
            // Pre/Post barrier in this tick.
            for (var level : key.getAllLevels()) {
                var world = server.worlds.get(level);
                if (world != null) world.dispatch();
            }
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
        if (world != null) {
            world.loaded.remove(plc);
            world.invalidate(plc);
        }
    }

    static void invalidate(ServerLevel level, PlcBlockEntity plc) {
        var server = SERVERS.get(level.getServer());
        var world = server == null ? null : server.worlds.get(level);
        if (world != null) world.invalidate(plc);
    }

    static boolean quarantined(ServerLevel level, UUID id) {
        var server = SERVERS.get(level.getServer());
        if (server == null || server.quarantine.isEmpty()) return false;
        var exited = server.quarantine.get(id);
        return exited != null && !exited.getAsBoolean();
    }

    private static boolean ticking(ServerLevel level, PlcBlockEntity plc) {
        return !plc.isRemoved() && plc.getLevel() == level && level.shouldTickBlocksAt(plc.getBlockPos())
                && level.getChunkSource().getChunkNow(plc.getBlockPos().getX() >> 4, plc.getBlockPos().getZ() >> 4) != null
                && level.getBlockEntity(plc.getBlockPos()) == plc;
    }

    private record Early(PlcBlockEntity.Forecast scan, ScanBatch<PlcMachine.Scan>.Advance handle) {}

    private final class World {
        final Set<PlcBlockEntity> loaded = new LinkedHashSet<>();
        final List<PlcBlockEntity> active = new ArrayList<>();
        final List<PlcBlockEntity> due = new ArrayList<>();
        final List<PlcBlockEntity.Prepared> scans = new ArrayList<>();
        ScanBatch<PlcMachine.Scan>.Pending pending;
        java.util.function.Consumer<Sample> observer;
        final List<PlcBlockEntity> candidates = new ArrayList<>();
        final List<PlcBlockEntity.Forecast> snapshots = new ArrayList<>();
        final Map<PlcBlockEntity, Early> early = new IdentityHashMap<>();
        long tick;
        long preNanos;

        void invalidate(PlcBlockEntity plc) {
            var slot = early.remove(plc);
            if (slot != null) discard(slot);
            int i = candidates.indexOf(plc);
            if (i >= 0) {
                candidates.remove(i);
                snapshots.remove(i);
            }
        }

        private void discard(Early slot) {
            var exited = slot.handle.discard();
            if (!exited.getAsBoolean()) quarantine.put(slot.scan.job().id(), exited);
        }

        void dispatch() {
            if (snapshots.isEmpty()) return;
            var handles = pool.advanceOrdered(snapshots.stream().map(PlcBlockEntity.Forecast::job).toList());
            for (int i = 0; i < snapshots.size(); i++) {
                var handle = handles.get(i);
                if (handle.admitted()) early.put(candidates.get(i), new Early(snapshots.get(i), handle));
                else handle.discard(); // The real Pre still gets its normal chance to enqueue.
            }
            candidates.clear();
            snapshots.clear();
        }

        private void clearEarly() {
            for (var slot : early.values()) discard(slot);
            early.clear();
            candidates.clear();
            snapshots.clear();
        }

        void pre(ServerLevel level) {
            if (pending != null) cancel();
            preNanos = 0;
            if (loaded.isEmpty()) {
                clearEarly();
                return;
            }
            long start = observer == null ? 0 : System.nanoTime();
            active.clear();
            for (var plc : loaded) if (ticking(level, plc)) active.add(plc);
            active.sort(Comparator.comparing(PlcBlockEntity::chassisId));
            long now = level.getGameTime();
            tick = now;
            boolean staging = false;
            for (var plc : active) {
                plc.powerTick(level, now);
                staging |= plc.room().busy();
            }
            for (var plc : active) if (plc.booting() && ticking(level, plc)) plc.clockBios(level, now);
            // Complete staging only after both power rails have sampled this tick, before any scan takes a snapshot.
            if (staging) for (var plc : active) if (plc.room().busy()) plc.room().tick(level, now);
            // Commit eligibility always comes from this Pre. Discard stale
            // inputs before due() consults the per-chassis quarantine.
            if (!early.isEmpty()) {
                var it = early.entrySet().iterator();
                while (it.hasNext()) {
                    var entry = it.next();
                    var plc = entry.getKey();
                    if (!loaded.contains(plc) || !ticking(level, plc) || !plc.matches(entry.getValue().scan, now)) {
                        discard(entry.getValue());
                        it.remove();
                    }
                }
            }
            for (var plc : active) if (plc.due(now)) due.add(plc);
            if (!due.isEmpty()) {
                pending = pool.beginOrdered(due.size());
                try {
                    for (var plc : due) {
                        if (!ticking(level, plc)) continue;
                        var slot = early.get(plc);
                        var scan = slot == null ? plc.prepare(level, now) : plc.adopt(level, now, slot.scan);
                        if (scan == null) continue;
                        if (!scans.isEmpty() && scans.getLast().job().id().equals(scan.job().id())) {
                            plc.trip("DUPLICATE_CHASSIS");
                            continue;
                        }
                        scans.add(scan);
                        if (slot == null) pending.add(scan.job(), scan.runtime().warmingImage(), scan.runtime().measured());
                        else {
                            pending.adopt(scan.job(), slot.handle);
                            early.remove(plc);
                        }
                    }
                    if (observer != null) preNanos = System.nanoTime() - start;
                    pending.finishPre();
                } catch (RuntimeException | Error failure) {
                    cancel();
                    throw failure;
                } finally {
                    due.clear();
                }
            } else if (observer != null) preNanos = System.nanoTime() - start;
            if (!early.isEmpty()) clearEarly();
        }

        void post(ServerLevel level) {
            var probe = observer;
            long start = probe == null ? 0 : System.nanoTime();
            var batch = pending;
            List<ScanBatch.Result<PlcMachine.Scan>> results = List.of();
            if (batch != null) {
                results = batch.post();
                // Both lists follow the same validated UUID order, independent of completion order.
                for (int i = 0; i < results.size(); i++) {
                    var result = results.get(i);
                    var scan = scans.get(i);
                    var plc = scan.plc();
                    if (!result.exited().getAsBoolean()) quarantine.put(result.event().id(), result.exited());
                    if (ticking(level, plc)) plc.complete(scan, result);
                }
                pending = null;
                scans.clear();
            }
            for (var plc : active) if (ticking(level, plc)) plc.checkpoint();
            // All publications and retention writes are now visible. A forecast
            // owns only a private CPU copy and has at most one tick of lead.
            if (batch != null && !batch.direct()) {
                for (var plc : active) {
                    if (snapshots.size() >= pool.capacity() * 4) break;
                    if (!ticking(level, plc)) continue;
                    if (!snapshots.isEmpty() && snapshots.getLast().job().id().compareTo(plc.chassisId()) >= 0) continue;
                    try {
                        var forecast = plc.forecast(tick + 1);
                        if (forecast != null) {
                            candidates.add(plc);
                            snapshots.add(forecast);
                        }
                    } catch (RuntimeException ignored) {
                        // Speculation cannot trip the board. Its next real Pre
                        // reports any failure that is still present.
                    }
                }
            }
            active.clear();
            if (probe != null) {
                long post = System.nanoTime() - start;
                long wait = 0, cycles = 0;
                int queued = 0, timeouts = 0, failed = 0;
                for (var result : results) {
                    var event = result.event();
                    wait = Math.max(wait, event.waited());
                    queued = Math.max(queued, event.queueDepth());
                    if (event.status() == ScanBatch.Status.TIMEOUT) timeouts++;
                    if (!result.success() || !result.value().success()) failed++;
                    if (result.success()) cycles += result.value().cycles();
                }
                probe.accept(new Sample(preNanos, batch == null ? ScanBatch.Timing.EMPTY : batch.timing(), post, wait,
                        results.size(), queued, timeouts, failed, batch == null || batch.direct(), cycles));
            }
        }

        void cancel() {
            clearEarly();
            if (pending != null) quarantine.putAll(pending.cancelAndTrack());
            pending = null;
            active.clear();
            scans.clear();
        }
    }
}
