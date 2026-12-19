package io.github.muxue1230.mi.machines.power;

import com.mojang.authlib.GameProfile;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.power.WaterPumpBlock.PumpBlockEntity;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import static io.github.muxue1230.mi.machines.power.WaterPumpBlock.*;

/** 矿坑排水。一个工作周期只处理指定面的一格水，成功后才结算一整桶。 */
final class PitDrain {
    private static final long COST = BUFFER * JOULES_PER_MB;
    private static final int DRY_TICKS = 6; // 越过一次原版水更新，短暂的空格不发复工许可
    private enum State {
        SUPPLY(0), STOPPED(1), WORKING(2), SETTLING(3), DRY(4), DRAINED(5),
        DISARMED(-1), UNLOADED(-2), UNSUITABLE(-3), REFILL(-4), POLLUTED(-5),
        NO_POWER(-6), NO_OUTLET(-7), DENIED(-8);
        final int code;
        State(int code) { this.code = code; }
    }

    private Direction face = Direction.DOWN;
    private boolean selected;
    private boolean armed;
    private State state = State.SUPPLY;
    private long buckets;
    private int dryTicks;
    private long work;
    private long retryAfter;
    private GameProfile profile;

    boolean selected() { return selected; }
    boolean allowed() { return !selected || armed; }

    double read(String field) {
        return switch (field) {
            case "DRAIN_MODE" -> selected ? 1 : 0;
            case "DRAIN_ARMED" -> armed ? 1 : 0;
            case "DRAIN_STATUS" -> state.code;
            case "DRAIN_BLOCKED" -> state.code < 0 ? 1 : 0;
            case "DRY" -> state == State.DRY ? 1 : 0;
            case "DRAINED" -> buckets;
            default -> Double.NaN;
        };
    }

    void writeGui(GuiWriter out, boolean enabled) {
        out.button(2, Component.translatable(selected ? "mi.drain.pit" : "mi.drain.supply"));
        if (!selected) return;
        out.button(3, Component.translatable("mi.drain.face", Component.translatable("mi.direction." + face.getName())));
        out.button(4, Component.translatable(armed ? "mi.drain.disarm" : "mi.drain.arm"));
        if (armed) out.button(5, Component.translatable(enabled ? "mi.drain.stop" : "mi.drain.start"));
        out.line(Component.translatable("mi.drain.state." + state.name().toLowerCase(Locale.ROOT)));
        out.line(Component.translatable("mi.drain.count", buckets));
    }

    boolean configure(ServerPlayer player, BlockPos pump, int id) {
        if (player.isSpectator() || !player.mayBuild() || !player.serverLevel().mayInteract(player, pump)) return false;
        switch (id) {
            case 2 -> selected = !selected;
            case 3 -> {
                if (!selected) return false;
                face = Direction.from3DDataValue((face.get3DDataValue() + 1) % 6);
            }
            case 4 -> {
                if (!selected) return false;
                BlockPos target = pump.relative(face);
                var level = player.serverLevel();
                if (!armed && (!level.isLoaded(target) || !level.getWorldBorder().isWithinBounds(target)
                        || !level.mayInteract(player, target))) return false;
                reset(!armed);
                return true;
            }
            default -> { return false; }
        }
        reset(false);
        return true;
    }

    private void reset(boolean authorize) {
        armed = selected && authorize;
        dryTicks = 0;
        work = 0;
        retryAfter = 0;
        state = !selected ? State.SUPPLY : armed ? State.STOPPED : State.DISARMED;
    }

    void save(CompoundTag tag, boolean config) {
        if (selected) {
            tag.putBoolean("pit_drain", true);
            tag.putString("drain_face", face.getName());
            if (!config && armed) tag.putBoolean("drain_armed", true);
        }
        if (!config && buckets != 0) tag.putLong("drain_buckets", buckets);
    }

    void load(CompoundTag tag, boolean config) {
        selected = tag.getBoolean("pit_drain");
        Direction saved = Direction.byName(tag.getString("drain_face"));
        face = saved == null ? Direction.DOWN : saved;
        reset(!config && saved != null && tag.getBoolean("drain_armed"));
        if (!config) buckets = Math.max(0, tag.getLong("drain_buckets"));
    }

