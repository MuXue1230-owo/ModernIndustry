package io.github.muxue1230.mi.multiblock.definition;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.muxue1230.mi.api.capability.CapabilitySet;
import io.github.muxue1230.mi.api.multiblock.PortRole;
import io.github.muxue1230.mi.api.multiblock.PortType;
import io.github.muxue1230.mi.api.multiblock.StructureKind;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 结构 JSON 解码（多方块框架第 2 节）。解码失败抛出 {@link StructureParseException}，
 * 错误信息指出具体字段、层和行，加载器记录日志后跳过该结构，不会崩溃。
 * <p>
 * 保留字符：{@code @} 控制器，{@code .} 空气，空格「不检查」。
 */
public final class StructureDefinitionParser {
    private StructureDefinitionParser() {}

    public static StructureDefinition parse(ResourceLocation id, JsonObject json) {
        StructureKind kind = enumValue(StructureKind.CODEC, GsonHelper.getAsString(json, "kind"), "kind");
        if (kind == StructureKind.COMPOSITE || kind == StructureKind.SPATIAL) {
            // 组合式与空间式没有方块图样，由 StructureRegistry 分别交给产线注册表和房间框架（parseComposite / parseSpatial）
            throw new StructureParseException("结构形式 " + kind.getSerializedName() + " 没有方块图样，请用对应的解码方法");
        }
        Block controller = block(GsonHelper.getAsString(json, "controller"), "controller");

        Map<String, SlotDefinition> slots = parseSlots(json);
        Map<Character, BlockMatcher> keys = new HashMap<>();
        keys.put('@', new BlockMatcher.Controller(controller));
        keys.put('.', new BlockMatcher.Air());
        keys.put(' ', new BlockMatcher.Any());
        JsonObject keyJson = GsonHelper.getAsJsonObject(json, "keys", new JsonObject());
        for (var e : keyJson.entrySet()) {
            if (e.getKey().length() != 1) throw new StructureParseException("keys 中的键必须是单个字符：\"" + e.getKey() + "\"");
            char c = e.getKey().charAt(0);
            if (c == '@' || c == '.' || c == ' ') throw new StructureParseException("字符 '" + c + "' 是保留字符，不能在 keys 中重定义");
            keys.put(c, matcher(e.getValue(), slots, "keys." + c));
        }

        PatternPart head;
        List<SegmentDefinition> segments = new ArrayList<>();
        Optional<PatternPart> tail = Optional.empty();
        char[][][] headGrid;
        if (kind == StructureKind.FIXED) {
            headGrid = grid(GsonHelper.getAsJsonArray(json, "layers"), keys, "layers");
        } else {
            headGrid = grid(GsonHelper.getAsJsonArray(json, "head"), keys, "head");
        }
        int[] origin = findController(headGrid, kind == StructureKind.FIXED ? "layers" : "head");
        head = new PatternPart(headGrid, keys, origin[0], origin[1], origin[2]);
        if (kind == StructureKind.MODULAR) {
            JsonArray segs = GsonHelper.getAsJsonArray(json, "segments");
            if (segs.isEmpty()) throw new StructureParseException("模块化结构至少需要一种段（segments）");
            for (int i = 0; i < segs.size(); i++) {
                JsonObject s = GsonHelper.convertToJsonObject(segs.get(i), "segments[" + i + "]");
                String where = "segments[" + i + "]";
                char[][][] g = grid(GsonHelper.getAsJsonArray(s, "layers"), keys, where + ".layers");
                rejectController(g, where);
                int min = GsonHelper.getAsInt(s, "min", 1);
                int max = GsonHelper.getAsInt(s, "max", min);
                if (min < 0 || max < min || max > 64) throw new StructureParseException(where + "：要求 0 ≤ min ≤ max ≤ 64");
                // 段与 tail 的坐标以 head 起点为基准，z 偏移在 layout() 时追加，所以 originZ 传 head 的 z
                segments.add(new SegmentDefinition(GsonHelper.getAsString(s, "name", "segment" + i),
                        new PatternPart(g, keys, origin[0], origin[1], origin[2]), min, max));
            }
            if (json.has("tail")) {
                char[][][] g = grid(GsonHelper.getAsJsonArray(json, "tail"), keys, "tail");
                rejectController(g, "tail");
                tail = Optional.of(new PatternPart(g, keys, origin[0], origin[1], origin[2]));
            }
        }

        Map<PortType, PortConstraint> ports = new LinkedHashMap<>();
        JsonObject portJson = GsonHelper.getAsJsonObject(json, "ports", new JsonObject());
        for (var e : portJson.entrySet()) {
            JsonObject p = GsonHelper.convertToJsonObject(e.getValue(), "ports." + e.getKey());
            int min = GsonHelper.getAsInt(p, "min", 0);
            int max = GsonHelper.getAsInt(p, "max", Integer.MAX_VALUE);
            PortRole role = enumValue(PortRole.CODEC, GsonHelper.getAsString(p, "default_role", "none"), "ports." + e.getKey() + ".default_role");
            Map<PortRole, Integer> byRole = new LinkedHashMap<>();
            JsonObject roles = GsonHelper.getAsJsonObject(p, "min_roles", new JsonObject());
            for (var r : roles.entrySet()) {
                byRole.put(enumValue(PortRole.CODEC, r.getKey(), "ports." + e.getKey() + ".min_roles"),
                        GsonHelper.convertToInt(r.getValue(), "ports." + e.getKey() + ".min_roles." + r.getKey()));
            }
            ports.put(PortType.parse(e.getKey()), new PortConstraint(min, max, role, byRole));
        }

        JsonObject symmetry = GsonHelper.getAsJsonObject(json, "symmetry", new JsonObject());
        boolean mirror = GsonHelper.getAsBoolean(symmetry, "mirror", false);
        boolean rotate = GsonHelper.getAsBoolean(symmetry, "rotate", true);

        CompoundTag parameters = new CompoundTag();
        if (json.has("parameters")) {
            Tag t = JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, json.get("parameters"));
            if (!(t instanceof CompoundTag ct)) throw new StructureParseException("parameters 必须是对象");
            parameters = ct;
        }
        CapabilitySet caps = CapabilitySet.EMPTY;
        if (json.has("capabilities")) {
            caps = CapabilitySet.CODEC.parse(JsonOps.INSTANCE, json.get("capabilities"))
                    .getOrThrow(msg -> new StructureParseException("capabilities：" + msg));
        }
        Optional<ResourceLocation> logic = json.has("logic")
                ? Optional.of(location(GsonHelper.getAsString(json, "logic"), "logic")) : Optional.empty();

