package io.github.muxue1230.mi.platform;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 平台无关的事件。通用模块在构造阶段注册回调，平台实现（mi-neoforge）负责调用 {@code fire*}。
 * 所有回调都在服务端主线程上执行。
 */
public final class PlatformEvents {
    private final List<Runnable> commonSetup = new ArrayList<>();
    private final List<Consumer<ServerLevel>> levelTickStart = new ArrayList<>();
    private final List<Consumer<ServerLevel>> levelTickEnd = new ArrayList<>();
    private final List<Consumer<ServerLevel>> levelUnload = new ArrayList<>();
    private final List<BiConsumer<ServerLevel, ChunkAccess>> chunkLoad = new ArrayList<>();
    private final List<BiConsumer<ServerLevel, ChunkAccess>> chunkUnload = new ArrayList<>();
    private final List<Consumer<MinecraftServer>> serverStarted = new ArrayList<>();
    private final List<Consumer<MinecraftServer>> serverTickEnd = new ArrayList<>();
    private final List<Consumer<MinecraftServer>> serverStopped = new ArrayList<>();
    private final List<BlockChangeListener> blockChanged = new ArrayList<>();
    private final Map<ResourceLocation, PreparableReloadListener> serverReloadListeners = new LinkedHashMap<>();
    private final List<PosVeto> cropGrow = new ArrayList<>();
    private final List<PosVeto> breed = new ArrayList<>();
    private final List<BiConsumer<ServerLevel, BlockPos>> treeGrow = new ArrayList<>();
    private final List<BiConsumer<ServerLevel, net.minecraft.world.entity.item.ItemEntity>> itemExpire = new ArrayList<>();

    /** 某个位置上的事情（作物长一级、动物繁殖）是否被否决。 */
    @FunctionalInterface
    public interface PosVeto {
        /** @return true 表示不让它发生 */
        boolean veto(ServerLevel level, BlockPos pos);
    }

    /** 方块状态变更（来自 LevelChunk#setBlockState 的注入，覆盖放置、破坏、爆炸、活塞、/setblock 和其他模组的改动）。 */
    @FunctionalInterface
    public interface BlockChangeListener {
        void onBlockChanged(ServerLevel level, BlockPos pos, BlockState oldState, BlockState newState);
    }

    public void onCommonSetup(Runnable r) { commonSetup.add(r); }
    public void onLevelTickStart(Consumer<ServerLevel> c) { levelTickStart.add(c); }
    public void onLevelTickEnd(Consumer<ServerLevel> c) { levelTickEnd.add(c); }
    public void onLevelUnload(Consumer<ServerLevel> c) { levelUnload.add(c); }
    public void onChunkLoad(BiConsumer<ServerLevel, ChunkAccess> c) { chunkLoad.add(c); }
    public void onChunkUnload(BiConsumer<ServerLevel, ChunkAccess> c) { chunkUnload.add(c); }
    public void onServerStarted(Consumer<MinecraftServer> c) { serverStarted.add(c); }
    public void onServerTickEnd(Consumer<MinecraftServer> c) { serverTickEnd.add(c); }
    public void onServerStopped(Consumer<MinecraftServer> c) { serverStopped.add(c); }
    public void onBlockChanged(BlockChangeListener l) { blockChanged.add(l); }
    /** 作物（以及仙人掌、甘蔗等按生长阶段长的方块）随机刻里准备长一级。 */
    public void onCropGrow(PosVeto v) { cropGrow.add(v); }
    /** 两只动物繁殖、准备生出幼崽（位置取第一只亲代）。 */
    public void onBreed(PosVeto v) { breed.add(v); }
    /** 树苗、蘑菇长成（没被别的模组取消）。 */
    public void onTreeGrow(BiConsumer<ServerLevel, BlockPos> c) { treeGrow.add(c); }
    /** 掉在地上的物品到时消失（没被续命）。 */
    public void onItemExpire(BiConsumer<ServerLevel, net.minecraft.world.entity.item.ItemEntity> c) { itemExpire.add(c); }

    /** 注册服务端数据包重载监听器（材料平衡数值、结构定义、流体热物性……）。 */
    public void registerServerReloadListener(ResourceLocation id, PreparableReloadListener listener) {
        serverReloadListeners.put(id, listener);
    }

    // ---- 以下由平台实现调用 ----

    public void fireCommonSetup() { commonSetup.forEach(Runnable::run); }
    public void fireLevelTickStart(ServerLevel level) { for (var c : levelTickStart) c.accept(level); }
    public void fireLevelTickEnd(ServerLevel level) { for (var c : levelTickEnd) c.accept(level); }
    public void fireLevelUnload(ServerLevel level) { for (var c : levelUnload) c.accept(level); }
    public void fireChunkLoad(ServerLevel level, ChunkAccess chunk) { for (var c : chunkLoad) c.accept(level, chunk); }
    public void fireChunkUnload(ServerLevel level, ChunkAccess chunk) { for (var c : chunkUnload) c.accept(level, chunk); }
    public void fireServerStarted(MinecraftServer server) { for (var c : serverStarted) c.accept(server); }
    public void fireServerTickEnd(MinecraftServer server) { for (var c : serverTickEnd) c.accept(server); }
    public void fireServerStopped(MinecraftServer server) { for (var c : serverStopped) c.accept(server); }

    public boolean fireCropGrowVeto(ServerLevel level, BlockPos pos) {
        for (var v : cropGrow) if (v.veto(level, pos)) return true;
        return false;
    }

    public boolean fireBreedVeto(ServerLevel level, BlockPos pos) {
        for (var v : breed) if (v.veto(level, pos)) return true;
        return false;
    }

    public void fireTreeGrow(ServerLevel level, BlockPos pos) { for (var c : treeGrow) c.accept(level, pos); }

    public void fireItemExpire(ServerLevel level, net.minecraft.world.entity.item.ItemEntity entity) {
        for (var c : itemExpire) c.accept(level, entity);
    }

    public boolean hasBlockChangeListeners() { return !blockChanged.isEmpty(); }

    public void fireBlockChanged(ServerLevel level, BlockPos pos, BlockState oldState, BlockState newState) {
        for (var l : blockChanged) l.onBlockChanged(level, pos, oldState, newState);
    }

    public Map<ResourceLocation, PreparableReloadListener> serverReloadListeners() {
        return Collections.unmodifiableMap(serverReloadListeners);
    }
}
