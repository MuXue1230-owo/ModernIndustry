package io.github.muxue1230.mi.logistics.port;

import io.github.muxue1230.mi.api.port.ItemEndpoint;
import io.github.muxue1230.mi.api.port.PortRateLimit;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.logistics.MiLogistics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;

/**
 * 物品口：9 格缓冲，实现原版 {@link WorldlyContainer}（漏斗在任何加载器上都能用），
 * NeoForge 侧再包装为 IItemHandler 能力。进料口只进不出，出料口只出不进；未成型时两头都关闭。
 */
public class ItemPortBlockEntity extends PortBlockEntity implements WorldlyContainer, ItemEndpoint {
    private static final java.util.List<SlotSpec> GUI_SLOTS = java.util.stream.IntStream.range(0, 9)
            .mapToObj(i -> new SlotSpec(i, 62 + (i % 3) * 18, 26 + (i / 3) * 18, true)).toList();

    @Override
    public net.minecraft.world.Container guiContainer() {
        return this;
    }

    @Override
    public java.util.List<SlotSpec> guiSlots() {
        return GUI_SLOTS;
    }

    public static final int SIZE = 9;
    private static final int[] SLOTS = {0, 1, 2, 3, 4, 5, 6, 7, 8};
    private final NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);

    public ItemPortBlockEntity(BlockPos pos, BlockState state) {
        super(MiLogistics.ITEM_PORT_BLOCK_ENTITY.get(), pos, state);
    }

    // ---------------- 设施逻辑使用的内部接口 ----------------

    public NonNullList<ItemStack> items() {
        return items;
    }

    /** 设施把产物放进出料口（不检查方向与成型）。@return 放不下的部分 */
    public ItemStack insertInternal(ItemStack stack, boolean simulate) {
        if (stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack left = stack.copy();
        for (int pass = 0; pass < 2 && !left.isEmpty(); pass++) {
            for (int i = 0; i < SIZE && !left.isEmpty(); i++) {
                ItemStack cur = items.get(i);
                if (pass == 0) {
                    if (cur.isEmpty() || !ItemStack.isSameItemSameComponents(cur, left)) continue;
                    int room = Math.min(cur.getMaxStackSize(), getMaxStackSize()) - cur.getCount();
                    int n = Math.min(room, left.getCount());
                    if (n <= 0) continue;
                    if (!simulate) cur.grow(n);
                    left.shrink(n);
                } else if (cur.isEmpty()) {
                    int n = Math.min(left.getMaxStackSize(), left.getCount());
                    if (!simulate) items.set(i, left.copyWithCount(n));
                    left.shrink(n);
                }
            }
        }
        if (!simulate && left.getCount() != stack.getCount()) super.setChanged();
        return left;
    }

    public int count(Predicate<ItemStack> filter) {
        int n = 0;
        for (ItemStack s : items) if (!s.isEmpty() && filter.test(s)) n += s.getCount();
        return n;
    }

    /** @return 实际取出的数量 */
    public int extract(Predicate<ItemStack> filter, int amount) {
        return extract(filter, amount, null);
    }

    /** Observe only the quantities actually taken, before shrinking each slot. */
    public int extract(Predicate<ItemStack> filter, int amount,
                       @org.jetbrains.annotations.Nullable java.util.function.ObjIntConsumer<ItemStack> sample) {
        int left = amount;
        for (ItemStack s : items) {
            if (left <= 0) break;
            if (s.isEmpty() || !filter.test(s)) continue;
            int n = Math.min(left, s.getCount());
            if (sample != null) sample.accept(s, n);
            s.shrink(n);
            left -= n;
        }
        if (left != amount) super.setChanged();
        return amount - left;
    }

    // ---------------- 对外契约（ItemEndpoint，受限速约束）----------------

    @Override
    public PortRateLimit rateLimit() {
        return PortRateLimit.perTick(MiServerConfig.portItemsPerTick);
    }

    @Override
    public ItemStack insert(ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || !isInput() || !isFormed()) return stack;
        int fits = stack.getCount() - insertInternal(stack, true).getCount();
        int allowed = (int) throttle(fits, simulate);
        if (allowed <= 0) return stack;
        ItemStack left = stack.copy();
        left.shrink(allowed);
        if (!simulate) insertInternal(stack.copyWithCount(allowed), false);
        return left;
    }

    @Override
    public ItemStack extract(Predicate<ItemStack> filter, int amount, boolean simulate) {
        if (amount <= 0 || !isOutput() || !isFormed()) return ItemStack.EMPTY;
        ItemStack first = ItemStack.EMPTY;
        for (ItemStack s : items) if (!s.isEmpty() && filter.test(s)) { first = s; break; }
        if (first.isEmpty()) return ItemStack.EMPTY;
        ItemStack kind = first;
        int have = count(s -> ItemStack.isSameItemSameComponents(s, kind));
        int allowed = (int) throttle(Math.min(Math.min(amount, have), kind.getMaxStackSize()), simulate);
        if (allowed <= 0) return ItemStack.EMPTY;
        ItemStack out = kind.copyWithCount(allowed);
        if (!simulate) extract(s -> ItemStack.isSameItemSameComponents(s, out), allowed);
        return out;
    }

    // ---------------- PortBlockEntity ----------------

    @Override
    public boolean isEmpty() {
        for (ItemStack s : items) if (!s.isEmpty()) return false;
        return true;
    }

    @Override
    public Component describe() {
        Component head = Component.translatable("mi.port.item." + role().getSerializedName()).append(" · ")
                .append(PortBlock.formedText(isFormed()));
        StringBuilder sb = new StringBuilder();
        for (ItemStack s : items) {
            if (s.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(s.getCount()).append("× ").append(s.getHoverName().getString());
        }
        return head.copy().append(sb.isEmpty() ? Component.translatable("mi.port.empty") : Component.literal(": " + sb));
    }

    @Override
    protected void pushToPort(PortBlockEntity target) {
        if (!(target instanceof ItemPortBlockEntity other)) return;
        for (int i = 0; i < SIZE; i++) {
            ItemStack s = items.get(i);
            if (s.isEmpty()) continue;
            ItemStack left = other.insertInternal(s, false);
            if (left.getCount() != s.getCount()) {
                items.set(i, left);
                super.setChanged();
                other.wake();
            }
        }
    }

    @Override
    protected void pushToNeighbor(ServerLevel level, BlockPos target, Direction side) {
        for (int i = 0; i < SIZE; i++) {
            ItemStack s = items.get(i);
            if (s.isEmpty()) continue;
            ItemStack left = platform().transfer().insertItem(level, target, side, s, false);
            if (left.getCount() != s.getCount()) {
                items.set(i, left);
                super.setChanged();
            }
        }
    }

    @Override
    public void onBroken() {
        if (level != null) Containers.dropContents(level, worldPosition, items);
        items.replaceAll(s -> ItemStack.EMPTY);
    }

    // ---------------- 原版容器（漏斗、NeoForge 包装）----------------

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public ItemStack getItem(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack r = ContainerHelper.removeItem(items, slot, amount);
        if (!r.isEmpty()) setChanged();
        return r;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        stack.limitSize(getMaxStackSize(stack));
        setChanged();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return isInput() && isFormed();
    }

    @Override
    public boolean stillValid(Player player) {
        return false; // 没有 GUI：玩家不能直接打开
    }

    @Override
    public void clearContent() {
        items.replaceAll(s -> ItemStack.EMPTY);
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        return SLOTS;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
        return isInput() && isFormed();
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
        return isOutput() && isFormed();
    }

    /** 外部写入（漏斗、管道）后唤醒结构。 */
    @Override
    public void setChanged() {
        super.setChanged();
        if (isInput()) wake();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items.replaceAll(s -> ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag, items, registries);
    }
}
