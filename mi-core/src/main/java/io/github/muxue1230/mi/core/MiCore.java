package io.github.muxue1230.mi.core;

import com.mojang.logging.LogUtils;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.core.registry.MiRegistries;
import io.github.muxue1230.mi.core.registry.MiSounds;
import io.github.muxue1230.mi.platform.MiPlatform;
import org.slf4j.Logger;

/** mi-core 的初始化入口：注册系统、数据组件、通用工具。 */
public final class MiCore {
    public static final Logger LOGGER = LogUtils.getLogger();
    private static boolean initialized;

    private MiCore() {}

    public static synchronized void init() {
        if (initialized) return;
        initialized = true;
        LOGGER.info("MI Core 初始化（加载器：{}）", MiPlatform.get().loaderName());
        MiRegistries.init();
        MiDataComponents.init();
        io.github.muxue1230.mi.core.advancement.MiTriggers.init();
        MiSounds.init();
        io.github.muxue1230.mi.api.MiApi.Internal.install(io.github.muxue1230.mi.core.api.InventoryApiImpl.INSTANCE);
        io.github.muxue1230.mi.api.MiApi.Internal.install(io.github.muxue1230.mi.core.api.PlcApiImpl.INSTANCE);
    }
}
