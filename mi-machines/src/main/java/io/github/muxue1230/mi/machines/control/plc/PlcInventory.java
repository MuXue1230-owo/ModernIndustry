package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.MiApi;
import io.github.muxue1230.mi.api.inventory.CommitResult;
import io.github.muxue1230.mi.api.plc.PlcContext;
import io.github.muxue1230.mi.api.plc.PlcContext.RequestId;
import io.github.muxue1230.mi.core.gui.MiText;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Main-thread inventory calls. A live reservation is a temporary capability, never a saved
 * item stack. Keep the latest reserve and withdrawal receipts per sender in the target
 * dimension so restoring a sender alone cannot create a second hold or debit.
 */
final class PlcInventory extends SavedData {
    private static final Factory<PlcInventory> FACTORY = new Factory<>(PlcInventory::new, PlcInventory::load, null);
    private static final Map<ServerLevel, PlcInventory> ACTIVE = new IdentityHashMap<>();
    private static final int UNKNOWN = -1;

    static PlcInventory of(ServerLevel level) {
        return ACTIVE.computeIfAbsent(level, l -> l.getDataStorage().computeIfAbsent(FACTORY, "mi_plc_inventory"));
    }

    static void unload(ServerLevel level) {
        var stock = ACTIVE.remove(level);
        if (stock == null) return;
        for (var held : stock.live.values()) MiApi.inventory().release(level, held.token);
        stock.live.clear();
    }

    static void expire(ServerLevel level) {
        var stock = ACTIVE.get(level);
        if (stock != null && !stock.live.isEmpty() && level.getGameTime() % 20 == 0)
            stock.live.values().removeIf(h -> h.until <= level.getGameTime());
    }

    private record Held(UUID token, BlockPos owner, @Nullable RequestId request, BlockPos source,
                        long until, ItemStack template, int count) {
        boolean owns(PlcContext ctx) {
            var current = ctx.requestId().orElse(null);
            return ctx.plcPos().equals(owner) && until > ctx.gameTime() && (request == null ? current == null
                    : current != null && request.chassis().equals(current.chassis()) && request.boot() == current.boot());
        }
    }

    private final Map<Integer, Held> live = new HashMap<>();
    private int next = 1;
    private final Map<UUID, Receipt> reserves = new HashMap<>();
    private final Map<UUID, Receipt> withdrawals = new HashMap<>();

    private record Receipt(RequestId id, BlockPos source, String item, int count, int ttl, int handle,
                           int status, long before, long after) {}

    private static IllegalStateException uncertain() {
        return new IllegalStateException(PlcRequests.UNCONFIRMED);
    }

    private static @Nullable Receipt replay(Map<UUID, Receipt> records, @Nullable RequestId id, BlockPos source) {
        if (id == null) return null;
        var last = records.get(id.chassis());
        if (last == null || id.boot() > last.id.boot()
                || id.boot() == last.id.boot() && id.sequence() > last.id.sequence()) return null;
        if (!id.equals(last.id) || !last.source.equals(source) || last.status == UNKNOWN) throw uncertain();
        return last;
    }

    private static String name(ItemStack template) {
        return BuiltInRegistries.ITEM.getKey(template.getItem()).toString();
    }

    int reserve(PlcContext ctx, BlockPos source, ItemStack template, int count, int ttl) {
        var id = ctx.requestId().orElse(null);
        var old = replay(reserves, id, source);
        if (old != null) {
            if (old.count != count || old.ttl != ttl || !old.item.equals(name(template))) throw uncertain();
            return old.handle;
        }
        if (next == Integer.MAX_VALUE) throw uncertain();
        var r = MiApi.inventory().reserve(ctx.level(), source, template, count, ttl)
                .orElseThrow(() -> new IllegalArgumentException(MiText.key("mi.error.not_enough_stock")));
        int handle = next++;
        live.put(handle, new Held(r.id(), ctx.plcPos().immutable(), id, r.pos(), r.expiresAt(), r.template(), count));
        if (id != null) reserves.put(id.chassis(), new Receipt(id, r.pos(), name(template), count, ttl, handle, 0, 0, 0));
        setDirty();
        return handle;
    }

    boolean release(PlcContext ctx, int handle) {
        var held = live.get(handle);
        if (held == null || !held.owns(ctx)) return false;
        live.remove(handle);
        return MiApi.inventory().release(ctx.level(), held.token);
    }

    private static long count(ServerLevel level, Held held) {
        return MiApi.inventory().view(level, held.source, null)
                .count(stack -> ItemStack.isSameItemSameComponents(stack, held.template));
    }

