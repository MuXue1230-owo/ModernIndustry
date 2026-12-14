package io.github.muxue1230.mi.api.room;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;

/**
 * 一个已封闭的房间（多方块框架 3.4）。房间控制器扫描封闭后用 {@link RoomApi#publish} 登记，
 * 房间里的设施通过 {@link RoomApi#property} 读它的环境属性（洁净度、温度、气体成分……）。
 *
 * @since 0.6.0
 */
@ApiStatus.Experimental
public interface Room {
    RoomType type();

    /** 房间控制器所在位置（同一维度里唯一）。 */
    BlockPos controller();

    /** 内部空气格数（立方米）。 */
    int volume();

    /** 这一格是否在房间内部。 */
    boolean contains(BlockPos pos);

    /** 房间属性；默认取房间类型的静态属性，没有的为 0。控制器可以覆盖它给出动态值（如换气完成后的洁净度）。 */
    default double property(ResourceLocation key) {
        return type().properties().getOrDefault(key, 0.0);
    }
}
