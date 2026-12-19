package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BoardBiosGameTests {
    private BoardBiosGameTests() {}

    private static PlcBlockEntity board(GameTestHelper h, BlockPos at) {
        put(h, at, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var plc = (PlcBlockEntity) h.getLevel().getBlockEntity(at);
        PlcGameTests.equipStandard(plc);
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
        check(h, plc.writeProgramToRom("n := n + 1;"), plc.buildError());
        plc.setRunning(false);
        return plc;
    }

    @GameTest(template = TEMPLATE)
    public static void separateBootChipSurvivesTransportAndRecovery(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(3, 1, 3));
        var host = board(h, at);
        var primary = host.installedImage();
        var chip = new ItemStack(MiItems.ROM_1.get());
        var secondary = new ItemStack(MiItems.ROM_2.get());
        check(h, PlcRomItem.writeImage(secondary, primary, ""), "Recovery media");
        PlcRomItem.setRescue(secondary, true);
        host.setItem(host.libRomSlot(), secondary);
        check(h, host.biosSlot() == 13 && host.canPlaceItem(13, chip) && !host.canPlaceItem(13, secondary)
                && !host.canPlaceItem(13, host.getItem(0)), "Only a blank or typed BIOS chip belongs in B");
        host.setItem(host.biosSlot(), chip);
        var display = at.relative(Direction.NORTH);
        put(h, display, MiControl.DOT_MATRIX.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        var panel = (Panel) level.getBlockEntity(display);
        String listing = BoardBios.diagnosticSource(CpuModel.RISC_3.hardware);
        String result = host.installBios(listing);
        check(h, result.isEmpty() && host.biosSource().equals(listing) && !host.running(), "BIOS burn " + result);
        var bytes = host.installedBios();
        var spare = new ItemStack(MiItems.ROM_1.get());
        check(h, PlcRomItem.copyInto(host.getItem(13), spare) && PlcRomItem.bios(spare)
                && !host.canPlaceItem(0, spare) && !host.canPlaceItem(1, spare), "Keep the B role when copying");
        check(h, !host.installImage(bytes).isEmpty() && !host.installBiosImage(primary).isEmpty(), "No cross-bank burns");
        var bad = bytes.clone();
        bad[bad.length - 1] ^= 1;
        check(h, !host.installBiosImage(bad).isEmpty()
                && !host.installBios(BoardBios.diagnosticSource(CpuModel.CISC_3.hardware)).isEmpty()
                && !host.installBios("#!MI-PLC 2\n#@language risc_asm\n#@target bios\n.global main\nmain: B main").isEmpty()
                && Arrays.equals(bytes, host.installedBios()) && host.biosSource().equals(listing),
                "CRC, wrong CPU and a boot loop must leave B untouched");
        check(h, host.installBiosImage(bytes).isEmpty() && host.biosSource().isEmpty(), "Binary only BIOS");
        h.runAfterDelay(9, () -> {
            check(h, panel.frame().connected() && hasInk(panel, 130, 198), "Diagnostic bank paints the panel");
            check(h, host.step(level), "User program takes control " + host.bootFault());
            var state = host.saveWithFullMetadata(level.registryAccess());
            check(h, !state.getString("bios_digest").isBlank(), "Saved boundary identifies both banks");
            host.loadWithComponents(state, level.registryAccess());
            check(h, host.runtime() != null && host.bootFault().isEmpty() && host.step(level), "Warm startup");
            var plan = new CompoundTag();
            host.writeConfig(plan, level.registryAccess());
            check(h, !plan.contains("bios_digest") && !plan.contains("Items") && !plan.contains("video_regs"),
                    "Configuration carries no BIOS chip, video contents or boot state");
            host.removeItem(host.biosSlot(), 1);
        });
        h.runAfterDelay(17, () -> {
            check(h, panel.frame().connected() && hasInk(panel, 4, 36) && !hasInk(panel, 36, 360),
                    "Built-in firmware only keeps its short status line");
            check(h, Arrays.equals(primary, host.installedImage()) && host.step(level)
                    && Arrays.equals(primary, PlcRomItem.readImage(host.getItem(1))) && PlcRomItem.rescue(host.getItem(1)),
                    "Removing B recovers the board without changing either user chip");
            h.succeed();
        });
    }

    private static boolean hasInk(Panel panel, int from, int to) {
        for (int y = from; y < to; y++) for (int x = 0; x < 640; x++) if (panel.frame().lit(x, y)) return true;
        return false;
    }

    @GameTest(template = TEMPLATE)
    public static void nativeBootPolicyCanHoldTheBoard(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(2, 1, 2));
        var host = board(h, at);
        var program = host.installedImage();
        host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_1.get()));
        String hold = """
                #!MI-PLC 2
                #@target bios
                #@language c
                #include <miplcstd.h>
                void scan(void) {
                    if (mi_bios_main(0) == 77 && mi_bios_info(MI_HW_EXPANSION_MASK) == 0) {
                        mi_print("INSERT CARD");
                        mi_bios_hold(42);
                    }
                }
                """;
        var result = host.installBios(hold);
        check(h, result.isEmpty() && host.runtime() == null && host.bootFault().equals("BIOS_HOLD 42"), "Policy " + result);
        host.setRunning(true);
        check(h, !host.running() && !host.step(level) && Arrays.equals(program, host.installedImage()), "A held board cannot scan");
        var bios = host.removeItem(host.biosSlot(), 1);
        check(h, host.step(level), "Removing the policy restores normal POST");
        host.setItem(host.cpuSlot(), new ItemStack(MiItems.CISC_CPU_3.get()));
        host.setItem(host.biosSlot(), bios);
        check(h, host.bootFault().startsWith("BIOS_POST POST_04") && host.runtime() == null, "Wrong BIOS architecture");
        var other = at.east();
        put(h, other, MiControl.PLC.get().defaultBlockState());
        var plc = (PlcBlockEntity) level.getBlockEntity(other);
        check(h, plc.biosSlot() == -1 && !plc.canPlaceItem(plc.mainRomSlot(), bios)
                && !plc.installBios(hold).isEmpty(), "Regular PLC has no B socket");
        h.succeed();
    }
}
