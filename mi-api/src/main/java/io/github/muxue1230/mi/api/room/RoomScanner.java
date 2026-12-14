package io.github.muxue1230.mi.api.room;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.ApiStatus;

import java.util.function.ToDoubleFunction;

/**
 * 房间泛洪扫描（多方块框架 3.4）：从控制器正面那格空气出发按格广度优先，碰到墙就停；
 * 墙以外的方块（房间里的设备）照样穿过，所以内部放东西不会让房间失效。分帧进行，每 tick 调一次 {@link #step}。
 * <p>
 * 碰到未加载的区块算漏气；体积或任一边超过上限算不封闭。扫描到的墙体格（壳层）记在 {@link #walls()}，
 * 控制器可以据此统计过滤单元之类的墙上设备。
 *
 * @since 0.6.0
 */
@ApiStatus.Experimental
public final class RoomScanner {
    public enum Result { SCANNING, SEALED, LEAK, TOO_BIG }

    private final RoomType type;
    private final BlockPos controller;
    private final LongOpenHashSet cells = new LongOpenHashSet();
    private final LongOpenHashSet walls = new LongOpenHashSet();
    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    private int minX, minY, minZ, maxX, maxY, maxZ;
    private Result result = Result.SCANNING;
    private boolean started;
    private final BlockPos start;

    /**
     * @param controller 房间控制器（嵌在墙里，本身不算房间格）
     * @param start      第一格，一般是控制器正面那格
     */
    public RoomScanner(RoomType type, BlockPos controller, BlockPos start) {
        this.type = type;
        this.controller = controller.immutable();
        this.start = start.immutable();
        minX = maxX = start.getX();
        minY = maxY = start.getY();
        minZ = maxZ = start.getZ();
    }

    /** 扫一帧，最多处理 {@link RoomType#cellsPerTick()} 格。扫完后再调用不做事。 */
    public Result step(Level level) {
        if (result != Result.SCANNING) return result;
        if (!started) {
            started = true;
            if (!level.isLoaded(start)) return result = Result.LEAK;
            if (type.isWall(level.getBlockState(start))) return result = Result.LEAK; // 正面贴着墙：没有房间
            cells.add(start.asLong());
            queue.enqueue(start.asLong());
        }
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int n = 0; n < type.cellsPerTick() && !queue.isEmpty(); n++) {
            long cur = queue.dequeueLong();
            for (Direction d : Direction.values()) {
                p.set(cur).move(d);
                long key = p.asLong();
                if (cells.contains(key) || walls.contains(key)) continue;
                if (p.equals(controller)) continue;
                if (!level.isLoaded(p)) return result = Result.LEAK;
                BlockState s = level.getBlockState(p);
                if (type.isWall(s)) {
                    walls.add(key);
                    continue;
                }
                cells.add(key);
                minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
                minY = Math.min(minY, p.getY()); maxY = Math.max(maxY, p.getY());
                minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
                if (cells.size() > type.maxVolume() || maxX - minX >= type.maxEdge()
                        || maxY - minY >= type.maxEdge() || maxZ - minZ >= type.maxEdge()) {
                    return result = Result.TOO_BIG;
                }
                queue.enqueue(key);
            }
        }
        if (queue.isEmpty()) result = Result.SEALED;
        return result;
    }

    /** 一口气扫完（测试或小房间用；大房间请分帧调用 {@link #step}）。 */
    public Result scanAll(Level level) {
        while (result == Result.SCANNING) step(level);
        return result;
    }

    public Result result() {
        return result;
    }

    public RoomType type() {
        return type;
    }

    public BlockPos controller() {
        return controller;
    }

    /** 内部空气格（只读）。 */
    public LongSet cells() {
        return LongSets.unmodifiable(cells);
    }

    /** 碰到的墙体格（壳层，只读）。 */
    public LongSet walls() {
        return LongSets.unmodifiable(walls);
    }

    public int volume() {
        return cells.size();
    }

    /** 统计壳层里符合条件的方块数，如过滤单元。 */
    public int countWalls(Level level, java.util.function.Predicate<BlockState> what) {
        int n = 0;
        for (long w : walls) if (what.test(level.getBlockState(BlockPos.of(w)))) n++;
        return n;
    }

    /**
     * 扫描封闭后生成房间，交给 {@link RoomApi#publish}。
     *
     * @param dynamic 动态属性；返回 {@link Double#NaN} 时退回房间类型的静态属性
     */
    public Room toRoom(ToDoubleFunction<ResourceLocation> dynamic) {
        if (result != Result.SEALED) throw new IllegalStateException("房间还没封闭：" + result);
        LongOpenHashSet inside = new LongOpenHashSet(cells);
        RoomType t = type;
        BlockPos c = controller;
        int v = inside.size();
        return new Room() {
            @Override public RoomType type() { return t; }
            @Override public BlockPos controller() { return c; }
            @Override public int volume() { return v; }
            @Override public boolean contains(BlockPos pos) { return inside.contains(pos.asLong()); }
            @Override public double property(ResourceLocation key) {
                double d = dynamic.applyAsDouble(key);
                return Double.isNaN(d) ? Room.super.property(key) : d;
            }
        };
    }
}
