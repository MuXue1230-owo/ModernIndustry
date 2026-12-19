package io.github.muxue1230.mi.machines.env;

import io.github.muxue1230.mi.api.control.ControlPoint;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.port.FluidEndpoint;
import io.github.muxue1230.mi.logistics.fluid.FluidPropertiesManager;
import io.github.muxue1230.mi.machines.control.DataLabels;
import io.github.muxue1230.mi.machines.control.DataNetwork;
import io.github.muxue1230.mi.machines.effect.RunIndicator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * 排放口（主规格 8.9）：设施的废气、废水最终的去处。
 * <ul>
 *   <li>烟囱：只收气体，排进大气，按污染物表计入所在区块的大气污染。</li>
 *   <li>排污口：只收液体。贴着水时排进水体（水体污染）；没贴着水就渗进地里（土壤污染）。清水排掉不计污染。</li>
 * </ul>
 * 每 tick 最多排 4000 mB；管道接到它上面、或设施的流体出料口直接贴着它都能排。
 */
public class VentBlock extends Block implements EntityBlock {
    public static final long MAX_MB_PER_TICK = 4_000;

    public enum Kind { CHIMNEY, OUTFALL }

    private final Kind kind;

    public VentBlock(Properties properties, Kind kind) {
        super(properties);
        this.kind = kind;
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.POWERED, false));
    }

    public Kind kind() {
        return kind;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.POWERED);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!state.getValue(BlockStateProperties.POWERED) || !io.github.muxue1230.mi.core.config.MiClientConfig.smallParticles(random)) return;
        if (kind == Kind.CHIMNEY) {
            for (int i = 0; i < 2; i++) level.addParticle(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.3 + random.nextDouble() * 0.4,
                    pos.getY() + 1.05, pos.getZ() + 0.3 + random.nextDouble() * 0.4, 0, 0.08, 0);
        } else {
            level.addParticle(ParticleTypes.BUBBLE_POP, pos.getX() + random.nextDouble(), pos.getY() + 0.9, pos.getZ() + random.nextDouble(), 0, 0.02, 0);
        }
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new VentBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof VentBlockEntity v) v.tick(sl);
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof VentBlockEntity v) {
            player.displayClientMessage(Component.translatable(kind == Kind.CHIMNEY ? "mi.env.chimney_status" : "mi.env.outfall_status",
                    v.lastSecond), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (DataLabels.nameTag(stack, level, pos, player)) return ItemInteractionResult.sidedSuccess(level.isClientSide);
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(state.getBlock())) DataNetwork.changed();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!newState.is(state.getBlock())) DataNetwork.changed();
        super.onRemove(state, level, pos, newState, moving);
    }

    public static class VentBlockEntity extends BlockEntity implements FluidEndpoint, ControlPoint, io.github.muxue1230.mi.core.gui.GuiDevice, io.github.muxue1230.mi.core.config.MiConfigurable {
        private final RunIndicator indicator = new RunIndicator();
        private String label = "";
        private boolean enabled = true;
        /** 本 tick 已收的量。 */
        private long tickStamp = Long.MIN_VALUE;
        private long acceptedThisTick;
        /** 污染点的千分之一，攒够整点再计入区块。 */
        private final long[] pending = new long[PollutionMath.MEDIA];
        private long thisSecond;
        long lastSecond;

        public VentBlockEntity(BlockPos pos, BlockState state) {
            super(MiEnvironment.VENT_BLOCK_ENTITY.get(), pos, state);
        }

        private Kind kind() {
            return getBlockState().getBlock() instanceof VentBlock b ? b.kind : Kind.CHIMNEY;
        }

        /** 这个排放口收不收这种流体。 */
        public boolean accepts(Fluid fluid) {
            boolean gas = FluidPropertiesManager.INSTANCE.get(fluid).gaseous();
            return kind() == Kind.CHIMNEY ? gas : !gas;
        }

        @Override
        public TemperedFluid offer() {
            return TemperedFluid.EMPTY;
        }

        @Override
        public TemperedFluid take(long amount) {
            return TemperedFluid.EMPTY;
        }

        @Override
        public long receive(TemperedFluid fluid, boolean simulate) {
            if (!enabled || fluid.isEmpty() || level == null || !accepts(fluid.fluid())) return 0;
            long now = level.getGameTime();
            if (tickStamp != now) {
                tickStamp = now;
                acceptedThisTick = 0;
            }
            long n = Math.min(fluid.amount(), MAX_MB_PER_TICK - acceptedThisTick);
            if (n <= 0 || simulate) return Math.max(0, n);
            acceptedThisTick += n;
            thisSecond += n;
            int[] f = Pollutants.INSTANCE.fluid(fluid.fluid());
            boolean intoWater = kind() == Kind.CHIMNEY || nextToWater();
            for (int m = 0; m < PollutionMath.MEDIA; m++) {
                int target = (m == PollutionMath.WATER && !intoWater) ? PollutionMath.SOIL : m;
                pending[target] += n * f[m];
            }
            if (level instanceof ServerLevel sl) indicator.mark(sl);
            setChanged();
            return n;
        }

        @Override
        public long backPressure() {
            return io.github.muxue1230.mi.api.unit.Units.ATMOSPHERE_PA;
        }

        private boolean nextToWater() {
            if (level == null) return false;
            for (Direction d : Direction.values()) {
                if (d == Direction.UP) continue;
                if (level.getFluidState(worldPosition.relative(d)).is(FluidTags.WATER)) return true;
            }
            return false;
        }

        void tick(ServerLevel level) {
            indicator.update(level, worldPosition);
            boolean any = false;
            for (int m = 0; m < PollutionMath.MEDIA; m++) {
                long pts = pending[m] / 1000;
                if (pts > 0) {
                    pending[m] -= pts * 1000;
                    Pollution.get(level).emit(level, worldPosition, m, pts);
                    any = true;
                }
            }
            if (level.getGameTime() % 20 == 0) {
                lastSecond = thisSecond;
                thisSecond = 0;
            }
            if (any) setChanged();
        }

        // ---- 界面 ----

        /** 现在排向哪里：0 大气、1 水体、2 土壤。 */
        public int target() {
            return kind() == Kind.CHIMNEY ? PollutionMath.AIR : nextToWater() ? PollutionMath.WATER : PollutionMath.SOIL;
        }

        public boolean enabled() {
            return enabled;
        }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            String[] media = {"air", "water", "soil"};
            int t = target();
            out.value(Component.translatable("mi.gui.env.status"), Component.translatable(enabled ? "mi.gui.env.running" : "mi.gui.env.disabled"));
            out.value(Component.translatable("mi.gui.env.flow"), String.format(java.util.Locale.ROOT, "%,d mB/s", lastSecond));
            out.value(Component.translatable("mi.gui.env.target"), Component.translatable("mi.gui.env." + media[t]));
            if (level instanceof ServerLevel sl) {
                EnvironmentMonitorBlock.pollutionBar(out, media[t], Pollution.get(sl).read(worldPosition, t));
            }
            out.line(Component.translatable(kind() == Kind.CHIMNEY ? "mi.gui.env.chimney_hint" : "mi.gui.env.outfall_hint"));
            out.button(1, Component.translatable(enabled ? "mi.gui.env.stop" : "mi.gui.env.start"));
            out.editor(0, label, false, Component.translatable("mi.gui.label_hint"));
        }

        @Override
        public boolean guiButton(net.minecraft.server.level.ServerPlayer player, int id) {
            if (id != 1) return false;
            enabled = !enabled;
            setChanged();
            return true;
        }

        @Override
        public boolean guiText(net.minecraft.server.level.ServerPlayer player, int id, String text) {
            if (id != 0) return false;
            setLabel(text);
            return true;
        }

        // ---- 信息网络 ----
        @Override
        public String label() {
            return label;
        }

        @Override
        public void setLabel(String l) {
            label = l == null ? "" : l.trim();
            setChanged();
            DataNetwork.changed();
        }

        @Override
        public double readControl(String field) {
            return switch (field) {
                case "", "FLOW" -> lastSecond;
                case "RUN", "ON" -> enabled ? 1 : 0;
                default -> Double.NaN;
            };
        }

        @Override
        public boolean writeControl(String field, double value) {
            if (!field.equals("RUN") && !field.equals("ON")) return false;
            enabled = value != 0;
            setChanged();
            return true;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
            tag.putLongArray("pending", pending);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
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
            label = tag.getString("label");
            enabled = !tag.getBoolean("disabled");
            long[] p = tag.getLongArray("pending");
            for (int i = 0; i < Math.min(p.length, pending.length); i++) pending[i] = p[i];
        }
    }
}
