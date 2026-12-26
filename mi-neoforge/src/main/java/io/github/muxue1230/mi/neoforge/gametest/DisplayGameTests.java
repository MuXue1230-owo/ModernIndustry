package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.DisplayFrame;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.plc.bios.BiosDisplay;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Set;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class DisplayGameTests {
    private DisplayGameTests() {}

    private static Panel panel(GameTestHelper h, BlockPos plc, Direction facing) {
        var pos = plc.relative(facing);
        put(h, pos, MiControl.DOT_MATRIX.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing));
        return (Panel) h.getLevel().getBlockEntity(pos);
    }

    @GameTest(template = TEMPLATE)
    public static void sharedRasterSurvivesWorkerSwapAndReleasesOnSwitch(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var at = h.absolutePos(new BlockPos(3, 2, 3));
        put(h, at, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlockEntity) level.getBlockEntity(at);
        PlcGameTests.equipStandard(plc);
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
        check(h, plc.writeProgramToRom("""
                #!MI-PLC 2
                #@language c
                #@target plc
                #include <miplcstd.h>
                static int n;
                void scan(void) {
                    n = n + 1;
                    if (n == 1) {
                        mi_screen(MI_SCREEN_CLEAR);
                        mi_hline(0, 0, 639, true);
                    } else {
                        mi_pixel(9, 0, false);
                        mi_pixel(639, 359, true);
                    }
                }
                """), "C video program " + plc.buildError());
        plc.setRunning(false);
        var front = panel(h, at, Direction.NORTH);
        var side = panel(h, at, Direction.EAST);
        var seen = new DisplayFrame[]{DisplayFrame.DARK};
        h.runAfterDelay(8, () -> {
            check(h, front.frame().connected() && side.frame().connected() && plc.videoBytes() == 28800,
                    "Two panels should mirror the same 28,800-byte plane");
            check(h, plc.ramUsed() == plc.runtime().ramUsed() + BiosDisplay.BYTES, "One SRAM charge");
            check(h, plc.step(level), "First scan " + plc.bootFault());
        });
        h.runAfterDelay(14, () -> {
            var packet = front.getUpdateTag(regs);
            check(h, packet.getAllKeys().equals(Set.of("signal", "plane")), "Keyframe must contain only pixels");
            seen[0] = DisplayFrame.DARK.receive(packet);
            check(h, seen[0].lit(9, 0) && !seen[0].lit(639, 359) && side.frame().lit(639, 0), "First committed span");
            check(h, plc.step(level), "Second scan " + plc.bootFault());
        });
        h.runAfterDelay(20, () -> {
            var delta = front.getUpdatePacket().getTag();
            check(h, delta.getAllKeys().equals(Set.of("signal", "patch")) && delta.getIntArray("patch").length == 2,
                    "Expect one erasure and one bottom-right pixel");
            var frame = seen[0].receive(delta);
            check(h, frame.lit(8, 0) && !frame.lit(9, 0) && frame.lit(639, 359) && side.frame().lit(639, 359),
                    "Late join and live deltas must agree");
            var state = plc.saveWithFullMetadata(regs);
            plc.loadWithComponents(state, regs);
        });
        h.runAfterDelay(28, () -> {
            check(h, front.frame().lit(639, 359) && !side.frame().lit(9, 0), "Chunk reload must not erase SRAM");
            plc.setDebugEnabled(false);
            check(h, plc.videoBytes() == 0 && plc.ramUsed() == plc.runtime().ramUsed(), "Switch releases exactly the plane");
            var state = plc.saveWithFullMetadata(regs);
            plc.loadWithComponents(state, regs);
            var plan = new CompoundTag();
            plc.writeConfig(plan, regs);
            check(h, !plan.contains("debug_off") && !plan.contains("plc_boundary") && !plan.contains("plane"),
                    "No debug state in copied configuration");
        });
        h.runAfterDelay(36, () -> {
            check(h, !plc.debugEnabled() && !front.frame().connected() && !side.frame().connected(), "Persistent switch");
            plc.setDebugEnabled(true);
            level.setBlockAndUpdate(front.getBlockPos(), Blocks.AIR.defaultBlockState());
        });
        h.runAfterDelay(44, () -> {
            check(h, side.frame().connected() && plc.videoBytes() == BiosDisplay.BYTES, "One remaining viewer");
            level.setBlockAndUpdate(side.getBlockPos(), Blocks.AIR.defaultBlockState());
        });
        h.runAfterDelay(52, () -> {
            check(h, plc.videoBytes() == 0, "Unplugging the last panel releases SRAM");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void gbrScanoutUsesTheActualSramOfAPlayerProgram(GameTestHelper h) {
        var level = h.getLevel();
        var regs = level.registryAccess();
        var at = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, at, MiControl.PLC.get().defaultBlockState());
        var host = (PlcBlockEntity) level.getBlockEntity(at);
        PlcGameTests.equipStandard(host);
        host.setItem(host.ramSlot1(), new ItemStack(MiItems.RAM_1M.get()));
        host.setItem(host.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
        check(h, host.writeProgramToRom("""
                #!MI-PLC 2
                #@language c
                #include <miplcstd.h>
                static int phase;
                void scan(void) {
                    uint32_t frame = MI_RAM_BASE + 65536;
                    mi_reg_write(0x9000, frame + 3);
                    mi_reg_write(MI_MMU, 0x9000);
                    mi_reg_write(MI_MMU + MI_PAGE_FIRST, 0xa000);
                    mi_reg_write(MI_MMU + MI_PAGE_COUNT, 1);
                    volatile uint8_t *p = (volatile uint8_t *)0xa000;
                    if (phase == 0) {
                        p[0] = 255;
                        p[4] = 255;
                        p[8] = 255;
                        p[9] = 125;
                        p[10] = 36;
                        p[11] = 249;
                        mi_reg_write(MI_VIDEO_BASE, frame);
                        mi_reg_write(MI_VIDEO_FORMAT, MI_VIDEO_GBR888);
                    } else {
                        p[4] = 0;
                        mi_reg_write(0x9000, frame + 0xa8000 + 3);
                        p[0xbff] = 201;
                    }
                    phase = phase + 1;
                }
                """), host.buildError());
        host.setRunning(false);
        var front = panel(h, at, Direction.NORTH);
        var side = panel(h, at, Direction.EAST);
        var seen = new DisplayFrame[]{DisplayFrame.DARK};
        h.runAfterDelay(8, () -> {
            check(h, front.frame().connected() && !front.frame().color(), "Stock video mode");
            check(h, host.step(level) && host.fault() == null, "Select direct video " + host.bootFault());
        });
        h.runAfterDelay(15, () -> {
            var key = front.getUpdateTag(regs);
            var frame = seen[0] = DisplayFrame.DARK.receive(key);
            check(h, host.videoBytes() == 691200 && frame.color() && side.frame().color()
                    && frame.abgr(0, 0) == 0xff00ff00 && frame.abgr(1, 0) == 0xffff0000
                    && frame.abgr(2, 0) == 0xff0000ff && frame.abgr(3, 0) == 0xff247df9
                    && frame.abgr(639, 359) == 0xff000000, "G, B, R raster " + host.fault());
            var broken = key.copy();
            broken.remove("plane");
            check(h, !frame.receive(broken).connected(), "Reject a truncated color keyframe");
            check(h, host.step(level) && host.fault() == null, "Draw bottom-right pixel " + host.bootFault());
        });
        h.runAfterDelay(21, () -> {
            var delta = front.getUpdatePacket().getTag();
            var now = seen[0].receive(delta);
            check(h, delta.getIntArray("patch").length == 2 && !now.lit(1, 0)
                    && now.abgr(639, 359) == 0xff0000c9 && side.frame().abgr(639, 359) == 0xff0000c9,
                    "Color erasure and last channel in a live patch");
            delta.putIntArray("patch", new int[]{BiosDisplay.COLOR_BYTES << 8});
            check(h, !now.receive(delta).connected(), "Malformed patches are never partially applied");
            var saved = host.saveWithFullMetadata(regs);
            host.loadWithComponents(saved, regs);
        });
        h.runAfterDelay(32, () -> {
            var now = DisplayFrame.DARK.receive(front.getUpdateTag(regs));
            check(h, now.color() && now.abgr(639, 359) == 0xff0000c9 && now.abgr(3, 0) == 0xff247df9
                    && !now.lit(1, 0), "One shared saved SRAM for both panels");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void removingAResidentColorBChipRestoresTheMonochromeStockRom(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(4, 1, 4));
        put(h, at, MiControl.PLC.get().defaultBlockState());
        var host = (PlcBlockEntity) level.getBlockEntity(at);
        host.setItem(host.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
        host.setItem(host.ramSlot1(), new ItemStack(MiItems.RAM_1M.get()));
        host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_2.get()));
        host.accept(20_000, 0);
        var error = host.installBios("""
                #!MI-PLC 2
                #@language c
                #@target bios
                #include <miplcstd.h>
                void scan(void) {
                    mi_reg_write(MI_BOARD_CONTROL, MI_RESIDENT);
                    mi_reg_write(0x9000, 0x00fa160d);
                    mi_reg_write(MI_VIDEO_BASE, MI_RAM_BASE + 0x1000);
                    mi_reg_write(MI_VIDEO_FORMAT, MI_VIDEO_GBR888);
                }
                """);
        check(h, error.isEmpty(), error);
        var screen = panel(h, at, Direction.WEST);
        h.runAfterDelay(14, () -> {
            check(h, host.booting() && host.runtime() == null && screen.frame().color()
                            && screen.frame().abgr(0, 0) == 0xff160dfa,
                    "B should output its own GBR pixel without MAIN " + displayStatus(host, screen));
            host.removeItem(host.biosSlot(), 1);
        });
        h.runAfterDelay(28, () -> {
            check(h, !host.booting() && host.runtime() == null && screen.frame().connected()
                            && !screen.frame().color() && host.videoBytes() == 28800,
                    "Stock BIOS did not reclaim its one-bit plane " + displayStatus(host, screen));
            host.setDebugEnabled(false);
        });
        h.runAfterDelay(38, () -> {
            check(h, !screen.frame().connected() && host.videoBytes() == 0, "Stock debug output retained a plane");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void continuousScansReceiveDisplayDmaFaultsAndCanAcknowledgeThem(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(4, 1, 4));
        put(h, at, MiControl.PLC.get().defaultBlockState());
        var host = (PlcBlockEntity) level.getBlockEntity(at);
        PlcGameTests.equipStandard(host);
        host.setItem(host.ramSlot1(), new ItemStack(MiItems.RAM_1M.get()));
        host.setItem(host.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
        check(h, host.writeProgramToRom("""
                #!MI-PLC 2
                #@language c
                #include <miplcstd.h>
                MI_SCAN(1);
                int seen, reason, address;
                void scan(void) {
                    if (mi_reg_read(0xf024) & 8192) {
                        seen++;
                        reason = mi_reg_read(MI_FAULT_INFO);
                        address = mi_reg_read(MI_FAULT_ADDR);
                        mi_reg_write(0xf024, 8192);
                        mi_reg_write(MI_VIDEO_FORMAT, MI_VIDEO_OFF);
                    } else if (!seen) {
                        mi_reg_write(0x9000, MI_RAM_BASE + 65536 + MI_PAGE_W);
                        mi_reg_write(MI_IOMMU_DISPLAY + MI_PAGE_TABLE, 0x9000);
                        mi_reg_write(MI_IOMMU_DISPLAY + MI_PAGE_FIRST, 0x200000);
                        mi_reg_write(MI_IOMMU_DISPLAY + MI_PAGE_COUNT, 8);
                        mi_reg_write(MI_VIDEO_BASE, 0x200000);
                        mi_reg_write(MI_VIDEO_FORMAT, MI_VIDEO_MONO);
                    }
                }
                """), host.buildError());
        var screen = panel(h, at, Direction.NORTH);
        host.setRunning(true);
        h.runAfterDelay(26, () -> {
            var vars = host.variables();
            check(h, host.running() && host.scans() > 12 && host.fault() == null, "Continuous scans " + host.fault());
            check(h, vars.getOrDefault("seen", -1d) == 1 && vars.getOrDefault("reason", -1d) == 0x20103
                            && vars.getOrDefault("address", -1d) == 0x200000,
                    "IRQ 13, display master, read denied or duplicate event " + vars);
            check(h, !screen.frame().connected() && host.videoBytes() == 0, "Guest turned off scanout");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void stackReachesThePhysicalPanelBeforeTheBusFault(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, at, MiControl.PLC.get().defaultBlockState());
        var host = (PlcBlockEntity) level.getBlockEntity(at);
        PlcGameTests.equipStandard(host);
        host.setItem(host.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
        host.setItem(host.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
        check(h, host.writeProgramToRom("""
                #!MI-PLC 2
                #@language risc_asm
                #@isa risc
                .global main
                main:
                    MOV R0, #0x55555555
                    MOV R8, #513
                    MOV R9, #1
                again:
                    PUSH {R0,R1,R2,R3,R4,R5,R6,R7}
                    SUB.S R8, R8, R9
                    BNE again
                    HLT
                """), host.buildError());
        host.setRunning(false);
        var screen = panel(h, at, Direction.WEST);
        h.runAfterDelay(8, () -> {
            check(h, screen.frame().connected() && !screen.frame().lit(0, 296), "Start with blank TTY rows");
            check(h, host.step(level), host.bootFault());
        });
        h.runAfterDelay(15, () -> {
            var fault = host.runtime().fault();
            check(h, fault != null && fault.code() == io.github.muxue1230.mi.plc.cpu.CpuFault.Code.FAULT_SEGFAULT
                    && fault.address() == 0x7fe0, "Only the 513th 32-byte push lands below SRAM");
            var frame = screen.frame();
            check(h, frame.connected() && !frame.lit(0, 295) && frame.lit(0, 296)
                            && !frame.lit(1, 296) && frame.lit(2, 296) && frame.lit(384, 359),
                    "The bottom 64 rows must retain the stack bytes from 0x8000 through 0x93ff");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void displayRespectsChipSupplyAndPower(GameTestHelper h) {
        // The PLC renders the BIOS and the panel samples its frame on separate four-tick clocks.
        // Cover all chip-change phases. A state change on the sample tick can miss that sample.
        final int period = 4;
        final int settle = period * 2 + 1;
        int[] completed = {0};
        for (int phase = 0; phase < period; phase++) {
            var level = h.getLevel();
            var at = h.absolutePos(new BlockPos(2 + phase % 2 * 3, 1, 2 + phase / 2 * 3));
            put(h, at, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
            var host = (PlcBlockEntity) level.getBlockEntity(at);
            PlcGameTests.equipStandard(host);
            host.setItem(host.ramSlot1(), new ItemStack(MiItems.RAM_32.get()));
            check(h, host.writeProgramToRom("n := n + 1;"), host.buildError());
            host.setRunning(true);
            var screen = panel(h, at, Direction.SOUTH);
            int swap = 12 + phase;
            h.runAfterDelay(swap, () -> {
                check(h, !screen.frame().connected() && host.videoBytes() == 0 && host.scans() > 0 && host.fault() == null,
                        "Insufficient video memory must not halt a running PLC " + displayStatus(host, screen));
                host.setItem(host.ramSlot2(), new ItemStack(MiItems.RAM_1.get()));
                check(h, host.ramCapacity() == 48 * 1024 && !host.running(), "Chip swap " + displayStatus(host, screen));
            });
            h.runAfterDelay(swap + settle, () -> {
                check(h, screen.frame().connected() && host.videoBytes() == BiosDisplay.BYTES,
                        "48 KiB BIOS console " + displayStatus(host, screen));
                host.removeItem(host.mainRomSlot(), 1);
            });
            h.runAfterDelay(swap + 2 * settle, () -> {
                check(h, host.runtime() == null && screen.frame().connected() && host.videoBytes() == BiosDisplay.BYTES,
                        "Console without user ROM " + displayStatus(host, screen));
                var state = host.saveWithFullMetadata(level.registryAccess());
                state.putLong("energy", 0);
                host.loadWithComponents(state, level.registryAccess());
            });
            h.runAfterDelay(swap + 3 * settle, () -> {
                check(h, host.videoBytes() == 0 && !screen.frame().connected(),
                        "No phantom raster after power loss " + displayStatus(host, screen));
                if (++completed[0] == period) h.succeed();
            });
        }
    }

    private static String displayStatus(PlcBlockEntity host, Panel screen) {
        return host.getBlockPos() + " ram=" + host.ramCapacity() + " video=" + host.videoBytes()
                + " connected=" + screen.frame().connected() + " scans=" + host.scans() + " fault=" + host.fault()
                + " boot=" + host.bootFault() + " watts=" + host.currentWatts();
    }
}
