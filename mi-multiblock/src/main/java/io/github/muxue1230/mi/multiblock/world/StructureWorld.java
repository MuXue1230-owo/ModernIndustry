package io.github.muxue1230.mi.multiblock.world;

import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.multiblock.StructureRegistry;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.definition.BlockMatcher;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.multiblock.match.MatchError;
import io.github.muxue1230.mi.multiblock.match.MatchResult;
import io.github.muxue1230.mi.multiblock.match.StructureMatcher;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntLinkedOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * 每维度一个的多方块运行时（多方块框架第 4、5、9 节）：位置索引、待复验队列、区块追踪和调度器。
 * <p>
 * 每个服务端 tick 末尾依次：激活刚加载的控制器 → 处理待复验队列 → 延迟一致性校验 → 按桶 tick 运行中的结构。
 * 所有世界读写都在服务端主线程。
 */
public final class StructureWorld {
    private static final int[] INTERVALS = {1, 2, 4, 10, 20};
    /** IDLE 结构的兜底轮询间隔：端口收到物料会立即唤醒，这里只处理没有经过端口的变化（冷却、配方重载）。 */
    private static final int IDLE_POLL = 100;
    private static final int MAX_DT = 1200;
    /** 挂起结构的兜底巡检周期 tick。 */
    static final int SUSPENDED_SWEEP = 100;

    private final ServerLevel level;
    private final StructureIndex index;
    private final Int2ObjectLinkedOpenHashMap<StructureInstance> live = new Int2ObjectLinkedOpenHashMap<>();
    private final Long2ObjectOpenHashMap<IntOpenHashSet> chunkToLive = new Long2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<LongArrayList> changes = new Int2ObjectOpenHashMap<>();
    private final IntLinkedOpenHashSet loadRechecks = new IntLinkedOpenHashSet();
    private final ArrayDeque<ControllerBlockEntity> activations = new ArrayDeque<>();
    private final List<Runnable> deferred = new ArrayList<>();
    private final ObjectArrayList<StructureInstance> tickList = new ObjectArrayList<>();
    private boolean tickListDirty = true;
    private int tickCursor;
    private int suppress;
    /** 未成型的控制器 → 监听半径：半径内有方块变化就在下次 tick 末尾自动尝试成型（不用最后放控制器）。 */
    private final it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap watched = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap();
    private final it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet watchDirty = new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet();
    /** 连续摆放时攒一下再试：最多每 WATCH_DEBOUNCE tick 处理一次。 */
    static final int WATCH_DEBOUNCE = 5;
    private int seenGeneration;

    StructureWorld(ServerLevel level) {
        this.level = level;
        this.index = level.getDataStorage().computeIfAbsent(StructureIndex.factory(), StructureIndex.FILE_ID);
        this.seenGeneration = StructureRegistry.INSTANCE.generation();
    }

    public ServerLevel level() {
        return level;
    }

    public StructureIndex index() {
        return index;
    }

    public StructureInstance live(int id) {
        return live.get(id);
    }

    /** pos 处的成员属于哪个已成型且在运行的结构；没有则为 null。 */
    public StructureInstance structureAt(BlockPos pos) {
        int id = index.get(pos.asLong());
        return id == 0 ? null : live.get(id);
    }

    /** 端口收到物料时调用：把空闲的结构立即放回调度（多方块框架 5：IDLE 被移出调度桶直到被唤醒）。 */
    public void wake(BlockPos memberPos) {
        StructureInstance inst = structureAt(memberPos);
        if (inst != null) inst.setIdle(false);
    }

    /** 当前已注册的结构实例（只读快照），供 /mi profile 等诊断用。 */
    public List<StructureInstance> liveInstances() {
        return List.copyOf(live.values());
    }

    public int liveCount() {
        return live.size();
    }

    // ---------------- 变更捕获（多方块框架 4.2）----------------

    /** 来自 LevelChunk#setBlockState 注入：只做 O(1) 查找并入队，绝不在这里复验。 */
    public void onBlockChanged(BlockPos pos, BlockState oldState, BlockState newState) {
        if (suppress > 0) return;
        if (!watched.isEmpty()) {
            for (var e : watched.long2IntEntrySet()) {
                long c = e.getLongKey();
                int r = e.getIntValue();
                if (Math.abs(BlockPos.getX(c) - pos.getX()) <= r && Math.abs(BlockPos.getY(c) - pos.getY()) <= r
                        && Math.abs(BlockPos.getZ(c) - pos.getZ()) <= r && c != pos.asLong()) watchDirty.add(c);
            }
        }
        long key = pos.asLong();
        int id = index.get(key);
        if (id == 0) return;
        changes.computeIfAbsent(id, k -> new LongArrayList()).add(key);
    }

