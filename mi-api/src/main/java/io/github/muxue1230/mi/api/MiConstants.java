package io.github.muxue1230.mi.api;

import net.minecraft.resources.ResourceLocation;

/** MI 的全局常量。所有 MI Core 自带内容使用命名空间 {@value #MOD_ID}。 */
public final class MiConstants {
    public static final String MOD_ID = "mi";
    /** mi-api 的语义化版本。衍生模组声明兼容区间；破坏性改动只在主版本号变化时发生。 */
    public static final String API_VERSION = "0.7.0";
    /** 存档数据版本，写入方块实体和 SavedData 根标签的 {@code mi_data_version}。 */
    public static final int DATA_VERSION = 1;
    public static final String DATA_VERSION_KEY = "mi_data_version";

    private MiConstants() {}

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
