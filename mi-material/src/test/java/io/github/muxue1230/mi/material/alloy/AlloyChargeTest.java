package io.github.muxue1230.mi.material.alloy;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.material.alloy.AlloyResolverTest.ALLOYS;
import static io.github.muxue1230.mi.material.alloy.AlloyResolverTest.BRASS;
import static io.github.muxue1230.mi.material.alloy.AlloyResolverTest.CU;
import static io.github.muxue1230.mi.material.alloy.AlloyResolverTest.ZN;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 主规格 2.5：一炉按进料口存量比例取料，比例由玩家计量。 */
class AlloyChargeTest {
    static final Map<ResourceLocation, Integer> PURE_CU = Map.of(CU, AlloyCharge.WHOLE);
    static final Map<ResourceLocation, Integer> PURE_ZN = Map.of(ZN, AlloyCharge.WHOLE);

    @Test
    void stockRatioTwoToOneMakesBrass() {
        var p = AlloyCharge.plan(List.of(PURE_CU, PURE_ZN), new int[]{64, 32}, 9, ALLOYS);
        assertArrayEquals(new int[]{6, 3}, p.takes());
        assertEquals(BRASS, AlloyResolver.asAlloy(p.result()).orElseThrow());
    }

    @Test
    void driftingStockStillRoundsToNearest() {
        // 64 : 30 → 6.13 : 2.87，最大余数法给锌补一件
        assertArrayEquals(new int[]{6, 3}, AlloyCharge.allocate(new int[]{64, 30}, 9));
    }

    @Test
    void equalStockIsOffSpec() {
        var p = AlloyCharge.plan(List.of(PURE_CU, PURE_ZN), new int[]{10, 10}, 9, ALLOYS);
        assertInstanceOf(AlloyResolver.Result.OffSpec.class, p.result());
        assertEquals(10_000, p.fractions().values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void notEnoughForAChargeWaits() {
        assertNull(AlloyCharge.plan(List.of(PURE_CU, PURE_ZN), new int[]{4, 4}, 9, ALLOYS));
    }

    @Test
    void remeltingOffSpecWithCopperFixesIt() {
        // 不合格合金 50/50 三件 + 铜六件：铜 (1.5 + 6) / 9 = 83%，还是偏离；铜 x 件时找到合格点
        Map<ResourceLocation, Integer> half = Map.of(CU, 5000, ZN, 5000);
        var bad = AlloyCharge.plan(List.of(half, PURE_CU), new int[]{3, 6}, 9, ALLOYS);
        assertInstanceOf(AlloyResolver.Result.OffSpec.class, bad.result());
        // 不合格合金 6 件 + 铜 3 件：铜 (3 + 3) / 9 = 66.7%，合格黄铜
        var good = AlloyCharge.plan(List.of(half, PURE_CU), new int[]{6, 3}, 9, ALLOYS);
        assertEquals(BRASS, AlloyResolver.asAlloy(good.result()).orElseThrow());
    }

    @Test
    void neverTakesMoreThanStock() {
        int[] t = AlloyCharge.allocate(new int[]{1, 1, 100}, 9);
        assertEquals(9, t[0] + t[1] + t[2]);
        for (int i = 0; i < 3; i++) assert t[i] <= new int[]{1, 1, 100}[i];
    }
}
