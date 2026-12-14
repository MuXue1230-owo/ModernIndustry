package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.CurrentType;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.core.gui.GuiDevice;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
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
 * LV 单方块变换柜（主规格 4.6）：背面进、正面（facing）出。
 * <ul>
 *   <li>整流柜：交流进、直流出，效率 96%；交流侧接到直流上照常工作；</li>
 *   <li>逆变柜：直流进、交流出（跟网），效率 96%；所在交流系统没有构网电源时不输出；</li>
 *   <li>直流发电机：机械轴进、直流出，效率 90%，16 kW（早期直流电网，接小型汽轮机或电动机的轴）。</li>
 * </ul>
 * MV 及以上用多方块变换站（{@link io.github.muxue1230.mi.machines.logic.PowerConversionLogic}）。
 */
public class ConversionCabinetBlock extends Block implements EntityBlock {
    public enum Kind {
        RECTIFIER(EnergyMedium.ELECTRIC, CurrentType.AC, CurrentType.DC, VoltageTier.LV.lineCapacity(), 0.96),
        INVERTER(EnergyMedium.ELECTRIC, CurrentType.DC, CurrentType.AC, VoltageTier.LV.lineCapacity(), 0.96),
        DC_GENERATOR(EnergyMedium.MECHANICAL, CurrentType.ANY, CurrentType.DC, 16_000, 0.90);

        final EnergyMedium inMedium;
        final CurrentType in, out;
        final long rated;
        final double efficiency;

        Kind(EnergyMedium inMedium, CurrentType in, CurrentType out, long rated, double efficiency) {
            this.inMedium = inMedium;
            this.in = in;
            this.out = out;
            this.rated = rated;
            this.efficiency = efficiency;
        }
    }

    private final Kind kind;

    public ConversionCabinetBlock(Properties properties, Kind kind) {
        super(properties);
        this.kind = kind;
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
    }

