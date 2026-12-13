package io.github.muxue1230.mi.neoforge.gametest;

import com.google.gson.JsonParser;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.multiblock.StructureRegistry;
import io.github.muxue1230.mi.multiblock.Transform;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.multiblock.definition.BlockMatcher;
import io.github.muxue1230.mi.multiblock.definition.Cell;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinition;
import io.github.muxue1230.mi.multiblock.definition.StructureDefinitionParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/** issue #3：衍生模组用 mi-api 注册的控制器，在自己命名空间的模块化结构上和 MI 的设施一样成型、计段、失效、修复。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ThirdPartyStructureGameTests {
    private static final ResourceLocation RACK = ResourceLocation.fromNamespaceAndPath(ThirdPartyControllerFixture.NAMESPACE, "rack");
    private static final String JSON = """
            {"kind": "modular", "controller": "mi_apitest:rack_controller",
             "keys": {"C": "minecraft:iron_block", "R": "minecraft:smooth_stone"},
             "head": [["CCC"], ["C@C"], ["CCC"]],
             "segments": [{"name": "bay", "layers": [["RRR"], ["R.R"], ["RRR"]], "min": 1, "max": 4}],
             "tail": [["CCC"], ["CCC"], ["CCC"]],
             "logic": "mi:noop"}
            """;

    private ThirdPartyStructureGameTests() {}

    static StructureDefinition rack() {
        StructureDefinition def = StructureDefinitionParser.parse(RACK, JsonParser.parseString(JSON).getAsJsonObject());
        StructureRegistry.INSTANCE.addBuiltin(def);
        return def;
    }

    @GameTest(template = TEMPLATE)
    public static void thirdPartyControllerFormsLikeCore(GameTestHelper h) {
        if (ThirdPartyControllerFixture.rack == null) {
            h.fail("开发环境没有注册测试用的第三方控制器");
            return;
        }
        StructureDefinition def = rack();
        BlockPos ctrl = new BlockPos(4, 2, 1);
        ControllerBlockEntity be = build(h, RACK, ctrl, Direction.NORTH, new int[]{2});
        check(h, be.getBlockState().is(ThirdPartyControllerFixture.rack.get()), "控制器应是衍生模组注册的方块");
        check(h, be.tryForm(null, true), "第三方结构应当成型：" + be.lastErrors());
        check(h, be.state() == StructureState.FORMED, "状态应为 FORMED，实际 " + be.state());
        check(h, RACK.equals(be.definitionId()), "应匹配到第三方结构，实际 " + be.definitionId());
        check(h, be.context().segmentCount() == 2, "段数应为 2，实际 " + be.context().segmentCount());

        // 拆掉中间段的一块：失效；补回后重新成型
        Transform t = new Transform(Direction.NORTH, false);
        BlockPos member = null;
        for (Cell c : def.layout(new int[]{2})) {
            if (c.matcher() instanceof BlockMatcher.BlockIs b && b.block() == Blocks.SMOOTH_STONE) {
                member = t.apply(h.absolutePos(ctrl), c.x(), c.y(), c.z());
                break;
            }
        }
        check(h, member != null, "找不到段里的成员方块");
        BlockPos m = member;
        h.getLevel().setBlock(m, Blocks.AIR.defaultBlockState(), 3);
        h.runAfterDelay(2, () -> {
            check(h, be.state() == StructureState.INVALIDATED, "拆除成员后应失效，实际 " + be.state());
            h.getLevel().setBlock(m, Blocks.SMOOTH_STONE.defaultBlockState(), 3);
            check(h, be.tryForm(null, true), "修复后应能重新成型：" + be.lastErrors());
            check(h, be.state() == StructureState.FORMED, "修复后应为 FORMED");
            h.succeed();
        });
    }
}