    int commit(PlcContext ctx, BlockPos source, int handle) {
        var id = ctx.requestId().orElse(null);
        var old = replay(withdrawals, id, source);
        if (old != null) {
            if (old.handle != handle) throw uncertain();
            return old.status;
        }
        var held = live.get(handle);
        if (held == null || !held.owns(ctx)) throw new IllegalArgumentException(MiText.key("mi.error.bad_reservation"));
        if (!held.source.equals(source)) throw new IllegalArgumentException("RESERVATION_TARGET_CHANGED");

        var level = ctx.level();
        long before = count(level, held);
        long after = -1;
        int status = UNKNOWN;
        try {
            var result = MiApi.inventory().commit(level, held.token, null);
            // SHORTAGE may carry stacks rejected by the provider during rollback.
            // Preserve them at the source, invalidate the partial reservation and stop for review.
            for (var stack : result.items()) {
                Containers.dropItemStack(level, source.getX() + 0.5, source.getY() + 1.1, source.getZ() + 0.5, stack);
            }
            after = count(level, held);
            if (before - after != (result.committed() ? held.count : 0)
                    || !result.committed() && !result.items().isEmpty()) throw uncertain();
            if (result.status() == CommitResult.Status.COMMITTED || result.status() == CommitResult.Status.NOT_FOUND)
                live.remove(handle);
            status = switch (result.status()) {
                case COMMITTED -> 0;
                case SHORTAGE -> 1;
                default -> 2;
            };
            return status;
        } catch (RuntimeException failure) {
            // An exception from a provider after extraction is not evidence that it did no work.
            release(ctx, handle);
            throw new IllegalStateException(PlcRequests.UNCONFIRMED, failure);
        } finally {
            if (id != null) {
                withdrawals.put(id.chassis(), new Receipt(id, held.source, name(held.template), held.count,
                        0, handle, status, before, after));
                setDirty();
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("next", next);
        write(tag, "reserves", reserves);
        write(tag, "withdrawals", withdrawals);
        return tag;
    }

    private static void write(CompoundTag tag, String key, Map<UUID, Receipt> records) {
        var list = new ListTag();
        for (var r : records.values()) {
            var row = new CompoundTag();
            row.putUUID("chassis", r.id.chassis());
            row.putLong("boot", r.id.boot());
            row.putLong("seq", r.id.sequence());
            row.putLong("pos", r.source.asLong());
            row.putString("item", r.item);
            row.putInt("qty", r.count);
            row.putInt("ttl", r.ttl);
            row.putInt("handle", r.handle);
            row.putInt("status", r.status);
            row.putLong("before", r.before);
            row.putLong("after", r.after);
            list.add(row);
        }
        tag.put(key, list);
    }

    static PlcInventory load(CompoundTag tag, HolderLookup.Provider registries) {
        var stock = new PlcInventory();
        stock.next = Math.max(1, tag.getInt("next"));
        stock.read(tag, "reserves", stock.reserves);
        stock.read(tag, "withdrawals", stock.withdrawals);
        return stock;
    }

    private void read(CompoundTag tag, String key, Map<UUID, Receipt> records) {
        var list = tag.getList(key, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            var row = list.getCompound(i);
            if (!row.hasUUID("chassis")) continue;
            var id = new RequestId(row.getUUID("chassis"), row.getLong("boot"), row.getLong("seq"));
            int handle = row.getInt("handle");
            if (handle >= next) next = handle == Integer.MAX_VALUE ? handle : handle + 1;
            int status = row.getInt("status");
            long before = row.getLong("before"), after = row.getLong("after");
            int count = row.getInt("qty"), ttl = row.getInt("ttl");
            boolean reservation = records == reserves;
            if (!row.contains("status", Tag.TAG_INT) || status < 0 || status > 2 || handle <= 0
                    || !row.contains("boot", Tag.TAG_LONG) || !row.contains("seq", Tag.TAG_LONG)
                    || id.boot() < 0 || id.sequence() <= 0 || before < 0 || after < 0
                    || (reservation ? ttl <= 0 || status != 0 : ttl != 0)
                    || before - after != (reservation || status != 0 ? 0 : count)
                    || !row.contains("pos", Tag.TAG_LONG) || !row.contains("before", Tag.TAG_LONG)
                    || !row.contains("after", Tag.TAG_LONG) || row.getString("item").isEmpty()
                    || count <= 0 || records.containsKey(id.chassis())) status = UNKNOWN;
            records.put(id.chassis(), new Receipt(id, BlockPos.of(row.getLong("pos")), row.getString("item"),
                    count, ttl, handle, status, before, after));
        }
    }
}
