package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcProgram;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** ST 函数、功能块、递归、库 ROM 独立容量与热拔停机。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcSubroutineGameTests {
    private PlcSubroutineGameTests() {}

    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void transitiveDataPackLibrariesCompileOnTheController(GameTestHelper h) {
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        put(h, pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc);
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.CISC_CPU_3.get()));
        check(h, plc.writeProgramToRom("""
                #!MI-PLC 2
                #@language st
                #@use mi:st/percent
                SCAN 4
                VAR pct, clipped, empty : INT; END_VAR
                pct := PercentOf(15, full := 20);
                clipped := ClampInt(111);
                empty := PercentOf(1, 0);
                """), "ST module build " + plc.buildError());
        plc.setRunning(true);
        h.succeedWhen(() -> {
            check(h, plc.fault() == null, "ST module fault " + plc.fault());
            check(h, plc.variables().getOrDefault("pct", -1.0) == 75
                    && plc.variables().getOrDefault("clipped", -1.0) == 100
                    && plc.variables().getOrDefault("empty", -1.0) == 0, "ST module results " + plc.variables());
        });
    }

    /** 递归使用物理栈，16 KiB SRAM 也能算出 10!。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void customFunctionBlockAndRecursiveCalls(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc);
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.CISC_CPU_3.get()));

        check(h, plc.writeProgramToRom("""
                SCAN 2
                FUNCTION fact : REAL
                  VAR_INPUT n : REAL; END_VAR
                  IF n <= 1 THEN fact := 1; ELSE fact := n * fact(n - 1); END_IF
                END_FUNCTION
                FUNCTION_BLOCK 计数块
                  VAR_OUTPUT v : REAL; END_VAR
                  v := v + 1;
                END_FUNCTION_BLOCK
                VAR c : 计数块; END_VAR
                c();
                out_c := c.v;
                out_f := fact(depth);
                """), "递归程序烧录失败 " + plc.buildError());
        plc.setRunning(true);
        check(h, plc.program().errors().isEmpty(), "程序应无语法错：" + plc.program().errors());
        check(h, plc.force("depth", 10), "递归输入");

        h.runAfterDelay(10, () -> {
            check(h, plc.fault() == null && plc.variables().getOrDefault("out_f", 0.0) == 3628800.0,
                    "16 KiB SRAM 应能计算 10!，实际 " + plc.variables().get("out_f") + " " + plc.fault());
            plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
            check(h, plc.force("depth", 6), "递归输入");
            plc.setRunning(true);
        });

        h.runAfterDelay(30, () -> {
            check(h, plc.fault() == null, "换 RAM II 后应正常运行，实际 " + plc.fault());
            check(h, plc.variables().getOrDefault("out_f", 0.0) == 720.0, "6! 应为 720，实际 " + plc.variables().get("out_f"));
            check(h, plc.variables().getOrDefault("out_c", 0.0) >= 3.0, "功能块实例应跨扫描累加，实际 " + plc.variables().get("out_c"));
            h.succeed();
        });
    }

    /** 工厂中控库 ROM（D32）：#@use 从槽 1 库 ROM 引用函数，不占主 ROM 容量；拔下库 ROM 立即停机报 HARDWARE。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void factoryControllerLibraryRomAndHotUnplug(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var fc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(fc);

        // 准备库 ROM 并插进中控槽 1
        String libSrc = """
                #!MI-PLC 1
                #@name 温控库
                FUNCTION 限幅 : REAL
                  VAR_INPUT x, lo, hi : REAL; END_VAR
                  限幅 := MIN(MAX(x, lo), hi);
                END_FUNCTION
                """;
        ItemStack libRom = new ItemStack(MiItems.ROM_1.get());
        var library = io.github.muxue1230.mi.plc.codegen.PlcToolchain.compile(fc.model().hardware, libSrc);
        check(h, PlcRomItem.writeImage(libRom, library.image(), libSrc), "库片烧录");
        fc.setItem(fc.libRomSlot(), libRom);

        String mainSrc = """
                #!MI-PLC 1
                #@use 温控库
                SCAN 2
                y := 限幅(150, 0, 100);
                """;
        check(h, fc.writeProgramToRom(mainSrc), "主程序应能写入主 ROM");
        check(h, fc.program().errors().isEmpty(), "引用库 ROM 应无语法错：" + fc.program().errors());
        check(h, fc.program().usesExternalRom(), "应标记使用了中控库 ROM");

        h.runAfterDelay(15, () -> {
            check(h, fc.variables().getOrDefault("y", 0.0) == 100.0, "库 ROM 函数应算出 y=100，实际 " + fc.variables().get("y"));

            // 拔下库 ROM -> 引用它的程序立即停机，原因码 HARDWARE
            ItemStack removed = fc.removeItem(fc.libRomSlot(), 1);
            check(h, !fc.running(), "拔下库 ROM 后中控应立即停机");
            check(h, "mi.plc.fault.hardware".equals(fc.fault()) && ReasonCode.HARDWARE.equals(fc.reasonCode()),
                    "拔下库 ROM 后应报 HARDWARE 故障，实际 fault=" + fc.fault());

            var rescue = removed.copy();
            PlcRomItem.setRescue(rescue, true);
            fc.setItem(fc.libRomSlot(), rescue);
            fc.setRunning(true);
            check(h, !fc.running() && fc.runtime() == null && fc.bootFault().startsWith("MISSING_LIBRARY"),
                    "恢复片即使含有同名同内容的库也不得代替库片");
            fc.removeItem(fc.libRomSlot(), 1);
            // 插回库 ROM -> 故障清除并可重新运行
            fc.setItem(fc.libRomSlot(), removed);
            fc.setRunning(true);
            check(h, fc.fault() == null, "插回库 ROM 后应无故障，实际 " + fc.fault());
            h.succeed();
        });
    }
}
