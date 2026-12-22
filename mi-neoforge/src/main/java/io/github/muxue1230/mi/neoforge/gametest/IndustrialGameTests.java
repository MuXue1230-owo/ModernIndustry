package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.api.unit.Units;
import io.github.muxue1230.mi.logistics.port.FluidPortBlockEntity;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiBlocks;
import io.github.muxue1230.mi.machines.MiFluids;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.logic.ProcessMachineLogic;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.*;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;
import static io.github.muxue1230.mi.neoforge.gametest.ResearchGameTests.dossier;

/** Exercise automatic selection with competing vanilla MI recipes, plus the old pinned index. */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class IndustrialGameTests {
    // Keep full production runs in one batch. Adding them to the shared default batch
    // changes the layout and lifetime of unrelated power and input fixtures.
    static final String BATCH = "industrial_research";

    private IndustrialGameTests() {}

    @net.minecraft.gametest.framework.AfterBatch(batch = BATCH)
    public static void releaseFixtures(net.minecraft.server.level.ServerLevel level) {
        MultiblockGameTests.releaseFixtures(level);
    }

    private record Line(ControllerBlockEntity be, ItemPortBlockEntity in, ItemPortBlockEntity out,
                        FluidPortBlockEntity tank) {}

    private static ItemStack stack(String id, int count) {
        return new ItemStack(BuiltInRegistries.ITEM.get(MiConstants.id(id)), count);
    }

    private static Line reactor(GameTestHelper h, boolean polymer) {
        var p = new BlockPos(4, 2, 1);
        var be = build(h, "chemical_reactor", p, F, new int[0]);
        var in = itemIn(h, p, -1, 0, 0);
        var tank = fluidIn(h, p, 1, 0, 0);
        var out = itemOut(h, p, -1, 1, 1);
        power(h, p, MiPower.LV_ENERGY_PORT.get(), 0, 0, 2, 0, 0, 3);
        put(h, at(h, p, F, 0, 0, 1), (polymer ? MiBlocks.AGITATOR : MiBlocks.HEATING_JACKET).get().defaultBlockState());
        if (polymer) put(h, at(h, p, F, 0, 1, 1), MiBlocks.COOLING_COIL.get().defaultBlockState());
        form(h, be, "chemical reactor");
        return new Line(be, in, out, tank);
    }

    private static Line foundry(GameTestHelper h) {
        var p = new BlockPos(4, 1, 2);
        var be = build(h, "precision_casting", p, F, new int[0]);
        var in = itemIn(h, p, -1, 0, 0);
        var out = itemOut(h, p, 1, 0, 0);
        var melt = fluidIn(h, p, 0, 0, 2);
        power(h, p, MiPower.LV_ENERGY_PORT.get(), 0, 1, 2, 0, 1, 3);
        form(h, be, "precision casting");
        melt.tank().fill(new TemperedFluid(molten("superalloy"), 576, Temperature.ofCelsius(1450)), false);
        return new Line(be, in, out, melt);
    }

    private static void checkBatch(GameTestHelper h, Line line, String topic, String product, int count, int ticks) {
        var logic = (ProcessMachineLogic) line.be.logic();
        long start = h.getLevel().getGameTime();
        var result = stack(product, 1).getItem();
        var slag = stack("slag", 1).getItem();
        line.in.setItem(3, dossier(topic));
        h.succeedWhen(() -> {
            long elapsed = h.getLevel().getGameTime() - start;
            check(h, line.out.count(s -> s.is(result)) == count
                            && logic.batchesDone() == 1 && ItemStack.matches(line.in.getItem(3), dossier(topic))
                            && line.in.count(s -> !s.isEmpty()) == 1 && (line.tank == null || line.tank.tank().isEmpty()),
                    topic + " output " + line.out.getItem(0) + " " + reason(line.be) + " batches " + logic.batchesDone());
            check(h, elapsed >= ticks - 10 && elapsed <= ticks + 40, topic + " duration " + elapsed);
            if (topic.startsWith("dust_recovery"))
                check(h, line.out.count(s -> s.is(slag)) == 2, "Missing slag");
            System.out.println("[mi-industry] " + topic + " ticks=" + elapsed + " out=" + count);
        });
    }

    private static void cast(GameTestHelper h, String route, int shells, int ticks) {
        var line = foundry(h);
        line.in.setItem(0, new ItemStack(MiItems.CERAMIC_SHELL.get(), shells));
        checkBatch(h, line, "blade_casting" + route, "superalloy_turbine_blade", 4, ticks);
    }

    private static void polymer(GameTestHelper h, String route, int volume, int ticks) {
        var line = reactor(h, true);
        line.in.setItem(0, new ItemStack(MiItems.POLYMERIZATION_CATALYST.get()));
        line.tank.tank().fill(new TemperedFluid(MiFluids.BUTADIENE.get(), volume, Temperature.ofCelsius(40),
                Units.bar(12), TemperedFluid.DEFAULT_PURITY), false);
        checkBatch(h, line, "rubber_reactor" + route, "synthetic_rubber", 12, ticks);
    }

    private static void recover(GameTestHelper h, String route, int volume, int ticks) {
        var line = reactor(h, false);
        line.in.setItem(0, new ItemStack(MiItems.EAF_DUST.get(), 8));
        line.tank.tank().fill(new TemperedFluid(MiFluids.SULFURIC_ACID.get(), volume, Temperature.ofCelsius(25)), false);
        checkBatch(h, line, "dust_recovery" + route, "zinc_dust", 4, ticks);
    }

    private static void wire(GameTestHelper h, String route, int copper, int count, int ticks) {
        var p = new BlockPos(4, 1, 2);
        var be = build(h, "electric_arc_furnace", p, F, new int[0]);
        var in = itemIn(h, p, -2, 0, 0);
        var out = itemOut(h, p, -1, 0, 0);
        power(h, p, MiPower.HV_ENERGY_PORT.get(), 2, 0, 0, 2, 0, -1);
        form(h, be, "arc furnace");
        in.setItem(0, new ItemStack(MiItems.TITANIUM_SPONGE.get(), count / 2));
        in.setItem(1, new ItemStack(part("tin", "ingot"), count / 4));
        in.setItem(2, new ItemStack(Items.COPPER_INGOT, copper));
        checkBatch(h, new Line(be, in, out, null), "wire_stabilization" + route, "superconducting_wire", count, ticks);
    }

    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 800)
    public static void castingStandard(GameTestHelper h) { cast(h, "", 2, 720); }
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 880)
    public static void castingEconomy(GameTestHelper h) { cast(h, "_eco", 1, 800); }
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 640)
    public static void castingFast(GameTestHelper h) { cast(h, "_fast", 2, 560); }

    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 800)
    public static void rubberStandard(GameTestHelper h) { polymer(h, "", 1000, 720); }
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 880)
    public static void rubberEconomy(GameTestHelper h) { polymer(h, "_eco", 900, 800); }
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 640)
    public static void rubberFast(GameTestHelper h) { polymer(h, "_fast", 1000, 560); }

    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 440)
    public static void recoveryStandard(GameTestHelper h) { recover(h, "", 450, 360); }
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 480)
    public static void recoveryEconomy(GameTestHelper h) { recover(h, "_eco", 350, 400); }
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 360)
    public static void recoveryFast(GameTestHelper h) { recover(h, "_fast", 500, 280); }

    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 1160)
    public static void wireStandard(GameTestHelper h) { wire(h, "", 2, 8, 1080); }
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 2480)
    public static void wireEconomy(GameTestHelper h) { wire(h, "_eco", 3, 16, 2400); }
    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 920)
    public static void wireFast(GameTestHelper h) { wire(h, "_fast", 2, 8, 840); }

    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 480)
    public static void existingCastingPinSurvivesReloadWithANewDossier(GameTestHelper h) {
        var line = foundry(h);
        var logic = (ProcessMachineLogic) line.be.logic();
        var old = new CompoundTag();
        old.putInt("pinned_recipe", 1); // 0.6.0 superalloy_turbine_blade
        logic.load(old, h.getLevel().registryAccess());
        logic.setQuota(1);
        line.in.setItem(0, new ItemStack(MiItems.CERAMIC_SHELL.get(), 2));
        line.in.setItem(1, dossier("blade_casting_fast"));
        h.runAfterDelay(150, () -> {
            var progress = new CompoundTag();
            logic.save(progress, h.getLevel().registryAccess());
            check(h, "mi:precision_casting/superalloy_turbine_blade".equals(progress.getCompound("progress").getString("recipe"))
                    && progress.getInt("batches") == 1, "Wrong pinned job during reload");
            logic.load(progress, h.getLevel().registryAccess());
        });
        h.succeedWhen(() -> check(h, logic.selectedRecipe() == 1 && line.tank.tank().amount() == 288
                && line.in.getItem(0).getCount() == 1 && ItemStack.matches(line.in.getItem(1), dossier("blade_casting_fast"))
                && line.out.count(s -> s.is(MiItems.SUPERALLOY_TURBINE_BLADE.get())) == 2, "Changed original recipe #1"));
    }

    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 520)
    public static void coatingRequiresBothExactDossiersAndKeepsThem(GameTestHelper h) {
        var line = reactor(h, false);
        var in = line.in;
        in.setItem(0, new ItemStack(part("steel", "plate"), 8));
        in.setItem(1, stack("zinc_dust", 1));
        in.setItem(2, dossier("blade_casting_eco"));
        h.runAfterDelay(40, () -> {
            check(h, in.getItem(0).getCount() == 8, "Missing recovery dossier");
            in.setItem(3, dossier("dust_recovery"));
        });
        h.runAfterDelay(80, () -> {
            check(h, in.getItem(0).getCount() == 8, "Wrong recovery dossier");
            in.setItem(3, dossier("dust_recovery_fast"));
            in.removeItem(2, 1);
        });
        h.runAfterDelay(120, () -> {
            check(h, in.getItem(0).getCount() == 8 && !in.getItem(1).isEmpty(), "Missing casting dossier");
            in.setItem(2, dossier("blade_casting_eco"));
        });
        h.succeedWhen(() -> check(h, line.out.count(s -> s.is(MiItems.GALVANIZED_STEEL_PLATE.get())) == 8
                && in.getItem(0).isEmpty() && in.getItem(1).isEmpty()
                && ItemStack.matches(in.getItem(2), dossier("blade_casting_eco"))
                && ItemStack.matches(in.getItem(3), dossier("dust_recovery_fast")), "Powder coating " + reason(line.be)));
    }

    @GameTest(template = TEMPLATE, batch = BATCH, timeoutTicks = 550)
    public static void cableLineRequiresBothDossiersAtTheHead(GameTestHelper h) {
        var a = new BlockPos(7, 2, 1);
        var b = new BlockPos(4, 2, 1);
        var c = new BlockPos(1, 2, 1);
        var first = station(h, a, MiBlocks.ASSEMBLY_ROBOT.get(), false, true);
        var second = station(h, b, MiBlocks.ASSEMBLY_ROBOT.get(), true, true);
        var third = station(h, c, MiBlocks.TEST_BENCH.get(), true, false);
        var in = itemIn(h, a, 0, 0, 2);
        var rubber = itemIn(h, b, 0, 0, 2);
        var out = itemOut(h, c, 0, 0, 2);
        form(h, first, "insulation");
        form(h, second, "rubber");
        form(h, third, "cable test");
        in.setItem(0, new ItemStack(MiItems.SUPERCONDUCTING_WIRE.get(), 5));
        in.setItem(1, stack("insulation", 8));
        rubber.setItem(0, new ItemStack(MiItems.SYNTHETIC_RUBBER.get(), 2));
        in.setItem(2, dossier("wire_stabilization_fast"));
        h.runAfterDelay(40, () -> {
            check(h, in.getItem(0).getCount() == 5, "Missing rubber dossier");
            in.setItem(3, dossier("rubber_reactor_eco"));
            in.setItem(2, dossier("wire_stabilization_eco"));
        });
        h.runAfterDelay(80, () -> {
            check(h, in.getItem(0).getCount() == 5, "Wrong wire dossier");
            in.setItem(2, dossier("wire_stabilization_fast"));
        });
        var cable = stack("superconducting_cable", 1).getItem();
        h.succeedWhen(() -> check(h, out.count(s -> s.is(cable)) == 8
                && in.getItem(0).isEmpty() && in.getItem(1).isEmpty() && rubber.isEmpty()
                && ItemStack.matches(in.getItem(2), dossier("wire_stabilization_fast"))
                && ItemStack.matches(in.getItem(3), dossier("rubber_reactor_eco")),
                "Cable assembly " + reason(first) + reason(second) + reason(third)));
    }
}
