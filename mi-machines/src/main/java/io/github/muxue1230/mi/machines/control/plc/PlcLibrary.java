package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.core.MiCore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据包程序库（设计规格 §3.4.4 / D10 / D11）：
 * 服务端重载时扫描 {@code data/<ns>/mi/plc_library/**.mipl}，校验必填 {@code #@license}，
 * 仅向客户端同步元数据列表（不含正文），正文按需请求。
 */
public final class PlcLibrary extends SimplePreparableReloadListener<Map<ResourceLocation, PlcLibrary.Entry>> {
    public static final PlcLibrary INSTANCE = new PlcLibrary();
    private static final String DIR = "mi/plc_library";
    private static final String EXT = ".mipl";

    public record Entry(ResourceLocation id, ProgramPackage meta, String source) {}

    public record ClientMeta(ResourceLocation id, String name, String author, String license,
                             String target, String kind, int bindCount, int paramCount) {}

    private volatile Map<ResourceLocation, Entry> entries = Map.of();

    private PlcLibrary() {}

    @Override
    protected Map<ResourceLocation, Entry> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, Entry> loaded = new LinkedHashMap<>();
        Map<ResourceLocation, Resource> files = manager.listResources(DIR, id -> id.getPath().endsWith(EXT));
        for (Map.Entry<ResourceLocation, Resource> e : files.entrySet()) {
            ResourceLocation fileId = e.getKey();
            String path = fileId.getPath();
            String rel = path.substring(DIR.length() + 1, path.length() - EXT.length());
            ResourceLocation entryId = ResourceLocation.fromNamespaceAndPath(fileId.getNamespace(), rel);
            try (var reader = new InputStreamReader(e.getValue().open(), StandardCharsets.UTF_8)) {
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[1024];
                int n;
                while ((n = reader.read(buf)) >= 0 && sb.length() <= ProgramPackage.MAX_LENGTH) sb.append(buf, 0, n);
                if (sb.length() > ProgramPackage.MAX_LENGTH) {
                    MiCore.LOGGER.warn("Skipping oversized PLC program {}", entryId);
                    continue;
                }
                String text = sb.toString();
                ProgramPackage meta = ProgramPackage.parse(text);
                if (!meta.hasLicense()) {
                    MiCore.LOGGER.warn("跳过缺少 #@license 声明的程序库条目：{}", entryId);
                    continue;
                }
                loaded.put(entryId, new Entry(entryId, meta, text));
            } catch (IOException ex) {
                MiCore.LOGGER.error("读取程序库条目 {} 失败", entryId, ex);
            }
        }
        return loaded;
    }

    @Override
    protected void apply(Map<ResourceLocation, Entry> prepared, ResourceManager manager, ProfilerFiller profiler) {
        this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(prepared));
        MiCore.LOGGER.info("已加载 {} 条 PLC 数据包程序库条目", this.entries.size());
    }

    public Collection<Entry> all() {
        return entries.values();
    }

    public @Nullable Entry get(ResourceLocation id) {
        return entries.get(id);
    }

    /** 构造仅含元数据的 NBT（不含正文），用于 S2C 同步给客户端。 */
    public CompoundTag serializeMetadata() {
        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();
        for (Entry e : entries.values()) {
            CompoundTag t = new CompoundTag();
            t.putString("id", e.id().toString());
            t.putString("name", e.meta().name().isEmpty() ? e.id().getPath() : e.meta().name());
            t.putString("author", e.meta().author());
            t.putString("license", e.meta().license());
            t.putString("target", e.meta().target());
            t.putString("kind", e.meta().kind());
            t.putInt("binds", e.meta().binds().size());
            t.putInt("params", e.meta().params().size());
            list.add(t);
        }
        root.put("entries", list);
        return root;
    }

    public static List<ClientMeta> deserializeMetadata(CompoundTag root) {
        List<ClientMeta> out = new ArrayList<>();
        ListTag list = root.getList("entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            ResourceLocation id = ResourceLocation.tryParse(t.getString("id"));
            if (id == null) continue;
            out.add(new ClientMeta(id, t.getString("name"), t.getString("author"), t.getString("license"),
                    t.getString("target"), t.getString("kind"), t.getInt("binds"), t.getInt("params")));
        }
        return Collections.unmodifiableList(out);
    }

    /** Split between entries so every payload is valid SNBT even with a large library. */
    public List<String> metadataPages(String target) {
        var pages = new ArrayList<String>();
        var page = new StringBuilder("{entries:[");
        for (var tag : serializeMetadata().getList("entries", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) tag;
            String type = entry.getString("target");
            if (!type.isBlank() && !type.equalsIgnoreCase(target)) continue;
            String row = entry.toString();
            if (row.length() > 63970) {
                MiCore.LOGGER.warn("Skipping oversized PLC metadata {}", entry.getString("id"));
                continue;
            }
            if (page.length() + row.length() + 3 > 64000) {
                pages.add(page.append("]}").toString());
                page = new StringBuilder("{append:1b,entries:[");
            }
            if (page.charAt(page.length() - 1) != '[') page.append(',');
            page.append(row);
        }
        pages.add(page.append("]}").toString());
        return pages;
    }
}
