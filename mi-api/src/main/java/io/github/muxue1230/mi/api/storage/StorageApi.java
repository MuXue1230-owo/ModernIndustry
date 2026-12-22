package io.github.muxue1230.mi.api.storage;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 仓储公共接口（仓储设计稿 S0）：存储条件注册、入出库事件。注册表由 Core 托管，
 * 所以没装 MI: Storage 时其他模组照样能注册条件、挂监听；只是没有库房去用它们，{@link #installed()} 为 false。
 * MI: Storage 启动时调用 {@code MiApi.Internal.markStorageInstalled()}。
 */
@ApiStatus.Experimental
public class StorageApi {
    private final Map<ResourceLocation, StorageCondition> conditions = new ConcurrentHashMap<>();
    private final List<StorageEvent.Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile boolean installed;

    /** 是否装了 MI: Storage。 */
    public boolean installed() {
        return installed;
    }

    /** 由 {@code MiApi.Internal.markStorageInstalled()} 调用。 */
    @ApiStatus.Internal
    public void markInstalled() {
        installed = true;
    }

    /** 注册存储条件；同 id 重复注册抛出 IllegalStateException。 */
    public void registerCondition(StorageCondition condition) {
        if (conditions.putIfAbsent(condition.id(), condition) != null) {
            throw new IllegalStateException("存储条件重复注册：" + condition.id());
        }
    }

    public Optional<StorageCondition> condition(ResourceLocation id) {
        return Optional.ofNullable(conditions.get(id));
    }

    public Collection<StorageCondition> conditions() {
        return List.copyOf(conditions.values());
    }

    public void addListener(StorageEvent.Listener listener) {
        listeners.add(listener);
    }

    /** MI: Storage 调用：发出入出库事件。没装 Storage 时没人调用，等同 no-op。 */
    public void fire(StorageEvent event) {
        for (StorageEvent.Listener l : listeners) l.on(event);
    }
}
