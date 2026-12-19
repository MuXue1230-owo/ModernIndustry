package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.neoforge.compat.MiCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/** 沉浸工程兼容（需要 -Pwith_ie 运行；没装时直接通过）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ImmersiveEngineeringGameTests {
    private ImmersiveEngineeringGameTests() {}

    /** 互通配方都加载上了：破碎机粉碎现代工业矿石、柴油发电机烧现代工业柴油、现代工业锅炉烧生物柴油。 */
    @GameTest(template = TEMPLATE)
    public static void interopRecipesLoad(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "immersiveengineering", "ImmersiveEngineeringGameTests.interopRecipesLoad")) return;
        var rm = h.getLevel().getRecipeManager();
        for (String id : new String[]{"compat/immersiveengineering/crusher/sphalerite_ore", "compat/immersiveengineering/crusher/bauxite",
                "compat/immersiveengineering/generator_fuel/diesel", "compat/immersiveengineering/small_boiler_biodiesel",
                "compat/immersiveengineering/arcfurnace/galena_concentrate"}) {
            check(h, rm.byKey(MiConstants.id(id)).isPresent(), "应加载配方 mi:" + id);
        }
        var diesel = BuiltInRegistries.FLUID.get(MiConstants.id("diesel"));
        check(h, diesel.defaultFluidState().is(net.minecraft.tags.FluidTags.create(ResourceLocation.parse("c:diesel"))), "现代工业柴油应在 c:diesel 里");
        h.succeed();
    }

    /** 并网变流器送出模式往下方的沉浸工程 LV 蓄电器推 FE（蓄电器默认只有顶面输入）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void converterPushesIntoCapacitor(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "immersiveengineering", "ImmersiveEngineeringGameTests.converterPushesIntoCapacitor")) return;
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, pos, io.github.muxue1230.mi.machines.MiPower.GRID_TIE_CONVERTER.get().defaultBlockState());
        var c = (io.github.muxue1230.mi.machines.power.GridTieConverterBlock.ConverterBlockEntity) h.getLevel().getBlockEntity(pos);
        c.guiButton(null, 2);
        ProcessGameTests.put(h, pos.west(), io.github.muxue1230.mi.machines.MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        ProcessGameTests.put(h, pos.below(), BuiltInRegistries.BLOCK.get(ResourceLocation.parse("immersiveengineering:capacitor_lv")).defaultBlockState());
        h.runAfterDelay(40, () -> {
            var cap = h.getLevel().getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK, pos.below(), Direction.UP);
            check(h, cap != null, "蓄电器顶面应有 FE 能力");
            check(h, cap.getEnergyStored() > 0, "蓄电器应收到 FE，实际 " + cap.getEnergyStored());
            h.succeed();
        });
    }
}
