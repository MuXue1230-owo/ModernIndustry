package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.multiblock.StructureState;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import net.minecraft.world.level.material.Fluids;
import io.github.muxue1230.mi.machines.logic.ProcessMachineLogic;
import io.github.muxue1230.mi.process.MiProcess;
import io.github.muxue1230.mi.material.MiMaterials;
import io.github.muxue1230.mi.multiblock.Transform;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;

/**
 * 通用加工逻辑 mi:process_machine 与钢铁线前段设施的游戏内测试：端口收发、配方加工、热模型预热、
 * 模块化并行、出料自动推送。
 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ProcessGameTests {
    private static final String TEMPLATE = "empty_9x9";

    private ProcessGameTests() {}

    /** 结构坐标（相对控制器，作者朝北）→ 世界坐标。 */
    static BlockPos at(GameTestHelper helper, BlockPos ctrlRel, Direction facing, int x, int y, int z) {
        return new Transform(facing, false).apply(helper.absolutePos(ctrlRel), x, y, z);
    }

    static <T> T place(GameTestHelper helper, BlockPos abs, Block block, Class<T> type) {
        MultiblockGameTests.keepTicking(helper);
        helper.getLevel().setBlock(abs, block.defaultBlockState(), 3);
        return type.cast(helper.getLevel().getBlockEntity(abs));
    }

    private static Fluid moltenPigIron() {
        return MiMaterials.fluid(MiConstants.id("pig_iron"), MiConstants.id("molten")).orElseThrow().get();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void hotStoveTurnsGasIntoHotBlast(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        ControllerBlockEntity be = build(helper, "hot_stove", ctrl, Direction.NORTH, new int[0]);
        FluidPortBlockEntity in = place(helper, at(helper, ctrl, Direction.NORTH, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity out = place(helper, at(helper, ctrl, Direction.NORTH, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "热风炉应当成型：" + be.lastErrors());
        check(helper, in.isFormed() && out.isFormed(), "端口应随结构成型");
        check(helper, in.fillExternal(new io.github.muxue1230.mi.api.fluid.TemperedFluid(MiFluids.BLAST_FURNACE_GAS.get(), 3000,
                Temperature.ofCelsius(200)), false) == 3000, "进料口应接收 3000 mB 高炉煤气");
        helper.succeedWhen(() -> {
            check(helper, out.tank().fluid() == MiFluids.HOT_AIR.get() && out.tank().amount() == 3000,
                    "出料口应有 3000 mB 热风，实际 " + out.tank().amount());
            check(helper, Temperature.toCelsius(out.tank().temperature()) > 900, "热风温度应约 1000 °C");
            check(helper, in.tank().isEmpty(), "煤气应用完");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 2000)
    public static void blastFurnacePreheatsAndTapsPigIron(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "blast_furnace", ctrl, f, new int[0]);
        ItemPortBlockEntity in = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        BlockPos outPos = at(helper, ctrl, f, 1, 0, 0);
        place(helper, outPos, MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        FluidPortBlockEntity iron = place(helper, at(helper, ctrl, f, -2, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity gas = place(helper, at(helper, ctrl, f, 2, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        // 出料口正前方放一个箱子：炉渣应被自动推进去
        BlockPos chestPos = outPos.relative(f);
        helper.getLevel().setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);

        check(helper, !in.canPlaceItem(0, new ItemStack(MiItems.COKE.get())), "未成型时进料口应关闭");
        check(helper, be.tryForm(null, true), "高炉应当成型：" + be.lastErrors());
        check(helper, be.state() == StructureState.FORMED, "状态应为 FORMED");
        check(helper, in.canPlaceItem(0, new ItemStack(MiItems.COKE.get())), "成型后进料口应开放");

        in.setItem(0, new ItemStack(MiItems.IRON_CONCENTRATE.get(), 16));
        in.setItem(1, new ItemStack(MiItems.COKE.get(), 64));
        in.setItem(2, new ItemStack(MiBlocks.LIMESTONE.get(), 4));

        helper.succeedWhen(() -> {
            ProcessMachineLogic logic = (ProcessMachineLogic) be.logic();
            check(helper, logic != null, "应有加工逻辑");
            // 铁水和煤气都是出料口产物，进哪个出料口取决于端口顺序：两个口合起来看
            long ironMb = 0, gasMb = 0;
            for (FluidPortBlockEntity port : new FluidPortBlockEntity[]{iron, gas}) {
                if (port.tank().fluid() == moltenPigIron()) ironMb += port.tank().amount();
                if (port.tank().fluid() == MiFluids.BLAST_FURNACE_GAS.get()) gasMb += port.tank().amount();
            }
            check(helper, ironMb >= 1152 * 2, "应出两炉铁水，实际 " + ironMb + " mB，炉温 " + Temperature.format(logic.temperature())
                    + "，状态 " + be.machine().status() + "/" + be.machine().reason().id());
            check(helper, gasMb >= 4000, "应有高炉煤气");
            Container chest = (Container) helper.getLevel().getBlockEntity(chestPos);
            int slag = 0;
            for (int i = 0; i < chest.getContainerSize(); i++) {
                if (chest.getItem(i).is(MiItems.SLAG.get())) slag += chest.getItem(i).getCount();
            }
            check(helper, slag == 4, "箱子里应有 4 个炉渣，实际 " + slag);
            check(helper, logic.temperature() >= Temperature.ofCelsius(1200), "炉温应保持在出铁温度以上");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1500)
    public static void cokeOvenRunsChambersInParallel(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "coke_oven", ctrl, f, new int[]{2});
        ItemPortBlockEntity in = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        ItemPortBlockEntity out = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        FluidPortBlockEntity tar = place(helper, at(helper, ctrl, f, 0, 1, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 0, 3, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "焦炉应当成型：" + be.lastErrors());
        check(helper, be.context().segmentCount() == 2, "应有 2 个炉室");
        // 跳过点炉：直接设到炼焦温度
        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(1100));
        in.setItem(0, new ItemStack(Items.COAL, 16));

        helper.succeedWhen(() -> {
            int coke = out.count(s -> s.is(MiItems.COKE.get()));
            check(helper, coke == 12, "两个炉室一批应出 12 焦炭，实际 " + coke);
            check(helper, in.count(s -> true) == 0, "16 煤应全部投入");
            check(helper, tar.tank().amount() > 0, "应有煤焦油或焦炉煤气");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void jawCrusherNeedsShaftPowerAndDoublesOre(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "jaw_crusher", ctrl, f, new int[0]);
        ItemPortBlockEntity in = place(helper, at(helper, ctrl, f, 0, 2, 1), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        ItemPortBlockEntity out = place(helper, at(helper, ctrl, f, 0, -1, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        EnergyPortBlockEntity shaft = place(helper, at(helper, ctrl, f, -1, -1, 1), MiPower.SHAFT_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "颚式破碎机应当成型：" + be.lastErrors());
        check(helper, shaft.isFormed(), "机械轴口应随结构成型");
        in.setItem(0, new ItemStack(Items.RAW_IRON, 8));

        // 先不接动力：应停在缺能
        helper.runAfterDelay(40, () -> {
            check(helper, out.count(s -> true) == 0, "没有动力时不应出料");
            check(helper, be.machine().reason().id().getPath().equals("no_energy"), "应提示缺能，实际 " + be.machine().reason().id());
            // 机械轴口外侧（结构外）放创造模式电动机，120 rpm = 额定 2 倍速
            helper.getLevel().setBlock(at(helper, ctrl, f, -2, -1, 1), MiPower.CREATIVE_MOTOR.get().defaultBlockState(), 3);
            helper.succeedWhen(() -> {
                int crushed = out.count(s -> s.is(MiItems.CRUSHED_IRON_ORE.get()));
                check(helper, crushed == 16, "8 粗铁应破碎成 16 碎铁矿，实际 " + crushed + "，转速 " + shaft.rpm());
                check(helper, in.count(s -> true) == 0, "原矿应全部投入");
                var plate = ((ProcessMachineLogic) be.logic()).wear("jaw_plate");
                check(helper, plate != null && plate.damage() == 8, "破碎 8 次颚板应磨损 8，实际 " + (plate == null ? "无" : plate.damage()));
            });
        });
    }

    /** 1 段浮选槽的磨矿浮选机组，返回 [控制器, 物品入, 物品出, 水入, 药剂入, 回收水出]。 */
    private static Object[] flotationPlant(GameTestHelper helper) {
        return flotationPlant(helper, MiBlocks.FLOTATION_CELL.get());
    }

    /** @param separator 浮选槽段底部分选模块槽里装的模块（null 为不装） */
    private static Object[] flotationPlant(GameTestHelper helper, net.minecraft.world.level.block.Block separator) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "flotation_plant", ctrl, f, new int[]{1});
        if (separator != null) helper.getLevel().setBlock(at(helper, ctrl, f, 0, -1, 3), separator.defaultBlockState(), 3);
        ItemPortBlockEntity in = place(helper, at(helper, ctrl, f, -2, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        ItemPortBlockEntity out = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        FluidPortBlockEntity water = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity reagent = place(helper, at(helper, ctrl, f, 2, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity back = place(helper, at(helper, ctrl, f, 0, 0, 6), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, -1, 1, 0), MiPower.SHAFT_PORT.get(), EnergyPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 1, 0), MiPower.LV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "磨矿浮选机组应当成型：" + be.lastErrors());
        // 动力从正面（结构外）接入
        helper.getLevel().setBlock(at(helper, ctrl, f, -1, 1, -1), MiPower.CREATIVE_MOTOR.get().defaultBlockState(), 3);
        helper.getLevel().setBlock(at(helper, ctrl, f, 1, 1, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState(), 3);
        return new Object[]{be, in, out, water, reagent, back};
    }

    /** 难度曲线阶段 1：磨矿浮选机组的框架用机器外壳也能成型（回到 T1），用钢框架照旧可以。 */
    @GameTest(template = TEMPLATE)
    public static void flotationPlantFormsWithCasingOrSteelFrame(GameTestHelper helper) {
        Object[] p = flotationPlant(helper); // 默认搭建取 any_of 的第一项：机器外壳
        ControllerBlockEntity be = (ControllerBlockEntity) p[0];
        var def = io.github.muxue1230.mi.multiblock.StructureRegistry.INSTANCE.get(MiConstants.id("flotation_plant")).orElseThrow();
        BlockPos ctrl = helper.absolutePos(new BlockPos(4, 1, 1));
        Transform t = new Transform(Direction.NORTH, false);
        int swapped = 0;
        for (var c : def.layout(new int[]{1})) {
            if (c.matcher() instanceof io.github.muxue1230.mi.multiblock.definition.BlockMatcher.AnyOf) {
                helper.getLevel().setBlock(t.apply(ctrl, c.x(), c.y(), c.z()), MiBlocks.STEEL_FRAME.get().defaultBlockState(), 3);
                swapped++;
            }
        }
        check(helper, swapped > 0, "结构里应有可选外壳或钢框架的格子");
        int n = swapped;
        helper.runAfterDelay(2, () -> {
            check(helper, be.tryForm(null, true), "换成钢框架（" + n + " 格）后也应成型：" + be.lastErrors());
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void flotationTurnsCrushedOreIntoConcentrate(GameTestHelper helper) {
        Object[] p = flotationPlant(helper);
        ItemPortBlockEntity in = (ItemPortBlockEntity) p[1];
        ItemPortBlockEntity out = (ItemPortBlockEntity) p[2];
        FluidPortBlockEntity water = (FluidPortBlockEntity) p[3];
        FluidPortBlockEntity reagent = (FluidPortBlockEntity) p[4];
        FluidPortBlockEntity back = (FluidPortBlockEntity) p[5];
        water.fillExternal(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(25)), false);
        reagent.fillExternal(new TemperedFluid(MiFluids.FLOTATION_REAGENT.get(), 40, Temperature.ofCelsius(25)), false);
        in.setItem(0, new ItemStack(MiItems.CRUSHED_IRON_ORE.get(), 4));
        helper.succeedWhen(() -> {
            int conc = out.count(s -> s.is(MiItems.IRON_CONCENTRATE.get()));
            int tail = out.count(s -> s.is(MiItems.TAILINGS.get()));
            check(helper, tail == 4, "应出 4 尾矿，实际 " + tail + "，状态 " + ((ControllerBlockEntity) p[0]).machine().reason().id());
            check(helper, conc >= 4 && conc <= 8, "4 碎矿应出 4–8 精矿，实际 " + conc);
            check(helper, back.tank().fluid() == Fluids.WATER && back.tank().amount() == 800, "应回收 800 mB 水，实际 " + back.tank().amount());
            check(helper, water.tank().isEmpty() && reagent.tank().isEmpty(), "水和药剂应用完");
        });
    }

    /** 磁选模块：铁矿不耗药剂也能选出精矿；没有分选模块时只磨不选。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void magneticSeparatorNeedsNoReagent(GameTestHelper helper) {
        Object[] p = flotationPlant(helper, MiBlocks.MAGNETIC_SEPARATOR.get());
        ItemPortBlockEntity in = (ItemPortBlockEntity) p[1];
        ItemPortBlockEntity out = (ItemPortBlockEntity) p[2];
        ((FluidPortBlockEntity) p[3]).fillExternal(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(25)), false);
        in.setItem(0, new ItemStack(MiItems.CRUSHED_IRON_ORE.get(), 3));
        helper.succeedWhen(() -> {
            int conc = out.count(s -> s.is(MiItems.IRON_CONCENTRATE.get()));
            check(helper, conc >= 3, "磁选 3 碎铁矿应出至少 3 精矿，实际 " + conc + "，状态 " + ((ControllerBlockEntity) p[0]).machine().reason().id());
            check(helper, out.count(s -> s.is(MiItems.IRON_ORE_SLURRY.get())) == 0, "磁选不应出矿浆");
        });
    }

    /** 主世界石英第一步：沙子擦洗磁选成石英砂（4 沙 → 2 石英砂 + 尾矿），只要磁选模块，不耗药剂。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void magneticSeparatorScrubsSandIntoQuartzSand(GameTestHelper helper) {
        Object[] p = flotationPlant(helper, MiBlocks.MAGNETIC_SEPARATOR.get());
        ItemPortBlockEntity in = (ItemPortBlockEntity) p[1];
        ItemPortBlockEntity out = (ItemPortBlockEntity) p[2];
        ((FluidPortBlockEntity) p[3]).fillExternal(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(25)), false);
        in.setItem(0, new ItemStack(Items.SAND, 4));
        helper.succeedWhen(() -> {
            int q = out.count(s -> s.is(MiItems.QUARTZ_SAND.get()));
            check(helper, q == 2, "4 沙应出 2 石英砂，实际 " + q + "，状态 " + ((ControllerBlockEntity) p[0]).machine().reason().id());
            check(helper, out.count(s -> s.is(MiItems.TAILINGS.get())) == 1, "应出 1 尾矿");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void flotationWithoutModuleOnlyGrinds(GameTestHelper helper) {
        Object[] p = flotationPlant(helper, null);
        ItemPortBlockEntity in = (ItemPortBlockEntity) p[1];
        ItemPortBlockEntity out = (ItemPortBlockEntity) p[2];
        ((FluidPortBlockEntity) p[3]).fillExternal(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(25)), false);
        ((FluidPortBlockEntity) p[4]).fillExternal(new TemperedFluid(MiFluids.FLOTATION_REAGENT.get(), 40, Temperature.ofCelsius(25)), false);
        in.setItem(0, new ItemStack(MiItems.CRUSHED_IRON_ORE.get(), 2));
        helper.succeedWhen(() -> {
            check(helper, out.count(s -> s.is(MiItems.IRON_ORE_SLURRY.get())) == 2, "没有分选模块应只磨出矿浆");
            check(helper, out.count(s -> s.is(MiItems.IRON_CONCENTRATE.get())) == 0, "没有分选模块不应出精矿");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void flotationWithoutReagentOnlyGrinds(GameTestHelper helper) {
        Object[] p = flotationPlant(helper);
        ItemPortBlockEntity in = (ItemPortBlockEntity) p[1];
        ItemPortBlockEntity out = (ItemPortBlockEntity) p[2];
        ((FluidPortBlockEntity) p[3]).fillExternal(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(25)), false);
        in.setItem(0, new ItemStack(MiItems.CRUSHED_IRON_ORE.get(), 2));
        helper.succeedWhen(() -> {
            int slurry = out.count(s -> s.is(MiItems.IRON_ORE_SLURRY.get()));
            check(helper, slurry == 2, "缺药剂时应只磨出 2 未分选矿浆，实际 " + slurry);
            check(helper, out.count(s -> s.is(MiItems.IRON_CONCENTRATE.get())) == 0, "缺药剂时不应出精矿");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 2000)
    public static void wornJawPlatesStopCrusherUntilReplaced(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "jaw_crusher", ctrl, f, new int[0]);
        ItemPortBlockEntity in = place(helper, at(helper, ctrl, f, 0, 2, 1), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        ItemPortBlockEntity out = place(helper, at(helper, ctrl, f, 0, -1, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, -1, -1, 1), MiPower.SHAFT_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "颚式破碎机应当成型：" + be.lastErrors());
        var plate = ((ProcessMachineLogic) be.logic()).wear("jaw_plate");
        check(helper, plate != null, "应有颚板耗损部件");
        plate.applyNormal(plate.capacity() - 1); // 只剩最后一次
        helper.getLevel().setBlock(at(helper, ctrl, f, -2, -1, 1), MiPower.CREATIVE_MOTOR.get().defaultBlockState(), 3);
        in.setItem(0, new ItemStack(Items.RAW_IRON, 3));

        helper.runAfterDelay(120, () -> {
            check(helper, out.count(s -> s.is(MiItems.CRUSHED_IRON_ORE.get())) == 2, "颚板磨尽前只应再破碎 1 次");
            check(helper, be.machine().status() == io.github.muxue1230.mi.api.machine.MachineStatus.FAULT
                    && be.machine().reason().id().getPath().equals("worn_out"), "颚板磨尽应停机，实际 " + be.machine().status());
            var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            ItemStack plates = new ItemStack(MiBlocks.JAW_PLATE.get(), 2);
            check(helper, be.useItem(player, plates), "手持颚板右键控制器应开始更换");
            check(helper, plates.isEmpty(), "更换应用掉 2 块颚板");
            check(helper, be.machine().reason().equals(io.github.muxue1230.mi.api.machine.ReasonCode.MAINTENANCE), "换件期间应进入检修停机");
            helper.succeedWhen(() -> {
                int crushed = out.count(s -> s.is(MiItems.CRUSHED_IRON_ORE.get()));
                check(helper, plate.damage() < 10 && crushed == 6,
                        "换上颚板后应继续破碎，实际 " + crushed + "，磨损 " + plate.damage() + "，状态 " + be.machine().status());
            });
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1600)
    public static void smallBoilerRaisesPressureThenMakesSteam(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "small_boiler", ctrl, f, new int[0]);
        ItemPortBlockEntity fuel = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        FluidPortBlockEntity water = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity steam = place(helper, at(helper, ctrl, f, 0, 3, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "小型锅炉应当成型：" + be.lastErrors());
        fuel.setItem(0, new ItemStack(Items.COAL, 16));
        water.fillExternal(new TemperedFluid(Fluids.WATER, 16000, Temperature.ofCelsius(25)), false);
        helper.succeedWhen(() -> {
            ProcessMachineLogic logic = (ProcessMachineLogic) be.logic();
            check(helper, steam.tank().fluid() == MiFluids.LOW_PRESSURE_STEAM.get() && steam.tank().amount() >= 1600 * 2,
                    "应出至少两份低压蒸汽，实际 " + steam.tank().amount() + " mB，炉温 " + Temperature.format(logic.temperature())
                            + "，状态 " + be.machine().status() + "/" + be.machine().reason().id());
            check(helper, logic.temperature() >= Temperature.ofCelsius(170), "炉温应维持在 170 °C 以上");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void steamTurbineGeneratesAndThrottlesWhenFull(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "steam_turbine", ctrl, f, new int[]{2});
        FluidPortBlockEntity in = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        EnergyPortBlockEntity mv = place(helper, at(helper, ctrl, f, -1, 0, 5), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        FluidPortBlockEntity water = place(helper, at(helper, ctrl, f, 1, 0, 5), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "汽轮发电机组应当成型：" + be.lastErrors());
        check(helper, be.context().segmentCount() == 2, "应有 2 个叶片级");
        in.fillExternal(new TemperedFluid(MiFluids.HIGH_PRESSURE_STEAM.get(), 4000, Temperature.ofCelsius(400)), false);
        // 2 级：效率 28%，发电机 95%；输出口 1 MJ 存满后调速阀关小，只用掉约 1253 mB 蒸汽
        // 2 级：效率 28%，发电机 95%；先把转子拖到 2700 rpm 以上才并网，输出口 1 MJ 存满后调速阀关小，
        // 转子短暂冲高后回到额定转速附近，只用风阻损耗那一点蒸汽维持
        var logic = (io.github.muxue1230.mi.machines.logic.SteamTurbineLogic) be.logic();
        double[] peak = new double[1];
        helper.onEachTick(() -> peak[0] = Math.max(peak[0], logic.rpm()));
        helper.succeedWhen(() -> {
            check(helper, mv.buffer().stored() >= mv.buffer().capacity() - 2_000, "MV 输出口应存满，实际 " + mv.buffer().stored()
                    + " J，转速 " + Math.round(logic.rpm()) + "，状态 " + be.machine().reason().id());
            long used = 4000 - in.tank().amount();
            check(helper, used >= 1700 && used <= 2300, "转子动能 + 1 MJ 输出约用 1850 mB 蒸汽，实际 " + used);
            check(helper, logic.rpm() > 2800 && logic.rpm() < 3200, "存满后转速应回到额定附近，实际 " + Math.round(logic.rpm()));
            check(helper, peak[0] < io.github.muxue1230.mi.machines.logic.SteamTurbineLogic.TRIP_RPM, "调速阀应防止超速，峰值 " + Math.round(peak[0]));
            check(helper, !logic.tripped(), "不应紧急停机");
            check(helper, water.tank().fluid() == Fluids.WATER && water.tank().amount() >= used * 85 / 100, "应回收约 90% 冷凝水");
            check(helper, be.machine().reason().id().getPath().equals("output_full"), "存满后应显示出料满，实际 " + be.machine().reason().id());
        });
    }

    static void put(GameTestHelper helper, BlockPos abs, net.minecraft.world.level.block.state.BlockState state) {
        MultiblockGameTests.keepTicking(helper);
        helper.getLevel().setBlock(abs, state, 3);
    }

    static net.minecraft.world.level.block.state.BlockState line(Block block, Direction.Axis axis) {
        return block.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS, axis);
    }

    /** 创造模式发电机 → LV 电缆 → 电动机 → 传动轴 → 颚式破碎机。 */
    /** 调速阀被控制器接管、开到 100% 而负载已满：转速冲过 3300 rpm，紧急停机并关闭进汽。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void steamTurbineTripsOnOverspeed(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "steam_turbine", ctrl, f, new int[]{2});
        FluidPortBlockEntity in = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, -1, 0, 5), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 5), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "汽轮发电机组应当成型：" + be.lastErrors());
        in.fillExternal(new TemperedFluid(MiFluids.HIGH_PRESSURE_STEAM.get(), 8000, Temperature.ofCelsius(400)), false);
        var logic = (io.github.muxue1230.mi.machines.logic.SteamTurbineLogic) be.logic();
        logic.setValveOpening(100);
        long[] atTrip = new long[]{-1};
        double[] rpmAtTrip = new double[]{0};
        helper.onEachTick(() -> {
            if (logic.tripped() && atTrip[0] < 0) {
                atTrip[0] = in.tank().amount();
                rpmAtTrip[0] = logic.rpm();
            }
        });
        helper.succeedWhen(() -> {
            check(helper, atTrip[0] >= 0, "调速阀全开、负载满时应超速紧急停机，转速 " + Math.round(logic.rpm()));
            check(helper, be.machine().reason().id().getPath().equals("overspeed"), "应显示超速，实际 " + be.machine().reason().id());
            check(helper, logic.valveOpening() == 0, "停机后应关闭进汽");
            check(helper, in.tank().amount() == atTrip[0], "停机后不应再进汽");
            // 跳闸是阻塞不是故障：逻辑照常走、机组惰转减速，降到 300 rpm 以下自动复位
            check(helper, be.machine().status() != io.github.muxue1230.mi.api.machine.MachineStatus.FAULT, "超速跳闸不应锁成故障");
            check(helper, logic.rpm() < rpmAtTrip[0] - 30, "跳闸后应惰转减速，跳闸时 " + Math.round(rpmAtTrip[0]) + "，现在 " + Math.round(logic.rpm()));
        });
    }

    /**
     * 工作台做的铁转子：装满铁转子的汽轮机通流量减半；振动传感器按叶片磨损读振动（磨损一半 → 0.5 + 10 × 0.25 = 3 mm/s）。
     */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void ironRotorsHalveTurbineFlowAndVibrationTracksWear(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "steam_turbine", ctrl, f, new int[]{1});
        FluidPortBlockEntity in = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, -1, 0, 4), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 4), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        var level = helper.getLevel();
        BlockPos c = helper.absolutePos(ctrl);
        int swapped = 0;
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-3, -3, -8), c.offset(3, 3, 8))) {
            if (level.getBlockState(p).is(MiBlocks.TURBINE_ROTOR.get())) {
                level.setBlockAndUpdate(p, MiBlocks.IRON_TURBINE_ROTOR.get().defaultBlockState());
                swapped++;
            }
        }
        check(helper, swapped >= 2, "应找到转子换成铁转子，实际 " + swapped);
        check(helper, be.tryForm(null, true), "铁转子的汽轮机应当成型：" + be.lastErrors());
        var logic = (io.github.muxue1230.mi.machines.logic.SteamTurbineLogic) be.logic();
        check(helper, logic.ironRotorShare() == 1 && logic.rotorFactor() == 0.5, "全铁转子通流量应减半，实际 " + logic.rotorFactor());
        in.fillExternal(new TemperedFluid(MiFluids.HIGH_PRESSURE_STEAM.get(), 4000, Temperature.ofCelsius(400)), false);
        logic.blades().applyNormal(logic.blades().capacity() / 2);
        BlockPos s = c.relative(f);
        level.setBlockAndUpdate(s, io.github.muxue1230.mi.machines.MiControl.VIBRATION_SENSOR.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, f.getOpposite()));
        var sensor = (io.github.muxue1230.mi.machines.control.SensorBlock.SensorBlockEntity) level.getBlockEntity(s);
        helper.succeedWhen(() -> {
            check(helper, be.machine().status() == io.github.muxue1230.mi.api.machine.MachineStatus.RUNNING, "等机组运行");
            double v = sensor.read();
            check(helper, v == 3, "磨损一半的叶片振动应读 3 mm/s，实际 " + v);
            double precise = io.github.muxue1230.mi.machines.control.SensorBlock.SensorBlockEntity.vibration(be, true);
            check(helper, Math.abs(precise - 3.0) < 0.05, "高灵敏版应读约 3.00，实际 " + precise);
        });
    }

    /**
     * 观察窗：汽轮机叶片级两侧和顶上换成工业玻璃照样成型；成型后转子的转轴对齐机组纵向
     * （朝东的机组是 x 轴，转子默认按 z 轴放）。
     */
    @GameTest(template = TEMPLATE)
    public static void turbineWindowsFormAndRotorsAlignWithTrain(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(5, 1, 4);
        Direction f = Direction.EAST;
        ControllerBlockEntity be = build(helper, "steam_turbine", ctrl, f, new int[]{1});
        place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, -1, 0, 4), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 4), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        var level = helper.getLevel();
        for (int[] w : new int[][]{{-1, 0, 1}, {1, 0, 1}, {0, 1, 1}}) {
            level.setBlockAndUpdate(at(helper, ctrl, f, w[0], w[1], w[2]), MiBlocks.INDUSTRIAL_GLASS.get().defaultBlockState());
        }
        BlockPos rotor = at(helper, ctrl, f, 0, 0, 1);
        level.setBlockAndUpdate(rotor, MiBlocks.TURBINE_ROTOR.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.Z));
        check(helper, be.tryForm(null, true), "开观察窗的汽轮机应当成型：" + be.lastErrors());
        helper.succeedWhen(() -> {
            var s = level.getBlockState(rotor);
            check(helper, s.getValue(io.github.muxue1230.mi.multiblock.block.MiBlockStateProperties.FORMED), "转子应标记已成型");
            var axis = s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS);
            check(helper, axis == Direction.Axis.X, "转子转轴应对齐机组纵向 x，实际 " + axis);
            check(helper, level.getBlockEntity(rotor) instanceof io.github.muxue1230.mi.machines.module.TurbineRotorBlock.RotorBlockEntity,
                    "转子应带方块实体（客户端画动叶）");
        });
    }

    /** 温度传感器量程：普通的 600 °C 封顶，高量程读到 900 °C；光学高温计不读流体口。 */
    @GameTest(template = TEMPLATE)
    public static void temperatureSensorsHaveRanges(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos portPos = helper.absolutePos(new BlockPos(5, 1, 1));
        FluidPortBlockEntity port = place(helper, portPos, MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        port.tank().fill(new TemperedFluid(MiFluids.HIGH_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(900)), false);
        BlockPos s = portPos.west();
        double[] got = new double[3];
        var kinds = java.util.List.of(io.github.muxue1230.mi.machines.MiControl.TEMPERATURE_SENSOR.get(),
                io.github.muxue1230.mi.machines.MiControl.HIGH_TEMPERATURE_SENSOR.get(), io.github.muxue1230.mi.machines.MiControl.PYROMETER_SENSOR.get());
        for (int i = 0; i < 3; i++) {
            level.setBlockAndUpdate(s, kinds.get(i).defaultBlockState()
                    .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.EAST));
            got[i] = ((io.github.muxue1230.mi.machines.control.SensorBlock.SensorBlockEntity) level.getBlockEntity(s)).read();
        }
        check(helper, got[0] == 600, "普通温度传感器应停在 600 °C，实际 " + got[0]);
        check(helper, Math.abs(got[1] - 900) < 1, "高量程应读到 900 °C，实际 " + got[1]);
        check(helper, Double.isNaN(got[2]), "光学高温计不读流体口，实际 " + got[2]);
        helper.succeed();
    }

    /** 温差发电模块：贴着 900 °C 的流体口，热流 10 W/K × 880 K，6% 发电约 528 W，往自己的缓冲里攒直流电。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void thermoelectricGeneratesFromHotPort(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos portPos = helper.absolutePos(new BlockPos(5, 1, 1));
        FluidPortBlockEntity port = place(helper, portPos, MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        port.tank().fill(new TemperedFluid(MiFluids.HIGH_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(900)), false);
        BlockPos m = portPos.west();
        level.setBlockAndUpdate(m, MiPower.THERMOELECTRIC.get().defaultBlockState());
        var te = (io.github.muxue1230.mi.machines.power.ThermoelectricBlock.ModuleBlockEntity) level.getBlockEntity(m);
        helper.succeedWhen(() -> {
            check(helper, Math.abs(te.power() - 528) < 2, "温差发电应约 528 W，实际 " + te.power());
            check(helper, te.stored() > 100, "缓冲里应有电，实际 " + te.stored());
            check(helper, te.currentType() == io.github.muxue1230.mi.api.energy.CurrentType.DC, "温差发电是直流");
        });
    }

    /** 蒸汽带水（低压蒸汽 120 °C）叶片磨损 ×5；磨尽停机并惰转到 300 rpm 以下后，手持涡轮叶片右键进入 120 s 更换并恢复。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 9000)
    public static void wetSteamWearsTurbineBlades(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "steam_turbine", ctrl, f, new int[]{1});
        FluidPortBlockEntity in = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, -1, 0, 4), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 4), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "汽轮发电机组应当成型：" + be.lastErrors());
        var logic = (io.github.muxue1230.mi.machines.logic.SteamTurbineLogic) be.logic();
        in.fillExternal(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 4000, Temperature.ofCelsius(120)), false);
        helper.runAfterDelay(100, () -> {
            long dmg = logic.blades().damage();
            check(helper, dmg >= 5 * 80 && dmg <= 5 * 100, "带水蒸汽 100 tick 叶片应磨损约 500，实际 " + dmg);
            logic.blades().applyNormal(logic.blades().capacity());
            boolean[] started = {false};
            helper.succeedWhen(() -> {
                if (!started[0]) {
                    check(helper, be.machine().reason().id().getPath().equals("worn_out"), "叶片磨尽应停机，实际 " + be.machine().reason().id());
                    check(helper, logic.rpm() <= 300, "等待转子惰转降速到 300 rpm 以下，当前 " + logic.rpm());
                    var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
                    ItemStack blades = new ItemStack(MiItems.TURBINE_BLADE.get(), 8);
                    check(helper, be.useItem(player, blades), "手持涡轮叶片右键应开始更换");
                    check(helper, blades.getCount() == 4, "1 级应用掉 4 片叶片");
                    started[0] = true;
                }
                check(helper, logic.blades().damage() == 0 && be.machine().status() != io.github.muxue1230.mi.api.machine.MachineStatus.FAULT,
                        "120 s 检修完成后叶片应全新并清故障");
            });
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void cableMotorAndShaftDriveTheCrusher(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "jaw_crusher", ctrl, f, new int[0]);
        ItemPortBlockEntity in = place(helper, at(helper, ctrl, f, 0, 2, 1), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        ItemPortBlockEntity out = place(helper, at(helper, ctrl, f, 0, -1, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        var shaft = place(helper, at(helper, ctrl, f, -1, -1, 1), MiPower.SHAFT_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "颚式破碎机应当成型：" + be.lastErrors());
        BlockPos shaftPos = at(helper, ctrl, f, -2, -1, 1);
        Direction.Axis axis = new Transform(f, false).apply(BlockPos.ZERO, 1, 0, 0).getX() != 0 ? Direction.Axis.X : Direction.Axis.Z;
        put(helper, shaftPos, line(MiPower.SHAFT.get(), axis));
        put(helper, at(helper, ctrl, f, -3, -1, 1), MiPower.ELECTRIC_MOTOR.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, -3, -1, 2), MiPower.LV_CABLE.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, -3, -1, 3), MiPower.LV_CABLE.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, -3, -1, 4), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        // Leave the motor spinning at zero demand well past the port's stale-RPM timeout.
        helper.runAfterDelay(160, () -> {
            check(helper, shaft.demand() == 0 && shaft.rpm() > 0, "满缓冲轴口空转后应保持转速");
            in.setItem(0, new ItemStack(Items.RAW_IRON, 8));
        });
        helper.succeedWhen(() -> {
            int crushed = out.count(s -> s.is(MiItems.CRUSHED_IRON_ORE.get()));
            check(helper, crushed == 16, "电动机经传动轴带动破碎机，8 粗铁应出 16 碎铁矿，实际 " + crushed
                    + "，状态 " + be.machine().reason().id());
        });
    }

    /** 创造模式发电机 → MV 电缆 → 变电站 → LV 电缆 → 电动机；低压端口误接 MV 电缆会过压损毁。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void substationStepsDownAndOvervoltageBreaksLvPort(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "substation", ctrl, f, new int[0]);
        place(helper, at(helper, ctrl, f, -1, 0, 0), MiPower.MV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiPower.LV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "变电站应当成型：" + be.lastErrors());
        BlockPos mvCable = at(helper, ctrl, f, -1, 0, -1);
        BlockPos lvCable = at(helper, ctrl, f, 1, 0, -1);
        BlockPos wrongPort = at(helper, ctrl, f, -2, 0, -1);
        put(helper, mvCable, MiPower.MV_CABLE.get().defaultBlockState());
        put(helper, lvCable, MiPower.LV_CABLE.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, 1, 0, -2), MiPower.ELECTRIC_MOTOR.get().defaultBlockState());
        boolean explode = io.github.muxue1230.mi.core.config.MiServerConfig.overvoltageExplosion;
        io.github.muxue1230.mi.core.config.MiServerConfig.overvoltageExplosion = false;
        put(helper, wrongPort, MiPower.LV_ENERGY_PORT.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, -1, 0, -2), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        helper.succeedWhen(() -> {
            var lv = io.github.muxue1230.mi.machines.power.LineNetworks.get(helper.getLevel()).netAt(lvCable);
            check(helper, lv != null && lv.lastPower() > 0, "LV 电缆上应有电流向电动机");
            check(helper, helper.getLevel().getBlockState(wrongPort).isAir(), "接在 MV 电缆上的低压端口应过压损毁");
            io.github.muxue1230.mi.core.config.MiServerConfig.overvoltageExplosion = explode;
        });
    }

    /** 变电站，进线口 inPort 贴创造模式发电机，出线口 outPort；返回 [控制器, 出线口]。module 装在 1 号模块槽（null 不装）。 */
    private static Object[] substation(GameTestHelper helper, net.minecraft.world.level.block.Block inPort, net.minecraft.world.level.block.Block outPort,
                                       net.minecraft.world.level.block.Block module) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "substation", ctrl, f, new int[0]);
        if (module != null) put(helper, at(helper, ctrl, f, -1, 2, 0), module.defaultBlockState());
        place(helper, at(helper, ctrl, f, -1, 0, 0), inPort, EnergyPortBlockEntity.class);
        EnergyPortBlockEntity out = place(helper, at(helper, ctrl, f, 1, 0, 0), outPort, EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "变电站应当成型：" + be.lastErrors());
        put(helper, at(helper, ctrl, f, -1, 0, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        return new Object[]{be, out};
    }

    /** 自动方向：LV 进线有电时升压送到 MV 出线。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void substationStepsUp(GameTestHelper helper) {
        Object[] s = substation(helper, MiPower.LV_ENERGY_PORT.get(), MiPower.MV_ENERGY_OUTPUT_PORT.get(), null);
        EnergyPortBlockEntity out = (EnergyPortBlockEntity) s[1];
        helper.succeedWhen(() -> check(helper, out.buffer().stored() > 10_000, "MV 出线口应收到升压后的电，实际 " + out.buffer().stored()));
    }

    /** 负载需求持续超过容量 120% 10 s：装了断路器则跳闸，扳手合闸；没装则线圈烧毁，4 个铜线圈修复。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void substationOverloadTripsBreaker(GameTestHelper helper) {
        Object[] s = substation(helper, MiPower.MV_ENERGY_PORT.get(), MiPower.LV_ENERGY_OUTPUT_PORT.get(), MiBlocks.SUBSTATION_BREAKER.get());
        ControllerBlockEntity be = (ControllerBlockEntity) s[0];
        EnergyPortBlockEntity out = (EnergyPortBlockEntity) s[1];
        var logic = (io.github.muxue1230.mi.machines.logic.SubstationLogic) be.logic();
        // LV 出线口每个只缓冲 32 kJ：接 3 条出线、每 tick 抽空，负载需求约 1 MW，超过 600 kW 的过载线
        EnergyPortBlockEntity out2 = place(helper, at(helper, new BlockPos(4, 1, 2), Direction.NORTH, 1, 0, 1), MiPower.LV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        EnergyPortBlockEntity out3 = place(helper, at(helper, new BlockPos(4, 1, 2), Direction.NORTH, 1, 1, 0), MiPower.LV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "加出线后应重新成型：" + be.lastErrors());
        helper.onEachTick(() -> {
            out.draw(Long.MAX_VALUE);
            out2.draw(Long.MAX_VALUE);
            out3.draw(Long.MAX_VALUE);
        }); // 出线侧有无限大的负载
        helper.succeedWhen(() -> {
            check(helper, logic.tripped(), "持续过载应跳闸，状态 " + be.machine().reason().id());
            check(helper, be.machine().reason().id().getPath().equals("breaker_tripped"), "应显示断路器跳闸");
            check(helper, be.machine().status() == io.github.muxue1230.mi.api.machine.MachineStatus.BLOCKED, "跳闸应是阻塞（能远方合闸），实际 " + be.machine().status());
            check(helper, logic.writeControl("RECLOSE", 1), "PLC 写 RECLOSE 应能合闸");
            check(helper, !logic.tripped(), "远方合闸后应恢复");
            var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            check(helper, !be.useItem(player, new ItemStack(io.github.muxue1230.mi.multiblock.MiMultiblock.WRENCH.get())), "已合闸时扳手不应再动作");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 3400)
    public static void substationOverloadBurnsCoilsWithoutBreaker(GameTestHelper helper) {
        Object[] s = substation(helper, MiPower.MV_ENERGY_PORT.get(), MiPower.LV_ENERGY_OUTPUT_PORT.get(), null);
        ControllerBlockEntity be = (ControllerBlockEntity) s[0];
        EnergyPortBlockEntity out = (EnergyPortBlockEntity) s[1];
        var logic = (io.github.muxue1230.mi.machines.logic.SubstationLogic) be.logic();
        // LV 出线口每个只缓冲 32 kJ：接 3 条出线、每 tick 抽空，负载需求约 1 MW，超过 600 kW 的过载线
        EnergyPortBlockEntity out2 = place(helper, at(helper, new BlockPos(4, 1, 2), Direction.NORTH, 1, 0, 1), MiPower.LV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        EnergyPortBlockEntity out3 = place(helper, at(helper, new BlockPos(4, 1, 2), Direction.NORTH, 1, 1, 0), MiPower.LV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "加出线后应重新成型：" + be.lastErrors());
        boolean[] repaired = {false};
        helper.onEachTick(() -> {
            if (!repaired[0]) {
                out.draw(Long.MAX_VALUE);
                out2.draw(Long.MAX_VALUE);
                out3.draw(Long.MAX_VALUE);
            }
        });
        helper.succeedWhen(() -> {
            if (!repaired[0]) {
                check(helper, logic.burnt(), "没有断路器时持续过载应烧毁线圈，状态 " + be.machine().reason().id());
                var player = helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
                ItemStack coils = new ItemStack(MiBlocks.COPPER_COIL.get(), 4);
                check(helper, be.useItem(player, coils) && coils.isEmpty(), "4 个铜线圈应开始检修变电站");
                repaired[0] = true;
            }
            check(helper, !logic.burnt(), "120 s 检修完成后变电站线圈应修好");
        });
    }

    private static Fluid molten(String material) {
        return MiMaterials.fluid(MiConstants.id(material), MiConstants.id("molten")).orElseThrow().get();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1400)
    public static void converterBlowsPigIronIntoSteel(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "converter", ctrl, f, new int[0]);
        FluidPortBlockEntity iron = place(helper, at(helper, ctrl, f, -2, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity steel = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        ItemPortBlockEntity slag = place(helper, at(helper, ctrl, f, 2, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "转炉应当成型：" + be.lastErrors());
        // 鼓风机贴着空气进料口，创造模式发电机贴着鼓风机
        put(helper, at(helper, ctrl, f, -1, 0, -1), MiPower.AIR_BLOWER.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, -1, -1, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        iron.fillExternal(new TemperedFluid(moltenPigIron(), 1296, Temperature.ofCelsius(1500)), false);
        helper.succeedWhen(() -> {
            check(helper, steel.tank().fluid() == molten("steel") && steel.tank().amount() == 1296,
                    "一炉应出 1296 mB 钢水，实际 " + steel.tank().amount() + "，状态 " + be.machine().reason().id());
            check(helper, slag.count(s -> s.is(MiItems.STEEL_SLAG.get())) == 1, "应出 1 钢渣");
            check(helper, iron.tank().isEmpty(), "铁水应用完");
        });
    }

    /**
     * 难度曲线阶段 1：转炉把一炉不够炼钢的铁水（1152 mB）吹透成熟铁，出 8 个原版铁锭。
     * 熟铁要的风比炼钢多，自动模式下铁水够一炉钢（1296 mB）时总是先炼钢。
     */
    @GameTest(template = TEMPLATE, timeoutTicks = 1800)
    public static void converterDecarburizesPigIronIntoWroughtIron(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "converter", ctrl, f, new int[0]);
        FluidPortBlockEntity iron = place(helper, at(helper, ctrl, f, -2, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity steel = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        ItemPortBlockEntity out = place(helper, at(helper, ctrl, f, 2, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "转炉应当成型：" + be.lastErrors());
        put(helper, at(helper, ctrl, f, -1, 0, -1), MiPower.AIR_BLOWER.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, -1, -1, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        iron.fillExternal(new TemperedFluid(moltenPigIron(), 1152, Temperature.ofCelsius(1500)), false);
        helper.succeedWhen(() -> {
            int ingots = out.count(s -> s.is(Items.IRON_INGOT));
            check(helper, ingots == 8, "1152 mB 铁水应吹成 8 个铁锭，实际 " + ingots + "，状态 " + be.machine().reason().id());
            check(helper, steel.tank().isEmpty(), "吹熟铁不应出钢水");
            check(helper, iron.tank().isEmpty(), "铁水应用完");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void arcFurnaceRemeltsScrapAndWearsElectrodes(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 1, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "electric_arc_furnace", ctrl, f, new int[0]);
        ItemPortBlockEntity in = place(helper, at(helper, ctrl, f, -2, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        FluidPortBlockEntity out = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 2, 0, 0), MiPower.MV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "电弧炉应当成型：" + be.lastErrors());
        put(helper, at(helper, ctrl, f, 2, 0, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        in.setItem(0, new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(MiConstants.id("steel_scrap")), 9));
        helper.succeedWhen(() -> {
            check(helper, out.tank().fluid() == molten("steel") && out.tank().amount() == 1296,
                    "9 废钢应熔成 1296 mB 钢水，实际 " + out.tank().amount() + "，状态 " + be.machine().reason().id());
            var electrodes = ((ProcessMachineLogic) be.logic()).wear("electrodes");
            check(helper, electrodes != null && electrodes.damage() == 1, "一炉应消耗 1/60 电极寿命");
        });
    }

    /** 连铸机 → 1 架平辊机架 → 飞剪：每坯出 1 块钢板。三站面对面相邻，连接口出口贴入口。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void castingLineRollsSteelIntoPlates(GameTestHelper helper) {
        Direction f = Direction.NORTH;
        BlockPos casterCtrl = new BlockPos(7, 1, 1);
        BlockPos standCtrl = new BlockPos(4, 1, 1);
        BlockPos shearCtrl = new BlockPos(1, 1, 1);
        // 朝北时图样 X+ 是西：确认三站真的是沿着 X+ 排开
        check(helper, at(helper, casterCtrl, f, 3, 0, 0).equals(helper.absolutePos(standCtrl)), "测试布局假设：图样 X+ 指向下一站");
        ControllerBlockEntity caster = build(helper, "caster", casterCtrl, f, new int[0]);
        ControllerBlockEntity stand = build(helper, "rolling_stand", standCtrl, f, new int[0]);
        ControllerBlockEntity shear = build(helper, "flying_shear", shearCtrl, f, new int[0]);

        put(helper, at(helper, casterCtrl, f, 1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_OUTPUT_PORT.get().defaultBlockState());
        FluidPortBlockEntity metal = place(helper, at(helper, casterCtrl, f, 0, 1, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity water = place(helper, at(helper, casterCtrl, f, 0, 0, 2), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, casterCtrl, f, 0, 2, 1), MiPower.LV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);

        put(helper, at(helper, standCtrl, f, -1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_INPUT_PORT.get().defaultBlockState());
        put(helper, at(helper, standCtrl, f, 1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_OUTPUT_PORT.get().defaultBlockState());
        place(helper, at(helper, standCtrl, f, 0, 1, 0), MiPower.MV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);

        put(helper, at(helper, shearCtrl, f, -1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_INPUT_PORT.get().defaultBlockState());
        ItemPortBlockEntity out = place(helper, at(helper, shearCtrl, f, 0, 1, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);

        check(helper, caster.tryForm(null, true), "连铸机应当成型：" + caster.lastErrors());
        check(helper, stand.tryForm(null, true), "轧机机架应当成型：" + stand.lastErrors());
        check(helper, shear.tryForm(null, true), "飞剪应当成型：" + shear.lastErrors());
        ((io.github.muxue1230.mi.machines.line.LineStationLogic) stand.logic()).setRoll("flat");
        // 组合式结构：从中间的机架出发也能识别出整条线，并符合热轧线定义
        var world = io.github.muxue1230.mi.multiblock.world.StructureWorlds.get(helper.getLevel());
        var line = io.github.muxue1230.mi.multiblock.composite.CompositeInstance.solve(world, world.structureAt(stand.getBlockPos()));
        check(helper, line.members().size() == 3 && line.valid() && line.definition().id().equals(MiConstants.id("hot_rolling")),
                "应识别出 3 站热轧线，实际 " + line.structureIds() + "，定义 " + (line.valid() ? line.definition().id() : "无"));

        put(helper, at(helper, casterCtrl, f, 0, 3, 1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        put(helper, at(helper, standCtrl, f, 0, 1, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        water.fillExternal(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(25)), false);
        metal.fillExternal(new TemperedFluid(molten("steel"), 144 * 3, Temperature.ofCelsius(1600)), false);

        Item plate = MiMaterials.item(MiConstants.id("steel"), MiConstants.id("plate")).orElseThrow();
        helper.succeedWhen(() -> {
            int plates = out.count(s -> s.is(plate));
            check(helper, plates == 3, "3 坯应轧成 3 块钢板，实际 " + plates + "；连铸机 " + caster.machine().reason().id()
                    + "，机架 " + stand.machine().reason().id() + "，飞剪 " + shear.machine().reason().id());
            check(helper, metal.tank().isEmpty(), "钢水应用完");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void wornRollBreaksAndStopsLine(GameTestHelper helper) {
        Direction f = Direction.NORTH;
        BlockPos casterCtrl = new BlockPos(7, 1, 1);
        BlockPos standCtrl = new BlockPos(4, 1, 1);
        BlockPos shearCtrl = new BlockPos(1, 1, 1);
        // 朝北时图样 X+ 是西：确认三站真的是沿着 X+ 排开
        check(helper, at(helper, casterCtrl, f, 3, 0, 0).equals(helper.absolutePos(standCtrl)), "测试布局假设：图样 X+ 指向下一站");
        ControllerBlockEntity caster = build(helper, "caster", casterCtrl, f, new int[0]);
        ControllerBlockEntity stand = build(helper, "rolling_stand", standCtrl, f, new int[0]);
        ControllerBlockEntity shear = build(helper, "flying_shear", shearCtrl, f, new int[0]);

        put(helper, at(helper, casterCtrl, f, 1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_OUTPUT_PORT.get().defaultBlockState());
        FluidPortBlockEntity metal = place(helper, at(helper, casterCtrl, f, 0, 1, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity water = place(helper, at(helper, casterCtrl, f, 0, 0, 2), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, casterCtrl, f, 0, 2, 1), MiPower.LV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);

        put(helper, at(helper, standCtrl, f, -1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_INPUT_PORT.get().defaultBlockState());
        put(helper, at(helper, standCtrl, f, 1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_OUTPUT_PORT.get().defaultBlockState());
        place(helper, at(helper, standCtrl, f, 0, 1, 0), MiPower.MV_ENERGY_PORT.get(), EnergyPortBlockEntity.class);

        put(helper, at(helper, shearCtrl, f, -1, 0, 0), io.github.muxue1230.mi.machines.MiLine.LINK_INPUT_PORT.get().defaultBlockState());
        ItemPortBlockEntity out = place(helper, at(helper, shearCtrl, f, 0, 1, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);

        check(helper, caster.tryForm(null, true), "连铸机应当成型：" + caster.lastErrors());
        check(helper, stand.tryForm(null, true), "轧机机架应当成型：" + stand.lastErrors());
        check(helper, shear.tryForm(null, true), "飞剪应当成型：" + shear.lastErrors());
        var standLogic = (io.github.muxue1230.mi.machines.line.LineStationLogic) stand.logic();
        standLogic.setRoll("flat");
        standLogic.rollStack().setDamageValue(standLogic.rollStack().getMaxDamage() - 2); // 只剩两块坯的寿命

        put(helper, at(helper, casterCtrl, f, 0, 3, 1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        put(helper, at(helper, standCtrl, f, 0, 1, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        water.fillExternal(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(25)), false);
        metal.fillExternal(new TemperedFluid(molten("steel"), 144 * 3, Temperature.ofCelsius(1600)), false);

        Item plate = MiMaterials.item(MiConstants.id("steel"), MiConstants.id("plate")).orElseThrow();
        helper.succeedWhen(() -> {
            int plates = out.count(s -> s.is(plate));
            check(helper, plates == 2, "轧辊只剩 2 块的寿命，应只出 2 块钢板，实际 " + plates);
            check(helper, standLogic.roll().isEmpty() && standLogic.rollStack().isEmpty(), "轧辊应报废");
            check(helper, stand.machine().reason().id().getPath().equals("no_roll"), "机架应停在缺轧辊，实际 " + stand.machine().reason().id());
        });
    }

    /** 生存模式可玩：除了创造模式能源和原型控制器，MI 的每个方块和零件都有工作台配方。 */
    @GameTest(template = TEMPLATE)
    public static void everyBlockAndPartIsCraftable(GameTestHelper helper) {
        var level = helper.getLevel();
        java.util.Set<Item> craftable = new java.util.HashSet<>();
        for (var holder : level.getRecipeManager().getAllRecipesFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING)) {
            craftable.add(holder.value().getResultItem(level.registryAccess()).getItem());
        }
        // Research products must have a real production recipe with a reusable dossier.
        for (var holder : level.getRecipeManager().getAllRecipesFor(MiProcess.TYPE.get())) {
            var recipe = holder.value();
            if (recipe.itemInputs().stream().anyMatch(in -> !in.consumed()
                    && java.util.Arrays.stream(in.ingredient().getItems()).anyMatch(s -> s.is(MiItems.TECHNICAL_DOSSIER.get())))) {
                for (var output : recipe.itemOutputs()) if (!output.byproduct()) craftable.add(output.stack().getItem());
            }
        }
        java.util.List<String> missing = new java.util.ArrayList<>();
        java.util.Set<String> parts = java.util.Set.of("wrench", "carbon_electrode", "jaw_plate", "iron_turbine_rotor", "copper_coil",
                "flat_roll", "groove_roll", "piercing_roll", "steel_plate", "copper_plate",
                "network_card", "fast_network_card", "spi_analog_card");
        for (var e : net.minecraft.core.registries.BuiltInRegistries.ITEM.entrySet()) {
            var id = e.getKey().location();
            if (!id.getNamespace().equals(MiConstants.MOD_ID)) continue;
            String path = id.getPath();
            if (path.startsWith("creative_") || path.startsWith("prototype_") || path.startsWith("legacy_") || path.endsWith("_ore")) continue; // 矿石靠世界生成
            if (path.equals("turbine_rotor")) continue; // 锻钢转子只在锻压机里锻造（工作台做的是铁转子）
            boolean needed = e.getValue() instanceof net.minecraft.world.item.BlockItem || parts.contains(path);
            if (needed && !craftable.contains(e.getValue())) missing.add(path);
        }
        check(helper, missing.isEmpty(), "这些没有合成配方：" + missing);

        // 抽查一个有序配方能在工作台里真的拼出来
        ItemStack r = new ItemStack(MiBlocks.REFRACTORY_BRICKS.get());
        ItemStack red = new ItemStack(net.minecraft.world.item.Items.REDSTONE);
        ItemStack bf = new ItemStack(net.minecraft.world.item.Items.BLAST_FURNACE);
        var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, java.util.List.of(r, bf, r, r, red, r, r, r, r));
        var hit = level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level);
        check(helper, hit.isPresent() && hit.get().value().assemble(input, level.registryAccess()).is(MiBlocks.BLAST_FURNACE_CONTROLLER.get().asItem()),
                "7 耐火砖 + 高炉 + 红石应合成高炉控制器");
        helper.succeed();
    }

    /** 小型锅炉：顶上的出料口经一串管道接到自己的进水口（锅炉没有燃料，不会用掉水）。 */
    private static ControllerBlockEntity pipeRig(GameTestHelper helper, net.minecraft.world.level.block.Block pipe,
                                                 FluidPortBlockEntity[] ports, java.util.List<BlockPos> pipes) {
        BlockPos ctrl = new BlockPos(4, 1, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "small_boiler", ctrl, f, new int[0]);
        place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        ports[0] = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        ports[1] = place(helper, at(helper, ctrl, f, 0, 3, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "小型锅炉应当成型：" + be.lastErrors());
        if (pipe != null) {
            for (int y = 3; y >= 0; y--) pipes.add(at(helper, ctrl, f, 0, y, -1));
            pipes.add(at(helper, ctrl, f, 1, 0, -1));
            for (BlockPos p : pipes) put(helper, p, pipe.defaultBlockState());
        }
        return be;
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void steelPipeCarriesWaterBetweenPorts(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiLogistics.STEEL_FLUID_PIPE.get(), ports, pipes);
        ports[1].tank().fill(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(25)), false);
        helper.succeedWhen(() -> {
            check(helper, ports[0].tank().amount() == 1000, "1000 mB 水应经管道进到进水口，实际 " + ports[0].tank().amount());
            check(helper, ports[1].tank().isEmpty(), "出料口应排空");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void copperPipeBurnsThroughWithMoltenSteel(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiLogistics.COPPER_FLUID_PIPE.get(), ports, pipes);
        ports[1].tank().fill(new TemperedFluid(molten("steel"), 144, Temperature.ofCelsius(1600)), false);
        helper.succeedWhen(() -> {
            for (BlockPos p : pipes) check(helper, helper.getLevel().getBlockState(p).isAir(), "1600 °C 钢水应烧穿铜管 " + p);
            check(helper, ports[1].tank().amount() == 144, "钢水应留在出料口");
            check(helper, ports[0].tank().isEmpty(), "钢水不应送到进料口");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void waterPumpFillsBoilerThroughPipe(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        pipeRig(helper, null, ports, new java.util.ArrayList<>());
        BlockPos ctrl = new BlockPos(4, 1, 2);
        Direction f = Direction.NORTH;
        put(helper, at(helper, ctrl, f, 1, 0, -1), MiLogistics.COPPER_FLUID_PIPE.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, 1, 0, -2), MiPower.WATER_PUMP.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, 2, 0, -2), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, 1, 0, -3), net.minecraft.world.level.block.Blocks.WATER.defaultBlockState());
        helper.succeedWhen(() -> check(helper, ports[0].tank().fluid() == Fluids.WATER && ports[0].tank().amount() >= 2000,
                "水泵应抽水经管道送进锅炉，实际 " + ports[0].tank().amount() + " mB"));
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void gearboxDoublesShaftSpeed(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(2, 2, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "jaw_crusher", ctrl, f, new int[0]);
        place(helper, at(helper, ctrl, f, 0, 2, 1), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 0, -1, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        EnergyPortBlockEntity shaftPort = place(helper, at(helper, ctrl, f, -1, -1, 1), MiPower.SHAFT_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "颚式破碎机应当成型：" + be.lastErrors());
        BlockPos near = at(helper, ctrl, f, -2, -1, 1);
        BlockPos box = at(helper, ctrl, f, -3, -1, 1);
        BlockPos far = at(helper, ctrl, f, -4, -1, 1);
        Direction out = Direction.fromDelta(near.getX() - box.getX(), near.getY() - box.getY(), near.getZ() - box.getZ());
        put(helper, near, line(MiPower.SHAFT.get(), out.getAxis()));
        put(helper, box, MiPower.GEARBOX.get().defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, out));
        put(helper, far, line(MiPower.SHAFT.get(), out.getAxis()));
        put(helper, at(helper, ctrl, f, -5, -1, 1), MiPower.CREATIVE_MOTOR.get().defaultBlockState());
        var gearbox = (io.github.muxue1230.mi.machines.power.GearboxBlock.GearboxBlockEntity) helper.getLevel().getBlockEntity(box);
        check(helper, gearbox != null && gearbox.ratio() == 2, "齿轮箱默认变速比 ×2");
        helper.succeedWhen(() -> check(helper, Math.abs(shaftPort.rpm() - 240) < 1,
                "120 rpm 经 ×2 齿轮箱应在轴口得到 240 rpm，实际 " + shaftPort.rpm()));
    }

    /** 阀门：有红石信号时关断，撤掉信号后放行。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void valveClosedByRedstoneThenOpens(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiLogistics.STEEL_FLUID_PIPE.get(), ports, pipes);
        BlockPos ctrl = new BlockPos(4, 1, 2);
        Direction f = Direction.NORTH;
        BlockPos valve = at(helper, ctrl, f, 0, 1, -1);
        put(helper, valve, MiLogistics.VALVE.get().defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, Direction.DOWN));
        BlockPos torch = at(helper, ctrl, f, -1, 1, -1);
        put(helper, torch, Blocks.REDSTONE_BLOCK.defaultBlockState());
        ports[1].tank().fill(new TemperedFluid(Fluids.WATER, 1000, Temperature.ofCelsius(25)), false);
        helper.runAfterDelay(60, () -> {
            check(helper, ports[0].tank().isEmpty(), "红石信号下阀门应关断，实际送到 " + ports[0].tank().amount());
            put(helper, torch, Blocks.AIR.defaultBlockState());
        });
        helper.succeedWhen(() -> {
            check(helper, helper.getTick() > 60, "等待关断检查");
            check(helper, ports[0].tank().amount() == 1000, "撤掉红石后应放行 1000 mB，实际 " + ports[0].tank().amount());
        });
    }

    /** 40 bar 蒸汽超出铜管 16 bar 的耐压：爆管。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void copperPipeBurstsUnderHighPressureSteam(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiLogistics.COPPER_FLUID_PIPE.get(), ports, pipes);
        ports[1].tank().fill(new TemperedFluid(MiFluids.HIGH_PRESSURE_STEAM.get(), 500, Temperature.ofCelsius(200),
                io.github.muxue1230.mi.api.unit.Units.bar(40), TemperedFluid.DEFAULT_PURITY), false);
        helper.succeedWhen(() -> {
            for (BlockPos p : pipes) check(helper, helper.getLevel().getBlockState(p).isAir(), "40 bar 应爆裂铜管 " + p);
            check(helper, ports[1].tank().amount() == 500, "蒸汽应留在出料口");
        });
    }

    /** 路线 #4 压差流量：16 bar 蒸汽在钢管里的流量约为额定的 4 倍；水按扬程 1 bar 走额定流量。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void pressureDifferenceDrivesFlow(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiLogistics.STEEL_FLUID_PIPE.get(), ports, pipes);
        ports[1].tank().fill(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 16_000, Temperature.ofCelsius(200),
                io.github.muxue1230.mi.api.unit.Units.bar(16), TemperedFluid.DEFAULT_PURITY), false);
        var nets = io.github.muxue1230.mi.logistics.pipe.FluidNetworks.get(helper.getLevel());
        long[] peak = {0};
        helper.onEachTick(() -> {
            var net = nets.netAt(pipes.get(0));
            if (net != null) peak[0] = Math.max(peak[0], net.lastFlow());
        });
        helper.runAfterDelay(40, () -> {
            check(helper, peak[0] >= 3500 && peak[0] <= 4000,
                    "16 bar 蒸汽在 1000 mB/s 的钢管里应约 4000 mB/s，实际峰值 " + peak[0]);
            var net = nets.netAt(pipes.get(0));
            check(helper, net != null && net.lastDeliveredPressure() <= io.github.muxue1230.mi.api.unit.Units.bar(16),
                    "送达压力不应高于源头");
            helper.succeed();
        });
    }

    /** 路线 #4：驱动压力（10 bar + 扬程 1 bar）低于接收端里 20 bar 的气体压力时送不进去；源头升到 30 bar 后能送。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 300)
    public static void backPressureBlocksLowerPressureSource(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiLogistics.STEEL_FLUID_PIPE.get(), ports, pipes);
        var steam = MiFluids.LOW_PRESSURE_STEAM.get();
        ports[0].tank().fill(new TemperedFluid(steam, 1000, Temperature.ofCelsius(250),
                io.github.muxue1230.mi.api.unit.Units.bar(20), TemperedFluid.DEFAULT_PURITY), false);
        ports[1].tank().fill(new TemperedFluid(steam, 2000, Temperature.ofCelsius(200),
                io.github.muxue1230.mi.api.unit.Units.bar(10), TemperedFluid.DEFAULT_PURITY), false);
        helper.runAfterDelay(60, () -> {
            check(helper, ports[1].tank().amount() == 2000, "10 bar 推不进 20 bar 的端口，出料口应原样 2000，实际 " + ports[1].tank().amount());
            check(helper, ports[0].tank().amount() == 1000, "接收端不应变化，实际 " + ports[0].tank().amount());
            ports[1].tank().drain(null, 2000, false);
            ports[1].tank().fill(new TemperedFluid(steam, 2000, Temperature.ofCelsius(250),
                    io.github.muxue1230.mi.api.unit.Units.bar(30), TemperedFluid.DEFAULT_PURITY), false);
        });
        helper.succeedWhen(() -> {
            check(helper, helper.getTick() > 60, "等待第一阶段");
            check(helper, ports[1].tank().isEmpty(), "30 bar 应能推进 20 bar 的端口，剩 " + ports[1].tank().amount());
        });
    }

    /** 16 m³ 硫酸流过钢管：每 8 m³ 腐蚀一级，送完后每格钢管腐蚀 2 级。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void acidCorrodesSteelPipes(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiLogistics.STEEL_FLUID_PIPE.get(), ports, pipes);
        ports[1].tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 16_000, Temperature.ofCelsius(25)), false);
        helper.succeedWhen(() -> {
            check(helper, ports[1].tank().isEmpty(), "硫酸应送完，剩 " + ports[1].tank().amount());
            for (BlockPos p : pipes) {
                var st = helper.getLevel().getBlockState(p);
                check(helper, st.getBlock() instanceof io.github.muxue1230.mi.logistics.pipe.PipeBlock
                        && st.getValue(io.github.muxue1230.mi.logistics.pipe.PipeBlock.CORROSION) == 2, "钢管应腐蚀 2 级：" + p + " " + st);
            }
        });
    }

    /** 耐火内衬管耐腐蚀：9 m³ 硫酸（钢管会腐蚀一级）流过不留腐蚀。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 400)
    public static void linedPipeResistsAcid(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiLogistics.LINED_FLUID_PIPE.get(), ports, pipes);
        ports[1].tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 9_000, Temperature.ofCelsius(25)), false);
        helper.succeedWhen(() -> {
            check(helper, ports[1].tank().isEmpty(), "硫酸应送完，剩 " + ports[1].tank().amount());
            for (BlockPos p : pipes) {
                check(helper, helper.getLevel().getBlockState(p).getValue(io.github.muxue1230.mi.logistics.pipe.PipeBlock.CORROSION) == 0,
                        "内衬管不应腐蚀：" + p);
            }
        });
    }

    /** 电伴热保温钢管通上 LV 电：4 格 × 100 W 盖过 160 W 散热，蒸汽一点不冷凝。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void heatTracingPreventsCondensation(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiPower.HEAT_TRACED_FLUID_PIPE.get(), ports, pipes);
        BlockPos ctrl = new BlockPos(4, 1, 2);
        Direction f = Direction.NORTH;
        for (int y = 0; y <= 3; y++) put(helper, at(helper, ctrl, f, -1, y, -1), MiPower.LV_CABLE.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, -1, 4, -1), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        var nets = io.github.muxue1230.mi.logistics.pipe.FluidNetworks.get(helper.getLevel());
        double[] heater = {0};
        helper.onEachTick(() -> {
            var net = nets.netAt(pipes.get(0));
            if (net != null) heater[0] = Math.max(heater[0], net.lastHeaterWatts());
        });
        // 先让电缆把伴热带充上电，再放蒸汽
        helper.runAfterDelay(40, () -> ports[1].tank().fill(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 16_000,
                Temperature.ofCelsius(180), io.github.muxue1230.mi.api.unit.Units.bar(10), TemperedFluid.DEFAULT_PURITY), false));
        helper.succeedWhen(() -> {
            check(helper, helper.getTick() > 40, "等待充电");
            check(helper, ports[1].tank().isEmpty(), "出料口应排空，剩 " + ports[1].tank().amount());
            var net = nets.netAt(pipes.get(0));
            check(helper, net != null && net.totalCondensed() == 0, "伴热时不应冷凝，实际 " + (net == null ? -1 : net.totalCondensed()));
            check(helper, heater[0] >= 300, "伴热功率应约 400 W，实际 " + heater[0]);
            check(helper, ports[0].tank().amount() == 16_000, "16000 mB 全部送达，实际 " + ports[0].tank().amount());
        });
    }

    /** 蒸汽沿管道散热，部分冷凝成水，送达的蒸汽相应减少。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void steamCondensesInPipes(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        java.util.List<BlockPos> pipes = new java.util.ArrayList<>();
        pipeRig(helper, MiLogistics.STEEL_FLUID_PIPE.get(), ports, pipes);
        ports[1].tank().fill(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 16_000, Temperature.ofCelsius(180),
                io.github.muxue1230.mi.api.unit.Units.bar(10), TemperedFluid.DEFAULT_PURITY), false);
        var nets = io.github.muxue1230.mi.logistics.pipe.FluidNetworks.get(helper.getLevel());
        helper.succeedWhen(() -> {
            check(helper, ports[1].tank().isEmpty(), "出料口应排空，剩 " + ports[1].tank().amount());
            var net = nets.netAt(pipes.get(0));
            long condensed = net == null ? 0 : net.totalCondensed();
            check(helper, condensed > 0, "应有蒸汽冷凝");
            check(helper, ports[0].tank().amount() == 16_000 - condensed,
                    "送达 " + ports[0].tank().amount() + " + 冷凝 " + condensed + " 应等于 16000");
        });
    }

    /** 储罐容量按段数计算：两段 32 m³ 收下两个进料口各 16 m³ 的水；超压的流体让储罐报故障。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void fluidTankCapacityScalesWithSections(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "fluid_tank", ctrl, f, new int[]{2});
        FluidPortBlockEntity a = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity b = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "储罐应当成型：" + be.lastErrors());
        a.tank().fill(new TemperedFluid(Fluids.WATER, 16_000, Temperature.ofCelsius(25)), false);
        b.tank().fill(new TemperedFluid(Fluids.WATER, 16_000, Temperature.ofCelsius(25)), false);
        helper.succeedWhen(() -> {
            var tank = (io.github.muxue1230.mi.machines.logic.FluidTankLogic) be.logic();
            check(helper, tank.capacity() == 32_000, "两段储罐应为 32000 mB，实际 " + tank.capacity());
            check(helper, tank.totalAmount() == 32_000 && a.tank().isEmpty() && b.tank().isEmpty(), "两口的水应全部入罐，实际 " + tank.totalAmount());
        });
    }

    /**
     * 分层：水和原油（轻）进同一个储罐后分成两层；最低的出料口（罐顶中间口下方的左右口）取水，罐顶出料口取原油。
     */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void fluidTankStratifies(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "fluid_tank", ctrl, f, new int[]{1});
        FluidPortBlockEntity a = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity low = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity high = place(helper, at(helper, ctrl, f, 0, 1, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "储罐应当成型：" + be.lastErrors());
        var tank = (io.github.muxue1230.mi.machines.logic.FluidTankLogic) be.logic();
        tank.fill(new TemperedFluid(Fluids.WATER, 8_000, Temperature.ofCelsius(25)), false);
        tank.fill(new TemperedFluid(MiFluids.CRUDE_OIL.get(), 8_000, Temperature.ofCelsius(25)), false);
        check(helper, tank.layers().size() == 2 && tank.layers().get(0).fluid() == Fluids.WATER, "水（重）应在底层：" + tank.layers());
        helper.succeedWhen(() -> {
            check(helper, low.tank().fluid() == Fluids.WATER && low.tank().amount() > 0, "低处出料口应取到水，实际 " + low.tank().content());
            check(helper, high.tank().fluid() == MiFluids.CRUDE_OIL.get() && high.tank().amount() > 0, "高处出料口应取到原油，实际 " + high.tank().content());
        });
    }

    /** 保温层罐壁 + 加热夹套 + LV 电：冷水被加热到 90 °C 附近，不超过设定温度。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 4000)
    public static void fluidTankHeaterAndInsulation(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "fluid_tank", ctrl, f, new int[]{1});
        // 罐壁的玻璃全换成保温层
        BlockPos.betweenClosedStream(helper.absolutePos(new BlockPos(0, 0, 0)), helper.absolutePos(new BlockPos(8, 6, 8))).forEach(p -> {
            if (helper.getLevel().getBlockState(p).is(MiBlocks.INDUSTRIAL_GLASS.get())) helper.getLevel().setBlock(p, MiBlocks.INSULATION.get().defaultBlockState(), 3);
        });
        place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        // 尾部顶层中间是加热槽，尾部第 2 层中间放 LV 能源口
        put(helper, at(helper, ctrl, f, 0, 2, 2), MiBlocks.HEATING_JACKET.get().defaultBlockState());
        BlockPos ep = at(helper, ctrl, f, 0, 0, 2);
        put(helper, ep, MiPower.LV_ENERGY_PORT.get().defaultBlockState());
        check(helper, be.tryForm(null, true), "储罐应当成型：" + be.lastErrors());
        var tank = (io.github.muxue1230.mi.machines.logic.FluidTankLogic) be.logic();
        check(helper, tank.insulation() > 0.99, "罐壁应全是保温层，实际 " + tank.insulation());
        tank.fill(new TemperedFluid(Fluids.WATER, 500, Temperature.ofCelsius(20)), false);
        helper.onEachTick(() -> {
            if (helper.getLevel().getBlockEntity(ep) instanceof io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity e) {
                e.buffer().resetTick();
                e.buffer().insert(e.buffer().capacity(), false);
            }
        });
        helper.succeedWhen(() -> {
            check(helper, !tank.layers().isEmpty(), "罐里应有水");
            double c = Temperature.toCelsius(tank.layers().getFirst().temperature());
            check(helper, c >= 85, "水应被加热到约 90 °C，实际 " + c + "，加热 " + tank.lastHeaterWatts() + " W");
            check(helper, c <= 91, "加热不应超过设定温度，实际 " + c);
        });
    }

    /** 右键已成型储罐的外壳、玻璃、端口都打开储罐的控制面板；潜行右键端口打开端口自己的界面；未成型时外壳不响应。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void rightClickAnyMemberOpensPanel(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "fluid_tank", ctrl, f, new int[]{1});
        BlockPos portPos = at(helper, ctrl, f, -1, 0, 0);
        place(helper, portPos, MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        var level = helper.getLevel();
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "mi_test"));
        player.setPos(net.minecraft.world.phys.Vec3.atCenterOf(helper.absolutePos(ctrl)));
        BlockPos casing = at(helper, ctrl, f, 0, -1, 0);
        var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
        check(helper, !io.github.muxue1230.mi.neoforge.MemberInteraction.handle(level, player, casing, hand, net.minecraft.world.item.ItemStack.EMPTY),
                "未成型时右键外壳不应拦截");
        check(helper, be.tryForm(null, true), "储罐应当成型：" + be.lastErrors());
        BlockPos glass = at(helper, ctrl, f, -1, 0, 1);
        check(helper, level.getBlockState(glass).is(MiBlocks.INDUSTRIAL_GLASS.get()), "罐壁应是玻璃：" + level.getBlockState(glass));
        // FakePlayer 打不开真正的界面：临时替换打开面板的回调，记录打开的是哪个控制器
        var original = ControllerBlockEntity.menuOpener;
        java.util.List<ControllerBlockEntity> opened = new java.util.ArrayList<>();
        ControllerBlockEntity.menuOpener = (pl, c) -> opened.add(c);
        try {
            for (BlockPos p : new BlockPos[]{casing, glass, portPos}) {
                check(helper, io.github.muxue1230.mi.neoforge.MemberInteraction.handle(level, player, p, hand, net.minecraft.world.item.ItemStack.EMPTY), "右键成员应被处理：" + p);
            }
            check(helper, opened.size() == 3 && opened.stream().allMatch(c -> c == be), "外壳、玻璃、端口都应打开储罐面板，实际 " + opened.size());
            player.setShiftKeyDown(true);
            check(helper, io.github.muxue1230.mi.neoforge.MemberInteraction.handle(level, player, portPos, hand, net.minecraft.world.item.ItemStack.EMPTY)
                    && opened.size() == 3, "潜行右键端口应走端口自己的界面，不开设施面板");
        } finally {
            ControllerBlockEntity.menuOpener = original;
        }
        // 手持方块右键外壳照常（放方块），不被拦截
        player.setShiftKeyDown(false);
        check(helper, !io.github.muxue1230.mi.neoforge.MemberInteraction.handle(level, player, casing, hand, new net.minecraft.world.item.ItemStack(MiBlocks.MACHINE_CASING.get())),
                "手持方块右键外壳不应拦截");
        helper.succeed();
    }

    /** 储罐装安全阀：40 bar 高压蒸汽进 16 bar 的罐，按 16/40 折算入罐、其余泄放，罐不报故障、照常工作。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void fluidTankRelievesOverpressure(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "fluid_tank", ctrl, f, new int[]{1});
        FluidPortBlockEntity a = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        FluidPortBlockEntity b = place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        put(helper, at(helper, ctrl, f, 0, -1, 0), MiBlocks.SAFETY_VALVE.get().defaultBlockState());
        check(helper, be.tryForm(null, true), "储罐应当成型：" + be.lastErrors());
        var tank = (io.github.muxue1230.mi.machines.logic.FluidTankLogic) be.logic();
        check(helper, tank.valves() == 1, "应统计到 1 个安全阀，实际 " + tank.valves());
        a.tank().fill(new TemperedFluid(MiFluids.HIGH_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(400),
                io.github.muxue1230.mi.api.unit.Units.bar(40), TemperedFluid.DEFAULT_PURITY), false);
        helper.succeedWhen(() -> {
            check(helper, a.tank().isEmpty(), "超压进料应被取走（入罐加泄放），进料口还剩 " + a.tank().amount());
            check(helper, be.machine().status() != io.github.muxue1230.mi.api.machine.MachineStatus.FAULT,
                    "超压不应再锁死储罐，实际 " + be.machine().reason().id());
            long inTank = tank.totalAmount() + b.tank().amount(); // 储罐会把罐里的往出料口送
            check(helper, tank.vented() == 600, "40 bar → 16 bar 应泄放 600 mB，实际 " + tank.vented());
            check(helper, inTank + tank.vented() == 1000, "入罐加泄放应等于进料 1000 mB，实际入罐 " + inTank);
            check(helper, b.tank().isEmpty() || b.tank().content().pressure() <= io.github.muxue1230.mi.api.unit.Units.bar(16),
                    "出罐的蒸汽压力不应超过耐压 16 bar");
        });
    }

    /** 储罐没装安全阀：40 bar 蒸汽（没超过爆破压强 64 bar）阻塞不取料，报超压。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void fluidTankWithoutValveBlocksOverpressure(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "fluid_tank", ctrl, f, new int[]{1});
        FluidPortBlockEntity a = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "储罐应当成型：" + be.lastErrors());
        a.tank().fill(new TemperedFluid(MiFluids.HIGH_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(400),
                io.github.muxue1230.mi.api.unit.Units.bar(40), TemperedFluid.DEFAULT_PURITY), false);
        helper.succeedWhen(() -> {
            check(helper, be.machine().reason().id().getPath().equals("overpressure"), "没装安全阀应报超压，实际 " + be.machine().reason().id());
            check(helper, a.tank().amount() == 1000, "超压进料不应入罐，进料口剩 " + a.tank().amount());
        });
    }

    /** 储罐没装安全阀：80 bar 超过爆破压强（耐压 16 bar × 4），爆缸，罐清空并锁定。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void fluidTankWithoutValveRuptures(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(4, 2, 1);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "fluid_tank", ctrl, f, new int[]{1});
        FluidPortBlockEntity a = place(helper, at(helper, ctrl, f, -1, 0, 0), MiLogistics.FLUID_INPUT_PORT.get(), FluidPortBlockEntity.class);
        place(helper, at(helper, ctrl, f, 1, 0, 0), MiLogistics.FLUID_OUTPUT_PORT.get(), FluidPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "储罐应当成型：" + be.lastErrors());
        var tank = (io.github.muxue1230.mi.machines.logic.FluidTankLogic) be.logic();
        a.tank().fill(new TemperedFluid(MiFluids.HIGH_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(400),
                io.github.muxue1230.mi.api.unit.Units.bar(80), TemperedFluid.DEFAULT_PURITY), false);
        helper.succeedWhen(() -> {
            check(helper, tank.ruptured(), "80 bar 超过爆破压强应爆缸");
            check(helper, tank.totalAmount() == 0, "爆缸后罐里应清空，实际 " + tank.totalAmount());
        });
    }

    /** 齿轮箱 ×4 把破碎机的负载扭矩放大到电动机的堵转扭矩以上：整条轴停转；换成 ×2 就转起来。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 600)
    public static void gearboxOverloadStallsMotor(GameTestHelper helper) {
        BlockPos ctrl = new BlockPos(5, 2, 2);
        Direction f = Direction.NORTH;
        ControllerBlockEntity be = build(helper, "jaw_crusher", ctrl, f, new int[0]);
        ItemPortBlockEntity in = place(helper, at(helper, ctrl, f, 0, 2, 1), MiLogistics.ITEM_INPUT_PORT.get(), ItemPortBlockEntity.class);
        ItemPortBlockEntity out = place(helper, at(helper, ctrl, f, 0, -1, 0), MiLogistics.ITEM_OUTPUT_PORT.get(), ItemPortBlockEntity.class);
        EnergyPortBlockEntity shaftPort = place(helper, at(helper, ctrl, f, -1, -1, 1), MiPower.SHAFT_PORT.get(), EnergyPortBlockEntity.class);
        check(helper, be.tryForm(null, true), "颚式破碎机应当成型：" + be.lastErrors());
        BlockPos near = at(helper, ctrl, f, -2, -1, 1);
        BlockPos box = at(helper, ctrl, f, -3, -1, 1);
        BlockPos far = at(helper, ctrl, f, -4, -1, 1);
        Direction outDir = Direction.fromDelta(near.getX() - box.getX(), near.getY() - box.getY(), near.getZ() - box.getZ());
        put(helper, near, line(MiPower.SHAFT.get(), outDir.getAxis()));
        put(helper, box, MiPower.GEARBOX.get().defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING, outDir));
        put(helper, far, line(MiPower.SHAFT.get(), outDir.getAxis()));
        put(helper, at(helper, ctrl, f, -5, -1, 1), MiPower.ELECTRIC_MOTOR.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, -5, -1, 2), MiPower.LV_CABLE.get().defaultBlockState());
        put(helper, at(helper, ctrl, f, -5, -1, 3), MiPower.CREATIVE_GENERATOR.get().defaultBlockState());
        var gearbox = (io.github.muxue1230.mi.machines.power.GearboxBlock.GearboxBlockEntity) helper.getLevel().getBlockEntity(box);
        gearbox.setRatio(4);
        in.setItem(0, new ItemStack(Items.RAW_IRON, 8));
        // 起转时齿轮箱里存的能量还能让破碎机走一小段，之后堵转
        int[] before = {-1};
        helper.runAfterDelay(200, () -> {
            check(helper, shaftPort.rpm() == 0,
                    "×4 时负载扭矩约 1640 N·m，超过电动机堵转扭矩 1592 N·m，轴口应为 0 rpm，实际 " + shaftPort.rpm());
            before[0] = out.count(s -> s.is(MiItems.CRUSHED_IRON_ORE.get()));
            StringBuilder trace = new StringBuilder();
            for (int t = 1; t < 60; t += 3) {
                helper.runAfterDelay(t, () -> trace.append(String.format(java.util.Locale.ROOT, "%.0f/%.0f/%d ", shaftPort.rpm(),
                        shaftPort.loadTorque(), out.count(s -> s.is(MiItems.CRUSHED_IRON_ORE.get())))));
            }
            helper.runAfterDelay(60, () -> {
                check(helper, out.count(s -> s.is(MiItems.CRUSHED_IRON_ORE.get())) == before[0], "堵转期间不应有产出 " + trace);
                gearbox.setRatio(2);
            });
        });
        helper.succeedWhen(() -> {
            check(helper, before[0] >= 0 && helper.getTick() > 260, "等待堵转检查");
            check(helper, out.count(s -> s.is(MiItems.CRUSHED_IRON_ORE.get())) > before[0], "换成 ×2 后应恢复破碎");
        });
    }

    // ---------------- S0：给衍生模组的接口（issue #1） ----------------

    /** 流体的压力与纯度随管道原样送达。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void pipeKeepsFluidPressureAndPurity(GameTestHelper helper) {
        FluidPortBlockEntity[] ports = new FluidPortBlockEntity[2];
        pipeRig(helper, MiLogistics.STEEL_FLUID_PIPE.get(), ports, new java.util.ArrayList<>());
        ports[1].tank().fill(new TemperedFluid(Fluids.WATER, 500, Temperature.ofCelsius(25), 500_000,
                io.github.muxue1230.mi.api.material.PurityGrade.HIGH), false);
        helper.succeedWhen(() -> {
            TemperedFluid got = ports[0].tank().content();
            check(helper, got.amount() == 500, "500 mB 应送达，实际 " + got.amount());
            // 纯度原样保留；压力经管阻下降（路线 #4），但不高于源头、不低于常压
            check(helper, got.purity() == io.github.muxue1230.mi.api.material.PurityGrade.HIGH, "纯度应保留，实际 " + got.purity());
            check(helper, got.pressure() <= 500_000 && got.pressure() >= io.github.muxue1230.mi.api.unit.Units.ATMOSPHERE_PA,
                    "压力应在常压到 5 bar 之间，实际 " + got.pressure() + " Pa");
        });
    }

    /** 路线 #7：库存预留两阶段事务。预留 → 提交取货（全有或全无）；外部取走后提交失败且不动库存；不能侵占他人预留。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void inventoryReservationTwoPhaseCommit(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos chestPos = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlock(chestPos, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(), 3);
        var chest = (net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(chestPos);
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        chest.setItem(5, new ItemStack(Items.IRON_INGOT, 36));
        var inv = io.github.muxue1230.mi.api.MiApi.inventory();
        ItemStack iron = new ItemStack(Items.IRON_INGOT);
        java.util.function.Supplier<Long> count = () -> inv.view(level, chestPos, null).count(st -> st.is(Items.IRON_INGOT));
        var OK = CS.COMMITTED;

        // 1) 跨两格的预留一次取齐
        var a = inv.reserve(level, chestPos, iron, 70, 100).orElseThrow();
        var ra = inv.commit(level, a.id(), null);
        check(helper, ra.status() == OK && ra.total() == 70, "提交应取出 70，实际 " + ra.status() + " " + ra.total());
        check(helper, count.get() == 30, "箱里应剩 30，实际 " + count.get());
        check(helper, inv.commit(level, a.id(), null).status() == CS.NOT_FOUND, "已提交的预留不能再提交");

        // 2) 预留后被外部取走：提交失败，不动库存，预留仍在
        var b = inv.reserve(level, chestPos, iron, 20, 100).orElseThrow();
        chest.setItem(5, ItemStack.EMPTY);
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 10));
        var rb = inv.commit(level, b.id(), null);
        check(helper, rb.status() == CS.SHORTAGE && rb.items().isEmpty(), "库存不足时应 SHORTAGE，实际 " + rb.status());
        check(helper, count.get() == 10, "失败的提交不能动库存");
        check(helper, inv.reservations(level, chestPos).size() == 1, "失败后预留应保留");
        check(helper, inv.release(level, b.id()), "可以放弃（释放）预留");

        // 3) 不能侵占别人的预留：库存 30，C 预留 20，D 预留 10 后外部再拿走 5 → D 提交失败，C 仍能提交
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 30));
        var c = inv.reserve(level, chestPos, iron, 20, 100).orElseThrow();
        var d = inv.reserve(level, chestPos, iron, 10, 100).orElseThrow();
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 25));
        check(helper, inv.commit(level, d.id(), null).status() == CS.SHORTAGE, "D 提交会侵占 C 的份额，应失败");
        check(helper, inv.commit(level, c.id(), null).status() == OK && count.get() == 5, "C 应能提交，剩 5");

        check(helper, inv.release(level, d.id()), "D 可以放弃");

        // 4) 到期的预留不能提交
        var e = inv.reserve(level, chestPos, iron, 5, 1).orElseThrow();
        helper.runAfterDelay(3, () -> {
            check(helper, inv.commit(level, e.id(), null).status() == CS.NOT_FOUND, "到期的预留应 NOT_FOUND");
            check(helper, count.get() == 5, "到期预留不取货");
            helper.succeed();
        });
    }

    private static final class CS {
        static final io.github.muxue1230.mi.api.inventory.CommitResult.Status COMMITTED = io.github.muxue1230.mi.api.inventory.CommitResult.Status.COMMITTED;
        static final io.github.muxue1230.mi.api.inventory.CommitResult.Status SHORTAGE = io.github.muxue1230.mi.api.inventory.CommitResult.Status.SHORTAGE;
        static final io.github.muxue1230.mi.api.inventory.CommitResult.Status NOT_FOUND = io.github.muxue1230.mi.api.inventory.CommitResult.Status.NOT_FOUND;
    }

    /** 库存读取、预留与到期释放；PLC 指令按预算跨扫描周期执行；存储条件注册；排队掉落合并满堆。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void s0InventoryPlcStorageAndQueuedDrops(GameTestHelper helper) {
        var level = helper.getLevel();
        BlockPos chestPos = helper.absolutePos(new BlockPos(1, 1, 1));
        level.setBlock(chestPos, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(), 3);
        var chest = (net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(chestPos);
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        chest.setItem(5, new ItemStack(Items.IRON_INGOT, 36));

        var inv = io.github.muxue1230.mi.api.MiApi.inventory();
        var view = inv.view(level, chestPos, null);
        check(helper, view.slots() == 27 && view.count(s -> s.is(Items.IRON_INGOT)) == 100, "箱子快照应有 27 格、100 铁锭");
        ItemStack iron = new ItemStack(Items.IRON_INGOT);
        var r = inv.reserve(level, chestPos, iron, 70, 20);
        check(helper, r.isPresent() && inv.available(level, chestPos, iron) == 30, "预留 70 后可用 30");
        check(helper, inv.reserve(level, chestPos, iron, 31, 20).isEmpty(), "超出可用量的预留应失败");

        // 一条外部指令：数铁锭，每次只扫 1 格（计费 1 单位），预算 10 → 27 格要 3 个周期
        var cmd = new io.github.muxue1230.mi.api.plc.PlcCommand() {
            final net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("mi_test", "count_iron");
            @Override public net.minecraft.resources.ResourceLocation id() { return id; }
            @Override public Status execute(io.github.muxue1230.mi.api.plc.PlcContext ctx, net.minecraft.nbt.CompoundTag args, net.minecraft.nbt.CompoundTag out) {
                var v = io.github.muxue1230.mi.api.MiApi.inventory().view(ctx.level(), net.minecraft.core.BlockPos.of(args.getLong("pos")), null);
                int slot = ctx.state().getInt("slot");
                long sum = ctx.state().getLong("sum");
                while (slot < v.slots()) {
                    if (!ctx.spend(io.github.muxue1230.mi.api.plc.PlcApi.inventoryCost(1))) {
                        ctx.state().putInt("slot", slot);
                        ctx.state().putLong("sum", sum);
                        return Status.PENDING;
                    }
                    ItemStack s = v.get(slot++);
                    if (s.is(Items.IRON_INGOT)) sum += s.getCount();
                }
                out.putLong("count", sum);
                return Status.DONE;
            }
        };
        var plc = io.github.muxue1230.mi.api.MiApi.plc();
        if (plc.command(cmd.id()).isEmpty()) plc.registerCommand(cmd);
        net.minecraft.nbt.CompoundTag args = new net.minecraft.nbt.CompoundTag();
        args.putLong("pos", chestPos.asLong());
        var run = new io.github.muxue1230.mi.core.api.PlcRunner(plc.command(cmd.id()).orElseThrow(), args);
        while (run.status() == io.github.muxue1230.mi.api.plc.PlcCommand.Status.PENDING && run.scans() < 10) run.scan(level, chestPos, 10);
        check(helper, run.status() == io.github.muxue1230.mi.api.plc.PlcCommand.Status.DONE && run.result().getLong("count") == 100,
                "PLC 指令应数出 100 铁锭");
        check(helper, run.scans() == 3, "27 格、每周期 10 单位：应跨 3 个扫描周期，实际 " + run.scans());
        check(helper, plc.scanPeriodTicks() == 10 && plc.budgetPerScan() == 1024, "PLC 默认参数：10 tick、1024 单位");

        // 存储条件：没装 MI: Storage 也能注册
        var storage = io.github.muxue1230.mi.api.MiApi.storage();
        var coldId = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("mi_test", "frozen");
        if (storage.condition(coldId).isEmpty()) storage.registerCondition(new io.github.muxue1230.mi.api.storage.StorageCondition() {
            @Override public net.minecraft.resources.ResourceLocation id() { return coldId; }
            @Override public boolean appliesTo(ItemStack stack) { return stack.is(Items.ICE); }
            @Override public boolean test(io.github.muxue1230.mi.api.storage.StorageEnvironment env, ItemStack stack) {
                return env.temperature() <= Temperature.ofCelsius(-18);
            }
        });
        var cold = storage.condition(coldId).orElseThrow();
        check(helper, !storage.installed(), "没装 MI: Storage");
        check(helper, cold.test(new io.github.muxue1230.mi.api.storage.StorageEnvironment(Temperature.ofCelsius(-20), 0.5, java.util.Set.of()), new ItemStack(Items.ICE)),
                "−20 °C 库房满足冷冻条件");

        // 排队掉落：200 圆石合并成 4 堆（64、64、64、8）
        var world = io.github.muxue1230.mi.multiblock.world.StructureWorlds.get(level);
        BlockPos dropAt = helper.absolutePos(new BlockPos(6, 2, 6));
        world.queueDrop(dropAt, new ItemStack(Items.COBBLESTONE, 150));
        world.queueDrop(dropAt, new ItemStack(Items.COBBLESTONE, 50));
        check(helper, world.queuedDrops() == 4, "200 圆石应合并成 4 堆，实际 " + world.queuedDrops());

        long expiresAt = r.get().expiresAt();
        helper.succeedWhen(() -> {
            check(helper, level.getGameTime() > expiresAt && inv.available(level, chestPos, iron) == 100, "预留到期后应自动释放");
            check(helper, world.queuedDrops() == 0, "掉落队列应在几 tick 内生成完");
            int dropped = 0;
            for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(dropAt).inflate(3))) {
                if (e.getItem().is(Items.COBBLESTONE)) dropped += e.getItem().getCount();
            }
            check(helper, dropped == 200, "应生成 200 圆石掉落物，实际 " + dropped);
        });
    }
}
