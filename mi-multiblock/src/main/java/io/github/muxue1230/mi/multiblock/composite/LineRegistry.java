package io.github.muxue1230.mi.multiblock.composite;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.muxue1230.mi.core.MiCore;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 产线定义（组合式结构，框架规格 3.3）：结构 JSON {@code data/<ns>/mi/structure/*.json} 里 {@code "kind": "composite"}，
 * 或旧写法 {@code data/<ns>/mi/line/*.json}（不写 kind）：
 * <pre>{ "members": [ {"structures": ["mi:caster"], "min": 1, "max": 1}, ... ], "on_member_lost": "pause" }</pre>
 * 成员按顺序排列，每项可匹配几种结构、出现 min–max 次。
 */
public final class LineRegistry extends SimpleJsonResourceReloadListener {
    public static final LineRegistry INSTANCE = new LineRegistry();

    /** 产线定义。{@code pauseOnLoss}：任一成员失效时整线暂停（否则各站独立运行）。 */
    public record LineDefinition(ResourceLocation id, List<Member> members, boolean pauseOnLoss) {
        public record Member(Set<ResourceLocation> structures, int min, int max) {}

        /** 一串结构（上游在前）是否符合这条产线的顺序规则。 */
        public boolean matches(List<ResourceLocation> chain) {
            return match(0, 0, chain);
        }

        private boolean match(int member, int at, List<ResourceLocation> chain) {
            if (member == members.size()) return at == chain.size();
            Member m = members.get(member);
            int n = 0;
            while (n < m.min()) {
                if (at + n >= chain.size() || !m.structures().contains(chain.get(at + n))) return false;
                n++;
            }
            // 多吃少吃都试一遍（成员数很少，回溯成本可忽略）
            for (int k = n; ; k++) {
                if (match(member + 1, at + k, chain)) return true;
                if (k >= m.max() || at + k >= chain.size() || !m.structures().contains(chain.get(at + k))) return false;
            }
        }

        public boolean contains(ResourceLocation structure) {
            for (Member m : members) if (m.structures().contains(structure)) return true;
            return false;
        }
    }

    private volatile Map<ResourceLocation, LineDefinition> lines = Map.of();
    private volatile Map<ResourceLocation, LineDefinition> lineFiles = Map.of();
    private volatile Map<ResourceLocation, LineDefinition> structureLines = Map.of();

    private LineRegistry() {
        super(new Gson(), "mi/line");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, LineDefinition> out = new LinkedHashMap<>();
        files.forEach((id, json) -> {
            try {
                out.put(id, parse(id, GsonHelper.convertToJsonObject(json, id.toString())));
            } catch (RuntimeException e) {
                MiCore.LOGGER.error("产线定义 {} 加载失败：{}", id, e.getMessage());
            }
        });
        lineFiles = Map.copyOf(out);
        rebuild();
        MiCore.LOGGER.info("已加载 {} 条产线定义（mi/line）", out.size());
    }

    /**
     * 解码一条产线定义。结构 JSON 里 {@code "kind": "composite"} 的定义（框架规格 2.1）和旧的
     * {@code mi/line/*.json} 写法相同，只是多一个 kind 字段。
     */
    public static LineDefinition parse(ResourceLocation id, JsonObject o) {
        List<LineDefinition.Member> members = new ArrayList<>();
        for (JsonElement e : GsonHelper.getAsJsonArray(o, "members")) {
            JsonObject m = e.getAsJsonObject();
            Set<ResourceLocation> ids = new LinkedHashSet<>();
            for (JsonElement s : GsonHelper.getAsJsonArray(m, "structures")) ids.add(ResourceLocation.parse(s.getAsString()));
            int min = GsonHelper.getAsInt(m, "min", 1);
            int max = GsonHelper.getAsInt(m, "max", min);
            if (min < 0 || max < min || ids.isEmpty()) throw new IllegalArgumentException("成员的 min/max 或 structures 不对");
            members.add(new LineDefinition.Member(Set.copyOf(ids), min, max));
        }
        if (members.isEmpty()) throw new IllegalArgumentException("产线至少要有一个成员");
        boolean pause = !"independent".equals(GsonHelper.getAsString(o, "on_member_lost", "pause"));
        return new LineDefinition(id, List.copyOf(members), pause);
    }

    /** 结构注册表重载时交来 {@code kind: composite} 的定义；同 id 时结构目录里的优先。 */
    public void setStructureLines(Map<ResourceLocation, LineDefinition> defs) {
        structureLines = Map.copyOf(defs);
        rebuild();
    }

    private synchronized void rebuild() {
        Map<ResourceLocation, LineDefinition> all = new LinkedHashMap<>(lineFiles);
        all.putAll(structureLines);
        lines = Map.copyOf(all);
    }

    public Optional<LineDefinition> get(ResourceLocation id) {
        return Optional.ofNullable(lines.get(id));
    }

    public java.util.Collection<LineDefinition> all() {
        return lines.values();
    }

    /** 找第一条符合这串结构的产线。 */
    public Optional<LineDefinition> match(List<ResourceLocation> chain) {
        for (LineDefinition d : lines.values()) if (d.matches(chain)) return Optional.of(d);
        return Optional.empty();
    }
}
