package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.port.FluidEndpoint;
import io.github.muxue1230.mi.logistics.pipe.FluidNetworks;
import io.github.muxue1230.mi.logistics.pipe.PipeBlock;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.machines.MiPower;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

/**
 * 水泵（单方块）：贴着水源方块，吃 LV 电，额定 4 kW → 1000 mB/s 冷水（1 mB = 4 J），
 * 默认供水不消耗水源方块。普通水泵还可在现场授权矿坑排水，按整桶向相邻流体进料口排水。
 * 海水泵是同一种泵：只在海洋、海滩群系里工作，抽出的是海水（制盐水、镁的原料）。
 * 所在区块水体污染到中度及以上时停抽（主规格 8.9：污染的水不能当工艺用水）。
 * <p>
 * 海水泵会长海生物附着：抽水时附着慢慢变厚，满 {@link #FOULING_MAX} 刻（约三个游戏日连续运转）时流量降到一半。
 * 拿刷子右键清理（算检修）。手持海晶取水格栅右键装一块格栅，之后不再附着（自动的解法），拆泵时格栅掉出来。
 */
public class WaterPumpBlock extends Block implements EntityBlock {
    public static final long RATED_POWER = 4_000;
    public static final long JOULES_PER_MB = 4;
    public static final long MB_PER_TICK = RATED_POWER / 20 / JOULES_PER_MB;
    public static final long BUFFER = 1_000;
    /** 海水泵附着到最厚要连续抽水的刻数；最厚时流量 ×0.5。 */
    public static final int FOULING_MAX = 72_000;

    private final boolean seawater;

    public WaterPumpBlock(Properties properties) {
        this(properties, false);
    }

