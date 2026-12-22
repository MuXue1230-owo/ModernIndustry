package io.github.muxue1230.mi.api;

import net.minecraft.resources.ResourceLocation;

/** MI 的全局常量。所有 MI Core 自带内容使用命名空间 {@value #MOD_ID}。 */
public final class MiConstants {
    public static final String MOD_ID = "mi";
    /** mi-api 独立于模组版本。1.0 之前的兼容范围见 mi-api/README.md 和 CHANGELOG-api.md。 */
    public static final String API_VERSION = "0.8.1";
    /** 存档数据版本，写入方块实体和 SavedData 根标签的 {@code mi_data_version}。 */
    public static final int DATA_VERSION = 1;
    public static final String DATA_VERSION_KEY = "mi_data_version";

    private MiConstants() {}

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
