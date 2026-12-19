package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.plc.cli.migration.WorldUpgrade;
import io.github.muxue1230.mi.core.config.MiConfigurable;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.ProgramCardItem;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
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

    /** Frozen legacy input, never rewritten by the new machine. */
    private static CompoundTag legacy(String name) throws Exception {
        return TagParser.parseTag(read("nbt/" + name + ".snbt"));
    }

    private static CompoundTag fixture(GameTestHelper h, String name, CompoundTag actual) throws Exception {
        var saved = legacy(name);
        check(h, saved.equals(actual), name + " 与仍须兼容的旧格式不一致");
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

    private static CompoundTag upgraded(Path world, String name) throws IOException {
        return net.minecraft.nbt.NbtIo.readCompressed(world.resolve("data/" + name + ".dat"),
                net.minecraft.nbt.NbtAccounter.create(1 << 20));
    }

    @GameTest(template = TEMPLATE)
    public static void m6OfflineUpgradeColdStartsExactlyOnce(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var directory = Files.createTempDirectory("mi-m6-");
        try (var sink = new java.io.PrintStream(java.io.OutputStream.nullOutputStream())) {
            var world = Files.createDirectory(directory.resolve("original"));
            var once = directory.resolve("v2");
            var twice = directory.resolve("retry");
            Files.createDirectory(world.resolve("data"));
            net.minecraft.nbt.NbtIo.writeCompressed(new CompoundTag(), world.resolve("level.dat"));
            var names = java.util.List.of("basic", "factory", "plc_task", "library_rom", "no_rom", "program_card", "template", "unformed");
            for (var name : names) net.minecraft.nbt.NbtIo.writeCompressed(legacy(name), world.resolve("data/" + name + ".dat"));
            WorldUpgrade.run(world, null, null, Map.of(), sink);
            WorldUpgrade.run(world, once, null, Map.of(), sink);
            WorldUpgrade.run(once, twice, null, Map.of(), sink);
            for (var name : names) {
                check(h, upgraded(world, name).equals(legacy(name)), "不得改动旧世界 " + name);
                check(h, upgraded(once, name).equals(upgraded(twice, name)), "重复迁移须幂等 " + name);
            }
            for (var name : java.util.List.of("library_rom", "program_card", "template", "unformed")) {
                check(h, upgraded(twice, name).equals(legacy(name)), "保留库片、程序卡及配置引用 " + name);
            }

            var plc = placePlc(h, 1, 1, false);
            plc.loadWithComponents(upgraded(twice, "plc_task"), regs);
            check(h, !plc.running() && plc.runtime() != null && plc.activeTaskCount() == 0 && items(plc) == 3
                    && plc.variables().get("sum") == 0 && PlcRomItem.readImage(plc.getItem(0)).length > 0,
                    "迁移旧任务必须冷启停机，硬件守恒 " + plc.buildError());
            check(h, plc.force("go", 1) && plc.step(level) && plc.step(level) && plc.variables().get("sum") == 17,
                    "迁移后二进制任务可从头单步完成");
            var central = placePlc(h, 2, 1, true);
            central.loadWithComponents(upgraded(twice, "factory"), regs);
            check(h, items(central) == 4 && !central.running() && central.runtime() != null && central.step(level)
                    && central.variables().get("y") == 100, "工厂中控要能从旧的外部库编译并重新校验");
            var empty = placePlc(h, 3, 1, false);
            empty.loadWithComponents(upgraded(twice, "no_rom"), regs);
            check(h, !empty.running() && items(empty) == 0 && empty.pendingProgram().equals(read("boundary/binding.mipl")),
                    "缺件机箱保留暂存内容");
            var basic = controller(h, new BlockPos(4, 1, 1), "");
            basic.loadWithComponents(upgraded(twice, "basic"), regs);
            check(h, basic.installedImage().length > 0 && basic.signal() == 0
                    && basic.saveWithId(regs).getString("basic_fault").equals("MIGRATION_STOP"), "基础规则迁移后等待确认");
        } finally {
            try (var walk = Files.walk(directory)) {
                for (Path path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void m6ItemComponentsAndSuspendedTask(GameTestHelper h) throws Exception {
        var regs = h.getLevel().registryAccess();
        String task = read("boundary/task.mipl");
        var plc = PlcGameTests.plc(h, new BlockPos(1, 1, 1), task);
        var loaded = placePlc(h, 2, 1, false);
        loaded.loadWithComponents(legacy("plc_task"), regs);
        check(h, items(loaded) == 3 && loaded.hasAllHardware() && task.equals(loaded.programSource()), "M6 三件硬件及源码");
        check(h, !loaded.running() && loaded.runtime() == null && loaded.activeTaskCount() == 0
                && PlcRomItem.legacy(loaded.getItem(loaded.mainRomSlot())), "旧任务地址绝不能作为新 CPU 地址执行");
        check(h, loaded.writeProgramToRom(task) && loaded.variables().get("sum") == 0, "手动重建后从冷态开始");
        plc.setRunning(false);
        check(h, plc.force("go", 1) && plc.step(h.getLevel()) && plc.activeTaskCount() == 1
                && plc.variables().get("sum") == 10, "新任务在 YIELD 处挂起");
        loaded.loadWithComponents(plc.saveWithId(regs), regs);
        check(h, loaded.activeTaskCount() == 1 && loaded.step(h.getLevel()), "新格式恢复并继续");
        check(h, loaded.variables().get("sum") == 17 && loaded.variables().get("盘点.DONE") == 1, "恢复结果");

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
        String lib = read("libraries/温控库.mipl");
        String main = read("boundary/library.mipl");
        var rom = ItemStack.parseOptional(regs, legacy("library_rom"));
        check(h, PlcRomItem.legacy(rom) && lib.equals(PlcRomItem.readProgram(rom)), "旧库片只读兼容");
        var data = legacy("factory");
        var loaded = placePlc(h, 2, 1, true);
        loaded.loadWithComponents(data, regs);
        check(h, items(loaded) == 4 && loaded.hasAllHardware() && main.equals(loaded.programSource())
                && lib.equals(PlcRomItem.readProgram(loaded.getItem(loaded.libRomSlot()))), "中控四件硬件及主程序、库");
        check(h, loaded.program().usesExternalRom() && loaded.program().errors().isEmpty(), "从第二片解析库");
        check(h, !loaded.running() && loaded.runtime() == null, "旧中控等待用户重建");
        check(h, loaded.writeProgramToRom(main) && loaded.step(h.getLevel()), "显式重建并单步 " + loaded.buildError());
        check(h, loaded.variables().get("y") == 100, "库函数执行结果");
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
        check(h, plc.force("炉.TEMP", 42.0), "私有调试输入");
        var template = new StructureTemplate();
        template.fillFromWorld(level, plc.getBlockPos(), new Vec3i(1, 1, 1), false, null);
        var saved = fixture(h, "template", template.save(new CompoundTag()));
        var copy = new StructureTemplate();
        copy.load(level.holderLookup(Registries.BLOCK), saved);
        BlockPos pos = h.absolutePos(new BlockPos(3, 1, 1));
        check(h, copy.placeInWorld(level, pos, pos, new StructurePlaceSettings(), level.random, 2), "模板放置");
        var target = (PlcBlockEntity) level.getBlockEntity(pos);
        var pending = legacy("no_rom");
        check(h, target.pendingProgram().equals(source) && !target.saveWithId(regs).contains("plc_boundary"),
                "新模板也只含待烧录配置");
        var loaded = placePlc(h, 5, 1, false);
        loaded.loadWithComponents(pending, regs);
        check(h, source.equals(loaded.pendingProgram()) && loaded.bindings().equals(plc.bindings())
                && loaded.paramOverrides().equals(plc.paramOverrides()) && loaded.label().equals(plc.label()), "无 ROM 时保留配置");
        check(h, items(plc) == 3 && items(target) == 0 && items(loaded) == 0 && pending.getLong("energy") == 0
                && loaded.runtime() == null && loaded.variables().isEmpty(), "模板不得复制硬件、能量和内存");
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
        restored.loadWithComponents(legacy("basic"), regs);
        check(h, rules.equals(restored.programSource()) && restored.program().errors().isEmpty()
                && restored.installedImage().length == 0, "保留旧基础控制器规则，等待手动编译");
        restored.setProgram(restored.programSource());
        var binary = basic.saveWithId(regs);
        check(h, !binary.contains("program") && binary.contains("basic_image")
                && java.util.Arrays.equals(basic.installedImage(), restored.installedImage()), "基础规则应显式重建为相同镜像");
        binary.remove("basic_source");
        restored.loadWithComponents(binary, regs);
        check(h, restored.programSource().isEmpty() && restored.installedImage().length > 0,
                "一体机可从不带编辑附件的镜像启动");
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
