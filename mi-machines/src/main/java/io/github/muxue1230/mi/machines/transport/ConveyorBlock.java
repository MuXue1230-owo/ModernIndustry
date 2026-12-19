package io.github.muxue1230.mi.machines.transport;

import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.control.DataLabels;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 传送带（主规格 5.3 MVP）：每格一次载一叠（最多 16 个），8 tick 走一格（2.5 格/秒），
 * 送进前方的传送带或容器（物品口、箱子……）；前方是空气就掉在地上。空的传送带每 10 tick 捡一次落在上面的掉落物。
 * 分拣器（{@link #sorter}）多一格过滤：和过滤物品相同的走左手边，其余直行。
 * 三档速度：普通 8 tick 一格（2.5 格/秒）、快速 4 tick（5 格/秒）、极速 2 tick（10 格/秒），见 {@link #ticksPerBlock()}。
 */
public class ConveyorBlock extends Block implements EntityBlock {
    public static final int TICKS_PER_BLOCK = 8;
    public static final int MAX_STACK = 16;
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 4, 16);

    private final boolean sorter;
    private final int ticksPerBlock;

    public ConveyorBlock(Properties properties, boolean sorter) {
        this(properties, sorter, TICKS_PER_BLOCK);
    }

    /** @param ticksPerBlock 走一格要几 tick（普通 8、快速 4、极速 2） */
    public ConveyorBlock(Properties properties, boolean sorter, int ticksPerBlock) {
        super(properties);
        this.sorter = sorter;
        this.ticksPerBlock = Math.max(1, ticksPerBlock);
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
    }

    public boolean isSorter() {
        return sorter;
    }

    /** 走一格要几 tick。 */
    public int ticksPerBlock() {
        return ticksPerBlock;
    }

    /** 这个方块（传送带或分拣器）走一格要几 tick；不是传送带时按普通档。 */
    public static int ticksPerBlock(BlockState state) {
        return state.getBlock() instanceof ConveyorBlock c ? c.ticksPerBlock : TICKS_PER_BLOCK;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, ctx.getHorizontalDirection());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return sorter ? super.getShape(state, level, pos, ctx) : SHAPE;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ConveyorBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            // 客户端只推进进度，用来画物品在带上移动（物品和进度的起点由服务端同步）
            return (l, pos, s, be) -> {
                if (be instanceof ConveyorBlockEntity c && !c.stack.isEmpty() && c.progress < ticksPerBlock) c.progress++;
            };
        }
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof ConveyorBlockEntity c) c.tick(sl);
        };
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!newState.is(state.getBlock()) && level.getBlockEntity(pos) instanceof ConveyorBlockEntity c && !c.stack.isEmpty()) {
            Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, c.stack);
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    /** 分拣器：手持物品右键设过滤，潜行空手右键清除。 */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (io.github.muxue1230.mi.machines.control.DataLabels.nameTag(stack, level, pos, player)) return ItemInteractionResult.sidedSuccess(level.isClientSide);
        if (!sorter || stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ConveyorBlockEntity c) {
            c.setFilter(stack);
            player.displayClientMessage(Component.translatable("mi.filter.set", stack.getHoverName()), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!sorter) return InteractionResult.PASS;
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof ConveyorBlockEntity c) {
            if (player.isShiftKeyDown()) c.setFilter(ItemStack.EMPTY);
            player.displayClientMessage(c.filter.isEmpty() ? Component.translatable("mi.filter.none")
                    : Component.translatable("mi.filter.set", c.filter.getHoverName()), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class ConveyorBlockEntity extends BlockEntity implements io.github.muxue1230.mi.core.gui.GuiDevice,
            io.github.muxue1230.mi.api.control.ControlPoint, io.github.muxue1230.mi.core.config.MiConfigurable {
        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            out.value(Component.translatable("mi.gui.filter"), filter.isEmpty() ? Component.translatable("mi.filter.none") : filter.getHoverName());
            out.value(Component.translatable("mi.gui.carrying"), stack.isEmpty() ? Component.translatable("mi.gui.empty") : stack.getHoverName());
            out.value(Component.translatable("mi.gui.moved"), Long.toString(passed));
            out.button(0, Component.translatable("mi.gui.filter_from_cursor"));
            out.editor(1, label, false, Component.translatable("mi.gui.label_hint"));
        }

        @Override
        public boolean guiButton(net.minecraft.server.level.ServerPlayer player, int id) {
            if (id != 0) return false;
            setFilter(player.containerMenu.getCarried());
            return true;
        }

        @Override
        public boolean guiText(net.minecraft.server.level.ServerPlayer player, int id, String text) {
            if (id != 1) return false;
            setLabel(text);
            return true;
        }

        ItemStack stack = ItemStack.EMPTY;
        int progress;
        ItemStack filter = ItemStack.EMPTY;
        /** 信息网络：标签、启停、分拣规则（0 按过滤 / 1 全部直行 / 2 全部分到左边）、累计送出件数。 */
        String label = "";
        boolean enabled = true;
        int divert;
        long passed;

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
                case "COUNT" -> passed;
                case "ITEMS" -> stack.getCount();
                case "SPEED" -> 20.0 / ticksPerBlock();
                case "DIVERT" -> divert;
                case "FILTER" -> io.github.muxue1230.mi.machines.control.DataLabels.filterId(filter);
                default -> Double.NaN;
            };
        }

        @Override
        public boolean writeControl(String field, double value) {
            switch (field) {
                case "RUN", "ON" -> {
                    boolean on = value != 0;
                    if (on != enabled) {
                        enabled = on;
                        setChanged();
                    }
                }
                case "DIVERT" -> {
                    int d = (int) Math.max(0, Math.min(2, Math.round(value)));
                    if (d != divert) {
                        divert = d;
                        setChanged();
                    }
                }
                case "FILTER" -> setFilter(io.github.muxue1230.mi.machines.control.DataLabels.filterStack(value));
                default -> {
                    return false;
                }
            }
            return true;
        }

        public ConveyorBlockEntity(BlockPos pos, BlockState state) {
            super(MiTransport.CONVEYOR_BLOCK_ENTITY.get(), pos, state);
        }

        public Direction facing() {
            return getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);
        }

        public ItemStack stack() {
            return stack;
        }

        public void setFilter(ItemStack s) {
            filter = s.copyWithCount(1);
            sync();
        }

        /** 带上的物品变了：存盘并同步给客户端画出来。 */
        private void sync() {
            setChanged();
            if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }

        /** 客户端渲染用：本格的进度 0–{@link #ticksPerBlock()}。 */
        public int progress() {
            return progress;
        }

        /** 走一格要几 tick（按方块的速度档）。 */
        public int ticksPerBlock() {
            return ConveyorBlock.ticksPerBlock(getBlockState());
        }

        /** 客户端渲染用：这件物品要去的方向。 */
        public Direction outletFor(ItemStack s) {
            return outlet(s);
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            return saveCustomOnly(registries);
        }

        @Override
        public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }

        public ItemStack filter() {
            return filter;
        }

        /**
         * 放上传送带。不接受从正前方（出口）送来的物品。
         * @param from 物品从哪一面进来（null = 不限）
         * @return 没放上去的部分
         */
        public ItemStack insert(ItemStack in, @Nullable Direction from, boolean simulate) {
            if (in.isEmpty() || from == facing()) return in;
            int room;
            if (stack.isEmpty()) room = MAX_STACK;
            else if (ItemStack.isSameItemSameComponents(stack, in)) room = Math.min(MAX_STACK, stack.getMaxStackSize()) - stack.getCount();
            else return in;
            int n = Math.min(room, Math.min(in.getCount(), in.getMaxStackSize()));
            if (n <= 0) return in;
            if (!simulate) {
                if (stack.isEmpty()) {
                    stack = in.copyWithCount(n);
                    progress = 0;
                } else {
                    stack.grow(n);
                }
                sync();
            }
            ItemStack left = in.copy();
            left.shrink(n);
            return left;
        }

        /** 取出（漏斗、机械臂从传送带上拿东西）。 */
        public ItemStack extract(int max, boolean simulate) {
            if (stack.isEmpty() || max <= 0) return ItemStack.EMPTY;
            int n = Math.min(max, stack.getCount());
            ItemStack out = stack.copyWithCount(n);
            if (!simulate) {
                stack.shrink(n);
                if (stack.isEmpty()) stack = ItemStack.EMPTY;
                sync();
            }
            return out;
        }

        /** 这件物品要去的方向（分拣器按过滤分流）。 */
        Direction outlet(ItemStack s) {
            Direction f = facing();
            ConveyorBlock b = (ConveyorBlock) getBlockState().getBlock();
            if (b.sorter && divert == 2) return f.getCounterClockWise();
            if (b.sorter && divert == 0 && !filter.isEmpty() && ItemStack.isSameItemSameComponents(filter, s)) return f.getCounterClockWise();
            return f;
        }

        void tick(ServerLevel level) {
            if (!enabled) return;
            if (stack.isEmpty()) {
                if ((level.getGameTime() + worldPosition.asLong()) % 10 == 0) pickUp(level);
                return;
            }
            if (progress < ticksPerBlock()) {
                progress++;
                return;
            }
            Direction out = outlet(stack);
            BlockPos target = worldPosition.relative(out);
            ItemStack left;
            if (level.getBlockEntity(target) instanceof ConveyorBlockEntity next) {
                left = next.insert(stack, out.getOpposite(), false);
            } else if (level.getBlockEntity(target) instanceof FunnelBlock.FunnelBlockEntity funnel) {
                // 漏斗正面对着传送带才收货（侧面撞上就堵着）
                left = funnel.facing() == out ? funnel.accept(level, stack, false) : stack;
            } else if (level.getBlockState(target).isAir()) {
                ItemEntity e = new ItemEntity(level, target.getX() + 0.5, target.getY() + 0.2, target.getZ() + 0.5, stack.copy());
                e.setDeltaMovement(out.getStepX() * 0.1, 0, out.getStepZ() * 0.1);
                level.addFreshEntity(e);
                left = ItemStack.EMPTY;
            } else if (level.getBlockEntity(target) instanceof io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity
                    || level.getBlockEntity(target) instanceof io.github.muxue1230.mi.machines.port.MaintenancePortBlockEntity) {
                // 设施的进料口与维护口直接收货；箱子等普通容器要经过漏斗
                left = MiPlatform.get().transfer().insertItem(level, target, out.getOpposite(), stack, false);
            } else {
                left = stack;
            }
            if (left.getCount() != stack.getCount()) {
                passed += stack.getCount() - left.getCount();
                stack = left.isEmpty() ? ItemStack.EMPTY : left;
                if (stack.isEmpty()) progress = 0;
                sync();
            }
        }

        private void pickUp(ServerLevel level) {
            List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(worldPosition).setMaxY(worldPosition.getY() + 0.75), e -> e.isAlive() && !e.hasPickUpDelay());
            for (ItemEntity e : items) {
                ItemStack left = insert(e.getItem(), null, false);
                if (left.isEmpty()) e.discard();
                else e.setItem(left);
                if (!stack.isEmpty()) return;
            }
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (!stack.isEmpty()) tag.put("stack", stack.save(registries));
            if (!filter.isEmpty()) tag.put("filter", filter.save(registries));
            tag.putInt("progress", progress);
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
            if (divert != 0) tag.putInt("divert", divert);
            tag.putLong("passed", passed);
        }

        @Override
        public void writeConfig(CompoundTag tag, HolderLookup.Provider registries) {
            // 仅导出过滤物品 ID 与控制配置，严禁导出传送带上的 stack！
            DataLabels.writeFilter(tag, filter);
            if (!label.isEmpty()) tag.putString("label", label);
            if (!enabled) tag.putBoolean("disabled", true);
            if (divert != 0) tag.putInt("divert", divert);
        }

        @Override
        public void readConfig(CompoundTag tag, HolderLookup.Provider registries) {
            filter = DataLabels.readFilter(tag);
            if (tag.contains("label")) setLabel(tag.getString("label"));
            enabled = !tag.getBoolean("disabled");
            writeControl("DIVERT", tag.getInt("divert"));
            sync();
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (tag.getBoolean(io.github.muxue1230.mi.core.config.MiConfigurable.CONFIG_ONLY_KEY)) {
                readConfig(tag, registries);
                return;
            }
            stack = tag.contains("stack", Tag.TAG_COMPOUND) ? ItemStack.parseOptional(registries, tag.getCompound("stack")) : ItemStack.EMPTY;
            filter = tag.contains("filter", Tag.TAG_COMPOUND) ? ItemStack.parseOptional(registries, tag.getCompound("filter")) : ItemStack.EMPTY;
            progress = tag.getInt("progress");
            label = tag.getString("label");
            enabled = !tag.getBoolean("disabled");
            divert = tag.getInt("divert");
            passed = tag.getLong("passed");
        }
    }
}
