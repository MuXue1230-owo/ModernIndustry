package io.github.muxue1230.mi.machines.logic;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 机加工中心的工位调度（设施规格 4.2）：每台机床是一个工位，一次夹一个零件。
 * 零件按配方的工序顺序在工位之间流转：做完一道就去找下一道工序的空闲机床，找不到就进中转料架等，
 * 把机床腾出来（料架容量 = 工位数，所以工序顺序交叉的零件也不会互相卡死）。
 * 同种机床多台时并行；产能由最慢的那道工序 / 机床数决定。不依赖 Minecraft 世界。
 *
 * @param <R> 配方
 */
public final class JobShop<R> {
    /** 外部环境：取料开新件、出件、供能、配方的工序。 */
    public interface Env<R> {
        /** 有空闲的 firstOp 机床：找一条第一道工序是 firstOp 且原料齐的配方，扣原料并返回；没有返回 null。 */
        @Nullable R start(String firstOp);

        /** 配方的工序：(机床种类, tick) 列表。 */
        List<Op> ops(R recipe);

        /** 成品出料。@return 是否放得下 */
        boolean emit(R recipe);

        /** Optional measurements move with the piece through machine changes and the rack. */
        default @Nullable ProductionLot openedLot() { return null; }

        default void advance(R recipe, @Nullable ProductionLot lot, int ticks) {}

        default boolean emit(R recipe, @Nullable ProductionLot lot) { return emit(recipe); }

        /** 给 working 台正在加工的机床供能 dt tick。@return 是否够 */
        boolean power(int working, int dt);
    }

    public record Op(String type, int ticks) {}

    static final class Piece<R> {
        final R recipe;
        /** 当前（或下一道待做）工序的序号。 */
        int op;
        int progress;
        @Nullable ProductionLot lot;

        Piece(R recipe) {
            this.recipe = recipe;
        }
    }

    /** 机床种类 → 各台机床上夹着的零件（null 为空闲）。 */
    private final Map<String, List<Piece<R>>> machines = new LinkedHashMap<>();
    private final List<Piece<R>> rack = new ArrayList<>();
    private long completed;
    private int working;

    /** 按各种机床的台数重建工位；台数减少时被拆掉的机床上的零件放回料架。 */
    public void resize(Map<String, Integer> counts) {
        for (var e : counts.entrySet()) {
            List<Piece<R>> list = machines.computeIfAbsent(e.getKey(), k -> new ArrayList<>());
            while (list.size() < e.getValue()) list.add(null);
            while (list.size() > e.getValue()) {
                Piece<R> p = list.removeLast();
                if (p != null) rack.add(p);
            }
        }
        for (var e : machines.entrySet()) {
            if (!counts.containsKey(e.getKey())) {
                for (Piece<R> p : e.getValue()) if (p != null) rack.add(p);
                e.getValue().clear();
            }
        }
    }

    public int stations() {
        int n = 0;
        for (List<Piece<R>> l : machines.values()) n += l.size();
        return n;
    }

    public int pieces() {
        int n = rack.size();
        for (List<Piece<R>> l : machines.values()) for (Piece<R> p : l) if (p != null) n++;
        return n;
    }

    public int rackSize() {
        return rack.size();
    }

    public int working() {
        return working;
    }

    public long completed() {
        return completed;
    }

