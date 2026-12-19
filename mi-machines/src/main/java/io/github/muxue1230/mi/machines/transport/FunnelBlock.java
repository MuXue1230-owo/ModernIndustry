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
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * 物流漏斗：贴在箱子（或任何容器）的一面上，是容器和传送带之间的出入口。
 * <ul>
 *   <li>出：每 8 tick 从背后的容器取一叠（最多 16 个）放到正面——传送带、别的容器，或者空地上（掉成物品，前一份没被捡走就等着）。</li>
 *   <li>进：正面的传送带朝漏斗送货时，漏斗把物品塞进背后的容器。</li>
 * </ul>
 * 传送带朝着漏斗走时只进不出。手持物品右键设过滤，潜行空手右键清除；红石信号让它停止往外送。
 */
public class FunnelBlock extends Block implements EntityBlock {
    public static final int PERIOD = 8;
    public static final int MAX_MOVE = 16;
    private static final VoxelShape[] SHAPES = new VoxelShape[6];

    static {
        for (Direction d : Direction.values()) {
            // FACING 指向背后的容器：贴着那一面的 3 像素底板 + 6 像素喇叭口
            SHAPES[d.ordinal()] = switch (d) {
                case NORTH -> box(1, 1, 0, 15, 15, 9);
                case SOUTH -> box(1, 1, 7, 15, 15, 16);
                case WEST -> box(0, 1, 1, 9, 15, 15);
                case EAST -> box(7, 1, 1, 16, 15, 15);
                case DOWN -> box(1, 0, 1, 15, 9, 15);
                case UP -> box(1, 7, 1, 15, 16, 15);
            };
        }
    }

    public FunnelBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.FACING);
    }

    /** FACING 指向背后的容器（放置时点中的那个方块）。 */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(BlockStateProperties.FACING, ctx.getClickedFace().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SHAPES[state.getValue(BlockStateProperties.FACING).ordinal()];
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FunnelBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof FunnelBlockEntity f) f.tick(sl);
        };
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (io.github.muxue1230.mi.machines.control.DataLabels.nameTag(stack, level, pos, player)) return ItemInteractionResult.sidedSuccess(level.isClientSide);
        if (stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof FunnelBlockEntity f) {
            f.setFilter(stack);
            player.displayClientMessage(Component.translatable("mi.filter.set", stack.getHoverName()), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof FunnelBlockEntity f) {
            if (player.isShiftKeyDown()) f.setFilter(ItemStack.EMPTY);
            player.displayClientMessage(Component.translatable("mi.item_funnel.status",
                    f.filter.isEmpty() ? Component.translatable("mi.filter.any") : f.filter.getHoverName(), f.moved), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class FunnelBlockEntity extends BlockEntity implements io.github.muxue1230.mi.core.gui.GuiDevice,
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

        ItemStack filter = ItemStack.EMPTY;
        long moved;

        public FunnelBlockEntity(BlockPos pos, BlockState state) {
            super(MiTransport.FUNNEL_BLOCK_ENTITY.get(), pos, state);
        }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            out.value(Component.translatable("mi.gui.filter"), filter.isEmpty() ? Component.translatable("mi.filter.any") : filter.getHoverName());
            out.value(Component.translatable("mi.gui.moved"), Long.toString(moved));
            out.button(0, Component.translatable("mi.gui.filter_from_cursor"));
            out.editor(1, label, false, Component.translatable("mi.gui.label_hint"));
        }

        @Override
        public boolean guiButton(net.minecraft.server.level.ServerPlayer player, int id) {
            if (id != 0) return false;
            setFilter(player.containerMenu.getCarried());
            return true;
        }

        public void setFilter(ItemStack s) {
            filter = s.copyWithCount(1);
            setChanged();
        }

        public long moved() {
            return moved;
        }

        /** 指向背后容器的方向。 */
        public Direction facing() {
            return getBlockState().getValue(BlockStateProperties.FACING);
        }

        private Predicate<ItemStack> accepts() {
            return filter.isEmpty() ? s -> true : s -> ItemStack.isSameItemSameComponents(s, filter);
        }

        /**
         * 「进」：把物品塞进背后的容器（传送带走到头时调用）。
         * @return 放不下的剩余部分
         */
        public ItemStack accept(ServerLevel level, ItemStack stack, boolean simulate) {
            if (stack.isEmpty() || !enabled || !accepts().test(stack)) return stack;
            Direction f = facing();
            ItemStack left = MiPlatform.get().transfer().insertItem(level, worldPosition.relative(f), f.getOpposite(), stack, simulate);
            if (!simulate && left.getCount() != stack.getCount()) {
                moved += stack.getCount() - left.getCount();
                setChanged();
            }
            return left;
        }

        void tick(ServerLevel level) {
            if ((level.getGameTime() + worldPosition.asLong()) % PERIOD != 0) return;
            if (level.hasNeighborSignal(worldPosition)) return;
            if (!enabled) return;
            Direction f = facing();
            Direction out = f.getOpposite();
            BlockPos back = worldPosition.relative(f);
            BlockPos front = worldPosition.relative(out);
            BlockEntity target = level.getBlockEntity(front);
            // 正面的传送带朝漏斗送货：这时漏斗是入口，不往外送
            if (target instanceof ConveyorBlock.ConveyorBlockEntity c && c.facing() == f) return;
            if (target instanceof FunnelBlockEntity) return;
            var t = MiPlatform.get().transfer();
            ItemStack peek = t.extractItem(level, back, out, accepts(), MAX_MOVE, true);
            if (peek.isEmpty()) return;
            int fits;
            if (target instanceof ConveyorBlock.ConveyorBlockEntity c) {
                fits = peek.getCount() - c.insert(peek, null, true).getCount();
            } else if (target == null && level.getBlockState(front).getCollisionShape(level, front).isEmpty()) {
                // 空地：前一份还躺在那儿就不再吐
                boolean busy = !level.getEntitiesOfClass(ItemEntity.class, new AABB(front)).isEmpty();
                fits = busy ? 0 : peek.getCount();
            } else if (target != null) {
                fits = peek.getCount() - t.insertItem(level, front, f, peek, true).getCount();
            } else {
                fits = 0;
            }
            if (fits <= 0) return;
            ItemStack got = t.extractItem(level, back, out, s -> ItemStack.isSameItemSameComponents(s, peek), fits, false);
            if (got.isEmpty()) return;
            ItemStack left;
            if (target instanceof ConveyorBlock.ConveyorBlockEntity c) {
                left = c.insert(got, null, false);
            } else if (target == null) {
                ItemEntity e = new ItemEntity(level, front.getX() + 0.5, front.getY() + 0.25, front.getZ() + 0.5, got);
                e.setDeltaMovement(out.getStepX() * 0.05, 0, out.getStepZ() * 0.05);
                level.addFreshEntity(e);
                left = ItemStack.EMPTY;
            } else {
                left = t.insertItem(level, front, f, got, false);
            }
            if (!left.isEmpty()) t.insertItem(level, back, out, left, false); // 放不下的退回去
            moved += got.getCount() - left.getCount();
            setChanged();
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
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
            filter = tag.contains("filter", Tag.TAG_COMPOUND) ? ItemStack.parseOptional(registries, tag.getCompound("filter")) : ItemStack.EMPTY;
            moved = tag.getLong("moved");
            label = tag.getString("label");
            enabled = !tag.getBoolean("disabled");
        }
    }
}
