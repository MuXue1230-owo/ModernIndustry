package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/**
 * 性能基准（主规格 M7：1000 座结构下 MSPT 增量 ≤ 5 ms）。仅在 -Pmi_bench=N 时注册。
 * 在测试区域外搭 N 座两槽电解车间，每座自带创造模式发电机、阳极板和硫酸，全部开工；
 * 先量空载的每 tick 耗时，再量开工后的，打印增量。
 */
@GameTestHolder(MiConstants.MOD_ID)
public final class BenchGameTests {
    private static final Direction F = Direction.NORTH;
    private static final int SPACING = 10;

    private BenchGameTests() {}

    private static double mspt(ServerLevel level) {
        return level.getServer().getAverageTickTimeNanos() / 1e6;
    }

    @GameTestGenerator
    public static List<TestFunction> benchmarks() {
        int n = Integer.getInteger("mi.bench", 0);
        if (n <= 0) return List.of();
        return List.of(new TestFunction("mi_bench", "benchgametests.benchmarkstructures",
                MiConstants.MOD_ID + ":" + MvpGameTests.TEMPLATE, 4000, 0, true, h -> benchmarkStructures(h, n)));
    }

    private static void benchmarkStructures(GameTestHelper h, int n) {
        // -Pmi_bench_grid=true 将发电机接到同一张低压电网。
        boolean grid = Boolean.getBoolean("mi.bench.grid");
        ServerLevel level = h.getLevel();
        int side = (int) Math.ceil(Math.sqrt(n));
        BlockPos origin = new BlockPos(64, 60, 64);
        List<ControllerBlockEntity> plants = new ArrayList<>();
        List<ItemPortBlockEntity> outs = new ArrayList<>();
        double[] base = new double[1];
        h.runAfterDelay(100, () -> {
            base[0] = mspt(level);
            // 强制加载整块区域
            BlockPos a = h.absolutePos(origin.offset(-8, 0, -8));
            BlockPos b = h.absolutePos(origin.offset(side * SPACING + 8, 0, side * SPACING + 8));
            for (int cx = a.getX() >> 4; cx <= b.getX() >> 4; cx++)
                for (int cz = a.getZ() >> 4; cz <= b.getZ() >> 4; cz++) level.setChunkForced(cx, cz, true);
            long t0 = System.nanoTime();
            for (int i = 0; i < n; i++) {
                BlockPos ctrl = origin.offset((i % side) * SPACING, 0, (i / side) * SPACING);
                ControllerBlockEntity be = build(h, "electrolysis_plant", ctrl, F, new int[]{2});
                ItemPortBlockEntity in = place(h, at(h, ctrl, F, -2, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
                outs.add(place(h, at(h, ctrl, F, -1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class));
                FluidPortBlockEntity acid = place(h, at(h, ctrl, F, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
                put(h, at(h, ctrl, F, -1, 1, 0), MiPower.LV_ENERGY_PORT.get().defaultBlockState());
                BlockPos gen = at(h, ctrl, F, -1, 1, -1);
                put(h, gen, MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
                if (grid) {
                    // 发电机上方一格起，沿 x 连到下一座；每行第一座再沿 z 连到下一行
                    BlockPos c = gen.above();
                    for (int k = 0; k < SPACING; k++) put(h, c.east(k), MiPower.LV_CABLE.get().defaultBlockState());
                    if (i % side == 0) for (int k = 1; k < SPACING; k++) put(h, c.south(k), MiPower.LV_CABLE.get().defaultBlockState());
                }
                if (!be.tryForm(null, true)) {
                    h.fail("第 " + i + " 座没有成型：" + be.lastErrors());
                    return;
                }
                in.setItem(0, new ItemStack(MiItems.COPPER_ANODE.get(), 64));
                acid.tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 4000, Temperature.ofCelsius(25)), false);
                plants.add(be);
            }
            System.out.printf(Locale.ROOT, "[mi-bench] built %d structures in %.0f ms%n", n, (System.nanoTime() - t0) / 1e6);
        });
        // 预热 200 tick 后，每 100 tick 取一次平均，共 5 次
        double[] sum = new double[1];
        for (int k = 1; k <= 5; k++) {
            int kk = k;
            h.runAfterDelay(100 + 200 + 100L * k, () -> {
                double m = mspt(level);
                sum[0] += m;
                long running = plants.stream().filter(p -> p.state() == StructureState.FORMED
                        && p.machine().status().name().equals("RUNNING")).count();
                System.out.printf(Locale.ROOT, "[mi-bench] window %d: MSPT %.2f ms, running %d / %d%n", kk, m, running, plants.size());
            });
        }
        h.runAfterDelay(100 + 200 + 500 + 1, () -> {
            double avg = sum[0] / 5;
            long made = outs.stream().mapToLong(o -> o.count(s -> true)).sum();
            System.out.printf(Locale.ROOT, "[mi-bench] %d structures" + (grid ? " on one grid" : "") + ": idle %.2f ms, running %.2f ms, delta %.2f ms (%d ingots made)%n",
                    n, base[0], avg, avg - base[0], made);
            h.succeed();
        });
    }
}
