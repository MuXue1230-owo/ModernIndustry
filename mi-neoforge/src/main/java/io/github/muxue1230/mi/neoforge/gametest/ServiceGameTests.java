package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.logic.GasTurbineLogic;
import io.github.muxue1230.mi.machines.logic.SteamTurbineLogic;
import net.minecraft.nbt.CompoundTag;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.control.SensorBlock;
import io.github.muxue1230.mi.machines.power.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.*;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.*;

/** Runs with the real MI-P jar in the mi_quality suite. Every energy value is measured server-side. */
@GameTestHolder("mi_quality")
@PrefixGameTestTemplate(false)
public final class ServiceGameTests {
    private ServiceGameTests() {}

    private static ItemStack stock(String id, int grade) {
        var stack = new ItemStack(BuiltInRegistries.ITEM.get(MiConstants.id(id)));
        stack.set(MiDataComponents.WORKMANSHIP.get(), grade);
        return stack;
    }

    private static BlockPos pos(GameTestHelper h, int x, int z) {
        return h.absolutePos(new BlockPos(x, 2, z));
    }

    private static void near(GameTestHelper h, double expected, double actual, double tolerance, String field) {
        check(h, Math.abs(expected - actual) <= tolerance, field + " expected " + expected + ", got " + actual);
    }

