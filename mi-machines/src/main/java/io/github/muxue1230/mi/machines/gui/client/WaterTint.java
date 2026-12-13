package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.env.WaterTintPayload;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2ByteMaps;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;

/**
 * 客户端的水体变色（主规格 8.9）：水体污染轻度 / 中度 / 重度的区块，水色依次向浑浊的黄褐色偏 30% / 55% / 80%。
 * 只改颜色，不动方块。区块网格在渲染线程上编译时读这里，所以用整张替换的只读快照。
 */
public final class WaterTint {
    /** 浑浊的黄褐色。 */
    public static final int MURKY = 0x6B6232;
    static final int[] BLEND_PERCENT = {0, 30, 55, 80};

    private static volatile ResourceLocation dimension;
    private static volatile Long2ByteMap levels = Long2ByteMaps.EMPTY_MAP;

    private WaterTint() {}

    /** 原水色 → 按所在区块的水体污染等级混色后的颜色。 */
    public static int apply(int original, BlockPos pos) {
        Long2ByteMap map = levels;
        if (map.isEmpty() || !io.github.muxue1230.mi.core.config.MiClientConfig.waterTint) return original;
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(dimension)) return original;
        int lv = map.get(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        return lv <= 0 ? original : blend(original, MURKY, BLEND_PERCENT[Math.min(3, lv)]);
    }

    /** 两色按百分比线性混合，保留原色的 alpha。 */
    public static int blend(int from, int to, int percent) {
        int r = mix(from >> 16 & 0xFF, to >> 16 & 0xFF, percent);
        int g = mix(from >> 8 & 0xFF, to >> 8 & 0xFF, percent);
        int b = mix(from & 0xFF, to & 0xFF, percent);
        return from & 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static int mix(int a, int b, int percent) {
        return a + (b - a) * percent / 100;
    }

    static void receive(WaterTintPayload p) {
        Long2ByteOpenHashMap next = new Long2ByteOpenHashMap();
        for (int i = 0; i < p.chunks().size() && i < p.levels().length; i++) next.put((long) p.chunks().get(i), p.levels()[i]);
        Long2ByteMap old = p.dimension().equals(dimension) ? levels : Long2ByteMaps.EMPTY_MAP;
        LongSet changed = new LongOpenHashSet();
        for (var e : next.long2ByteEntrySet()) if (old.get(e.getLongKey()) != e.getByteValue()) changed.add(e.getLongKey());
        for (long k : old.keySet()) if (!next.containsKey(k)) changed.add(k);
        dimension = p.dimension();
        levels = next;
        var mc = Minecraft.getInstance();
        if (mc.level == null || changed.isEmpty()) return;
        int min = mc.level.getMinSection(), max = mc.level.getMaxSection();
        for (long k : changed) {
            int cx = ChunkPos.getX(k), cz = ChunkPos.getZ(k);
            for (int sy = min; sy < max; sy++) mc.levelRenderer.setSectionDirty(cx, sy, cz);
        }
    }
}
