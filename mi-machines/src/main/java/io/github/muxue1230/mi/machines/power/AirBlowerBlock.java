package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * 鼓风机（设施规格 2.3，单方块）：吃 LV 电，额定 8 kW，向相邻的流体进料口送压缩空气 200 mB/s（1 mB = 40 J）。
 */
public class AirBlowerBlock extends Block implements EntityBlock {
    public static final long RATED_POWER = 8_000;
    public static final long JOULES_PER_MB = 40;
    public static final long MB_PER_TICK = RATED_POWER / 20 / JOULES_PER_MB;

    public AirBlowerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED, false));
    }

    @Override
    public void animateTick(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (!state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) || !io.github.muxue1230.mi.core.config.MiClientConfig.smallParticles(random)) return;
        level.addParticle(net.minecraft.core.particles.ParticleTypes.CLOUD, pos.getX() + random.nextDouble(), pos.getY() + 1.0,
                pos.getZ() + random.nextDouble(), 0, 0.03, 0);
        io.github.muxue1230.mi.machines.effect.MachineEffects.ambientSound(level, pos, random, io.github.muxue1230.mi.core.registry.MiSounds.BLOWER.get(), 0.5f);
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED);
    }


    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                                   net.minecraft.world.entity.player.Player player, net.minecraft.world.phys.BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return net.minecraft.world.InteractionResult.CONSUME;
        return super.useWithoutItem(state, level, pos, player, hit);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BlowerBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof BlowerBlockEntity b) b.tick(sl);
        };
    }

    public static class BlowerBlockEntity extends BlockEntity implements EnergyEndpoint, io.github.muxue1230.mi.core.gui.GuiDevice, io.github.muxue1230.mi.machines.anim.Spinning {
        private final io.github.muxue1230.mi.machines.anim.Spin spin = new io.github.muxue1230.mi.machines.anim.Spin();

        @Override
        public io.github.muxue1230.mi.machines.anim.Spin spin() {
            return spin;
        }

        /** 客户端动画：运行中（powered）就转，转速和轴网显示一致。 */
        @Override
        public float animRpm() {
            BlockState s = getBlockState();
            return s.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)
                    && s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) ? 300f : 0f;
        }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            out.value(net.minecraft.network.chat.Component.translatable("mi.gui.air_rate"), MB_PER_TICK * 20 + " mB/s");
            out.bar(net.minecraft.network.chat.Component.translatable("mi.gui.electric"), (double) electric.stored() / electric.capacity(), 0xFFE8C43A,
                    net.minecraft.network.chat.Component.literal(electric.stored() + " / " + electric.capacity() + " J"));
        }

        private final EnergyBuffer electric = new EnergyBuffer(EnergyMedium.ELECTRIC, VoltageTier.LV, RATED_POWER, RATED_POWER, RATED_POWER);

        public BlowerBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.BLOWER_BLOCK_ENTITY.get(), pos, state);
        }

        @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
        @Override public VoltageTier tier() { return VoltageTier.LV; }
        @Override public io.github.muxue1230.mi.api.energy.CurrentType currentType() { return io.github.muxue1230.mi.api.energy.CurrentType.AC; }
        @Override public boolean isProducer() { return false; }
        @Override public long available() { return 0; }
        @Override public long extract(long joules) { return 0; }
        @Override public long demand() { return electric.capacity() - electric.stored(); }

        @Override
        public long accept(long joules, double rpm) {
            electric.resetTick();
            long n = electric.insert(joules, false);
            if (n > 0) setChanged();
            return n;
        }

        @Override
        public void overvoltage() {
            if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
        }

        final io.github.muxue1230.mi.machines.effect.RunIndicator indicator = new io.github.muxue1230.mi.machines.effect.RunIndicator();

        void tick(ServerLevel level) {
            electric.resetTick();
            indicator.update(level, worldPosition);
            long mb = Math.min(MB_PER_TICK, electric.stored() / JOULES_PER_MB);
            if (mb <= 0) return;
            long sent = 0;
            for (Direction d : Direction.values()) {
                if (sent >= mb) break;
                if (level.getBlockEntity(worldPosition.relative(d)) instanceof FluidPortBlockEntity port) {
                    sent += port.fillExternal(new TemperedFluid(MiFluids.COMPRESSED_AIR.get(), mb - sent, Temperature.ofCelsius(25)), false);
                }
            }
            if (sent > 0) {
                indicator.mark(level);
                electric.extract(sent * JOULES_PER_MB, false);
                setChanged();
            }
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            electric.save(tag);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            electric.load(tag);
        }
    }
}
