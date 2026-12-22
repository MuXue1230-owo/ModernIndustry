package io.github.muxue1230.mi.machines.transport;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.logic.ProductionLot;
import io.github.muxue1230.mi.machines.logic.ProductionQuality;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.process.MiProcess;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * 手摇破碎台（主规格 T0）：不用电。手持矿石右键放进去（最多 16 个），空手右键摇一下；
 * 摇够配方的次数（duration 字段）破碎一个，产物从顶上弹出。比颚式破碎机产出少，摇柄也消耗饥饿值。
 * 配方：process = mi:hand_crusher。
 */
public class HandCrusherBlock extends Block implements EntityBlock {
    public static final ResourceLocation PROCESS = MiConstants.id("hand_crusher");
    public static final int CAPACITY = 16;

    public HandCrusherBlock(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CrusherBlockEntity(pos, state);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!newState.is(state.getBlock()) && level.getBlockEntity(pos) instanceof CrusherBlockEntity c && !c.input.isEmpty()) {
            Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, c.input);
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    static @Nullable RecipeHolder<ProcessRecipe> recipeFor(Level level, ItemStack stack) {
        if (stack.isEmpty()) return null;
        for (RecipeHolder<ProcessRecipe> h : level.getRecipeManager().getAllRecipesFor(MiProcess.TYPE.get())) {
            ProcessRecipe r = h.value();
            if (r.process().equals(PROCESS) && !r.itemInputs().isEmpty() && r.itemInputs().getFirst().ingredient().test(stack)) return h;
        }
        return null;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                              InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty() || recipeFor(level, stack) == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CrusherBlockEntity c) {
            player.setItemInHand(hand, c.insert(stack));
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CrusherBlockEntity c) {
            if (player.isShiftKeyDown()) {
                player.getInventory().placeItemBackInInventory(c.input);
                c.input = ItemStack.EMPTY;
                c.cranks = 0;
                c.setChanged();
            } else {
                c.crank((ServerLevel) level, player);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 摇柄就是它的操作方式，不开界面；实现 GuiDevice 只为让 Jade 显示进度。 */
    public static class CrusherBlockEntity extends BlockEntity implements io.github.muxue1230.mi.core.gui.GuiDevice, io.github.muxue1230.mi.machines.anim.Spinning {
        /** 摇把动画：每摇一下转一整圈（60 rpm 转 20 tick）。 */
        private final io.github.muxue1230.mi.machines.anim.Spin spin = new io.github.muxue1230.mi.machines.anim.Spin();
        private final ProductionQuality quality = new ProductionQuality();
        private long crankAt = -100;
        private int crankCount;
        /** 客户端：上次收到的摇动计数（还没收到过时不播放）。 */
        private int seenCount = Integer.MIN_VALUE;

        @Override public io.github.muxue1230.mi.machines.anim.Spin spin() { return spin; }

        @Override
        public float animRpm() {
            return level != null && level.getGameTime() - crankAt < 20 ? 60f : 0f;
        }

        private CompoundTag animTag() {
            return io.github.muxue1230.mi.machines.anim.Spin.syncTag(crankCount);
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
            RecipeHolder<ProcessRecipe> h = level == null ? null : recipeFor(level, input);
            if (h != null) {
                out.value(Component.translatable("mi.gui.cranks"), Component.literal(cranks + " / " + h.value().duration()));
                out.progress((double) cranks / Math.max(1, h.value().duration()));
            }
        }

        ItemStack input = ItemStack.EMPTY;
        int cranks;

        public CrusherBlockEntity(BlockPos pos, BlockState state) {
            super(MiTransport.HAND_CRUSHER_BLOCK_ENTITY.get(), pos, state);
        }

        public ItemStack input() {
            return input;
        }

        public ItemStack insert(ItemStack stack) {
            ItemStack left = stack.copy();
            if (input.isEmpty()) {
                int n = Math.min(CAPACITY, left.getCount());
                input = left.split(n);
            } else if (ItemStack.isSameItemSameComponents(input, left)) {
                int n = Math.min(CAPACITY - input.getCount(), left.getCount());
                input.grow(n);
                left.shrink(n);
            }
            setChanged();
            return left;
        }

        /** 摇一下。@return 是否破碎出了一个 */
        public boolean crank(ServerLevel level, @Nullable Player player) {
            RecipeHolder<ProcessRecipe> h = recipeFor(level, input);
            if (h == null) return false;
            ProcessRecipe r = h.value();
            int amount = r.itemInputs().getFirst().count();
            if (input.getCount() < amount) return false;
            cranks++;
            crankCount++;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            if (player != null) player.causeFoodExhaustion(0.3f);
            level.playSound(null, worldPosition, io.github.muxue1230.mi.core.registry.MiSounds.HAND_CRUSHER.get(), SoundSource.BLOCKS, 0.7f, 0.9f + level.random.nextFloat() * 0.2f);
            if (cranks < r.duration()) {
                if (player != null) player.displayClientMessage(Component.translatable("mi.hand_crusher.progress", cranks, r.duration()), true);
                setChanged();
                return false;
            }
            cranks = 0;
            var lot = ProductionLot.begin(PROCESS);
            if (lot != null) lot.sample(input, amount);
            input.shrink(amount);
            if (input.isEmpty()) input = ItemStack.EMPTY;
            var main = new java.util.ArrayList<ItemStack>();
            var by = new java.util.ArrayList<ItemStack>();
            for (ProcessRecipe.ItemOutput o : r.itemOutputs()) {
                if (o.chance() < 1 && level.random.nextFloat() >= o.chance()) continue;
                (o.byproduct() ? by : main).add(o.stack().copy());
            }
            quality.grade(lot, main);
            main.addAll(by);
            for (var stack : main) Block.popResourceFromFace(level, worldPosition, Direction.UP, stack);
            quality.commit(lot);
            setChanged();
            return true;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (!input.isEmpty()) tag.put("input", input.save(registries));
            tag.putInt("cranks", cranks);
            quality.save(tag);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            if (io.github.muxue1230.mi.machines.anim.Spin.isSync(tag)) {
                // 客户端收到新的摇动计数：从现在起转一圈
                int c = (int) tag.getFloat(io.github.muxue1230.mi.machines.anim.Spin.SYNC_KEY);
                if (seenCount != Integer.MIN_VALUE && c != seenCount && level != null) crankAt = level.getGameTime();
                seenCount = c;
                return;
            }
            input = tag.contains("input", Tag.TAG_COMPOUND) ? ItemStack.parseOptional(registries, tag.getCompound("input")) : ItemStack.EMPTY;
            cranks = tag.getInt("cranks");
            quality.load(tag);
        }
    }
}
