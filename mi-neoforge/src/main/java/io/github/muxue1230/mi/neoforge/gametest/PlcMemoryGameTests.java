package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcNvramItem;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.gui.DeviceMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcMemoryGameTests {
    private PlcMemoryGameTests() {}

    private static final String COUNTER = """
            VAR RETAIN n : INT := 5; END_VAR
            n := n + 1;
            volatileCount := volatileCount + 1;
            """;

    private static PlcBlockEntity withChip(GameTestHelper h, int x, ItemStack chip) {
        var plc = PlcGameTests.plc(h, new BlockPos(x, 1, 2), "test := 1;");
        plc.setRunning(false);
        check(h, !plc.writeProgramToRom(COUNTER) && plc.buildError().startsWith("POST_08_"),
                "缺少保持存储器应拒绝写入 " + plc.buildError());
        check(h, !plc.insertHardware(chip), "无背板禁止插入保持存储器");
        check(h, plc.insertHardware(new ItemStack(MiItems.PLC_BACKPLANE.get())) && plc.insertHardware(chip), "安装背板及芯片");
        check(h, plc.writeProgramToRom(COUNTER), "写入带保持量的程序 " + plc.buildError());
        return plc;
    }

    private static double n(PlcBlockEntity plc) {
        return plc.variables().getOrDefault("n", -1d);
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 80)
    public static void stTextSurvivesOnlyOnTheRetainChip(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var plc = PlcGameTests.plc(h, new BlockPos(2, 1, 2), "test := 1;");
        plc.setRunning(false);
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.CISC_CPU_3.get()));
        check(h, plc.insertHardware(new ItemStack(MiItems.PLC_BACKPLANE.get()))
                && plc.insertHardware(new ItemStack(MiItems.FRAM_1.get())), "FRAM installation");
        check(h, plc.writeProgramToRom("""
                #!MI-PLC 2
                #@language st
                FUNCTION Label : STRING[8]
                  VAR_INPUT name : STRING[3]; END_VAR
                  RETURN CONCAT('A-', name);
                END_FUNCTION
                VAR RETAIN saved : STRING[8] := 'old'; END_VAR
                VAR live : STRING[8]; n : INT; END_VAR
                live := Label('水泵');
                saved := live;
                n := LEN(live);
                """), "STRING flash " + plc.buildError());
        check(h, plc.step(level) && plc.variables().getOrDefault("n", 0.0) == 4, "run the native ST image");
        check(h, "A-水泵".equals(plc.textVariables(2).get("saved")), "FRAM write " + plc.textVariables(2));
        var warm = plc.saveWithFullMetadata(regs);
        plc.loadWithComponents(warm, regs);
        check(h, "A-水泵".equals(plc.textVariables(2).get("live")), "restore SRAM");
        warm.putLong("energy", 0);
        plc.loadWithComponents(warm, regs);
        h.runAfterDelay(4, () -> {
            check(h, plc.runtime() == null && plc.textVariables(2).isEmpty(), "clear live text previews on power loss");
            plc.accept(20_000, 0);
        });
        h.runAfterDelay(9, () -> {
            var text = plc.textVariables(2);
            check(h, "A-水泵".equals(text.get("saved")) && "".equals(text.get("live")),
                    "only FRAM should persist " + text);
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void powerLossDropsOnlyUncommittedValues(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var slow = withChip(h, 2, new ItemStack(MiItems.EEPROM_1.get()));
        var fast = withChip(h, 4, new ItemStack(MiItems.FRAM_1.get()));
        for (var plc : new PlcBlockEntity[]{slow, fast}) {
            check(h, n(plc) == 5 && plc.step(level) && n(plc) == 6, "第一次扫描应修改保持量 " + plc.variables());
            var warm = plc.saveWithFullMetadata(regs);
            plc.loadWithComponents(warm, regs);
            check(h, n(plc) == 6 && plc.variables().get("volatileCount") == 1, "正常加载应保留工作副本");
            warm.putLong("energy", 0);
            plc.loadWithComponents(warm, regs);
        }
        h.runAfterDelay(4, () -> {
            for (var plc : new PlcBlockEntity[]{slow, fast}) {
                check(h, plc.runtime() == null && plc.variables().isEmpty(), "断电必须清空运行态");
                var offline = plc.saveWithFullMetadata(regs);
                check(h, offline.getBoolean("power_loss") && !offline.contains("plc_boundary"), "断电不得保存运行边界");
                plc.loadWithComponents(offline, regs);
                check(h, plc.runtime() == null && !plc.step(level), "断电期间读档不得重新 POST");
                plc.accept(20_000, 0);
            }
        });
        h.runAfterDelay(8, () -> {
            check(h, n(slow) == 5 && n(fast) == 6, "EEPROM 回退，FRAM 逐扫描保持 " + n(slow) + "/" + n(fast));
            check(h, fast.variables().get("volatileCount") == 0 && slow.variables().get("volatileCount") == 0, "掉电后 SRAM 清零");
            check(h, slow.step(level) && n(slow) == 6, "恢复后再扫一次");
        });
        h.runAfterDelay(32, () -> {
            var chip = slow.removeItem(slow.nvramSlot(0), 1);
            check(h, ((PlcNvramItem) chip.getItem()).read(chip).writes(0) == 1, "20 tick 检查只写一次");
            check(h, !slow.running() && slow.runtime() == null, "拔掉必需芯片后停机");
            var cfg = new CompoundTag();
            fast.writeConfig(cfg, regs);
            check(h, !cfg.contains("mi_nvram") && !cfg.contains("Items") && !cfg.contains("basic_image"),
                    "不可将 NVRAM/FRAM 复制进结构");
            fast.removeItem(fast.nvramSlot(0), 1);
            check(h, fast.insertHardware(chip) && n(fast) == 6, "EEPROM 实体应携带已提交数据");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void optionalClockBChipRunsTheSameMainWithoutOverwritingInitialValues(GameTestHelper h) {
        var level = h.getLevel();
        var host = PlcGameTests.plc(h, new BlockPos(4, 1, 3), "test := 1;");
        host.setRunning(false);
        host.setItem(host.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
        host.setItem(host.ramSlot1(), new ItemStack(MiItems.RAM_1M.get()));
        host.setItem(host.mainRomSlot(), new ItemStack(MiItems.ROM_2.get()));
        var bank = new StringBuilder("SCAN 2\nVAR initial := 5\n");
        for (int i = 1; i <= 20; i++)
            bank.append("p").append(i).append(" := PID(PV := 90, SP := 100, KP := 1, KI := 0.1)\n");
        bank.append("out := p1.OUT + p20.OUT;\n");
        check(h, host.writeProgramToRom(bank.toString()), host.buildError());
        byte[] before = PlcRomItem.readImage(host.getItem(host.mainRomSlot()));
        int nominal = host.instructionLimit();
        check(h, host.step(level) && "mi.plc.fault.watchdog".equals(host.fault()), "Stock RISC II watchdog");
        host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_2.get()));
        String error = host.installBios("""
                #!MI-PLC 2
                #@target bios
                #@language c
                #include <miplcstd.h>
                void scan(void) {
                    mi_reg_write(MI_CPU_HZ, mi_reg_read(MI_CPU_MAX));
                    mi_reg_write(MI_BOARD_CONTROL, MI_KEEP_CLOCK);
                }
                """);
        check(h, error.isEmpty(), "B " + error);
        check(h, host.instructionLimit() == 400_000 && host.step(level) && host.fault() == null
                        && host.lastUsed() > nominal && host.variables().getOrDefault("initial", -1d) == 5,
                "Clock-only 20 PID scan " + host.fault() + " " + host.lastUsed() + "/" + host.instructionLimit());
        System.out.println("[MI-CLOCK-HANDOFF] RISC II stock=" + nominal + " 4MHz=" + host.instructionLimit()
                + " cycles=" + host.lastUsed() + " initial=" + host.variables().get("initial"));
        var regs = level.registryAccess();
        host.loadWithComponents(host.saveWithFullMetadata(regs), regs);
        check(h, host.instructionLimit() == 400_000 && host.step(level) && host.fault() == null,
                "Warm clock lost after restore");
        host.removeItem(host.biosSlot(), 1);
        check(h, host.instructionLimit() == nominal && java.util.Arrays.equals(before,
                PlcRomItem.readImage(host.getItem(host.mainRomSlot()))), "Removing B changed MAIN or kept the clock");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void clockWaitStatesAndTopPageSurviveAFullBackplane(GameTestHelper h) {
        var level = h.getLevel();
        var host = withChip(h, 3, new ItemStack(MiItems.FRAM_8.get()));
        host.setItem(host.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
        host.setItem(host.mainRomSlot(), new ItemStack(MiItems.ROM_2.get()));
        String test = """
                #!MI-PLC 2
                #@language risc_asm
                #@isa risc
                .global main
                main:
                    MOV R1, #0xf380
                    MOV R2, #16000000
                    STR R2, [R1]
                    MOV R1, #0x9000
                    LDR R0, [R1]
                    STR R0, [R1]
                    HLT
                """;
        int[] speeds = {1, 4, 8, 16};
        int[] cycles = new int[speeds.length];
        int i = 0;
        for (var ram : java.util.List.of(MiItems.RAM_3, MiItems.RAM_1M, MiItems.RAM_8M, MiItems.RAM_64M)) {
            host.setItem(host.ramSlot1(), new ItemStack(ram.get()));
            check(h, host.writeProgramToRom(test), host.buildError());
            check(h, host.step(level) && host.step(level) && host.fault() == null, "运行测速程序 " + host.fault());
            var machine = host.runtime().machine();
            var bus = machine.bios().cpu().bus();
            check(h, bus.read(0xf380, 4) == 16_000_000 && bus.read(0xf388, 4) == speeds[i] * 1_000_000
                    && host.instructionLimit() == 800_000 * machine.layout().scanTicks(), "16 MHz 与总线频率");
            cycles[i] = host.lastUsed();
            check(h, cycles[i] > 0 && (i == 0 || cycles[i - 1] > cycles[i]), "同一对读写等待周期应递减 "
                    + java.util.Arrays.toString(cycles));
            i++;
        }
        System.out.println("[MI-BOARD-CLOCK] RISC III 16 MHz, SRAM 1/4/8/16 MHz cycles "
                + java.util.Arrays.toString(cycles));
        check(h, host.insertHardware(new ItemStack(MiItems.RAM_1M.get()))
                && host.runtime().machine().bios().cpu().bus().read(0xf388, 4) == 4_000_000, "混装以最慢的条为准");
        host.setItem(host.upsSlot() + 1, new ItemStack(MiItems.RAM_64M.get()));
        check(h, host.insertHardware(new ItemStack(MiItems.RAM_64M.get()))
                && host.insertHardware(new ItemStack(MiItems.RAM_64M.get()))
                && !host.insertHardware(new ItemStack(MiItems.RAM_64M.get()))
                && host.ramCapacity() == 256 * 1024 * 1024, "背板满配 4 × 64 MiB");
        var bus = host.runtime().machine().bios().cpu().bus();
        bus.write(0x9000, 4, 0x1ffff003);
        bus.write(0xf300, 4, 0x9000);
        bus.write(0xf304, 4, 0xa000);
        bus.write(0xf308, 4, 1);
        bus.write(0xafff, 1, 221);
        var regs = level.registryAccess();
        var saved = host.saveWithFullMetadata(regs);
        bus.write(0xafff, 1, 42);
        host.loadWithComponents(saved, regs);
        var restored = host.runtime().machine().bios().cpu().bus();
        check(h, host.ramCapacity() == 256 * 1024 * 1024 && restored.read(0xafff, 1) == 221
                && restored.read(0xf388, 4) == 16_000_000, "重载后恢复最后一个字节和页表");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void backplaneCapacityAndShiftClickRespectPhysicalSlots(GameTestHelper h) {
        var plc = withChip(h, 3, new ItemStack(MiItems.FRAM_8.get()));
        check(h, plc.mainRomSlot() == 0 && plc.ramSlot1() == 1 && plc.cpuSlot() == 2, "原主槽索引应稳定");
        check(h, plc.insertHardware(new ItemStack(MiItems.RAM_3.get()))
                && plc.insertHardware(new ItemStack(MiItems.RAM_3.get()))
                && plc.insertHardware(new ItemStack(MiItems.RAM_128.get())), "四条 SRAM");
        check(h, plc.ramCapacity() == (640 + 16) * 1024 && plc.maxTasks() == 16
                && plc.runtime() != null, "低区与扩展区恰好装满，应通过 POST " + plc.bootFault());
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_32.get()));
        check(h, plc.ramCapacity() == 672 * 1024 && plc.runtime() != null, "超出旧窗口的安装容量应可分页使用");
        var bus = plc.runtime().machine().bios().cpu().bus();
        check(h, bus.layout().extendedRam() == 640 * 1024 && bus.layout().highRam() == 16384,
                "保留旧地址别名，额外容量只计算一次");
        bus.write(0x8000, 4, 0x100a7003);
        bus.write(0xf300, 4, 0x8000);
        bus.write(0xf304, 4, 0x100000);
        bus.write(0xf308, 4, 1);
        bus.write(0x100fff, 1, 43);
        check(h, bus.read(0x100fff, 1) == 43, "可写入最后一页");
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_1.get()));
        check(h, plc.insertHardware(new ItemStack(MiItems.EEPROM_1.get())) && plc.runtime() == null,
                "NVRAM 总量 9 KiB 必须拒绝启动");
        plc.removeItem(plc.nvramSlot(1), 1);
        check(h, plc.runtime() != null, "移除多余芯片后应能启动");
        var player = h.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var menu = new DeviceMenu(1, player.getInventory(), plc.getBlockPos(), plc, plc.guiSlots(), DeviceMenu.layoutOf(plc));
        check(h, menu.quickMoveStack(player, plc.backplaneSlot()).isEmpty() && plc.hasBackplane(), "扩展芯片未取出不能拆背板");
        plc.setRunning(true);
        var inv = player.getInventory();
        int before = inv.countItem(MiItems.CPU_1.get());
        check(h, menu.quickMoveStack(player, plc.cpuSlot()).is(MiItems.CPU_1.get()) && !plc.running() && plc.runtime() == null,
                "快捷移出处理器后必须停机");
        check(h, inv.countItem(MiItems.CPU_1.get()) == before + 1 && plc.getItem(plc.cpuSlot()).isEmpty(),
                "背包只应增加一颗 CPU");
        h.succeed();
    }
    @GameTest(template = TEMPLATE)
    public static void upsCoversBlackoutAndHeatTripNeedsReset(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var plc = withChip(h, 3, new ItemStack(MiItems.FRAM_1.get()));
        check(h, plc.insertHardware(new ItemStack(MiItems.PLC_UPS.get())) && plc.backupJoules() == 0, "备用电源应为空");
        check(h, plc.step(level) && n(plc) == 6, "已保存一帧");
        var charged = new int[1];
        h.runAfterDelay(5, () -> {
            charged[0] = plc.backupJoules();
            check(h, charged[0] > 0 && charged[0] <= 1200, "从机箱按 200 J/tick 限速充电");
            check(h, PlcBlockEntity.readDevice(plc, "NVRAM_CAP") == 1024
                    && PlcBlockEntity.readDevice(plc, "NVRAM_WARN") == 0
                    && PlcBlockEntity.readDevice(plc, "UPS") == charged[0], "保持芯片与备用电源数据点");
            var brownout = plc.saveWithFullMetadata(regs);
            brownout.putLong("energy", 0);
            brownout.putDouble("cpu_temp", 90);
            plc.loadWithComponents(brownout, regs);
        });
        h.runAfterDelay(10, () -> {
            check(h, plc.fault() == null && plc.instructionLimit() == 2048
                    && PlcBlockEntity.readDevice(plc, "TEMP") == plc.temperatureC(), "85 °C 以上降频");
            check(h, plc.backupJoules() < charged[0] && plc.backupJoules() > 0
                    && plc.variables().get("volatileCount") == 1, "短暂断电由 UPS 供电并保留 SRAM");
            var hot = plc.saveWithFullMetadata(regs);
            hot.putDouble("cpu_temp", 110);
            hot.putBoolean("running", true);
            plc.loadWithComponents(hot, regs);
        });
        h.runAfterDelay(13, () -> {
            check(h, !plc.running() && "FAULT_OVERHEAT".equals(plc.bootFault()) && plc.instructionLimit() == 0,
                    "过热必须在扫描前停机");
            plc.setRunning(true);
            check(h, !plc.running(), "未降温不得重启");
            var cooled = plc.saveWithFullMetadata(regs);
            cooled.putDouble("cpu_temp", 50);
            plc.loadWithComponents(cooled, regs);
            check(h, !plc.running() && !plc.step(level), "降温不会自行复位");
            plc.setRunning(true);
            check(h, plc.running() && plc.instructionLimit() == 4096 && plc.fault() == null, "手动复位恢复正常预算");
            int remaining = plc.backupJoules();
            var pack = plc.removeItem(plc.upsSlot(), 1);
            check(h, plc.backupJoules() == 0 && plc.insertHardware(pack)
                    && plc.backupJoules() == remaining, "电量随 UPS 实物移动");
            h.succeed();
        });
    }
}
