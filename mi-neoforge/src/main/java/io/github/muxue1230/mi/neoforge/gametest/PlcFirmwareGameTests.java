package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.OrderBook;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.plc.c.CHeaders;
import io.github.muxue1230.mi.plc.c.CProject;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.codegen.ProgramSourceMap;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.Map;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcFirmwareGameTests {
    private static final String PROGRAM = "#!MI-PLC 2\n#@language st\n#@isa auto\ncnt := cnt + 1;\n";

    private PlcFirmwareGameTests() {}

    @GameTest(template = TEMPLATE)
    public static void binaryOnlyRomRunsAndResumesWithoutSource(GameTestHelper h) {
        var plc = PlcGameTests.plc(h, new BlockPos(2, 1, 2), PROGRAM);
        var regs = h.getLevel().registryAccess();
        var chip = plc.getItem(plc.mainRomSlot());
        byte[] expected = PlcToolchain.compile(CpuModel.RISC_1.hardware, PROGRAM).image();
        var tag = chip.get(DataComponents.CUSTOM_DATA).copyTag();
        check(h, tag.contains("mi_rom_image", Tag.TAG_LIST) && !tag.contains("mi_rom_program")
                && !tag.contains("mi_rom_cost"), "ROM 应只使用二进制镜像计费");
        check(h, plc.romUsed() == expected.length && Arrays.equals(expected, plc.installedImage()), "在线和离线字节应一致");
        var stamps = PlcRomItem.fingerprints(chip);
        check(h, stamps.symbols().equals(io.github.muxue1230.mi.plc.runtime.Binary.digest(
                        PlcToolchain.compile(CpuModel.RISC_1.hardware, PROGRAM).symbolMap())),
                "Stored map must belong to the original source build");
        var tooltip = new java.util.ArrayList<net.minecraft.network.chat.Component>();
        chip.getItem().appendHoverText(chip, net.minecraft.world.item.Item.TooltipContext.EMPTY, tooltip,
                net.minecraft.world.item.TooltipFlag.ADVANCED);
        check(h, tooltip.stream().anyMatch(t -> t.getString().contains(stamps.image().substring(0, 16)))
                && tooltip.stream().anyMatch(t -> t.getString().contains(stamps.symbols().substring(0, 16))),
                "Advanced ROM tooltip should identify the image and the map");
        String failure = plc.installImage(expected);
        check(h, stamps.image().equals(PlcRomItem.fingerprints(chip).image())
                && PlcRomItem.fingerprints(chip).symbols().isEmpty(), "Raw reflash discards the old map");
        check(h, failure.isEmpty() && !plc.running() && plc.programSource().isEmpty(), "纯二进制下装后应停机 " + failure);
        check(h, plc.step(h.getLevel()) && plc.variables().get("cnt") == 1, "无源码也能执行");
        var copy = new ItemStack(MiItems.ROM_2.get());
        check(h, PlcRomItem.copyInto(chip, copy) && Arrays.equals(expected, PlcRomItem.readImage(copy))
                && !PlcRomItem.copyInto(chip, copy), "只可复制至空片，保留原始字节");
        var config = new CompoundTag();
        plc.writeConfig(config, regs);
        check(h, !config.contains("program") && !config.contains("plc_boundary")
                && !config.contains("mi_rom_image") && !config.contains("hw"), "配置不应携带镜像、硬件或内存");
        var saved = plc.saveWithFullMetadata(regs);
        plc.loadWithComponents(saved, regs);
        check(h, plc.step(h.getLevel()) && plc.variables().get("cnt") == 2, "纯二进制应从扫描边界恢复 " + plc.bootFault());
        plc.setItem(plc.mainRomSlot(), copy);
        check(h, plc.step(h.getLevel()) && plc.variables().get("cnt") == 1, "ROM 副本不带 CPU 状态");
        h.succeed();
    }

    private static net.minecraft.nbt.ListTag errors(GameTestHelper h, PlcBlock.PlcBlockEntity plc) {
        var writer = new GuiWriter(h.getLevel().registryAccess());
        plc.writeGui(writer);
        return writer.build().getCompound("plc_meta").getList("errors", Tag.TAG_COMPOUND);
    }

    @GameTest(template = TEMPLATE)
    public static void runtimeLocationFollowsOnlyTheMatchingSourceChip(GameTestHelper h) {
        String program = """
                #!MI-PLC 2
                #@language st
                VAR a, b, c, d : INT; END_VAR
                a := 9;
                b := a / 3;
                c := 0;
                d := b / c;
                """;
        String loop = program.replace("b := a / 3;", "WHILE a > 0 DO b := a / 3; END_WHILE;");
        var plc = PlcGameTests.plc(h, new BlockPos(2, 1, 2), loop);
        plc.setRunning(false);
        check(h, plc.step(h.getLevel()) && plc.bootFault().startsWith("FAULT_WATCHDOG PC=0x")
                && errors(h, plc).getCompound(0).getInt("line") == 5, "超时应标记未退出的循环 " + plc.bootFault());
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
        check(h, plc.writeProgramToRom(program) && errors(h, plc).isEmpty(), "重刷成功后应清除旧故障 " + plc.buildError());
        var regs = h.getLevel().registryAccess();
        var chip = plc.getItem(plc.mainRomSlot());
        var image = plc.installedImage();
        check(h, plc.step(h.getLevel()) && plc.bootFault().startsWith("FAULT_DIVIDE_BY_ZERO PC=0x")
                && "mi.plc.fault.divide".equals(plc.fault()), "应保留硬件故障位置 " + plc.bootFault());
        var where = errors(h, plc).getCompound(0);
        check(h, where.getBoolean("runtime") && where.getInt("line") == 7 && where.getInt("column") == 6
                && where.getString("source").isEmpty() && where.getString("project").equals(ProgramSourceMap.project(program))
                && where.getString("msg").equals(plc.bootFault()), "应定位到第二次除法 " + where);
        var copy = new ItemStack(MiItems.ROM_2.get());
        check(h, PlcRomItem.copyInto(chip, copy), "实物复制应保留源码附件");
        var config = new CompoundTag();
        plc.writeConfig(config, regs);
        check(h, !config.toString().contains("mi_rom_lines") && !config.contains("plc_fault_site"), "配置不能带故障或调试表");
        plc.loadWithComponents(plc.saveWithFullMetadata(regs), regs);
        check(h, !plc.running() && errors(h, plc).getCompound(0).equals(where), "重新读档应保留当前故障位置");
        plc.setItem(plc.mainRomSlot(), copy);
        check(h, errors(h, plc).isEmpty() && plc.step(h.getLevel()) && errors(h, plc).getCompound(0).equals(where),
                "副本仅携带行号表，应在执行后才报告故障");
        var damaged = copy.copy();
        CustomData.update(DataComponents.CUSTOM_DATA, damaged, t -> t.putString("mi_rom_lines", "damaged"));
        plc.setItem(plc.mainRomSlot(), damaged);
        check(h, Arrays.equals(plc.installedImage(), image) && plc.step(h.getLevel()) && plc.bootFault().equals(where.getString("msg"))
                && errors(h, plc).isEmpty(), "行号表损坏仍按原镜像执行，只显示 PC");
        check(h, plc.installImage(image).isEmpty() && !plc.getItem(plc.mainRomSlot()).get(DataComponents.CUSTOM_DATA)
                .copyTag().contains("mi_rom_lines"), "纯二进制重刷应清除旧行号表");
        check(h, plc.step(h.getLevel()) && plc.bootFault().equals(where.getString("msg")) && errors(h, plc).isEmpty(),
                "纯镜像不得关联旧源码");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void headerDiagnosticsDoNotPointIntoTheMainProgram(GameTestHelper h) {
        var plc = PlcGameTests.plc(h, new BlockPos(2, 1, 2), PROGRAM);
        plc.setRunning(false);
        String app = "#!MI-PLC 2\n#@language c\n#include \"calc.h\"\nint divisor, result;\n"
                + "void scan(void) { result = ratio(12, divisor); }";
        String broken = "// local\n#error choose a divisor";
        String draft = new CProject(app, Map.of("calc.h", broken)).pack();
        check(h, !plc.install(draft, Map.of(), Map.of()).isEmpty(), "头文件中存在编译错误");
        var build = errors(h, plc).getCompound(0);
        check(h, !build.getBoolean("runtime") && build.getString("source").equals("calc.h")
                && build.getInt("line") == 2 && build.getString("digest").equals(CHeaders.digest(broken))
                && build.getString("project").equals(ProgramSourceMap.project(draft)), "应标记草稿中的头文件 " + build);
        String header = "static int ratio(int n, int d) {\n    return n / d;\n}\n";
        String code = new CProject(app, Map.of("calc.h", header)).pack();
        check(h, plc.install(code, Map.of(), Map.of()).isEmpty() && errors(h, plc).isEmpty(),
                "修正后清除编译错误 " + plc.buildError());
        check(h, plc.step(h.getLevel()) && plc.bootFault().startsWith("FAULT_DIVIDE_BY_ZERO"), "应停在除零指令 " + plc.bootFault());
        var fault = errors(h, plc).getCompound(0);
        check(h, fault.getBoolean("runtime") && fault.getString("source").equals("calc.h")
                && fault.getString("digest").equals(CHeaders.digest(header)) && fault.getInt("line") == 2
                && fault.getInt("column") == 14 && fault.getInt("end_column") == 15,
                "应定位头文件中的除号 " + fault);
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void rejectedBuildPreservesRunningImageAndTables(GameTestHelper h) {
        var plc = PlcGameTests.plc(h, new BlockPos(2, 1, 2), PROGRAM);
        plc.setRunning(false);
        check(h, plc.step(h.getLevel()), "运行原镜像");
        byte[] expected = plc.installedImage();
        String cisc = "#!MI-PLC 2\n#@language cisc_asm\n#@isa cisc\n.global main\nmain:\n    HLT";
        check(h, !plc.install(cisc, Map.of("p", "泵"), Map.of("x", 3d)).isEmpty(), "架构不匹配应拒绝编译");
        check(h, !plc.installImage(PlcToolchain.compile(CpuModel.CISC_2.hardware, cisc).image()).isEmpty(), "拒绝其他 ISA 的镜像");
        byte[] bad = expected.clone();
        bad[bad.length - 1] ^= 1;
        check(h, !plc.installImage(bad).isEmpty(), "拒绝损坏的烧录请求");
        check(h, plc.bindings().isEmpty() && plc.paramOverrides().isEmpty() && plc.programSource().equals(PROGRAM)
                && Arrays.equals(expected, plc.installedImage()), "失败下装应保留旧程序和绑定");
        check(h, plc.step(h.getLevel()) && plc.variables().get("cnt") == 2, "失败下装应保留旧 CPU 状态");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void corruptNonblankRomNeverRecompilesItsSource(GameTestHelper h) {
        var plc = PlcGameTests.plc(h, new BlockPos(2, 1, 2), PROGRAM);
        var broken = plc.getItem(plc.mainRomSlot()).copy();
        var tag = broken.get(DataComponents.CUSTOM_DATA).copyTag();
        byte[] chunk = ((net.minecraft.nbt.ByteArrayTag) tag.getList("mi_rom_image", Tag.TAG_BYTE_ARRAY).get(0)).getAsByteArray();
        chunk[chunk.length - 1] ^= 1;
        broken.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        plc.setItem(plc.mainRomSlot(), broken);
        check(h, plc.programSource().equals(PROGRAM) && plc.installedImage().length == 0, "损坏镜像的编辑附件仍可查看");
        check(h, !plc.running() && plc.runtime() == null && !plc.step(h.getLevel()), "严禁用附件重新编译启动");
        var copy = new ItemStack(MiItems.ROM_1.get());
        check(h, PlcRomItem.hasProgram(broken) && !PlcRomItem.copyInto(broken, copy) && !PlcRomItem.hasProgram(copy),
                "损坏的 ROM 并非空片，也不能污染空片");
        check(h, plc.writeProgramToRom(PROGRAM) && plc.step(h.getLevel()), "显式重建应恢复启动");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void restoredSenderCannotDoubleCountARemoteDelivery(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var pos = h.absolutePos(new BlockPos(3, 1, 2));
        ProcessGameTests.put(h, pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var factory = (PlcBlock.PlcBlockEntity) level.getBlockEntity(pos);
        factory.addOrder("minecraft:iron_ingot 12 1");
        var sender = PlcGameTests.plc(h, new BlockPos(2, 1, 2), "d := CALL(\"mi:order_deliver\", ID := 1, QTY := 3);");
        sender.setRunning(false);
        var before = sender.saveWithFullMetadata(regs);
        check(h, sender.step(level) && factory.orders().byId(1).delivered == 3, "首笔订单提交");
        var targetSaved = factory.saveWithFullMetadata(regs);
        var item = targetSaved.getCompound("orders").getList("orders", Tag.TAG_COMPOUND).getCompound(0);
        var record = item.getList("receipts", Tag.TAG_COMPOUND).getCompound(0);
        check(h, record.getInt("before") == 0 && record.getInt("after") == 3
                && record.getUUID("chassis").equals(sender.chassisId()), "核对收货回执");
        factory.loadWithComponents(targetSaved, regs);
        sender.loadWithComponents(before, regs);
        check(h, sender.step(level) && sender.step(level) && factory.orders().byId(1).delivered == 3
                && sender.variables().getOrDefault("d.OK", 0d) == 1, "发送方回滚只应取回先前回执");
        check(h, sender.step(level) && factory.orders().byId(1).delivered == 6, "新序号正常交付");
        sender.loadWithComponents(before, regs);
        check(h, !sender.step(level) && factory.orders().byId(1).delivered == 6
                && "PLC_REQUEST_UNCONFIRMED".equals(sender.bootFault()), "过期请求不得重放");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void restoredOrderDeliveryConsumesItsReceiptExactlyOnce(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) level.getBlockEntity(pos);
        PlcGameTests.equipStandard(plc);
        plc.setRunning(false);
        plc.addOrder("minecraft:iron_ingot 20 1");
        check(h, plc.writeProgramToRom("d := CALL(\"mi:order_deliver\", ID := 1, QTY := 3)\n"), plc.buildError());
        check(h, plc.step(level) && plc.orders().byId(1).delivered == 3, "首次交付应恰好记账 3 件");
        var pending = plc.saveWithFullMetadata(regs);
        var receipts = pending.getList("plc_requests", Tag.TAG_COMPOUND);
        check(h, receipts.size() == 1 && receipts.getCompound(0).contains("result"), "等待跨扫描回执");
        plc.loadWithComponents(pending.copy(), regs);
        check(h, plc.step(level) && plc.orders().byId(1).delivered == 3 && plc.variables().get("d.OK") == 1,
                "重载只消费已完成的回执，禁止重复交付 " + plc.bootFault());
        for (var damage : new String[]{"missing", "unknown", "wrong_id", "no_event", "invalid", "both", "no_ok", "wrong_boot", "wrong_chassis", "wrong_op", "duplicate"}) {
            var broken = pending.copy();
            var records = broken.getList("plc_requests", Tag.TAG_COMPOUND);
            switch (damage) {
                case "missing" -> broken.remove("plc_requests");
                case "unknown" -> records.getCompound(0).putBoolean("unknown", true);
                case "wrong_boot" -> records.getCompound(0).putLong("boot", 0);
                case "wrong_chassis" -> records.getCompound(0).putUUID("chassis", java.util.UUID.randomUUID());
                case "wrong_op" -> records.getCompound(0).putString("operation", "mi:inventory_commit");
                case "wrong_id" -> records.getCompound(0).putLong("seq", 9_999);
                case "no_event" -> records.getCompound(0).remove("arg1");
                case "both" -> records.getCompound(0).put("pending", new net.minecraft.nbt.CompoundTag());
                case "no_ok" -> records.getCompound(0).remove("ok");
                case "invalid" -> records.getCompound(0).getCompound("result").putDouble("VALUE", Double.NaN);
                default -> records.add(records.getCompound(0).copy());
            }
            plc.loadWithComponents(broken, regs);
            plc.setRunning(true);
            check(h, !plc.running() && "PLC_REQUEST_UNCONFIRMED".equals(plc.bootFault())
                    && !plc.step(level) && plc.orders().byId(1).delivered == 3, "回执异常必须暂停，禁止重发 " + damage);
            plc.loadWithComponents(plc.saveWithFullMetadata(regs), regs);
            check(h, !plc.running() && !plc.step(level) && plc.orders().byId(1).delivered == 3,
                    "暂停状态需跨存档保持 " + damage);
        }
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void receiptReviewSurvivesRebootUntilExplicitlyAcknowledged(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) level.getBlockEntity(pos);
        PlcGameTests.equipStandard(plc);
        plc.setRunning(false);
        plc.addOrder("minecraft:iron_ingot 20 1");
        check(h, plc.writeProgramToRom("d := CALL(\"mi:order_deliver\", ID := 1, QTY := 3)\n"), plc.buildError());
        check(h, plc.step(level) && plc.orders().byId(1).delivered == 3, "发出首笔交付");
        var pending = plc.saveWithFullMetadata(regs);
        for (var damage : new String[]{"unknown", "bios", "migration", "power", "missing", "swap"}) {
            var broken = pending.copy();
            switch (damage) {
                case "unknown" -> broken.getList("plc_requests", Tag.TAG_COMPOUND).getCompound(0).putBoolean("unknown", true);
                case "bios" -> broken.putString("bios_digest", "mismatch");
                case "migration" -> broken.putBoolean("migration_stop", true);
                case "power" -> broken.putBoolean("power_loss", true);
                case "missing" -> broken.remove("plc_requests");
            }
            plc.loadWithComponents(broken, regs);
            var chip = plc.removeItemNoUpdate(plc.cpuSlot());
            plc.setItem(plc.cpuSlot(), chip);
            plc.setRunning(true);
            check(h, !plc.running() && !plc.step(level) && "PLC_REQUEST_UNCONFIRMED".equals(plc.bootFault())
                    && plc.orders().byId(1).delivered == 3, "更换 CPU 后也须核对交付 " + damage);
            check(h, !plc.guiButton(null, 2), "普通清空变量不能确认回执");
            var config = new CompoundTag();
            plc.writeConfig(config, regs);
            check(h, !config.contains("plc_review") && !config.contains("plc_requests"), "核对状态只属于原机箱");
            plc.readConfig(config, regs);
            plc.loadWithComponents(plc.saveWithFullMetadata(regs), regs);
            plc.setRunning(true);
            check(h, !plc.running() && !plc.step(level) && plc.orders().byId(1).delivered == 3,
                    "重新载入配置、读档都不能重发 " + damage);
            check(h, plc.guiButton(null, 10) && !plc.guiButton(null, 10) && !plc.running()
                    && plc.bootFault().isEmpty() && plc.orders().byId(1).delivered == 3, "确认后仍停机 " + damage);
            plc.setRunning(true);
            check(h, plc.running(), "确认后允许玩家重新启动 " + damage);
        }
        plc.setRunning(false);
        check(h, plc.writeProgramToRom("q := CALL(\"mi:order_count\")\n") && plc.step(level),
                "发出订单查询");
        check(h, plc.saveWithFullMetadata(regs).contains("plc_requests"), "只读请求等待下一轮");
        var cpu = plc.removeItemNoUpdate(plc.cpuSlot());
        plc.setItem(plc.cpuSlot(), cpu);
        check(h, plc.bootFault().isEmpty() && plc.step(level) && !plc.guiButton(null, 10), "重启只读查询无需人工确认");
        h.succeed();
    }

    private static String orderView(GameTestHelper h, PlcBlock.PlcBlockEntity factory, OrderBook.Lookup view) {
        var writer = new GuiWriter(h.getLevel().registryAccess());
        factory.writeGui(writer, view.id());
        return writer.build().getList("widgets", Tag.TAG_COMPOUND).toString();
    }

    @GameTest(template = TEMPLATE)
    public static void aViewerCanReconcileCompletedAndOffscreenOrders(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        ProcessGameTests.put(h, pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) level.getBlockEntity(pos);
        PlcGameTests.equipStandard(plc);
        plc.setRunning(false);
        for (int i = 1; i <= 8; i++) plc.addOrder("minecraft:iron_ingot " + i);
        check(h, plc.writeProgramToRom("d := CALL(\"mi:order_deliver\", ID := 8, QTY := 8)\n")
                && plc.step(level) && plc.orders().byId(8).done(), "完成第八张订单");
        plc.loadWithComponents(plc.saveWithFullMetadata(regs), regs);
        var before = plc.orders().save();
        var first = new OrderBook.Lookup();
        var second = new OrderBook.Lookup();
        check(h, first.accept("?8") && second.accept(" ? 7 "), "两人可分别查单");
        String finished = orderView(h, plc, first);
        check(h, finished.contains("#8 ") && finished.contains("8/8") && finished.contains("0 → 8")
                && finished.contains("mi.factory.remaining"), "读回已完成订单和入账记录");
        String later = orderView(h, plc, second);
        check(h, later.contains("#7 ") && later.contains("0/7") && !later.contains("#8 ")
                && !later.contains("mi.factory.last_delivery"), "第七张仍在队列，未曾交付");
        for (String invalid : new String[]{"?-8", "?0", "?99999999999999", "?7 4"}) {
            check(h, second.accept(invalid) && orderView(h, plc, second).contains("mi.factory.lookup_hint"),
                    "查单错误不能变成录入或删除 " + invalid);
        }
        check(h, second.accept("?100") && orderView(h, plc, second).contains("mi.error.no_order"), "提示订单不存在");
        check(h, second.accept("?") && second.id() == 0 && !orderView(h, plc, second).contains("#7 ")
                && orderView(h, plc, first).equals(finished), "恢复队列不影响另一位玩家");
        check(h, !first.accept("minecraft:iron_ingot 1") && first.id() == 0 && before.equals(plc.orders().save()),
                "查询未改写订单和回执");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void clearingTheLastOrderKeepsOldRequestsAwayFromNewStock(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var pos = h.absolutePos(new BlockPos(3, 1, 2));
        ProcessGameTests.put(h, pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var factory = (PlcBlock.PlcBlockEntity) level.getBlockEntity(pos);
        factory.addOrder("minecraft:iron_ingot 3");
        var sender = PlcGameTests.plc(h, new BlockPos(2, 1, 2), "d := CALL(\"mi:order_deliver\", ID := 1, QTY := 3);");
        sender.setRunning(false);
        var before = sender.saveWithFullMetadata(regs);
        check(h, sender.step(level) && factory.orders().byId(1).done(), "原订单收满");
        check(h, factory.guiButton(null, 4) && factory.orders().all().isEmpty(), "清理最后一张订单");
        factory.loadWithComponents(factory.saveWithFullMetadata(regs), regs);
        factory.addOrder("minecraft:copper_ingot 12");
        sender.loadWithComponents(before, regs);
        check(h, sender.step(level) && sender.step(level) && factory.orders().all().getFirst().delivered == 0,
                "旧铁锭交付不得登记到新铜锭订单");
        check(h, factory.orders().byId(1) == null && factory.orders().byId(2) != null, "空订单簿仍记得下一个编号");
        factory.addOrder("-2");
        factory.loadWithComponents(factory.saveWithFullMetadata(regs), regs);
        factory.addOrder("minecraft:gold_ingot 3");
        check(h, factory.orders().byId(3) != null, "手工删除后不得复用编号");
        var old = factory.saveWithFullMetadata(regs);
        old.getCompound("orders").remove("next");
        factory.loadWithComponents(old, regs);
        factory.addOrder("minecraft:diamond 1");
        check(h, factory.orders().byId(4) != null, "旧记录缺编号时沿用现有最大值");
        h.succeed();
    }
}
