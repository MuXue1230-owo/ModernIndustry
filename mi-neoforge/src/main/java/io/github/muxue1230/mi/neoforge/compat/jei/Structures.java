package io.github.muxue1230.mi.neoforge.compat.jei;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.multiblock.StructureRegistry;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinitionParser;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/**
 * 客户端拿结构定义：单人游戏直接用服务端已加载的；连专用服务器时客户端没有数据包，读模组自带的定义文件。
 */
final class Structures {
    private static List<StructureDefinition> builtIn;

    private Structures() {}

    static Collection<StructureDefinition> all() {
        Collection<StructureDefinition> loaded = StructureRegistry.INSTANCE.all();
        if (!loaded.isEmpty()) return loaded;
        if (builtIn == null) builtIn = readBuiltIn();
        return builtIn;
    }

    private static List<StructureDefinition> readBuiltIn() {
        List<StructureDefinition> out = new ArrayList<>();
        var file = ModList.get().getModFileById(MiConstants.MOD_ID);
        if (file == null) return out;
        Path dir = file.getFile().findResource("data", MiConstants.MOD_ID, "mi", "structure");
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String name = p.getFileName().toString();
                ResourceLocation id = MiConstants.id(name.substring(0, name.length() - 5));
                try (Reader r = Files.newBufferedReader(p)) {
                    JsonObject json = JsonParser.parseReader(r).getAsJsonObject();
                    var kind = StructureDefinitionParser.kind(json);
                    if (kind == io.github.muxue1230.mi.api.multiblock.StructureKind.COMPOSITE
                            || kind == io.github.muxue1230.mi.api.multiblock.StructureKind.SPATIAL) continue; // 没有方块图样，JEI 不展示
                    out.add(StructureDefinitionParser.parse(id, json));
                } catch (IOException | RuntimeException e) {
                    io.github.muxue1230.mi.core.MiCore.LOGGER.warn("JEI：读取结构 {} 失败：{}", id, e.getMessage());
                }
            }
        } catch (IOException e) {
            io.github.muxue1230.mi.core.MiCore.LOGGER.warn("JEI：列出结构定义失败：{}", e.getMessage());
        }
        return out;
    }
}
