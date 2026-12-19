package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.port.FluidEndpoint;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.logistics.fluid.FluidPropertiesManager;
import io.github.muxue1230.mi.logistics.pipe.FluidNetworks;
import io.github.muxue1230.mi.logistics.pipe.PipeBlock;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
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

/**
 * 气体压缩机（单方块，MV）：背面接低压气体管道，把气体压到出口压力（默认 150 bar，数据网络 {@code .pressure} 可设 2–250 bar），
 * 从正面送进高压气体管道或流体进料口。只收气体，液体进不来。
 * 能耗按等温压缩：每 mB 约 100 J × ln(出口压力 / 进口压力)，额定 100 kW。
 */
public class GasCompressorBlock extends Block implements EntityBlock {
    public static final long RATED_POWER = 100_000;
    public static final long BUFFER_MB = 4_000;
    public static final int DEFAULT_BAR = 150;
    public static final int MAX_BAR = 250;

    public GasCompressorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                .setValue(BlockStateProperties.POWERED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING, BlockStateProperties.POWERED);
    }

    /** 正面（出口）朝玩家看的方向的反面：背对玩家放，玩家面对的是进口。 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, ctx.getHorizontalDirection());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        return super.useWithoutItem(state, level, pos, player, hit);
    }

    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                                  Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (io.github.muxue1230.mi.machines.control.DataLabels.nameTag(stack, level, pos, player)) {
            return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CompressorBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof CompressorBlockEntity c) c.tick(sl);
        };
    }

    /** 每 mB 压缩到出口压力要的焦耳（等温：p₀V·ln(p₁/p₀)，1 mB = 1 L）。 */
    public static long joulesPerMb(long inPa, long outPa) {
        double in = Math.max(Units.ATMOSPHERE_PA, inPa);
        if (outPa <= in) return 1;
        return Math.max(1, Math.round(in / 1000.0 * Math.log(outPa / in)));
    }

    public static class CompressorBlockEntity extends BlockEntity implements EnergyEndpoint, FluidEndpoint.Sided,
            io.github.muxue1230.mi.core.gui.GuiDevice, io.github.muxue1230.mi.api.control.ControlPoint, io.github.muxue1230.mi.machines.anim.Spinning, io.github.muxue1230.mi.core.config.MiConfigurable {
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
                    && s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) ? 90f : 0f;
        }

        private final EnergyBuffer electric = new EnergyBuffer(EnergyMedium.ELECTRIC, VoltageTier.MV, RATED_POWER, RATED_POWER, RATED_POWER);
        /** 吸进来还没压的低压气体。 */
        private TemperedFluid intake = TemperedFluid.EMPTY;
        /** 压好待送出的高压气体。 */
        private TemperedFluid outlet = TemperedFluid.EMPTY;
        private int targetBar = DEFAULT_BAR;
        private String label = "";
        private boolean enabled = true;
        private long compressed;

        private final FluidEndpoint inlet = new FluidEndpoint() {
            @Override public TemperedFluid offer() { return TemperedFluid.EMPTY; }
            @Override public TemperedFluid take(long amount) { return TemperedFluid.EMPTY; }
            @Override public long pumpHead() { return 0; }

            @Override
            public long receive(TemperedFluid fluid, boolean simulate) {
                if (fluid.isEmpty() || !FluidPropertiesManager.INSTANCE.get(fluid.fluid()).gaseous()) return 0;
                if (!intake.isEmpty() && !intake.fluid().isSame(fluid.fluid())) return 0;
                long n = Math.min(fluid.amount(), BUFFER_MB - intake.amount());
                if (n <= 0) return 0;
                if (!simulate) {
                    intake = intake.isEmpty() ? fluid.withAmount(n) : intake.withAmount(intake.amount() + n);
                    setChanged();
                }
                return n;
            }
        };

        private final FluidEndpoint discharge = new FluidEndpoint() {
            @Override public TemperedFluid offer() { return outlet; }
            @Override public long receive(TemperedFluid fluid, boolean simulate) { return 0; }

            @Override
            public TemperedFluid take(long amount) {
                long n = Math.min(amount, outlet.amount());
                if (n <= 0) return TemperedFluid.EMPTY;
                TemperedFluid out = outlet.withAmount(n);
                outlet = outlet.amount() == n ? TemperedFluid.EMPTY : outlet.withAmount(outlet.amount() - n);
                setChanged();
                return out;
            }
        };

        public CompressorBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.GAS_COMPRESSOR_BLOCK_ENTITY.get(), pos, state);
        }

        public Direction facing() {
            return getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        }

        @Override
        public @Nullable FluidEndpoint endpoint(Direction side) {
            if (side == facing()) return discharge;
            if (side == facing().getOpposite()) return inlet;
            return null;
        }

        public TemperedFluid intake() { return intake; }
        public TemperedFluid outlet() { return outlet; }
        public long targetPressure() { return Units.bar(targetBar); }

        // ---- 电 ----
        @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
        @Override public VoltageTier tier() { return VoltageTier.MV; }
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

        // ---- 信息网络 ----
        @Override public String label() { return label; }

        @Override
        public void setLabel(String l) {
            label = l == null ? "" : l.trim();
            setChanged();
            io.github.muxue1230.mi.machines.control.DataNetwork.changed();
        }

        @Override
        public double readControl(String field) {
            return switch (field) {
                case "", "RUN", "ON" -> enabled ? 1 : 0;
                case "PRESSURE" -> targetBar;
                case "INTAKE" -> intake.amount();
                case "OUTLET" -> outlet.amount();
                case "COUNT" -> compressed;
                default -> Double.NaN;
            };
        }

        @Override
        public boolean writeControl(String field, double value) {
            switch (field) {
                case "RUN", "ON" -> enabled = value != 0;
                case "PRESSURE" -> targetBar = (int) Math.max(2, Math.min(MAX_BAR, Math.round(value)));
                default -> {
                    return false;
                }
            }
            setChanged();
            return true;
        }

        @Override
        public boolean guiText(net.minecraft.server.level.ServerPlayer player, int id, String text) {
            if (id == 1) {
                setLabel(text);
                return true;
            }
            if (id == 2) {
                try {
                    writeControl("PRESSURE", Double.parseDouble(text.trim()));
                } catch (NumberFormatException ignored) {
                    return false;
                }
                return true;
            }
            return false;
        }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            out.fluid(Component.translatable("mi.gui.compressor_intake"), intake.fluid(), intake.amount(), BUFFER_MB, intake.temperature(), intake.pressure());
            out.fluid(Component.translatable("mi.gui.compressor_outlet"), outlet.fluid(), outlet.amount(), BUFFER_MB, outlet.temperature(), outlet.pressure());
            out.bar(Component.translatable("mi.gui.electric"), (double) electric.stored() / electric.capacity(), 0xFFE8C43A,
                    Component.literal(electric.stored() + " / " + electric.capacity() + " J"));
            out.editor(2, Integer.toString(targetBar), false, Component.translatable("mi.gui.compressor_pressure"));
            out.editor(1, label, false, Component.translatable("mi.gui.label_hint"));
        }

        void tick(ServerLevel level) {
            electric.resetTick();
            boolean running = false;
            long target = targetPressure();
            if (enabled && !intake.isEmpty() && (outlet.isEmpty() || outlet.fluid().isSame(intake.fluid()))) {
                long per = joulesPerMb(intake.pressure(), target);
                long mb = Math.min(Math.min(intake.amount(), BUFFER_MB - outlet.amount()), electric.stored() / per);
                mb = Math.min(mb, RATED_POWER / 20 / per + 1);
                if (mb > 0) {
                    electric.extract(mb * per, false);
                    TemperedFluid batch = intake.withAmount(mb).withPressure(Math.max(target, intake.pressure()));
                    intake = intake.amount() == mb ? TemperedFluid.EMPTY : intake.withAmount(intake.amount() - mb);
                    outlet = outlet.isEmpty() ? batch : outlet.withAmount(outlet.amount() + mb).withPressure(batch.pressure());
                    compressed += mb;
                    running = true;
                    setChanged();
                }
            }
            // 出口：直接灌进贴着的流体进料口；贴着管道就唤醒管网（管网按正面取 discharge 端）
            if (!outlet.isEmpty()) {
                BlockPos n = worldPosition.relative(facing());
                if (level.getBlockEntity(n) instanceof FluidPortBlockEntity port) {
                    long got = port.fillExternal(outlet, false);
                    if (got > 0) {
                        outlet = outlet.amount() == got ? TemperedFluid.EMPTY : outlet.withAmount(outlet.amount() - got);
                        setChanged();
                    }
                } else if (level.getBlockState(n).getBlock() instanceof PipeBlock) {
                    FluidNetworks.get(level).activate(n);
                }
            }
            BlockState s = getBlockState();
            if (s.getValue(BlockStateProperties.POWERED) != running) level.setBlock(worldPosition, s.setValue(BlockStateProperties.POWERED, running), 3);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            electric.save(tag);
            if (!intake.isEmpty()) tag.put("intake", TemperedFluid.CODEC.encodeStart(registries.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE), intake).getOrThrow());
            if (!outlet.isEmpty()) tag.put("outlet", TemperedFluid.CODEC.encodeStart(registries.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE), outlet).getOrThrow());
            tag.putInt("target_bar", targetBar);
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
            tag.putLong("compressed", compressed);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putInt("target_bar", targetBar);
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (tag.contains("target_bar")) writeControl("PRESSURE", tag.getInt("target_bar"));
            if (tag.contains("label")) setLabel(tag.getString("label"));
            enabled = !tag.getBoolean("disabled");
            setChanged();
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
                readConfig(tag, registries);
                return;
            }
            electric.load(tag);
            var ops = registries.createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            intake = tag.contains("intake") ? TemperedFluid.CODEC.parse(ops, tag.get("intake")).result().orElse(TemperedFluid.EMPTY) : TemperedFluid.EMPTY;
            outlet = tag.contains("outlet") ? TemperedFluid.CODEC.parse(ops, tag.get("outlet")).result().orElse(TemperedFluid.EMPTY) : TemperedFluid.EMPTY;
            targetBar = tag.contains("target_bar") ? tag.getInt("target_bar") : DEFAULT_BAR;
            label = tag.getString("label");
            enabled = !tag.getBoolean("disabled");
            compressed = tag.getLong("compressed");
        }
    }
}
