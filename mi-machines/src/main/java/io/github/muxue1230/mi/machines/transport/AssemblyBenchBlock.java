package io.github.muxue1230.mi.machines.transport;

import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.logic.AssemblyPipeline;
import io.github.muxue1230.mi.machines.logic.AssemblyRecipes;
import io.github.muxue1230.mi.machines.logic.ProductionLot;
import io.github.muxue1230.mi.machines.logic.ProductionQuality;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * 手工装配台（设施规格 4.3 的起步设备）：不用电，一个工位，每道工序 20 s。
 * 9 格零件库存 + 1 格成品：手持物品右键放入，空手右键取出成品；漏斗、机械臂、传送带也能进出料。
 */
public class AssemblyBenchBlock extends Block implements EntityBlock {
    public static final int STEP_TICKS = 400;
    public static final int INPUTS = 9;

    public AssemblyBenchBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BenchBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return (l, pos, s, be) -> {
            if (l instanceof ServerLevel sl && be instanceof BenchBlockEntity b) b.tick(sl);
        };
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!newState.is(state.getBlock()) && level.getBlockEntity(pos) instanceof BenchBlockEntity b) Containers.dropContents(level, pos, b);
        super.onRemove(state, level, pos, newState, moving);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof BenchBlockEntity b) {
            ItemStack left = b.insert(stack);
            player.setItemInHand(hand, left);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof BenchBlockEntity b) {
            if (io.github.muxue1230.mi.core.gui.GuiDevices.tryOpen(level, pos, player)) return InteractionResult.CONSUME;
            ItemStack out = b.removeItemNoUpdate(INPUTS);
            if (!out.isEmpty()) {
                player.getInventory().placeItemBackInInventory(out);
                b.setChanged();
            } else if (player.isShiftKeyDown()) {
                // 潜行空手：把零件全部退回
                for (int i = 0; i < INPUTS; i++) player.getInventory().placeItemBackInInventory(b.removeItemNoUpdate(i));
                b.setChanged();
            } else {
                player.displayClientMessage(Component.translatable("mi.assembly_bench.status",
                        b.pipeline.pieces() > 0 ? b.pipeline.doneAt(0) : 0, b.pipeline.completed()), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static class BenchBlockEntity extends BlockEntity implements WorldlyContainer, io.github.muxue1230.mi.core.gui.GuiDevice {
        private static final java.util.List<SlotSpec> GUI_SLOTS = java.util.stream.IntStream.rangeClosed(0, INPUTS)
                .mapToObj(i -> i < INPUTS ? new SlotSpec(i, 18 + (i % 3) * 18, 26 + (i / 3) * 18, true) : new SlotSpec(i, 116, 44, false)).toList();

        @Override public net.minecraft.world.Container guiContainer() { return this; }

        @Override public java.util.List<SlotSpec> guiSlots() { return GUI_SLOTS; }

        @Override
        public void writeGui(io.github.muxue1230.mi.core.gui.GuiWriter out) {
            RecipeHolder<ProcessRecipe> r = pipeline.recipeAt(0);
            if (r != null) {
                int steps = Math.max(1, AssemblyRecipes.steps(r.value()));
                out.value(Component.translatable("mi.gui.making"), AssemblyRecipes.result(r.value()).getHoverName());
                out.value(Component.translatable("mi.gui.step"), Component.literal((pipeline.doneAt(0) + 1) + " / " + steps));
                out.progress((pipeline.doneAt(0) + pipeline.stepFraction(0)) / steps);
            } else {
                out.line(Component.translatable("mi.gui.waiting_parts"));
            }
            out.value(Component.translatable("mi.gui.completed"), Long.toString(pipeline.completed()));
        }

        private static final int[] IN_SLOTS = {0, 1, 2, 3, 4, 5, 6, 7, 8};
        private static final int[] ALL_SLOTS = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9};
        private final NonNullList<ItemStack> items = NonNullList.withSize(INPUTS + 1, ItemStack.EMPTY);
        final AssemblyPipeline<RecipeHolder<ProcessRecipe>> pipeline = new AssemblyPipeline<>(1, STEP_TICKS);
        private @Nullable CompoundTag pending;
        private final ProductionQuality quality = new ProductionQuality();
        private @Nullable ProductionLot lot;

        public BenchBlockEntity(BlockPos pos, BlockState state) {
            super(MiTransport.BENCH_BLOCK_ENTITY.get(), pos, state);
        }

        public long completed() {
            return pipeline.completed();
        }

        ItemStack insert(ItemStack stack) {
            ItemStack left = stack.copy();
            for (int pass = 0; pass < 2 && !left.isEmpty(); pass++) {
                for (int i = 0; i < INPUTS && !left.isEmpty(); i++) {
                    ItemStack cur = items.get(i);
                    if (pass == 0 && !cur.isEmpty() && ItemStack.isSameItemSameComponents(cur, left)) {
                        int n = Math.min(cur.getMaxStackSize() - cur.getCount(), left.getCount());
                        cur.grow(n);
                        left.shrink(n);
                    } else if (pass == 1 && cur.isEmpty()) {
                        items.set(i, left.copy());
                        left = ItemStack.EMPTY;
                    }
                }
            }
            setChanged();
            return left;
        }

        private int count(Predicate<ItemStack> f) {
            int n = 0;
            for (int i = 0; i < INPUTS; i++) if (!items.get(i).isEmpty() && f.test(items.get(i))) n += items.get(i).getCount();
            return n;
        }

        private void take(Predicate<ItemStack> f, int amount) {
            for (int i = 0; i < INPUTS && amount > 0; i++) {
                ItemStack s = items.get(i);
                if (s.isEmpty() || !f.test(s)) continue;
                int n = Math.min(amount, s.getCount());
                if (lot != null) lot.sample(s, n);
                s.shrink(n);
                amount -= n;
            }
        }

        void tick(ServerLevel level) {
            if (pending != null) {
                var rm = level.getRecipeManager();
                pipeline.load(pending, id -> {
                    ResourceLocation rl = ResourceLocation.tryParse(id);
                    if (rl == null) return null;
                    for (RecipeHolder<ProcessRecipe> h : AssemblyRecipes.all(rm)) if (h.id().equals(rl)) return h;
                    return null;
                });
                pending = null;
            }
            // 空闲时每秒看一次有没有能开工的配方
            if (pipeline.pieces() == 0 && (level.getGameTime() + worldPosition.asLong()) % 20 != 0) return;
            var rm = level.getRecipeManager();
            boolean changed = pipeline.tick(new AssemblyPipeline.Env<>() {
                @Override
                public @Nullable RecipeHolder<ProcessRecipe> startPiece() {
                    RecipeHolder<ProcessRecipe> h = AssemblyRecipes.startable(rm, BenchBlockEntity.this::count);
                    if (h == null) return null;
                    var base = h.value().itemInputs().getFirst();
                    lot = ProductionLot.begin(AssemblyRecipes.PROCESS);
                    take(base.ingredient(), base.count());
                    return h;
                }

                @Override
                public int steps(RecipeHolder<ProcessRecipe> r) {
                    return AssemblyRecipes.steps(r.value());
                }

                @Override
                public boolean takeParts(RecipeHolder<ProcessRecipe> r, int step) {
                    var in = r.value().itemInputs().get(step);
                    if (count(in.ingredient()) < in.count()) return false;
                    take(in.ingredient(), in.count());
                    return true;
                }

                @Override
                public boolean emit(RecipeHolder<ProcessRecipe> r) {
                    ItemStack out = quality.single(lot, AssemblyRecipes.result(r.value()));
                    ItemStack cur = items.get(INPUTS);
                    if (cur.isEmpty()) {
                        items.set(INPUTS, out);
                    } else if (ItemStack.isSameItemSameComponents(cur, out)
                            && cur.getCount() + out.getCount() <= cur.getMaxStackSize()) {
                        cur.grow(out.getCount());
                    } else return false;
                    quality.commit(lot);
                    lot = null;
                    return true;
                }

                @Override
                public boolean power(int working, int dt) {
                    return true;
                }
            }, 1);
            if (changed) setChanged();
        }

        // ---------------- 容器 ----------------

        @Override public int getContainerSize() { return INPUTS + 1; }
        @Override public boolean isEmpty() { return items.stream().allMatch(ItemStack::isEmpty); }
        @Override public ItemStack getItem(int slot) { return items.get(slot); }
        @Override public ItemStack removeItem(int slot, int amount) {
            ItemStack s = ContainerHelper.removeItem(items, slot, amount);
            if (!s.isEmpty()) setChanged();
            return s;
        }
        @Override public ItemStack removeItemNoUpdate(int slot) { return ContainerHelper.takeItem(items, slot); }
        @Override public void setItem(int slot, ItemStack stack) {
            items.set(slot, stack);
            setChanged();
        }
        @Override public boolean stillValid(Player player) { return Container_stillValid(player); }
        private boolean Container_stillValid(Player player) {
            return player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5) <= 64;
        }
        @Override public void clearContent() { items.clear(); }
        @Override public int[] getSlotsForFace(Direction side) { return side == Direction.DOWN ? new int[]{INPUTS} : ALL_SLOTS; }
        @Override public boolean canPlaceItem(int slot, ItemStack stack) { return slot < INPUTS; }
        @Override public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) { return slot < INPUTS; }
        @Override public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) { return slot == INPUTS; }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            ContainerHelper.saveAllItems(tag, items, registries);
            tag.put("pipeline", pending != null ? pending : pipeline.save(h -> h.id().toString()));
            quality.save(tag);
            if (lot != null) lot.save(tag);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            items.clear();
            ContainerHelper.loadAllItems(tag, items, registries);
            pending = tag.getCompound("pipeline");
            quality.load(tag);
            lot = ProductionLot.load(tag);
        }
    }
}
