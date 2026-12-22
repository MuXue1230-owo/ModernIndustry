package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcCpuProfiles;
import io.github.muxue1230.mi.machines.control.plc.PlcHardware;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** M5e：CISC / RISC 架构分叉、数据包周期表、换 CPU 重落地超 ROM 报 HARDWARE、功耗与 .isa 数据点。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcIsaGameTests {
    private PlcIsaGameTests() {}

    @GameTest(template = TEMPLATE, batch = "plc_profiles", timeoutTicks = 120)
    public static void cpuProfilesLoadedAndSwapReLowersRomAndPower(GameTestHelper h) {
        // 1. 核查 5 份数据包周期表均已加载
        for (String id : new String[]{"generic_1", "risc_2", "cisc_2", "risc_3", "cisc_3"}) {
            check(h, PlcCpuProfiles.INSTANCE.all().containsKey(id), "缺少 PLC CPU 数据包周期表：" + id);
        }
        var machine = PlcCpuProfiles.INSTANCE.machine();
        check(h, machine.version() > 0, "schema 2 数据包整批加载失败，仍在使用内置默认表");
        for (var model : CpuModel.values()) {
            var stack = new ItemStack(BuiltInRegistries.ITEM.get(MiConstants.id(model.item)));
            check(h, PlcHardware.modelOf(stack) == model, "处理器实物映射错误 " + model.item);
            var profile = machine.select(model.hardware).profile();
            check(h, profile.prices().size() == model.instructions().size(), "操作码费用缺项 " + model.id);
        }
        check(h, PlcHardware.modelOf(ItemStack.EMPTY) == null && PlcHardware.modelOf(new ItemStack(MiItems.ROM_1.get())) == null,
                "空槽或 ROM 不得认作 CPU");

        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc); // 16 KiB ROM, 16 KiB RAM, RISC I
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.HIGH_SPEED_PROCESSOR.get())); // CISC II

        // Compare ISA budgets on identical guest scans. A separate running loop checks the actual
        // LV draw so an unrelated host scheduling pause cannot turn into a guest watchdog result.
        String loop = "SCAN 2\np := PID(PV := 90, SP := 100, KP := 1, KI := 0.1)\nout := p.OUT;\n";
        StringBuilder code = new StringBuilder("SCAN 2\n");
        for (int i = 1; i <= 20; i++) {
            code.append("p").append(i).append(" := PID(PV := 90, SP := 100, KP := 1, KI := 0.1)\n");
        }
        code.append("out := p1.OUT + p20.OUT;\n");
        String bank = code.toString();
        long[] start = {plc.scans()};
        check(h, plc.writeProgramToRom(loop), "CISC II 单回路 " + plc.buildError());
        plc.setRunning(true);
        h.runAfterDelay(10, () -> {
            checkDraw(h, plc, start[0], 400, 2000);
            var light = plc.currentWatts();
            plc.setRunning(false);
            check(h, plc.writeProgramToRom(bank), "CISC II 下 20 个 PID 应能写入 ROM I " + plc.buildError());
            checkBank(h, plc, light);
            var cisc = io.github.muxue1230.mi.machines.control.plc.PlcRomItem.readImage(plc.getItem(plc.mainRomSlot()));
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "isa") == PlcHardware.Isa.CISC.code, ".isa 应返回 CISC(2)");
            plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
            check(h, !plc.running() && "mi.plc.fault.hardware".equals(plc.fault()) && ReasonCode.HARDWARE.equals(plc.reasonCode()),
                    "换 RISC II 后 CISC 固件应报架构不匹配，romUsed=" + plc.romUsed() + " fault=" + plc.fault());
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "isa") == PlcHardware.Isa.RISC.code, ".isa 应返回 RISC(1)");
            check(h, plc.bootFault().contains("POST_04") && java.util.Arrays.equals(cisc,
                    io.github.muxue1230.mi.machines.control.plc.PlcRomItem.readImage(plc.getItem(plc.mainRomSlot()))),
                    "不能按另一种 CPU 重编译原 ROM " + plc.bootFault());
            check(h, plc.writeProgramToRom(bank), "重编译到 RISC II " + plc.buildError());
            check(h, plc.step(h.getLevel()) && "mi.plc.fault.watchdog".equals(plc.fault()),
                    "RISC II 的浮点软件路径应超时 " + plc.bootFault());
            plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
            check(h, plc.writeProgramToRom(loop), "RISC III 单回路 " + plc.buildError());
            start[0] = plc.scans();
            plc.setRunning(true);
        });
        h.runAfterDelay(25, () -> {
            checkDraw(h, plc, start[0], 600, 3000);
            var light = plc.currentWatts();
            plc.setRunning(false);
            check(h, plc.writeProgramToRom(bank), "重编译到 RISC III " + plc.buildError());
            checkBank(h, plc, light);
            h.succeed();
        });
    }

    private static void checkDraw(GameTestHelper h, PlcBlock.PlcBlockEntity plc, long start, int idle, int full) {
        check(h, plc.running() && plc.scans() >= start + 3 && plc.fault() == null, "自动扫描 " + plc.bootFault());
        check(h, plc.currentWatts() > idle && plc.currentWatts() <= full
                && Math.abs(plc.currentWatts() - plc.cpuSpec().watts(false, plc.lastUsed())) < 0.01,
                "单回路动态功率 " + plc.currentWatts() + " W");
    }

    private static void checkBank(GameTestHelper h, PlcBlock.PlcBlockEntity plc, double light) {
        long start = plc.scans();
        for (int i = 0; i < 8; i++) {
            check(h, plc.step(h.getLevel()) && plc.fault() == null && plc.lastUsed() > 0
                            && plc.lastUsed() < plc.instructionLimit() && plc.scans() == start + i + 1,
                    "20 路 PID 扫描 " + i + " " + plc.bootFault());
        }
        check(h, plc.cpuSpec().watts(false, plc.lastUsed()) > light, "多回路功率应高于单回路");
    }

    /** 验证 ARR_SUM / ARR_FIND / ARR_COPY 在线运行正确。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void arrayBlockOpsExecuteInPlc(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc);
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.HIGH_SPEED_PROCESSOR.get())); // CISC II

        String program = """
                SCAN 2
                VAR a : ARRAY[0..15] OF REAL; b : ARRAY[0..15] OF REAL; END_VAR
                a[0] := 10; a[3] := 42; a[7] := 8;
                n := ARR_COPY(b, 0, a, 0, 16);
                s := ARR_SUM(b, 0, 16);
                idx := ARR_FIND(b, 0, 16, 42);
                """;
        check(h, plc.writeProgramToRom(program.replace("OF REAL", "OF INT")), "整数数组 " + plc.buildError());
        check(h, plc.step(h.getLevel()) && plc.fault() == null && plc.variables().get("s") == 60
                && plc.variables().get("idx") == 3, "CISC II 整数数组应单次完成");
        check(h, plc.writeProgramToRom(program) && plc.step(h.getLevel()) && plc.fault() == null
                && plc.variables().get("n") == 16 && plc.variables().get("s") == 60
                && plc.variables().get("idx") == 3, "CISC II 稀疏浮点数组应单次完成 " + plc.fault());
        String dense = program.replace("a[0] := 10;", "FOR i := 0 TO 15 DO a[i] := 10; END_FOR;");
        check(h, plc.writeProgramToRom(dense) && plc.step(h.getLevel())
                && "mi.plc.fault.watchdog".equals(plc.fault()), "CISC II 超预算的稠密浮点运算应触发看门狗");
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.CISC_CPU_3.get()));
        check(h, plc.writeProgramToRom(program), "CISC III 浮点数组 " + plc.buildError());
        plc.setRunning(true);
        check(h, plc.program().errors().isEmpty(), "ARR_* 程序应无语法错：" + plc.program().errors());
        h.runAfterDelay(15, () -> {
            check(h, plc.variables().getOrDefault("n", 0.0) == 16.0, "ARR_COPY 应返回 16");
            check(h, plc.variables().getOrDefault("s", 0.0) == 60.0, "ARR_SUM 应为 60，实际 " + plc.variables().get("s"));
            check(h, plc.variables().getOrDefault("idx", -1.0) == 3.0, "ARR_FIND 应找到下标 3，实际 " + plc.variables().get("idx"));
            h.succeed();
        });
    }
}
