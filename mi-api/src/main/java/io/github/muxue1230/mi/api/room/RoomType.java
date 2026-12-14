package io.github.muxue1230.mi.api.room;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.ApiStatus;

import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * 房间类型（多方块框架 3.4 空间式结构）：什么方块算墙、最大体积与边长、每 tick 扫多少格、房间的静态属性。
 * <p>
 * 两种来源：结构 JSON 里 {@code "kind": "spatial"} 的定义（数据包，整合包可改），或者代码里
 * {@link RoomApi#registerType} 登记。同一 id 两边都有时数据包优先。
 *
 * @param controller   数据包定义里的房间控制器方块；代码登记的类型可以为空
 * @param wall         墙体匹配；开着的门、活板门、栅栏门（带 {@code open=true}）一律不算墙
 * @param maxVolume    内部空气格上限，超过判定「不封闭」
 * @param maxEdge      任一边长上限
 * @param cellsPerTick 分帧扫描，每 tick 最多处理的格数
 * @param properties   房间的静态属性，如 {@code mi:temperature}；控制器可以在 {@link Room#property} 里给动态值
 *
 * @since 0.6.0
 */
@ApiStatus.Experimental
public record RoomType(ResourceLocation id, Optional<Block> controller, Predicate<BlockState> wall,
                       int maxVolume, int maxEdge, int cellsPerTick, Map<ResourceLocation, Double> properties) {
    public static final int DEFAULT_MAX_VOLUME = 32768;
    public static final int DEFAULT_MAX_EDGE = 64;
    public static final int DEFAULT_CELLS_PER_TICK = 2048;

    public RoomType {
        if (maxVolume <= 0 || maxEdge <= 0 || cellsPerTick <= 0) {
            throw new IllegalArgumentException("房间类型 " + id + "：max_volume、max_edge、cells_per_tick 都要大于 0");
        }
        properties = Map.copyOf(properties);
    }

    /** 默认上限（32768 格、边长 64、每 tick 2048 格），没有静态属性。 */
    public static RoomType of(ResourceLocation id, Predicate<BlockState> wall) {
        return new RoomType(id, Optional.empty(), wall, DEFAULT_MAX_VOLUME, DEFAULT_MAX_EDGE, DEFAULT_CELLS_PER_TICK, Map.of());
    }

    /** 这个方块是否挡得住：符合墙体匹配，而且不是开着的门。 */
    public boolean isWall(BlockState state) {
        if (!wall.test(state)) return false;
        return !state.hasProperty(BlockStateProperties.OPEN) || !state.getValue(BlockStateProperties.OPEN);
    }
}
