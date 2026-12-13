package io.github.muxue1230.mi.neoforge.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.muxue1230.mi.api.MiConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/**
 * 资源完整性：每个 MI 方块和物品都要有方块状态 / 物品模型、模型引用的父模型和材质都要存在，
 * 名字在 en_us 和 zh_cn 里都要有。缺了的话游戏里会显示紫黑方块或者 item.mi.xxx 这样的键名。
 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class AssetGameTests {
    private static final Logger LOG = LoggerFactory.getLogger("MI/AssetCheck");

    private AssetGameTests() {}

    @GameTest(template = TEMPLATE)
    public static void everyBlockAndItemHasModelTextureAndName(GameTestHelper h) {
        JsonObject en = json("assets/mi/lang/en_us.json");
        JsonObject zh = json("assets/mi/lang/zh_cn.json");
        if (en == null || zh == null) {
            h.fail("读不到 assets/mi/lang/*.json，资源不在类路径上，检查无法进行");
            return;
        }
        List<String> problems = new ArrayList<>();
        Set<String> checkedModels = new HashSet<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
            if (!id.getNamespace().equals(MiConstants.MOD_ID)) continue;
            String where = "方块 " + id;
            JsonObject states = json("assets/mi/blockstates/" + id.getPath() + ".json");
            if (states == null) {
                problems.add(where + "：缺方块状态 blockstates/" + id.getPath() + ".json");
            } else {
                for (String model : stateModels(states)) checkModel(model, where, problems, checkedModels, 0);
            }
            name(block.getName(), where, en, zh, problems);
        }
        for (Item item : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (!id.getNamespace().equals(MiConstants.MOD_ID)) continue;
            String where = "物品 " + id;
            String model = "mi:item/" + id.getPath();
            if (resource(model, "models", ".json") == null) {
                problems.add(where + "：缺物品模型 models/item/" + id.getPath() + ".json");
            } else {
                checkModel(model, where, problems, checkedModels, 0);
            }
            if (!(item instanceof BlockItem)) name(item.getName(new ItemStack(item)), where, en, zh, problems);
        }
        for (String p : problems) LOG.error("资源缺失：{}", p);
        if (!problems.isEmpty()) {
            h.fail(problems.size() + " 处资源缺失，前几处：" + String.join("；", problems.subList(0, Math.min(8, problems.size()))));
            return;
        }
        h.succeed();
    }

    /** 名字里用到的每个翻译键（材料物品是「形态 + 材料」两层）都要在两种语言里有。 */
    private static void name(Component c, String where, JsonObject en, JsonObject zh, List<String> problems) {
        if (c.getContents() instanceof TranslatableContents t) {
            String key = t.getKey();
            if (!en.has(key)) problems.add(where + "：en_us 缺名字 " + key);
            if (!zh.has(key)) problems.add(where + "：zh_cn 缺名字 " + key);
            for (Object arg : t.getArgs()) if (arg instanceof Component a) name(a, where, en, zh, problems);
        }
        for (Component sib : c.getSiblings()) name(sib, where, en, zh, problems);
    }

    /** 方块状态里用到的模型（variants 和 multipart 两种写法）。 */
    private static List<String> stateModels(JsonObject states) {
        List<String> out = new ArrayList<>();
        if (states.has("variants")) {
            for (var e : states.getAsJsonObject("variants").entrySet()) collectModels(e.getValue(), out);
        }
        if (states.has("multipart")) {
            for (JsonElement part : states.getAsJsonArray("multipart")) collectModels(part.getAsJsonObject().get("apply"), out);
        }
        return out;
    }

    private static void collectModels(JsonElement e, List<String> out) {
        if (e instanceof JsonArray arr) {
            for (JsonElement x : arr) collectModels(x, out);
        } else if (e instanceof JsonObject o && o.has("model")) {
            out.add(o.get("model").getAsString());
        }
    }

    /** 只查 mi 命名空间的模型：父模型链和 textures 里的材质都要在。 */
    private static void checkModel(String model, String where, List<String> problems, Set<String> checked, int depth) {
        ResourceLocation rl = ResourceLocation.parse(model);
        if (!rl.getNamespace().equals(MiConstants.MOD_ID) || depth > 16) return;
        if (!checked.add(model + "|" + where)) return;
        JsonObject m = json("assets/mi/models/" + rl.getPath() + ".json");
        if (m == null) {
            problems.add(where + "：缺模型 models/" + rl.getPath() + ".json");
            return;
        }
        if (m.has("textures")) {
            for (var t : m.getAsJsonObject("textures").entrySet()) {
                String tex = t.getValue().getAsString();
                if (tex.startsWith("#")) continue;
                if (resource(tex, "textures", ".png") == null) {
                    problems.add(where + "：模型 " + rl.getPath() + " 的材质 " + tex + " 不存在");
                }
            }
        }
        if (m.has("parent")) checkModel(m.get("parent").getAsString(), where, problems, checked, depth + 1);
    }

    /** 只对 mi 命名空间判断是否存在，别的命名空间（原版、其他模组）当作存在。 */
    private static Object resource(String loc, String dir, String ext) {
        ResourceLocation rl = ResourceLocation.parse(loc);
        if (!rl.getNamespace().equals(MiConstants.MOD_ID)) return Boolean.TRUE;
        return AssetGameTests.class.getClassLoader().getResource("assets/mi/" + dir + "/" + rl.getPath() + ext);
    }

    private static JsonObject json(String path) {
        try (InputStream in = AssetGameTests.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) return null;
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
