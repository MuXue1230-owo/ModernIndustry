package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 水车（主规格 4.1 机械能的典型来源之一，单方块，不用燃料）：
 * 四周和上方每有一面贴着<b>流动的水</b>（不是水源，水要在流），出 500 W 轴功，最多算 4 面（2 kW）；
 * 轴口 60 rpm（内置一级增速），送给相邻的机械轴口或传动轴网络。功率小，适合开局带手摇之后的破碎、锻压。
 */
public class WaterWheelBlock extends Block implements EntityBlock {
    public static final long POWER_PER_FACE = 500;
    public static final int MAX_FACES = 4;
    public static final long RATED_POWER = POWER_PER_FACE * MAX_FACES;
    public static final double RPM = 60;

    public WaterWheelBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WheelBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof WheelBlockEntity w) w.tick(sl);
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof WheelBlockEntity w) {
            player.displayClientMessage(Component.translatable(getDescriptionId()).append(String.format(Locale.ROOT,
                    ": %d W, %.0f rpm", w.power(), w.rpm())), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 贴着流动的水的面数（四周 + 上方，最多 {@link #MAX_FACES}）。 */
    public static int wetFaces(Level level, BlockPos pos) {
        int n = 0;
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP}) {
            FluidState f = level.getFluidState(pos.relative(d));
            if (f.is(FluidTags.WATER) && !f.isSource()) n++;
        }
        return Math.min(MAX_FACES, n);
    }

    public static class WheelBlockEntity extends BlockEntity implements EnergyEndpoint, io.github.muxue1230.mi.core.gui.GuiDevice {
        final EnergyBuffer shaft = new EnergyBuffer(EnergyMedium.MECHANICAL, null, RATED_POWER, RATED_POWER, RATED_POWER);
        int faces = -1;

        public WheelBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.WATER_WHEEL_BLOCK_ENTITY.get(), pos, state);
        }

        public int faces() {
            return Math.max(0, faces);
        }

        public long power() {
            return faces() * POWER_PER_FACE;
        }

        @Override
        public double rpm() {
            return faces() > 0 ? RPM : 0;
        }

        @Override public EnergyMedium medium() { return EnergyMedium.MECHANICAL; }
        @Override public @Nullable VoltageTier tier() { return null; }
        @Override public boolean isProducer() { return true; }
        @Override public long available() { return shaft.stored(); }
        @Override public long extract(long joules) {
            shaft.resetTick();
            long n = shaft.extract(joules, false);
            if (n > 0) setChanged();
            return n;
        }
        @Override public long ratedPower() { return RATED_POWER; }
        /** 水车转得慢、扭矩大：堵转扭矩 = 2 × 额定扭矩。 */
        @Override public double maxTorque() { return 2 * RATED_POWER / EnergyEndpoint.radPerSecond(RPM); }
        @Override public long demand() { return 0; }
        @Override public long accept(long joules, double rpm) { return 0; }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            out.bar(Component.translatable("mi.gui.shaft"), (double) shaft.stored() / shaft.capacity(), 0xFFB0703A,
                    Component.literal(String.format(Locale.ROOT, "%,d / %,d J", shaft.stored(), shaft.capacity())));
            out.value(Component.translatable("mi.gui.water_faces"), faces() + " / " + MAX_FACES);
            out.value(Component.translatable("mi.gui.rpm"), String.format(Locale.ROOT, "%.0f", rpm()));
            out.value(Component.translatable("mi.gui.power"), String.format(Locale.ROOT, "%,d W", power()));
        }

        void tick(ServerLevel level) {
            shaft.resetTick();
            if (faces < 0 || level.getGameTime() % 20 == Math.floorMod(worldPosition.hashCode(), 20)) {
                int n = wetFaces(level, worldPosition);
                if (n != faces) {
                    faces = n;
                    setChanged();
                }
            }
            long gen = power() / 20;
            if (gen > 0) shaft.insert(gen, false);
            if (shaft.stored() > 0) {
                EnergyEndpoints.feedAdjacent(level, worldPosition, this);
                LineNetworks.get(level).pump(worldPosition, EnergyMedium.MECHANICAL);
            }
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            CompoundTag s = new CompoundTag();
            shaft.save(s);
            tag.put("shaft", s);
            tag.putInt("faces", faces);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            shaft.load(tag.getCompound("shaft"));
            faces = tag.contains("faces") ? tag.getInt("faces") : -1;
        }
    }
}
