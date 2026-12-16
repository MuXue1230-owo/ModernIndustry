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
}
