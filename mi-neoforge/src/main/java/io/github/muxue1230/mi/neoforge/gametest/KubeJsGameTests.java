package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/** KubeJS 2101 配方结构定义验证（需要 -Pwith_kubejs 运行）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class KubeJsGameTests {
    private KubeJsGameTests() {}

    /** 阶段 2 / D5 / G8 验收：KubeJS 加载后 mi:process RecipeSchema 已注册且包含全部字段与值域校验。 */
    @GameTest(template = TEMPLATE)
    public static void processSchemaRegistered(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "kubejs", "KubeJsGameTests.processSchemaRegistered")) return;
        Probe.verify(h);
    }

    static final class Probe {
        static void verify(GameTestHelper h) {
            var schema = io.github.muxue1230.mi.neoforge.compat.kubejs.ProcessRecipeSchema.SCHEMA;
            check(h, schema.getKey("process") != null, "mi:process schema 应包含 process 字段");
            check(h, schema.getKey("duration") != null, "mi:process schema 应包含 duration 字段");
            check(h, schema.getKey("item_inputs") != null, "mi:process schema 应包含 item_inputs 字段");
            check(h, schema.getKey("item_outputs") != null, "mi:process schema 应包含 item_outputs 字段");
            check(h, schema.getKey("fluid_inputs") != null, "mi:process schema 应包含 fluid_inputs 字段");
            check(h, schema.getKey("fluid_outputs") != null, "mi:process schema 应包含 fluid_outputs 字段");
            check(h, schema.getKey("energy") != null, "mi:process schema 应包含 energy 字段");
            check(h, schema.getKey("conditions") != null, "mi:process schema 应包含 conditions 字段");
            check(h, schema.getKey("operations") != null, "mi:process schema 应包含 operations 字段");
            check(h, schema.constructors().containsKey(2) && schema.constructors().containsKey(4),
                    "mi:process schema 应提供 2 参和 4 参构造器");
            // 校验服务端 KubeJS ScriptManager 已把 mi:process 注册进 RecipeSchemaStorage
            var resources = h.getLevel().getServer().getServerResources().managers();
            var kjs = ((dev.latvian.mods.kubejs.core.ReloadableServerResourcesKJS) resources).kjs$getServerScriptManager();
            check(h, kjs != null, "服务端应存在 KubeJS ServerScriptManager");
            var ns = kjs.recipeSchemaStorage.namespace(MiConstants.MOD_ID);
            check(h, ns != null && ns.get("process") != null, "RecipeSchemaStorage 应已注册 mi:process");
            var schemaType = ns.get("process");
            check(h, schemaType.schema == schema, "RecipeSchemaStorage 中的 mi:process 应为 ProcessRecipeSchema.SCHEMA");
            // 校验字段 Codec 对合法/非法值的反馈（阶段 2 验收）
            var ops = com.mojang.serialization.JsonOps.INSTANCE;
            var durationCodec = io.github.muxue1230.mi.neoforge.compat.kubejs.ProcessRecipeSchema.DURATION.component.codec();
            check(h, durationCodec.parse(ops, new com.google.gson.JsonPrimitive(200)).isSuccess(),
                    "duration=200 应通过校验");
            check(h, durationCodec.parse(ops, new com.google.gson.JsonPrimitive(0)).isError(),
                    "duration=0 应被校验拒绝并报错");
            var processCodec = io.github.muxue1230.mi.neoforge.compat.kubejs.ProcessRecipeSchema.PROCESS.component.codec();
            check(h, processCodec.parse(ops, new com.google.gson.JsonPrimitive("mi:jaw_crusher")).isSuccess(),
                    "process=mi:jaw_crusher 应通过校验");
            check(h, processCodec.parse(ops, new com.google.gson.JsonPrimitive("INVALID ID!!")).isError(),
                    "非法 process ResourceLocation 应被校验拒绝并报错");
            h.succeed();
        }
    }
}
