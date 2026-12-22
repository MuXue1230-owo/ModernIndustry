package io.github.muxue1230.mi.neoforge.gametest;

import com.mojang.authlib.GameProfile;
import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.logistics.MiLogistics;
import io.github.muxue1230.mi.logistics.pipe.ValveBlock;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.runtime.DebugProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import static io.github.muxue1230.mi.neoforge.gametest.MultiblockGameTests.check;
import static io.github.muxue1230.mi.neoforge.gametest.MvpGameTests.TEMPLATE;
import static io.github.muxue1230.mi.neoforge.gametest.ProcessGameTests.put;

@GameTestHolder(MiConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PlcRoomGameTests {
    private PlcRoomGameTests() {}

    private static final String NEW = "#!MI-PLC 2\n#@target plc\nanswer := 42;\n";
    private static final String OLD = "answer := 7;\n";
    private static final String DEPLOY = "r := CALL(\"mi:plc_flash\", DEVICE := \"line\");\n";

    static ServerPlayer operator(GameTestHelper h, BlockPos at) {
        var player = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "[MI Room]"));
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(Vec3.atCenterOf(at));
        return player;
    }

    static PlcBlockEntity machine(GameTestHelper h, int x, int z, boolean central) {
        var pos = h.absolutePos(new BlockPos(x, 2, z));
        put(h, pos, (central ? MiControl.FACTORY_CONTROLLER : MiControl.PLC).get().defaultBlockState());
        var plc = (PlcBlockEntity) h.getLevel().getBlockEntity(pos);
        PlcGameTests.equipStandard(plc);
        plc.setRunning(false);
        check(h, plc.writeProgramToRom(OLD), plc.buildError());
        plc.setLabel(central ? "hub" : "line");
        return plc;
    }

    private static final class Room {
        final GameTestHelper h;
        final PlcBlockEntity hub, a;
        final ServerPlayer player;
        final byte[] old, next;
        final BlockPos wire;

        Room(GameTestHelper h) {
            this.h = h;
            hub = machine(h, 1, 2, true);
            a = machine(h, 3, 2, false);
            player = operator(h, hub.getBlockPos());
            wire = h.absolutePos(new BlockPos(2, 2, 2));
            put(h, wire, MiControl.DATA_CABLE.get().defaultBlockState());
            old = a.installedImage();
            next = PlcToolchain.compile(CpuModel.RISC_1.hardware, NEW).image();
            image(next);
        }

        void image(byte[] image) {
            var lib = new ItemStack(MiItems.ROM_2.get());
            check(h, PlcRomItem.writeImage(lib, image, NEW), "Invalid test LIB image");
            hub.setItem(hub.libRomSlot(), lib);
        }

        void pair(PlcBlockEntity target, boolean automatic) {
            var rows = target.room().view(player).getList("rows", Tag.TAG_COMPOUND);
            check(h, rows.size() == 1, "Expected a single hub " + target.room().view(player));
            String result = target.room().action(player, (automatic ? "auto " : "pair ") + rows.getCompound(0).getString("ref"));
            check(h, result.equals("paired"), "Link failed " + result);
        }

        CompoundTag row(int n) {
            return hub.room().view(player).getList("rows", Tag.TAG_COMPOUND).getCompound(n);
        }

        String flash() {
            return "flash " + hub.room().view(player).getString("source") + " " + row(0).getString("ref");
        }

        String act(String op) { return hub.room().action(player, op); }

        void queue() {
            String result = act(flash());
            check(h, result.equals("queued"), "Not queued: " + result + " " + row(0));
        }

        void unchanged(String reason) {
            check(h, Arrays.equals(a.installedImage(), old) && OLD.equals(a.programSource()), reason + " " + row(0));
        }
    }

    @GameTest(template = TEMPLATE)
    public static void flashGroupWithDifferentBindingsAndAnIncompatibleCpu(GameTestHelper h) {
        var r = new Room(h);
        var b = machine(h, 2, 1, false);
        var c = machine(h, 2, 3, false);
        c.setItem(c.cpuSlot(), new ItemStack(MiItems.HIGH_SPEED_PROCESSOR.get()));
        var before = c.getItem(c.mainRomSlot()).copy();
        var main = r.hub.installedImage();
        var west = h.absolutePos(new BlockPos(4, 2, 2));
        var east = h.absolutePos(new BlockPos(3, 2, 1));
        put(h, west, MiLogistics.VALVE.get().defaultBlockState());
        put(h, east, MiLogistics.VALVE.get().defaultBlockState());
        var v1 = (ValveBlock.ValveBlockEntity) h.getLevel().getBlockEntity(west);
        var v2 = (ValveBlock.ValveBlockEntity) h.getLevel().getBlockEntity(east);
        v1.setLabel("west");
        v2.setLabel("east");
        r.a.setBindings(Map.of("pipe", "west"));
        b.setBindings(Map.of("pipe", "east"));
        byte[] image = PlcToolchain.compile(CpuModel.RISC_1.hardware,
                "#!MI-PLC 2\n#@target plc\n#@bind pipe : valve\npipe.open := 90;").image();
        r.image(image);
        r.pair(r.a, false);
        r.pair(c, false);
        r.pair(b, false);
        String refs = r.row(0).getString("ref") + " " + r.row(1).getString("ref") + " " + r.row(2).getString("ref");
        check(h, r.act("group 4 " + refs).equals("grouped") && r.row(2).getInt("group") == 4, "Group assignment");
        check(h, r.act("flash " + r.hub.room().view(r.player).getString("source") + " " + refs).equals("queued"), "Batch");
        check(h, r.hub.room().view(r.player).getInt("queue") == 2 && r.row(1).getString("result").equals("isa"),
                "Wrong ISA must be rejected before transmission");
        r.unchanged("Do not write until transfer completes");
        h.runAfterDelay(18, () -> {
            check(h, Arrays.equals(r.a.installedImage(), image) && Arrays.equals(b.installedImage(), image)
                    && r.a.programSource().isEmpty() && b.programSource().isEmpty() && !r.a.running() && !b.running(),
                    "Expected stopped binary-only stations " + r.row(0) + " " + r.row(2));
            check(h, ItemStack.matches(before, c.getItem(c.mainRomSlot())) && !r.row(1).getString("result").equals("written"),
                    "Incompatible ISA must not change the old chip");
            check(h, Arrays.equals(r.hub.installedImage(), main)
                    && Arrays.equals(PlcRomItem.readImage(r.hub.getItem(r.hub.libRomSlot())), image), "Master chips changed");
            check(h, r.a.step(h.getLevel()) && v1.opening() == 90, "Wrong west binding");
            check(h, b.step(h.getLevel()) && v2.opening() == 90, "Wrong east binding");
            check(h, r.act("start " + r.row(0).getString("ref")).equals("checked") && r.a.running() && !b.running(),
                    "Start must only affect the specified identity even with duplicate labels");
            check(h, r.act("stop " + r.row(0).getString("ref")).equals("checked") && !r.a.running(), "Remote stop");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void remoteFlashRequiresBothChassisAndTheEnrollingOperator(GameTestHelper h) {
        var r = new Room(h);
        var stranger = operator(h, r.a.getBlockPos());
        check(h, r.hub.room().view(r.player).getList("rows", Tag.TAG_COMPOUND).isEmpty(), "Network must not grant access");
        r.pair(r.a, false);
        var regs = h.getLevel().registryAccess();
        String cmd = r.flash();
        check(h, r.hub.room().action(stranger, cmd).equals("denied"), "Different player");
        r.player.setGameMode(GameType.SPECTATOR);
        check(h, r.act(cmd).equals("denied"), "Spectator");
        r.player.setGameMode(GameType.SURVIVAL);
        r.player.setPos(Vec3.atCenterOf(r.hub.getBlockPos().above(20)));
        check(h, r.act(cmd).equals("denied"), "Out-of-range menu");
        r.player.setPos(Vec3.atCenterOf(r.hub.getBlockPos()));
        var config = new CompoundTag();
        r.a.writeConfig(config, regs);
        r.hub.writeConfig(config, regs);
        check(h, !config.contains("plc_room") && !config.contains("plc_id"), "No authority in copied settings");
        r.a.loadWithComponents(r.a.saveWithFullMetadata(regs), regs);
        r.hub.loadWithComponents(r.hub.saveWithFullMetadata(regs), regs);
        check(h, r.row(0).getBoolean("live") && r.act(cmd).equals("stale"), "Reload changed epoch but not pairing");
        r.a.setRunning(true);
        check(h, r.act(r.flash()).equals("skipped") && r.a.running(), "Never overwrite a running PLC");
        r.a.setRunning(false);
        r.queue();
        var ticket = r.a.room().view(r.player).getString("ticket");
        check(h, r.a.room().action(r.player, "leave " + ticket).equals("left"), "Unlink");
        r.pair(r.a, false);
        h.runAfterDelay(7, () -> {
            r.unchanged("Revoked queue entry must not survive re-pair");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void roomInterruptionDoesNotReplayOrLeakToAReplacement(GameTestHelper h) {
        var r = new Room(h);
        var regs = h.getLevel().registryAccess();
        r.pair(r.a, false);
        r.queue();
        var saved = r.hub.saveWithFullMetadata(regs);
        r.hub.loadWithComponents(saved, regs);
        check(h, r.row(0).getString("result").equals("interrupted") && r.hub.room().view(r.player).getInt("queue") == 0,
                "Never resume a transfer across saves");
        r.queue();
        put(h, r.wire, Blocks.AIR.defaultBlockState());
        h.runAfterDelay(6, () -> {
            r.unchanged("Cable cut");
            check(h, !r.row(0).getBoolean("live") && r.row(0).getString("result").equals("offline"), "Offline roster");
            put(h, r.wire, MiControl.DATA_CABLE.get().defaultBlockState());
            r.queue();
            put(h, r.a.getBlockPos(), Blocks.AIR.defaultBlockState());
            var replacement = machine(h, 3, 2, false);
            h.runAfterDelay(6, () -> {
                check(h, !r.row(0).getBoolean("live") && Arrays.equals(replacement.installedImage(), r.old)
                        && !replacement.room().view(r.player).contains("ticket"), "Same coordinates and name are not identity");
                h.succeed();
            });
        });
    }

    @GameTest(template = TEMPLATE)
    public static void roomRejectsStaleMediaAndPowerFailure(GameTestHelper h) {
        var r = new Room(h);
        r.pair(r.a, false);
        var stale = r.flash();
        r.image(r.old);
        check(h, r.act(stale).equals("source"), "Swapped source between preview and confirmation");
        r.image(r.next);
        r.queue();
        r.hub.removeItemNoUpdate(r.hub.libRomSlot());
        h.runAfterDelay(5, () -> {
            r.unchanged("Removed LIB");
            r.image(r.next);
            r.queue();
            var regs = h.getLevel().registryAccess();
            var data = r.a.saveWithFullMetadata(regs);
            data.putLong("energy", 0);
            r.a.loadWithComponents(data, regs);
            h.runAfterDelay(5, () -> {
                r.unchanged("Lost station power");
                check(h, r.a.fault().equals("mi.plc.fault.power") && r.act(r.flash()).equals("skipped"),
                        "Do not accept a dead target");
                r.a.accept(20_000, 0);
                h.runAfterDelay(3, () -> {
                    r.queue();
                    var cancel = r.hub.room().view(r.player).getString("cancel");
                    check(h, r.act("cancel " + cancel).equals("interrupted"), "Cancel");
                    r.unchanged("Cancelled transfer");
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = TEMPLATE)
    public static void aHubProgramCanFlashOverRelaysOnlyWithExplicitApproval(GameTestHelper h) {
        var r = new Room(h);
        put(h, r.a.getBlockPos(), Blocks.AIR.defaultBlockState());
        var peer = machine(h, 7, 2, false);
        var relay = MiControl.MICROWAVE_RELAY.get().defaultBlockState();
        put(h, r.wire, relay.setValue(BlockStateProperties.FACING, Direction.EAST));
        put(h, h.absolutePos(new BlockPos(6, 2, 2)), relay.setValue(BlockStateProperties.FACING, Direction.WEST));
        check(h, r.hub.writeProgramToRom(DEPLOY), r.hub.buildError());
        r.pair(peer, false);
        check(h, r.hub.step(h.getLevel()) && r.hub.room().view(r.player).getInt("queue") == 0,
                "Manual-only must deny a program request");
        peer.room().action(r.player, "leave " + peer.room().view(r.player).getString("ticket"));
        r.pair(peer, true);
        check(h, r.hub.writeProgramToRom("x := 4;\n" + DEPLOY) && r.hub.step(h.getLevel())
                && r.hub.room().view(r.player).getInt("queue") == 0 && !r.row(0).getBoolean("auto"),
                "A different main image must not inherit approval");
        check(h, r.hub.writeProgramToRom(DEPLOY) && r.hub.step(h.getLevel())
                && r.hub.room().view(r.player).getInt("queue") == 1, "Approved program " + r.hub.bootFault() + r.row(0));
        h.runAfterDelay(9, () -> {
            check(h, Arrays.equals(peer.installedImage(), r.next) && !peer.running(), "Wireless write " + r.row(0));
            check(h, r.hub.step(h.getLevel()) && r.hub.variables().getOrDefault("r.ACCEPTED", 0.0) == 1,
                    "Request acceptance must cross a scan " + r.hub.variables());
            check(h, r.hub.room().view(r.player).getInt("queue") == 0, "A matching image is idempotent");
            check(h, r.hub.writeProgramToRom("s := CALL(\"mi:plc_status\", DEVICE := \"line\");")
                    && r.hub.step(h.getLevel()) && r.hub.step(h.getLevel())
                    && r.hub.variables().getOrDefault("s.CURRENT", 0.0) == 1, "Readback " + r.hub.variables());
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void roomPreservesRunningStateAndRefusesRescueAndMissingParts(GameTestHelper h) {
        var r = new Room(h);
        r.pair(r.a, false);
        var rescue = r.hub.removeItemNoUpdate(r.hub.libRomSlot());
        PlcRomItem.setRescue(rescue, true);
        r.hub.setItem(r.hub.libRomSlot(), rescue);
        check(h, !r.hub.room().view(r.player).contains("source"), "A rescue ROM must stay reserved");
        r.image(r.next);
        var real = r.a.removeItemNoUpdate(r.a.mainRomSlot());
        check(h, r.act(r.flash()).equals("skipped") && r.a.romCapacity() == 0, "No virtual ROM");
        r.a.setItem(r.a.mainRomSlot(), real);
        r.queue();
        r.a.setRunning(true);
        h.runAfterDelay(5, () -> {
            r.unchanged("Started during transfer");
            check(h, r.a.running(), "Must not restart or stop a changed station");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void roomHonorsChassisContractsAndLocalBlueprintRequirements(GameTestHelper h) {
        var r = new Room(h);
        r.pair(r.a, false);
        r.image(PlcToolchain.compile(CpuModel.RISC_1.hardware, "#!MI-PLC 2\n#@target central\nx := 23;").image());
        r.queue();
        h.runAfterDelay(6, () -> {
            r.unchanged("A controller-only image cannot boot on a PLC");
            check(h, r.row(0).getString("result").startsWith("TARGET_MISMATCH"), "POST failure must reach the operator");
            var sample = machine(h, 5, 5, false);
            check(h, sample.installImage(r.next).isEmpty(), "Reference ROM");
            var hint = new CompoundTag();
            sample.writeConfig(hint, h.getLevel().registryAccess());
            check(h, hint.contains("required_rom"), "Expected a binary-only blueprint hint");
            r.a.readConfig(hint, h.getLevel().registryAccess());
            r.image(PlcToolchain.compile(CpuModel.RISC_1.hardware, "other := 6;").image());
            r.queue();
            h.runAfterDelay(6, () -> {
                r.unchanged("Blueprint mismatch");
                check(h, r.row(0).getString("result").equals("required"), "Do not bypass the required ROM");
                r.image(r.next);
                r.queue();
                h.runAfterDelay(6, () -> {
                    check(h, Arrays.equals(r.a.installedImage(), r.next) && !r.a.running(), "Matching blueprint image");
                    long epoch = r.a.epoch();
                    check(h, r.act(r.flash()).equals("skipped") && r.row(0).getString("result").equals("same")
                            && r.a.epoch() == epoch, "Never reset a matching station");
                    r.image(r.old);
                    check(h, r.row(0).getString("result").isEmpty() && r.row(0).getString("preflight").isEmpty(),
                            "A new LIB must not carry over a success for the old image");
                    h.succeed();
                });
            });
        });
    }

    @GameTest(template = TEMPLATE)
    public static void automationRejectsAmbiguousLabelsAndStaleOperationPackets(GameTestHelper h) {
        var r = new Room(h);
        check(h, r.hub.writeProgramToRom(DEPLOY), r.hub.buildError());
        r.pair(r.a, true);
        var twin = machine(h, 2, 3, false);
        r.pair(twin, true);
        check(h, r.hub.step(h.getLevel()) && r.hub.step(h.getLevel())
                && r.hub.variables().getOrDefault("r.ERR", 0.0) == 1 && r.hub.room().view(r.player).getInt("queue") == 0,
                "Program must reject duplicate labels " + r.hub.variables());
        String cmd = r.flash();
        check(h, r.act(cmd + " " + r.row(0).getString("ref")).equals("stale")
                && r.act(cmd + " unknown").equals("stale") && r.act("group 9 " + r.row(0).getString("ref")).equals("stale")
                && r.hub.room().view(r.player).getInt("queue") == 0, "Reject the entire malformed selection");
        r.queue();
        String cancel = "cancel " + r.hub.room().view(r.player).getString("cancel");
        check(h, r.act(cancel).equals("interrupted"), "Cancel initial batch");
        r.queue();
        check(h, r.act(cancel).equals("stale") && r.hub.room().view(r.player).getInt("queue") == 1,
                "An obsolete cancel cannot affect a later write");
        h.runAfterDelay(8, () -> {
            check(h, Arrays.equals(r.a.installedImage(), r.next) && Arrays.equals(twin.installedImage(), r.old),
                    "Manual selection is chassis-specific");
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE)
    public static void debugProbesRequireBothEndsAndOneShotStepsCannotReplay(GameTestHelper h) {
        var room = new Room(h);
        var station = room.a;
        room.pair(station, false);
        check(h, station.writeProgramToRom("""
                VAR n : INT; labels : ARRAY[1..2] OF INT; tag : STRING[8] := 'A-水泵'; END_VAR
                n := n + 1;
                labels[2] := n;
                """), "Watch layout " + station.buildError());
        var probe = DebugProbe.parse("n,labels[2],tag,absent");
        String step = "step " + room.row(0).getString("ref");
        var other = operator(h, room.hub.getBlockPos());
        var denied = room.hub.room().view(other, probe).getList("rows", Tag.TAG_COMPOUND).getCompound(0);
        check(h, !room.row(0).contains("probe") && !denied.contains("probe"), "Never broadcast someone else's probe");
        check(h, "denied".equals(room.hub.room().action(other, step)), "Only the operator may step");
        check(h, room.hub.room().action(room.player, step).equals("checked"), "Step rejected");
        var packet = room.hub.room().view(room.player, probe);
        var data = packet.getList("rows", Tag.TAG_COMPOUND).getCompound(0).getCompound("probe");
        check(h, packet.getLong("sample_tick") == h.getLevel().getGameTime() && data.getLong("scans") == 1
                && data.getInt("cycles") > 0 && data.getBoolean("ready") && data.getBoolean("bad")
                && "1".equals(data.getString("v0")) && "1".equals(data.getString("v1"))
                && "“A-水泵”".equals(data.getString("v2")) && "—".equals(data.getString("v3")),
                "Expected exact, bounded live values " + data);
        check(h, "stale".equals(room.hub.room().action(room.player, step))
                && !station.running() && station.scans() == 1, "Replayed command advanced a stopped station");
        String later = "step " + room.row(0).getString("ref");
        station.setRunning(true);
        check(h, room.hub.room().action(room.player, "step " + room.row(0).getString("ref")).equals("stop_first"),
                "Do not step a running target");
        put(h, room.wire, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        check(h, !room.hub.room().view(room.player, probe).getList("rows", Tag.TAG_COMPOUND).getCompound(0).contains("probe")
                && !"checked".equals(room.hub.room().action(room.player, later)), "No values or steps over a cut link");
        h.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 160)
    public static void roomAtCapacityOnlyChangesTheSelectedSixteenRoms(GameTestHelper h) {
        var hub = machine(h, 4, 4, true);
        var player = operator(h, hub.getBlockPos());
        var image = PlcToolchain.compile(CpuModel.RISC_1.hardware, NEW).image();
        var lib = new ItemStack(MiItems.ROM_2.get());
        check(h, PlcRomItem.writeImage(lib, image, ""), "LIB");
        hub.setItem(hub.libRomSlot(), lib);
        // A cable plane with independent stations above and below it.
        for (int z = 1; z <= 7; z++) for (int x = 1; x <= 7; x++)
            put(h, h.absolutePos(new BlockPos(x, 3, z)), MiControl.DATA_CABLE.get().defaultBlockState());
        var stations = new java.util.ArrayList<PlcBlockEntity>();
        for (int i = 0; stations.size() < 65; i++) {
            var pos = h.absolutePos(new BlockPos(i % 7 + 1, i < 49 ? 2 : 4, i / 7 % 7 + 1));
            if (pos.equals(hub.getBlockPos())) continue;
            put(h, pos, MiControl.PLC.get().defaultBlockState());
            var plc = (PlcBlockEntity) h.getLevel().getBlockEntity(pos);
            PlcGameTests.equipStandard(plc);
            plc.setRunning(false);
            plc.setLabel("rack-" + i);
            var candidates = plc.room().view(player).getList("rows", Tag.TAG_COMPOUND);
            var result = plc.room().action(player, "pair " + candidates.getCompound(0).getString("ref"));
            check(h, result.equals(stations.size() < 64 ? "paired" : "full"), "Station " + i + " " + result);
            stations.add(plc);
        }
        var view = hub.room().view(player);
        var rows = view.getList("rows", Tag.TAG_COMPOUND);
        check(h, rows.size() == 64, "Roster capacity");
        var refs = new java.util.ArrayList<String>();
        for (int i = 0; i < 64; i += 4) refs.add(rows.getCompound(i).getString("ref"));
        String targets = String.join(" ", refs);
        String flash = "flash " + view.getString("source") + " " + targets;
        check(h, hub.room().action(player, flash + " " + rows.getCompound(1).getString("ref")).equals("stale"),
                "Reject the entire oversized batch");
        check(h, hub.room().action(player, "group 8 " + targets).equals("grouped"), "Assign group 8");
        check(h, hub.room().action(player, flash).equals("queued") && hub.room().view(player).getInt("queue") == 16,
                "Expected sixteen stations");
        h.runAfterDelay(90, () -> {
            var report = hub.room().view(player);
            check(h, report.getInt("queue") == 0, "Queue stalled");
            for (int i = 0; i < stations.size(); i++) {
                var plc = stations.get(i);
                boolean selected = i < 64 && i % 4 == 0;
                check(h, !plc.running() && (selected ? Arrays.equals(image, plc.installedImage())
                        : !PlcRomItem.hasProgram(plc.getItem(plc.mainRomSlot()))), "Unexpected image on " + i);
                if (i < 64) check(h, report.getList("rows", Tag.TAG_COMPOUND).getCompound(i).getInt("group")
                        == (selected ? 8 : 1), "Unexpected group on " + i);
            }
            // Populate the rest locally. Every measured chassis now has a real, readable symbol table.
            for (int i = 0; i < 64; i++) if (i % 4 != 0)
                check(h, stations.get(i).writeProgramToRom(OLD), "Local fallback program " + i);
            var fresh = hub.room().view(player).getList("rows", Tag.TAG_COMPOUND);
            var subset = new java.util.ArrayList<String>();
            for (int i = 0; i < 64; i += 4) subset.add(fresh.getCompound(i).getString("ref"));
            String step = "step " + String.join(" ", subset);
            check(h, "stale".equals(hub.room().action(player, step + " " + fresh.getCompound(1).getString("ref"))),
                    "Oversized step batch");
            stations.get(60).setRunning(true);
            var blocked = hub.room().view(player).getList("rows", Tag.TAG_COMPOUND);
            check(h, "stop_first".equals(hub.room().action(player, "step " + blocked.getCompound(0).getString("ref")
                    + " " + blocked.getCompound(60).getString("ref"))) && stations.getFirst().scans() == 0,
                    "Reject running targets before advancing any of the others");
            stations.get(60).setRunning(false);
            subset.set(15, hub.room().view(player).getList("rows", Tag.TAG_COMPOUND).getCompound(60).getString("ref"));
            check(h, "checked".equals(hub.room().action(player, "step " + String.join(" ", subset))),
                    "Step the selected sixteen");
            var sample = hub.room().view(player, DebugProbe.parse("answer"));
            var watched = sample.getList("rows", Tag.TAG_COMPOUND);
            check(h, watched.size() == 64 && sample.getLong("sample_tick") == h.getLevel().getGameTime(),
                    "All 64 rows must share one sample tick");
            for (int i = 0; i < 64; i++) {
                var data = watched.getCompound(i).getCompound("probe");
                if (i % 4 == 0) check(h, data.getLong("scans") == 1 && data.getString("v0").equals("42")
                        && !stations.get(i).running(), "Wrong stopped station " + i + " " + data);
                else check(h, stations.get(i).scans() == 0 && data.getBoolean("ready")
                        && "0".equals(data.getString("v0")), "Unselected station " + i + " " + data);
            }
            h.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 160)
    public static void onlyPlayerFirmwareSequencesStatusWriteStartAndStop(GameTestHelper h) {
        var r = new Room(h);
        String code = """
                SCAN 2
                VAR stage : INT; END_VAR
                s := CALL("mi:plc_status", DEVICE := "line");
                IF s.OK AND s.CONTROL AND NOT s.TRANSFERRING AND NOT s.FAILED THEN
                  IF stage = 0 AND NOT s.CURRENT AND NOT s.RUNNING THEN
                    w := CALL("mi:plc_flash", DEVICE := "line");
                    IF w.OK AND w.ACCEPTED THEN stage := 1; END_IF;
                  ELSIF stage = 1 AND s.CURRENT AND NOT s.RUNNING THEN
                    a := CALL("mi:plc_start", DEVICE := "line");
                    IF a.OK AND a.RUNNING THEN stage := 2; END_IF;
                  ELSIF stage = 2 AND s.RUNNING THEN
                    b := CALL("mi:plc_stop", DEVICE := "line");
                    IF b.OK AND NOT b.RUNNING THEN stage := 3; END_IF;
                  END_IF;
                END_IF;
                """;
        check(h, r.hub.writeProgramToRom(code), r.hub.buildError());
        var ref = r.a.room().view(r.player).getList("rows", Tag.TAG_COMPOUND).getCompound(0).getString("ref");
        check(h, r.a.room().action(r.player, "control " + ref).equals("paired") && r.row(0).getBoolean("control"),
                "Explicit grant for this exact firmware");
        var regs = h.getLevel().registryAccess();
        r.a.loadWithComponents(r.a.saveWithFullMetadata(regs), regs);
        r.hub.loadWithComponents(r.hub.saveWithFullMetadata(regs), regs);
        check(h, r.row(0).getBoolean("control"), "Two-sided grant should survive a save");
        r.hub.setRunning(true);
        h.succeedWhen(() -> {
            var state = r.hub.variables();
            check(h, r.hub.running() && r.hub.fault() == null && state.getOrDefault("stage", -1d) == 3
                    && state.getOrDefault("s.RATE", 0d) == 1024 && state.getOrDefault("s.CURRENT", 0d) == 1
                    && state.getOrDefault("s.SENT", 0d) == r.next.length && state.getOrDefault("s.TOTAL", 0d) == r.next.length
                    && state.getOrDefault("s.TICKS", 0d) > 1 && state.getOrDefault("w.ACCEPTED", 0d) == 1
                    && state.getOrDefault("a.RUNNING", 0d) == 1 && state.getOrDefault("b.RUNNING", -1d) == 0
                    && Arrays.equals(r.a.installedImage(), r.next) && !r.a.running(),
                    "Sequencer " + r.hub.fault() + " " + state + " " + r.row(0));
        });
    }

    @GameTest(template = TEMPLATE)
    public static void flashOnlyAndStaleFirmwareCannotStartStations(GameTestHelper h) {
        var r = new Room(h);
        String start = "a := CALL(\"mi:plc_start\", DEVICE := \"line\");";
        check(h, r.hub.writeProgramToRom(start), r.hub.buildError());
        r.image(r.old);
        r.pair(r.a, true);
        check(h, r.hub.step(h.getLevel()) && r.hub.step(h.getLevel()) && !r.a.running()
                && r.hub.variables().getOrDefault("a.ERR", 0d) == 1, "Flash-only authorization does not grant start");
        r.a.room().action(r.player, "leave " + r.a.room().view(r.player).getString("ticket"));
        r.image(r.next);
        var ref = r.a.room().view(r.player).getList("rows", Tag.TAG_COMPOUND).getCompound(0).getString("ref");
        check(h, r.a.room().action(r.player, "control " + ref).equals("paired"), "Grant");
        check(h, r.hub.step(h.getLevel()) && !r.a.running(), "Wrong image must not start");
        r.image(r.old);
        check(h, r.hub.writeProgramToRom("modified := 1;\n" + start) && r.hub.step(h.getLevel()) && !r.a.running()
                && !r.row(0).getBoolean("control"), "Replacement firmware must not inherit the grant");
        r.unchanged("START must never flash");
        h.succeed();
    }
}