        return new StructureDefinition(id, kind, controller, Map.copyOf(keys), head, List.copyOf(segments), tail,
                Map.copyOf(ports), Map.copyOf(slots), mirror, rotate, parameters, caps, logic, json.toString().hashCode());
    }

    /** 读 {@code kind} 字段，不认识时抛出带字段名的错误。 */
    public static StructureKind kind(JsonObject json) {
        return enumValue(StructureKind.CODEC, GsonHelper.getAsString(json, "kind"), "kind");
    }

    /**
     * 空间式结构（框架规格 3.4）：
     * <pre>{ "kind": "spatial", "controller": "mi:cleanroom_controller", "walls": "#mi:cleanroom_walls",
     *   "max_volume": 32768, "max_edge": 64, "cells_per_tick": 2048, "properties": { "mi:temperature": 2930 } }</pre>
     * {@code walls} 用和 {@code keys} 一样的匹配器写法；开着的门一律不算墙。
     */
    public static io.github.muxue1230.mi.api.room.RoomType parseSpatial(ResourceLocation id, JsonObject json) {
        Block controller = block(GsonHelper.getAsString(json, "controller"), "controller");
        if (!json.has("walls")) throw new StructureParseException("空间式结构缺少 walls（墙体匹配器）");
        BlockMatcher walls = matcher(json.get("walls"), Map.of(), "walls");
        io.github.muxue1230.mi.multiblock.Transform identity = new io.github.muxue1230.mi.multiblock.Transform(net.minecraft.core.Direction.NORTH, false);
        int volume = GsonHelper.getAsInt(json, "max_volume", io.github.muxue1230.mi.api.room.RoomType.DEFAULT_MAX_VOLUME);
        int edge = GsonHelper.getAsInt(json, "max_edge", io.github.muxue1230.mi.api.room.RoomType.DEFAULT_MAX_EDGE);
        int perTick = GsonHelper.getAsInt(json, "cells_per_tick", io.github.muxue1230.mi.api.room.RoomType.DEFAULT_CELLS_PER_TICK);
        if (volume <= 0 || edge <= 0 || perTick <= 0) throw new StructureParseException("max_volume、max_edge、cells_per_tick 都要大于 0");
        Map<ResourceLocation, Double> props = new LinkedHashMap<>();
        for (var e : GsonHelper.getAsJsonObject(json, "properties", new JsonObject()).entrySet()) {
            props.put(location(e.getKey(), "properties"), GsonHelper.convertToDouble(e.getValue(), "properties." + e.getKey()));
        }
        return new io.github.muxue1230.mi.api.room.RoomType(id, Optional.of(controller), s -> walls.test(s, identity),
                volume, edge, perTick, props);
    }

    private static Map<String, SlotDefinition> parseSlots(JsonObject json) {
        Map<String, SlotDefinition> slots = new HashMap<>();
        JsonObject slotJson = GsonHelper.getAsJsonObject(json, "slots", new JsonObject());
        for (var e : slotJson.entrySet()) {
            JsonObject s = GsonHelper.convertToJsonObject(e.getValue(), "slots." + e.getKey());
            Set<ResourceLocation> modules = new HashSet<>();
            for (JsonElement m : GsonHelper.getAsJsonArray(s, "modules")) {
                modules.add(location(GsonHelper.convertToString(m, "module"), "slots." + e.getKey() + ".modules"));
            }
            slots.put(e.getKey(), new SlotDefinition(e.getKey(), Set.copyOf(modules), GsonHelper.getAsBoolean(s, "required", false)));
        }
        return slots;
    }

    /**
     * 匹配器写法："mi:refractory_bricks"（方块）、"#mi:steel_casings"（标签）、
     * { "block": "...", "state": { "axis": "y" } }、{ "port": ["item", "fluid"], "else": "#mi:casings" }、
     * { "slot": "heater" }、{ "any_of": [ ... ] }、"air"、"*"。
     */
    static BlockMatcher matcher(JsonElement json, Map<String, SlotDefinition> slots, String where) {
        if (json.isJsonPrimitive()) {
            String s = json.getAsString();
            if (s.equals("air")) return new BlockMatcher.Air();
            if (s.equals("*")) return new BlockMatcher.Any();
            if (s.startsWith("#")) return new BlockMatcher.TagIs(TagKey.create(Registries.BLOCK, location(s.substring(1), where)));
            return new BlockMatcher.BlockIs(block(s, where));
        }
        JsonObject o = GsonHelper.convertToJsonObject(json, where);
        if (o.has("any_of")) {
            List<BlockMatcher> list = new ArrayList<>();
            JsonArray arr = GsonHelper.getAsJsonArray(o, "any_of");
            for (int i = 0; i < arr.size(); i++) list.add(matcher(arr.get(i), slots, where + ".any_of[" + i + "]"));
            if (list.isEmpty()) throw new StructureParseException(where + "：any_of 不能为空");
            return new BlockMatcher.AnyOf(List.copyOf(list));
        }
        if (o.has("port")) {
            Set<PortType> types = new HashSet<>();
            JsonElement p = o.get("port");
            if (p.isJsonArray()) {
                for (JsonElement t : p.getAsJsonArray()) types.add(PortType.parse(t.getAsString()));
            } else {
                types.add(PortType.parse(p.getAsString()));
            }
            BlockMatcher orElse = o.has("else") ? matcher(o.get("else"), slots, where + ".else") : new BlockMatcher.AnyOf(List.of());
            return new BlockMatcher.Port(Set.copyOf(types), orElse);
        }
        if (o.has("slot")) {
            String name = GsonHelper.getAsString(o, "slot");
            SlotDefinition slot = slots.get(name);
            if (slot == null) throw new StructureParseException(where + "：未在 slots 中声明的模块槽 \"" + name + "\"");
            BlockMatcher orElse = o.has("else") ? matcher(o.get("else"), slots, where + ".else")
                    : slot.required() ? new BlockMatcher.AnyOf(List.of()) : new BlockMatcher.Air();
            return new BlockMatcher.Slot(name, slot.modules(), orElse);
        }
        if (o.has("block")) {
            Block block = block(GsonHelper.getAsString(o, "block"), where + ".block");
            if (!o.has("state")) return new BlockMatcher.BlockIs(block);
            Map<String, String> props = new LinkedHashMap<>();
            for (var e : GsonHelper.getAsJsonObject(o, "state").entrySet()) {
                if (block.getStateDefinition().getProperty(e.getKey()) == null) {
                    throw new StructureParseException(where + "：方块 " + BlockMatcher.id(block) + " 没有属性 " + e.getKey());
                }
                props.put(e.getKey(), e.getValue().getAsString());
            }
            return new BlockMatcher.StateIs(block, Map.copyOf(props));
        }
        if (o.has("tag")) {
            return new BlockMatcher.TagIs(TagKey.create(Registries.BLOCK, location(GsonHelper.getAsString(o, "tag"), where)));
        }
        throw new StructureParseException(where + "：无法识别的匹配器 " + o);
    }

    /** 层数组 → [y][z][x]。每层 { "rows": [...], "repeat": n }，也可直接写行数组。 */
    private static char[][][] grid(JsonArray layers, Map<Character, BlockMatcher> keys, String where) {
        List<char[][]> out = new ArrayList<>();
        Integer width = null;
        for (int i = 0; i < layers.size(); i++) {
            JsonElement el = layers.get(i);
            JsonArray rows;
            int repeat = 1;
            if (el.isJsonArray()) {
                rows = el.getAsJsonArray();
            } else {
                JsonObject lo = GsonHelper.convertToJsonObject(el, where + "[" + i + "]");
                rows = GsonHelper.getAsJsonArray(lo, "rows");
                repeat = GsonHelper.getAsInt(lo, "repeat", 1);
            }
            if (repeat < 1 || repeat > 64) throw new StructureParseException(where + "[" + i + "]：repeat 必须在 1–64 之间");
            char[][] layer = new char[rows.size()][];
            for (int z = 0; z < rows.size(); z++) {
                String row = GsonHelper.convertToString(rows.get(z), where + "[" + i + "].rows[" + z + "]");
                if (width == null) width = row.length();
                if (row.length() != width) {
                    throw new StructureParseException(where + " 第 " + i + " 层第 " + z + " 行长度为 " + row.length() + "，应为 " + width);
                }
                for (char c : row.toCharArray()) {
                    if (!keys.containsKey(c)) {
                        throw new StructureParseException(where + " 第 " + i + " 层第 " + z + " 行：未定义的字符 '" + c + "'");
                    }
                }
                layer[z] = row.toCharArray();
            }
            for (int r = 0; r < repeat; r++) out.add(layer);
        }
        if (out.isEmpty()) throw new StructureParseException(where + " 不能为空");
        return out.toArray(new char[0][][]);
    }

    private static int[] findController(char[][][] g, String where) {
        int[] found = null;
        for (int y = 0; y < g.length; y++)
            for (int z = 0; z < g[y].length; z++)
                for (int x = 0; x < g[y][z].length; x++)
                    if (g[y][z][x] == '@') {
                        if (found != null) throw new StructureParseException(where + "：控制器 '@' 出现了不止一次");
                        found = new int[]{x, y, z};
                    }
        if (found == null) throw new StructureParseException(where + "：缺少控制器 '@'");
        return found;
    }

    private static void rejectController(char[][][] g, String where) {
        for (char[][] layer : g) for (char[] row : layer) for (char c : row) {
            if (c == '@') throw new StructureParseException(where + "：控制器 '@' 只能出现在 head 中");
        }
    }

    private static Block block(String s, String where) {
        ResourceLocation id = location(s, where);
        Block b = BuiltInRegistries.BLOCK.getOptional(id).orElse(null);
        if (b == null || (b == Blocks.AIR && !id.getPath().equals("air"))) {
            throw new StructureParseException(where + "：未知方块 " + s);
        }
        return b;
    }

    private static ResourceLocation location(String s, String where) {
        ResourceLocation id = ResourceLocation.tryParse(s);
        if (id == null) throw new StructureParseException(where + "：非法的资源 ID \"" + s + "\"");
        return id;
    }

    private static <E extends Enum<E> & net.minecraft.util.StringRepresentable> E enumValue(
            net.minecraft.util.StringRepresentable.EnumCodec<E> codec, String name, String where) {
        E e = codec.byName(name);
        if (e == null) throw new StructureParseException(where + "：未知取值 \"" + name + "\"");
        return e;
    }
}
