package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.multiblock.MiMultiblock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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
 * 齿轮箱（主规格 4.3）：输入面（背面）接一张传动轴网络，输出面（正面，朝向 facing）接另一张，
 * 按变速比改变转速，功率守恒、效率 97%。手持扳手右键切换变速比 ×2 → ×4 → ×1/2 → ×1/4。
 */
public class GearboxBlock extends ServiceBlock implements EntityBlock {
    public static final double[] RATIOS = {2, 4, 0.5, 0.25};
    public static final double EFFICIENCY = 0.97;
    public static final long CAPACITY = 20_000;
    /** 输出轴最大扭矩 N·m：超过则输出网络堵转。 */
    public static final double MAX_OUTPUT_TORQUE = 2_000;

    public GearboxBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.FACING);
    }

    /** 输出面朝向玩家点的那一面的反方向：顺着放置方向传动。 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(BlockStateProperties.FACING, ctx.getNearestLookingDirection());
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GearboxBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof GearboxBlockEntity g) g.tick(sl);
        };
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(state.getBlock())) io.github.muxue1230.mi.machines.control.DataNetwork.changed();
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!newState.is(state.getBlock())) io.github.muxue1230.mi.machines.control.DataNetwork.changed();
        super.onRemove(state, level, pos, newState, moving);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (io.github.muxue1230.mi.machines.control.DataLabels.nameTag(stack, level, pos, player)) {
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!stack.is(MiMultiblock.WRENCH.get())) return super.useItemOn(stack, state, level, pos, player, hand, hit);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof GearboxBlockEntity g) {
            g.cycle();
            player.displayClientMessage(Component.translatable("mi.gearbox.ratio", g.ratioText()), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof GearboxBlockEntity g) {
            player.displayClientMessage(Component.translatable(getDescriptionId()).append(String.format(Locale.ROOT,
                    ": %s, %.0f → %.0f rpm", g.ratioText(), g.inputRpm(sl(level)), g.outputRpm(sl(level)))), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static ServerLevel sl(Level level) {
        return (ServerLevel) level;
    }

    public static class GearboxBlockEntity extends ServiceEntity implements EnergyEndpoints.Sided,
            io.github.muxue1230.mi.machines.anim.Spinning, io.github.muxue1230.mi.api.control.ControlPoint, io.github.muxue1230.mi.core.config.MiConfigurable {
        private String label = "";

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
                case "", "RATIO" -> ratioIndex;
                case "FACTOR" -> ratio();
                case "EFFICIENCY" -> efficiency();
                case "MAX_TORQUE" -> output.maxTorque();
                case "PART_TEMP" -> service.temperature(now());
                case "PART_LIFE" -> service.remaining();
                case "INPUT_RPM" -> level instanceof ServerLevel sl ? inputRpm(sl) : 0;
                case "OUTPUT_RPM", "RPM" -> level instanceof ServerLevel sl ? outputRpm(sl) : 0;
                default -> Double.NaN;
            };
        }

        @Override
        public boolean writeControl(String field, double value) {
            if (!"RATIO".equals(field)) return false;
            int idx = (int) Math.clamp(Math.round(value), 0, RATIOS.length - 1);
            if (idx != ratioIndex) {
                ratioIndex = idx;
                setChanged();
            }
            return true;
        }

        @Override
        public boolean guiText(net.minecraft.server.level.ServerPlayer player, int id, String text) {
            if (id != 1) return false;
            setLabel(text);
            return true;
        }
        /** 动画：第 0 组是输入轴，第 1 组是输出轴（输入转速 × 变速比）。 */
        private final io.github.muxue1230.mi.machines.anim.Spin spinIn = new io.github.muxue1230.mi.machines.anim.Spin(), spinOut = new io.github.muxue1230.mi.machines.anim.Spin();
        private float animIn, animRatio = 1, sentIn, sentRatio;

        @Override public io.github.muxue1230.mi.machines.anim.Spin spin() { return spinIn; }
        @Override public io.github.muxue1230.mi.machines.anim.Spin spin(int group) { return group == 1 ? spinOut : spinIn; }
        @Override public float animRpm() { return animIn; }
        @Override public float animRpm(int group) { return group == 1 ? animIn * animRatio : animIn; }

        private CompoundTag animTag() {
            CompoundTag t = io.github.muxue1230.mi.machines.anim.Spin.syncTag(sentIn);
            t.putFloat(io.github.muxue1230.mi.machines.anim.Spin.SYNC_KEY + "_ratio", sentRatio);
            return t;
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return animTag();
        }

        @Override
        public @Nullable net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            if (ServiceProfile.enabled()) out.tab(field("device"));
            ServerLevel sl = (ServerLevel) level;
            if (service.rating() != null) out.value(field("torque"), format("%.0f N·m", output.maxTorque()));
            out.value(Component.translatable("mi.gui.ratio"), ratioText());
            out.value(Component.translatable("mi.gui.input_rpm"), String.format(Locale.ROOT, "%.0f", inputRpm(sl)));
            out.value(Component.translatable("mi.gui.output_rpm"), String.format(Locale.ROOT, "%.0f", outputRpm(sl)));
            out.button(0, Component.translatable("mi.gui.next_ratio"));
            out.editor(1, label, false, Component.translatable("mi.gui.label_hint"));
            if (ServiceProfile.enabled()) {
                out.tab(field("service"));
                super.writeGui(out);
            }
        }

        @Override
        public boolean guiButton(net.minecraft.server.level.ServerPlayer player, int id) {
            if (id != 0) return false;
            cycle();
            return true;
        }

        private long stored;
        private double inRpm;
        private long lastInput = -100;
        private int ratioIndex;
        private double outLoad;
        private long outLoadAt = -100;

        private double efficiency() { return service.efficiency(EFFICIENCY, now()); }

        private final EnergyEndpoint input = new EnergyEndpoint() {
            @Override public EnergyMedium medium() { return EnergyMedium.MECHANICAL; }
            @Override public @Nullable VoltageTier tier() { return null; }
            @Override public boolean isProducer() { return false; }
            @Override public long available() { return 0; }
            @Override public long extract(long joules) { return 0; }
            @Override public long demand() { return service.unavailable(now()) ? 0 : CAPACITY - stored; }
            /** 输入轴的负载扭矩 = 输出负载 × 变速比 / 效率（升速比要更大的输入扭矩）。 */
            @Override public double loadTorque() {
                if (level == null || level.getGameTime() - outLoadAt > 40) return 0;
                return service.unavailable(now()) ? 0 : outLoad * ratio() / efficiency();
            }
            @Override public long accept(long joules, double rpm) {
                if (service.unavailable(now())) return 0;
                long n = Math.max(0, Math.min(joules, CAPACITY - stored));
                stored += n;
                if (rpm > 0) {
                    inRpm = rpm;
                    if (level != null) lastInput = level.getGameTime();
                }
                if (n > 0) setChanged();
                return n;
            }
        };

        private final EnergyEndpoint output = new EnergyEndpoint() {
            @Override public EnergyMedium medium() { return EnergyMedium.MECHANICAL; }
            @Override public @Nullable VoltageTier tier() { return null; }
            @Override public boolean isProducer() { return true; }
            @Override public long available() {
                if (service.unavailable(now())) return 0;
                return service.rating() == null ? (long) (stored * EFFICIENCY) : service.available(stored, efficiency());
            }
            @Override public long extract(long joules) {
                long n = Math.clamp(joules, 0, available());
                long cost = service.rating() == null ? (long) Math.ceil(n / EFFICIENCY)
                        : service.draw(now(), LineNetworks.SOLVE_INTERVAL / 20.0, n, efficiency());
                stored -= Math.min(stored, cost);
                if (n > 0) setChanged();
                return n;
            }
            @Override public double rpm() { return level instanceof ServerLevel s ? outputRpm(s) : 0; }
            @Override public double maxTorque() { return service.torque(MAX_OUTPUT_TORQUE, now()); }
            @Override public void onLoad(double torque) {
                outLoad = torque;
                if (level != null) outLoadAt = level.getGameTime();
            }
            @Override public long demand() { return 0; }
            @Override public long accept(long joules, double rpm) { return 0; }
        };

        public GearboxBlockEntity(BlockPos pos, BlockState state) {
            super(MiPower.GEARBOX_BLOCK_ENTITY.get(), pos, state);
        }

        private Direction facing() {
            return getBlockState().getValue(BlockStateProperties.FACING);
        }

        @Override
        public @Nullable EnergyEndpoint endpoint(EnergyMedium medium, Direction side) {
            if (!medium.equals(EnergyMedium.MECHANICAL)) return null;
            if (side == facing()) return output;
            if (side == facing().getOpposite()) return input;
            return null;
        }

        public double ratio() {
            return RATIOS[ratioIndex];
        }

        public void setRatio(double ratio) {
            for (int i = 0; i < RATIOS.length; i++) if (RATIOS[i] == ratio) ratioIndex = i;
            setChanged();
        }

        void cycle() {
            ratioIndex = (ratioIndex + 1) % RATIOS.length;
            setChanged();
        }

        String ratioText() {
            double r = ratio();
            return r >= 1 ? String.format(Locale.ROOT, "×%.0f", r) : String.format(Locale.ROOT, "×1/%.0f", 1 / r);
        }

        /** 输入转速：最近 2 秒内没有收到轴功就视为停转。 */
        public double inputRpm(ServerLevel level) {
            return level.getGameTime() - lastInput <= 40 && !service.unavailable(now()) ? inRpm : 0;
        }

        public double outputRpm(ServerLevel level) {
            return inputRpm(level) * ratio();
        }

        void tick(ServerLevel level) {
            if (level.getGameTime() % 10 == 0) {
                float in = (float) inputRpm(level), r = (float) ratio();
                if (io.github.muxue1230.mi.machines.anim.Spin.worthSending(sentIn, in) || r != sentRatio) {
                    sentIn = in;
                    sentRatio = r;
                    level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
                }
            }
            // 没存能量也要让输出网络求解：负载扭矩靠它传回输入侧，堵转才不会自己解开
            Direction f = facing();
            // 输出面直接贴着机械轴口：直接送；接着传动轴：让输出网络求解
            EnergyEndpoint direct = EnergyEndpoints.find(level, worldPosition.relative(f), EnergyMedium.MECHANICAL, f.getOpposite());
            if (stored > 0 && direct != null && !direct.isProducer()) {
                boolean fitted = service.rating() != null;
                if (fitted) output.onLoad(direct.loadTorque());
                if (!fitted || (outputRpm(level) > 0 && direct.loadTorque() <= output.maxTorque())) {
                    long n = direct.accept(Math.min(output.available(), direct.demand()), outputRpm(level));
                    if (n > 0) output.extract(n);
                }
            }
            LineNetworks.get(level).pump(worldPosition, EnergyMedium.MECHANICAL);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putLong("stored", stored);
            tag.putInt("ratio", ratioIndex);
            if (!label.isEmpty()) tag.putString("label", label);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putInt("ratio", ratioIndex);
            if (!label.isEmpty()) tag.putString("label", label);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            if (tag.contains("ratio")) ratioIndex = Math.floorMod(tag.getInt("ratio"), RATIOS.length);
            if (tag.contains("label")) setLabel(tag.getString("label"));
            setChanged();
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
                readConfig(tag, registries);
                return;
            }
            if (io.github.muxue1230.mi.machines.anim.Spin.isSync(tag)) {
                animIn = tag.getFloat(io.github.muxue1230.mi.machines.anim.Spin.SYNC_KEY);
                animRatio = tag.contains(io.github.muxue1230.mi.machines.anim.Spin.SYNC_KEY + "_ratio") ? tag.getFloat(io.github.muxue1230.mi.machines.anim.Spin.SYNC_KEY + "_ratio") : 1;
                return;
            }
            stored = tag.getLong("stored");
            ratioIndex = Math.floorMod(tag.getInt("ratio"), RATIOS.length);
            label = tag.getString("label");
        }
    }
}
