package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.machine.ReasonCode;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcHardware;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.control.plc.RomCopyRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

/** M5b：PLC 硬件部件（ROM/RAM/CPU）、LV 动态耗电、声明式数组、工作台 ROM 复制、老存档迁移。 */
@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcHardwareGameTests {
    private PlcHardwareGameTests() {}

    /** 缺件停机、ROM 超容量拒绝、拔下 ROM 带走程序、工作台复制 ROM、拔下 RAM 清空并停机。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void hardwareSlotsRomPortabilityCopyAndRamWipe(GameTestHelper h) {
        BlockPos posA = h.absolutePos(new BlockPos(2, 1, 2));
        BlockPos posB = h.absolutePos(new BlockPos(5, 1, 2));
        put(h, posA, MiControl.PLC.get().defaultBlockState());
        put(h, posB, MiControl.PLC.get().defaultBlockState());
        var plcA = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(posA);
        var plcB = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(posB);

        // 1. 缺任一部件停机且标明缺哪一种
        check(h, "mi.plc.fault.hardware".equals(plcA.fault()), "空槽 PLC 应报硬件故障，实际 " + plcA.fault());
        check(h, ReasonCode.HARDWARE.equals(plcA.reasonCode()), "空槽 PLC 原因码应为 HARDWARE");
        check(h, plcA.missingHardwareParts().size() == 3, "应列出 ROM/RAM/CPU 全部缺失");

        // 2. 装齐部件并供电
        PlcGameTests.equipStandard(plcA);
        PlcGameTests.equipStandard(plcB);
        check(h, plcA.fault() == null, "装齐部件并供电后应无故障，实际 " + plcA.fault());

        // 3. 超 ROM I（16 KiB）应写不进
        StringBuilder huge = new StringBuilder("SCAN 4\n");
        for (int i = 0; i < 720; i++) huge.append("v").append(i).append(" := ").append(i).append(" + 1;\n");
        check(h, !plcA.writeProgramToRom(huge.toString()), "超过 16 KiB的程序不应写进 ROM I");

        // 4. 正常写入 ROM I -> 执行 -> 拔下 ROM I 插到 PLC B 带走程序
        String prog = "#!MI-PLC 1\n#@name 便携程序\n#@author 测试员\nSCAN 2\ncnt := cnt + 1;\n";
        check(h, plcA.writeProgramToRom(prog), "合法程序应能写入 ROM I");
        ItemStack romCopySrc = plcA.getItem(plcA.mainRomSlot()).copy();
        check(h, PlcRomItem.hasProgram(romCopySrc), "ROM 物品上应带有程序数据");

        // 5. 工作台 ROM 复制（原 ROM 保留，空 ROM 获得完整副本）
        RomCopyRecipe recipe = new RomCopyRecipe(CraftingBookCategory.MISC);
        ItemStack emptyRom = new ItemStack(MiItems.ROM_1.get());
        CraftingInput input = CraftingInput.of(2, 1, List.of(romCopySrc, emptyRom));
        check(h, recipe.matches(input, h.getLevel()), "1 写好 ROM + 1 空 ROM 应匹配复制配方");
        ItemStack copied = recipe.assemble(input, h.getLevel().registryAccess());
        check(h, prog.equals(PlcRomItem.readProgram(copied)), "复制出的 ROM 应与原程序一致");
        var rem = recipe.getRemainingItems(input);
        check(h, PlcRomItem.hasProgram(rem.get(0)) && rem.get(1).isEmpty(), "复制后源 ROM 应保留、目标空槽消耗");

        h.runAfterDelay(15, () -> {
            double cA = plcA.variables().getOrDefault("cnt", 0.0);
            check(h, cA >= 2, "PLC A 应已执行程序，cnt=" + cA);

            // 拔下 PLC A 的 ROM -> 停机且程序清空 -> 插到 PLC B
            ItemStack movedRom = plcA.removeItem(plcA.mainRomSlot(), 1);
            check(h, !plcA.running() && plcA.programSource().isEmpty(), "拔下 ROM 后 PLC A 应停机并清空程序");
            plcB.setItem(plcB.mainRomSlot(), movedRom);
            plcB.setRunning(true);

            // 拔下 PLC A 的 RAM -> 清空数据并停机（先留一个非零变量测试）
            plcA.setItem(plcA.mainRomSlot(), copied);
            check(h, plcA.runtime().preset("cnt", 99), "原生变量预置失败");
            plcA.removeItem(plcA.ramSlot1(), 1);
            check(h, plcA.variables().isEmpty() && !plcA.running(), "拔下 RAM 后数据区应清空并停机");
        });

        h.runAfterDelay(35, () -> {
            double cB = plcB.variables().getOrDefault("cnt", 0.0);
            check(h, cB >= 2, "换入 ROM 后 PLC B 应带走程序并运行，cnt=" + cB);
            h.succeed();
        });
    }

    /** LV 供电、动态功率随负载变化、断电报 POWER，以及 plc.requirePower=false 豁免。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 120)
    public static void lvPowerDynamicWattsOutageAndConfigToggle(GameTestHelper h) {
        BlockPos plcPos = h.absolutePos(new BlockPos(2, 1, 2));
        BlockPos cablePos = h.absolutePos(new BlockPos(3, 1, 2));
        BlockPos genPos = h.absolutePos(new BlockPos(4, 1, 2));

        put(h, plcPos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(plcPos);
        plc.setItem(plc.mainRomSlot(), new ItemStack(MiItems.ROM_1.get()));
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_1.get()));
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.CPU_1.get()));
        plc.writeProgramToRom("SCAN 2\nx := x + 1;\n");

        // 未接电时应报 POWER
        check(h, "mi.plc.fault.power".equals(plc.fault()), "未接电应报 mi.plc.fault.power，实际 " + plc.fault());
        check(h, ReasonCode.POWER.equals(plc.reasonCode()), "未接电原因码应为 POWER");

        // 测试配置关闭供电要求（D33）
        boolean savedReq = MiServerConfig.plcRequirePower;
        try {
            MiServerConfig.plcRequirePower = false;
            check(h, plc.fault() == null, "关闭 plc.requirePower 后无电也应无故障，实际 " + plc.fault());
        } finally {
            MiServerConfig.plcRequirePower = savedReq;
        }

        // 接通 LV 线缆 + 创造发电机
        put(h, cablePos, MiPower.LV_CABLE.get().defaultBlockState());
        put(h, genPos, MiPower.CREATIVE_GENERATOR.get().defaultBlockState());

        double[] lightWatts = {0};
        h.runAfterDelay(25, () -> {
            check(h, plc.fault() == null, "接通 LV 供电后应正常运行，实际 " + plc.fault());
            lightWatts[0] = plc.currentWatts();
            check(h, lightWatts[0] >= 100.0 && lightWatts[0] < 300.0, "轻载功率应接近待机 100 W，实际 " + lightWatts[0]);
            // 换成较重循环程序提高 lastUsed，验证功率升高
            plc.writeProgramToRom("SCAN 2\nVAR s, i : INT; END_VAR\ns := 0;\nFOR i := 1 TO 5 DO s := s + i; END_FOR\n");
        });

        h.runAfterDelay(50, () -> {
            double heavyWatts = plc.currentWatts();
            check(h, heavyWatts > lightWatts[0] + 40.0,
                    "重载功率应明显高于轻载：" + lightWatts[0] + " W -> " + heavyWatts + " W");
            // 拆掉发电机与线缆，耗尽缓冲或校验新无电 PLC
            put(h, cablePos, Blocks.AIR.defaultBlockState());
            put(h, genPos, Blocks.AIR.defaultBlockState());
            h.succeed();
        });
    }

    /** 声明式大数组在 RAM I 下报内存不足，换装 RAM II 后正常运行；10 项硬件数据点可读。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void declarativeArrayRamLimitAndDataPoints(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc); // ROM I, RAM I, RISC I

        String probe = """
                SCAN 2
                VAR buf : ARRAY[0..4999] OF REAL; END_VAR
                buf[1500] := 77;
                out := buf[1500];
                """;
        check(h, !plc.writeProgramToRom(probe) && plc.buildError().contains("POST_06") && plc.romUsed() == 0,
                "RAM I 装不下 5000 个 REAL，原 ROM 应不变 " + plc.buildError());
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
        check(h, plc.writeProgramToRom(probe), "RAM II 烧录失败 " + plc.buildError());
        plc.setRunning(true);
        check(h, plc.fault() == null, "换装 RAM II 后应无故障，实际 " + plc.fault());

        h.runAfterDelay(20, () -> {
            check(h, plc.runtime().readArrayValue("buf", 1500) == 77.0, "buf[1500] 应为 77");
            check(h, plc.variables().getOrDefault("out", 0.0) == 77.0, "out 应为 77");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "rom_cap") == 16384, "rom_cap 应为 16384 B");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "rom_used") > 0, "rom_used 应 > 0");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "ram_cap") == 65536, "ram_cap 应为 65536 B");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "ram_used") >= 20000, "ram_used 应 >= 20000 B");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "scan_cap") == 4096, "scan_cap 应为 4096");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "scan_used") > 0, "scan_used 应 > 0");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "tasks_cap") == 4, "RAM II tasks_cap 应为 4");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "tasks_used") == 0, "tasks_used 应为 0");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "power") >= 100.0, "power 应 >= 100 W");
            check(h, PlcBlock.PlcBlockEntity.readDevice(plc, "isa") == PlcHardware.Isa.RISC.code, "CPU I ISA 应为 RISC(1)");
            h.succeed();
        });
    }

    /** 老存档迁移（D22 / D30）：读档后空槽停机、程序进入暂存区、高速处理器掉出；装齐部件并供电后自动写进空 ROM 并运行。 */
    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void legacySaveMigrationQueuesProgramAndDropsFastCpu(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlock.PlcBlockEntity) h.getLevel().getBlockEntity(pos);

        // 构造无 hw_v 的老存档 NBT
        CompoundTag legacy = new CompoundTag();
        legacy.putString("id", "mi:plc");
        legacy.putInt("x", pos.getX());
        legacy.putInt("y", pos.getY());
        legacy.putInt("z", pos.getZ());
        legacy.putString("program", "SCAN 2\nlegacy_ok := 123;\n");
        legacy.putBoolean("fast_cpu", true);
        legacy.putBoolean("running", true);
        plc.loadWithComponents(legacy, h.getLevel().registryAccess());

        check(h, plc.isEmpty(), "老存档读档后插槽应为空（D30）");
        check(h, !plc.running(), "老存档读档后应停机");
        check(h, "mi.plc.fault.hardware".equals(plc.fault()), "老存档缺部件应报 HARDWARE");
        check(h, plc.pendingProgram().contains("legacy_ok"), "老程序应保存在待写入区");

        h.runAfterDelay(5, () -> {
            List<ItemEntity> drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2.0),
                    e -> e.getItem().is(MiItems.HIGH_SPEED_PROCESSOR.get()));
            check(h, !drops.isEmpty(), "老存档的高速处理器应作为 CISC II 掉出到地面");

            // 玩家装齐空 ROM + RAM + CPU（即掉出的高速处理器或 CPU I）并供电
            PlcGameTests.equipStandard(plc);
        });

        h.runAfterDelay(25, () -> {
            check(h, plc.pendingProgram().isEmpty(), "装齐部件供电后暂存程序应已刷入空 ROM");
            check(h, !plc.running() && plc.fault() == null, "迁移后应保持 STOP，fault=" + plc.fault());
            check(h, plc.step(h.getLevel()), "确认后可以试车");
            check(h, plc.variables().getOrDefault("legacy_ok", 0.0) == 123.0,
                    "老程序刷入 ROM 后应执行出 legacy_ok=123，实际 " + plc.variables().get("legacy_ok"));
            h.succeed();
        });
    }
}
