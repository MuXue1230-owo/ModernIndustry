package io.github.muxue1230.mi.api.room;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 房间框架（多方块框架 3.4 空间式结构，issue #3 P2）：注册房间类型、登记已封闭的房间、查询某一格的房间环境。
 * <p>
 * 用法：控制器方块实体用 {@link RoomScanner} 分帧扫描，封闭后 {@link #publish}，失效或拆除时 {@link #withdraw}；
 * 房间里的设施用 {@link #property} 读环境。MI 的洁净室就是这样做的（类型 {@code mi:cleanroom}，属性 {@link #CLEANLINESS}）。
 *
 * @since 0.6.0
 */
@ApiStatus.Experimental
public class RoomApi {
    /** 洁净度加成（工艺条件 {@code cleanliness} 读它，和设施自己的过滤单元相加）。 */
    public static final ResourceLocation CLEANLINESS = ResourceLocation.fromNamespaceAndPath("mi", "cleanliness");
    /** 室温，0.1 K。 */
    public static final ResourceLocation TEMPERATURE = ResourceLocation.fromNamespaceAndPath("mi", "temperature");

    private final Map<ResourceLocation, RoomType> codeTypes = new ConcurrentHashMap<>();
    private volatile Map<ResourceLocation, RoomType> dataTypes = Map.of();
    private final Map<ResourceKey<Level>, Map<BlockPos, Room>> rooms = new ConcurrentHashMap<>();

    /** 代码登记房间类型；同 id 重复登记抛出 IllegalStateException。 */
    public void registerType(RoomType type) {
        if (codeTypes.putIfAbsent(type.id(), type) != null) throw new IllegalStateException("房间类型重复注册：" + type.id());
    }

    /** 数据包（结构 JSON 里的 spatial 定义）优先，其次代码登记。 */
    public Optional<RoomType> type(ResourceLocation id) {
        RoomType t = dataTypes.get(id);
        return Optional.ofNullable(t != null ? t : codeTypes.get(id));
    }

    /** 以这个方块为控制器的房间类型（只看数据包定义）。 */
    public Optional<RoomType> typeFor(Block controller) {
        for (RoomType t : dataTypes.values()) if (t.controller().isPresent() && t.controller().get() == controller) return Optional.of(t);
        return Optional.empty();
    }

    public Collection<RoomType> types() {
        Map<ResourceLocation, RoomType> all = new LinkedHashMap<>(codeTypes);
        all.putAll(dataTypes);
        return List.copyOf(all.values());
    }

    /** 数据包重载时由 MI Core 调用。 */
    @ApiStatus.Internal
    public void setDataTypes(Map<ResourceLocation, RoomType> types) {
        dataTypes = Map.copyOf(types);
    }

    /** 登记（或替换）一个已封闭的房间。 */
    public void publish(Level level, Room room) {
        rooms.computeIfAbsent(level.dimension(), k -> new ConcurrentHashMap<>()).put(room.controller().immutable(), room);
    }

    /** 撤销某个控制器的房间（漏气、拆除、断电不需要撤销，由控制器的动态属性给 0 即可）。 */
    public void withdraw(Level level, BlockPos controller) {
        Map<BlockPos, Room> m = rooms.get(level.dimension());
        if (m != null) m.remove(controller);
    }

    public Optional<Room> room(Level level, BlockPos controller) {
        Map<BlockPos, Room> m = rooms.get(level.dimension());
        return m == null ? Optional.empty() : Optional.ofNullable(m.get(controller));
    }

    /** 包含这一格的所有房间（房间可以嵌套或重叠）。 */
    public List<Room> roomsAt(Level level, BlockPos pos) {
        Map<BlockPos, Room> m = rooms.get(level.dimension());
        if (m == null) return List.of();
        List<Room> out = new ArrayList<>();
        for (Room r : m.values()) if (r.contains(pos)) out.add(r);
        return out;
    }

    /** 这一格的房间属性：所在各房间里取最大值，不在房间里为 0。 */
    public double property(Level level, BlockPos pos, ResourceLocation key) {
        Map<BlockPos, Room> m = rooms.get(level.dimension());
        if (m == null) return 0;
        double best = 0;
        for (Room r : m.values()) if (r.contains(pos)) best = Math.max(best, r.property(key));
        return best;
    }

    /** 服务器关闭时由 MI Core 调用，免得换存档后留下上个存档的房间。 */
    @ApiStatus.Internal
    public void clear() {
        rooms.clear();
    }
}
