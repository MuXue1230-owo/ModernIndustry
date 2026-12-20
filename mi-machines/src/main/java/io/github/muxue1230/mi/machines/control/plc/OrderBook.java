package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.api.plc.PlcContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * 订单簿（主规格 5.5）：玩家在工厂中控上录入产品、数量、优先级和期限，PLC 用 mi:order_* 指令读取、登记交付。
 * 订单簿只记账，不安排生产。
 */
public final class OrderBook {
    public static final int MAX_ORDERS = 64;

    public static final class Order {
        public final int id;
        public final ResourceLocation item;
        public final int quantity;
        public final int priority;
        /** 截止的游戏刻；0 = 不限。 */
        public final long deadline;
        public int delivered;

        Order(int id, ResourceLocation item, int quantity, int priority, long deadline, int delivered) {
            this.id = id;
            this.item = item;
            this.quantity = quantity;
            this.priority = priority;
            this.deadline = deadline;
            this.delivered = delivered;
        }

        /** Only the most recent delivery per sender is needed. Older replays need manual reconciliation. */
        private record Delivery(long boot, long sequence, int quantity, int before, int after) {}
        private final Map<UUID, Delivery> receipts = new LinkedHashMap<>();

        int deliver(int amount, PlcContext.RequestId request) {
            if (amount < 0) throw new IllegalArgumentException("INVALID_QUANTITY");
            if (request != null) {
                var last = receipts.get(request.chassis());
                if (last != null && (request.boot() < last.boot || request.boot() == last.boot
                        && request.sequence() <= last.sequence)) {
                    if (request.boot() == last.boot && request.sequence() == last.sequence && last.quantity == amount) {
                        return quantity - last.after;
                    }
                    throw new IllegalStateException("PLC_REQUEST_UNCONFIRMED");
                }
            }
            int before = delivered;
            delivered += Math.min(remaining(), amount);
            if (request != null) receipts.put(request.chassis(),
                    new Delivery(request.boot(), request.sequence(), amount, before, delivered));
            return remaining();
        }

        private void writeReceipts(CompoundTag tag) {
            if (receipts.isEmpty()) return;
            var rows = new ListTag();
            receipts.forEach((chassis, delivery) -> {
                var row = new CompoundTag();
                row.putUUID("chassis", chassis);
                row.putLong("boot", delivery.boot);
                row.putLong("seq", delivery.sequence);
                row.putInt("qty", delivery.quantity);
                row.putInt("before", delivery.before);
                row.putInt("after", delivery.after);
                rows.add(row);
            });
            tag.put("receipts", rows);
        }

        private void readReceipts(CompoundTag tag) {
            for (var entry : tag.getList("receipts", Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) entry;
                if (!row.hasUUID("chassis")) continue;
                var delivery = new Delivery(row.getLong("boot"), row.getLong("seq"), row.getInt("qty"),
                        row.getInt("before"), row.getInt("after"));
                if (delivery.boot < 0 || delivery.sequence <= 0 || delivery.quantity < 0
                        || delivery.before < 0 || delivery.before > delivery.after || delivery.after > delivered
                        || delivery.after - delivery.before != Math.min(quantity - delivery.before, delivery.quantity)) {
                    // A damaged receipt must not make the same request eligible for another delivery.
                    delivery = new Delivery(Long.MAX_VALUE, Long.MAX_VALUE, 0, 0, 0);
                }
                receipts.put(row.getUUID("chassis"), delivery);
            }
        }

        /** Only show a change if it ends at the current balance. Old worlds may have no receipt. */
        OptionalInt previousDelivered() {
            return receipts.values().stream().filter(r -> r.after == delivered && r.after > r.before)
                    .mapToInt(Delivery::before).findFirst();
        }

        public int remaining() {
            return Math.max(0, quantity - delivered);
        }

        public boolean done() {
            return delivered >= quantity;
        }
    }

    private final List<Order> orders = new ArrayList<>();
    private int nextId = 1;

    public List<Order> all() {
        return orders;
    }