    public Kind kind() {
        return kind;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING);
    }

    /** 出线面朝向玩家（玩家站在出线一侧放置）。 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CabinetBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof CabinetBlockEntity c) c.tick(sl);
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class CabinetBlockEntity extends BlockEntity implements EnergyEndpoints.Sided, GuiDevice, io.github.muxue1230.mi.machines.anim.Spinning {
        /** 直流发电机的转子动画：最近 2 秒内有轴功进来就按输入转速转。 */
        private final io.github.muxue1230.mi.machines.anim.Spin spin = new io.github.muxue1230.mi.machines.anim.Spin();
        private float animRpm, sentRpm;
        private long lastTurn = -100;

        @Override public io.github.muxue1230.mi.machines.anim.Spin spin() { return spin; }
        @Override public float animRpm() { return animRpm; }

        private CompoundTag animTag() {
            return io.github.muxue1230.mi.machines.anim.Spin.syncTag(sentRpm);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return animTag();
        }

        @Override
        public @Nullable net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }

        private long stored;
        private long movedAcc, movedLastSecond;
        private int clock;
        private double inRpm;

        public CabinetBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.CONVERSION_CABINET_BLOCK_ENTITY.get(), pos, state);
        }

        public Kind kind() {
            return ((ConversionCabinetBlock) getBlockState().getBlock()).kind;
        }

        private long capacity() {
            return kind().rated / 2;
        }

        public double power() {
            return movedLastSecond;
        }

        private final EnergyEndpoint input = new EnergyEndpoint() {
            @Override public EnergyMedium medium() { return kind().inMedium; }
            @Override public @Nullable VoltageTier tier() { return kind().inMedium.equals(EnergyMedium.ELECTRIC) ? VoltageTier.LV : null; }
            @Override public CurrentType currentType() { return kind().in; }
            @Override public WrongCurrent wrongCurrent() { return kind() == Kind.RECTIFIER ? WrongCurrent.NONE : WrongCurrent.OVERCURRENT; }
            @Override public void burnOut() { destroy(); }
            @Override public void overvoltage() { destroy(); }
            @Override public boolean isProducer() { return false; }
            @Override public long available() { return 0; }
            @Override public long extract(long joules) { return 0; }
            @Override public long demand() { return capacity() - stored; }
            @Override public long accept(long joules, double rpm) {
                long n = Math.max(0, Math.min(joules, capacity() - stored));
                stored += n;
                if (rpm > 0) {
                    inRpm = rpm;
                    if (level != null) lastTurn = level.getGameTime();
                }
                if (n > 0) setChanged();
                return n;
            }
        };

        private final EnergyEndpoint output = new EnergyEndpoint() {
            @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
            @Override public @Nullable VoltageTier tier() { return VoltageTier.LV; }
            @Override public CurrentType currentType() { return kind().out; }
            @Override public boolean gridForming() { return false; }
            @Override public void overvoltage() { destroy(); }
            @Override public boolean isProducer() { return true; }
            @Override public long available() { return (long) (stored * kind().efficiency); }
            @Override public long extract(long joules) {
                long n = Math.min(joules, available());
                stored -= Math.min(stored, (long) Math.ceil(n / kind().efficiency));
                movedAcc += n;
                if (n > 0) setChanged();
                return n;
            }
            @Override public long demand() { return 0; }
            @Override public long accept(long joules, double rpm) { return 0; }
        };

        private void destroy() {
            if (level instanceof ServerLevel sl) sl.destroyBlock(worldPosition, false);
        }

        private Direction facing() {
            return getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        }

        @Override
        public @Nullable EnergyEndpoint endpoint(EnergyMedium medium, Direction side) {
            if (side == facing() && medium.equals(EnergyMedium.ELECTRIC)) return output;
            if (side == facing().getOpposite() && medium.equals(kind().inMedium)) return input;
            return null;
        }

        void tick(ServerLevel level) {
            if (stored > 0) {
                Direction f = facing();
                EnergyEndpoint direct = EnergyEndpoints.find(level, worldPosition.relative(f), EnergyMedium.ELECTRIC, f.getOpposite());
                if (direct != null && !direct.isProducer() && direct.currentType().compatibleWith(output.currentType())) {
                    long n = direct.accept(Math.min(output.available(), direct.demand()), 0);
                    if (n > 0) output.extract(n);
                }
                LineNetworks.get(level).pump(worldPosition, EnergyMedium.ELECTRIC);
            }
            if (kind().inMedium.equals(EnergyMedium.MECHANICAL)) LineNetworks.get(level).pump(worldPosition, EnergyMedium.MECHANICAL);
            if (kind() == Kind.DC_GENERATOR && level.getGameTime() % 10 == 0) {
                float v = level.getGameTime() - lastTurn <= 40 ? (float) inRpm : 0f;
                if (io.github.muxue1230.mi.machines.anim.Spin.worthSending(sentRpm, v)) {
                    sentRpm = v;
                    level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
                }
            }
            if (++clock >= 20) {
                clock = 0;
                movedLastSecond = movedAcc;
                movedAcc = 0;
            }
        }

        @Override
        public void writeGui(GuiWriter out) {
            Kind k = kind();
            out.value(Component.translatable("mi.cabinet.input"), k.inMedium.equals(EnergyMedium.MECHANICAL)
                    ? Component.translatable("mi.cabinet.shaft") : Component.translatable("mi.current." + k.in.getSerializedName()));
            out.value(Component.translatable("mi.cabinet.output"), Component.translatable("mi.current." + k.out.getSerializedName()));
            out.value(Component.translatable("mi.gui.rated_power"), String.format(Locale.ROOT, "%.1f kW", k.rated / 1000.0));
            out.value(Component.translatable("mi.cabinet.efficiency"), Math.round(k.efficiency * 100) + "%");
            out.value(Component.translatable("mi.grid_tie.rate"), String.format(Locale.ROOT, "%.1f kW", movedLastSecond / 1000.0));
            if (k == Kind.DC_GENERATOR) out.value(Component.translatable("mi.gui.input_rpm"), String.format(Locale.ROOT, "%.0f", inRpm));
            if (level instanceof ServerLevel sl) {
                var inType = LineNetworks.get(sl).adjacentType(worldPosition, output);
                if (k.inMedium.equals(EnergyMedium.ELECTRIC) && k != Kind.RECTIFIER && !k.in.compatibleWith(inType)) {
                    out.line(Component.translatable("mi.current.mismatch").withStyle(net.minecraft.ChatFormatting.RED));
                }
            }
        }

        @Override
        public boolean guiButton(ServerPlayer player, int id) {
            return false;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putLong("stored", stored);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            stored = tag.getLong("stored");
        }
    }
}
