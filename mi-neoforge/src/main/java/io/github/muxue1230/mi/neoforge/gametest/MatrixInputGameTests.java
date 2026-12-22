package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcSocket;
import io.github.muxue1230.mi.plc.peripheral.SpiHid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

import static io.github.muxue1230.mi.machines.control.plc.MatrixInput.*;
import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.PlcRoomGameTests.machine;
import static io.github.muxue1230.mi.neoforge.gametest.PlcRoomGameTests.operator;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MatrixInputGameTests {
    private MatrixInputGameTests() {}

    private static final String DRIVER = """
            #!MI-PLC 2
            #@target bios
            #@language c
            #include <miplcstd.h>
            void scan(void) {
                int slot = mi_bios_info(MI_HW_INPUT_SLOT);
                if (slot < 0) {
                    mi_bios_input_enable(MI_INPUT_X0 | MI_INPUT_X1);
                    return;
                }
                int word = mi_bios_spi(slot, mi_bios_info(MI_HW_INPUT_FRAME));
                mi_bios_input_reply(word);
            }
            """;

    private static final class Console {
        final GameTestHelper h;
        final PlcBlockEntity hub;
        final ServerPlayer a, b;
        final BlockPos at;
        final int slot;

        Console(GameTestHelper h, int socket, int frame) {
            this(h, socket, frame, DRIVER);
        }

        Console(GameTestHelper h, int socket, int frame, String driver) {
            this(h, socket, frame, driver, 4, 4);
        }

        Console(GameTestHelper h, int socket, int frame, String driver, int x, int z) {
            this.h = h;
            hub = machine(h, x, z, true);
            hub.setItem(hub.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
            slot = (socket == 0 ? PlcSocket.X0 : PlcSocket.X1).ordinal();
            var input = new ItemStack(MiItems.SPI_HID_CARD.get());
            check(h, hub.canPlaceItem(slot, input), "Keyboard socket " + socket);
            hub.setItem(slot, input);
            check(h, hub.writeProgramToRom("SCAN 1\nv := CALL(\"mi:spi\", SLOT := " + socket
                    + ", FRAME := " + frame + ");\n"), hub.buildError());
            if (!driver.isEmpty()) {
                hub.setItem(hub.biosSlot(), new ItemStack(MiItems.ROM_2.get()));
                String error = hub.installBios(driver);
                check(h, error.isEmpty(), "Input firmware " + error);
            }
            at = hub.getBlockPos().north();
            put(h, at, MiControl.DOT_MATRIX.get().defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
            a = operator(h, at);
            b = operator(h, at);
        }

        void ready() {
            var panel = (DotMatrixBlock.Panel) h.getLevel().getBlockEntity(at);
            check(h, panel.hasInput() && panel.frame().connected(), "No local console " + hub.fault());
        }

        int send(ServerPlayer player, long session, int sequence, Integer... words) {
            return handle(player, new Request(at, session, sequence, 639, 359, List.of(words)));
        }

        int receive() {
            // The request scan still exposes the preceding RX. Only the next
            // scan has consumed the receipt from Post.
            check(h, hub.step(h.getLevel()) && hub.variables().getOrDefault("v.BUSY", 0d) == 1,
                    "SPI request " + hub.variables());
            check(h, hub.step(h.getLevel()) && hub.variables().getOrDefault("v.BUSY", 1d) == 0
                    && hub.variables().getOrDefault("v.OK", 0d) == 1, "SPI receipt " + hub.variables());
            return hub.variables().getOrDefault("v.RX", -1d).intValue();
        }
    }

    @GameTest(template = TEMPLATE)
    public static void theBasicBiosDoesNotAcceptKeyboardOrMouseInput(GameTestHelper h) {
        var c = new Console(h, 0, 0x1000, "");
        h.runAfterDelay(12, () -> {
            var panel = (DotMatrixBlock.Panel) h.getLevel().getBlockEntity(c.at);
            check(h, panel.frame().connected() && !panel.hasInput(), "Factory BIOS advertised input");
            check(h, c.send(c.a, 10, OPEN) == DENIED, "No driver should mean no input session");
            check(h, c.hub.step(h.getLevel()) && c.hub.step(h.getLevel())
                    && c.hub.variables().getOrDefault("v.OK", 1d) == 0, "Raw MAIN read " + c.hub.variables());
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void mainSeesThePlayerBiosResponseAndLosesAccessWhenTheChipIsRemoved(GameTestHelper h) {
        var c = new Console(h, 0, 0x1000, DRIVER.replace("reply(word)", "reply(word == 4161 ? 4162 : word)"));
        h.runAfterDelay(12, () -> {
            c.ready();
            check(h, c.send(c.a, 24, OPEN) == GRANTED && c.send(c.a, 24, 1, 0x1041) == GRANTED, "Input session");
            check(h, c.receive() == SpiHid.RELEASE_ALL && c.receive() == 0x1042, "B did not remap A to B");
            c.hub.removeItem(c.hub.biosSlot(), 1);
            check(h, c.send(c.a, 24, 2, 0x1043) == DENIED && c.send(c.a, 25, OPEN) == DENIED,
                    "B removal leaked the old lease or granted a new one");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 90)
    public static void aKeyCanFinishBiosBeforeMainAndReloadCannotReplayIt(GameTestHelper h) {
        String firmware = DRIVER.replace("mi_bios_input_enable(MI_INPUT_X0 | MI_INPUT_X1);", """
                for (int n = 0; n < 40; n++) {
                    if (mi_bios_spi(0, MI_HID_POP) == (MI_HID_DOWN | 65)) {
                        mi_bios_input_enable(MI_INPUT_X0);
                        return;
                    }
                }
                mi_bios_hold(9);
                """);
        // Stagger the make/break pairs across the four panel sample phases.
        Console[] consoles = new Console[4];
        for (int phase = 0; phase < consoles.length; phase++) {
            var c = consoles[phase] = new Console(h, 0, 0x1000, firmware,
                    2 + (phase & 1) * 4, 2 + (phase >> 1) * 4);
            h.runAfterDelay(12 + phase, () -> {
                c.ready();
                check(h, c.hub.booting() && c.hub.runtime() == null && !c.hub.step(h.getLevel()), "Premature MAIN");
                check(h, c.send(c.a, 40, OPEN) == GRANTED && c.send(c.a, 40, 1, 0x1041, 0x2041) == GRANTED,
                        "B has no keyboard before MAIN");
            });
        }
        for (int t = 13; t <= 22; t++) {
            h.runAfterDelay(t, () -> {
                for (var c : consoles) {
                    c.ready();
                    check(h, c.hub.videoBytes() > 0, "Lost scanout during handoff");
                }
            });
        }
        h.runAfterDelay(23, () -> {
            for (int phase = 0; phase < consoles.length; phase++) {
                var c = consoles[phase];
                check(h, !c.hub.booting() && c.hub.runtime() != null && c.hub.scans() == 0 && !c.hub.running(),
                        "B did not hand off after A " + c.hub.bootFault());
                int word = c.receive();
                check(h, word == 0x2041, "Expected A release at display phase " + phase + ", got " + word);
                check(h, c.send(c.a, 40, 2, 0x1044) == GRANTED, "Lost operator after handoff");
            }
            var c = consoles[0];
            var regs = h.getLevel().registryAccess();
            var saved = c.hub.saveWithFullMetadata(regs);
            check(h, saved.getInt("bios_input") == 1 && saved.getInt("bios_frames") > 0, "Missing service latch");
            c.hub.loadWithComponents(saved, regs);
        });
        h.runAfterDelay(34, () -> {
            var c = consoles[0];
            c.ready();
            check(h, !c.hub.booting() && c.hub.runtime() != null && c.hub.bootFault().isEmpty(),
                    "Replayed the BIOS input wait " + c.hub.bootFault());
            check(h, c.send(c.a, 40, 3, 0x1044) == DENIED && c.send(c.b, 42, OPEN) == GRANTED, "Restored lease");
            check(h, c.receive() == SpiHid.RELEASE_ALL && c.receive() == 0, "Restored keystroke");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void onlyTheOperatorCanSendEdgesAndReleasingDiscardsPendingKeys(GameTestHelper h) {
        var c = new Console(h, 0, 0x1000);
        h.runAfterDelay(12, () -> {
            c.ready();
            check(h, c.send(c.a, 10, 1, 0x1041) == DENIED, "Input before consent");
            check(h, c.send(c.a, 10, OPEN) == GRANTED && c.send(c.b, 12, OPEN) == BUSY, "Exclusive console");
            check(h, c.send(c.b, 10, CLOSE) == DENIED && c.send(c.b, 10, 1, 0x1042) == DENIED, "Forged operator");
            check(h, c.send(c.a, 10, 1, 0x1043, 0x6000) == DENIED, "Partial invalid batch");
            check(h, c.send(c.a, 10, 1, 0x1041, 0x2041, 0x3001, 0x4fff) == GRANTED, "Edges rejected");
            check(h, c.send(c.a, 10, 1, 0x1042) == DENIED, "Replayed batch");
            for (int edge : new int[]{SpiHid.RELEASE_ALL, 0x1041, 0x2041, 0x3001, 0x4fff, 0}) {
                int actual = c.receive();
                check(h, actual == edge, "Expected " + edge + " received " + actual + " " + c.hub.variables());
            }
            check(h, c.send(c.a, 10, 2, 0x1044) == GRANTED && c.send(c.a, 10, CLOSE) == CLOSED, "Release");
            check(h, c.send(c.a, 10, 3, 0x1045) == DENIED, "Late input");
            check(h, c.receive() == SpiHid.RELEASE_ALL && c.receive() == 0, "Old typing escaped");
            check(h, c.send(c.b, 12, OPEN) == GRANTED, "Second operator");
            c.hub.setItem(c.slot, ItemStack.EMPTY);
            check(h, c.send(c.b, 12, 1, 0x1046) == DENIED, "Removed input");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 100)
    public static void aSecondSocketReportsPointerPositionAndExpiresTheLease(GameTestHelper h) {
        var c = new Console(h, 1, 0x5000);
        h.runAfterDelay(12, () -> {
            c.ready();
            c.a.setGameMode(GameType.SPECTATOR);
            check(h, c.send(c.a, 1, OPEN) == DENIED, "Spectator");
            c.a.setGameMode(GameType.SURVIVAL);
            check(h, c.send(c.a, 2, OPEN) == GRANTED, "X1");
            check(h, c.receive() == 639, "Screen coordinates");
            c.a.setPos(Vec3.atCenterOf(c.at.east(12)));
            check(h, c.send(c.a, 2, 1, 0x1041) == DENIED && c.send(c.b, 3, OPEN) == GRANTED, "Out of range");
            check(h, handle(c.b, new Request(c.at, 3, 1, 640, 0, List.of())) == DENIED, "Coordinate overflow");
        });
        h.runAfterDelay(12 + TIMEOUT + 2, () -> {
            check(h, c.send(c.b, 3, 1, 0x1041) == DENIED, "No heartbeat");
            check(h, c.receive() == 0, "Pointer must reset");
            check(h, c.send(c.b, 4, OPEN) == GRANTED, "New lease");
            put(h, c.at, Blocks.AIR.defaultBlockState());
            check(h, c.send(c.b, 4, 1, 0x1041) == DENIED, "Missing panel");
            h.succeed();
        });
    }
}
