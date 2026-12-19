package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.plc.c.CHeaders;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/** Public source libraries, selected with the usual data pack priority. A reload only affects future builds. */
public final class PlcHeaders extends SimplePreparableReloadListener<Map<String, String>> {
    public static final PlcHeaders INSTANCE = new PlcHeaders();
    private record Snapshot(Map<String, String> files, String index) {}
    private volatile Snapshot current = new Snapshot(Map.of(), "");

    private PlcHeaders() {}

    public Map<String, String> files() { return current.files; }
    public String index() { return current.index; }

    @Override
    protected Map<String, String> prepare(ResourceManager manager, ProfilerFiller profiler) {
        var files = new TreeMap<String, String>();
        int total = 0;
        String directory = CHeaders.DIRECTORY;
        var resources = manager.listResources(directory, id -> id.getPath().endsWith(".h"));
        for (var id : resources.keySet().stream().sorted().toList()) {
            String name = id.getNamespace() + ":" + id.getPath().substring(directory.length() + 1);
            if (!CHeaders.valid(name, true)) {
                MiCore.LOGGER.warn("Skipping invalid PLC header {}", id);
                continue;
            }
            try (var input = resources.get(id).open()) {
                String source = CHeaders.read(input);
                int bytes = source.getBytes(StandardCharsets.UTF_8).length;
                if (files.size() >= CHeaders.MAX_COUNT || total + bytes > CHeaders.MAX_TOTAL) {
                    MiCore.LOGGER.warn("PLC header capacity exceeded, skipping {}", id);
                    continue;
                }
                total += bytes;
                files.put(name, source);
            } catch (IOException ex) {
                MiCore.LOGGER.warn("Skipping unreadable PLC header {}", id, ex);
            }
        }
        return CHeaders.snapshot(files, true);
    }

    @Override
    protected void apply(Map<String, String> prepared, ResourceManager manager, ProfilerFiller profiler) {
        var index = new StringBuilder();
        prepared.forEach((name, source) -> index.append(name).append(' ').append(CHeaders.digest(source)).append('\n'));
        current = new Snapshot(prepared, index.toString());
        MiCore.LOGGER.info("Loaded {} shared PLC C headers", prepared.size());
    }
}
