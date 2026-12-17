package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.GridTieConverterBlock;
import io.github.muxue1230.mi.neoforge.compat.balance.CompatBalance;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 兼容框架：并网变流器、平衡方式的数据包换算。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CompatGameTests {
    private CompatGameTests() {}

    /** 并入：外部送 600 FE 进来，扣 5% 损耗按 2.5 J/FE 存成焦耳，再喂给贴着的电动机；每 tick 不超过 LV 额定（1600 J）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void converterImportsFe(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiPower.GRID_TIE_CONVERTER.get().defaultBlockState());
        var c = (GridTieConverterBlock.ConverterBlockEntity) h.getLevel().getBlockEntity(pos);
        var fe = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, pos, null);
        check(h, fe != null && fe.canReceive() && !fe.canExtract(), "并入模式应只收 FE");
        int got = fe.receiveEnergy(600, false);
        check(h, got == 600, "应收下 600 FE，实际 " + got);
        check(h, c.stored() == 1425, "600 FE 应折成 1425 J，实际 " + c.stored());
        int more = fe.receiveEnergy(10000, false);
        check(h, more == 73, "同一 tick 只能再收到 LV 额定剩下的 175 J（73 FE），实际 " + more);
        put(h, pos.east(), MiPower.ELECTRIC_MOTOR.get().defaultBlockState());
        h.runAfterDelay(10, () -> {
            check(h, c.stored() < 1600, "贴着的电动机应取走电能，剩 " + c.stored());
            h.succeed();
        });
    }

    /** 送出：创造模式发电机给变流器充电，外部从它取 FE（扣损耗）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 60)
    public static void converterExportsFe(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiPower.GRID_TIE_CONVERTER.get().defaultBlockState());
        var c = (GridTieConverterBlock.ConverterBlockEntity) h.getLevel().getBlockEntity(pos);
        c.guiButton(null, 2);
        check(h, c.exporting(), "按钮 2 应切到送出");
        put(h, pos.west(), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        h.runAfterDelay(5, () -> {
            check(h, c.stored() == c.capacity(), "发电机应充满缓冲，实际 " + c.stored());
            var fe = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, pos, null);
            check(h, fe != null && fe.canExtract() && !fe.canReceive(), "送出模式应只放 FE");
            int n = fe.extractEnergy(500, false);
            check(h, n == 500, "应放出 500 FE，实际 " + n);
            int rest = fe.extractEnergy(Integer.MAX_VALUE, true);
            check(h, rest == 107, "同一 tick 只能再放 LV 额定剩下的 107 FE，实际 " + rest);
            h.succeed();
        });
    }

    /** 平衡方式与启用的数据包互相换算。 */
    @GameTest(template = TEMPLATE)
    public static void balanceTiersMapToPacks(GameTestHelper h) {
        List<String> base = List.of("vanilla", "mod_resources");
        var b = CompatBalance.applyTier("create", CompatBalance.Tier.BALANCED, base);
        check(h, CompatBalance.tierOf("create", b) == CompatBalance.Tier.BALANCED, "应为 MI 平衡");
        var c = CompatBalance.applyTier("create", CompatBalance.Tier.CUSTOM, b);
        check(h, CompatBalance.tierOf("create", c) == CompatBalance.Tier.CUSTOM && !c.contains(CompatBalance.balancedId("create")), "自定义应替换平衡包");
        var n = CompatBalance.applyTier("create", CompatBalance.Tier.NATIVE, c);
        check(h, CompatBalance.tierOf("create", n) == CompatBalance.Tier.NATIVE && n.equals(base), "原始数值应去掉两个包");
        h.succeed();
    }

    /** G4 验收：有平衡内容的模组有真实平衡包，AE2 没有空壳平衡包也不出现在平衡适配器列表里。 */
    @GameTest(template = TEMPLATE)
    public static void balancePacksMatchRealContent(GameTestHelper h) {
        check(h, CompatBalance.hasPack("create_balanced"), "create_balanced 应包含实际配方文件");
        check(h, CompatBalance.hasPack("mekanism_balanced"), "mekanism_balanced 应包含实际配方文件");
        check(h, CompatBalance.hasPack("immersiveengineering_balanced"), "immersiveengineering_balanced 应包含实际配方文件");
        check(h, !CompatBalance.hasPack("ae2_balanced"), "ae2 不应存在空壳平衡包");
        check(h, io.github.muxue1230.mi.neoforge.compat.MiCompat.balanceAdapters().stream()
                .noneMatch(a -> a.modId().equals("ae2")), "ae2 不应出现在平衡适配器列表中");
        h.succeed();
    }

    /** 阶段 1 / D3 + 非油气扩展验收：按当前已加载的兼容模组核对全部 10 种重名金属锭的主产物统一和隐藏列表。 */
    @GameTest(template = TEMPLATE)
    public static void unificationCoversAllOverlappingMetals(GameTestHelper h) {
        boolean create = io.github.muxue1230.mi.neoforge.compat.MiCompat.active("create");
        boolean mek = io.github.muxue1230.mi.neoforge.compat.MiCompat.active("mekanism");
        boolean ie = io.github.muxue1230.mi.neoforge.compat.MiCompat.active("immersiveengineering");
        boolean cm = io.github.muxue1230.mi.neoforge.compat.MiCompat.loaded("createmetallurgy");
        boolean oritech = io.github.muxue1230.mi.neoforge.compat.MiCompat.loaded("oritech");
        boolean ato = io.github.muxue1230.mi.neoforge.compat.MiCompat.loaded("alltheores");
        boolean ftb = io.github.muxue1230.mi.neoforge.compat.MiCompat.loaded("ftbmaterials");

        assertUnified(h, "mi:zinc_ingot", create ? "create:zinc_ingot" : ato ? "alltheores:zinc_ingot" : ftb ? "ftbmaterials:zinc_ingot" : "mi:zinc_ingot");
        assertUnified(h, "mi:brass_ingot", create ? "create:brass_ingot" : ato ? "alltheores:brass_ingot" : ftb ? "ftbmaterials:brass_ingot" : "mi:brass_ingot");
        assertUnified(h, "mi:steel_ingot", ie ? "immersiveengineering:ingot_steel" : mek ? "mekanism:ingot_steel" : cm ? "createmetallurgy:steel_ingot" : oritech ? "oritech:steel_ingot" : ato ? "alltheores:steel_ingot" : ftb ? "ftbmaterials:steel_ingot" : "mi:steel_ingot");
        assertUnified(h, "mi:lead_ingot", mek ? "mekanism:ingot_lead" : ie ? "immersiveengineering:ingot_lead" : ato ? "alltheores:lead_ingot" : ftb ? "ftbmaterials:lead_ingot" : "mi:lead_ingot");
        assertUnified(h, "mi:tin_ingot", mek ? "mekanism:ingot_tin" : ato ? "alltheores:tin_ingot" : ftb ? "ftbmaterials:tin_ingot" : "mi:tin_ingot");
        assertUnified(h, "mi:bronze_ingot", mek ? "mekanism:ingot_bronze" : ato ? "alltheores:bronze_ingot" : ftb ? "ftbmaterials:bronze_ingot" : "mi:bronze_ingot");
        assertUnified(h, "mi:aluminum_ingot", ie ? "immersiveengineering:ingot_aluminum" : ato ? "alltheores:aluminum_ingot" : ftb ? "ftbmaterials:aluminum_ingot" : "mi:aluminum_ingot");
        assertUnified(h, "mi:nickel_ingot", ie ? "immersiveengineering:ingot_nickel" : oritech ? "oritech:nickel_ingot" : ato ? "alltheores:nickel_ingot" : ftb ? "ftbmaterials:nickel_ingot" : "mi:nickel_ingot");
        assertUnified(h, "mi:platinum_ingot", oritech ? "oritech:platinum_ingot" : ato ? "alltheores:platinum_ingot" : ftb ? "ftbmaterials:platinum_ingot" : "mi:platinum_ingot");
        assertUnified(h, "mi:tungsten_ingot", cm ? "createmetallurgy:tungsten_ingot" : ftb ? "ftbmaterials:tungsten_ingot" : "mi:tungsten_ingot");
        h.succeed();
    }

    private static void assertUnified(GameTestHelper h, String srcId, String expectedId) {
        var src = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(srcId));
        var actual = io.github.muxue1230.mi.process.OutputUnification.targetOf(src);
        var actualId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(actual).toString();
        check(h, actualId.equals(expectedId), srcId + " 应统一到 " + expectedId + "，实际 " + actualId);
        boolean shouldHide = !srcId.equals(expectedId);
        check(h, io.github.muxue1230.mi.process.OutputUnification.replaced(src) == shouldHide,
                srcId + " replaced 应为 " + shouldHide);
        boolean inHidden = io.github.muxue1230.mi.process.OutputUnification.hiddenItems().stream().anyMatch(s -> s.is(src));
        check(h, inHidden == shouldHide, srcId + " hiddenItems 状态应为 " + shouldHide);
    }

    /** 阶段 1 / D4 验收：原版活塞推不动多方块外壳、端口和控制器（PushReaction.BLOCK + 标签）。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void pistonCannotMoveMultiblockMembers(GameTestHelper h) {
        var level = h.getLevel();
        var memberTag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, MiConstants.id("multiblock_members"));
        var nonMovableTag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK,
                net.minecraft.resources.ResourceLocation.parse("create:non_movable"));
        var casing = io.github.muxue1230.mi.machines.MiBlocks.MACHINE_CASING.get();
        var port = io.github.muxue1230.mi.logistics.MiLogistics.ITEM_INPUT_PORT.get();
        var ctrl = io.github.muxue1230.mi.machines.MiBlocks.BLAST_FURNACE_CONTROLLER.get();
        for (var b : List.of(casing, port, ctrl)) {
            check(h, b.defaultBlockState().getPistonPushReaction() == net.minecraft.world.level.material.PushReaction.BLOCK,
                    b + " 推动反应应为 BLOCK");
            check(h, b.defaultBlockState().is(memberTag), b + " 应挂 #mi:multiblock_members");
            check(h, b.defaultBlockState().is(nonMovableTag), b + " 应挂 #create:non_movable");
        }
        BlockPos pistonPos = h.absolutePos(new BlockPos(1, 1, 2));
        BlockPos targetPos = pistonPos.east();
        put(h, targetPos, casing.defaultBlockState());
        put(h, pistonPos, net.minecraft.world.level.block.Blocks.PISTON.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, net.minecraft.core.Direction.EAST));
        put(h, pistonPos.west(), net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState());
        h.runAfterDelay(10, () -> {
            check(h, level.getBlockState(targetPos).is(casing), "原版活塞不应推动外壳方块");
            check(h, level.getBlockState(targetPos.east()).isAir(), "外壳后方应保持空气");
            h.succeed();
        });
    }
}
