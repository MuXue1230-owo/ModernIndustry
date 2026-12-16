package io.github.muxue1230.mi.machines.port;

import io.github.muxue1230.mi.api.machine.MaintenanceTarget;
import io.github.muxue1230.mi.api.port.PortRateLimit;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.logistics.port.PortBlockEntity;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.multiblock.world.StructureInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/**
 * 维护口（设计规格 3.1 / D02）：4 格备件槽（只进，只收所属已成型设施认可的耗损件及替代件）+
 * 2 格旧件槽（只出，存放换下的废件或带余耐久的旧轧辊）。进料口永不参与换件。
 */
public class MaintenancePortBlockEntity extends PortBlockEntity implements WorldlyContainer {
    public static final int SPARE_SLOTS = 4;
    public static final int SCRAP_SLOTS = 2;
    public static final int SIZE = SPARE_SLOTS + SCRAP_SLOTS;
    private static final int[] ALL_SLOTS = {0, 1, 2, 3, 4, 5};
    private static final List<SlotSpec> GUI_SLOTS = List.of(
            new SlotSpec(0, 53, 26, true),
            new SlotSpec(1, 71, 26, true),
            new SlotSpec(2, 89, 26, true),
            new SlotSpec(3, 107, 26, true),
            new SlotSpec(4, 71, 52, false),
            new SlotSpec(5, 89, 52, false)
    );

    private final NonNullList<ItemStack> items = NonNullList.withSize(SIZE, ItemStack.EMPTY);

    public MaintenancePortBlockEntity(BlockPos pos, BlockState state) {
        super(MiControl.MAINTENANCE_PORT_BLOCK_ENTITY.get(), pos, state);
    }

    @Override
    public Container guiContainer() {
        return this;
    }

    @Override
    public List<SlotSpec> guiSlots() {
        return GUI_SLOTS;
    }

    @Override
    public PortRateLimit rateLimit() {
        return PortRateLimit.perTick(MiServerConfig.portItemsPerTick);
    }

    /** 所属已成型设施的维护目标；未成型或不支持维护返回 null。 */
    public @Nullable MaintenanceTarget target() {
        if (!(level instanceof ServerLevel sl)) return null;
        StructureInstance inst = structure(sl);
        if (inst == null || inst.controller() == null) return null;
        return inst.controller().logic() instanceof MaintenanceTarget mt ? mt : null;
    }

    /** 备件槽是否接受这件物品（只收所属设施认可的耗损件）。 */
    public boolean acceptsSpare(ItemStack stack) {
        if (stack.isEmpty()) return false;
        MaintenanceTarget mt = target();
        return mt != null && mt.acceptsAnySpare(stack);
    }

    // ---------------- 设施逻辑内部读写 ----------------

    /** 统计备件槽（0..3）里满足条件的件数。 */
    public int countSpares(Predicate<ItemStack> filter) {
        int total = 0;
        for (int i = 0; i < SPARE_SLOTS; i++) {
            ItemStack s = items.get(i);
            if (!s.isEmpty() && filter.test(s)) total += s.getCount();
        }
        return total;
    }

