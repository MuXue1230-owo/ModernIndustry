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

        // 一份源码，手动为目标处理器重新生成镜像。
        StringBuilder sb = new StringBuilder("SCAN 2\n");
        for (int i = 1; i <= 20; i++) {
            sb.append("p").append(i).append(" := PID(PV := 90, SP := 100, KP := 1, KI := 0.1)\n");
        }
        sb.append("out := p1.OUT + p20.OUT;\n");
        check(h, plc.writeProgramToRom(sb.toString()), "CISC II 下 20 个 PID 应能写入 ROM I " + plc.buildError());
        plc.setRunning(false);
        check(h, plc.step(h.getLevel()) && plc.lastUsed() > 0 && plc.fault() == null, "CISC II 冷启动单步");
        plc.setRunning(true);
        var cisc = io.github.muxue1230.mi.machines.control.plc.PlcRomItem.readImage(plc.getItem(plc.mainRomSlot()));
        check(h, plc.fault() == null, "CISC II 下应无故障：" + plc.fault());
        check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "isa") == PlcHardware.Isa.CISC.code, ".isa 应返回 CISC(2)");

        long[] start = {plc.scans()};
        double[] ciscWatts = {0};
        h.runAfterDelay(10, () -> {
            ciscWatts[0] = plc.currentWatts();
            check(h, ciscWatts[0] >= 400.0, "CISC II 功率应 >= 400 W，实际 " + ciscWatts[0]);

            check(h, plc.scans() > start[0] && plc.lastUsed() > 0 && plc.fault() == null, "CISC II 扫描 " + plc.bootFault());
            plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
            check(h, !plc.running() && "mi.plc.fault.hardware".equals(plc.fault()) && ReasonCode.HARDWARE.equals(plc.reasonCode()),
                    "换 RISC II 后 CISC 固件应报架构不匹配，romUsed=" + plc.romUsed() + " fault=" + plc.fault());
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "isa") == PlcHardware.Isa.RISC.code, ".isa 应返回 RISC(1)");

            check(h, plc.bootFault().contains("POST_04") && java.util.Arrays.equals(cisc,
                    io.github.muxue1230.mi.machines.control.plc.PlcRomItem.readImage(plc.getItem(plc.mainRomSlot()))),
                    "不能按另一种 CPU 重编译原 ROM " + plc.bootFault());
            check(h, plc.writeProgramToRom(sb.toString()), "重编译到 RISC II " + plc.buildError());
            check(h, plc.step(h.getLevel()) && "mi.plc.fault.watchdog".equals(plc.fault()),
                    "RISC II 的浮点软件路径应超时 " + plc.bootFault());
            plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
            check(h, plc.writeProgramToRom(sb.toString()), "重编译到 RISC III " + plc.buildError());
            check(h, plc.step(h.getLevel()) && plc.fault() == null, "RISC III 冷启动单步");
            start[0] = plc.scans();
            plc.setRunning(true);
        });

        h.runAfterDelay(25, () -> {
            check(h, plc.scans() > start[0] && plc.running() && plc.fault() == null
                            && plc.lastUsed() > 0 && plc.lastUsed() < plc.instructionLimit(),
                    "RISC III 的 FPU 应在预算内完成，fault=" + plc.bootFault());
            check(h, plc.currentWatts() >= 600.0 && plc.currentWatts() <= 3000.0, "RISC III 动态功率");
            h.succeed();
        });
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
        check(h, plc.writeProgramToRom(program) && plc.step(h.getLevel())
                && "mi.plc.fault.watchdog".equals(plc.fault()), "CISC II 的软件浮点求和超过一次扫描预算");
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
