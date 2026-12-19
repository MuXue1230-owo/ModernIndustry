package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.config.MiConfigurable;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.ProgramCardItem;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcProgram;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.control.plc.PlcVm;
import io.github.muxue1230.mi.machines.logic.FluidTankLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.*;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** IC-1A。存档样本保留物品组件和运行状态，结构样本只含配置。仅开发 GameTest 读取测试目录。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class M6FixtureGameTests {
    private M6FixtureGameTests() {}

    private static String read(String relative) throws IOException {
        return Files.readString(Path.of(System.getProperty("mi.m6Fixtures"), relative)).replace("\r\n", "\n");
    }

    private static CompoundTag fixture(GameTestHelper h, String name, CompoundTag actual) throws Exception {
        String file = name + ".snbt";
        String output = System.getProperty("mi.recordM6");
        String text;
        if (output != null) {
            text = actual.toString() + "\n";
            Files.writeString(Files.createDirectories(Path.of(output, "nbt")).resolve(file), text);
        } else {
            text = read("nbt/" + file);
        }
        CompoundTag saved = TagParser.parseTag(text);
        check(h, saved.equals(actual), file + " 与 M6 数据结构不一致，实际 " + actual);
        return saved;
    }

    private static PlcBlockEntity placePlc(GameTestHelper h, int x, int z, boolean factory) {
        BlockPos pos = h.absolutePos(new BlockPos(x, 1, z));
        put(h, pos, (factory ? MiControl.FACTORY_CONTROLLER : MiControl.PLC).get().defaultBlockState());
        return (PlcBlockEntity) h.getLevel().getBlockEntity(pos);
    }

    private static int items(PlcBlockEntity plc) {
        int count = 0;
        for (int i = 0; i < plc.getContainerSize(); i++) count += plc.getItem(i).getCount();
        return count;
    }

    private static final PlcVm.Io INPUT = new PlcVm.Io() {
        @Override public double read(String device, String field) { return "go".equals(device) ? 1 : Double.NaN; }
        @Override public boolean write(String device, String field, double value) { return false; }
    };

    @GameTest(template = TEMPLATE)
    public static void m6ItemComponentsAndSuspendedTask(GameTestHelper h) throws Exception {
        var regs = h.getLevel().registryAccess();
        String task = read("boundary/task.mipl");
        var plc = PlcGameTests.plc(h, new BlockPos(1, 1, 1), task);
        plc.vm().scan(INPUT, 0.05);
        check(h, plc.vm().activeTaskCount() == 1 && plc.vm().memory().get("sum") == 10, "任务应在 YIELD 处挂起");
        var saved = fixture(h, "plc_task", plc.saveWithId(regs));
        var loaded = placePlc(h, 2, 1, false);
        loaded.loadWithComponents(saved, regs);
        check(h, items(loaded) == 3 && loaded.hasAllHardware() && task.equals(loaded.programSource()), "PLC 三个硬件及源码");
        check(h, loaded.vm().activeTaskCount() == 1, "挂起任务必须从存档恢复");
        loaded.vm().scan(INPUT, 0.05);
        check(h, loaded.vm().memory().get("sum") == 17 && loaded.vm().memory().get("盘点.DONE") == 1, "恢复后继续执行");

        String example = read("examples/tutorials/mining_rig_drain.mipl");
        ItemStack card = new ItemStack(MiItems.PROGRAM_CARD.get());
        ProgramCardItem.store(card, "plc", example);
        var cardData = fixture(h, "program_card", (CompoundTag) card.save(regs));
        var restored = ItemStack.parseOptional(regs, cardData);
        check(h, restored.is(MiItems.PROGRAM_CARD.get()) && restored.getCount() == 1
                && example.equals(ProgramCardItem.text(restored)), "程序卡组件应完整恢复");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void m6FactoryLibraryRom(GameTestHelper h) throws Exception {
        var regs = h.getLevel().registryAccess();
        var factory = placePlc(h, 1, 1, true);
        PlcGameTests.equipStandard(factory);
        String lib = read("libraries/温控库.mipl");
        String main = read("boundary/library.mipl");
        var rom = new ItemStack(MiItems.ROM_1.get());
        check(h, PlcRomItem.writeProgram(rom, lib, PlcProgram.parse(lib).cost()), "写入温控库");
        var libData = fixture(h, "library_rom", (CompoundTag) rom.save(regs));
        factory.setItem(factory.libRomSlot(), ItemStack.parseOptional(regs, libData));
        check(h, factory.writeProgramToRom(main), "写入主 ROM");
        var data = fixture(h, "factory", factory.saveWithId(regs));
        var loaded = placePlc(h, 2, 1, true);
        loaded.loadWithComponents(data, regs);
        check(h, items(loaded) == 4 && loaded.hasAllHardware() && main.equals(loaded.programSource())
                && lib.equals(PlcRomItem.readProgram(loaded.getItem(loaded.libRomSlot()))), "中控四件硬件及主程序、库");
        check(h, loaded.program().usesExternalRom() && loaded.program().errors().isEmpty(), "从第二片解析库");
        loaded.vm().scan(INPUT, 0.1);
        check(h, loaded.vm().memory().get("y") == 100, "库函数执行结果");
        var removed = loaded.removeItem(loaded.libRomSlot(), 1);
        check(h, !loaded.running() && items(loaded) == 3 && removed.getCount() == 1
                && lib.equals(PlcRomItem.readProgram(removed)), "拔库后停机并保留库片");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void m6VanillaTemplateAndPendingProgram(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var regs = level.registryAccess();
        String source = read("boundary/binding.mipl");
        var plc = PlcGameTests.plc(h, new BlockPos(1, 1, 1), source);
        plc.setLabel("温控");
        plc.setBindings(Map.of("炉", "砖炉1", "泵", "循环泵"));
        plc.setParamOverrides(Map.of("SP", 700.0));
        plc.vm().memory().put("私有", 42.0);
        var template = new StructureTemplate();
        template.fillFromWorld(level, plc.getBlockPos(), new Vec3i(1, 1, 1), false, null);
        var saved = fixture(h, "template", template.save(new CompoundTag()));
        var copy = new StructureTemplate();
        copy.load(level.holderLookup(Registries.BLOCK), saved);
        BlockPos pos = h.absolutePos(new BlockPos(3, 1, 1));
        check(h, copy.placeInWorld(level, pos, pos, new StructurePlaceSettings(), level.random, 2), "模板放置");
        var target = (PlcBlockEntity) level.getBlockEntity(pos);
        var pending = fixture(h, "no_rom", target.saveWithId(regs));
        var loaded = placePlc(h, 5, 1, false);
        loaded.loadWithComponents(pending, regs);
        check(h, source.equals(loaded.pendingProgram()) && loaded.bindings().equals(plc.bindings())
                && loaded.paramOverrides().equals(plc.paramOverrides()) && loaded.label().equals(plc.label()), "无 ROM 时保留配置");
        check(h, items(plc) == 3 && items(target) == 0 && items(loaded) == 0 && pending.getLong("energy") == 0
                && !loaded.vm().memory().containsKey("私有"), "模板不得复制硬件、能量和内存");
        PlcGameTests.equipStandard(loaded);
        // equipStandard 在最后一个槽填好后才供电，待写程序由下一次通电 tick 刷入空片。
        h.runAfterDelay(3, () -> {
            check(h, items(loaded) == 3 && source.equals(loaded.programSource()) && loaded.pendingProgram().isEmpty()
                    && source.equals(PlcRomItem.readProgram(loaded.getItem(loaded.mainRomSlot()))), "通电后写入空片");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void m6BasicAndUnformedControllers(GameTestHelper h) throws Exception {
        var regs = h.getLevel().registryAccess();
        String rules = "IF temperature > 80 THEN VALVE inlet 0; SIGNAL 15 ELSE VALVE inlet 100; SIGNAL 0";
        var basic = controller(h, new BlockPos(1, 1, 1), rules);
        var restored = controller(h, new BlockPos(2, 1, 1), "");
        restored.loadWithComponents(fixture(h, "basic", basic.saveWithId(regs)), regs);
        check(h, rules.equals(restored.programSource()) && restored.program().errors().isEmpty(), "基础控制器规则");
        BlockPos from = new BlockPos(2, 2, 4), to = new BlockPos(6, 2, 4);
        var source = build(h, "fluid_tank", from, F, new int[]{1});
        fluidIn(h, from, -1, 0, 0);
        fluidOut(h, from, 1, 0, 0);
        form(h, source, "源储罐");
        source.setLabel("主储罐");
        ((FluidTankLogic) source.logic()).writeControl("SP", 135);
        var unformed = build(h, "fluid_tank", to, F, new int[]{1});
        fluidIn(h, to, -1, 0, 0);
        fluidOut(h, to, 1, 0, 0);
        unformed.loadWithComponents(MiConfigurable.exportSafe(source, regs), regs);
        var saved = fixture(h, "unformed", unformed.saveWithId(regs));
        check(h, saved.contains("pending_config"), "未成型时暂存配置");
        unformed.loadWithComponents(saved, regs);
        form(h, unformed, "目标储罐");
        check(h, unformed.label().equals("主储罐") && PlcBlockEntity.dataPoint(unformed, "sp") == 135
                && !unformed.saveWithId(regs).contains("pending_config"), "成型时消费一次暂存配置");
        h.succeed();
    }
}
