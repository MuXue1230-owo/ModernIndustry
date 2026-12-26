package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.DataNetwork;
import io.github.muxue1230.mi.machines.control.plc.DotMatrixBlock;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.control.plc.PlcSocket;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.runtime.Binary;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.IdentityHashMap;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.PlcRoomGameTests.machine;
import static io.github.muxue1230.mi.neoforge.gametest.PlcRoomGameTests.operator;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcNetworkGameTests {
    private PlcNetworkGameTests() {}

    private static final class Link {
        final GameTestHelper h;
        final PlcBlockEntity hub, line;
        final ServerPlayer player;
        final byte[] image, before;
        final ItemStack old;

        Link(GameTestHelper h, boolean radio) {
            this.h = h;
            hub = machine(h, 0, 4, true);
            line = machine(h, 8, 4, false);
            player = operator(h, pos(4));
            before = line.installedImage();
            old = line.getItem(line.mainRomSlot()).copy();
            // Real linked RISC I firmware including a 12 KiB read-only table, with a valid MIRM header and CRC.
            image = PlcToolchain.compile(CpuModel.RISC_1.hardware, SourceLanguage.RISC_ASM,
                    ".text\n.global main\nmain:\nHLT\n.rodata\nlookup: .space 12288\n").image();
            check(h, image.length > 12288 && image.length < 16384, "Unexpected test image " + image.length);
            var chip = new ItemStack(MiItems.ROM_2.get());
            check(h, PlcRomItem.writeImage(chip, image, ""), "LIB image");
            hub.setItem(hub.libRomSlot(), chip);
            network(false, radio);
            var found = line.room().view(player).getList("rows", Tag.TAG_COMPOUND);
            check(h, found.size() == 1, "Discovery over basic network " + found);
            check(h, line.room().action(player, "pair " + found.getCompound(0).getString("ref")).equals("paired"), "Pairing");
        }

        BlockPos pos(int x) { return h.absolutePos(new BlockPos(x, 2, 4)); }
        void wire(int x, Block block) {
            put(h, pos(x), block.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.X));
        }

        void network(boolean fast, boolean radio) {
            Block port = (fast ? MiControl.FAST_NETWORK_PORT : MiControl.NETWORK_PORT).get();
            Block trunk = (fast ? MiControl.OPTICAL_TRUNK : MiControl.NETWORK_TRUNK).get();
            wire(1, port);
            wire(2, trunk);
            wire(3, (fast ? MiControl.FAST_NETWORK_SWITCH : MiControl.NETWORK_SWITCH).get());
            if (radio) {
                var antenna = (fast ? MiControl.FAST_WIRELESS_BRIDGE : MiControl.MICROWAVE_RELAY).get().defaultBlockState();
                put(h, pos(4), antenna.setValue(BlockStateProperties.FACING, Direction.EAST));
                put(h, pos(5), Blocks.AIR.defaultBlockState());
                put(h, pos(6), antenna.setValue(BlockStateProperties.FACING, Direction.WEST));
            } else {
                for (int x = 4; x <= 6; x++) wire(x, trunk);
            }
            wire(7, port);
        }

        CompoundTag row() { return hub.room().view(player).getList("rows", Tag.TAG_COMPOUND).getCompound(0); }
        void start() {
            String cmd = "flash " + hub.room().view(player).getString("source") + " " + row().getString("ref");
            String reply = hub.room().action(player, cmd);
            check(h, reply.equals("queued") && !line.running() && Arrays.equals(line.installedImage(), before),
                    "Queue " + reply + " " + row());
        }

        void measure(boolean radio, boolean fast, int previous) {
            var r = row();
            int rate = fast ? radio ? DataNetwork.RADIO : DataNetwork.FAST : DataNetwork.BASE;
            check(h, r.getInt("rate") == rate && r.getBoolean("radio") == radio, "Rate " + r);
            start();
            int expected = Math.ceilDiv(image.length, rate) + 1;
            h.runAfterDelay(expected + 2, () -> {
                var result = row();
                int elapsed = result.getInt("ticks");
                check(h, elapsed == expected && result.getString("result").equals("written") && !line.running()
                        && Arrays.equals(image, line.installedImage()), "Incomplete transfer " + result);
                System.out.println("[MI-LINK] medium=" + (radio ? "radio" : "wire") + " fast=" + fast
                        + " bytes=" + image.length + " digest=" + result.getString("image") + " rate=" + rate
                        + " elapsed_ticks=" + elapsed + " stopped=true");
                if (fast) {
                    check(h, elapsed < previous, "Upgrade must measurably improve throughput");
                    h.succeed();
                } else {
                    line.setItem(line.mainRomSlot(), old.copy());
                    network(true, radio);
                    measure(radio, true, elapsed);
                }
            });
        }
    }

    @GameTest(template = TEMPLATE)
    public static void sameFirmwareFasterOverUpgradedCopperPath(GameTestHelper h) {
        new Link(h, false).measure(false, false, 0);
    }

    @GameTest(template = TEMPLATE)
    public static void sameFirmwareFasterOverUpgradedRadioPath(GameTestHelper h) {
        new Link(h, true).measure(true, false, 0);
    }

    @GameTest(template = TEMPLATE)
    public static void everyHopLimitsBandwidthAndPortsRespectAxis(GameTestHelper h) {
        var l = new Link(h, false);
        for (int x : new int[]{1, 2, 3, 7}) {
            l.network(true, false);
            l.wire(x, switch (x) {
                case 2 -> MiControl.NETWORK_TRUNK.get();
                case 3 -> MiControl.NETWORK_SWITCH.get();
                default -> MiControl.NETWORK_PORT.get();
            });
            check(h, l.row().getInt("rate") == DataNetwork.BASE, "Missing bottleneck at " + x);
        }
        l.network(true, false);
        put(h, l.pos(2), MiControl.OPTICAL_TRUNK.get().defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.Z));
        check(h, !l.row().getBoolean("live") && DataNetwork.route(h.getLevel(), l.hub, l.line) == null, "Transverse splice");
        l.network(true, false);
        l.wire(1, MiControl.OPTICAL_TRUNK.get());
        check(h, l.row().getInt("rate") == DataNetwork.BASE, "Missing NIC");
        int socket = PlcSocket.X0.ordinal();
        l.hub.setItem(socket, new ItemStack(MiItems.FAST_NETWORK_CARD.get()));
        check(h, l.row().getInt("rate") == DataNetwork.FAST, "X0 NIC");
        l.hub.setItem(socket, new ItemStack(MiItems.NETWORK_CARD.get()));
        check(h, l.row().getInt("rate") == DataNetwork.BASE, "Basic NIC");
        h.succeed();
    }

    @GameTest(template = TEMPLATE)
    public static void oneTickRadioObstructionCancelsTheWholeWrite(GameTestHelper h) {
        var l = new Link(h, true);
        l.start();
        h.runAfterDelay(4, () -> {
            check(h, l.row().getInt("progress") > 0, "Test must interrupt an active transfer");
            put(h, l.pos(5), Blocks.STONE.defaultBlockState());
        });
        h.runAfterDelay(5, () -> put(h, l.pos(5), Blocks.AIR.defaultBlockState()));
        h.runAfterDelay(20, () -> {
            check(h, l.row().getBoolean("live") && l.row().getString("result").equals("offline")
                    && ItemStack.matches(l.old, l.line.getItem(l.line.mainRomSlot())) && !l.line.running(),
                    "An interrupted upload must not resume or partially change the ROM " + l.row());
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void aSharedTrunkHasOneBudgetPerTick(GameTestHelper h) {
        var l = new Link(h, false);
        var one = DataNetwork.route(h.getLevel(), l.hub, l.line);
        var other = DataNetwork.route(h.getLevel(), l.line, l.hub);
        check(h, one != null && other != null && one.send(h.getLevel(), 600) == 600
                && other.send(h.getLevel(), 1024) == 424 && one.send(h.getLevel(), 1) == 0, "Shared bandwidth");
        h.runAfterDelay(2, () -> {
            check(h, other.send(h.getLevel(), 1024) == 1024, "Fresh tick budget");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void spiReceiptsReadActualRedstoneDrivePwmAndDisarmOnRemoval(GameTestHelper h) {
        var hub = machine(h, 4, 4, true);
        var level = h.getLevel();
        var at = hub.getBlockPos();
        var analog = new ItemStack(MiItems.SPI_ANALOG_CARD.get());
        check(h, hub.canPlaceItem(PlcSocket.X0.ordinal(), analog), "X0");
        hub.setItem(PlcSocket.X0.ordinal(), analog);
        hub.setItem(PlcSocket.X1.ordinal(), new ItemStack(MiItems.FAST_NETWORK_CARD.get()));
        put(h, at.north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        // ADC, NIC, a four-tick period, then 2/4 high. Repeating the frame must not restart the oscillator.
        check(h, hub.writeProgramToRom("""
                SCAN 1
                v := CALL("mi:spi", SLOT := 0, FRAME := 4096);
                n := CALL("mi:spi", SLOT := 1, FRAME := 4096);
                p := CALL("mi:spi", SLOT := 0, FRAME := 8196);
                d := CALL("mi:spi", SLOT := 0, FRAME := 14335);
                """), hub.buildError());
        for (int i = 0; i < 5; i++) check(h, hub.step(level), "Scan " + i + " " + hub.fault());
        var v = hub.variables();
        check(h, v.getOrDefault("v.RX", -1d) == 4095 && v.getOrDefault("v.CLOCKS", 0d) == 64
                && v.getOrDefault("n.RX", 0d) == 8192 && v.getOrDefault("p.RX", 0d) == 4
                && v.getOrDefault("d.RX", 0d) == 2047, "SPI replies " + v + " " + hub.fault());
        hub.setRunning(true);
        int[] highs = {0};
        for (int i = 3; i <= 14; i++) {
            h.runAfterDelay(i, () -> {
                if (level.getSignal(at, Direction.EAST) == 15) highs[0]++;
                check(h, level.getSignal(at, Direction.WEST) == 0, "NIC does not emit PWM");
            });
        }
        h.runAfterDelay(15, () -> {
            check(h, highs[0] == 6 && hub.running(), "Three PWM periods should give six high ticks " + highs[0] + " " + hub.fault());
            hub.setRunning(false);
            check(h, level.getSignal(at, Direction.EAST) == 0, "Stopped card still high");
            hub.setItem(PlcSocket.X0.ordinal(), ItemStack.EMPTY);
            check(h, hub.step(level) && hub.step(level) && hub.variables().getOrDefault("v.ERR", 0d) == 1,
                    "Removed device should return a failed receipt " + hub.variables());
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void cFirmwareOnBasicRadioReadsSpiAndStartsAfterVerifiedReceipt(GameTestHelper h) {
        var l = new Link(h, true);
        String ticket = l.line.room().view(l.player).getString("ticket");
        check(h, l.line.room().action(l.player, "leave " + ticket).equals("left"), "Revoke manual grant");
        l.hub.setItem(PlcSocket.X0.ordinal(), new ItemStack(MiItems.NETWORK_CARD.get()));
        check(h, l.hub.writeProgramToRom("""
                #!MI-PLC 2
                #@language c
                #include <miplcstd.h>
                MI_SCAN(2);
                int stage, ticks, bytes, rate, radio, members;
                void scan(void) {
                    mi_spi_reply card = mi_spi(0, MI_NIC_MEMBERS);
                    if (!card.ok) return;
                    members = card.rx;
                    mi_plc_reply s = mi_plc_status("line");
                    if (!s.ok || !s.control || s.fault || s.failed) return;
                    ticks = s.ticks;
                    bytes = s.sent;
                    rate = s.rate;
                    radio = s.wireless;
                    if (s.transferring || s.running) return;
                    if (stage == 0 && !s.current) {
                        mi_plc_reply w = mi_plc_flash("line");
                        if (w.ok && w.accepted) stage = 1;
                    } else if (stage == 1 && s.current) {
                        mi_plc_reply a = mi_plc_start("line");
                        if (a.ok && a.running) stage = 2;
                    }
                }
                """), l.hub.buildError());
        var candidate = l.line.room().view(l.player).getList("rows", Tag.TAG_COMPOUND).getCompound(0);
        check(h, l.line.room().action(l.player, "control " + candidate.getString("ref")).equals("paired"), "Program grant");
        l.hub.setRunning(true);
        h.succeedWhen(() -> {
            var vars = l.hub.variables();
            check(h, l.hub.running() && l.line.running() && l.hub.fault() == null && Arrays.equals(l.image, l.line.installedImage())
                            && vars.getOrDefault("stage", -1d) == 2 && vars.getOrDefault("members", -1d) == 1
                            && vars.getOrDefault("radio", -1d) == 1 && vars.getOrDefault("rate", -1d) == DataNetwork.BASE
                            && vars.getOrDefault("bytes", -1d) == l.image.length
                            && vars.getOrDefault("ticks", -1d) == Math.ceilDiv(l.image.length, DataNetwork.BASE) + 1,
                    "C firmware over radio " + l.hub.fault() + " " + l.hub.schedulingFault()
                            + " " + vars + " " + l.row());
        });
    }

    private static void frames(GameTestHelper h, PlcBlockEntity plc, int... commands) {
        plc.setItem(PlcSocket.X0.ordinal(), new ItemStack(MiItems.NETWORK_CARD.get()));
        StringBuilder code = new StringBuilder("SCAN 1\n");
        for (int i = 0; i < commands.length; i++) {
            code.append("f").append(i).append(" := CALL(\"mi:spi\", SLOT := 0, FRAME := ")
                    .append(commands[i]).append(");\n");
        }
        check(h, plc.writeProgramToRom(code.toString()), "NIC firmware " + plc.buildError());
    }

    private static void steps(GameTestHelper h, PlcBlockEntity plc, int n) {
        for (int i = 0; i < n; i++) check(h, plc.step(h.getLevel()), "NIC scan " + i + " " + plc.fault());
    }

    @GameTest(template = TEMPLATE)
    public static void basicNicDeliversOpaqueBytesOnlyWithUniqueReciprocalEndpointsAndCredit(GameTestHelper h) {
        var a = machine(h, 1, 4, true);
        var b = machine(h, 7, 4, true);
        var duplicate = machine(h, 2, 3, true);
        var at = a.getBlockPos();
        var antenna = MiControl.MICROWAVE_RELAY.get().defaultBlockState();
        put(h, at.east(), MiControl.NETWORK_SWITCH.get().defaultBlockState());
        put(h, at.east(2), antenna.setValue(BlockStateProperties.FACING, Direction.EAST));
        put(h, at.east(4), antenna.setValue(BlockStateProperties.FACING, Direction.WEST));
        put(h, at.east(5), MiControl.DATA_CABLE.get().defaultBlockState());
        frames(h, a, 0x6001, 0x7002, 0x8000, 0x80ff, 0x9000, 0x9000, 0x9000, 0x9000);
        frames(h, b, 0x6002, 0x7001, 0xa000, 0xb000, 0xb000, 0xe000);
        frames(h, duplicate, 0x6002, 0x7001);
        byte[] untouched = b.installedImage();
        steps(h, b, 2);
        steps(h, duplicate, 2);
        steps(h, a, 5);
        duplicate.setRunning(false);
        put(h, at.east(3), Blocks.STONE.defaultBlockState());
        steps(h, a, 1);
        put(h, at.east(3), Blocks.AIR.defaultBlockState());
        var route = DataNetwork.route(h.getLevel(), a, b);
        check(h, route != null && route.wireless() && route.send(h.getLevel(), 1023) == 1023, "Radio path");
        steps(h, a, 1);
        check(h, route.send(h.getLevel(), 1) == 1, "A blocked datagram spent partial credit");
        h.runAfterDelay(2, () -> {
            steps(h, a, 2);
            steps(h, b, 5);
            var tx = a.variables();
            var rx = b.variables();
            check(h, tx.getOrDefault("f4.RX", -1d) == 0 && tx.getOrDefault("f5.RX", -1d) == 0
                    && tx.getOrDefault("f6.RX", -1d) == 0 && tx.getOrDefault("f7.RX", -1d) == 2,
                    "Duplicate, disconnected, busy, retried " + tx);
            check(h, rx.getOrDefault("f2.RX", -1d) == 2 && rx.getOrDefault("f3.RX", -1d) == 0
                    && rx.getOrDefault("f4.RX", -1d) == 255 && rx.getOrDefault("f5.RX", -1d) == 0
                    && !b.running() && Arrays.equals(untouched, b.installedImage()), "Raw packet changed state " + rx);
            h.succeed();
        });
    }

    private static byte[] dualImage(String source) {
        return PlcToolchain.pack(PlcToolchain.compile(CpuModel.RISC_2.hardware, source),
                PlcToolchain.compile(CpuModel.CISC_3.hardware, source)).image();
    }

    private static void checkBootMedia(GameTestHelper h, PlcBlockEntity host, byte[] loader, byte[] bios) {
        check(h, Arrays.equals(host.installedImage(), loader)
                && Arrays.equals(PlcRomItem.readImage(host.getItem(host.libRomSlot())), loader)
                && Arrays.equals(host.installedBios(), bios), "Boot media changed");
    }

    private static PlcBlockEntity coldBoard(GameTestHelper h, int x, boolean sender, String loader, byte[] image) {
        var host = machine(h, x, 4, true);
        host.setItem(host.cpuSlot(), new ItemStack((sender ? MiItems.RISC_CPU_2 : MiItems.CISC_CPU_3).get()));
        host.setItem(PlcSocket.X0.ordinal(), new ItemStack(MiItems.NETWORK_CARD.get()));
        host.setItem(PlcSocket.X1.ordinal(), new ItemStack(MiItems.SPI_ANALOG_CARD.get()));
        host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_2.get()));
        if (image == null) {
            check(h, host.writeProgramToRom(loader), host.buildError());
        } else {
            String result = host.installImage(image);
            check(h, result.isEmpty() && Arrays.equals(host.installedImage(), image)
                    && PlcRomItem.readProgram(host.getItem(host.mainRomSlot())).isEmpty(), "Binary MAIN burn " + result);
        }
        var secondary = new ItemStack(MiItems.ROM_2.get());
        check(h, PlcRomItem.writeImage(secondary, host.installedImage(), ""), "LIB medium");
        host.setItem(host.libRomSlot(), secondary);
        var regs = h.getLevel().registryAccess();
        var off = host.saveWithFullMetadata(regs);
        off.putLong("energy", 0);
        host.loadWithComponents(off, regs);
        return host;
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 140)
    public static void twoCustomBiosChipsTalkOnColdPowerBeforeEitherMainRuns(GameTestHelper h) throws java.io.IOException {
        coldBoot(h, false);
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 140)
    public static void dualTargetBinaryBootsBothBoardsWithoutSource(GameTestHelper h) throws java.io.IOException {
        coldBoot(h, true);
    }

    private static void coldBoot(GameTestHelper h, boolean binary) throws java.io.IOException {
        var loader = ManualGameTests.program("plc_advanced", "zh_cn", "bios/preboot", "c", 0);
        var firmware = ManualGameTests.program("plc_advanced", "zh_cn", "bios/preboot", "c", 1);
        check(h, loader.equals(ManualGameTests.program("plc_advanced", "en_us", "bios/preboot", "c", 0))
                && firmware.equals(ManualGameTests.program("plc_advanced", "en_us", "bios/preboot", "c", 1)), "Tutorials disagree");
        byte[] packed = binary ? dualImage(loader) : null;
        var a = coldBoard(h, 1, true, loader, packed);
        var b = coldBoard(h, 7, false, loader, packed);
        var chips = new IdentityHashMap<PlcBlockEntity, byte[]>();
        var at = a.getBlockPos();
        var level = h.getLevel();
        var regs = level.registryAccess();
        for (int i = 1; i <= 5; i++)
            put(h, at.east(i), (i == 3 ? MiControl.NETWORK_SWITCH.get() : MiControl.DATA_CABLE.get()).defaultBlockState());
        put(h, at.south(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        put(h, at.north(), MiControl.DOT_MATRIX.get().defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        var panel = (DotMatrixBlock.Panel) level.getBlockEntity(at.north());
        var imageA = a.installedImage();
        var imageB = b.installedImage();
        h.runAfterDelay(4, () -> {
            for (var host : new PlcBlockEntity[]{a, b}) {
                check(h, host.runtime() == null && host.saveWithFullMetadata(regs).getBoolean("power_loss"), "Cold board");
                String listing = host == a ? firmware : firmware.replace("LOCAL 1", "LOCAL 2");
                byte[] image = binary ? dualImage(listing) : null;
                String result = binary ? host.installBiosImage(image) : host.installBios(listing);
                check(h, result.isEmpty() && !host.booting() && host.runtime() == null, "Offline B burn " + result);
                byte[] chip = host.installedBios();
                if (binary) {
                    check(h, Arrays.equals(chip, image) && host.biosSource().isEmpty(), "Binary B burn");
                    System.out.println("[MI-BOOT-IMAGE] sender=" + (host == a) + " main=" + Binary.digest(packed)
                            + " bios=" + Binary.digest(chip));
                }
                chips.put(host, chip);
            }
        });
        h.runAfterDelay(7, () -> {
            check(h, !a.booting() && !b.booting() && a.scans() == 0 && b.scans() == 0, "Unpowered TX");
            a.accept(20000, 0);
            b.accept(20000, 0);
        });
        h.runAfterDelay(12, () -> {
            check(h, a.booting() && b.booting() && a.runtime() == null && b.runtime() == null
                    && !a.step(level) && !b.step(level), "MAIN ran while B owned the board " + a.bootFault() + " " + b.bootFault());
        });
        h.runAfterDelay(49, () -> {
            int[] frames = new int[2];
            int index = 0;
            for (var host : new PlcBlockEntity[]{a, b}) {
                var before = host.saveWithFullMetadata(regs);
                frames[index++] = before.getInt("bios_frames");
                check(h, !host.booting() && host.runtime() != null && host.bootFault().isEmpty() && host.scans() == 0
                        && !host.running() && before.getInt("bios_frames") >= 10 && before.contains("plc_boundary"),
                        "B handoff " + host.bootFault() + " frames=" + before.getInt("bios_frames"));
                var cpu = host.runtime().machine().bios();
                int token = cpu.cpu().bus().inspect(0x10000, 2);
                int adc = cpu.cpu().bus().inspect(0x10002, 2);
                System.out.println("[MI-HANDOFF] sender=" + (host == a) + " sram=" + token + "," + adc
                        + " video=" + cpu.video() + " main_scans=" + host.scans());
                check(h, token == (host == a ? 0x4e4a : 0x4d49) && adc == (host == a ? 4095 : 0),
                        "SRAM before loader " + token + "/" + adc + " " + cpu.video());
                check(h, host.step(level), "Local loader " + host.fault());
                var v = host.variables();
                check(h, v.getOrDefault("reply", -1d) == (host == a ? 0x4e4a : 0x4d49)
                        && v.getOrDefault("sample", -1d) == (host == a ? 4095 : 0) && v.getOrDefault("boots", -1d) == 1,
                        "Firmware-selected SRAM " + v);
            }
            check(h, panel.frame().connected() && panel.frame().lit(116, 194), "B firmware display");
            checkBootMedia(h, a, imageA, chips.get(a));
            checkBootMedia(h, b, imageB, chips.get(b));
            var saved = a.saveWithFullMetadata(regs);
            a.loadWithComponents(saved, regs);
            check(h, !a.booting() && a.runtime() != null && a.step(level) && a.variables().getOrDefault("boots", 0d) == 2
                    && a.variables().getOrDefault("reply", 0d) == 0x4e4a, "Warm load replayed or discarded handoff " + a.bootFault());
            System.out.println("[MI-BOOT] cold=true main_scans_before_handoff=0 wire=4d4900ff reply=4e4a adc=4095,0"
                    + " frames=" + frames[0] + "," + frames[1] + " sram=0x10000+4 pixel=116,194 warm_replay=false binary=" + binary);
            put(h, at.east(3), Blocks.AIR.defaultBlockState());
            for (var host : new PlcBlockEntity[]{a, b}) {
                var off = host.saveWithFullMetadata(regs);
                off.putLong("energy", 0);
                host.loadWithComponents(off, regs);
            }
        });
        h.runAfterDelay(54, () -> {
            check(h, a.runtime() == null && b.runtime() == null, "Both boards must lose power");
            a.accept(20000, 0);
            b.accept(20000, 0);
        });
        h.runAfterDelay(104, () -> {
            check(h, a.bootFault().equals("BIOS_HOLD 2") && b.bootFault().equals("BIOS_HOLD 3")
                            && a.runtime() == null && b.runtime() == null && !a.step(level) && !b.step(level),
                    "Disconnected boot " + a.bootFault() + " / " + b.bootFault());
            checkBootMedia(h, a, imageA, chips.get(a));
            checkBootMedia(h, b, imageB, chips.get(b));
            System.out.println("[MI-BOOT] cold=true link=down hold=2,3 main=false media_unchanged=true binary=" + binary);
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void failedOrInterruptedBiosCannotDeliverLaterOrLaunchMain(GameTestHelper h) {
        var h1 = machine(h, 1, 1, true);
        var h2 = machine(h, 7, 1, true);
        var regs = h.getLevel().registryAccess();
        String test = """
                #!MI-PLC 2
                #@target bios
                #@language c
                #include <miplcstd.h>
                void scan(void) {
                    mi_bios_spi(0, MI_NIC_ADDRESS | 7);
                    mi_bios_spi(0, MI_NIC_PEER | 8);
                    mi_bios_spi(0, MI_NIC_PUSH | 12);
                    if (mi_bios_spi(0, MI_NIC_SEND) == 0) mi_bios_hold(42);
                }
                """;
        for (var host : new PlcBlockEntity[]{h1, h2}) {
            host.setItem(PlcSocket.X0.ordinal(), new ItemStack(MiItems.NETWORK_CARD.get()));
            host.setItem(host.biosSlot(), new ItemStack(MiItems.ROM_2.get()));
            String result = host.installBios(test);
            check(h, result.isEmpty() && host.booting() && host.runtime() == null, "B transaction " + result);
        }
        var firstImage = h1.installedImage();
        var secondImage = h2.installedImage();
        h.runAfterDelay(2, () -> {
            var partial = h2.saveWithFullMetadata(regs);
            check(h, partial.getBoolean("bios_pending"), "Expected partial TX");
            h2.loadWithComponents(partial, regs);
            check(h, !h2.booting() && h2.bootFault().equals("BIOS_INTERRUPTED"), "Warm resume of uncertain packet");
        });
        h.runAfterDelay(10, () -> {
            check(h, h1.bootFault().equals("BIOS_HOLD 42") && h2.bootFault().equals("BIOS_INTERRUPTED"),
                    "Network failures " + h1.bootFault() + "/" + h2.bootFault());
            for (var host : new PlcBlockEntity[]{h1, h2}) {
                check(h, host.runtime() == null && !host.running() && host.scans() == 0, "Unexpected handoff");
                host.removeItem(host.biosSlot(), 1);
                check(h, host.bootFault().isEmpty() && host.step(h.getLevel()), "Factory recovery " + host.bootFault());
            }
            check(h, Arrays.equals(firstImage, h1.installedImage()) && Arrays.equals(secondImage, h2.installedImage()),
                    "Offline attempt changed a boot medium");
            h.succeed();
        });
    }
}
