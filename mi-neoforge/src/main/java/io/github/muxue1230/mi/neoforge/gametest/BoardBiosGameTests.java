package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.core.gui.GuiWriter;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.control.plc.PlcSocket;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock.Panel;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.c.CHeaders;
import io.github.muxue1230.mi.plc.c.CProject;
import io.github.muxue1230.mi.plc.codegen.ProgramSourceMap;
import io.github.muxue1230.mi.plc.profile.CpuModel;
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

    private static CompoundTag meta(GameTestHelper h, PlcBlockEntity host) {
        var out = new GuiWriter(h.getLevel().registryAccess());
        host.writeGui(out);
        return out.build().getCompound("plc_meta");
    }

    private static net.minecraft.nbt.ListTag bootErrors(GameTestHelper h, PlcBlockEntity host) {
        return meta(h, host).getList("bios_errors", net.minecraft.nbt.Tag.TAG_COMPOUND);
    }

    @GameTest(template = TEMPLATE)
    public static void rejectedBiosReportsOnlyItsOwnSourceWithoutReplacingEitherChip(GameTestHelper h) {
        var host = board(h, h.absolutePos(new BlockPos(3, 1, 3)));
        host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_1.get()));
        var previous = BoardBios.diagnosticSource(CpuModel.RISC_3.hardware);
        check(h, host.installBios(previous).isEmpty(), "Initial boot");
        var prior = host.installedBios();
        var app = host.installedImage();
        var runtime = host.runtime();
        String root = "#!MI-PLC 2\n#@target bios\n#@language c\n#include \"calc.h\"\nint divisor, result;\n"
                + "void scan(void) { result = ratio(12, divisor); }";
        String edited = new CProject(root, java.util.Map.of("calc.h", "// local\n#error bad setting")).pack();
        check(h, !host.installBios(edited).isEmpty(), "Invalid header");
        var site = bootErrors(h, host).getCompound(0);
        check(h, !site.getBoolean("runtime") && site.getString("source").equals("calc.h")
                && site.getInt("line") == 2 && site.getString("project").equals(ProgramSourceMap.project(edited)),
                "B editor must show the failed draft " + site);
        String header = "static int ratio(int n, int d) {\n    return n / d;\n}\n";
        String bad = new CProject(root, java.util.Map.of("calc.h", header)).pack();
        String error = host.installBios(bad);
        var fault = bootErrors(h, host).getCompound(0);
        check(h, error.startsWith("BIOS_FAULT_DIVIDE_BY_ZERO PC=0x") && fault.getBoolean("runtime")
                && fault.getString("source").equals("calc.h") && fault.getString("msg").equals(error)
                && fault.getString("digest").equals(CHeaders.digest(header)) && fault.getInt("line") == 2
                && fault.getInt("column") == 14 && fault.getInt("end_column") == 15,
                "Point to the failing C division in B " + fault);
        check(h, meta(h, host).getList("errors", net.minecraft.nbt.Tag.TAG_COMPOUND).isEmpty()
                && host.runtime() == runtime && host.bootFault().isEmpty() && host.biosSource().equals(previous)
                && Arrays.equals(prior, host.installedBios()) && Arrays.equals(app, host.installedImage()),
                "A rejected boot must leave the live system alone");
        String fixed = new CProject(root.replace("12, divisor", "12, 3"), java.util.Map.of("calc.h", header)).pack();
        check(h, host.installBios(fixed).isEmpty() && bootErrors(h, host).isEmpty(), "Clear after a good B build");
        var data = meta(h, host);
        check(h, data.getInt("bios_text") > 0 && data.getInt("bios_text") < data.getInt("bios_used")
                && data.getInt("program_text") == host.runtime().machine().layout().programBytes()
                && data.contains("bios_stack_peak"), "Report executable size independently of ROM capacity");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void aBootFaultAfterChangingMainMediaFollowsTheCorrectBChip(GameTestHelper h) {
        var host = board(h, h.absolutePos(new BlockPos(3, 1, 3)));
        host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_1.get()));
        String conditional = """
                #!MI-PLC 2
                #@target bios
                #@language c
                #include <miplcstd.h>
                int bytes, x;
                void scan(void) {
                    bytes = mi_bios_info(MI_HW_MAIN_BYTES);
                    x = 100 / bytes;
                }
                """;
        String rejected = host.installBios(conditional);
        check(h, rejected.isEmpty(), rejected);
        byte[] bytes = host.installedBios();
        var copy = new ItemStack(MiItems.ROM_1.get());
        check(h, PlcRomItem.copyInto(host.getItem(host.biosSlot()), copy), "Copy B to a blank chip");
        var primary = host.removeItem(host.mainRomSlot(), 1);
        var site = bootErrors(h, host).getCompound(0);
        check(h, host.bootFault().contains("BIOS_FAULT_DIVIDE_BY_ZERO") && site.getInt("line") == 8
                && site.getInt("column") == 13 && site.getBoolean("runtime")
                && site.getString("project").equals(ProgramSourceMap.project(conditional)), "Locate a later POST " + site);
        host.setItem(host.biosSlot(), copy);
        check(h, site.equals(bootErrors(h, host).getCompound(0)), "Keep the line table on a B copy");
        var regs = h.getLevel().registryAccess();
        host.loadWithComponents(host.saveWithFullMetadata(regs), regs);
        check(h, site.equals(bootErrors(h, host).getCompound(0)), "Reproduce the boot fault after reload");
        host.setItem(host.mainRomSlot(), primary);
        check(h, host.bootFault().isEmpty() && bootErrors(h, host).isEmpty(), "No stale boot error");
        check(h, host.installBiosImage(bytes).isEmpty()
                && PlcRomItem.fingerprints(host.getItem(host.biosSlot())).symbols().isEmpty(),
                "Reinstall binary without source or stale map");
        host.removeItem(host.mainRomSlot(), 1);
        check(h, host.bootFault().contains("BIOS_FAULT_DIVIDE_BY_ZERO") && bootErrors(h, host).isEmpty(),
                "No stale location for raw firmware");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void diagnosticBiosMatchesTheTargetAfterSavingEveryCpu(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 1, 2));
        put(h, pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
        var host = (PlcBlockEntity) level.getBlockEntity(pos);
        PlcGameTests.equipStandard(host);
        host.setItem(host.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
        var images = new java.util.HashSet<String>();
        for (var model : CpuModel.values()) {
            host.setItem(host.biosSlot(), ItemStack.EMPTY);
            host.setItem(host.mainRomSlot(), new ItemStack(MiItems.ROM_1.get()));
            var cpu = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(MiConstants.id(model.item));
            host.setItem(host.cpuSlot(), new ItemStack(cpu));
            host.setRunning(false);
            check(h, host.writeProgramToRom("n := n + 1;"), model.id + " " + host.buildError());
            host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_1.get()));
            String listing = BoardBios.diagnosticSource(model.hardware);
            String rejection = host.installBios(listing);
            check(h, rejection.isEmpty(), model.id + " B bank " + rejection);
            byte[] image = host.installedBios();
            var saved = host.saveWithFullMetadata(level.registryAccess());
            host.loadWithComponents(saved, level.registryAccess());
            check(h, image.length > 0 && Arrays.equals(image, host.installedBios()) && listing.equals(host.biosSource())
                    && host.step(level) && host.variables().getOrDefault("n", 0d) == 1, model.id + " " + host.bootFault());
            String digest = io.github.muxue1230.mi.plc.runtime.Binary.digest(host.installedBios());
            check(h, images.add(digest), "B bank images must distinguish CPU targets " + model.id);
            var ids = PlcRomItem.fingerprints(host.getItem(host.biosSlot()));
            check(h, ids.image().equals(digest) && !ids.symbols().isEmpty(), "Missing B map " + model.id);
            System.out.println("[MI-BIOS-ROM] " + model.id + " " + image.length + " " + digest + " " + ids.symbols());
        }
        h.succeed();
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
                && Arrays.equals(bytes, host.installedBios()) && host.biosSource().equals(listing),
                "CRC and wrong CPU must leave B untouched");
        check(h, host.installBios("#!MI-PLC 2\n#@language risc_asm\n#@target bios\n.global main\nmain: B main").isEmpty()
                && host.booting() && host.runtime() == null && Arrays.equals(primary, host.installedImage()),
                "A firmware loop owns the CPU without modifying MAIN");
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
        check(h, plc.biosSlot() == 12 && !plc.canPlaceItem(plc.mainRomSlot(), bios)
                && plc.canPlaceItem(plc.biosSlot(), bios), "Ordinary PLC B socket appended after N4");
        PlcGameTests.equipStandard(plc);
        plc.setItem(plc.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
        plc.setItem(plc.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
        plc.setItem(plc.biosSlot(), new ItemStack(MiItems.ROM_1.get()));
        check(h, plc.writeProgramToRom("n := n + 1;"), plc.buildError());
        check(h, plc.installBios(hold).isEmpty() && plc.bootFault().equals("BIOS_HOLD 42"), "Local B firmware");
        plc.removeItem(plc.biosSlot(), 1);
        check(h, !plc.bootFault().startsWith("BIOS_"), "Built-in reset returns after removing B");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void ordinaryBiosWaitsForBoardInterruptsAndResumesItsOwnBoundary(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(3, 1, 3));
        put(h, at, MiControl.PLC.get().defaultBlockState());
        var host = (PlcBlockEntity) level.getBlockEntity(at);
        PlcGameTests.equipStandard(host);
        host.removeItem(host.mainRomSlot(), 1);
        host.setItem(host.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
        host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_2.get()));
        var result = host.installBios("""
                #!MI-PLC 2
                #@target bios
                #@language risc_asm
                .global main
                main:
                    MOVW R1, #0xf020
                    MOVW R0, #2
                    STR R0, [R1]
                    MOVW R0, #0
                    MOVW R2, #1
                    MOVW R3, #12
                    MOVW R4, #0xf380
                    MOV R5, #16000000
                    STR R5, [R4]
                again:
                    WFI
                    ADD R0, R0, R2
                    CMP R0, R3
                    B.NE again
                    SVC #23
                    HLT
                """);
        check(h, result.isEmpty() && host.booting(), "B-only board: " + result + " " + host.bootFault());
        h.runAfterDelay(6, () -> {
            int ticks = meta(h, host).getInt("bios_frames");
            var saved = host.saveWithFullMetadata(level.registryAccess());
            check(h, host.fault() == null && host.hasAllHardware() && host.missingHardwareParts().isEmpty()
                    && host.scanTicks() == 1 && host.instructionLimit() == 800_000
                    && host.lastUsed() > 0 && host.lastUsed() < 1024, "B-only board, selected clock and WFI load");
            check(h, ticks >= 3 && saved.contains("bios_boundary") && !saved.contains("bios_pending"),
                    "Expected a quiescent B-bank snapshot, got " + ticks);
            host.loadWithComponents(saved, level.registryAccess());
            check(h, host.booting() && meta(h, host).getInt("bios_frames") == ticks, "Reset instead of resume");
        });
        h.runAfterDelay(15, () -> {
            check(h, host.bootFault().equals("BIOS_HOLD 12") && !host.booting() && host.scans() == 0,
                    "Firmware did not resume from its interrupt " + host.bootFault());
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void bareBoardUsesAnalogPinsAndPanelBeforeAnyMainIsFitted(GameTestHelper h) {
        var level = h.getLevel();
        var at = h.absolutePos(new BlockPos(4, 2, 4));
        var host = board(h, at);
        host.removeItem(host.mainRomSlot(), 1);
        host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_2.get()));
        host.setItem(PlcSocket.X1.ordinal(), new ItemStack(MiItems.SPI_ANALOG_CARD.get()));
        put(h, at.south(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        put(h, at.north(), MiControl.DOT_MATRIX.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        var panel = (Panel) level.getBlockEntity(at.north());
        String result = host.installBios("""
                #!MI-PLC 2
                #@target bios
                #@language c
                #include <miplcstd.h>
                void scan(void) {
                    if (mi_bios_info(MI_HW_MAIN_CAPACITY) != 0 || mi_bios_main(0) != -1) {
                        mi_bios_hold(40);
                        return;
                    }
                    mi_screen(MI_SCREEN_CLEAR);
                    mi_pixel(317, 201, true);
                    mi_bios_spi(1, MI_PWM_PERIOD | 4);
                    mi_bios_spi(1, MI_PWM_DUTY | 4095);
                    for (int i = 0; i < 20; i++) {
                        if (mi_bios_spi(1, MI_ADC_READ) != 4095) {
                            mi_bios_hold(41);
                            return;
                        }
                    }
                    mi_bios_hold(42);
                }
                """);
        check(h, result.isEmpty() && host.booting() && level.getSignal(at, Direction.WEST) == 0,
                "Dry run touched a live pin " + result + " " + host.bootFault());
        h.runAfterDelay(13, () -> {
            check(h, host.booting() && host.runtime() == null && host.scans() == 0
                    && level.getSignal(at, Direction.WEST) == 15, "B-bank PWM " + host.bootFault());
            check(h, panel.frame().connected() && panel.frame().lit(317, 201) && !panel.frame().lit(318, 201),
                    "Preboot display");
        });
        h.runAfterDelay(29, () -> {
            check(h, host.bootFault().equals("BIOS_HOLD 42") && level.getSignal(at, Direction.WEST) == 0
                    && !host.booting() && host.runtime() == null && host.scans() == 0, "Failed to disarm " + host.bootFault());
            System.out.println("[MI-BOOT] main_slot=empty adc=4095 pwm=0,15,0 pixel=317,201 hold=42 main_scans=0");
            h.succeed();
        });
    }
}
