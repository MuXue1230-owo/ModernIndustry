package io.github.muxue1230.mi.multiblock;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinitionParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 结构定义注册表：{@code data/<ns>/mi/structure/*.json}，数据包重载时整体替换。
 * 每次替换递增 {@link #generation()}，各维度据此对已成型结构做重验（多方块框架 8.4）。
 */
public final class StructureRegistry extends SimpleJsonResourceReloadListener {
    public static final StructureRegistry INSTANCE = new StructureRegistry();

    private volatile Map<ResourceLocation, StructureDefinition> definitions = Map.of();
    private volatile Map<Block, List<StructureDefinition>> byController = Map.of();
    private volatile int generation;
    /** 代码登记的定义（游戏测试用），数据包重载后照样保留。 */
    private final Map<ResourceLocation, StructureDefinition> builtin = new java.util.concurrent.ConcurrentHashMap<>();

    private StructureRegistry() {
        super(new Gson(), "mi/structure");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, StructureDefinition> defs = new LinkedHashMap<>();
        Map<Block, List<StructureDefinition>> controllers = new HashMap<>();
        Map<ResourceLocation, io.github.muxue1230.mi.multiblock.composite.LineRegistry.LineDefinition> lines = new LinkedHashMap<>();
        Map<ResourceLocation, io.github.muxue1230.mi.api.room.RoomType> rooms = new LinkedHashMap<>();
        files.forEach((id, json) -> {
            try {
                com.google.gson.JsonObject o = GsonHelper.convertToJsonObject(json, id.toString());
                // 组合式交给产线注册表，空间式交给房间框架；只有固定 / 模块化有方块图样
                switch (StructureDefinitionParser.kind(o)) {
                    case COMPOSITE -> {
                        lines.put(id, io.github.muxue1230.mi.multiblock.composite.LineRegistry.parse(id, o));
                        return;
                    }
                    case SPATIAL -> {
                        rooms.put(id, StructureDefinitionParser.parseSpatial(id, o));
                        return;
                    }
                    default -> {}
                }
                StructureDefinition def = StructureDefinitionParser.parse(id, o);
                defs.put(id, def);
                controllers.computeIfAbsent(def.controller(), k -> new ArrayList<>()).add(def);
            } catch (RuntimeException e) {
                MiCore.LOGGER.error("结构定义 {} 加载失败：{}", id, e.getMessage());
            }
        });
        builtin.forEach((id, def) -> {
            if (defs.putIfAbsent(id, def) == null) controllers.computeIfAbsent(def.controller(), k -> new ArrayList<>()).add(def);
        });
        controllers.replaceAll((k, v) -> List.copyOf(v));
        definitions = Map.copyOf(defs);
        byController = Map.copyOf(controllers);
        generation++;
        io.github.muxue1230.mi.multiblock.composite.LineRegistry.INSTANCE.setStructureLines(lines);
        io.github.muxue1230.mi.api.MiApi.rooms().setDataTypes(rooms);
        MiCore.LOGGER.info("已加载 {} 个多方块结构定义、{} 条组合式产线、{} 种空间式房间", defs.size(), lines.size(), rooms.size());
    }

    /** 不经数据包直接登记一个结构定义（游戏测试用）。同 id 的数据包定义优先。 */
    public synchronized void addBuiltin(StructureDefinition def) {
        builtin.put(def.id(), def);
        if (definitions.containsKey(def.id())) return;
        Map<ResourceLocation, StructureDefinition> defs = new LinkedHashMap<>(definitions);
        defs.put(def.id(), def);
        Map<Block, List<StructureDefinition>> controllers = new HashMap<>(byController);
        List<StructureDefinition> list = new ArrayList<>(controllers.getOrDefault(def.controller(), List.of()));
        list.add(def);
        controllers.put(def.controller(), List.copyOf(list));
        definitions = Map.copyOf(defs);
        byController = Map.copyOf(controllers);
        generation++;
    }

    public Optional<StructureDefinition> get(ResourceLocation id) {
        return Optional.ofNullable(definitions.get(id));
    }

    public List<StructureDefinition> forController(Block block) {
        return byController.getOrDefault(block, List.of());
    }

    public Collection<StructureDefinition> all() {
        return definitions.values();
    }

    public int generation() {
        return generation;
    }
}