    /**
     * 事务性从备件槽消耗 count 个备件（同类同组件优先）。
     * @param preferred 若非空，只使用该物品类型
     * @return 被消耗备件的样本拷贝（用于读取热处理/耐久等组件）；不够则返回 EMPTY 且不扣除任何物品
     */
    public ItemStack consumeSpares(Predicate<ItemStack> filter, int count, @Nullable Item preferred) {
        if (count <= 0) return ItemStack.EMPTY;
        // 选第一组满足条件且总数 >= count 的同组件堆叠（保证替代件/热处理属性一致）
        for (int i = 0; i < SPARE_SLOTS; i++) {
            ItemStack sample = items.get(i);
            if (sample.isEmpty() || !filter.test(sample)) continue;
            if (preferred != null && !sample.is(preferred)) continue;
            int avail = 0;
            for (int j = i; j < SPARE_SLOTS; j++) {
                ItemStack s = items.get(j);
                if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, sample)) avail += s.getCount();
            }
            if (avail < count) continue;
            ItemStack taken = sample.copyWithCount(1);
            int left = count;
            for (int j = i; j < SPARE_SLOTS && left > 0; j++) {
                ItemStack s = items.get(j);
                if (s.isEmpty() || !ItemStack.isSameItemSameComponents(s, taken)) continue;
                int n = Math.min(left, s.getCount());
                s.shrink(n);
                left -= n;
            }
            setChanged();
            return taken;
        }
        return ItemStack.EMPTY;
    }

    /** 把换下的废件或旧轧辊放进旧件槽（4..5）；放不下则掉落在维护口旁。 */
    public void putScrap(ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack left = stack.copy();
        for (int pass = 0; pass < 2 && !left.isEmpty(); pass++) {
            for (int i = SPARE_SLOTS; i < SIZE && !left.isEmpty(); i++) {
                ItemStack cur = items.get(i);
                if (pass == 0) {
                    if (cur.isEmpty() || !ItemStack.isSameItemSameComponents(cur, left)) continue;
                    int room = Math.min(cur.getMaxStackSize(), getMaxStackSize()) - cur.getCount();
                    int n = Math.min(room, left.getCount());
                    if (n > 0) {
                        cur.grow(n);
                        left.shrink(n);
                    }
                } else if (cur.isEmpty()) {
                    int n = Math.min(left.getMaxStackSize(), left.getCount());
                    items.set(i, left.copyWithCount(n));
                    left.shrink(n);
                }
            }
        }
        if (left.getCount() != stack.getCount()) setChanged();
        if (!left.isEmpty() && level != null) {
            Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, left);
        }
    }

    // ---------------- 对外传输（IItemHandler / WorldlyContainer）----------------

    public ItemStack insertExternal(ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || !acceptsSpare(stack)) return stack;
        ItemStack left = stack.copy();
        int maxTake = (int) throttle(left.getCount(), true);
        if (maxTake <= 0) return stack;
        int canFit = 0;
        for (int i = 0; i < SPARE_SLOTS && canFit < maxTake; i++) {
            ItemStack cur = items.get(i);
            if (cur.isEmpty()) {
                canFit += Math.min(left.getMaxStackSize(), maxTake - canFit);
            } else if (ItemStack.isSameItemSameComponents(cur, left)) {
                int room = Math.min(cur.getMaxStackSize(), getMaxStackSize()) - cur.getCount();
                if (room > 0) canFit += Math.min(room, maxTake - canFit);
            }
        }
        int take = (int) throttle(Math.min(canFit, maxTake), simulate);
        if (take <= 0) return stack;
        if (!simulate) {
            int rem = take;
            for (int pass = 0; pass < 2 && rem > 0; pass++) {
                for (int i = 0; i < SPARE_SLOTS && rem > 0; i++) {
                    ItemStack cur = items.get(i);
                    if (pass == 0) {
                        if (cur.isEmpty() || !ItemStack.isSameItemSameComponents(cur, left)) continue;
                        int n = Math.min(Math.min(cur.getMaxStackSize(), getMaxStackSize()) - cur.getCount(), rem);
                        if (n > 0) {
                            cur.grow(n);
                            rem -= n;
                        }
                    } else if (cur.isEmpty()) {
                        int n = Math.min(left.getMaxStackSize(), rem);
                        items.set(i, left.copyWithCount(n));
                        rem -= n;
                    }
                }
            }
            setChanged();
            wake();
        }
        left.shrink(take);
        return left;
    }

    public ItemStack extractExternal(int slot, int amount, boolean simulate) {
        if (slot < SPARE_SLOTS || slot >= SIZE || amount <= 0) return ItemStack.EMPTY;
        ItemStack cur = items.get(slot);
        if (cur.isEmpty()) return ItemStack.EMPTY;
        int take = (int) throttle(Math.min(amount, cur.getCount()), simulate);
        if (take <= 0) return ItemStack.EMPTY;
        ItemStack out = cur.copyWithCount(take);
        if (!simulate) {
            cur.shrink(take);
            setChanged();
        }
        return out;
    }

    // ---------------- WorldlyContainer ----------------

    @Override
    public int[] getSlotsForFace(Direction side) {
        return ALL_SLOTS;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, @Nullable Direction side) {
        return slot >= 0 && slot < SPARE_SLOTS && acceptsSpare(stack);
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
        return slot >= SPARE_SLOTS && slot < SIZE;
    }

    @Override
    public int getContainerSize() {
        return SIZE;
    }

    @Override
    public boolean isEmpty() {
        for (ItemStack s : items) if (!s.isEmpty()) return false;
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return items.get(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack res = ContainerHelper.removeItem(items, slot, amount);
        if (!res.isEmpty()) setChanged();
        return res;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ContainerHelper.takeItem(items, slot);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        if (stack.getCount() > getMaxStackSize()) stack.setCount(getMaxStackSize());
        setChanged();
        wake();
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return slot >= 0 && slot < SPARE_SLOTS && (level == null || level.isClientSide || !isFormed() || acceptsSpare(stack));
    }

    @Override
    public boolean stillValid(Player player) {
        return Container.stillValidBlockEntity(this, player);
    }

    @Override
    public void clearContent() {
        items.clear();
        setChanged();
    }

    // ---------------- PortBlockEntity ----------------

    @Override
    public Component describe() {
        int spares = 0, scraps = 0;
        for (int i = 0; i < SPARE_SLOTS; i++) spares += items.get(i).getCount();
        for (int i = SPARE_SLOTS; i < SIZE; i++) scraps += items.get(i).getCount();
        return Component.translatable("mi.port.maintenance_desc",
                Component.translatable(isFormed() ? "mi.port.formed" : "mi.port.unformed"), spares, scraps);
    }

    @Override protected void pushToPort(PortBlockEntity target) {}
    @Override protected void pushToNeighbor(ServerLevel level, BlockPos target, Direction side) {}

    @Override
    public void onBroken() {
        if (level != null) Containers.dropContents(level, worldPosition, this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        items.clear();
        ContainerHelper.loadAllItems(tag, items, registries);
    }
}
