package io.github.muxue1230.mi.neoforge.compat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.process.OutputUnification;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据驱动的产物统一加载器（G5 / D3）：
 * <ul>
 * <li>读取 {@code data/mi/compat/unification.json}（以及整合包在 {@code data/&lt;ns&gt;/compat/unification.json} 中提供的覆盖项）；</li>
 * <li>启动阶段（{@link #loadBuiltIn()}）先加载内置默认表；世界加载 / {@code /reload} 时由服务端数据包重载监听器刷新并同步给客户端；</li>
 * <li>对于 {@link MiCompat#ADAPTERS} 中的已知模组，会尊重 {@code mi-common.toml} 的开关；对整合包自定义的其他模组，只要物品已注册即可生效。</li>
 * </ul>
 */
public final class UnificationLoader extends SimplePreparableReloadListener<Map<ResourceLocation, List<ResourceLocation>>> {
    public static final UnificationLoader INSTANCE = new UnificationLoader();
    private static final String RESOURCE_PATH = "compat/unification.json";

    public record SyncPayload(Map<ResourceLocation, ResourceLocation> mappings) implements CustomPacketPayload {
        public static final Type<SyncPayload> TYPE = new Type<>(MiConstants.id("unification_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncPayload> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.mappings.size());
                    p.mappings.forEach((k, v) -> {
                        buf.writeResourceLocation(k);
                        buf.writeResourceLocation(v);
                    });
                },
                buf -> {
                    int n = buf.readVarInt();
                    Map<ResourceLocation, ResourceLocation> map = new LinkedHashMap<>(n);
                    for (int i = 0; i < n; i++) {
                        map.put(buf.readResourceLocation(), buf.readResourceLocation());
                    }
                    return new SyncPayload(map);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private UnificationLoader() {}

    /** 在模组构造阶段登记服务端→客户端同步包。 */
    public static void registerNetwork() {
        MiPlatform.get().registerClientbound(SyncPayload.TYPE, SyncPayload.CODEC);
        MiPlatform.get().setClientHandler(SyncPayload.TYPE, p -> OutputUnification.applySync(p.mappings()));
    }

    public static void onAddReloadListener(AddReloadListenerEvent event) {
        event.addListener(INSTANCE);
    }

    public static void onDatapackSync(OnDatapackSyncEvent event) {
        SyncPayload payload = new SyncPayload(OutputUnification.snapshot());
        if (event.getPlayer() != null) {
            MiPlatform.get().sendToPlayer(event.getPlayer(), payload);
        } else {
            for (var player : event.getPlayerList().getPlayers()) {
                MiPlatform.get().sendToPlayer(player, payload);
            }
        }
    }

    /** 通用设置阶段加载模组内置的 {@code data/mi/compat/unification.json}。 */
    public static void loadBuiltIn() {
        var modFile = ModList.get().getModFileById(MiConstants.MOD_ID);
        if (modFile == null) return;
        Path path = modFile.getFile().findResource("data", MiConstants.MOD_ID, "compat", "unification.json");
        if (!Files.isRegularFile(path)) return;
        Map<ResourceLocation, List<ResourceLocation>> rules = new LinkedHashMap<>();
        try (Reader r = Files.newBufferedReader(path)) {
            parseInto(JsonParser.parseReader(r).getAsJsonObject(), rules);
        } catch (IOException | RuntimeException e) {
            MiCore.LOGGER.warn("读取内置产物统一配置 data/mi/compat/unification.json 失败：{}", e.getMessage());
            return;
        }
        apply(rules);
    }

    @Override
    protected Map<ResourceLocation, List<ResourceLocation>> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, List<ResourceLocation>> rules = new LinkedHashMap<>();
        // 先读 mi:compat/unification.json 的全部资源栈（低优先级包在前，高优先级整合包覆盖在后）
        ResourceLocation primary = MiConstants.id(RESOURCE_PATH);
        for (Resource res : manager.getResourceStack(primary)) {
            readResource(primary, res, rules);
        }
        // 允许其他命名空间也通过 data/<ns>/compat/unification.json 补充或覆盖
        for (var entry : manager.listResourceStacks("compat", rl -> rl.getPath().equals(RESOURCE_PATH) && !rl.equals(primary)).entrySet()) {
            for (Resource res : entry.getValue()) {
                readResource(entry.getKey(), res, rules);
            }
        }
        return rules;
    }

    @Override
    protected void apply(Map<ResourceLocation, List<ResourceLocation>> rules, ResourceManager manager, ProfilerFiller profiler) {
        apply(rules);
    }

    private static void readResource(ResourceLocation id, Resource res, Map<ResourceLocation, List<ResourceLocation>> out) {
        try (Reader r = res.openAsReader()) {
            JsonElement el = JsonParser.parseReader(r);
            if (el.isJsonObject()) parseInto(el.getAsJsonObject(), out);
        } catch (IOException | RuntimeException e) {
            MiCore.LOGGER.warn("读取产物统一配置 {} 失败：{}", id, e.getMessage());
        }
    }

    static void parseInto(JsonObject obj, Map<ResourceLocation, List<ResourceLocation>> out) {
        for (var e : obj.entrySet()) {
            if (e.getKey().startsWith("_")) continue; // 允许 _comment 等说明键
            ResourceLocation source = ResourceLocation.tryParse(e.getKey());
            if (source == null || !e.getValue().isJsonArray()) continue;
            JsonArray arr = e.getValue().getAsJsonArray();
            List<ResourceLocation> candidates = new ArrayList<>(arr.size());
            for (JsonElement item : arr) {
                if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                    ResourceLocation target = ResourceLocation.tryParse(item.getAsString());
                    if (target != null) candidates.add(target);
                }
            }
            out.put(source, List.copyOf(candidates));
        }
    }

    private static void apply(Map<ResourceLocation, List<ResourceLocation>> rules) {
        OutputUnification.reload(rules, UnificationLoader::isNamespaceAllowed);
        MiCore.LOGGER.info("产物统一已生效：{} 项替换（规则表 {} 项）", OutputUnification.snapshot().size(), rules.size());
    }

    private static boolean isNamespaceAllowed(String namespace) {
        var adapter = MiCompat.adapter(namespace);
        if (adapter.isPresent()) return adapter.get().active();
        return true;
    }
}