    public WaterPumpBlock(Properties properties, boolean seawater) {
        super(properties);
        this.seawater = seawater;
        registerDefaultState(stateDefinition.any().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED, false));
    }

    @Override
    public void animateTick(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (!state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) || !io.github.muxue1230.mi.core.config.MiClientConfig.smallParticles(random)) return;
        for (int i = 0; i < 3; i++) level.addParticle(net.minecraft.core.particles.ParticleTypes.SPLASH, pos.getX() + random.nextDouble(),
                pos.getY() + 1.0, pos.getZ() + random.nextDouble(), 0, 0.1, 0);
        io.github.muxue1230.mi.machines.effect.MachineEffects.ambientSound(level, pos, random, io.github.muxue1230.mi.core.registry.MiSounds.PUMP.get(), 0.6f);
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

    /** 拆泵时装着的海晶格栅掉出来。 */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof PumpBlockEntity p && p.screened) {
            Block.popResource(level, pos, new net.minecraft.world.item.ItemStack(io.github.muxue1230.mi.machines.MiBlocks.INTAKE_SCREEN.get()));
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PumpBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof PumpBlockEntity p) p.tick(sl);
        };
    }

    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                                  net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand,
                                                                  net.minecraft.world.phys.BlockHitResult hit) {
        if (io.github.muxue1230.mi.machines.control.DataLabels.nameTag(stack, level, pos, player)) {
            return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (seawater && level.getBlockEntity(pos) instanceof PumpBlockEntity p) {
            if (stack.is(net.minecraft.world.item.Items.BRUSH)) {
                if (!level.isClientSide) {
                    int pct = (int) Math.round(p.fouling() * 100);
                    p.clean();
                    stack.hurtAndBreak(1, player, net.minecraft.world.entity.LivingEntity.getSlotForHand(hand));
                    player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.seawater_pump.cleaned", pct), true);
                }
                return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            if (stack.is(io.github.muxue1230.mi.machines.MiBlocks.INTAKE_SCREEN.get().asItem())) {
                if (!level.isClientSide) {
                    if (p.installScreen()) {
                        stack.consume(1, player);
                        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.seawater_pump.screen_installed"), true);
                    } else {
                        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("mi.seawater_pump.screen_present"), true);
                    }
                }
                return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    public static class PumpBlockEntity extends BlockEntity implements EnergyEndpoint, FluidEndpoint, io.github.muxue1230.mi.core.gui.GuiDevice,
            io.github.muxue1230.mi.api.control.ControlPoint, io.github.muxue1230.mi.machines.anim.Spinning, io.github.muxue1230.mi.core.config.MiConfigurable {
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

        /** 信息网络：标签、启停、泵速（0–100 %）。 */
        private String label = "";
        private boolean enabled = true;
        private int speed = 100;
        private final PitDrain drain = new PitDrain();

        int activeSpeed() { return enabled ? speed : 0; }

        @Override
        public String label() {
            return label;
        }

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
                case "SPEED" -> speed;
                case "WATER" -> water;
                case "FOULING" -> Math.round(fouling() * 100);
                case "SCREEN" -> screened ? 1 : 0;
                default -> seawater() ? Double.NaN : drain.read(field);
            };
        }

        @Override
        public boolean writeControl(String field, double value) {
            switch (field) {
                case "RUN", "ON" -> {
                    if (value != 0 && !drain.allowed()) return false;
                    enabled = value != 0;
                }
                case "SPEED" -> speed = (int) Math.max(0, Math.min(100, Math.round(value)));
                default -> {
                    return false;
                }
            }
            setChanged();
            return true;
        }

        @Override
        public boolean guiButton(net.minecraft.server.level.ServerPlayer player, int id) {
            if (seawater() || level != player.level()) return false;
            if (id == 5 && drain.selected() && drain.allowed()) return writeControl("RUN", enabled ? 0 : 1);
            if (!drain.configure(player, worldPosition, id)) return false;
            enabled = !drain.selected();
            setChanged();
            return true;
        }

        @Override
        public boolean guiText(net.minecraft.server.level.ServerPlayer player, int id, String text) {
            if (id != 1) return false;
            setLabel(text);
            return true;
        }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            out.fluid(net.minecraft.network.chat.Component.translatable("mi.gui.buffer"), fluid(), water, BUFFER,
                    io.github.muxue1230.mi.api.unit.Temperature.AMBIENT, 0);
            out.bar(net.minecraft.network.chat.Component.translatable("mi.gui.electric"), (double) electric.stored() / electric.capacity(), 0xFFE8C43A,
                    net.minecraft.network.chat.Component.literal(electric.stored() + " / " + electric.capacity() + " J"));
            if (seawater()) {
                out.bar(net.minecraft.network.chat.Component.translatable("mi.gui.fouling"), fouling(), 0xFF3FA36B,
                        screened ? net.minecraft.network.chat.Component.translatable("mi.seawater_pump.screened")
                                : net.minecraft.network.chat.Component.literal(Math.round(fouling() * 100) + " %"));
            }
            if (!seawater()) drain.writeGui(out.reserveHeight(128), enabled);
            out.editor(1, label, false, net.minecraft.network.chat.Component.translatable("mi.gui.label_hint"));
        }

        private final EnergyBuffer electric = new EnergyBuffer(EnergyMedium.ELECTRIC, VoltageTier.LV, RATED_POWER, RATED_POWER, RATED_POWER);
        private long water;
        /** 海水泵：附着刻数（0..FOULING_MAX）、是否装了海晶格栅。 */
        private int foulTicks;
        private boolean screened;

        /** 附着厚度 0..1。 */
        public double fouling() {
            return (double) foulTicks / FOULING_MAX;
        }

        /** 附着带来的流量系数：1（干净）到 0.5（最厚）。 */
        public double flowFactor() {
            return 1.0 - 0.5 * fouling();
        }

        public boolean screened() {
            return screened;
        }

        /** 按连续抽水 ticks 刻推进附着（装了格栅的不附着）。 */
        public void foul(int ticks) {
            if (screened || !seawater()) return;
            foulTicks = (int) Math.min(FOULING_MAX, (long) foulTicks + ticks);
            setChanged();
        }

        /** 刷子清理：附着归零。 */
        public void clean() {
            foulTicks = 0;
            setChanged();
        }

        /** 装海晶格栅：清掉现有附着，之后不再附着。已经装了返回 false。 */
        public boolean installScreen() {
            if (screened) return false;
            screened = true;
            foulTicks = 0;
            setChanged();
            return true;
        }

        public PumpBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.PUMP_BLOCK_ENTITY.get(), pos, state);
        }

        // ---- 电 ----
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

        // ---- 水 ----
        @Override
        public TemperedFluid offer() {
            return water > 0 ? pumped(water) : TemperedFluid.EMPTY;
        }

        @Override
        public TemperedFluid take(long amount) {
            long n = Math.min(amount, water);
            water -= n;
            if (n > 0) setChanged();
            return n > 0 ? pumped(n) : TemperedFluid.EMPTY;
        }

        @Override
        public long receive(TemperedFluid fluid, boolean simulate) {
            return 0;
        }

        private boolean seawater() {
            return getBlockState().getBlock() instanceof WaterPumpBlock b && b.seawater;
        }

        private net.minecraft.world.level.material.Fluid fluid() {
            return seawater() ? io.github.muxue1230.mi.machines.MiFluids.SEAWATER.get() : Fluids.WATER;
        }

        /** 泵出的水：扬程约 3 bar。 */
        TemperedFluid pumped(long amount) {
            return new TemperedFluid(fluid(), amount, Temperature.AMBIENT, io.github.muxue1230.mi.api.unit.Units.bar(3),
                    TemperedFluid.DEFAULT_PURITY);
        }

        public long water() {
            return water;
        }

        /** 区块水体污染到中度及以上：水变色，不能再当工艺用水抽（主规格 8.9）。 */
        public boolean waterPolluted(ServerLevel level) {
            return io.github.muxue1230.mi.core.config.MiServerConfig.pollutionEnabled
                    && io.github.muxue1230.mi.machines.env.Pollution.get(level).level(worldPosition,
                    io.github.muxue1230.mi.machines.env.PollutionMath.WATER) >= 2;
        }

        private boolean nextToWater(ServerLevel level) {
            if (waterPolluted(level)) return false;
            if (seawater()) {
                var biome = level.getBiome(worldPosition);
                if (!biome.is(net.minecraft.tags.BiomeTags.IS_OCEAN) && !biome.is(net.minecraft.tags.BiomeTags.IS_BEACH)) return false;
            }
            for (Direction d : Direction.values()) {
                var fs = level.getFluidState(worldPosition.relative(d));
                if (fs.is(FluidTags.WATER) && fs.isSource()) return true;
            }
            return false;
        }

        final io.github.muxue1230.mi.machines.effect.RunIndicator indicator = new io.github.muxue1230.mi.machines.effect.RunIndicator();

        void tick(ServerLevel level) {
            electric.resetTick();
            indicator.update(level, worldPosition);
            if (drain.selected()) {
                if (drain.tick(level, this, electric)) {
                    water = BUFFER;
                    indicator.mark(level);
                    setChanged();
                }
            } else if (enabled && water < BUFFER && nextToWater(level)) {
                long rate = MB_PER_TICK * speed / 100;
                if (seawater()) rate = Math.round(rate * flowFactor());
                long mb = Math.min(Math.min(rate, BUFFER - water), electric.stored() / JOULES_PER_MB);
                if (mb > 0) {
                    indicator.mark(level);
                    if (seawater()) foul(1);
                    electric.extract(mb * JOULES_PER_MB, false);
                    water += mb;
                    setChanged();
                }
            }
            if (water <= 0) return;
            for (Direction d : Direction.values()) {
                if (water <= 0) break;
                BlockPos n = worldPosition.relative(d);
                if (!level.isLoaded(n)) continue;
                if (level.getBlockEntity(n) instanceof FluidPortBlockEntity port) {
                    long got = port.fillExternal(pumped(water), false);
                    water -= got;
                    if (got > 0) setChanged();
                } else if (level.getBlockState(n).getBlock() instanceof PipeBlock) {
                    FluidNetworks.get(level).activate(n);
                }
            }
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            electric.save(tag);
            if (!seawater()) drain.save(tag, false);
            tag.putLong("water", water);
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
            tag.putInt("speed", speed);
            if (foulTicks > 0) tag.putInt("fouling", foulTicks);
            if (screened) tag.putBoolean("screened", true);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            // 排水现场许可、计数、格栅、流体、能量及附着均不复制。
            if (!seawater()) drain.save(tag, true);
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
            tag.putInt("speed", speed);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (tag.contains("label")) setLabel(tag.getString("label"));
            if (!seawater()) drain.load(tag, true);
            enabled = drain.allowed() && !tag.getBoolean("disabled");
            if (tag.contains("speed")) speed = Math.clamp(tag.getInt("speed"), 0, 100);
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
            water = Math.clamp(tag.getLong("water"), 0L, BUFFER);
            if (!seawater()) drain.load(tag, false);
            label = tag.getString("label");
            enabled = drain.allowed() && !tag.getBoolean("disabled");
            speed = tag.contains("speed") ? Math.clamp(tag.getInt("speed"), 0, 100) : 100;
            foulTicks = Math.max(0, Math.min(FOULING_MAX, tag.getInt("fouling")));
            screened = tag.getBoolean("screened");
        }
    }
}