    /** 框架自己修改成员方块（外观属性）时调用，变更不会进入复验队列。 */
    public void runSuppressed(Runnable r) {
        suppress++;
        try {
            r.run();
        } finally {
            suppress--;
        }
    }

    /** 排队掉落：同一位置的同种物品先合并成满堆，tick 末尾按配置每 tick 生成若干堆。 */
    public void queueDrop(BlockPos pos, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack left = stack.copy();
        for (QueuedDrop q : dropQueue) {
            if (left.isEmpty()) return;
            if (!q.pos.equals(pos) || !ItemStack.isSameItemSameComponents(q.stack, left)) continue;
            int n = Math.min(left.getCount(), q.stack.getMaxStackSize() - q.stack.getCount());
            if (n <= 0) continue;
            q.stack.grow(n);
            left.shrink(n);
        }
        while (!left.isEmpty()) {
            int n = Math.min(left.getCount(), left.getMaxStackSize());
            dropQueue.add(new QueuedDrop(pos.immutable(), left.split(n)));
        }
    }

    /** 还在排队等待生成的掉落堆数（测试与调试）。 */
    public int queuedDrops() {
        return dropQueue.size();
    }

    private record QueuedDrop(BlockPos pos, ItemStack stack) {}

    private final java.util.ArrayDeque<QueuedDrop> dropQueue = new java.util.ArrayDeque<>();

    /** 未成型的控制器登记监听；成型、拆除或卸载时取消。 */
    public void watch(BlockPos controller, int radius) {
        watched.put(controller.asLong(), radius);
    }

    public void unwatch(BlockPos controller) {
        watched.remove(controller.asLong());
        watchDirty.remove(controller.asLong());
    }

    /**
     * 扳手右键结构里任意一格时找它可能属于的控制器：正在监听的未成型控制器（监听半径覆盖 pos），
     * 以及已成型、结构可达范围覆盖 pos 的控制器（模块化结构加段后点新段）。按到 pos 的距离由近到远。
     */
    public List<BlockPos> controllersNear(BlockPos pos) {
        List<BlockPos> out = new ArrayList<>();
        for (var e : watched.long2IntEntrySet()) {
            long c = e.getLongKey();
            int r = e.getIntValue();
            if (Math.abs(BlockPos.getX(c) - pos.getX()) <= r && Math.abs(BlockPos.getY(c) - pos.getY()) <= r
                    && Math.abs(BlockPos.getZ(c) - pos.getZ()) <= r) out.add(BlockPos.of(c));
        }
        for (StructureInstance inst : live.values()) {
            BlockPos c = inst.controller().getBlockPos();
            int r = inst.definition().reach();
            if (Math.abs(c.getX() - pos.getX()) <= r && Math.abs(c.getY() - pos.getY()) <= r
                    && Math.abs(c.getZ() - pos.getZ()) <= r && !out.contains(c)) out.add(c);
        }
        out.sort(java.util.Comparator.comparingDouble(c -> c.distSqr(pos)));
        return out;
    }

    /** 正在监听的未成型控制器数（测试与调试）。 */
    public int watchedCount() {
        return watched.size();
    }