    private static void fit(GameTestHelper h, ServiceEntity be, String name, int grade) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var spare = stock(name, grade);
        var pos = be.getBlockPos();
        spare.setCount(2);
        player.setItemInHand(InteractionHand.MAIN_HAND, spare);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        be.getBlockState().useItemOn(spare, h.getLevel(), player, InteractionHand.MAIN_HAND, hit);
        check(h, spare.getCount() == 1 && be.service().grade() == grade && be.service().stock().equals(MiConstants.id(name))
                && be.service().rating() != null, "refit failed " + name + " grade " + grade);
    }

    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> void tick(GameTestHelper h, T entity) {
        var ticker = entity.getBlockState().getTicker(h.getLevel(), (BlockEntityType<T>) entity.getType());
        check(h, ticker != null, "missing server ticker for " + entity.getBlockState());
        ticker.tick(h.getLevel(), entity.getBlockPos(), entity.getBlockState(), entity);
    }

    private static ItemStack craft(GameTestHelper h, int width, ItemStack... items) {
        var input = CraftingInput.of(width, items.length / width, List.of(items));
        var level = h.getLevel();
        return level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level)
                .map(holder -> holder.value().assemble(input, level.registryAccess())).orElse(ItemStack.EMPTY);
    }

    private static ServiceEntity placeItem(GameTestHelper h, ItemStack item, BlockPos pos) {
        put(h, pos.below(), Blocks.STONE.defaultBlockState());
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos.below()), Direction.UP, pos.below(), false);
        item.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        check(h, h.getLevel().getBlockEntity(pos) instanceof ServiceEntity, "BlockItem placement");
        return (ServiceEntity) h.getLevel().getBlockEntity(pos);
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void assembleAndRecoverWornConductor(GameTestHelper h) {
        var a = stock("aluminum_wire", 8);
        var b = stock("aluminum_wire", 3);
        var c = stock("copper_wire", 8);
        var i = stock("insulation", 8);
        var cable = craft(h, 3, i,i,i,a,b,a,i,i,i);
        check(h, cable.is(MiPower.LV_CABLE.get().asItem()) && cable.getCount() == 6 &&
                MiDataComponents.workmanship(cable) == 3, "graded cable assembly " + cable);
        check(h, craft(h, 3, i,i,i,a,c,a,i,i,i).isEmpty(), "mixed active stock accepted");
        var p = pos(h, 3, 4);
        var be = placeItem(h, cable, p);
        check(h, be.service().stock().equals(MiConstants.id("aluminum_wire")) && be.service().grade() == 3,
                "assembly metadata lost on placement");
        fit(h, be, "copper_wire", 5);
        long now = h.getLevel().getGameTime();
        be.service().work(now, .5, 16000, 16, 80);
        double life = be.service().remaining();
        check(h, life < 1 && life > 0, "wire work must cause finite wear");
        var registry = h.getLevel().registryAccess();
        var saved = be.saveWithFullMetadata(registry);
        fit(h, be, "steel_wire", 2);
        be.loadWithComponents(saved, registry);
        near(h, life, be.service().remaining(), 1e-12, "chunk wear");
        var drops = Block.getDrops(be.getBlockState(), h.getLevel(), p, be, null, new ItemStack(Items.DIAMOND_PICKAXE));
        check(h, drops.size() == 1 && drops.getFirst().has(MiDataComponents.SERVICE_STATE.get()), "loot state " + drops);
        var second = placeItem(h, drops.getFirst(), p.east(2));
        near(h, life, second.service().remaining(), 1e-12, "replaced wire wear");
        near(h, 16, second.service().storedHeat(now), 1e-9, "replaced wire heat");
        check(h, second.service().grade() == 5 && second.service().stock().equals(MiConstants.id("copper_wire")), "wire lot");
        var gui = new GuiWriter(registry);
        second.writeGui(gui);
        check(h, gui.build().toString().contains("mi.service.resistance"), "missing resistance in live panel");
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void bothGearboxRecipesRetainShaftCondition(GameTestHelper h) {
        var rod = stock("steel_rod", 5);
        var shaft = craft(h, 1, rod, rod, rod);
        check(h, shaft.is(MiPower.SHAFT.get().asItem()) && shaft.getCount() == 2, "steel shaft recipe");
        var worn = shaft.copyWithCount(1);
        var state = new CompoundTag();
        state.putDouble("damage", .625);
        state.putDouble("heat", 70);
        worn.set(MiDataComponents.SERVICE_STATE.get(), state);
        var iron = new ItemStack(Items.IRON_INGOT);
        int x = 2;
        for (var hub : List.of(new ItemStack(Items.IRON_BLOCK), stock("bronze_bushing", 2))) {
            var box = craft(h, 3, iron,shaft,iron,shaft,hub,shaft,iron,worn,iron);
            check(h, box.is(MiPower.GEARBOX.get().asItem()), "gearbox recipe with " + hub);
            var installed = placeItem(h, box, pos(h, x, 3)).service();
            check(h, installed.stock().equals(MiConstants.id("steel_gear")), "shaft metal lost");
            check(h, installed.grade() == (hub.is(Items.IRON_BLOCK) ? 5 : 2), "weakest batch lost");
            near(h, .375, installed.remaining(), 1e-9, "shaft wear lost during assembly");
            near(h, 0, installed.storedHeat(h.getLevel().getGameTime()), 0, "assembly duplicated heat");
            x += 3;
        }
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void realWireLossTracksLoad(GameTestHelper h) {
        var source = place(h, pos(h, 1, 4), MiPower.LV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        var wires = new ServiceEntity[4];
        for (int i = 0; i < 4; i++) wires[i] = place(h, pos(h, i + 2, 4), MiPower.LV_CABLE.get(), ServiceEntity.class);
        fit(h, wires[0], "copper_wire", 8);
        fit(h, wires[1], "copper_wire", 0);
        fit(h, wires[2], "aluminum_wire", 8);
        fit(h, wires[3], "steel_wire", 8);
        var spur = place(h, pos(h, 3, 5), MiPower.LV_CABLE.get(), ServiceEntity.class);
        fit(h, spur, "steel_wire", 0);
        var motor = place(h, pos(h, 6, 4), MiPower.ELECTRIC_MOTOR.get(), ElectricMotorBlock.MotorBlockEntity.class);
        long now = h.getLevel().getGameTime();
        double ac = 1 + wires.length / (double) LineNetworks.AC_LENGTH_SCALE;
        double expected = 0;
        for (var wire : wires) expected += 2500 * ac * wire.service().resistance(.0008, now);
        source.produce(32_000, 0);
        var net = LineNetworks.get(h.getLevel()).netAt(wires[0].getBlockPos());
        check(h, motor.endpoint(EnergyMedium.ELECTRIC).demand() == 0 && net.lastPower() == 20_000,
                "10 kJ accepted in 0.5 s, irrespective of 32 kJ offer");
        near(h, expected, net.lossWatts(), 1e-7, "network I²R");
        near(h, 10_000 + Math.ceil(expected / 2), 32_000 - source.available(), 0, "source debit");
        double joules = 0;
        for (var wire : wires) {
            var u = wire.service();
            near(h, 50, u.lastCurrent(now), 1e-7, "actual load current");
            joules += u.storedHeat(now);
            check(h, u.remaining() < 1 && u.rise(now) > 0, "live segment heat and wear");
        }
        near(h, expected / 2, joules, 1e-7, "heat balance");
        near(h, 2 * ac, wires[0].service().lastLoss(now), 1e-7, "nominal copper");
        check(h, wires[1].service().lastLoss(now) > 2 * ac && wires[2].service().lastLoss(now) > 2 * ac &&
                wires[3].service().lastLoss(now) > wires[2].service().lastLoss(now), "metal and grade distinction");
        check(h, wires[0].service().resistance(.0008, now) > .0008, "positive temperature coefficient");
        near(h, 0, spur.service().storedHeat(now), 0, "unloaded spur");
        near(h, 1, spur.service().remaining(), 0, "idle wear");
        MiCore.LOGGER.info("SERVICE CHECK 50 A / 20 kW copper8={} copper0={} aluminum8={} steel8={} total={} W source={} J",
                wires[0].service().lastLoss(now), wires[1].service().lastLoss(now), wires[2].service().lastLoss(now),
                wires[3].service().lastLoss(now), net.lossWatts(), 32_000 - source.available());
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void motorPerformanceWearAndRefit(GameTestHelper h) {
        var motors = new ElectricMotorBlock.MotorBlockEntity[3];
        long[] delivered = new long[3];
        long now = h.getLevel().getGameTime();
        for (int i = 0; i < motors.length; i++) {
            var m = motors[i] = place(h, pos(h, 2 + i * 2, 2), MiPower.ELECTRIC_MOTOR.get(), ElectricMotorBlock.MotorBlockEntity.class);
            fit(h, m, i == 2 ? "aluminum_wire" : "copper_wire", i == 1 ? 0 : 8);
            var input = m.endpoint(EnergyMedium.ELECTRIC);
            var output = m.endpoint(EnergyMedium.MECHANICAL);
            near(h, 10_000, input.accept(10_000, 0), 0, "electric input");
            for (int t = 0; t < 20; t++) tick(h, m);
            delivered[i] = output.available();
            double consumed = input.demand();
            near(h, consumed, delivered[i] + m.service().storedHeat(now), 1, "motor heat balance");
            check(h, m.service().remaining() < 1 && delivered[i] > 0, "operating winding");
        }
        var good = motors[0].service();
        var bad = motors[1].service();
        check(h, delivered[0] > delivered[1] && delivered[0] > delivered[2] &&
                good.remaining() > bad.remaining() && good.rise(now) < bad.rise(now), "winding effect");
        double life = good.remaining();
        tick(h, motors[0]);
        near(h, life, good.remaining(), 0, "idle motor wear");
        var output = motors[1].endpoint(EnergyMedium.MECHANICAL);
        var reg = h.getLevel().registryAccess();
        var save = motors[1].saveWithFullMetadata(reg);
        save.getCompound("service").putDouble("damage", 1);
        motors[1].loadWithComponents(save, reg);
        check(h, output.available() == 0 && output.maxTorque() == 0 &&
                motors[1].endpoint(EnergyMedium.ELECTRIC).demand() == 0, "worn winding must stop");
        double heat = bad.storedHeat(now);
        fit(h, motors[1], "copper_wire", 8);
        near(h, heat, bad.storedHeat(now), 1e-6, "refit must not discard heat");
        near(h, delivered[1], output.available(), 0, "refit preserves shaft buffer");
        near(h, 1, bad.remaining(), 0, "fresh winding");
        MiCore.LOGGER.info("SERVICE CHECK 20 motor ticks copper8={} copper0={} aluminum8={} J", delivered[0], delivered[1], delivered[2]);
        h.succeed();
    }

    private static GearboxBlock.GearboxBlockEntity gearbox(GameTestHelper h, BlockPos p) {
        put(h, p, MiPower.GEARBOX.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
        return (GearboxBlock.GearboxBlockEntity) h.getLevel().getBlockEntity(p);
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void gearsAndShaftLoad(GameTestHelper h) {
        var box = gearbox(h, pos(h, 4, 3));
        fit(h, box, "alloy_steel_gear", 8);
        var input = box.endpoint(EnergyMedium.MECHANICAL, Direction.WEST);
        var output = box.endpoint(EnergyMedium.MECHANICAL, Direction.EAST);
        var shaftPos = pos(h, 3, 3);
        put(h, shaftPos, line(MiPower.SHAFT.get(), Direction.Axis.X));
        var shaft = (ServiceEntity) h.getLevel().getBlockEntity(shaftPos);
        fit(h, shaft, "aluminum_rod", 0);
        var motor = pos(h, 2, 3);
        put(h, motor, MiPower.CREATIVE_MOTOR.get().defaultBlockState());
        output.onLoad(500);
        var networks = LineNetworks.get(h.getLevel());
        networks.pump(motor, EnergyMedium.MECHANICAL);
        near(h, 0, box.inputRpm(h.getLevel()), 0, "weak shaft stall");
        near(h, 1, shaft.service().remaining(), 0, "no wear without work");
        fit(h, shaft, "steel_rod", 8);
        networks.pump(motor, EnergyMedium.MECHANICAL);
        check(h, box.inputRpm(h.getLevel()) > 0 && output.available() > 0 &&
                networks.netAt(shaftPos).lossWatts() > 0, "steel shaft must drive real gearbox");
        check(h, shaft.service().remaining() < 1 && shaft.service().storedHeat(h.getLevel().getGameTime()) > 0,
                "shaft wear and frictional heating");
        long before = input.demand();
        double torque = output.maxTorque();
        double efficiency = box.readControl("EFFICIENCY");
        near(h, 970, output.extract(970), 0, "gearbox output");
        near(h, 1000, input.demand() - before, 0, "gearbox input");
        near(h, 30, box.service().storedHeat(h.getLevel().getGameTime()), 1e-7, "gearbox friction");
        check(h, box.service().remaining() < 1, "gearbox wear");
        fit(h, box, "brass_gear", 2);
        check(h, output.maxTorque() < torque && box.readControl("EFFICIENCY") < efficiency, "gear alloy and lot");
        MiCore.LOGGER.info("SERVICE CHECK gearbox torque alloy8={} brass2={} N m shaft friction={} W",
                torque, output.maxTorque(), networks.netAt(shaftPos).lossWatts());
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void heaterAndLiveFurnace(GameTestHelper h) {
        var ctrl = new BlockPos(4, 2, 3);
        var furnace = build(h, "brick_furnace", ctrl, F, new int[0]);
        var sink = place(h, at(h, ctrl, F, -1, 0, 0), MiPower.HEAT_PORT.get(), EnergyPortBlockEntity.class);
        form(h, furnace, "砖砌熔炉");
        var back = at(h, ctrl, F, -1, 0, -2);
        var heater = place(h, back, MiPower.ELECTRIC_HEATER.get(), HeaterBlock.HeaterBlockEntity.class);
        fit(h, heater, "steel_pipe", 8);
        var electric = heater.endpoint(EnergyMedium.ELECTRIC);
        near(h, 200_000, electric.accept(200_000, 0), 0, "heater supply");
        for (int i = 0; i < 20; i++) tick(h, heater);
        long now = h.getLevel().getGameTime();
        long before = heater.heat();
        near(h, 197_000, before, 1, "steel wall delivered heat");
        near(h, 200_000, before + heater.service().storedHeat(now), 1, "heat balance of heater");
        fit(h, heater, "stainless_steel_pipe", 0);
        check(h, heater.service().throughput(now) < 1 && heater.service().efficiency(1, now) < .985,
                "wall K, quality and thermal throughput");
        var pipePos = at(h, ctrl, F, -1, 0, -1);
        var pipe = place(h, pipePos, MiPower.HEAT_PIPE.get(), ServiceEntity.class);
        fit(h, pipe, "steel_pipe", 0);
        var networks = LineNetworks.get(h.getLevel());
        networks.pump(back, EnergyMedium.HEAT);
        long first = sink.buffer().stored();
        double loss = pipe.service().storedHeat(now);
        check(h, first > 0 && first < 100_000 && loss > 0, "graded pipe flow and jacket leakage");
        near(h, before, heater.heat() + first + loss, 1, "pipe balance");
        fit(h, pipe, "copper_pipe", 8);
        networks.pump(back, EnergyMedium.HEAT);
        long second = sink.buffer().stored() - first;
        check(h, second > first && heater.heat() < 10, "conductive pipe must transfer more heat " + first + " vs " + second);
        check(h, pipe.service().remaining() < 1, "pipe wear");
        MiCore.LOGGER.info("SERVICE CHECK electric heater in=200000 wall={} J steel0={} J copper8={} J sink={} J",
                before, first, second, sink.buffer().stored());
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void sensorAndFiniteHeatRecovery(GameTestHelper h) {
        var p = pos(h, 4, 4);
        var cable = place(h, p, MiPower.LV_CABLE.get(), ServiceEntity.class);
        fit(h, cable, "copper_wire", 8);
        var unit = cable.service();
        long now = h.getLevel().getGameTime();
        unit.work(now, .5, 16000, 3000, 80);
        put(h, p.west(), MiControl.TEMPERATURE_SENSOR.get().defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
        var sensor = (SensorBlock.SensorBlockEntity) h.getLevel().getBlockEntity(p.west());
        near(h, unit.temperature(now), sensor.read(), 1e-7, "thermocouple reading");
        var module = place(h, p.east(), MiPower.THERMOELECTRIC.get(), ThermoelectricBlock.ModuleBlockEntity.class);
        var other = place(h, p.north(), MiPower.THERMOELECTRIC.get(), ThermoelectricBlock.ModuleBlockEntity.class);
        double start = unit.storedHeat(now);
        for (int i = 0; i < 30; i++) {
            tick(h, module);
            tick(h, other);
        }
        long recovered = module.stored() + other.stored();
        double extracted = start - unit.storedHeat(now);
        check(h, recovered > 0 && recovered <= extracted * ThermoelectricBlock.EFFICIENCY, "finite waste heat");
        near(h, extracted * ThermoelectricBlock.EFFICIENCY, recovered, 2, "two thermoelectric sinks");
        check(h, unit.temperature(now + 1200) < sensor.read(), "passive cooling");
        put(h, p, Blocks.AIR.defaultBlockState());
        tick(h, module);
        near(h, 0, module.power(), 0, "removed cable still generating");
        MiCore.LOGGER.info("SERVICE CHECK waste heat drawn={} J thermoelectric={} J", extracted, recovered);
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void blockedBranchAndThermalReset(GameTestHelper h) {
        var source = place(h, pos(h, 1, 4), MiPower.LV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        var p = pos(h, 2, 4);
        var main = place(h, p, MiPower.LV_CABLE.get(), ServiceEntity.class);
        var branch = place(h, p.south(), MiPower.LV_CABLE.get(), ServiceEntity.class);
        fit(h, main, "copper_wire", 8);
        fit(h, branch, "copper_wire", 8);
        var left = place(h, p.east(), MiPower.ELECTRIC_MOTOR.get(), ElectricMotorBlock.MotorBlockEntity.class);
        var right = place(h, p.south(2), MiPower.ELECTRIC_MOTOR.get(), ElectricMotorBlock.MotorBlockEntity.class);
        var unit = branch.service();
        long now = h.getLevel().getGameTime();
        unit.work(now, 1, 32_000, unit.rating().limit() * 1.55 * unit.rating().capacity(), 80);
        check(h, unit.tripped(now) && !unit.tripped(now + 20_000), "thermal hysteresis");
        source.produce(32_000, 0);
        check(h, left.endpoint(EnergyMedium.ELECTRIC).demand() == 0 && right.endpoint(EnergyMedium.ELECTRIC).demand() == 10_000,
                "thermal isolation must leave other branches live");
        branch.takeHeat(Double.MAX_VALUE);
        check(h, !unit.tripped(now), "cooled part should reset");
        var networks = LineNetworks.get(h.getLevel());
        h.runAfterDelay(12, () -> {
            networks.pump(source.getBlockPos(), EnergyMedium.ELECTRIC);
            check(h, right.endpoint(EnergyMedium.ELECTRIC).demand() < 10_000, "automatic reconnection");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void steamTurbineWholeStackMaintenance(GameTestHelper h) {
        var ctrl = new BlockPos(4, 1, 1);
        var be = build(h, "steam_turbine", ctrl, F, new int[]{1});
        fluidIn(h, ctrl, -1, 0, 0);
        fluidIn(h, ctrl, 1, 0, 0);
        place(h, at(h, ctrl, F, -1, 0, 4), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        fluidOut(h, ctrl, 1, 0, 4);
        form(h, be, "汽轮机");
        var logic = (SteamTurbineLogic) be.logic();
        double original = logic.efficiency(1);
        logic.blades().damageFraction(1);
        var blades = stock("turbine_blade", 0);
        blades.setCount(4);
        check(h, be.useItem(h.makeMockPlayer(GameType.SURVIVAL), blades) && blades.isEmpty(), "swap exactly four blades");
        var regs = h.getLevel().registryAccess();
        logic.tickWhenStopped(be.context(), 1200);
        var mid = new CompoundTag();
        logic.save(mid, regs);
        check(h, logic.blades().isWornOut() && mid.getCompound("maintenance").contains("new_stack"), "pending blade sample");
        logic.load(mid, regs);
        logic.tickWhenStopped(be.context(), 1200);
        double reduced = logic.efficiency(1);
        check(h, logic.blades().remaining() == 1 && logic.blades().lifeFactor() < .5 &&
                reduced < original && logic.rotorFactor() < 1, "blade efficiency, flow and lifetime");
        var repaired = new CompoundTag();
        logic.save(repaired, regs);
        logic.load(repaired, regs);
        near(h, reduced, logic.efficiency(1), 1e-9, "installed blade calibration reload");
        MiCore.LOGGER.info("SERVICE CHECK steam turbine grade0 efficiency={} nominal={} life={}",
                reduced, original, logic.blades().lifeFactor());
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 250)
    public static void gasTurbineGeneratesWithInstalledCoils(GameTestHelper h) {
        var ctrl = new BlockPos(4, 1, 1);
        var be = build(h, "gas_turbine", ctrl, F, new int[]{1});
        var fuel = fluidIn(h, ctrl, -1, 0, 0);
        fluidOut(h, ctrl, 1, 0, 0);
        var port = place(h, at(h, ctrl, F, -1, 0, 4), MiPower.MV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        form(h, be, "燃气轮机");
        var logic = (GasTurbineLogic) be.logic();
        var generator = logic.sync().generator();
        generator.damageFraction(.5);
        var coils = stock("copper_coil", 0);
        coils.setCount(8);
        check(h, be.useItem(h.makeMockPlayer(GameType.SURVIVAL), coils) && coils.isEmpty(), "swap exactly eight coils");
        logic.tickWhenStopped(be.context(), 2400);
        check(h, generator.remaining() == 1 && generator.lifeFactor() < .5, "coil life");
        var saved = new CompoundTag();
        logic.save(saved, h.getLevel().registryAccess());
        logic.load(saved, h.getLevel().registryAccess());
        check(h, saved.contains("fitted_coils"), "coil save");
        fuel.tank().fill(new TemperedFluid(MiFluids.NATURAL_GAS.get(), 4000, Temperature.ofCelsius(25)), false);
        h.onEachTick(() -> port.draw(Long.MAX_VALUE));
        h.succeedWhen(() -> {
            check(h, logic.power() > 240_000 && logic.power() < 279_000 && generator.remaining() < 1,
                    "graded generator should derate under load, power " + logic.power() + ", status " + reason(be));
            MiCore.LOGGER.info("SERVICE CHECK gas turbine grade0 coils rated={} W actual={} W life={}",
                    logic.ratedPower(), logic.power(), generator.lifeFactor());
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void parallelConductorsAndBlockedLoad(GameTestHelper h) {
        var src = place(h, pos(h, 1, 3), MiPower.LV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        var left = place(h, pos(h, 2, 3), MiPower.LV_CABLE.get(), ServiceEntity.class);
        place(h, pos(h, 5, 3), MiPower.LV_CABLE.get(), ServiceEntity.class);
        ServiceEntity upper = null, lower = null;
        for (int x = 2; x <= 5; x++) {
            upper = place(h, pos(h, x, 2), MiPower.LV_CABLE.get(), ServiceEntity.class);
            lower = place(h, pos(h, x, 4), MiPower.LV_CABLE.get(), ServiceEntity.class);
            fit(h, upper, "copper_wire", 8);
            fit(h, lower, "steel_wire", 8);
        }
        var motor = place(h, pos(h, 6, 3), MiPower.ELECTRIC_MOTOR.get(), ElectricMotorBlock.MotorBlockEntity.class);
        long now = h.getLevel().getGameTime();
        double first = .0008 + 4 * upper.service().resistance(.0008, now);
        double second = .0008 + 4 * lower.service().resistance(.0008, now);
        src.produce(32_000, 0);
        near(h, 0, motor.endpoint(EnergyMedium.ELECTRIC).demand(), 0, "motor buffer");
        double copper = upper.service().lastCurrent(now), steel = lower.service().lastCurrent(now);
        near(h, 50, copper + steel, 1e-7, "KCL");
        near(h, first * copper, second * steel, 1e-7, "KVL");
        check(h, copper > steel && steel > 0, "parallel allocation by material");
        var nets = LineNetworks.get(h.getLevel());
        double previous = lower.service().storedHeat(now);
        long energy = src.available();
        nets.invalidate(left.getBlockPos());
        nets.pump(src.getBlockPos(), EnergyMedium.ELECTRIC);
        near(h, energy, src.available(), 0, "blocked battery");
        near(h, 0, nets.netAt(left.getBlockPos()).lossWatts(), 0, "full motor has no load");
        near(h, previous, lower.service().storedHeat(now), 0, "empty transfer did not warm the branch");
        MiCore.LOGGER.info("SERVICE CHECK parallel conductors copper={} A steel={} A", copper, steel);
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void gradedStorageAndComponentCatalogue(GameTestHelper h) {
        var source = place(h, pos(h, 1, 3), MiPower.LV_ENERGY_OUTPUT_PORT.get(), EnergyPortBlockEntity.class);
        var cable = place(h, pos(h, 2, 3), MiPower.LV_CABLE.get(), ServiceEntity.class);
        var motor = place(h, pos(h, 3, 3), MiPower.ELECTRIC_MOTOR.get(), ElectricMotorBlock.MotorBlockEntity.class);
        var storage = place(h, pos(h, 2, 4), MiPower.LV_SUPERCAPACITOR.get(), EnergyStorageBlock.StorageBlockEntity.class);
        fit(h, cable, "copper_wire", 4);
        source.produce(32_000, 0);
        near(h, 0, motor.endpoint(EnergyMedium.ELECTRIC).demand(), 0, "load first");
        check(h, storage.stored() > 0 && storage.stored() <= 6000, "only charge with excess power");
        near(h, 16_000, LineNetworks.get(h.getLevel()).netAt(cable.getBlockPos()).lastPower() / 2.0, 0, "circuit limit");
        int checked = 0;
        for (var block : List.of(MiPower.LV_CABLE.get(), MiPower.MV_CABLE.get(), MiPower.HV_CABLE.get(),
                MiPower.EHV_CABLE.get(), MiPower.UHV_CABLE.get(), MiPower.SHAFT.get(), MiPower.HEAT_PIPE.get(),
                MiPower.ELECTRIC_MOTOR.get(), MiPower.GEARBOX.get(), MiPower.ELECTRIC_HEATER.get(), MiPower.COMBUSTION_HEATER.get())) {
            var design = ServiceProfile.design(block);
            int matches = 0;
            for (var item : BuiltInRegistries.ITEM.getTagOrEmpty(design.parts())) {
                var stack = new ItemStack(item.value());
                check(h, design.accepts(stack), "rejected advertised spare " + stack);
                var id = BuiltInRegistries.ITEM.getKey(item.value());
                double previous = 0;
                for (int grade = 0; grade <= 8; grade++) {
                    var profile = design.rating(id, grade, 0);
                    check(h, profile != null && profile.lifeJ() > previous, "invalid calibration " + id + " at grade " + grade);
                    previous = profile.lifeJ();
                }
                matches++;
            }
            check(h, matches >= 2, "no material choice for " + block);
            checked += matches;
        }
        check(h, ServiceProfile.design(MiPower.SUPERCONDUCTING_CABLE.get()) == null
                && MiPower.SUPERCONDUCTING_CABLE.get().ohmPerBlock() == 0, "superconductor must remain lossless");
        MiCore.LOGGER.info("SERVICE CHECK calibrated {} part and device combinations at all nine grades", checked);
        h.succeed();
    }
}
