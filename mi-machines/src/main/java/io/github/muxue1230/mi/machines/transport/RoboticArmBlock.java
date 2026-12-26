package io.github.muxue1230.mi.machines.transport;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.energy.EnergyBuffer;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.control.DataLabels;
import io.github.muxue1230.mi.machines.effect.MachineEffects;
import io.github.muxue1230.mi.machines.power.EnergyEndpoint;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.Transfer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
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

import java.util.function.Predicate;

/**
 * 机械臂（主规格 5.3 MVP）：吃 LV 电，从背后的容器（或传送带）抓一叠（最多 16 个）放到正面的传送带、漏斗或设施进料口
 * （往箱子里放要经过漏斗）。
 * 每 10 tick 动作一次，每次 500 J（约 1 kW）。手持物品右键设过滤，潜行空手右键清除；红石信号让它暂停。
 */
public class RoboticArmBlock extends Block implements EntityBlock {
    public static final int PERIOD = 10;
    public static final long JOULES_PER_MOVE = 500;
    public static final int MAX_MOVE = 16;

    public RoboticArmBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING);
    }

    /** 正面（放东西的一面）朝玩家看的方向。 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, ctx.getHorizontalDirection());
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ArmBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return (l, pos, s, be) -> {
                if (be instanceof ArmBlockEntity a && a.animTick < PERIOD) {
                    // Reuse the existing successful-move animation packet.
                    // Ignore repeat updates and late chunk-load snapshots.
                    if (a.animTick <= 2 && a.heardSwing != a.swingAt && !a.held.isEmpty()) {
                        a.heardSwing = a.swingAt;
                        MachineEffects.armSwing(l, pos);
                    }
                    a.animTick++;
                }
            };
        }
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof ArmBlockEntity a) a.tick(sl);
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (io.github.muxue1230.mi.machines.control.DataLabels.nameTag(stack, level, pos, player)) return ItemInteractionResult.sidedSuccess(level.isClientSide);
        if (stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ArmBlockEntity a) {
            a.setFilter(stack);
            player.displayClientMessage(Component.translatable("mi.filter.set", stack.getHoverName()), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ArmBlockEntity a) {
            if (player.isShiftKeyDown()) a.setFilter(ItemStack.EMPTY);
            player.displayClientMessage(Component.translatable("mi.robotic_arm.status",
                    a.filter.isEmpty() ? Component.translatable("mi.filter.any") : a.filter.getHoverName(), a.moved), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class ArmBlockEntity extends BlockEntity implements EnergyEndpoint, io.github.muxue1230.mi.core.gui.GuiDevice,
            io.github.muxue1230.mi.api.control.ControlPoint, io.github.muxue1230.mi.core.config.MiConfigurable {
        /** 信息网络：标签与启停（PLC 写 .run）。 */
        String label = "";
        boolean enabled = true;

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
                case "COUNT" -> moved;
                case "FILTER" -> io.github.muxue1230.mi.machines.control.DataLabels.filterId(filter);
                default -> Double.NaN;
            };
        }

        @Override
        public boolean writeControl(String field, double value) {
            if ("FILTER".equals(field)) {
                setFilter(io.github.muxue1230.mi.machines.control.DataLabels.filterStack(value));
                return true;
            }
            if (!io.github.muxue1230.mi.machines.control.DataLabels.isRun(field)) return false;
            if ((value != 0) != enabled) {
                enabled = value != 0;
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

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            out.value(Component.translatable("mi.gui.filter"), filter.isEmpty() ? Component.translatable("mi.filter.any") : filter.getHoverName());
            out.value(Component.translatable("mi.gui.moved"), Long.toString(moved));
            out.bar(Component.translatable("mi.gui.electric"), (double) electric.stored() / electric.capacity(), 0xFFE8C43A,
                    Component.literal(electric.stored() + " / " + electric.capacity() + " J"));
            out.button(0, Component.translatable("mi.gui.filter_from_cursor"));
            out.editor(1, label, false, Component.translatable("mi.gui.label_hint"));
        }

        @Override
        public boolean guiButton(net.minecraft.server.level.ServerPlayer player, int id) {
            if (id != 0) return false;
            setFilter(player.containerMenu.getCarried());
            return true;
        }

        private final EnergyBuffer electric = new EnergyBuffer(EnergyMedium.ELECTRIC, VoltageTier.LV, 2_000, 2_000, 2_000);
        ItemStack filter = ItemStack.EMPTY;
        long moved;
        /** 最近一次搬运的物品与开始时刻（只同步给客户端画挥臂动画）。 */
        ItemStack held = ItemStack.EMPTY;
        long swingAt = Long.MIN_VALUE / 2;
        private long heardSwing = swingAt;
        /** 客户端：挥臂动画已进行的 tick 数（≥ PERIOD 表示待命）。 */
        int animTick = PERIOD;
        /** 开着盖的容器与合盖时刻（不存盘：重进世界时箱子本来就是合着的）。 */
        private final java.util.List<BlockPos> lids = new java.util.ArrayList<>();
        private long lidCloseAt;

        public ArmBlockEntity(BlockPos pos, BlockState state) {
            super(MiTransport.ARM_BLOCK_ENTITY.get(), pos, state);
        }

        public void setFilter(ItemStack s) {
            filter = s.copyWithCount(1);
            setChanged();
        }

        /** 累计搬运的物品数。 */
        public long moved() {
            return moved;
        }

        // ---- 电 ----
        @Override public EnergyMedium medium() { return EnergyMedium.ELECTRIC; }
        @Override public VoltageTier tier() { return VoltageTier.LV; }
        @Override public io.github.muxue1230.mi.api.energy.CurrentType currentType() { return io.github.muxue1230.mi.api.energy.CurrentType.AC; }
        @Override public boolean isProducer() { return false; }
        @Override public long available() { return 0; }
        @Override public long extract(long joules) { return 0; }
        @Override public long demand() { return electric.capacity() - electric.stored(); }
        @Override public long ratedPower() { return 1_000; }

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

        void tick(ServerLevel level) {
            if (lidCloseAt != 0 && level.getGameTime() >= lidCloseAt) {
                for (BlockPos p : lids) ContainerLids.close(level, p);
                lids.clear();
                lidCloseAt = 0;
            }
            if ((level.getGameTime() + worldPosition.asLong()) % PERIOD != 0) return;
            electric.resetTick();
            if (electric.stored() < JOULES_PER_MOVE || level.hasNeighborSignal(worldPosition)) return;
            if (!enabled) return;
            Direction front = getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
            BlockPos from = worldPosition.relative(front.getOpposite());
            BlockPos to = worldPosition.relative(front);
            Predicate<ItemStack> f = filter.isEmpty() ? s -> true : s -> ItemStack.isSameItemSameComponents(s, filter);
            ItemStack peek = take(level, from, front, f, MAX_MOVE, true);
            if (peek.isEmpty()) return;
            int fits = peek.getCount() - put(level, to, front, peek, true).getCount();
            if (fits <= 0) return;
            ItemStack got = take(level, from, front, s -> ItemStack.isSameItemSameComponents(s, peek), fits, false);
            ItemStack left = put(level, to, front, got, false);
            int returned = left.getCount();
            if (!left.isEmpty()) { // 放不下的退回原处（退货不受「进箱要走漏斗」限制）
                left = level.getBlockEntity(from) instanceof ConveyorBlock.ConveyorBlockEntity c ? c.insert(left, null, false)
                        : MiPlatform.get().transfer().insertItem(level, from, front, left, false);
                if (!left.isEmpty()) net.minecraft.world.Containers.dropItemStack(level, from.getX() + 0.5, from.getY() + 1, from.getZ() + 0.5, left);
            }
            electric.extract(JOULES_PER_MOVE, false);
            // 伸进箱子、木桶、潜影盒时开盖，挥臂结束后合上
            for (BlockPos p : new BlockPos[]{from, to}) {
                if (p.equals(from) && !lids.contains(p) && ContainerLids.open(level, p)) lids.add(p.immutable());
            }
            if (!lids.isEmpty()) lidCloseAt = level.getGameTime() + PERIOD - 1;
            moved += got.getCount() - returned;
            held = got.copyWithCount(1);
            swingAt = level.getGameTime();
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        private static ItemStack take(ServerLevel level, BlockPos pos, Direction front, Predicate<ItemStack> f, int max, boolean simulate) {
            if (level.getBlockEntity(pos) instanceof ConveyorBlock.ConveyorBlockEntity c) {
                return f.test(c.stack()) ? c.extract(max, simulate) : ItemStack.EMPTY;
            }
            Transfer t = MiPlatform.get().transfer();
            return t.extractItem(level, pos, front, f, max, simulate);
        }

        private static ItemStack put(ServerLevel level, BlockPos pos, Direction front, ItemStack s, boolean simulate) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof ConveyorBlock.ConveyorBlockEntity c) return c.insert(s, null, simulate);
            // 往箱子里放要经过漏斗（漏斗正面朝着机械臂）；设施的进料口直接放
            if (be instanceof FunnelBlock.FunnelBlockEntity f) return f.facing() == front ? f.accept(level, s, simulate) : s;
            if (be instanceof io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity
                    || be instanceof io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity) {
                return MiPlatform.get().transfer().insertItem(level, pos, front.getOpposite(), s, simulate);
            }
            return s;
        }

        /** 客户端渲染用：最近搬运的物品。 */
        public ItemStack held() {
            return held;
        }

        /** 客户端渲染用：挥臂动画已进行的 tick 数（≥ {@link #PERIOD} 表示待命）。 */
        public int animTick() {
            return animTick;
        }

        /** 客户端：从头播放一次挥臂（演示场景用）。 */
        public void playSwing(ItemStack item) {
            held = item.copyWithCount(1);
            animTick = 0;
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = new CompoundTag();
            tag.putLong("swing", swingAt);
            if (!held.isEmpty()) tag.put("held", held.save(registries));
            return tag;
        }

        @Override
        public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            electric.save(tag);
            if (!filter.isEmpty()) tag.put("filter", filter.save(registries));
            tag.putLong("moved", moved);
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            DataLabels.writeFilter(tag, filter);
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            filter = DataLabels.readFilter(tag);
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
            filter = tag.contains("filter", Tag.TAG_COMPOUND) ? ItemStack.parseOptional(registries, tag.getCompound("filter")) : ItemStack.EMPTY;
            label = tag.getString("label");
            enabled = !tag.getBoolean("disabled");
            moved = tag.getLong("moved");
            if (tag.contains("swing")) {
                // 只在发给客户端的更新包里
                swingAt = tag.getLong("swing");
                held = tag.contains("held", Tag.TAG_COMPOUND) ? ItemStack.parseOptional(registries, tag.getCompound("held")) : ItemStack.EMPTY;
                long ago = level == null ? PERIOD : level.getGameTime() - swingAt;
                animTick = (int) Math.max(0, Math.min(PERIOD, ago));
            }
        }
    }
}
