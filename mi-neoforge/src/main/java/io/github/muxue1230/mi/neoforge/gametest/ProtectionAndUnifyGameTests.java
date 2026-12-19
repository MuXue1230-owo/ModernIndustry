package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.process.OutputUnification;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

/**
 * 第一批兼容测试：多方块防搬动安全标签（Carry On / Building Gadgets 2 / AE2 Spatial IO）、
 * 通用工业 {@code c:} 标签层，以及大型整合包产物统一扩展（AllTheOres / FTB Materials）。
 * 使用 {@code -Pwith_protection_compat}（或单个 {@code -Pwith_carryon} / {@code -Pwith_bg2}
 * / {@code -Pwith_alltheores} / {@code -Pwith_ftbmaterials}）运行。
 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ProtectionAndUnifyGameTests {
    private ProtectionAndUnifyGameTests() {}

    /** 核心验证（始终运行）：防搬动黑名单标签与通用工业 c: 物品/流体标签全部就位。 */
    @GameTest(template = TEMPLATE)
    public static void coreIndustrialTagsAndProtectionPresent(GameTestHelper h) {
        Block controller = BuiltInRegistries.BLOCK.get(MiConstants.id("blast_furnace_controller"));
        Block fluidPort = BuiltInRegistries.BLOCK.get(MiConstants.id("fluid_input_port"));
        Block casing = BuiltInRegistries.BLOCK.get(MiConstants.id("machine_casing"));
        for (Block b : new Block[]{controller, fluidPort, casing}) {
            check(h, blockInTag(b, "c:relocation_not_supported"), b + " 应在 #c:relocation_not_supported");
            check(h, blockInTag(b, "create:non_movable"), b + " 应在 #create:non_movable");
            check(h, blockInTag(b, "carryon:block_blacklist"), b + " 应在 #carryon:block_blacklist");
            check(h, blockInTag(b, "buildinggadgets2:deny"), b + " 应在 #buildinggadgets2:deny");
        }

        // 通用工业物品标签
        check(h, itemInTag(MiItems.COKE.get(), "c:coal_coke"), "mi:coke 应在 #c:coal_coke");
        check(h, itemInTag(MiItems.SLAG.get(), "c:slag"), "mi:slag 应在 #c:slag");
        check(h, itemInTag(MiItems.SLAG.get(), "createmetallurgy:slag"), "mi:slag 应在 #createmetallurgy:slag");
        check(h, itemInTag(MiItems.POLYETHYLENE.get(), "c:plastics"), "mi:polyethylene 应在 #c:plastics");
        check(h, itemInTag(MiItems.SYNTHETIC_RUBBER.get(), "c:rubbers"), "mi:synthetic_rubber 应在 #c:rubbers");
        check(h, itemInTag(MiItems.NATIVE_SULFUR.get(), "c:dusts/sulfur"), "mi:native_sulfur 应在 #c:dusts/sulfur");

        // 通用工业化工与熔融金属流体标签
        check(h, fluidInTag(MiFluids.SULFURIC_ACID.get(), "c:sulfuric_acid"), "mi:sulfuric_acid 应在 #c:sulfuric_acid");
        check(h, fluidInTag(MiFluids.CHLORINE.get(), "c:chlorine"), "mi:chlorine 应在 #c:chlorine");
        check(h, fluidInTag(MiFluids.HYDROGEN.get(), "c:hydrogen"), "mi:hydrogen 应在 #c:hydrogen");
        check(h, fluidInTag(MiFluids.AMMONIA.get(), "c:ammonia"), "mi:ammonia 应在 #c:ammonia");
        check(h, fluidInTag(MiFluids.BRINE.get(), "c:brine"), "mi:brine 应在 #c:brine");
        check(h, fluidInTag(MiFluids.SULFUR_DIOXIDE.get(), "c:sulfur_dioxide"), "mi:sulfur_dioxide 应在 #c:sulfur_dioxide");
        check(h, fluidInTag(MiFluids.LOW_PRESSURE_STEAM.get(), "c:steam"), "mi:low_pressure_steam 应在 #c:steam");
        for (String metal : new String[]{"iron", "copper", "zinc", "tin", "brass", "bronze", "steel", "aluminum"}) {
            Fluid f = BuiltInRegistries.FLUID.get(MiConstants.id("molten_" + metal));
            check(h, fluidInTag(f, "c:molten_" + metal), "mi:molten_" + metal + " 应在 #c:molten_" + metal);
        }
        h.succeed();
    }

    /** Carry On 2.2.6 实测：ListHandler.isForbidden 必须拒绝抱起 MI 多方块控制器、端口与外壳。 */
    @GameTest(template = TEMPLATE)
    public static void carryOnBlocksMultiblockPickup(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "carryon", "ProtectionAndUnifyGameTests.carryOnBlocksMultiblockPickup")) return;
        try {
            Class<?> handler = Class.forName("tschipp.carryon.common.config.ListHandler");
            var isPermitted = handler.getMethod("isPermitted", Block.class);
            for (String id : new String[]{"blast_furnace_controller", "fluid_input_port", "item_output_port", "machine_casing"}) {
                Block b = BuiltInRegistries.BLOCK.get(MiConstants.id(id));
                boolean permitted = (boolean) isPermitted.invoke(null, b);
                check(h, !permitted, "Carry On ListHandler.isPermitted 应禁止抱起 mi:" + id);
            }
            h.succeed();
        } catch (ReflectiveOperationException e) {
            h.fail("反射校验 Carry On ListHandler 失败: " + e);
        }
    }

    /** Building Gadgets 2 实测：buildinggadgets2:deny 标签应拦截 MI 多方块成员。 */
    @GameTest(template = TEMPLATE)
    public static void buildingGadgets2DeniesMultiblocks(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "buildinggadgets2", "ProtectionAndUnifyGameTests.buildingGadgets2DeniesMultiblocks")) return;
        for (String id : new String[]{"blast_furnace_controller", "fluid_input_port", "lv_energy_port", "machine_casing"}) {
            Block b = BuiltInRegistries.BLOCK.get(MiConstants.id(id));
            check(h, blockInTag(b, "buildinggadgets2:deny"), "Building Gadgets 2 deny 标签应拦截 mi:" + id);
        }
        h.succeed();
    }

    /** AE2 Spatial IO 实测：ae2:blacklisted/spatial 经 #c:relocation_not_supported 拦截 MI 多方块成员。 */
    @GameTest(template = TEMPLATE)
    public static void ae2SpatialBlacklistsMultiblocks(GameTestHelper h) {
        if (!CompatTestGuard.requireAdapter(h, "ae2", "ProtectionAndUnifyGameTests.ae2SpatialBlacklistsMultiblocks")) return;
        for (String id : new String[]{"blast_furnace_controller", "fluid_input_port", "machine_casing"}) {
            Block b = BuiltInRegistries.BLOCK.get(MiConstants.id(id));
            check(h, blockInTag(b, "ae2:blacklisted/spatial"), "AE2 空间存储黑名单应包含 mi:" + id);
        }
        h.succeed();
    }

    /** AllTheOres 产物统一兜底验证（装 ATO 且未装 Create/IE/Mekanism 时统一至 ATO）。 */
    @GameTest(template = TEMPLATE)
    public static void allTheOresUnification(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "alltheores", "ProtectionAndUnifyGameTests.allTheOresUnification")) return;
        Item resolvedPlat = OutputUnification.targetOf(BuiltInRegistries.ITEM.get(MiConstants.id("platinum_ingot")));
        check(h, !BuiltInRegistries.ITEM.getKey(resolvedPlat).getNamespace().equals(MiConstants.MOD_ID),
                "装有 AllTheOres 时 platinum_ingot 应被统一替换，实际 " + BuiltInRegistries.ITEM.getKey(resolvedPlat));
        Item resolvedSteel = OutputUnification.targetOf(BuiltInRegistries.ITEM.get(MiConstants.id("steel_ingot")));
        check(h, !BuiltInRegistries.ITEM.getKey(resolvedSteel).getNamespace().equals(MiConstants.MOD_ID),
                "装有 AllTheOres 时 steel_ingot 应被统一替换，实际 " + BuiltInRegistries.ITEM.getKey(resolvedSteel));
        h.succeed();
    }

    /** FTB Materials 产物统一兜底验证（含 tungsten_ingot）。 */
    @GameTest(template = TEMPLATE)
    public static void ftbMaterialsUnification(GameTestHelper h) {
        if (!CompatTestGuard.requireModLoaded(h, "ftbmaterials", "ProtectionAndUnifyGameTests.ftbMaterialsUnification")) return;
        Item resolvedTungsten = OutputUnification.targetOf(BuiltInRegistries.ITEM.get(MiConstants.id("tungsten_ingot")));
        check(h, !BuiltInRegistries.ITEM.getKey(resolvedTungsten).getNamespace().equals(MiConstants.MOD_ID),
                "装有 FTB Materials 时 tungsten_ingot 应被统一替换，实际 " + BuiltInRegistries.ITEM.getKey(resolvedTungsten));
        h.succeed();
    }

    private static boolean blockInTag(Block b, String tagId) {
        return b.builtInRegistryHolder().is(TagKey.create(Registries.BLOCK, ResourceLocation.parse(tagId)));
    }

    private static boolean itemInTag(Item i, String tagId) {
        return i.builtInRegistryHolder().is(TagKey.create(Registries.ITEM, ResourceLocation.parse(tagId)));
    }

    private static boolean fluidInTag(Fluid f, String tagId) {
        return f.builtInRegistryHolder().is(TagKey.create(Registries.FLUID, ResourceLocation.parse(tagId)));
    }
}
