package io.github.muxue1230.mi.material.alloy;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按配比投料（主规格 2.5）：熔炉一炉取固定件数的金属，按进料口里各种炉料的存量比例分配，
 * 再按实际成分用 {@link AlloyResolver} 判定。进料比例由玩家（或自动化）计量，熔炉不替你配。
 * <p>每种「炉料」是一组成分（万分之一）：纯金属锭/粉是 {材料: 10000}，不合格合金锭带自己的成分。
 */
public final class AlloyCharge {
    /** 一件炉料（锭、粉）的金属量 mB。 */
    public static final long ITEM_MB = 144;
    /** 成分的单位：万分之一。 */
    public static final int WHOLE = 10_000;

    private AlloyCharge() {}

    /**
     * @param takes       每种炉料取几件（与 sources 同序）
     * @param composition 炉料总成分 mB
     * @param result      判定结果
     */
    public record Plan(int[] takes, Map<ResourceLocation, Long> composition, AlloyResolver.Result result) {
        /** 炉料成分（万分之一），用于不合格合金锭。 */
        public Map<ResourceLocation, Integer> fractions() {
            return fractions(composition);
        }

        static Map<ResourceLocation, Integer> fractions(Map<ResourceLocation, Long> mb) {
            long total = 0;
            for (long v : mb.values()) total += v;
            Map<ResourceLocation, Integer> out = new LinkedHashMap<>();
            if (total <= 0) return out;
            List<ResourceLocation> keys = new ArrayList<>(mb.keySet());
            long[] amounts = new long[keys.size()];
            for (int i = 0; i < keys.size(); i++) amounts[i] = mb.get(keys.get(i));
            int[] parts = largestRemainder(amounts, WHOLE);
            for (int i = 0; i < keys.size(); i++) if (parts[i] > 0) out.put(keys.get(i), parts[i]);
            return out;
        }
    }

    /**
     * 按存量比例把 n 件分给各种炉料（最大余数法，余数相同时靠前的优先），每种不超过存量。
     * 存量合计不足 n 件时返回 null。
     */
    public static int[] allocate(int[] available, int n) {
        long total = 0;
        for (int a : available) total += Math.max(0, a);
        if (n <= 0 || total < n) return null;
        long[] av = new long[available.length];
        for (int i = 0; i < av.length; i++) av[i] = Math.max(0, available[i]);
        return largestRemainder(av, n);
    }

    static int[] largestRemainder(long[] weights, int n) {
        long total = 0;
        for (long w : weights) total += w;
        int[] out = new int[weights.length];
        if (total <= 0) return out;
        long[] rem = new long[weights.length];
        int given = 0;
        for (int i = 0; i < weights.length; i++) {
            long scaled = weights[i] * n;
            out[i] = (int) (scaled / total);
            rem[i] = scaled % total;
            given += out[i];
        }
        while (given < n) {
            int best = -1;
            for (int i = 0; i < weights.length; i++) {
                // 只有带余数的才补一件：向上取整不会超过存量（n 不大于存量合计时）
                if (rem[i] > 0 && (best < 0 || rem[i] > rem[best])) best = i;
            }
            if (best < 0) break;
            out[best]++;
            rem[best] = -1;
            given++;
        }
        return out;
    }

    /**
     * 规划一炉。
     *
     * @param sources   各种炉料的成分（万分之一）
     * @param available 各种炉料的存量（件）
     * @param n         一炉几件
     * @return 存量不够一炉时为 null
     */
    public static Plan plan(List<Map<ResourceLocation, Integer>> sources, int[] available, int n, Collection<AlloyDefinition> alloys) {
        int[] takes = allocate(available, n);
        if (takes == null) return null;
        Map<ResourceLocation, Long> comp = new LinkedHashMap<>();
        for (int i = 0; i < takes.length; i++) {
            if (takes[i] == 0) continue;
            for (var e : sources.get(i).entrySet()) {
                comp.merge(e.getKey(), Math.round(takes[i] * ITEM_MB * (double) e.getValue() / WHOLE), Long::sum);
            }
        }
        comp.values().removeIf(v -> v <= 0);
        return new Plan(takes, comp, AlloyResolver.resolve(comp, alloys));
    }
}
