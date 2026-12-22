package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.api.machine.WearView;
import io.github.muxue1230.mi.api.material.PurityGrade;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiLine;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.line.LineStationLogic;
import io.github.muxue1230.mi.machines.logic.FacilityStorage;
import io.github.muxue1230.mi.machines.logic.ProcessMachineLogic;
import io.github.muxue1230.mi.machines.logic.ProductionLot;
import io.github.muxue1230.mi.machines.logic.ProductionQuality;
import io.github.muxue1230.mi.machines.power.EnergyPortBlockEntity;
import io.github.muxue1230.mi.machines.transport.AssemblyBenchBlock;
import io.github.muxue1230.mi.machines.world.GradedOreBlock;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import io.github.muxue1230.mi.process.ProcessRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.*;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.place;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** Run with -Pmi_test_physics_jar=<MI-P.jar>. The real add-on, recipes and ports are required. */
@GameTestHolder("mi_quality")
@PrefixGameTestTemplate(false)
public final class ProductionQualityGameTests {
    private ProductionQualityGameTests() {}

    /** Probe primary outputs of all loaded MI declarations, including the guide recipes for the rolling line.
     * Machine operation is checked separately below. Do not count guaranteed returns or by-products. */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void productionRecipeCoverage(GameTestHelper h) {
        int recipes = 0, solid = 0, melt = 0;
        var routes = new HashSet<ResourceLocation>();
        for (var holder : h.getLevel().getRecipeManager().getRecipes()) {
            if (!holder.id().getNamespace().equals("mi") || !(holder.value() instanceof ProcessRecipe r)) continue;
            recipes++;
            var lot = ProductionLot.begin(r.process());
            if (lot == null) continue;
            var products = new ArrayList<ItemStack>();
            for (var o : r.itemOutputs()) if (!o.byproduct()) products.add(o.stack().copy());
            var fluids = new ArrayList<TemperedFluid>();
            for (var o : r.fluidOutputs()) {
                if (!o.byproduct()) fluids.add(new TemperedFluid(o.fluid(), o.amount(), o.temperature(), o.pressure(), r.fluidPurity(o)));
            }
            var inspector = new ProductionQuality();
            inspector.outputs(lot, r, products, fluids);
            inspector.commit(lot);
            var tag = new CompoundTag();
            inspector.save(tag);
            if (tag.getCompound("production_quality").getLong("checked") == 0) continue;
            routes.add(r.process());
            if (products.isEmpty()) melt++;
            else solid++;
        }
        MiCore.LOGGER.info("QUALITY CHECK recipe coverage: {} declarations, {} processes, {} solid, {} melt",
                recipes, routes.size(), solid, melt);
        check(h, routes.size() >= 27 && solid >= 361 && melt >= 29, "工艺覆盖回退，见 QUALITY CHECK recipe coverage");
        h.succeed();
    }

    private static ItemStack feed(Item item, int count, PurityGrade purity, int band) {
        var s = new ItemStack(item, count);
        s.set(MiDataComponents.PURITY.get(), purity);
        s.set(MiDataComponents.WORKMANSHIP.get(), band);
        return s;
    }

    private static CompoundTag snapshot(GameTestHelper h, ControllerBlockEntity be) {
        var data = new CompoundTag();
        be.logic().save(data, h.getLevel().registryAccess());
        return data;
    }

    private static void inspect(GameTestHelper h, ControllerBlockEntity be, ItemPortBlockEntity out,
                                Item item, int count, int min, int max, String label) {
        int total = out.count(s -> s.is(item));
        check(h, total == count, label + " 产量 " + total + "/" + count + "，" + reason(be));
        check(h, out.count(s -> s.is(item) && s.has(MiDataComponents.WORKMANSHIP.get())) == total, label + " 漏检");
        int good = out.count(s -> s.is(item) && MiDataComponents.workmanship(s) > 0);
        var points = new CompoundTag();
        be.logic().writeDataPoints(new DataPointSink() {
            @Override public void put(String k, long v) { points.putLong(k, v); }
            @Override public void put(String k, double v) { points.putDouble(k, v); }
            @Override public void put(String k, boolean v) { points.putBoolean(k, v); }
            @Override public void put(String k, String v) { points.putString(k, v); }
        });
        check(h, points.getLong("quality_checked") == count && points.getLong("quality_accepted") == good
                && points.getLong("quality_second") == count - good && points.getDouble("quality_yield") == good * 100.0 / count,
                label + " 实物与控制器不一致 " + points);
        check(h, good >= min && good <= max, label + " 合格数 " + good + "/" + count + "，预期 " + min + ".." + max
                + "，" + points.getString("quality_cause"));
        var sync = io.github.muxue1230.mi.machines.gui.FacilitySync.build(be);
        var row = sync.getList("dp", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0);
        var details = row.getCompound("inspection");
        check(h, row.getString("k").equals("quality_yield") && details.getLong("checked") == count
                && details.getLong("accepted") == good, "设施界面丢失实际检验结果");
        if (label.startsWith("wire 120")) check(h, details.getString("adjustment").equals("SPEED"), "应提示调整转速");
        if (label.equals("dry milling")) check(h, details.getString("adjustment").equals("COOLING"), "应提示补充切削液");
        if (label.equals("hammer 5bar")) check(h, details.getString("adjustment").equals("PRESSURE"), "应提示检查供压");
        MiCore.LOGGER.info("QUALITY CHECK {}: {}/{} accepted, last grade {}, cause {}", label, good, count,
                points.getInt("quality_grade"), points.getString("quality_cause"));
    }

