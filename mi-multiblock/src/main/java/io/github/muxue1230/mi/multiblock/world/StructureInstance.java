package io.github.muxue1230.mi.multiblock.world;

import io.github.muxue1230.mi.api.capability.CapabilitySet;
import io.github.muxue1230.mi.api.multiblock.PortInfo;
import io.github.muxue1230.mi.multiblock.Transform;
import io.github.muxue1230.mi.multiblock.block.AxisAlignedMember;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties;
import io.github.muxue1230.mi.multiblock.definition.BlockMatcher;
import io.github.muxue1230.mi.multiblock.definition.Cell;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.multiblock.match.MatchResult;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;

/**
 * 一个已成型（或因区块未加载而挂起）结构的运行时缓存。持久数据全部在控制器方块实体里；
 * 这里的成员集合、端口表、能力集都可以由「定义 + 变换 + 段数」重新算出。
 */
public final class StructureInstance {
    private final int id;
    private final ControllerBlockEntity controller;
    private StructureDefinition definition;
    private Transform transform;
    private int[] segmentCounts;
    private Long2ObjectOpenHashMap<BlockMatcher> members;
    private final LongOpenHashSet memberChunks = new LongOpenHashSet();
    private List<PortInfo> ports = List.of();
    private List<MatchResult.ModuleEntry> modules = List.of();
    private CapabilitySet capabilities;
    private boolean suspended;
    private boolean idle;
    private boolean needsFullCheck;
    private long lastTick;
    private boolean active;
    // /mi profile：业务逻辑耗时统计（纳秒），从上次重置起
    private long profNanos;
    private long profMaxNanos;
    private int profTicks;

    public StructureInstance(int id, ControllerBlockEntity controller, MatchResult result, long gameTime) {
        this.id = id;
        this.controller = controller;
        this.lastTick = gameTime;
        apply(result);
    }

    /** 从存档恢复：只按布局计算成员位置，端口与模块在延迟一致性校验时补齐。 */
    public StructureInstance(int id, ControllerBlockEntity controller, StructureDefinition def, Transform t,
                             int[] segmentCounts, long gameTime) {
        this.id = id;
        this.controller = controller;
        this.definition = def;
        this.transform = t;
        this.segmentCounts = segmentCounts.clone();
        this.members = new Long2ObjectOpenHashMap<>();
        for (Cell c : def.layout(segmentCounts)) {
            if (!c.matcher().indexed()) continue;
            members.put(t.applyLong(controller.getBlockPos(), c.x(), c.y(), c.z()), c.matcher());
        }
        this.capabilities = def.capabilities();
        this.lastTick = gameTime;
        this.needsFullCheck = true;
        recomputeChunks();
    }

    public void apply(MatchResult r) {
        this.definition = r.definition();
        this.transform = r.transform();
        this.segmentCounts = r.segmentCounts().clone();
        this.members = r.members();
        this.ports = List.copyOf(r.ports());
        this.modules = List.copyOf(r.modules());
        this.capabilities = r.capabilities();
        this.needsFullCheck = false;
        recomputeChunks();
    }

    private void recomputeChunks() {
        memberChunks.clear();
        for (long p : members.keySet()) memberChunks.add(StructureIndex.chunkKey(p));
    }

    /** 设置成员方块的 formed / active 外观；只通知客户端、不触发邻居更新。调用方负责抑制复验入队。 */
    void applyVisual(boolean formed, boolean active) {
        var level = controller.getLevel();
        if (level == null) return;
        // 机组纵向：控制器朝向所在的水平轴（AxisAlignedMember 成员对齐到它）
        var axis = controller.getBlockState().getOptionalValue(BlockStateProperties.HORIZONTAL_FACING)
                .map(net.minecraft.core.Direction::getAxis).orElse(null);
        for (long key : members.keySet()) {
            BlockPos pos = BlockPos.of(key);
            if (!level.isLoaded(pos)) continue;
            BlockState s = level.getBlockState(pos);
            BlockState n = s;
            if (n.hasProperty(MiBlockStateProperties.FORMED)) n = n.setValue(MiBlockStateProperties.FORMED, formed);
            if (n.hasProperty(MiBlockStateProperties.ACTIVE)) n = n.setValue(MiBlockStateProperties.ACTIVE, formed && active);
            if (formed && axis != null && n.getBlock() instanceof AxisAlignedMember
                    && n.hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) n = n.setValue(BlockStateProperties.HORIZONTAL_AXIS, axis);
            if (n != s) level.setBlock(pos, n, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        this.active = formed && active;
    }

    public int id() { return id; }
    public ControllerBlockEntity controller() { return controller; }
    public StructureDefinition definition() { return definition; }
    public void setDefinition(StructureDefinition def) { this.definition = def; }
    public Transform transform() { return transform; }
    public int[] segmentCounts() { return segmentCounts; }
    public Long2ObjectOpenHashMap<BlockMatcher> members() { return members; }
    public LongOpenHashSet memberChunks() { return memberChunks; }
    public List<PortInfo> ports() { return ports; }
    public List<MatchResult.ModuleEntry> modules() { return modules; }
    public CapabilitySet capabilities() { return capabilities; }
    public boolean suspended() { return suspended; }
    public void setSuspended(boolean s) { suspended = s; }
    public boolean idle() { return idle; }
    public void setIdle(boolean idle) { this.idle = idle; }
    public boolean needsFullCheck() { return needsFullCheck; }
    public void setNeedsFullCheck(boolean b) { needsFullCheck = b; }
    public long lastTick() { return lastTick; }

    public void recordTick(long nanos) {
        profNanos += nanos;
        profTicks++;
        if (nanos > profMaxNanos) profMaxNanos = nanos;
    }

    public long profNanos() { return profNanos; }
    public long profMaxNanos() { return profMaxNanos; }
    public int profTicks() { return profTicks; }

    public void resetProfile() {
        profNanos = 0;
        profMaxNanos = 0;
        profTicks = 0;
    }
    void setLastTick(long t) { lastTick = t; }
    /** 从挂起恢复时调用：挂起期间不算运行时间，下一次调度的 dt 从这里起算。 */
    public void restartClock(long gameTime) { lastTick = gameTime; }
    public boolean active() { return active; }

    void updateSummary(List<PortInfo> ports, List<MatchResult.ModuleEntry> modules, CapabilitySet caps) {
        this.ports = List.copyOf(ports);
        this.modules = List.copyOf(modules);
        this.capabilities = caps;
    }

    public boolean allChunksLoaded() {
        var level = controller.getLevel();
        if (level == null) return false;
        for (long ck : memberChunks) {
            if (!level.hasChunk(ChunkPos.getX(ck), ChunkPos.getZ(ck))) return false;
        }
        return true;
    }
}
