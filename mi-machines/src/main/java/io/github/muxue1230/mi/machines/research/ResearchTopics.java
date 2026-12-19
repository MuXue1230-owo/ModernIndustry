package io.github.muxue1230.mi.machines.research;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.muxue1230.mi.core.MiCore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 研究主题（开发规格 v1 §4.5）：{@code data/<ns>/mi/research/<path>.json}，主题 id 是 {@code <ns>:<path>}。
 * <pre>{
 *   "field": "energy",                                 // 领域，手册分组用
 *   "icon": "mi:high_density_battery_module",          // 图标物品
 *   "unlocks": ["mi:high_density_battery_module"]      // 带这个主题的技术资料能做出的东西（只作说明）
 * }</pre>
 * 名称和说明走语言文件：{@code research.<ns>.<path>} 与 {@code research.<ns>.<path>.desc}。
 * 主题本身不锁任何东西：配方把带主题的技术资料写成 {@code "consumed": false} 的输入，配方照常可见。
 */
public final class ResearchTopics extends SimpleJsonResourceReloadListener {
    public static final ResearchTopics INSTANCE = new ResearchTopics();

    public record Material(ResourceLocation item, int count) {}

    public record Topic(ResourceLocation id, String field, Optional<ResourceLocation> icon, List<ResourceLocation> unlocks,
                        Optional<ResourceLocation> sample, List<Material> trial) {}

    private static ResourceLocation item(String key) {
        ResourceLocation id = ResourceLocation.parse(key);
        if (BuiltInRegistries.ITEM.get(id) == Items.AIR) throw new IllegalArgumentException("Unknown item " + id);
        return id;
    }

    private volatile Map<ResourceLocation, Topic> topics = Map.of();

    private ResearchTopics() {
        super(new Gson(), "mi/research");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, Topic> out = new LinkedHashMap<>();
        files.forEach((id, json) -> {
            try {
                JsonObject o = json.getAsJsonObject();
                String field = o.has("field") ? o.get("field").getAsString() : "general";
                Optional<ResourceLocation> icon = o.has("icon") ? Optional.ofNullable(ResourceLocation.tryParse(o.get("icon").getAsString())) : Optional.empty();
                List<ResourceLocation> unlocks = new java.util.ArrayList<>();
                if (o.has("unlocks")) for (JsonElement e : o.getAsJsonArray("unlocks")) {
                    ResourceLocation u = ResourceLocation.tryParse(e.getAsString());
                    if (u != null) unlocks.add(u);
                }
                Optional<ResourceLocation> sample = o.has("sample") ? Optional.of(item(o.get("sample").getAsString())) : Optional.empty();
                List<Material> trial = new java.util.ArrayList<>();
                if (o.has("trial")) {
                    for (var entry : o.getAsJsonObject("trial").entrySet()) {
                        int count = entry.getValue().getAsBigDecimal().intValueExact();
                        if (count < 1 || count > 21 || trial.size() >= 9) throw new IllegalArgumentException("Invalid trial kit");
                        trial.add(new Material(item(entry.getKey()), count));
                    }
                }
                out.put(id, new Topic(id, field, icon, List.copyOf(unlocks), sample, List.copyOf(trial)));
            } catch (RuntimeException e) {
                MiCore.LOGGER.error("研究主题 {} 解析失败：{}", id, e.getMessage());
            }
        });
        topics = Map.copyOf(out);
        MiCore.LOGGER.info("研究主题：{} 个", topics.size());
    }

    public Map<ResourceLocation, Topic> all() {
        return topics;
    }

    public Optional<Topic> get(ResourceLocation id) {
        return Optional.ofNullable(topics.get(id));
    }

    /** 语言键：{@code research.<ns>.<path>}。 */
    public static String nameKey(ResourceLocation id) {
        return "research." + id.getNamespace() + "." + id.getPath().replace('/', '.');
    }
}
