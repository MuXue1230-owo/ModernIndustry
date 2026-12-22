package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 电动机（主规格 4.1 的机械能来源之一，单方块）：从 LV 电网取电，额定 10 kW、120 rpm、效率 90%，
 * 轴功送给相邻的机械轴口或传动轴网络。
 */
public class ElectricMotorBlock extends ServiceBlock implements EntityBlock {
    public static final long RATED_POWER = 10_000;
    public static final double RPM = 120;
    public static final double EFFICIENCY = 0.9;

    public ElectricMotorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED, false));
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)) {
            io.github.muxue1230.mi.machines.effect.MachineEffects.ambientSound(level, pos, random,
                    io.github.muxue1230.mi.core.registry.MiSounds.MOTOR_RUN.get(), 0.4f);
        }
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED);
    }


    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MotorBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof MotorBlockEntity m) m.tick(sl);
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof MotorBlockEntity m) {
            player.displayClientMessage(Component.translatable(getDescriptionId()).append(String.format(Locale.ROOT,
                    ": %d / %d J, %.0f rpm", m.electric.stored(), m.electric.capacity(), m.running ? RPM : 0)), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class MotorBlockEntity extends ServiceEntity implements EnergyEndpoints.Multi, io.github.muxue1230.mi.machines.anim.Spinning {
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
                    && s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) ? 120f : 0f;
        }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            if (ServiceProfile.enabled()) out.tab(field("device"));
            out.bar(Component.translatable("mi.gui.electric"), (double) electric.stored() / electric.capacity(), 0xFFE8C43A,
                    Component.literal(String.format(Locale.ROOT, "%,d / %,d J", electric.stored(), electric.capacity())));
            out.bar(Component.translatable("mi.gui.shaft"), (double) shaft.stored() / shaft.capacity(), 0xFFB0703A,
                    Component.literal(String.format(Locale.ROOT, "%,d / %,d J", shaft.stored(), shaft.capacity())));
            out.value(Component.translatable("mi.gui.rpm"), String.format(Locale.ROOT, "%.0f", running ? RPM : 0));
            out.value(Component.translatable("mi.gui.rated_power"), format("%.1f kW", inputPower() / 1000.0));
            if (service.rating() != null) out.value(field("torque"), format("%.0f N·m", shaftEnd.maxTorque()));
            if (ServiceProfile.enabled()) {
                out.tab(field("service"));
                super.writeGui(out);
            }
        }

        private long inputPower() {
            return (long) (RATED_POWER * service.throughput(now()));
        }

        final EnergyBuffer electric = new EnergyBuffer(EnergyMedium.ELECTRIC, VoltageTier.LV, RATED_POWER, RATED_POWER, RATED_POWER);
        final EnergyBuffer shaft = new EnergyBuffer(EnergyMedium.MECHANICAL, null, RATED_POWER, RATED_POWER, RATED_POWER);
        boolean running;
        final io.github.muxue1230.mi.machines.effect.RunIndicator indicator = new io.github.muxue1230.mi.machines.effect.RunIndicator();
        private final EnergyEndpoint electricEnd = new EnergyEndpoint() {
            @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
            @Override public VoltageTier tier() { return VoltageTier.LV; }
            @Override public io.github.muxue1230.mi.api.energy.CurrentType currentType() { return io.github.muxue1230.mi.api.energy.CurrentType.AC; }
            @Override public boolean isProducer() { return false; }
            @Override public long available() { return 0; }
            @Override public long extract(long joules) { return 0; }
            @Override public long demand() { return service.unavailable(now()) ? 0 : electric.capacity() - electric.stored(); }
            @Override public long accept(long joules, double rpm) {
                if (service.unavailable(now())) return 0;
                electric.resetTick();
                long n = electric.insert(joules, false);
                if (n > 0) setChanged();
                return n;
            }
            @Override public void overvoltage() {
                if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
            }
        };
        private final EnergyEndpoint shaftEnd = new EnergyEndpoint() {
            @Override public EnergyMedium medium() { return EnergyMedium.MECHANICAL; }
            @Override public @Nullable VoltageTier tier() { return null; }
            @Override public boolean isProducer() { return true; }
            @Override public long available() { return service.unavailable(now()) ? 0 : shaft.stored(); }
            @Override public long extract(long joules) {
                if (service.unavailable(now())) return 0;
                shaft.resetTick();
                long n = shaft.extract(joules, false);
                if (n > 0) setChanged();
                return n;
            }
            @Override public double rpm() { return running && !service.unavailable(now()) ? RPM : 0; }
            @Override public long ratedPower() {
                return service.rating() == null ? RATED_POWER : (long) (inputPower() * service.efficiency(EFFICIENCY, now()));
            }
            /** 堵转扭矩 = 2 × 额定扭矩（约 1592 N·m）。 */
            @Override public double maxTorque() { return service.torque(2 * RATED_POWER / EnergyEndpoint.radPerSecond(RPM), now()); }
            @Override public long demand() { return 0; }
            @Override public long accept(long joules, double rpm) { return 0; }
        };

        public MotorBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.MOTOR_BLOCK_ENTITY.get(), pos, state);
        }

        @Override
        public @Nullable EnergyEndpoint endpoint(EnergyMedium medium) {
            if (medium.equals(EnergyMedium.ELECTRIC)) return electricEnd;
            if (medium.equals(EnergyMedium.MECHANICAL)) return shaftEnd;
            return null;
        }

        void tick(ServerLevel level) {
            electric.resetTick();
            shaft.resetTick();
            // 每 tick 最多转换额定功率的 1/20
            long room = shaft.capacity() - shaft.stored();
            double efficiency = service.efficiency(EFFICIENCY, now());
            boolean fitted = service.rating() != null;
            long want = Math.min(inputPower() / 20, fitted ? (long) (room / efficiency) : Math.round(room / EFFICIENCY));
            long got = electric.extract(want, false);
            if (got > 0) shaft.insert(fitted ? service.convert(now(), got, efficiency) : Math.round(got * EFFICIENCY), false);
            else if (fitted) service.work(now(), .05, 0, 0, 0);
            running = !service.unavailable(now()) && (got > 0 || shaft.stored() > 0);
            if (got > 0) indicator.mark(level);
            indicator.update(level, worldPosition);
            if (shaftEnd.available() > 0) {
                EnergyEndpoints.feedAdjacent(level, worldPosition, shaftEnd);
                LineNetworks.get(level).pump(worldPosition, EnergyMedium.MECHANICAL);
            }
            if (got > 0) setChanged();
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            CompoundTag e = new CompoundTag();
            electric.save(e);
            tag.put("electric", e);
            CompoundTag s = new CompoundTag();
            shaft.save(s);
            tag.put("shaft", s);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            electric.load(tag.getCompound("electric"));
            shaft.load(tag.getCompound("shaft"));
        }
    }
}
