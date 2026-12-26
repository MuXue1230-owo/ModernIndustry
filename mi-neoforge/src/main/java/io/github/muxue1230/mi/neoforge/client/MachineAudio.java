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

import java.util.IdentityHashMap;
import java.util.Map;

/** Local positioning and power edges. No server sounds, chunk requests or random animateTick retriggers. */
@EventBusSubscriber(modid = MiConstants.MOD_ID, value = Dist.CLIENT)
public final class MachineAudio {
    private static final Map<BlockEntity, Source> sources = new IdentityHashMap<>();
    private static ClientLevel world;
    private static int tick;

    private MachineAudio() {}

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        var sounds = mc.getSoundManager();
        if (world != mc.level || mc.player == null || mc.options.getSoundSourceVolume(SoundSource.BLOCKS) <= 0
                || mc.options.getSoundSourceVolume(SoundSource.MASTER) <= 0) {
            for (var source : sources.values()) source.stop(sounds);
            sources.clear();
            world = mc.level;
            tick = 0;
            return;
        }
        if (world == null || mc.isPaused()) return;
        var ear = mc.gameRenderer.getMainCamera().getPosition();
        if (tick++ % 5 == 0) discover(ear);
        sources.values().removeIf(source -> source.update(ear, sounds));
    }

    /** Observe loaded hardware just beyond vanilla hearing distance, including idle machines. */
    private static void discover(Vec3 ear) {
        int x = (int) Math.floor(ear.x), z = (int) Math.floor(ear.z);
        int watch = 20;
        var chunks = world.getChunkSource();
        for (int cx = (x - watch) >> 4; cx <= (x + watch) >> 4; cx++) {
            for (int cz = (z - watch) >> 4; cz <= (z + watch) >> 4; cz++) {
                var chunk = chunks.getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be.isRemoved() || !be.getBlockPos().closerToCenterThan(ear, watch)) continue;
                    Source source = sources.get(be);
                    if (source == null) {
                        MachineTrack track = MachineTrack.of(be.getBlockState().getBlock());
                        if (track == null) continue;
                        source = new Source(be, track);
                        sources.put(be, source);
                    }
                    source.seen = tick;
                }
            }
        }
    }

    private static final class Source {
        final BlockEntity be;
        final BlockPos pos;
        final MachineTrack track;
        final MachinePlayback gate = new MachinePlayback();
        final float pitch;
        Voice bed, cue;
        boolean starting;
        int seen;

        Source(BlockEntity be, MachineTrack track) {
            this.be = be;
            this.track = track;
            this.pos = be.getBlockPos();
            // Small manufacturing tolerances prevent a row of drives from locking in phase.
            pitch = track.pitch * (1 + (Math.floorMod(pos.hashCode(), 17) - 8) * .001f);
        }

        boolean update(Vec3 ear, SoundManager sounds) {
            var cycle = track.cycle;
            boolean present = !be.isRemoved() && tick - seen < 5;
            boolean near = present && pos.closerToCenterThan(ear, cycle.run().get().getRange(track.volume));
            BlockState state = be.getBlockState();
            boolean active = present && state.getValue(state.hasProperty(MiBlockStateProperties.ACTIVE)
                    ? MiBlockStateProperties.ACTIVE : BlockStateProperties.POWERED);
            var edge = gate.update(active, near, Math.round(cycle.leadTicks() / pitch));
            if (cue != null) {
                if (!sounds.isActive(cue)) cue = null;
                else if (!near || starting != active) cue.release();
            }
            if (edge != MachinePlayback.Cue.NONE) {
                starting = edge == MachinePlayback.Cue.START;
                cue = new Voice((starting ? cycle.start() : cycle.stop()).get(), pos, pitch, track.volume * .87f, false);
                sounds.play(cue);
            }
            if (bed != null && (bed.isStopped() || !sounds.isActive(bed))) bed = null;
            if (gate.loop()) {
                if (bed == null) {
                    bed = new Voice(cycle.run().get(), pos, pitch, track.volume, true);
                    sounds.play(bed);
                }
                bed.released = false;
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

        void release() { released = true; }

        @Override public boolean canStartSilent() { return true; }

        @Override public void tick() {
            envelope = Math.clamp(envelope + (released ? -.2f : .16f), 0f, 1f);
            volume = gain * envelope * envelope * (3 - 2 * envelope);
            if (released && envelope == 0) stop();
        }
    }
}
