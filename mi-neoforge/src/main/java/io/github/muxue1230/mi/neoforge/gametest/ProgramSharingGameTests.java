package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.pipe.ValveBlock;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.control.ProgramCardItem;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcLibrary;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.machines.logic.ProcessMachineLogic;
import io.github.muxue1230.mi.multiblock.block.ControllerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.build;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.F;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.form;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.at;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** M4 程序分享、绑定表、参数覆写、32K 中文安全存档与内置示例包测试（规格 §5.4）。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ProgramSharingGameTests {
    private ProgramSharingGameTests() {}

    /** 绑定表在直接点名读写与 CALL("mi:device_status") 双路径同时生效；#@param 参数可覆写且不改源码。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void bindingsAndParamsWorkAcrossDirectAndCall(GameTestHelper h) {
        BlockPos ctrl = new BlockPos(4, 2, 3);
        ControllerBlockEntity bf = build(h, "brick_furnace", ctrl, F, new int[0]);
        form(h, bf, "砖砌熔炉");
        bf.setLabel("炉子_甲");

        put(h, at(h, ctrl, F, 0, 0, -1), MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos plcPos = h.absolutePos(new BlockPos(4, 2, 1));
        put(h, plcPos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(plcPos);
        PlcGameTests.equipStandard(plc);
        plc.setProgram("""
                #!MI-PLC 1
                #@name 绑定双路径测试
                #@license CC0-1.0
                #@target central
                #@bind 炉 : mi:brick_furnace "待控砖炉"
                #@param 目标温 := 500 "设定温度"

                SCAN 4
                炉.sp := 目标温;
                st := CALL("mi:device_status", DEVICE := "炉");
                """);
        plc.setBindings(Map.of("炉", "炉子_甲"));
        plc.setParamOverrides(Map.of("目标温", 640.0));
        check(h, plc.fault() == null, "类型匹配且无语法错时不应报故障：" + plc.fault() + " errors=" + plc.program().errors());

        h.succeedWhen(() -> {
            double sp = PlcBlock.PlcBlockEntity.dataPoint(bf, "sp");
            double done = plc.variables().getOrDefault("st.DONE", 0.0);
            double ok = plc.variables().getOrDefault("st.OK", 0.0);
            check(h, Math.abs(sp - 640.0) < 1.0, "参数覆写与别名绑定应把砖炉设定值改为 640 °C，实际 " + sp);
            check(h, done > 0.5 && ok > 0.5, "CALL(mi:device_status, DEVICE:=炉) 应经别名解析成功返回，done=" + done + " ok=" + ok);
        });
    }

    /** 绑定设备类型不符时允许保存，但 PLC 置 bind_type 故障且禁止运行。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void bindingTypeMismatchBlocksExecution(GameTestHelper h) {
        BlockPos valvePos = h.absolutePos(new BlockPos(4, 2, 3));
        put(h, valvePos, MiLogistics.VALVE.get().defaultBlockState());
        var valve = (ValveBlock.ValveBlockEntity) h.getLevel().getBlockEntity(valvePos);
        valve.setLabel("主阀");
        valve.setOpening(25);

        put(h, h.absolutePos(new BlockPos(4, 2, 2)), MiControl.DATA_CABLE.get().defaultBlockState());
        BlockPos plcPos = h.absolutePos(new BlockPos(4, 2, 1));
        put(h, plcPos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(plcPos);
        PlcGameTests.equipStandard(plc);
        plc.setProgram("""
                #!MI-PLC 1
                #@name 类型校验测试
                #@license CC0-1.0
                #@bind 炉 : mi:blast_furnace "高炉"

                SCAN 2
                炉.open := 90;
                """);
        plc.setBindings(Map.of("炉", "主阀"));

        h.runAfterDelay(20, () -> {
            check(h, plc.program().errors().isEmpty(), "类型不符仍应允许保存源码");
            check(h, "mi.plc.fault.bind_type".equals(plc.fault()), "绑定类型不符应报 mi.plc.fault.bind_type，实际 " + plc.fault());
            check(h, valve.opening() == 25, "类型不符禁跑期间不应改写阀门开度，实际 " + valve.opening());
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void binaryOnlyBindingsMustSurviveRebootAndRejectOtherChassis(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var valvePos = h.absolutePos(new BlockPos(4, 2, 3));
        put(h, valvePos, MiLogistics.VALVE.get().defaultBlockState());
        var valve = (ValveBlock.ValveBlockEntity) level.getBlockEntity(valvePos);
        valve.setLabel("west");
        put(h, h.absolutePos(new BlockPos(4, 2, 2)), MiControl.DATA_CABLE.get().defaultBlockState());
        var plc = PlcGameTests.plc(h, new BlockPos(4, 2, 1),
                "#!MI-PLC 2\n#@target plc\n#@bind pipe : valve\npipe.open := 90;");
        byte[] image = plc.installedImage();
        var hubPos = h.absolutePos(new BlockPos(2, 2, 1));
        put(h, hubPos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var hub = (PlcBlock.PlcBlockEntity) level.getBlockEntity(hubPos);
        PlcGameTests.equipStandard(hub);
        check(h, hub.installImage(image).startsWith("TARGET_MISMATCH") && hub.installedImage().length == 0,
                "同 ISA 的中控也不可烧录限 PLC 的镜像");
        check(h, plc.installImage(image).isEmpty() && plc.programSource().isEmpty(), "应仅安装固件");
        valve.setOpening(25);
        check(h, !plc.step(level) && !plc.bindFault().isEmpty() && valve.opening() == 25, "无源码也必须核对设备");
        check(h, plc.install("", Map.of("pipe", "west"), Map.of()).isEmpty()
                && java.util.Arrays.equals(image, plc.installedImage()), "绑定不能擦除或修改固件");
        plc.loadWithComponents(plc.saveWithFullMetadata(regs), regs);
        check(h, plc.step(level) && valve.opening() == 90, "重载后以新标签执行无源码固件");
        valve.setLabel("east");
        check(h, !plc.step(level) && !plc.bindFault().isEmpty(), "已绑定设备改名后应禁止提交");
        h.succeed();
    }

    /** 32,000 字中文程序（~96 KB UTF-8）在 PLC 方块实体与程序卡间存盘/读盘不截断、不抛 UTFDataFormatException。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void longChineseProgramRoundTripsNbtAndCard(GameTestHelper h) {
        String header = "#!MI-PLC 1\n#@name 超长中文程序\n#@license CC0-1.0\n";
        String filler = "# 这是一段用于验证超长中文程序分段存储与无截断读写的注释行\n";
        StringBuilder sb = new StringBuilder(header);
        while (sb.length() + filler.length() <= ProgramCardItem.MAX_LENGTH - 16) sb.append(filler);
        sb.append("SCAN 10\nx := 42;\n");
        String big = sb.toString();
        check(h, big.length() > 31_000 && big.length() <= ProgramCardItem.MAX_LENGTH, "测试程序应接近 32,000 字");

        BlockPos plcPos = h.absolutePos(new BlockPos(4, 2, 2));
        put(h, plcPos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(plcPos);
        PlcGameTests.equipStandard(plc);
        plc.setProgram(big);

        ItemStack card = new ItemStack(io.github.muxue1230.mi.machines.MiItems.PROGRAM_CARD.get());
        ProgramCardItem.store(card, "test", big);
        check(h, big.equals(ProgramCardItem.text(card)), "程序卡读写 32K 中文应完整无截断");

        try {
            var regs = h.getLevel().registryAccess();
            CompoundTag saved = plc.saveWithFullMetadata(regs);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            NbtIo.writeCompressed(saved, baos);
            CompoundTag reloaded = NbtIo.readCompressed(new ByteArrayInputStream(baos.toByteArray()), NbtAccounter.unlimitedHeap());
            plc.setProgram("");
            plc.loadWithComponents(reloaded, regs);
            check(h, big.equals(plc.programSource()), "PLC 经 NBT 压缩往返后 32K 中文程序应完全一致");
        } catch (Exception e) {
            throw new RuntimeException("32K 中文 NBT 往返不应抛异常", e);
        }
        h.succeed();
    }

    /** 内置示例数据包 mi_examples 声明为默认关闭（PackSource.FEATURE）；加载的示例全部语法合法，元数据同步不含正文。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 40)
    public static void miExamplesPackDefaultOffAndMetadataOnly(GameTestHelper h) {
        var repo = h.getLevel().getServer().getPackRepository();
        String packId = repo.getAvailableIds().stream().filter(id -> id.contains("mi_examples")).findFirst().orElse(null);
        check(h, packId != null, "内置示例包 mi_examples 应注册到 PackRepository，当前可用：" + repo.getAvailableIds());
        var pack = repo.getPack(packId);
        check(h, pack != null && !pack.getPackSource().shouldAddAutomatically(),
                "mi_examples 必须默认关闭（PackSource.FEATURE，shouldAddAutomatically=false）");
        for (var entry : PlcLibrary.INSTANCE.all()) {
            var parsed = io.github.muxue1230.mi.machines.control.plc.PlcProgram.parse(entry.source(), name -> {
                var id = net.minecraft.resources.ResourceLocation.tryParse(name);
                var dependency = id == null ? null : PlcLibrary.INSTANCE.get(id);
                return dependency == null ? null : new io.github.muxue1230.mi.plc.frontend.ParsedProgram.LibrarySource(
                        dependency.source(), false);
            });
            check(h, parsed.errors().isEmpty(), "示例程序 " + entry.id() + " 应无语法错：" + parsed.errors());
        }
        CompoundTag meta = PlcLibrary.INSTANCE.serializeMetadata();
        check(h, !meta.toString().contains("SCAN 10"), "程序库元数据同步包不得携带程序正文");
        h.succeed();
    }
    @GameTest(template = TEMPLATE)
    public static void cHeaderSourcesLinkOnceAndSurviveBinaryOnlyReboot(GameTestHelper h) {
        var level = h.getLevel();
        var headers = io.github.muxue1230.mi.machines.control.plc.PlcHeaders.INSTANCE;
        String shared = "mi:control/hysteresis.h";
        check(h, headers.files().containsKey(shared) && headers.index().contains(shared + " ")
                && !headers.index().contains("static inline"), "头文件索引应只有名称和摘要");
        var valvePos = h.absolutePos(new BlockPos(4, 2, 3));
        put(h, valvePos, MiLogistics.VALVE.get().defaultBlockState());
        var valve = (ValveBlock.ValveBlockEntity) level.getBlockEntity(valvePos);
        valve.setLabel("west");
        valve.setOpening(25);
        put(h, h.absolutePos(new BlockPos(4, 2, 2)), MiControl.DATA_CABLE.get().defaultBlockState());
        String source = """
                #!MI-PLC 2
                #@language c
                #@target plc
                #include <mi:control/hysteresis.h>
                #include "plant.h"
                static bool enabled;
                void scan(void) {
                    enabled = mi_hysteresis(enabled, mi_read("west.open"), 5.f, HIGH);
                    mi_write("west.open", enabled ? 84.f : 0.f);
                }
                """;
        String packed = new io.github.muxue1230.mi.plc.c.CProject(source, Map.of("plant.h", "#define HIGH 20.f")).pack();
        var plc = PlcGameTests.plc(h, new BlockPos(4, 2, 1), packed);
        plc.setRunning(false);
        for (var model : CpuModel.values()) {
            if (plc.model() != model) {
                var cpu = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(MiConstants.id(model.item));
                plc.setItem(plc.cpuSlot(), new ItemStack(cpu));
                check(h, plc.writeProgramToRom(packed), model.id + " " + plc.buildError());
            }
            var before = PlcRomItem.fingerprints(plc.getItem(plc.mainRomSlot()));
            var image = plc.installedImage();
            plc.loadWithComponents(plc.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
            var chip = plc.getItem(plc.mainRomSlot());
            var after = PlcRomItem.fingerprints(chip);
            check(h, plc.model() == model && before.equals(after) && !after.symbols().isEmpty()
                    && after.image().equals(io.github.muxue1230.mi.plc.runtime.Binary.digest(image)),
                    model.id + " 保存后镜像与符号表应相符");
            System.out.println("[MI-VALVE-ROM] " + model.id + " " + image.length + " " + after.image() + " " + after.symbols());
            valve.setOpening(25);
            check(h, plc.step(level) && valve.opening() == 84, model.id + " 本地阈值与共享回差控制应联动实际阀门 "
                    + valve.opening() + " " + plc.missing() + " " + plc.fault());
            check(h, !plc.writeProgramToRom(source) && plc.buildError().contains("plant.h")
                    && !plc.writeProgramToRom(packed.replace(shared, "other:missing.h"))
                    && plc.buildError().contains("other:missing.h"), "缺少头文件应报告具体名称");
            check(h, java.util.Arrays.equals(plc.installedImage(), image) && plc.programSource().equals(packed)
                    && after.equals(PlcRomItem.fingerprints(chip)), "编译失败应保留上次成功的 ROM 和附件");
            check(h, plc.installImage(image).isEmpty(), "安装独立 MIRM");
            plc.loadWithComponents(plc.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
            valve.setOpening(4);
            check(h, plc.programSource().isEmpty() && plc.step(level) && valve.opening() == 0
                    && PlcRomItem.fingerprints(plc.getItem(plc.mainRomSlot())).symbols().isEmpty(),
                    model.id + " 无源码、无本地附件仍可冷启动");
        }
        h.succeed();
    }
}
