package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.machines.power.WaterWheelBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.itemIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.itemOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.reason;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** 蒸汽时代的机械能来源与蒸汽消费者：小型蒸汽机、水车、蒸汽锤（主规格 4.1，MVP 规格附属结构）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SteamAgeGameTests {
    static final String TEMPLATE = "empty_9x9";
    static final Direction F = Direction.NORTH;

    private SteamAgeGameTests() {}

    private static TemperedFluid lowPressureSteam(long mb) {
        return new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), mb, Temperature.ofCelsius(180));
    }

    /** 小型蒸汽机：低压蒸汽 → 120 rpm 轴功，满负荷约 20 kW（67 mB/s 低压蒸汽），乏汽 80% 冷凝成水。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void steamEngineTurnsSteamIntoShaftPower(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "steam_engine", ctrl, F, new int[0]);
        FluidPortBlockEntity steam = fluidIn(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity water = fluidOut(h, ctrl, 1, 0, 0);
        EnergyPortBlockEntity shaft = place(h, at(h, ctrl, F, 0, 1, 0), MiPower.SHAFT_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        form(h, be, "小型蒸汽机");
        steam.tank().fill(lowPressureSteam(8000), false);
        h.runAfterDelay(100, () -> {
            double power = PlcBlock.PlcBlockEntity.dataPoint(be, "power");
            double rpm = PlcBlock.PlcBlockEntity.dataPoint(be, "rpm");
            check(h, power >= 15_000 && power <= 21_000, "满负荷应约 20 kW，实际 " + power + " W，" + reason(be));
            check(h, rpm == 120, "轴转速应为 120 rpm，实际 " + rpm);
            check(h, shaft.buffer().stored() > 0, "轴口应收到轴功");
            long used = 8000 - steam.tank().amount();
            check(h, used > 200 && used < 600, "5 秒应吃掉约 333 mB 低压蒸汽，实际 " + used);
            check(h, water.tank().fluid() == Fluids.WATER && water.tank().amount() > used / 2,
                    "乏汽应冷凝成水，实际 " + water.tank().amount() + " mB");
            h.succeed();
        });
    }

    /** 小型蒸汽机没有蒸汽时报缺料、轴不转。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void steamEngineIdlesWithoutSteam(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        ControllerBlockEntity be = build(h, "steam_engine", ctrl, F, new int[0]);
        fluidIn(h, ctrl, -1, 0, 0);
        place(h, at(h, ctrl, F, 0, 1, 0), MiPower.SHAFT_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        form(h, be, "小型蒸汽机");
        h.runAfterDelay(40, () -> {
            check(h, PlcBlock.PlcBlockEntity.dataPoint(be, "rpm") == 0, "没有蒸汽轴不应转");
            check(h, be.machine().reason().equals(io.github.muxue1230.mi.api.machine.ReasonCode.MISSING_INPUT),
                    "应报缺料，实际 " + reason(be));
            h.succeed();
        });
    }

    /** 水车：一面贴着流动的水出 500 W、60 rpm；只贴着静止的水源不转。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void waterWheelRunsOnFlowingWater(GameTestHelper h) {
        BlockPos wheel = new BlockPos(3, 2, 4);
        put(h, h.absolutePos(wheel), MiPower.WATER_WHEEL.get().defaultBlockState());
        // 一条一格宽的水槽：水源在东边两格，流到水车东侧
        for (int x = 4; x <= 6; x++) {
            put(h, h.absolutePos(new BlockPos(x, 1, 4)), Blocks.STONE.defaultBlockState());
            put(h, h.absolutePos(new BlockPos(x, 2, 3)), Blocks.STONE.defaultBlockState());
            put(h, h.absolutePos(new BlockPos(x, 2, 5)), Blocks.STONE.defaultBlockState());
        }
        put(h, h.absolutePos(new BlockPos(7, 2, 4)), Blocks.STONE.defaultBlockState());
        put(h, h.absolutePos(new BlockPos(6, 2, 4)), Blocks.WATER.defaultBlockState());
        var w = (WaterWheelBlock.WheelBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(wheel));
        h.succeedWhen(() -> {
            check(h, w.faces() == 1, "水车应有 1 面贴着流水，实际 " + w.faces());
            check(h, w.power() == 500 && w.rpm() == 60, "1 面流水应出 500 W、60 rpm，实际 " + w.power() + " W");
            check(h, w.available() > 0, "轴功缓冲应有存量");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void waterWheelIgnoresStillWater(GameTestHelper h) {
        BlockPos wheel = new BlockPos(3, 2, 4);
        put(h, h.absolutePos(wheel), MiPower.WATER_WHEEL.get().defaultBlockState());
        // 水源四面围死，不会流
        put(h, h.absolutePos(new BlockPos(4, 1, 4)), Blocks.STONE.defaultBlockState());
        put(h, h.absolutePos(new BlockPos(4, 2, 3)), Blocks.STONE.defaultBlockState());
        put(h, h.absolutePos(new BlockPos(4, 2, 5)), Blocks.STONE.defaultBlockState());
        put(h, h.absolutePos(new BlockPos(5, 2, 4)), Blocks.STONE.defaultBlockState());
        put(h, h.absolutePos(new BlockPos(4, 3, 4)), Blocks.STONE.defaultBlockState());
        put(h, h.absolutePos(new BlockPos(4, 2, 4)), Blocks.WATER.defaultBlockState());
        var w = (WaterWheelBlock.WheelBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(wheel));
        h.runAfterDelay(50, () -> {
            check(h, w.faces() == 0 && w.power() == 0, "只贴着水源不应转，实际 " + w.faces() + " 面");
            h.succeed();
        });
    }

    /** 蒸汽锤：1 锭 + 100 mB 低压蒸汽 → 1 板，不用轴功。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void steamHammerForgesPlatesWithSteam(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        // 测试模板是悬空的：砧座是会掉落的方块，先在结构下面铺一层地面
        for (int x = 2; x <= 6; x++) for (int z = 0; z <= 6; z++) h.setBlock(new BlockPos(x, 0, z), net.minecraft.world.level.block.Blocks.STONE);
        ControllerBlockEntity be = build(h, "steam_hammer", ctrl, F, new int[0]);
        ItemPortBlockEntity in = itemIn(h, ctrl, -1, 0, 0);
        FluidPortBlockEntity steam = fluidIn(h, ctrl, 1, 0, 0);
        ItemPortBlockEntity out = itemOut(h, ctrl, 0, 0, 2);
        form(h, be, "蒸汽锤");
        in.setItem(0, new ItemStack(Items.IRON_INGOT, 2));
        steam.tank().fill(lowPressureSteam(1000), false);
        var plate = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("mi", "iron_plate"));
        h.succeedWhen(() -> {
            int n = 0;
            for (int i = 0; i < out.getContainerSize(); i++) if (out.getItem(i).is(plate)) n += out.getItem(i).getCount();
            check(h, n == 2, "应锻出 2 块铁板，实际 " + n + "，" + reason(be) + "，进料口剩 " + in.count(st -> !st.isEmpty())
                    + " 件，蒸汽剩 " + steam.tank().amount() + " mB，" + (be.context().ports().isEmpty() ? "结构已失效：" + be.lastErrors() : "已成型"));
            check(h, steam.tank().amount() == 800, "两块板应用掉 200 mB 蒸汽，剩 " + steam.tank().amount());
        });
    }
}