    private static State inspect(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.isLoaded(pos)) return State.UNLOADED;
        if (!level.getWorldBorder().isWithinBounds(pos)) return State.DENIED;
        var block = level.getBlockState(pos);
        if (block.isAir()) return State.SETTLING;
        if (!block.is(Blocks.WATER) || !block.getFluidState().isSource()) return State.UNSUITABLE;
        if (level.getFluidState(pos.above()).is(FluidTags.WATER)) return State.REFILL;
        int neighbors = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos side = pos.relative(d);
            if (!level.isLoaded(side)) return State.UNLOADED;
            var fluid = level.getFluidState(side);
            if (fluid.is(FluidTags.WATER) && fluid.isSource() && ++neighbors >= 2) return State.REFILL;
        }
        return State.WORKING;
    }

    /** 必须有一个真实的进料口能在本刻接下整桶。管道、阀门、空的泵内缓存都不是接收回执。 */
    private static boolean hasOutlet(ServerLevel level, PumpBlockEntity pump) {
        if (pump.water() != 0) return false;
        var water = pump.pumped(BUFFER);
        for (Direction direction : Direction.values()) {
            BlockPos pos = pump.getBlockPos().relative(direction);
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof FluidPortBlockEntity port
                    && port.fillExternal(water, true) == BUFFER) return true;
        }
        return false;
    }

    /** 返回 true 时原水源和能量已扣除，调用者接管整桶水，进料口变化时余量仍留在泵内。 */
    boolean tick(ServerLevel level, PumpBlockEntity pump, EnergyBuffer energy) {
        if (!armed) return false;
        BlockPos source = pump.getBlockPos().relative(face);
        state = inspect(level, source);
        if (state == State.SETTLING) {
            dryTicks = Math.min(DRY_TICKS, dryTicks + 1);
            if (dryTicks == DRY_TICKS) state = State.DRY;
        } else dryTicks = 0;
        if (state != State.WORKING || pump.activeSpeed() <= 0) {
            if (state == State.WORKING) state = State.STOPPED;
            work = 0;
            return false;
        }
        if (level.getGameTime() < retryAfter) {
            state = State.DENIED;
            return false;
        }
        if (pump.waterPolluted(level)) {
            state = State.POLLUTED;
            work = 0;
            return false;
        }
        work = Math.min(BUFFER * 100, work + MB_PER_TICK * pump.activeSpeed());
        if (energy.extract(COST, true) != COST) {
            state = State.NO_POWER;
            work = Math.min(work, energy.stored() * 100 / JOULES_PER_MB);
            return false;
        }
        if (!hasOutlet(level, pump)) {
            state = State.NO_OUTLET;
            work = 0;
            return false;
        }
        if (work < BUFFER * 100) return false;
        work = 0;
        if (profile == null) {
            String key = "mi:pit_drain:" + level.dimension().location() + ":" + pump.getBlockPos().asLong();
            profile = new GameProfile(UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)), "[MI Pump]");
        }
        // 事件监听器可能同步拆泵、转向、撤销许可、更换目标或用完端口配额。事件后重验。
        if (!MiPlatform.get().allowDrain(level, source, profile)
                || pump.isRemoved() || !level.isLoaded(pump.getBlockPos()) || level.getBlockEntity(pump.getBlockPos()) != pump
                || !armed || !source.equals(pump.getBlockPos().relative(face)) || pump.activeSpeed() <= 0
                || inspect(level, source) != State.WORKING || pump.waterPolluted(level)
                || energy.extract(COST, true) != COST || !hasOutlet(level, pump)
                || !level.setBlock(source, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)) {
            retryAfter = level.getGameTime() + 20;
            state = State.DENIED;
            return false;
        }
        energy.extract(COST, false);
        if (buckets < Long.MAX_VALUE) buckets++;
        state = State.DRAINED;
        return true;
    }
}
