package io.github.muxue1230.mi.core.api;

import io.github.muxue1230.mi.api.inventory.CommitResult;
import io.github.muxue1230.mi.api.inventory.InventoryApi;
import io.github.muxue1230.mi.api.inventory.InventoryHandle;
import io.github.muxue1230.mi.api.inventory.InventoryProvider;
import io.github.muxue1230.mi.api.inventory.InventoryView;
import io.github.muxue1230.mi.api.inventory.Reservation;
import io.github.muxue1230.mi.platform.MiPlatform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * {@link InventoryApi} 的 Core 实现：来源按优先级询问，内置来源是平台物品能力（原版容器、其他模组、MI 端口）。
 * 预留只记账、不落盘（重启即释放，最长也只是 TTL），到期在下一次访问时清理。
 */
public final class InventoryApiImpl implements InventoryApi {
    public static final InventoryApiImpl INSTANCE = new InventoryApiImpl();

    private record Entry(int priority, InventoryProvider provider) {}

    private final List<Entry> providers = new CopyOnWriteArrayList<>();
    private final Map<UUID, Reservation> reservations = new LinkedHashMap<>();

    private InventoryApiImpl() {
        registerProvider(0, new InventoryProvider() {
            @Override
            public @Nullable InventoryView view(ServerLevel level, BlockPos pos, @Nullable Direction side) {
                List<ItemStack> items = MiPlatform.get().transfer().snapshotItems(level, pos, side);
                return items == null ? null : new ListView(items);
            }

            @Override
            public InventoryHandle handle(ServerLevel level, BlockPos pos, @Nullable Direction side) {
                var t = MiPlatform.get().transfer();
                return new InventoryHandle() {
                    @Override
                    public ItemStack extract(java.util.function.Predicate<ItemStack> filter, int max, boolean simulate) {
                        return t.extractItem(level, pos, side, filter, max, simulate);
                    }

                    @Override
                    public ItemStack insert(ItemStack stack, boolean simulate) {
                        return t.insertItem(level, pos, side, stack, simulate);
                    }
                };
            }
        });
    }

    /** 不可变列表快照。 */
    record ListView(List<ItemStack> items) implements InventoryView {
        @Override
        public int slots() {
            return items.size();
        }

        @Override
        public ItemStack get(int slot) {
            return items.get(slot).copy();
        }
    }

    @Override
    public synchronized void registerProvider(int priority, InventoryProvider provider) {
        List<Entry> list = new ArrayList<>(providers);
        list.add(new Entry(priority, provider));
        list.sort(Comparator.comparingInt(Entry::priority).reversed());
        providers.clear();
        providers.addAll(list);
    }

    @Override
    public InventoryView view(ServerLevel level, BlockPos pos, @Nullable Direction side) {
        for (Entry e : providers) {
            InventoryView v = e.provider.view(level, pos, side);
            if (v != null) return v;
        }
        return InventoryView.EMPTY;
    }

    @Override
    public synchronized Optional<Reservation> reserve(ServerLevel level, BlockPos pos, ItemStack template, int count, int ttlTicks) {
        if (count <= 0 || ttlTicks <= 0 || template.isEmpty()) return Optional.empty();
        if (available(level, pos, template) < count) return Optional.empty();
        Reservation r = new Reservation(UUID.randomUUID(), level.dimension(), pos.immutable(), template.copyWithCount(1),
                count, level.getGameTime() + ttlTicks);
        reservations.put(r.id(), r);
        return Optional.of(r);
    }

    @Override
    public synchronized CommitResult commit(ServerLevel level, UUID id, @Nullable Direction side) {
        expire(level);
        Reservation r = reservations.get(id);
        if (r == null || !r.dimension().equals(level.dimension())) return CommitResult.of(CommitResult.Status.NOT_FOUND);
        // 找到负责这个位置的来源（与 view 同样的顺序）
        InventoryView view = null;
        InventoryHandle handle = null;
        for (Entry e : providers) {
            InventoryView v = e.provider.view(level, r.pos(), side);
            if (v != null) {
                view = v;
                handle = e.provider.handle(level, r.pos(), side);
                break;
            }
        }
        if (view == null) return CommitResult.of(CommitResult.Status.SHORTAGE);
        if (handle == null) return CommitResult.of(CommitResult.Status.UNSUPPORTED);
        ItemStack expected = r.template();
        java.util.function.Predicate<ItemStack> same = s -> ItemStack.isSameItemSameComponents(s, expected);
        // 第一步：核对。先到的预留优先：比本预留早的同种预留占的份额不能被本次取走
        // （库存被外部拿走一部分时，由后到的预留承担短缺，不会所有人一起卡到到期）
        long have = view.count(same);
        long others = 0;
        for (Reservation o : reservations.values()) {
            if (o == r) break;
            if (o.dimension().equals(r.dimension()) && o.pos().equals(r.pos()) && same.test(o.template())) {
                others = io.github.muxue1230.mi.api.unit.FixedMath.add(others, o.count());
            }
        }
        if (have - others < r.count()) return CommitResult.of(CommitResult.Status.SHORTAGE);
        // 第二步：取货；不足则回滚
        List<ItemStack> taken = new ArrayList<>();
        int left = r.count();
        while (left > 0) {
            ItemStack got = handle.extract(same, left, false);
            if (got.isEmpty()) break;
            taken.add(got);
            left -= got.getCount();
        }
        if (left > 0) {
            List<ItemStack> stranded = new ArrayList<>();
            for (ItemStack s : taken) {
                ItemStack rest = handle.insert(s, false);
                if (!rest.isEmpty()) stranded.add(rest);
            }
            return new CommitResult(CommitResult.Status.SHORTAGE, stranded);
        }
        reservations.remove(id);
        return new CommitResult(CommitResult.Status.COMMITTED, taken);
    }

    @Override
    public synchronized boolean release(ServerLevel level, UUID reservation) {
        expire(level);
        Reservation r = reservations.get(reservation);
        if (r == null || !r.dimension().equals(level.dimension())) return false;
        reservations.remove(reservation);
        return true;
    }

    @Override
    public synchronized List<Reservation> reservations(ServerLevel level, BlockPos pos) {
        expire(level);
        List<Reservation> out = new ArrayList<>();
        ResourceKey<Level> dim = level.dimension();
        for (Reservation r : reservations.values()) if (r.dimension().equals(dim) && r.pos().equals(pos)) out.add(r);
        return out;
    }

    @Override
    public synchronized long available(ServerLevel level, BlockPos pos, ItemStack template) {
        long have = view(level, pos, null).count(s -> ItemStack.isSameItemSameComponents(s, template));
        long held = 0;
        for (Reservation r : reservations(level, pos)) {
            if (ItemStack.isSameItemSameComponents(r.template(), template)) held += r.count();
        }
        return Math.max(0, have - held);
    }

    private void expire(ServerLevel level) {
        long now = level.getGameTime();
        ResourceKey<Level> dim = level.dimension();
        reservations.values().removeIf(r -> r.dimension().equals(dim) && r.expiresAt() <= now);
    }

    /** 测试用：清空所有预留。 */
    public synchronized void clearReservations() {
        reservations.clear();
    }

    static Map<UUID, Reservation> snapshot() {
        synchronized (INSTANCE) {
            return new HashMap<>(INSTANCE.reservations);
        }
    }
}