    private void processWatched() {
        if (watchDirty.isEmpty() || level.getGameTime() % WATCH_DEBOUNCE != 0) return;
        long[] todo = watchDirty.toLongArray();
        watchDirty.clear();
        for (long c : todo) {
            BlockPos pos = BlockPos.of(c);
            if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof ControllerBlockEntity be)) {
                watched.remove(c);
                continue;
            }
            if (be.state() == StructureState.UNFORMED || be.state() == StructureState.INVALIDATED) be.tryForm(null, false);
        }
    }

    public void defer(Runnable r) {
        deferred.add(r);
    }

    // ---------------- 注册与区块追踪 ----------------

    public void queueActivation(ControllerBlockEntity be) {
        activations.add(be);
    }

    public void register(StructureInstance inst) {
        StructureInstance old = live.put(inst.id(), inst);
        if (old != null && old != inst) untrackChunks(old);
        for (long ck : inst.memberChunks()) chunkToLive.computeIfAbsent(ck, k -> new IntOpenHashSet()).add(inst.id());
        tickListDirty = true;
    }

    public void unregister(StructureInstance inst) {
        if (live.get(inst.id()) == inst) {
            live.remove(inst.id());
            untrackChunks(inst);
            changes.remove(inst.id());
            tickListDirty = true;
        }
    }

    private void untrackChunks(StructureInstance inst) {
        for (long ck : inst.memberChunks()) {
            IntOpenHashSet set = chunkToLive.get(ck);
            if (set != null) {
                set.remove(inst.id());
                if (set.isEmpty()) chunkToLive.remove(ck);
            }
        }
    }

    public void onChunkLoad(ChunkPos pos) {
        IntOpenHashSet ids = chunkToLive.get(pos.toLong());
        if (ids != null) loadRechecks.addAll(ids);
    }

    public void onChunkUnload(ChunkPos pos) {
        IntOpenHashSet ids = chunkToLive.get(pos.toLong());
        if (ids == null) return;
        for (int id : ids.toIntArray()) {
            StructureInstance inst = live.get(id);
            if (inst != null && !inst.suspended()) inst.controller().suspendForChunks(this, inst);
        }
    }

    public void visual(StructureInstance inst, boolean formed, boolean active) {
        runSuppressed(() -> inst.applyVisual(formed, active));
    }

    // ---------------- 每 tick 末尾 ----------------

    public void tickEnd() {
        processWatched();
        // 0. 数据包重载后：定义被删除的结构变为孤儿，定义有变化的做一次完整重验
        int gen = StructureRegistry.INSTANCE.generation();
        if (gen != seenGeneration) {
            seenGeneration = gen;
            for (StructureInstance inst : new ArrayList<>(live.values())) inst.controller().onDefinitionsReloaded(this, inst);
        }
        // 1. 激活刚从存档加载的控制器
        while (!activations.isEmpty()) {
            ControllerBlockEntity be = activations.poll();
            if (!be.isRemoved() && be.getLevel() == level) be.activateFromSave(this);
        }
        // 2. 区块重新加载：成员区块全部加载后恢复运行。
        //    区块加载事件可能早于区块对 hasChunk 可见，那一次复查会落空；再加一次低频巡检兜底，
        //    保证挂起的结构在全部成员区块就绪后一定会恢复。
        if (level.getGameTime() % SUSPENDED_SWEEP == 0) {
            for (StructureInstance inst : live.values()) if (inst.suspended()) loadRechecks.add(inst.id());
        }
        if (!loadRechecks.isEmpty()) {
            for (int id : loadRechecks.toIntArray()) {
                StructureInstance inst = live.get(id);
                if (inst != null && inst.suspended() && inst.allChunksLoaded()) inst.controller().resume(this, inst);
            }
            loadRechecks.clear();
        }
        // 3. 局部复验
        if (!changes.isEmpty()) processChanges();
        // 4. 延迟一致性校验（完整匹配）
        for (StructureInstance inst : new ArrayList<>(live.values())) {
            if (inst.needsFullCheck() && !inst.suspended()) fullCheck(inst);
        }
        // 5. 延迟执行的世界修改（拆除时放置流体等）
        if (!deferred.isEmpty()) {
            List<Runnable> run = new ArrayList<>(deferred);
            deferred.clear();
            run.forEach(Runnable::run);
        }
        // 6. 排队掉落：每 tick 生成若干堆
        for (int i = 0; i < io.github.muxue1230.mi.core.config.MiServerConfig.dropStacksPerTick && !dropQueue.isEmpty(); i++) {
            QueuedDrop d = dropQueue.poll();
            if (level.isLoaded(d.pos)) {
                net.minecraft.world.Containers.dropItemStack(level, d.pos.getX() + 0.5, d.pos.getY() + 0.5, d.pos.getZ() + 0.5, d.stack);
            }
        }
        // 7. 调度
        tickStructures();
    }

    private void processChanges() {
        var snapshot = new Int2ObjectOpenHashMap<>(changes);
        changes.clear();
        for (var e : snapshot.int2ObjectEntrySet()) {
            StructureInstance inst = live.get(e.getIntKey());
            if (inst == null) continue; // 控制器未加载：加载时会做完整一致性校验
            if (inst.suspended()) {
                inst.setNeedsFullCheck(true);
                continue;
            }
            LongArrayList positions = e.getValue();
            if (positions.size() > MiServerConfig.revalidateFullThreshold) {
                inst.setNeedsFullCheck(true);
                continue;
            }
            List<MatchError> errors = new ArrayList<>();
            boolean portOrSlotChanged = false;
            for (long key : positions) {
                BlockMatcher m = inst.members().get(key);
                if (m == null) continue;
                BlockPos pos = BlockPos.of(key);
                BlockState state = level.getBlockState(pos);
                if (!m.test(state, inst.transform())) {
                    errors.add(new MatchError(pos, MatchError.Kind.WRONG_BLOCK, m.describe(),
                            net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()));
                } else if (m instanceof BlockMatcher.Port || m instanceof BlockMatcher.Slot) {
                    portOrSlotChanged = true;
                }
            }
            if (errors.isEmpty() && portOrSlotChanged) {
                var s = StructureMatcher.summarize(level, inst.definition(), inst.members(), inst.transform());
                if (s.errors().isEmpty()) {
                    inst.updateSummary(s.ports(), s.modules(), s.capabilities());
                } else {
                    for (MatchError err : s.errors()) {
                        errors.add(err.pos() == null ? new MatchError(inst.controller().getBlockPos(), err.kind(), err.expected(), err.actual()) : err);
                    }
                }
            }
            if (!errors.isEmpty()) inst.controller().invalidate(this, inst, errors);
        }
    }

    private void fullCheck(StructureInstance inst) {
        StructureDefinition def = inst.definition();
        MatchResult r = StructureMatcher.verify(level, inst.controller().getBlockPos(), inst.transform(), def,
                inst.segmentCounts(), index, inst.id());
        if (r.success()) {
            inst.apply(r);
            index.setMembers(inst.id(), r.members().keySet());
            register(inst); // 成员区块可能变化
            inst.controller().onVerified(def);
        } else if (r.errors().stream().anyMatch(e -> e.kind() == MatchError.Kind.UNLOADED)) {
            inst.setNeedsFullCheck(true); // 等区块加载后再试
        } else {
            inst.controller().invalidate(this, inst, r.errors());
        }
    }

    private void tickStructures() {
        if (live.isEmpty()) return;
        if (tickListDirty) {
            tickList.clear();
            tickList.addAll(live.values());
            tickListDirty = false;
            tickCursor = 0;
        }
        long now = level.getGameTime();
        long budget = MiServerConfig.schedulerBudgetMicros * 1_000L;
        long start = System.nanoTime();
        int n = tickList.size();
        for (int i = 0; i < n; i++) {
            int idx = (tickCursor + i) % n;
            StructureInstance inst = tickList.get(idx);
            if (inst.suspended() || inst.controller().state() != StructureState.FORMED) continue;
            // 成员区块已降到 FULL 以下（hasChunk 为假）但卸载事件还没到：这时业务逻辑里的
            // getBlockEntity / getBlockState 会同步把区块重新拉起，每 tick 反复升降级，内存随之涨爆。
            // 先挂起，区块重新就绪后由低频巡检恢复。
            if (!inst.allChunksLoaded()) {
                inst.controller().suspendForChunks(this, inst);
                continue;
            }
            int interval = normalizeInterval(inst.controller().tickInterval());
            if ((now + inst.id()) % interval != 0) continue;
            if (inst.idle() && now - inst.lastTick() < IDLE_POLL) continue;
            int dt = (int) Math.min(MAX_DT, now - inst.lastTick());
            if (dt <= 0) continue;
            inst.setLastTick(now);
            long t0 = System.nanoTime();
            try {
                inst.controller().tickLogic(inst, dt);
            } catch (RuntimeException ex) {
                MiCore.LOGGER.error("结构 {} @ {} 的业务逻辑抛出异常，已转入故障状态",
                        inst.definition().id(), inst.controller().getBlockPos(), ex);
                inst.controller().machine().fault(ReasonCode.of("logic_error"), now);
            }
            inst.recordTick(System.nanoTime() - t0);
            // 超预算：剩余结构顺延到下一 tick，它们的 dt 会自然累加，保证产量不丢
            if (System.nanoTime() - start > budget) {
                tickCursor = (idx + 1) % n;
                return;
            }
        }
    }

    static int normalizeInterval(int requested) {
        for (int v : INTERVALS) if (requested <= v) return v;
        return 20;
    }
}
