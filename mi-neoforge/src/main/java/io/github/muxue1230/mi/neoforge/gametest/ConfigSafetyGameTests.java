package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.fluid.TemperedFluid;
import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.config.MiConfigurable;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.pipe.ValveBlock;
import io.github.muxue1230.mi.logistics.port.ItemPortBlockEntity;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.MiTransport;
import io.github.muxue1230.mi.machines.control.ConfigCopierItem;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.logic.FluidTankLogic;
import io.github.muxue1230.mi.machines.power.WaterPumpBlock;
import io.github.muxue1230.mi.machines.transport.ConveyorBlock;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Map;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.rightClick;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.testPlayer;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidIn;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.fluidOut;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** M6：MiConfigurable 防复制安全契约、配置复制器（含前缀重映射）与未成型控制器配置暂存。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConfigSafetyGameTests {
    private ConfigSafetyGameTests() {}

    /** 全量防复制：PLC、传送带、阀门、水泵经 exportSafe → loadWithComponents 往返后，配置 100% 保留且实物/流体/电量/ROM 全为 0。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void safeConfigExportPreventsAllDuplication(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();

        // 1. PLC（带 ROM/RAM/CPU + 20kJ 电量 + 程序 + 绑定）
        BlockPos p1 = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos p2 = h.absolutePos(new BlockPos(1, 1, 3));
        put(h, p1, MiControl.PLC.get().defaultBlockState());
        put(h, p2, MiControl.PLC.get().defaultBlockState());
        var plc1 = (PlcBlock.PlcBlockEntity) level.getBlockEntity(p1);
        var plc2 = (PlcBlock.PlcBlockEntity) level.getBlockEntity(p2);
        PlcGameTests.equipStandard(plc1);
        plc1.setLabel("炉控");
        plc1.setProgram("SCAN 2\nx := 88;\n");
        plc1.setBindings(Map.of("炉", "砖炉1"));
        plc1.setParamOverrides(Map.of("sp", 650.0));

        CompoundTag plcCfg = MiConfigurable.exportSafe(plc1, regs);
        check(h, plc1.hasAllHardware() && plc1.saveWithId(regs).getLong("energy") > 0, "源 PLC 应有硬件和电量");
        check(h, !plcCfg.contains("Items") && !plcCfg.contains("energy") && !plcCfg.contains("memory"), "PLC 配置不可携带硬件、电量或运行内存");
        plc2.loadWithComponents(plcCfg, regs);
        check(h, plc2.isEmpty() && plc2.saveWithId(regs).getLong("energy") == 0, "PLC 纯配置导入绝不能复制硬件或电量");
        check(h, "炉控".equals(plc2.label()) && plc2.pendingProgram().contains("88"), "PLC 标签和待写入程序应保留");
        check(h, "砖炉1".equals(plc2.bindings().get("炉")) && plc2.paramOverrides().get("sp") == 650.0, "绑定与参数应保留");

        // 2. 传送带（带下界合金货物 + 铁锭过滤）
        BlockPos c1 = h.absolutePos(new BlockPos(3, 1, 1));
        BlockPos c2 = h.absolutePos(new BlockPos(3, 1, 3));
        put(h, c1, MiTransport.SORTER.get().defaultBlockState());
        put(h, c2, MiTransport.SORTER.get().defaultBlockState());
        var cnv1 = (ConveyorBlock.ConveyorBlockEntity) level.getBlockEntity(c1);
        var cnv2 = (ConveyorBlock.ConveyorBlockEntity) level.getBlockEntity(c2);
        cnv1.setLabel("主带");
        ItemStack sample = new ItemStack(Items.IRON_INGOT);
        sample.set(DataComponents.CUSTOM_NAME, Component.literal("不应复制样本组件"));
        cnv1.setFilter(sample);
        cnv1.writeControl("DIVERT", 2);
        cnv1.insert(new ItemStack(Items.NETHERITE_INGOT), null, false);
        check(h, cnv1.stack().is(Items.NETHERITE_INGOT), "源传送带应有货物");
        cnv2.loadWithComponents(MiConfigurable.exportSafe(cnv1, regs), regs);
        check(h, cnv2.stack().isEmpty(), "传送带纯配置导入绝不能复制货物");
        check(h, "主带".equals(cnv2.label()) && cnv2.filter().is(Items.IRON_INGOT) && cnv2.readControl("DIVERT") == 2,
                "分拣器过滤、标签与强制分流应保留");
        check(h, !cnv2.filter().has(DataComponents.CUSTOM_NAME), "过滤样本仅允许复制物品 ID");

        // 3. 水泵（装海晶格栅 + 电量 + 调速 60%）
        BlockPos w1 = h.absolutePos(new BlockPos(5, 1, 1));
        BlockPos w2 = h.absolutePos(new BlockPos(5, 1, 3));
        put(h, w1, MiPower.SEAWATER_PUMP.get().defaultBlockState());
        put(h, w2, MiPower.SEAWATER_PUMP.get().defaultBlockState());
        var pump1 = (WaterPumpBlock.PumpBlockEntity) level.getBlockEntity(w1);
        var pump2 = (WaterPumpBlock.PumpBlockEntity) level.getBlockEntity(w2);
        pump1.setLabel("泵1");
        pump1.writeControl("SPEED", 60);
        CompoundTag pumpFull = pump1.saveWithFullMetadata(regs);
        pumpFull.putBoolean("screened", true);
        pumpFull.putLong("water", 4000);
        pumpFull.putLong("energy", 500);
        pumpFull.putInt("fouling", 10);
        pump1.loadWithComponents(pumpFull, regs);
        check(h, pump1.screened() && pump1.readControl("WATER") > 0 && pump1.saveWithId(regs).getLong("energy") > 0,
                "源海水泵应有格栅、储水与电量");
        CompoundTag pumpCfg = MiConfigurable.exportSafe(pump1, regs);
        check(h, !pumpCfg.contains("screened") && !pumpCfg.contains("water") && !pumpCfg.contains("energy")
                && !pumpCfg.contains("fouling"), "水泵纯配置严禁包含海晶格栅、储水、电量和污堵");
        pump2.loadWithComponents(pumpCfg, regs);
        check(h, "泵1".equals(pump2.label()) && pump2.readControl("SPEED") == 60, "水泵标签与转速应保留");

        // 4. 阀门（含流体缓冲 + 开度 35%）
        BlockPos v1 = h.absolutePos(new BlockPos(7, 1, 1));
        BlockPos v2 = h.absolutePos(new BlockPos(7, 1, 3));
        put(h, v1, MiLogistics.VALVE.get().defaultBlockState());
        put(h, v2, MiLogistics.VALVE.get().defaultBlockState());
        var valve1 = (ValveBlock.ValveBlockEntity) level.getBlockEntity(v1);
        var valve2 = (ValveBlock.ValveBlockEntity) level.getBlockEntity(v2);
        valve1.setLabel("进水阀");
        valve1.setOpening(35);
        Direction inlet = level.getBlockState(v1).getValue(BlockStateProperties.FACING).getOpposite();
        long filled = valve1.endpoint(inlet).receive(new TemperedFluid(Fluids.WATER, 100, Temperature.ofCelsius(50)), false);
        check(h, filled > 0 && !valve1.buffer().isEmpty(), "测试前置：阀门应已注入缓冲水");
        CompoundTag valveCfg = MiConfigurable.exportSafe(valve1, regs);
        check(h, !valveCfg.contains("buffer"), "阀门纯配置严禁包含流体缓冲");
        valve2.loadWithComponents(valveCfg, regs);
        check(h, valve2.buffer().isEmpty(), "纯配置导入后目标阀门缓冲必须为空");
        check(h, "进水阀".equals(valve2.label()) && valve2.opening() == 35, "阀门标签与开度应保留");

        // 5. 原版结构模板（StructureTemplate）放置链路验证：保留配置且不复制硬件槽
        StructureTemplate tpl = new StructureTemplate();
        tpl.fillFromWorld(level, p1, new Vec3i(1, 1, 1), false, null);
        CompoundTag tplTag = tpl.save(new CompoundTag());
        ListTag blocks = tplTag.getList("blocks", Tag.TAG_COMPOUND);
        check(h, blocks.size() == 1, "结构模板应恰好包含 1 个 PLC 方块");
        check(h, blocks.getCompound(0).getCompound("nbt").equals(plcCfg), "原版模板采集时就应只写入 PLC 纯配置");
        StructureTemplate safeTpl = new StructureTemplate();
        safeTpl.load(level.holderLookup(Registries.BLOCK), tplTag);
        BlockPos pTpl = h.absolutePos(new BlockPos(1, 1, 5));
        safeTpl.placeInWorld(level, pTpl, pTpl, new StructurePlaceSettings(), level.random, 2);
        var plcTpl = (PlcBlock.PlcBlockEntity) level.getBlockEntity(pTpl);
        check(h, plcTpl != null && plcTpl.isEmpty(), "结构模板放出的 PLC 硬件槽必须全空");
        check(h, "炉控".equals(plcTpl.label()) && plcTpl.pendingProgram().contains("88"),
                "结构模板放出的 PLC 应保留标签与待写入程序");

        // 已编程 ROM 归目标机所有。复制只暂存，换上空片时才写入。
        PlcGameTests.equipStandard(plc2);
        plc2.setProgram("SCAN 2\nx := 42;\n");
        ItemStack programmed = plc2.getItem(plc2.mainRomSlot());
        plc2.readConfig(plcCfg, regs);
        check(h, !plc2.running() && plc2.pendingProgram().contains("88") && PlcRomItem.readProgram(programmed).contains("42"),
                "已有 ROM 不可被配置复制覆盖");
        check(h, MiConfigurable.exportSafe(plc2, regs).equals(plcCfg), "二次复制应保留暂存的源码");
        plc2.removeItemNoUpdate(plc2.mainRomSlot());
        plc2.setItem(plc2.mainRomSlot(), new ItemStack(MiItems.ROM_1.get()));
        check(h, plc2.pendingProgram().isEmpty() && plc2.programSource().contains("88") && PlcRomItem.readProgram(programmed).contains("42"),
                "换入空片后应写入待处理源码，原片不变");

        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void plcCopierAndVanillaTemplatesRespectMedia(GameTestHelper h) {
        var level = h.getLevel();
        var player = testPlayer(h);
        checkMedia(h, 2, (src, dst) -> {
            put(h, dst, level.getBlockState(src));
            var item = new ItemStack(MiItems.CONFIG_COPIER.get());
            rightClick(player, src, item);
            rightClick(player, dst, item);
        });
        checkMedia(h, 4, (src, dst) -> {
            var template = new StructureTemplate();
            template.fillFromWorld(level, src, new Vec3i(1, 1, 1), false, null);
            template.placeInWorld(level, dst, dst, new StructurePlaceSettings(), level.random, 2);
        });
        h.succeed();
    }

    /** Repeat the same four media cases through the real copier, vanilla template and Create writer. */
    static void checkMedia(GameTestHelper h, int x, java.util.function.BiConsumer<BlockPos, BlockPos> copy) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        for (int test = 0; test < 4; test++) {
            var src = h.absolutePos(new BlockPos(x, 1, test + 1));
            var dst = h.absolutePos(new BlockPos(x + 1, 1, test + 1));
            put(h, src, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
            var from = (PlcBlock.PlcBlockEntity) level.getBlockEntity(src);
            PlcGameTests.equipStandard(from);
            from.setLabel("FC" + test);
            var lib = new ItemStack(MiItems.ROM_1.get());
            if (test == 2) {
                String body = "#!MI-PLC 2\n#@name A_lib\nFUNCTION f : INT\n VAR_INPUT x : INT; END_VAR\n f := x + 1;\nEND_FUNCTION\n";
                var code = io.github.muxue1230.mi.plc.codegen.PlcToolchain.compile(from.model().hardware, body);
                check(h, PlcRomItem.writeImage(lib, code.image(), body), "准备库片");
                from.setItem(from.libRomSlot(), lib);
            }
            String srcText = test == 2 ? "#!MI-PLC 2\n#@use A_lib\ny := f(5);" : "n := 6;";
            if (test > 0) check(h, from.writeProgramToRom(srcText), "准备主程序 " + from.buildError());
            if (test == 3) check(h, from.installImage(from.installedImage()).isEmpty(), "纯二进制烧录");
            var cfg = MiConfigurable.exportSafe(from, regs);
            check(h, !cfg.contains("Items") && !cfg.contains("energy") && !cfg.contains("plc_boundary")
                    && !cfg.contains("mi_rom_image") && !cfg.contains("plc_requests"), "不得导出物品或状态");
            copy.accept(src, dst);
            var to = (PlcBlock.PlcBlockEntity) level.getBlockEntity(dst);
            check(h, to != null && to.isEmpty() && from.label().equals(to.label()) && to.installedImage().length == 0,
                    "只复制机箱配置 " + test);
            check(h, MiConfigurable.exportSafe(to, regs).equals(cfg), "两次导出保持一致 " + test);
            if (test == 1 || test == 2) check(h, to.pendingProgram().equals(srcText), "缺硬件时仅暂存源码");
            if (test == 3) {
                var hint = cfg.getCompound("required_rom");
                check(h, !cfg.contains("program") && hint.getInt("rom") == from.installedImage().length
                        && hint.getString("digest").length() == 64 && hint.getInt("risc") == 8, "纯二进制只带需求");
                to.loadWithComponents(to.saveWithFullMetadata(regs), regs);
                check(h, MiConfigurable.exportSafe(to, regs).equals(cfg), "需求摘要跨存档保留");
            }
            PlcGameTests.equipStandard(to);
            // Power is sampled during tick. Reapply the same pure config after fitting the empty media.
            to.readConfig(cfg, regs);
            to.setRunning(false);
            if (test != 1) check(h, !PlcRomItem.hasProgram(to.getItem(to.mainRomSlot())), "不能自动生成程序 " + test);
            if (test == 2) {
                check(h, to.pendingProgram().equals(srcText) && to.runtime() == null, "缺库不得烧录");
                to.setItem(to.libRomSlot(), from.removeItem(from.libRomSlot(), 1));
                to.setRunning(false);
            }
            if (test == 1 || test == 2) check(h, to.programSource().equals(srcText) && to.step(level)
                    && to.variables().getOrDefault(test == 1 ? "n" : "y", -1d) == 6, "补齐硬件后未运行 " + test + ": "
                    + to.buildError() + " / " + to.bootFault() + " / " + to.variables());
            if (test == 3) {
                to.setItem(to.mainRomSlot(), from.removeItem(from.mainRomSlot(), 1));
                check(h, to.runtime() != null && to.programSource().isEmpty() && from.runtime() == null, "原片只能移装到一台机箱");
            }
        }
    }

    /** 原版结构采集只影响 MI，端口不带库存，原版箱子仍保留内容。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void vanillaTemplateOnlyFiltersMiEntities(GameTestHelper h) {
        var level = h.getLevel();
        var src = h.absolutePos(new BlockPos(2, 1, 2));
        var dst = h.absolutePos(new BlockPos(2, 1, 5));
        put(h, src, MiLogistics.ITEM_INPUT_PORT.get().defaultBlockState());
        put(h, src.east(), Blocks.CHEST.defaultBlockState());
        var port = (ItemPortBlockEntity) level.getBlockEntity(src);
        var chest = (ChestBlockEntity) level.getBlockEntity(src.east());
        port.setItem(0, new ItemStack(Items.DIAMOND, 12));
        chest.setItem(0, new ItemStack(Items.COAL, 3));
        var template = new StructureTemplate();
        template.fillFromWorld(level, src, new Vec3i(2, 1, 1), false, null);
        template.placeInWorld(level, dst, dst, new StructurePlaceSettings(), level.random, 2);
        check(h, port.getItem(0).getCount() == 12 && ((ItemPortBlockEntity) level.getBlockEntity(dst)).isEmpty(),
                "采集不应改动原端口或把物品写进新端口");
        var copy = ((ChestBlockEntity) level.getBlockEntity(dst.east())).getItem(0);
        check(h, copy.is(Items.COAL) && copy.getCount() == 3, "原版箱子仍走原版存档");
        h.succeed();
    }

    /** 配置复制器（含前缀自动重映射）与未成型多方块控制器 pendingConfigTag 成型后自动套用。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void configCopierWithPrefixAndUnformedControllerConfig(GameTestHelper h) {
        var level = h.getLevel();
        var player = testPlayer(h);
        ItemStack copier = new ItemStack(MiItems.CONFIG_COPIER.get());

        // 1. 配置复制器抄 PLC A，设前缀 "B线." 后贴到 PLC B
        BlockPos p1 = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos p2 = h.absolutePos(new BlockPos(3, 1, 1));
        put(h, p1, MiControl.PLC.get().defaultBlockState());
        put(h, p2, MiControl.PLC.get().defaultBlockState());
        var plc1 = (PlcBlock.PlcBlockEntity) level.getBlockEntity(p1);
        var plc2 = (PlcBlock.PlcBlockEntity) level.getBlockEntity(p2);
        PlcGameTests.equipStandard(plc1);
        plc1.setLabel("温控");
        plc1.setProgram("SCAN 2\nx := 1;\n");
        plc1.setBindings(Map.of("炉", "高炉"));

        rightClick(player, p1, copier);
        check(h, ConfigCopierItem.hasCopied(copier), "空复制器右键应抄写成功");
        ConfigCopierItem.setPrefix(copier, "B线.");
        rightClick(player, p2, copier);
        check(h, "B线.温控".equals(plc2.label()), "粘贴后标签应带前缀 B线.，实际 " + plc2.label());
        check(h, "B线.高炉".equals(plc2.bindings().get("炉")), "粘贴后绑定目标应带前缀 B线.，实际 " + plc2.bindings().get("炉"));
        check(h, plc2.isEmpty(), "复制器绝不能复制 ROM/RAM/CPU");
        BlockPos central = h.absolutePos(new BlockPos(5, 1, 1));
        put(h, central, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        rightClick(player, central, copier);
        var factory = (PlcBlock.PlcBlockEntity) level.getBlockEntity(central);
        check(h, factory.pendingProgram().isEmpty() && factory.bindings().isEmpty(), "共用实体类型的其他型号不能被误写");

        // 2. 未成型储罐控制器先导入配置（目标加热 135 °C + 标签），再搭建成型 -> 自动生效且罐内流体为 0！
        BlockPos src = new BlockPos(2, 2, 4);
        ControllerBlockEntity source = build(h, "fluid_tank", src, F, new int[]{1});
        fluidIn(h, src, -1, 0, 0);
        fluidOut(h, src, 1, 0, 0);
        form(h, source, "源储罐");
        source.setLabel("主储罐");
        var sourceLogic = (FluidTankLogic) source.logic();
        sourceLogic.writeControl("SP", 135);
        check(h, sourceLogic.fill(new TemperedFluid(Fluids.WATER, 1000, Temperature.AMBIENT), false) == 1000, "源储罐应有水");
        BlockPos ctrl = new BlockPos(6, 2, 4);
        ControllerBlockEntity tank = build(h, "fluid_tank", ctrl, F, new int[]{1});
        fluidIn(h, ctrl, -1, 0, 0);
        fluidOut(h, ctrl, 1, 0, 0);

        ConfigCopierItem.setPrefix(copier, "");
        player.setShiftKeyDown(true);
        try {
            rightClick(player, source.getBlockPos(), copier);
        } finally {
            player.setShiftKeyDown(false);
        }
        rightClick(player, tank.getBlockPos(), copier);
        var regs = level.registryAccess();
        check(h, MiConfigurable.exportSafe(tank, regs).equals(MiConfigurable.exportSafe(source, regs)), "未成型时也应能再导出相同配置");
        var external = MiConfigurable.exportSafe(tank, regs);
        external.getCompound("logic_cfg").putLong("energy", 1234);
        tank.loadWithComponents(external, regs);
        check(h, !MiConfigurable.exportSafe(tank, regs).getCompound("logic_cfg").contains("energy"), "再导出不得透传外部模板夹带的字段");
        CompoundTag saved = tank.saveWithId(regs);
        check(h, saved.contains("pending_config"), "未成型配置应随存档保存");
        tank.loadWithComponents(saved, regs);

        form(h, tank, "储罐");
        check(h, "主储罐".equals(tank.label()), "成型后应保留配置标签");
        check(h, PlcBlock.PlcBlockEntity.dataPoint(tank, "sp") == 135.0,
                "未成型暂存配置在成型后应自动生效为 sp=135，实际 " + PlcBlock.PlcBlockEntity.dataPoint(tank, "sp"));
        check(h, ((FluidTankLogic) tank.logic()).totalAmount() == 0 && sourceLogic.totalAmount() == 1000, "配置复制不得移动或复制储水");
        check(h, !tank.saveWithId(regs).contains("pending_config"), "成型后暂存应仅应用一次");
        h.succeed();
    }
}
