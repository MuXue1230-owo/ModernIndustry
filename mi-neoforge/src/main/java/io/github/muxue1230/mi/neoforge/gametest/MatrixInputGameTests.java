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

    private static final class Console {
        final GameTestHelper h;
        final PlcBlockEntity hub;
        final ServerPlayer a, b;
        final BlockPos at;
        final int slot;

        Console(GameTestHelper h, int socket, int frame) {
            this.h = h;
            hub = machine(h, 4, 4, true);
            hub.setItem(hub.cpuSlot(), new ItemStack(MiItems.RISC_CPU_2.get()));
            slot = (socket == 0 ? PlcSocket.X0 : PlcSocket.X1).ordinal();
            var input = new ItemStack(MiItems.SPI_HID_CARD.get());
            check(h, hub.canPlaceItem(slot, input), "Keyboard socket " + socket);
            hub.setItem(slot, input);
            check(h, hub.writeProgramToRom("SCAN 1\nv := CALL(\"mi:spi\", SLOT := " + socket
                    + ", FRAME := " + frame + ");\n"), hub.buildError());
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