    /** 未完成的订单：优先级高的在前，同级按期限早的在前，再按录入顺序。 */
    public List<Order> open() {
        List<Order> out = new ArrayList<>();
        for (Order o : orders) if (!o.done()) out.add(o);
        out.sort(Comparator.comparingInt((Order o) -> -o.priority)
                .thenComparingLong(o -> o.deadline == 0 ? Long.MAX_VALUE : o.deadline).thenComparingInt(o -> o.id));
        return out;
    }

    /** Per-menu filter. An empty '?' returns to the queue. Query input must never mutate orders. */
    public static final class Lookup {
        private int id;

        public int id() { return id; }

        public boolean accept(String text) {
            id = 0;
            String entry = text.strip();
            if (!entry.startsWith("?")) return false;
            String suffix = entry.substring(1).strip();
            if (!suffix.isEmpty()) {
                try {
                    int number = Integer.parseInt(suffix);
                    id = number > 0 ? number : -1;
                } catch (NumberFormatException ignored) {
                    id = -1;
                }
            }
            return true;
        }
    }

    public Order byId(int id) {
        for (Order o : orders) if (o.id == id) return o;
        return null;
    }

    /**
     * 解析一行订单：「物品 数量 [优先级] [期限分钟]」，如 {@code mi:steel_ingot 64 2 30}。
     * @return 新订单；格式不对抛 IllegalArgumentException（消息给玩家看）
     */
    public Order add(String line, long now) {
        String[] t = line.trim().split("\\s+");
        if (t.length < 2) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.order_format"));
        if (orders.size() >= MAX_ORDERS) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.order_limit", MAX_ORDERS));
        ResourceLocation id = ResourceLocation.tryParse(t[0].contains(":") ? t[0].toLowerCase(Locale.ROOT) : "minecraft:" + t[0].toLowerCase(Locale.ROOT));
        if (id == null || BuiltInRegistries.ITEM.get(id) == Items.AIR) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.no_item", t[0]));
        int qty, prio = 0;
        long deadline = 0;
        try {
            qty = Integer.parseInt(t[1]);
            if (t.length > 2) prio = Integer.parseInt(t[2]);
            if (t.length > 3) deadline = now + Math.round(Double.parseDouble(t[3]) * 60 * 20);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.order_numbers"));
        }
        if (qty <= 0) throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.order_quantity"));
        if (nextId == Integer.MAX_VALUE)
            throw new IllegalArgumentException(io.github.muxue1230.mi.core.gui.MiText.key("mi.error.order_id_exhausted"));
        Order o = new Order(nextId++, id, qty, prio, deadline, 0);
        orders.add(o);
        return o;
    }

    public boolean remove(int id) {
        return orders.removeIf(o -> o.id == id);
    }

    /** 清掉已完成的订单。 */
    public int purgeDone() {
        int n = orders.size();
        orders.removeIf(Order::done);
        return n - orders.size();
    }

    public static Item item(Order o) {
        return BuiltInRegistries.ITEM.get(o.item);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("next", nextId);
        ListTag list = new ListTag();
        for (Order o : orders) {
            CompoundTag t = new CompoundTag();
            t.putInt("id", o.id);
            t.putString("item", o.item.toString());
            t.putInt("qty", o.quantity);
            t.putInt("prio", o.priority);
            t.putLong("deadline", o.deadline);
            t.putInt("delivered", o.delivered);
            o.writeReceipts(t);
            list.add(t);
        }
        tag.put("orders", list);
        return tag;
    }

    public void load(CompoundTag tag) {
        orders.clear();
        nextId = Math.max(1, tag.getInt("next"));
        for (Tag x : tag.getList("orders", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) x;
            ResourceLocation id = ResourceLocation.tryParse(t.getString("item"));
            int number = t.getInt("id");
            if (number >= nextId) nextId = number == Integer.MAX_VALUE ? number : number + 1;
            if (id == null) continue;
            var order = new Order(number, id, t.getInt("qty"), t.getInt("prio"), t.getLong("deadline"), t.getInt("delivered"));
            order.readReceipts(t);
            orders.add(order);
        }
    }
}
