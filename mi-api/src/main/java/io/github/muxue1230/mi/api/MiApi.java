// mi-api：对外公开的接口、注册键、记录类型；衍生模组只依赖它
package io.github.muxue1230.mi.api;

import io.github.muxue1230.mi.api.inventory.InventoryApi;
import io.github.muxue1230.mi.api.material.MaterialRegistry;
import io.github.muxue1230.mi.api.multiblock.StructureApi;
import io.github.muxue1230.mi.api.plc.PlcApi;
import io.github.muxue1230.mi.api.storage.StorageApi;

import java.util.Objects;

/**
 * MI 对外 API 的静态入口。衍生模组只依赖 mi-api，不直接引用 Core 的实现类（主规格 0.2）。
 * 实现由 MI Core 在模组构造阶段安装。
 */
public final class MiApi {
    private static volatile StructureApi structures;
    private static volatile MaterialRegistry materials;
    private static volatile InventoryApi inventory;
    private static volatile PlcApi plc;
    private static final StorageApi STORAGE = new StorageApi();
    private static final io.github.muxue1230.mi.api.room.RoomApi ROOMS = new io.github.muxue1230.mi.api.room.RoomApi();

    private MiApi() {}

    public static StructureApi structures() {
        return Objects.requireNonNull(structures, "MI Core 尚未初始化多方块框架");
    }

    public static MaterialRegistry materials() {
        return Objects.requireNonNull(materials, "MI Core 尚未加载材料");
    }

    /** 统一库存读取与预留。 */
    @org.jetbrains.annotations.ApiStatus.Experimental
    public static InventoryApi inventory() {
        return Objects.requireNonNull(inventory, "MI Core 尚未初始化库存接口");
    }

    /** PLC 指令注册与预算参数。 */
    @org.jetbrains.annotations.ApiStatus.Experimental
    public static PlcApi plc() {
        return Objects.requireNonNull(plc, "MI Core 尚未初始化 PLC 接口");
    }

    /** 仓储公共接口；没装 MI: Storage 时也可用（{@link StorageApi#installed()} 为 false）。 */
    @org.jetbrains.annotations.ApiStatus.Experimental
    public static StorageApi storage() {
        return STORAGE;
    }

    /** 房间框架（空间式结构）：房间类型、已封闭的房间、房间环境查询。@since 0.6.0 */
    @org.jetbrains.annotations.ApiStatus.Experimental
    public static io.github.muxue1230.mi.api.room.RoomApi rooms() {
        return ROOMS;
    }

    /** 仅供 MI Core 与官方衍生模组内部调用。 */
    public static final class Internal {
        private Internal() {}

        public static void install(StructureApi structureApi) {
            structures = structureApi;
        }

        public static void install(MaterialRegistry materialRegistry) {
            materials = materialRegistry;
        }

        public static void install(InventoryApi inventoryApi) {
            inventory = inventoryApi;
        }

        public static void install(PlcApi plcApi) {
            plc = plcApi;
        }

        /** MI: Storage 启动时调用。 */
        public static void markStorageInstalled() {
            STORAGE.markInstalled();
        }
    }
}
