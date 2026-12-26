package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Local positioning and power edges. No server sounds, chunk requests or random animateTick retriggers. */
@EventBusSubscriber(modid = MiConstants.MOD_ID, value = Dist.CLIENT)
public final class MachineAudio {
    private static final int RANGE = 16, WATCH = 20, VOICES = 16;
    private static final Map<BlockEntity, Source> sources = new IdentityHashMap<>();
    private static final Map<Cell, Group> groups = new HashMap<>();
    private static final ArrayList<Group> audible = new ArrayList<>();
    private static final Comparator<Group> NEAREST = Comparator.comparingDouble(Group::priority)
            .thenComparingLong(g -> g.cell.pos).thenComparingInt(g -> g.cell.track.ordinal());
    private static ClientLevel world;
    private static int tick;

    private MachineAudio() {}

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        var sounds = mc.getSoundManager();
        if (world != mc.level || mc.player == null || mc.options.getSoundSourceVolume(SoundSource.BLOCKS) <= 0
                || mc.options.getSoundSourceVolume(SoundSource.MASTER) <= 0) {
            for (var group : groups.values()) group.stop(sounds);
            groups.clear();
            sources.clear();
            audible.clear();
            world = mc.level;
            tick = 0;
            return;
        }
        if (world == null || mc.isPaused()) return;
        var ear = mc.gameRenderer.getMainCamera().getPosition();
        if (tick++ % 5 == 0) discover(ear);
        audible.clear();
        for (var group : groups.values()) group.reset();
        for (var source : sources.values()) source.observe(ear);
        for (var group : groups.values()) {
            if (group.active && group.distance < RANGE * RANGE) audible.add(group);
        }
        if (audible.size() > VOICES) audible.sort(NEAREST);
        for (int i = 0; i < Math.min(VOICES, audible.size()); i++) audible.get(i).selected = true;
        groups.values().removeIf(group -> group.update(sounds));
    }

    private static void discover(Vec3 ear) {
        int x = (int) Math.floor(ear.x), z = (int) Math.floor(ear.z);
        var chunks = world.getChunkSource();
        for (int cx = (x - WATCH) >> 4; cx <= (x + WATCH) >> 4; cx++) {
            for (int cz = (z - WATCH) >> 4; cz <= (z + WATCH) >> 4; cz++) {
                var chunk = chunks.getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be.isRemoved() || !be.getBlockPos().closerToCenterThan(ear, WATCH)) continue;
                    Source source = sources.get(be);
                    if (source == null) {
                        MachineTrack track = MachineTrack.of(be.getBlockState().getBlock());
                        if (track == null) continue;
                        BlockPos p = be.getBlockPos();
                        Cell key = new Cell(BlockPos.asLong(p.getX() >> 2, p.getY() >> 2, p.getZ() >> 2), track);
                        source = new Source(be, groups.computeIfAbsent(key, Group::new));
                        sources.put(be, source);
                    }
                    source.seen = tick;
                }
            }
        }
        sources.values().removeIf(s -> s.seen != tick);
    }

    private record Cell(long pos, MachineTrack track) {}

    private static final class Source {
        final BlockEntity be;
        final Group group;
        int seen;
        boolean known, previous;

        Source(BlockEntity be, Group group) {
            this.be = be;
            this.group = group;
        }

        void observe(Vec3 ear) {
            if (be.isRemoved()) return;
            BlockState state = be.getBlockState();
            boolean on = state.getValue(state.hasProperty(MiBlockStateProperties.ACTIVE)
                    ? MiBlockStateProperties.ACTIVE : BlockStateProperties.POWERED);
            var p = be.getBlockPos();
            double distance = p.distToCenterSqr(ear);
            group.present = true;
            group.changedOn |= known && on && !previous;
            group.changedOff |= known && !on && previous;
            if (on && !group.active || on == group.active && distance < group.distance) {
                group.distance = distance;
                group.pos = p;
            }
            group.active |= on;
            previous = on;
            known = true;
        }
    }

    private static final class Group {
        final Cell cell;
        final MachinePlayback gate = new MachinePlayback();
        final float pitch;
        boolean active, changedOn, changedOff, present, selected;
        double distance;
        BlockPos pos;
        Voice bed, cue;
        boolean starting;
        int retry;

        Group(Cell cell) {
            this.cell = cell;
            // Nearby independent drives should not phase-lock to the same recording.
            pitch = cell.track.pitch * (1 + (Math.floorMod(Long.hashCode(cell.pos), 17) - 8) * .001f);
        }

        double priority() { return distance - (bed == null ? 0 : 4); }

        void reset() {
            active = changedOn = changedOff = present = selected = false;
            distance = Double.POSITIVE_INFINITY;
        }

        boolean update(SoundManager sounds) {
            var track = cell.track;
            var cycle = track.cycle;
            boolean near = distance < RANGE * RANGE;
            var edge = gate.update(active, changedOn, changedOff, active ? selected : near,
                    Math.round(cycle.leadTicks() / pitch));
            if (cue != null) {
                if (!sounds.isActive(cue)) cue = null;
                else if (!near || starting != active || active && !selected) cue.release();
            }
            if (edge != MachinePlayback.Cue.NONE) {
                if (cue != null) cue.release();
                starting = edge == MachinePlayback.Cue.START;
                cue = new Voice((starting ? cycle.start() : cycle.stop()).get(), pos, pitch, track.volume * .87f, false);
                sounds.play(cue);
            }
            if (bed != null && (bed.isStopped() || !sounds.isActive(bed))) bed = null;
            if (gate.loop()) {
                if (bed == null && tick >= retry) {
                    bed = new Voice(cycle.run().get(), pos, pitch, track.volume, true);
                    sounds.play(bed);
                    retry = tick + (sounds.isActive(bed) ? 0 : 20);
                }
                if (bed != null) bed.follow(pos);
            } else if (bed != null) {
                bed.release();
            }
            return !present && bed == null && cue == null;
        }

        void stop(SoundManager sounds) {
            if (bed != null) sounds.stop(bed);
            if (cue != null) sounds.stop(cue);
        }
    }

    /** delay=0 and non-streaming sounds let OpenAL wrap the same PCM buffer without a tick gap. */
    private static final class Voice extends AbstractTickableSoundInstance {
        private final float gain;
        private float envelope;
        private boolean released;

        Voice(SoundEvent sound, BlockPos p, float speed, float gain, boolean loop) {
            super(sound, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
            this.gain = gain;
            pitch = speed;
            looping = loop;
            delay = 0;
            x = p.getX() + .5;
            y = p.getY() + .5;
            z = p.getZ() + .5;
            envelope = loop ? 0 : 1;
            volume = loop ? 0 : gain;
        }

        void follow(BlockPos p) {
            released = false;
            x += (p.getX() + .5 - x) * .25;
            y += (p.getY() + .5 - y) * .25;
            z += (p.getZ() + .5 - z) * .25;
        }

        void release() { released = true; }

        @Override public boolean canStartSilent() { return true; }

        @Override public void tick() {
            envelope = Math.clamp(envelope + (released ? -.2f : .16f), 0f, 1f);
            volume = gain * envelope * envelope * (3 - 2 * envelope);
            if (released && envelope == 0) stop();
        }
    }
}
