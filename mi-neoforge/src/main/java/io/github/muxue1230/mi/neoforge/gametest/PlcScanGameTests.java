package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.config.MiConfigurable;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.function.Consumer;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcScanGameTests {
    private PlcScanGameTests() {}

    private static PlcBlockEntity counter(GameTestHelper h, int x, int z, String label, String other) {
        var plc = PlcGameTests.plc(h, new BlockPos(x, 1, z),
                "SCAN 1\nVAR n : INT; END_VAR\nn := n + 1;\nseen := " + other + ".n;");
        plc.setLabel(label);
        return plc;
    }

    @GameTest(template = TEMPLATE)
    public static void crossPlcReadsUsePriorBoundaryInBothPlacementOrders(GameTestHelper h) {
        var a = counter(h, 2, 1, "first", "second");
        var b = counter(h, 3, 1, "second", "first");
        var d = counter(h, 3, 4, "second", "first");
        var c = counter(h, 2, 4, "first", "second");
        var regs = h.getLevel().registryAccess();
        h.runAfterDelay(6, () -> {
            var id = c.chassisId();
            var saved = c.saveWithFullMetadata(regs);
            check(h, saved.getUUID("plc_id").equals(id)
                    && !MiConfigurable.exportSafe(c, regs).contains("plc_id"), "世界身份不参与配置复制");
            c.loadWithComponents(saved, regs);
            check(h, c.chassisId().equals(id), "读档保留机箱顺序");
        });
        h.runAfterDelay(12, () -> {
            for (var plc : new PlcBlockEntity[]{a, b, c, d}) {
                double n = plc.variables().getOrDefault("n", 0d);
                check(h, n >= 8 && plc.variables().getOrDefault("seen", -1d) == n - 1 && plc.scans() == a.scans(),
                        "两种摆放顺序都只能读到上次扫描的值 " + plc.variables() + " " + plc.bootFault());
            }
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void chargingAndLocalScanStillMarkTheChunkForSaving(GameTestHelper h) {
        var level = h.getLevel();
        var plc = PlcGameTests.plc(h, new BlockPos(3, 1, 3), "SCAN 1\nVAR n : INT; END_VAR\nn := n + 1;");
        plc.setRunning(false);
        var emptyPos = h.absolutePos(new BlockPos(4, 1, 3));
        level.setBlockAndUpdate(emptyPos, MiControl.PLC.get().defaultBlockState());
        var empty = (PlcBlockEntity) level.getBlockEntity(emptyPos);
        var chunk = level.getChunkAt(plc.getBlockPos());
        var bufferChunk = level.getChunkAt(emptyPos);
        try {
            chunk.setUnsaved(false);
            check(h, plc.step(level) && chunk.isUnsaved() && plc.variables().get("n") == 1d,
                    "无外部输出的扫描仍须保存 CPU 状态");
            bufferChunk.setUnsaved(false);
            check(h, empty.accept(1, 0) == 1 && bufferChunk.isUnsaved(), "电量变化仍须保存");
        } finally {
            chunk.setUnsaved(true);
            bufferChunk.setUnsaved(true);
        }
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void localForecastCannotPublishAcrossAForceOrStop(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(3, 1, 3));
        level.setBlockAndUpdate(pos, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlockEntity) level.getBlockEntity(pos);
        plc.setItem(plc.mainRomSlot(), new ItemStack(MiItems.ROM_2.get()));
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_64M.get()));
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
        plc.accept(20_000, 0);
        var program = """
                #!MI-PLC 2
                #@language c
                #@target plc
                #include <miplcstd.h>
                MI_SCAN(1);
                int setting, total, count, sum;
                void scan(void) {
                    count++;
                    total += setting;
                    if (!mi_reg_read(MI_CPU_HZ)) mi_reg_write(MI_CPU_HZ, 4000000);
                    sum = 0;
                    int i;
                    for (i = 1; i <= 150; i++) sum += i;
                }
                """;
        check(h, plc.writeProgramToRom(program), plc.buildError());
        plc.setRunning(true);
        var controls = new Consumer<ServerTickEvent.Post>() {
            boolean forced;
            long stopped;
            @Override public void accept(ServerTickEvent.Post event) {
                if (event.getServer() != level.getServer() || plc.scans() == 0) return;
                if (!forced) {
                    forced = plc.force("setting", 7);
                } else if (plc.scans() >= 4 && stopped == 0) {
                    plc.setRunning(false);
                    stopped = plc.scans();
                }
            }
        };
        // The real host has already had the opportunity to start private work.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, ServerTickEvent.Post.class, controls);
        h.runAfterDelay(10, () -> {
            NeoForge.EVENT_BUS.unregister(controls);
            var vars = plc.variables();
            check(h, controls.forced && controls.stopped == 4 && plc.scans() == controls.stopped
                    && !plc.running() && plc.fault() == null && plc.lastUsed() >= 4096
                    && vars.getOrDefault("total", 0d) == 21 && vars.getOrDefault("count", 0d) == 4
                    && vars.getOrDefault("sum", 0d) == 11325,
                    "修改输入或停机后不得提交提前准备的旧结果 " + plc.scans() + " / " + vars + " / " + plc.bootFault());
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void removedHardwareInvalidatesInFlightOutputs(GameTestHelper h) {
        var plc = PlcGameTests.plc(h, new BlockPos(1, 1, 1), "SCAN 1\nn := n + 1;\n[TRUE] -> (SIGNAL 15)");
        var level = h.getLevel();
        plc.setRunning(false);
        check(h, plc.step(level) && plc.signal() == 15 && plc.scans() == 1,
                "单步建立红石输出 " + plc.bootFault() + " / " + plc.signal());
        plc.setRunning(true);
        long oldEpoch = plc.epoch();
        long count = plc.scans();
        var id = plc.chassisId();
        Consumer<LevelTickEvent.Pre> remove = new Consumer<>() {
            @Override public void accept(LevelTickEvent.Pre event) {
                if (!(event.getLevel() instanceof ServerLevel world) || world != level) return;
                NeoForge.EVENT_BUS.unregister(this);
                plc.removeItem(plc.cpuSlot(), 1);
                plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.CPU_1.get()));
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, LevelTickEvent.Pre.class, remove);
        h.runAfterDelay(3, () -> {
            check(h, plc.epoch() > oldEpoch && plc.chassisId().equals(id) && !plc.running()
                    && plc.signal() == 0 && plc.scans() == count, "同型号热插拔必须丢弃尚未提交的输出");
            check(h, plc.variables().getOrDefault("n", -1d) == 0, "旧 CPU 的工作内存不得污染新 CPU");
            h.succeed();
        });
    }
}
