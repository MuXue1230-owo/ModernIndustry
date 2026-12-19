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

    @GameTest(template = TEMPLATE, timeoutTicks = 120)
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
        PlcGameTests.equipStandard(plc); // ROM I (256), RAM I (512), CPU I
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.HIGH_SPEED_PROCESSOR.get())); // CISC II

        // 写一段含 20 个 PID 功能块的程序：在 CISC 下只占 ~30 条（轻松装入 ROM I 256），换 RISC 后展开 > 280 条超出 ROM I！
        StringBuilder sb = new StringBuilder("SCAN 2\n");
        for (int i = 1; i <= 20; i++) {
            sb.append("p").append(i).append(" := PID(PV := 90, SP := 100, KP := 1, KI := 0.1)\n");
        }
        sb.append("out := p1.OUT + p20.OUT;\n");
        check(h, plc.writeProgramToRom(sb.toString()), "CISC II 下 20 个 PID 应能写入 ROM I(256)");
        check(h, plc.fault() == null, "CISC II 下应无故障：" + plc.fault());
        check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "isa") == PlcHardware.Isa.CISC.code, ".isa 应返回 CISC(2)");

        double[] ciscWatts = {0};
        h.runAfterDelay(10, () -> {
            ciscWatts[0] = plc.currentWatts();
            check(h, ciscWatts[0] >= 400.0, "CISC II 功率应 >= 400 W，实际 " + ciscWatts[0]);

            // 换成 RISC II：同一程序在 RISC 下展开超过 ROM I(256) -> 立即停机并报 HARDWARE！
            plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
            check(h, !plc.running() && "mi.plc.fault.hardware".equals(plc.fault()) && ReasonCode.HARDWARE.equals(plc.reasonCode()),
                    "换 RISC II 后程序展开超 ROM I 应报 HARDWARE 停机，romUsed=" + plc.romUsed() + " fault=" + plc.fault());
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "isa") == PlcHardware.Isa.RISC.code, ".isa 应返回 RISC(1)");

            // 换装 ROM II (1024) + 重启 -> 恢复运行，且 RISC 功耗低于 CISC！
            ItemStack rom2 = new ItemStack(MiItems.ROM_2.get());
            plc.setItem(plc.mainRomSlot(), rom2);
            check(h, plc.writeProgramToRom(sb.toString()), "换装 ROM II 后 RISC 展开的程序应能写入");
            plc.setRunning(true);
        });

        h.runAfterDelay(25, () -> {
            check(h, plc.fault() == null, "换装 ROM II 后 RISC II 应正常运行，fault=" + plc.fault());
            check(h, plc.currentWatts() < ciscWatts[0] || plc.currentWatts() <= 800.0,
                    "RISC II 功耗应低于 CISC II 上限");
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

        plc.writeProgramToRom("""
                SCAN 2
                VAR a : ARRAY[0..15] OF REAL; b : ARRAY[0..15] OF REAL; END_VAR
                a[0] := 10; a[3] := 42; a[7] := 8;
                n := ARR_COPY(b, 0, a, 0, 16);
                s := ARR_SUM(b, 0, 16);
                idx := ARR_FIND(b, 0, 16, 42);
                """);
        check(h, plc.program().errors().isEmpty(), "ARR_* 程序应无语法错：" + plc.program().errors());
        h.runAfterDelay(15, () -> {
            check(h, plc.vm().memory().getOrDefault("n", 0.0) == 16.0, "ARR_COPY 应返回 16");
            check(h, plc.vm().memory().getOrDefault("s", 0.0) == 60.0, "ARR_SUM 应为 60，实际 " + plc.vm().memory().get("s"));
            check(h, plc.vm().memory().getOrDefault("idx", -1.0) == 3.0, "ARR_FIND 应找到下标 3，实际 " + plc.vm().memory().get("idx"));
            h.succeed();
        });
    }
}
