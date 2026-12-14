package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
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
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * 单方块储能（主规格能源补全）：网络里其余电源够用时充电（只吃余量），不够时放电。
 * <ul>
 *   <li>飞轮：接传动轴，20 MJ，充放 100 kW，摩擦损耗每 tick 储能的十万分之一（约每分钟 1.2%），放电转速随储能 600–3000 rpm；</li>
 *   <li>超级电容：LV 500 kJ / 30 kW、MV 5 MJ / 1 MW，充放效率 98%，自放电每 tick 百万分之一；交直流通用。</li>
 * </ul>
 */
public class EnergyStorageBlock extends Block implements EntityBlock {
    public record Spec(EnergyMedium medium, @Nullable VoltageTier tier, long capacity, long ratedPower, double efficiency, double selfLoss) {}

    public static final Spec FLYWHEEL = new Spec(EnergyMedium.MECHANICAL, null, 20_000_000, 100_000, 0.97, 1e-5);
    public static final Spec LV_SUPERCAPACITOR = new Spec(EnergyMedium.ELECTRIC, VoltageTier.LV, 500_000, 30_000, 0.98, 1e-6);
    public static final Spec MV_SUPERCAPACITOR = new Spec(EnergyMedium.ELECTRIC, VoltageTier.MV, 5_000_000, 1_000_000, 0.98, 1e-6);

    private final Spec spec;

    public EnergyStorageBlock(Properties properties, Spec spec) {
        super(properties);
        this.spec = spec;
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.POWERED, false));
    }

    public Spec spec() {
        return spec;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.POWERED);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StorageBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (be instanceof StorageBlockEntity b) b.tick((ServerLevel) l);
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof StorageBlockEntity b) {
            player.displayClientMessage(Component.translatable(getDescriptionId()).append(String.format(Locale.ROOT,
                    ": %,d / %,d kJ (%.0f%%)", b.stored / 1000, spec.capacity() / 1000, 100.0 * b.stored / spec.capacity())), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class StorageBlockEntity extends BlockEntity implements EnergyEndpoint, io.github.muxue1230.mi.machines.anim.Spinning {
        private long stored;
        private final io.github.muxue1230.mi.machines.anim.Spin spin = new io.github.muxue1230.mi.machines.anim.Spin();
        /** 客户端：同步来的看着的转速；服务端：上次发出去的值。 */
        private float animRpm;

        @Override
        public io.github.muxue1230.mi.machines.anim.Spin spin() {
            return spin;
        }

        @Override
        public float animRpm() {
            return animRpm;
        }

        /** 看着的转速：飞轮放电转速 / 40（15–75 rpm），超级电容不转。 */
        float visualRpm() {
            return (float) (rpm() / 40);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return io.github.muxue1230.mi.machines.anim.Spin.syncTag(visualRpm());
        }

        @Override
        public @Nullable net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }

        public StorageBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.STORAGE_BLOCK_ENTITY.get(), pos, state);
        }

        private Spec spec() {
            return ((EnergyStorageBlock) getBlockState().getBlock()).spec();
        }

        public long stored() {
            return stored;
        }

        public void setStored(long j) {
            stored = Math.max(0, Math.min(spec().capacity(), j));
            setChanged();
        }

        /** 一个网络求解周期最多充放的能量。 */
        private long perPeriod() {
            return spec().ratedPower() * LineNetworks.SOLVE_INTERVAL / 20;
        }

        @Override public EnergyMedium medium() { return spec().medium(); }
        @Override public @Nullable VoltageTier tier() { return spec().tier(); }
        @Override public CurrentType currentType() { return CurrentType.ANY; }
        @Override public boolean isProducer() { return false; }
        @Override public boolean isStorage() { return true; }
        @Override public long available() { return Math.min(stored, perPeriod()); }

        @Override
        public long extract(long joules) {
            long n = Math.min(joules, available());
            stored -= n;
            if (n > 0) setChanged();
            return n;
        }

        @Override
        public long demand() {
            return Math.min(perPeriod(), Math.round((spec().capacity() - stored) / spec().efficiency()));
        }

        @Override
        public long accept(long joules, double rpm) {
            long n = Math.min(joules, demand());
            stored = Math.min(spec().capacity(), stored + Math.round(n * spec().efficiency()));
            if (n > 0) setChanged();
            return n;
        }

        /** 飞轮放电时的转速：随储能 600–3000 rpm。 */
        @Override
        public double rpm() {
            if (spec().tier() != null || stored <= 0) return 0;
            return 600 + 2400 * Math.sqrt((double) stored / spec().capacity());
        }

        @Override
        public long ratedPower() {
            return spec().ratedPower();
        }

        @Override
        public void overvoltage() {
            if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
        }

        void tick(ServerLevel level) {
            if (stored > 0) {
                long loss = Math.max(1, Math.round(stored * spec().selfLoss()));
                stored = Math.max(0, stored - loss);
                if (level.getGameTime() % 20 == 0) setChanged();
            }
            // 储能有电时也推网络：发电机停了之后，没人推网络就不求解，储能永远放不出电
            if (stored > 0) LineNetworks.get(level).pump(worldPosition, medium());
            boolean lit = stored > spec().capacity() / 100;
            BlockState s = getBlockState();
            if (s.getValue(BlockStateProperties.POWERED) != lit) level.setBlock(worldPosition, s.setValue(BlockStateProperties.POWERED, lit), 3);
            if (spec().tier() == null && level.getGameTime() % 10 == 0) {
                float v = visualRpm();
                if (io.github.muxue1230.mi.machines.anim.Spin.worthSending(animRpm, v)) {
                    animRpm = v;
                    level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putLong("stored", stored);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (io.github.muxue1230.mi.machines.anim.Spin.isSync(tag)) {
                animRpm = tag.getFloat(io.github.muxue1230.mi.machines.anim.Spin.SYNC_KEY);
                return;
            }
            stored = tag.getLong("stored");
        }
    }
}