    private static void draw(GameTestHelper h, int rpm, PurityGrade purity, int band, int min, int max, boolean blocked) {
        BlockPos ctrl = new BlockPos(4, 2, 2);
        var be = build(h, "drawing_bench", ctrl, F, new int[0]);
        var drive = place(h, at(h, ctrl, F, 2, 0, 0), MiPower.SHAFT_PORT.get(), EnergyPortBlockEntity.class);
        form(h, be, "拉拔机");
        var fs = FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
        var out = fs.itemOut();
        Item wire = part("copper", "wire");
        fs.itemIn().setItem(0, feed(part("copper", "rod"), 4, purity, band));
        if (blocked) for (int i = 0; i < out.getContainerSize(); i++) out.setItem(i, new ItemStack(Items.STONE, 64));
        h.onEachTick(() -> drive.supply(16000, rpm));
        if (blocked) {
            h.runAfterDelay(130, () -> {
                var frozen = snapshot(h, be);
                var piece = frozen.getCompound("workpiece");
                check(h, frozen.getBoolean("finished") && piece.contains("masks") && piece.contains("rolls")
                        && frozen.getCompound("production_quality").getLong("checked") == 0, "堵料不得提前结算 " + frozen);
                be.logic().load(frozen, h.getLevel().registryAccess());
                h.runAfterDelay(35, () -> {
                    var replay = snapshot(h, be);
                    check(h, piece.equals(replay.getCompound("workpiece")) && replay.getLong("started") == 1,
                            "重载后不得重抽、重扣或重新取样");
                    for (int i = 0; i < out.getContainerSize(); i++) out.setItem(i, ItemStack.EMPTY);
                });
            });
        }
        h.succeedWhen(() -> {
            int total = out.count(s -> s.is(wire));
            check(h, total == 8, "应出 8 线，实际 " + total + "，" + reason(be));
            check(h, ((ProcessMachineLogic) be.logic()).wear("die").damage() == 4, "拉拔模应只磨损 4");
            for (var stack : out.items()) {
                if (!stack.is(wire)) continue;
                check(h, stack.getOrDefault(MiDataComponents.PURITY.get(), PurityGrade.CRUDE) == purity,
                        "拉拔不应改变化学纯度");
                var actual = MaterialCatalogue.effective(stack);
                var nominal = MaterialCatalogue.lookup(MiConstants.id("copper_wire"));
                check(h, actual.density() == nominal.density() && actual.solidusC() == nominal.solidusC(), "质量不改变材质");
                if (MiDataComponents.workmanship(stack) < 8) {
                    check(h, actual.strength() < nominal.strength() && actual.conductivity() < nominal.conductivity()
                            && actual.thermal() < nominal.thermal(), "降级线材实效属性没有变化");
                }
            }
            inspect(h, be, out, wire, 8, min, max, "wire " + rpm + "rpm " + purity + " feed=" + band);
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 700)
    public static void ratedDrawing(GameTestHelper h) { draw(h, 60, PurityGrade.HIGH, 8, 8, 8, false); }

    @GameTest(template = TEMPLATE, timeoutTicks = 700)
    public static void blockedDrawing(GameTestHelper h) { draw(h, 60, PurityGrade.CRUDE, 8, 6, 6, true); }

    @GameTest(template = TEMPLATE, timeoutTicks = 700)
    public static void overspeedDrawing(GameTestHelper h) { draw(h, 120, PurityGrade.CRUDE, 8, 4, 4, false); }

    @GameTest(template = TEMPLATE, timeoutTicks = 700)
    public static void secondGradeDrawing(GameTestHelper h) { draw(h, 60, PurityGrade.HIGH, 0, 6, 6, false); }

    private static void hammer(GameTestHelper h, long pressure, int min, int max) {
        var ctrl = new BlockPos(4, 2, 2);
        for (int x = 2; x <= 6; x++) for (int z = 0; z <= 6; z++) h.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        var be = build(h, "steam_hammer", ctrl, F, new int[0]);
        var in = itemIn(h, ctrl, -1, 0, 0);
        var steam = fluidIn(h, ctrl, 1, 0, 0);
        var out = itemOut(h, ctrl, 0, 0, 2);
        form(h, be, "蒸汽锤");
        in.setItem(0, new ItemStack(Items.IRON_INGOT, 8));
        steam.tank().fill(new TemperedFluid(MiFluids.LOW_PRESSURE_STEAM.get(), 1000, Temperature.ofCelsius(180)).withPressure(pressure), false);
        h.succeedWhen(() -> {
            check(h, steam.tank().amount() == 200, "蒸汽用量不守恒");
            inspect(h, be, out, part("iron", "plate"), 8, min, max, "hammer " + pressure / 100000 + "bar");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void hammerAtPressure(GameTestHelper h) { hammer(h, 1000000, 8, 8); }

    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void hammerStarved(GameTestHelper h) { hammer(h, 500000, 5, 5); }

    private static void milling(GameTestHelper h, boolean wet) {
        var ctrl = new BlockPos(4, 2, 1);
        var be = build(h, "machining_center", ctrl, F, new int[0]);
        var in = itemIn(h, ctrl, -2, 0, 0);
        var out = itemOut(h, ctrl, -1, 0, 0);
        var cf = fluidIn(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        put(h, at(h, ctrl, F, -1, 0, 1), MiBlocks.MILLING_MACHINE.get().defaultBlockState());
        form(h, be, "机加工中心");
        if (wet) cf.tank().fill(new TemperedFluid(MiFluids.CUTTING_FLUID.get(), 200, Temperature.AMBIENT), false);
        in.setItem(0, new ItemStack(part("steel", "plate"), 4));
        h.runAfterDelay(75, () -> {
            var data = snapshot(h, be);
            check(h, cf.tank().amount() == (wet ? 150 : 0), "一件工件只在开工时取一次切削液");
            be.logic().load(data, h.getLevel().registryAccess());
        });
        h.succeedWhen(() -> {
            check(h, cf.tank().isEmpty(), "切削液用量不守恒");
            var wear = ((WearView.Provider) be.logic()).wearParts().getFirst();
            check(h, wear.damage() == (wet ? 2 : 4), "应按实际湿切件数磨损 " + wear.damage());
            check(h, out.count(s -> s.is(part("steel", "scrap")) && s.has(MiDataComponents.WORKMANSHIP.get())) == 0,
                    "副产物不应计入质检");
            inspect(h, be, out, part("steel", "gear"), 8, wet ? 7 : 4, wet ? 7 : 4, wet ? "wet milling" : "dry milling");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void wetMilling(GameTestHelper h) { milling(h, true); }

    @GameTest(template = TEMPLATE, timeoutTicks = 1000)
    public static void dryMilling(GameTestHelper h) { milling(h, false); }

    @GameTest(template = TEMPLATE, timeoutTicks = 700)
    public static void threeStationAssembly(GameTestHelper h) {
        var a = new BlockPos(7, 2, 1);
        var b = new BlockPos(4, 2, 1);
        var c = new BlockPos(1, 2, 1);
        var sa = station(h, a, MiBlocks.SOLDERING_UNIT.get(), false, true);
        var sb = station(h, b, MiBlocks.SOLDERING_UNIT.get(), true, true);
        var sc = station(h, c, MiBlocks.TEST_BENCH.get(), true, false);
        var inA = itemIn(h, a, 0, 0, 2);
        var inB = itemIn(h, b, 0, 0, 2);
        var out = itemOut(h, c, 0, 0, 2);
        form(h, sa, "焊接工位");
        form(h, sb, "焊线工位");
        form(h, sc, "检测工位");
        inA.setItem(0, feed(MiItems.CIRCUIT_BOARD.get(), 2, PurityGrade.HIGH, 8));
        inA.setItem(1, feed(MiItems.ELECTRONIC_COMPONENT.get(), 4, PurityGrade.HIGH, 8));
        inA.setItem(2, feed(MiItems.ELECTRONIC_COMPONENT.get(), 4, PurityGrade.CRUDE, 0));
        inB.setItem(0, feed(part("copper", "wire"), 2, PurityGrade.HIGH, 8));
        inB.setItem(1, feed(part("copper", "wire"), 2, PurityGrade.CRUDE, 0));
        h.succeedWhen(() -> inspect(h, sc, out, MiItems.CONTROL_BOARD.get(), 2, 1, 1, "three-station assembly"));
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1800)
    public static void handBench(GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiTransport.HAND_ASSEMBLY_BENCH.get().defaultBlockState());
        var bench = (AssemblyBenchBlock.BenchBlockEntity) h.getLevel().getBlockEntity(pos);
        motorKit((slot, stack) -> bench.setItem(slot, feed(stack.getItem(), stack.getCount(), PurityGrade.HIGH, 0)), 1);
        h.succeedWhen(() -> {
            var motor = bench.getItem(9);
            check(h, motor.is(MiItems.MOTOR_ASSEMBLY.get()) && MiDataComponents.workmanship(motor) == 0, "次等部件不可洗成完好电机");
            MiCore.LOGGER.info("QUALITY CHECK bench: second grade motor retained");
        });
    }
    @GameTest(template = TEMPLATE, timeoutTicks = 950)
    public static void rollTwoHeats(GameTestHelper h) {
        var a = new BlockPos(7, 1, 1);
        var b = new BlockPos(4, 1, 1);
        var c = new BlockPos(1, 1, 1);
        var caster = build(h, "caster", a, F, new int[0]);
        var stand = build(h, "rolling_stand", b, F, new int[0]);
        var shear = build(h, "flying_shear", c, F, new int[0]);
        put(h, at(h, a, F, 1, 0, 0), MiLine.LINK_OUTPUT_PORT.get().defaultBlockState());
        var metal = fluidIn(h, a, 0, 1, 0);
        var water = fluidIn(h, a, 0, 0, 2);
        power(h, a, MiPower.LV_ENERGY_PORT.get(), 0, 2, 1, 0, 3, 1);
        put(h, at(h, b, F, -1, 0, 0), MiLine.LINK_INPUT_PORT.get().defaultBlockState());
        put(h, at(h, b, F, 1, 0, 0), MiLine.LINK_OUTPUT_PORT.get().defaultBlockState());
        power(h, b, MiPower.MV_ENERGY_PORT.get(), 0, 1, 0, 0, 1, -1);
        put(h, at(h, c, F, -1, 0, 0), MiLine.LINK_INPUT_PORT.get().defaultBlockState());
        var out = itemOut(h, c, 0, 1, 0);
        form(h, caster, "连铸机");
        form(h, stand, "轧机");
        form(h, shear, "飞剪");
        ((LineStationLogic) stand.logic()).setRoll("flat");
        water.fillExternal(new TemperedFluid(Fluids.WATER, 4000, Temperature.AMBIENT), false);
        metal.fillExternal(new TemperedFluid(molten("steel"), 144 * 8, Temperature.ofCelsius(1610)), false);
        var plate = part("steel", "plate");
        h.runAfterDelay(315, () -> {
            inspect(h, shear, out, plate, 8, 8, 8, "rolling 1610C");
            metal.fillExternal(new TemperedFluid(molten("steel"), 144 * 8, Temperature.ofCelsius(1840)), false);
        });
        h.succeedWhen(() -> {
            check(h, metal.tank().isEmpty(), "两炉钢水应全部轧制");
            inspect(h, shear, out, plate, 16, 8, 8, "rolling 1610C + overheated 1840C");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void temperingPreservesBothProperties(GameTestHelper h) {
        var ctrl = new BlockPos(4, 2, 2);
        var be = build(h, "heat_treatment_furnace", ctrl, F, new int[0]);
        var water = fluidIn(h, ctrl, -1, 0, 0);
        fluidOut(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 1, 1, 0, 2, 1);
        form(h, be, "热处理炉");
        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(870));
        water.tank().fill(new TemperedFluid(Fluids.WATER, 1000, Temperature.AMBIENT), false);
        var fs = FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
        fs.itemIn().setItem(0, feed(MiItems.HSS_TOOL.get(), 1, PurityGrade.CRUDE, 0));
        h.succeedWhen(() -> {
            var tool = fs.itemOut().getItem(0);
            check(h, tool.is(MiItems.HSS_TOOL.get()) && MiDataComponents.treatment(tool) == MiDataComponents.QUENCHED_TEMPERED,
                    "淬火回火标记应保留");
            check(h, MiDataComponents.lifeFactor(tool) == .75, "次品与淬火回火寿命应叠乘");
            var state = new io.github.muxue1230.mi.core.machine.WearState("tool", 100);
            state.repair(MiDataComponents.lifeFactor(tool));
            state.applyNormal(30);
            check(h, state.damage() == 40, "次品刀具回火后 30 件应磨 40");
            inspect(h, be, fs.itemOut(), MiItems.HSS_TOOL.get(), 1, 0, 0, "tempered damaged tool");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 850)
    public static void electrolysisPreservesExplicitPurity(GameTestHelper h) {
        var ctrl = new BlockPos(4, 2, 1);
        var be = build(h, "electrolysis_plant", ctrl, F, new int[]{2});
        var in = itemIn(h, ctrl, -2, 0, 0);
        var out = itemOut(h, ctrl, -1, 0, 0);
        var acid = fluidIn(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 1, 0, -1, 1, -1);
        form(h, be, "电解车间");
        in.setItem(0, feed(MiItems.COPPER_ANODE.get(), 2, PurityGrade.CRUDE, 0));
        acid.tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), 100, Temperature.ofCelsius(25)), false);
        h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(Items.COPPER_INGOT) && s.get(MiDataComponents.PURITY.get()) == PurityGrade.HIGH) == 2,
                    "电解配方指定的化学纯度不能被成品等级改写");
            check(h, acid.tank().amount() == 90, "电解酸耗 10 mB");
            inspect(h, be, out, Items.COPPER_INGOT, 2, 2, 2, "electrolysis");
        });
    }

    @GameTest(template = TEMPLATE)
    public static void handCrusher(GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiTransport.HAND_CRUSHER.get().defaultBlockState());
        var crusher = (io.github.muxue1230.mi.machines.transport.HandCrusherBlock.CrusherBlockEntity) h.getLevel().getBlockEntity(pos);
        crusher.insert(new ItemStack(Items.RAW_IRON, 2));
        for (int i = 0; i < 16; i++) crusher.crank(h.getLevel(), null);
        int graded = 0, byproduct = 0;
        for (var entity : h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(pos).inflate(2))) {
            var s = entity.getItem();
            if (!s.is(MiItems.CRUSHED_IRON_ORE.get())) continue;
            if (s.has(MiDataComponents.WORKMANSHIP.get())) graded += s.getCount();
            else byproduct += s.getCount();
        }
        check(h, graded == 2 && byproduct <= 2 && crusher.input().isEmpty(), "手摇仅质检主产物 " + graded + "/" + byproduct);
        MiCore.LOGGER.info("QUALITY CHECK hand crusher: two main outputs, byproducts separate");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void parallelReservationAndMelt(GameTestHelper h) {
        var ledger = new ProductionQuality();
        var wire = part("copper", "wire");
        var lots = new ArrayList<CompoundTag>();
        var outputs = new ArrayList<ItemStack>();
        for (int j = 0; j < 4; j++) {
            var lot = ProductionLot.begin(MiConstants.id("drawing"));
            check(h, lot != null, "需要 MI-P 质检处理器");
            lot.sample(new ItemStack(part("copper", "rod")), 1);
            lot.measure(60, 1, 1, 0, 1);
            var pair = new ArrayList<>(List.of(new ItemStack(wire, 2)));
            ledger.grade(lot, pair);
            var data = new CompoundTag();
            lot.save(data);
            check(h, data.getCompound("workpiece").getInt("position") == 2 * j, "堵塞的并行工件重复占用检验位置");
            lots.add(data);
            outputs.addAll(pair);
        }
        var saved = new CompoundTag();
        ledger.save(saved);
        check(h, saved.getCompound("production_quality").getLong("checked") == 0, "在制品不是成品");
        ledger = new ProductionQuality();
        ledger.load(saved);
        for (var data : lots.reversed()) {
            var lot = ProductionLot.load(data);
            ledger.commit(lot);
            ledger.commit(lot);
        }
        saved = new CompoundTag();
        ledger.save(saved);
        int good = outputs.stream().filter(s -> MiDataComponents.workmanship(s) > 0).mapToInt(ItemStack::getCount).sum();
        var stats = saved.getCompound("production_quality");
        check(h, stats.getLong("checked") == 8 && stats.getLong("accepted") == good && good == 6, "重载或乱序出料重复结算");
        var furnace = ProductionLot.begin(MiConstants.id("electric_arc_furnace"));
        furnace.sample(new ItemStack(part("steel", "scrap")), 1);
        furnace.measure(60, 1, .15, 1, 1);
        var heat = new TemperedFluid(molten("steel"), 576, Temperature.ofCelsius(1610));
        var fluids = new ArrayList<>(List.of(heat));
        ledger.melt(furnace, fluids);
        check(h, fluids.getFirst().equals(heat.withPurity(PurityGrade.CRUDE)), "劣质炉次只降纯度，不变金属量、温度、压力");
        MiCore.LOGGER.info("QUALITY CHECK four parallel reservations: {}/8, melt 576 mB retained", good);
        h.succeed();
    }
    @GameTest(template = TEMPLATE, timeoutTicks = 1500)
    public static void smelterAndCells(GameTestHelper h) {
        var ctrl = new BlockPos(4, 2, 1);
        var be = build(h, "copper_zinc_plant", ctrl, F, new int[]{2});
        var in = itemIn(h, ctrl, -2, 0, 0);
        var air = fluidIn(h, ctrl, -1, 0, 0);
        var out = itemOut(h, ctrl, 0, 0, 5);
        fluidOut(h, ctrl, 1, 0, 5);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), -1, 2, 0, -1, 3, 0);
        put(h, at(h, ctrl, F, 0, 1, 2), MiBlocks.CATALYST_BED.get().defaultBlockState());
        form(h, be, "铜锌冶炼厂");
        in.setItem(0, feed(MiItems.COPPER_CONCENTRATE.get(), 4, PurityGrade.CRUDE, 0));
        in.setItem(1, new ItemStack(MiItems.QUARTZ_SAND.get()));
        in.setItem(2, new ItemStack(Items.COAL));
        // Hold the acid stage until the two graded intermediates have been saved and restored.
        h.runAfterDelay(340, () -> {
            var data = snapshot(h, be);
            check(h, data.getCompound("bin").getInt("mi:copper_anode") == 2
                    && data.getCompound("furnace").getCompound("production_quality").getLong("checked") == 2,
                    "冶炼段漏检阳极板 " + data);
            check(h, data.getCompound("bin_grades").getIntArray("mi:copper_anode").length == 8, "料仓未保留等级");
            be.logic().load(data, h.getLevel().registryAccess());
            air.tank().fill(new TemperedFluid(MiFluids.COMPRESSED_AIR.get(), 250, Temperature.AMBIENT), false);
        });
        h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(Items.COPPER_INGOT) && s.get(MiDataComponents.PURITY.get()) == PurityGrade.HIGH) == 2,
                    "电解高纯铜锭应保留纯度 " + reason(be));
            check(h, snapshot(h, be).getCompound("bin_grades").isEmpty(), "电解后不应残留已消耗的中间品");
            inspect(h, be, out, Items.COPPER_INGOT, 2, 2, 2, "smelting + two electrolysis cells");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 2600)
    public static void crackingAndPolymerization(GameTestHelper h) {
        var ctrl = new BlockPos(4, 2, 1);
        var be = petro(h, ctrl, 1, 0, 1500, new ArrayList<>());
        var naphtha = (io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity)
                h.getLevel().getBlockEntity(at(h, ctrl, F, 1, 0, 0));
        naphtha.tank().fill(new TemperedFluid(MiFluids.NAPHTHA.get(), 3000, Temperature.AMBIENT), false);
        var in = (ItemPortBlockEntity) h.getLevel().getBlockEntity(at(h, ctrl, F, -1, 0, 0));
        in.setItem(1, feed(MiItems.POLYMERIZATION_CATALYST.get(), 1, PurityGrade.HIGH, 8));
        petroLogic(be).setTemperatures(20, 865);
        var out = FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl)).itemOut();
        h.succeedWhen(() -> {
            check(h, out.count(s -> s.is(MiItems.POLYMERIZATION_CATALYST.get()) && MiDataComponents.workmanship(s) != 8) == 0,
                    "回收的催化剂不能变成成品");
            inspect(h, be, out, MiItems.POLYETHYLENE.get(), 8, 8, 8, "cracking + polymerization");
        });
    }
    private static void mine(GameTestHelper h, int depositGrade, boolean worn, int expected) {
        var ctrl = new BlockPos(4, 3, 3);
        var rig = MiningGameTests.buildRig(h, ctrl, 2);
        var logic = rig.logic();
        if (worn) {
            var pick = logic.wearParts().getFirst();
            pick.applyNormal(pick.capacity() * 4 / 5);
        }
        var base = h.absolutePos(ctrl).below(2);
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            put(h, base.offset(x, 0, z), x == 0 && z == 0 ? Blocks.IRON_ORE.defaultBlockState()
                    : MiBlocks.MAGNETITE_ORE.get().defaultBlockState().setValue(GradedOreBlock.GRADE, depositGrade));
        }
        logic.writeControl("X0", -1);
        logic.writeControl("X1", 1);
        logic.writeControl("Z0", -1);
        logic.writeControl("Z1", 1);
        logic.writeControl("YMIN", base.getY());
        logic.writeControl("YMAX", base.getY());
        var out = rig.mainOut().getBlockPos().compareTo(rig.wasteOut().getBlockPos()) < 0 ? rig.mainOut() : rig.wasteOut();
        h.succeedWhen(() -> {
            check(h, logic.mined() == 9, "应采掘 8 格磁铁矿和 1 格原版铁矿 " + reason(rig.be()));
            int total = out.count(s -> s.is(MiItems.MAGNETITE.get()));
            check(h, total >= 8 && total <= (depositGrade == 2 ? 8 : 16), "应保留实际掉落量 " + total);
            check(h, out.count(s -> s.is(Items.RAW_IRON) && !s.has(MiDataComponents.WORKMANSHIP.get())) == 1,
                    "保留原版采掘掉落");
            int good = out.count(s -> s.is(MiItems.MAGNETITE.get()) && MiDataComponents.workmanship(s) == expected);
            int second = out.count(s -> s.is(MiItems.MAGNETITE.get()) && MiDataComponents.workmanship(s) == 0);
            check(h, good + second == total && good >= expected && second >= 8 - expected, "矿物分级有误 " + good + "/" + total);
            check(h, out.count(s -> s.is(MiItems.MAGNETITE.get()) && !s.has(MiDataComponents.PURITY.get())
                    && s.has(MiDataComponents.WORKMANSHIP.get())) == total, "原矿品位不能替代精炼纯度");
            var saved = snapshot(h, rig.be()).getCompound("production_quality");
            check(h, saved.getLong("checked") == 8 && saved.getLong("accepted") == expected, "每份掉落应验收一次 " + saved);
            MiCore.LOGGER.info("QUALITY CHECK mining grade {} pick {}% worn: {}/8 cuts, {} pieces",
                    depositGrade, worn ? 80 : 0, expected, total);
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 480)
    public static void newPickOnAverageSeam(GameTestHelper h) { mine(h, 2, false, 8); }

    @GameTest(template = TEMPLATE, timeoutTicks = 480)
    public static void wornPickOnAverageSeam(GameTestHelper h) { mine(h, 2, true, 2); }

    @GameTest(template = TEMPLATE, timeoutTicks = 480)
    public static void wornPickOnRichSeam(GameTestHelper h) { mine(h, 3, true, 5); }

    private static void wafers(GameTestHelper h, int filters, int expected) {
        var ctrl = new BlockPos(4, 1, 1);
        var be = build(h, "wafer_fab", ctrl, F, new int[]{filters});
        var in = itemIn(h, ctrl, -2, 0, 0);
        var out = itemOut(h, ctrl, -1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        for (int i = 0; i < filters; i++) put(h, at(h, ctrl, F, 0, 1, 2 + i), MiBlocks.HEPA_FILTER.get().defaultBlockState());
        form(h, be, "晶圆线");
        in.setItem(0, feed(MiItems.SILICON_BOULE.get(), 1, PurityGrade.ELECTRONIC, 8));
        in.setItem(1, new ItemStack(MiItems.DIAMOND_WIRE.get()));
        // The next, crude boule may arrive during slicing. It must not poison the admitted charge.
        h.runAfterDelay(95, () -> {
            check(h, in.getItem(0).isEmpty() && out.count(s -> !s.isEmpty()) == 0, "切片应已开始且尚未结束");
            in.setItem(0, new ItemStack(MiItems.SILICON_BOULE.get()));
        });
        h.succeedWhen(() -> {
            check(h, in.getItem(0).is(MiItems.SILICON_BOULE.get()) &&
                    !in.getItem(0).has(MiDataComponents.PURITY.get()), "下一批低纯度料应留在进料口");
            check(h, out.count(s -> s.is(MiItems.SILICON_WAFER.get()) &&
                    s.get(MiDataComponents.PURITY.get()) == PurityGrade.ELECTRONIC) == 8, "切片应保持电子级 " + reason(be));
            inspect(h, be, out, MiItems.SILICON_WAFER.get(), 8, expected, expected, "wafer filters=" + filters);
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 920)
    public static void waferAtMinimumCleanliness(GameTestHelper h) { wafers(h, 2, 4); }

    @GameTest(template = TEMPLATE, timeoutTicks = 920)
    public static void waferWithFilterReserve(GameTestHelper h) { wafers(h, 3, 8); }

    @GameTest(template = TEMPLATE, timeoutTicks = 800)
    public static void precisionBlades(GameTestHelper h) {
        var ctrl = new BlockPos(4, 1, 2);
        var be = build(h, "precision_casting", ctrl, F, new int[0]);
        var in = itemIn(h, ctrl, -1, 0, 0);
        var out = itemOut(h, ctrl, 1, 0, 0);
        var melt = fluidIn(h, ctrl, 0, 0, 2);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 1, 2, 0, 1, 3);
        form(h, be, "精密铸造炉");
        in.setItem(0, new ItemStack(MiItems.CERAMIC_SHELL.get()));
        melt.tank().fill(new TemperedFluid(molten("superalloy"), 288, Temperature.ofCelsius(1450)), false);
        h.succeedWhen(() -> {
            check(h, melt.tank().isEmpty(), "单锅需消耗 288 mB");
            inspect(h, be, out, MiItems.SUPERALLOY_TURBINE_BLADE.get(), 2, 2, 2, "precision blades 1450C");
        });
    }

    private static void smelt(GameTestHelper h, boolean worn) {
        var ctrl = new BlockPos(4, 1, 1);
        var be = build(h, "electric_arc_furnace", ctrl, F, new int[0]);
        var in = itemIn(h, ctrl, -2, 0, 0);
        var slag = itemOut(h, ctrl, -1, 0, 0);
        var out = fluidOut(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.MV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        form(h, be, "电弧炉");
        if (worn) ((ProcessMachineLogic) be.logic()).wear("electrodes").damageFraction(.9);
        in.setItem(0, new ItemStack(part("steel", "scrap"), 9));
        h.succeedWhen(() -> {
            var heat = out.tank().content();
            check(h, heat.fluid() == molten("steel") && heat.amount() == 1296, "九份废钢应全部出炉 " + reason(be));
            var stats = snapshot(h, be).getCompound("production_quality");
            check(h, stats.getLong("checked") == 1 && stats.getBoolean("melt") && stats.getLong("accepted") == (worn ? 0 : 1),
                    "单炉只允许一次熔体检验 " + stats);
            check(h, heat.purity() == (worn ? PurityGrade.CRUDE : PurityGrade.INDUSTRIAL), "电极状态未影响熔体");
            check(h, slag.count(s -> s.has(MiDataComponents.WORKMANSHIP.get())) == 0, "副产物应单独处理");
            MiCore.LOGGER.info("QUALITY CHECK electric furnace: {} mB, electrode wear {}%, {}",
                    heat.amount(), worn ? 90 : 0, heat.purity());
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1600)
    public static void newElectrodes(GameTestHelper h) { smelt(h, false); }

    @GameTest(template = TEMPLATE, timeoutTicks = 1600)
    public static void wornElectrodes(GameTestHelper h) { smelt(h, true); }

    @GameTest(template = TEMPLATE, timeoutTicks = 900)
    public static void jawCrusherDoesNotSampleIdleTime(GameTestHelper h) {
        var ctrl = new BlockPos(4, 2, 2);
        var be = build(h, "jaw_crusher", ctrl, F, new int[0]);
        var in = itemIn(h, ctrl, 0, 2, 1);
        var out = itemOut(h, ctrl, 0, -1, 0);
        place(h, at(h, ctrl, F, -1, -1, 1), MiPower.SHAFT_PORT.get(), EnergyPortBlockEntity.class);
        form(h, be, "颚式破碎机");
        in.setItem(0, new ItemStack(Items.RAW_IRON, 8));
        h.runAfterDelay(90, () -> {
            check(h, snapshot(h, be).getCompound("workpiece").getDouble("work") == 0, "停机不能累计低功率缺陷");
            put(h, at(h, ctrl, F, -2, -1, 1), MiPower.CREATIVE_MOTOR.get().defaultBlockState());
        });
        h.succeedWhen(() -> {
            check(h, ((ProcessMachineLogic) be.logic()).wear("jaw_plate").damage() == 8, "颚板应磨损 8");
            inspect(h, be, out, MiItems.CRUSHED_IRON_ORE.get(), 16, 1, 16, "jaw crusher after 90 idle ticks");
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 1200)
    public static void wornRollIsNotRepairedByRetempering(GameTestHelper h) {
        var ctrl = new BlockPos(4, 2, 2);
        var be = build(h, "heat_treatment_furnace", ctrl, F, new int[0]);
        var water = fluidIn(h, ctrl, -1, 0, 0);
        fluidOut(h, ctrl, 1, 0, 0);
        power(h, ctrl, MiPower.LV_ENERGY_PORT.get(), 0, 1, 1, 0, 2, 1);
        form(h, be, "热处理炉");
        ((ProcessMachineLogic) be.logic()).setTemperature(Temperature.ofCelsius(870));
        water.tank().fill(new TemperedFluid(Fluids.WATER, 1000, Temperature.AMBIENT), false);
        var fs = FacilityStorage.of(h.getLevel(), h.absolutePos(ctrl));
        var stock = feed(MiLine.FLAT_ROLL.get(), 1, PurityGrade.CRUDE, 0);
        stock.setDamageValue(stock.getMaxDamage() / 2);
        fs.itemIn().setItem(0, stock);
        h.succeedWhen(() -> {
            var roll = fs.itemOut().getItem(0);
            check(h, roll.is(MiLine.FLAT_ROLL.get()) && roll.getMaxDamage() == 1500
                    && roll.getDamageValue() == 750, "等级与磨损应独立保留 " + roll);
            inspect(h, be, fs.itemOut(), MiLine.FLAT_ROLL.get(), 1, 0, 0, "worn roll 750/1500");
        });
    }
}
