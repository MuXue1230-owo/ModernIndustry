package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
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
        String failure = plc.installImage(expected);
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
}