    /** @return 状态是否变化（需要存盘） */
    public boolean tick(Env<R> env, int dt) {
        boolean changed = false;
        // 1. 加工：每台夹着零件、且零件当前工序就是这种机床的，推进进度
        int busy = 0;
        for (var e : machines.entrySet()) {
            for (Piece<R> p : e.getValue()) {
                if (p != null && p.op < env.ops(p.recipe).size() && env.ops(p.recipe).get(p.op).type().equals(e.getKey())) busy++;
            }
        }
        working = busy > 0 && env.power(busy, dt) ? busy : 0;
        if (working > 0) {
            for (var e : machines.entrySet()) {
                for (Piece<R> p : e.getValue()) {
                    if (p == null || p.op >= env.ops(p.recipe).size()) continue;
                    Op op = env.ops(p.recipe).get(p.op);
                    if (!op.type().equals(e.getKey())) continue;
                    env.advance(p.recipe, p.lot, Math.min(dt, op.ticks() - p.progress));
                    p.progress += dt;
                    if (p.progress >= op.ticks()) {
                        p.op++;
                        p.progress = 0;
                    }
                    changed = true;
                }
            }
        }
        // 2. 流转：做完的零件出料；该换机床的零件先找空闲机床，没有就进料架
        for (var e : machines.entrySet()) {
            List<Piece<R>> list = e.getValue();
            for (int i = 0; i < list.size(); i++) {
                Piece<R> p = list.get(i);
                if (p == null) continue;
                List<Op> ops = env.ops(p.recipe);
                if (p.op >= ops.size()) {
                    if (env.emit(p.recipe, p.lot)) {
                        list.set(i, null);
                        completed++;
                        changed = true;
                    }
                    continue;
                }
                String next = ops.get(p.op).type();
                if (next.equals(e.getKey())) continue;
                list.set(i, null);
                if (!place(p, next)) rack.add(p);
                changed = true;
            }
        }
        // 3. 料架上的零件（先到先上）去空闲机床；做完的直接出料
        for (var it = rack.iterator(); it.hasNext(); ) {
            Piece<R> p = it.next();
            List<Op> ops = env.ops(p.recipe);
            if (p.op >= ops.size()) {
                if (env.emit(p.recipe, p.lot)) {
                    it.remove();
                    completed++;
                    changed = true;
                }
            } else if (place(p, ops.get(p.op).type())) {
                it.remove();
                changed = true;
            }
        }
        // 4. 空闲机床开新件（料架满时不开，留出中转余量）
        for (var e : machines.entrySet()) {
            List<Piece<R>> list = e.getValue();
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i) != null || rack.size() >= stations()) continue;
                R r = env.start(e.getKey());
                if (r == null) break;
                Piece<R> piece = new Piece<>(r);
                piece.lot = env.openedLot();
                list.set(i, piece);
                changed = true;
            }
        }
        return changed;
    }

    private boolean place(Piece<R> p, String type) {
        List<Piece<R>> list = machines.get(type);
        if (list == null) return false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == null) {
                list.set(i, p);
                return true;
            }
        }
        return false;
    }

    public CompoundTag save(Function<R, String> id) {
        CompoundTag tag = new CompoundTag();
        ListTag all = new ListTag();
        for (var e : machines.entrySet()) {
            for (int i = 0; i < e.getValue().size(); i++) {
                Piece<R> p = e.getValue().get(i);
                if (p != null) all.add(piece(p, id, e.getKey(), i));
            }
        }
        for (Piece<R> p : rack) all.add(piece(p, id, "", -1));
        tag.put("pieces", all);
        tag.putLong("completed", completed);
        return tag;
    }

    private static <R> CompoundTag piece(Piece<R> p, Function<R, String> id, String machine, int slot) {
        CompoundTag t = new CompoundTag();
        t.putString("recipe", id.apply(p.recipe));
        t.putInt("op", p.op);
        t.putInt("progress", p.progress);
        if (p.lot != null) p.lot.save(t);
        t.putString("machine", machine);
        t.putInt("slot", slot);
        return t;
    }

    /** 读档：配方已被删除的零件丢弃；原机床不在了的零件放进料架。须在 {@link #resize} 之后调用。 */
    public void load(CompoundTag tag, Function<String, @Nullable R> byId) {
        rack.clear();
        for (List<Piece<R>> l : machines.values()) l.replaceAll(x -> null);
        for (Tag t : tag.getList("pieces", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            R r = byId.apply(c.getString("recipe"));
            if (r == null) continue;
            Piece<R> p = new Piece<>(r);
            p.op = c.getInt("op");
            p.progress = c.getInt("progress");
            p.lot = ProductionLot.load(c);
            List<Piece<R>> l = machines.get(c.getString("machine"));
            int slot = c.getInt("slot");
            if (l != null && slot >= 0 && slot < l.size() && l.get(slot) == null) l.set(slot, p);
            else rack.add(p);
        }
        completed = tag.getLong("completed");
    }
}
