package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.core.registry.MiSounds;
import io.github.muxue1230.mi.machines.control.DataNetwork;
import io.github.muxue1230.mi.plc.runtime.DebugProbe;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * One service network per factory controller. Only the server's level thread touches
 * chips. A roster entry is not authority: the other chassis must still hold its half.
 */
public final class PlcRoom {
    public static final int MENU = 11;
    public static final int BATCH = 16, GROUPS = 8;
    private static final int LIMIT = 64;
    private final PlcBlockEntity self;
    private final Map<UUID, Link> members = new LinkedHashMap<>();
    private final Map<UUID, String> results = new HashMap<>();
    private final Map<UUID, Integer> durations = new HashMap<>();
    private @Nullable Link master;
    private final Deque<Job> queue = new ArrayDeque<>();
    private @Nullable Transfer transfer;
    private int sent, elapsed;
    private boolean batchFailed;

    int memberCount() { return members.size(); }
    int pendingCount() { return queue.size(); }
    int sentBytes() { return sent; }
    private long lastTick, topology;

    PlcRoom(PlcBlockEntity self) { this.self = self; }

    private record Link(UUID id, BlockPos pos, UUID operator, UUID ticket, String label, int group, String program, boolean controls) {
        boolean matches(PlcBlockEntity plc) {
            return plc != null && pos.equals(plc.getBlockPos()) && id.equals(plc.chassisId());
        }

        Link inGroup(int number) { return new Link(id, pos, operator, ticket, label, number, program, controls); }

        CompoundTag save() {
            var t = new CompoundTag();
            t.putUUID("id", id);
            t.putLong("pos", pos.asLong());
            t.putUUID("operator", operator);
            t.putUUID("ticket", ticket);
            t.putString("label", label);
            t.putInt("group", group);
            if (!program.isEmpty()) t.putString("program", program);
            if (controls) t.putBoolean("controls", true);
            return t;
        }

        static @Nullable Link read(CompoundTag t) {
            if (!t.hasUUID("id") || !t.contains("pos", Tag.TAG_LONG) || !t.hasUUID("operator")
                    || !t.hasUUID("ticket") || t.getInt("group") < 1 || t.getInt("group") > GROUPS) return null;
            String program = t.getString("program");
            return new Link(t.getUUID("id"), BlockPos.of(t.getLong("pos")), t.getUUID("operator"),
                    t.getUUID("ticket"), clip(t.getString("label")), t.getInt("group"),
                    program.matches("[0-9a-f]{64}") ? program : "", t.getBoolean("controls"));
        }
    }

    // A transfer is deliberately volatile. A saved queue is only an interruption report, never a replay log.
    private record Job(Link link, long epoch, DataNetwork.Route route) {}
    private record Transfer(UUID id, long epoch, byte[] image, @Nullable ServerPlayer actor) {}

    void save(CompoundTag out) {
        if (master == null && members.isEmpty()) return;
        var room = new CompoundTag();
        room.putLong("anchor", self.getBlockPos().asLong());
        if (master != null) room.put("master", master.save());
        if (!members.isEmpty()) {
            var roster = new ListTag();
            for (var m : members.values()) {
                var entry = m.save();
                if (results.containsKey(m.id)) entry.putString("result", results.get(m.id));
                roster.add(entry);
            }
            room.put("members", roster);
        }
        out.put("plc_room", room);
    }

    void load(CompoundTag in) {
        master = null;
        members.clear();
        results.clear();
        durations.clear();
        queue.clear();
        transfer = null;
        sent = elapsed = 0;
        var room = in.getCompound("plc_room");
        if (!room.contains("anchor", Tag.TAG_LONG) || room.getLong("anchor") != self.getBlockPos().asLong()) return;
        if (!self.central()) {
            master = Link.read(room.getCompound("master"));
            return;
        }
        var roster = room.getList("members", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(LIMIT, roster.size()); i++) {
            var entry = roster.getCompound(i);
            var m = Link.read(entry);
            if (m == null || m.id.equals(self.chassisId()) || members.putIfAbsent(m.id, m) != null) continue;
            String result = clip(entry.getString("result"));
            if (!result.isEmpty()) results.put(m.id, result.equals("queued") ? "interrupted" : result);
        }
    }

    private static String clip(String s) {
        return s.substring(0, s.offsetByCodePoints(0, Math.min(64, s.codePointCount(0, s.length()))));
    }

    private static boolean allowed(ServerPlayer player, PlcBlockEntity plc) {
        return !player.isRemoved() && player.isAlive() && !player.isSpectator() && player.mayBuild()
                && player.level() == plc.getLevel() && player.level().mayInteract(player, plc.getBlockPos());
    }

    private boolean local(ServerPlayer player) {
        return allowed(player, self) && self.stillValid(player);
    }

    private static boolean owns(ServerPlayer player, Link link) {
        return player.getUUID().equals(link.operator) || player.hasPermissions(2);
    }

    private static boolean live(ServerLevel level, PlcBlockEntity p) {
        var pos = p.getBlockPos();
        return !p.isRemoved() && p.getLevel() == level && level.isLoaded(pos) && level.shouldTickBlocksAt(pos)
                && level.getBlockEntity(pos) == p;
    }

    /** Never resolve a duplicate identity by network traversal order or an editable label. */
    private Map<UUID, PlcBlockEntity> discover(ServerLevel level) {
        Map<UUID, PlcBlockEntity> found = new LinkedHashMap<>();
        Set<UUID> duplicate = new HashSet<>();
        for (var dev : DataNetwork.collect(level, self.getBlockPos())) {
            if (!(dev instanceof PlcBlockEntity p) || !live(level, p)) continue;
            if (p.chassisId().equals(self.chassisId())) return Map.of();
            if (found.putIfAbsent(p.chassisId(), p) != null) duplicate.add(p.chassisId());
        }
        duplicate.forEach(found::remove);
        return found;
    }

    private boolean paired(Link link, @Nullable PlcBlockEntity p) {
        if (!link.matches(p) || p.central() == self.central()) return false;
        var back = self.central() ? p.room().master : p.room().members.get(self.chassisId());
        return back != null && back.matches(self) && back.ticket.equals(link.ticket)
                && back.operator.equals(link.operator) && back.program.equals(link.program) && back.controls == link.controls;
    }

    private static String ref(PlcBlockEntity plc) {
        return plc.chassisId() + "/" + plc.getBlockPos().asLong() + "/" + plc.epoch();
    }

    private static String ref(Link link, @Nullable PlcBlockEntity plc) {
        return link.ticket + "/" + (plc == null ? "offline" : ref(plc));
    }

    private String pair(ServerPlayer player, String target, boolean automatic, boolean controls, Map<UUID, PlcBlockEntity> found) {
        if (self.central() || master != null) return "linked";
        for (var p : found.values()) {
            if (!p.central() || !ref(p).equals(target)) continue;
            if (!allowed(player, p)) return "denied";
            var hub = p.room();
            if (!hub.discover(player.serverLevel()).containsValue(self)) return "offline";
            if (!hub.members.containsKey(self.chassisId()) && hub.members.size() >= LIMIT) return "full";
            String program = automatic ? p.programDigest() : "";
            if (automatic && (program.isEmpty() || !p.bootFault().isEmpty())) return "need_program";
            UUID ticket = UUID.randomUUID();
            master = new Link(p.chassisId(), p.getBlockPos(), player.getUUID(), ticket, clip(p.label()), 1, program, controls);
            hub.members.put(self.chassisId(), new Link(self.chassisId(), self.getBlockPos(),
                    player.getUUID(), ticket, clip(self.label()), 1, program, controls));
            hub.results.remove(self.chassisId());
            hub.durations.remove(self.chassisId());
            self.setChanged();
            p.setChanged();
            return "paired";
        }
        return "stale";
    }

    private String leave(ServerPlayer player, String ticket, Map<UUID, PlcBlockEntity> found) {
        if (master == null || !master.ticket.toString().equals(ticket)) return "stale";
        if (!owns(player, master)) return "denied";
        var p = found.get(master.id);
        if (paired(master, p) && allowed(player, p)) p.room().forget(self.chassisId());
        master = null;
        self.setChanged();
        return "left";
    }

    private void forget(UUID id) {
        members.remove(id);
        results.remove(id);
        durations.remove(id);
        self.setChanged();
    }

    private ItemStack cachedChip = ItemStack.EMPTY;
    private byte[] cachedImage = new byte[0];
    private @Nullable PlcRequirements cachedInfo;

    void libraryChanged() {
        cachedChip = ItemStack.EMPTY;
        cachedImage = new byte[0];
        cachedInfo = null;
        results.clear();
        durations.clear();
        interrupt();
    }

    private byte[] source() {
        var chip = self.getItem(self.libRomSlot());
        if (ItemStack.matches(cachedChip, chip)) return cachedImage;
        cachedChip = chip.copy();
        cachedInfo = null;
        cachedImage = new byte[0];
        if (!chip.isEmpty() && !PlcRomItem.bios(chip) && !PlcRomItem.rescue(chip)) {
            try {
                cachedImage = PlcRomItem.readImage(chip);
                if (cachedImage.length != 0) cachedInfo = PlcRequirements.describe(false, cachedImage);
            } catch (IllegalArgumentException damaged) {
                // Keep a corrupt chip visible as such, without allowing its bytes into a transfer.
            }
        }
        return cachedImage;
    }

    private String sourceDigest() {
        source();
        return cachedInfo == null ? "" : cachedInfo.digest();
    }

    // The menu synchronizes small summaries only. In particular, the browser never gets either chip's bytes.
    public CompoundTag view(ServerPlayer player) { return view(player, null); }

    /** A probe exists only in the requesting player's open menu. Never save or broadcast it to other players. */
    public CompoundTag view(ServerPlayer player, @Nullable DebugProbe probe) {
        var data = new CompoundTag();
        if (!local(player)) {
            data.putString("error", "denied");
            return data;
        }
        data.putBoolean("central", self.central());
        data.putString("label", clip(self.label()));
        data.putLong("pos", self.getBlockPos().asLong());
        var found = discover(player.serverLevel());
        var rows = new ListTag();
        if (self.central()) {
            data.putString("error", self.serviceFault());
            source();
            if (cachedInfo != null) {
                data.putString("source", cachedInfo.digest());
                data.putString("hint", cachedInfo.hint());
            } else if (cachedImage.length != 0) data.putString("media", "corrupt");
            data.putInt("queue", queue.size());
            boolean debugging = probe != null && data.getString("error").isEmpty();
            if (debugging) {
                data.putString("watch", String.join(",", probe.names()));
                data.putLong("sample_tick", player.serverLevel().getGameTime());
            }
            if (canCancel(player)) data.putString("cancel", transfer.id.toString());
            var paths = DataNetwork.routes(player.serverLevel(), self, members.keySet().stream().map(found::get).toList());
            for (var link : members.values()) {
                var p = found.get(link.id);
                if (!paired(link, p)) p = null;
                var row = station(p, link);
                row.putBoolean("access", owns(player, link) && (p == null || allowed(player, p)));
                row.putInt("group", link.group);
                String result = results.getOrDefault(link.id, "");
                // A previous success is not evidence that the current physical chip still has that image.
                if ((result.equals("written") || result.equals("same"))
                        && (p == null || cachedInfo == null || !cachedInfo.digest().equals(p.programDigest()))) result = "";
                row.putString("result", result);
                row.putBoolean("auto", automatic(link));
                row.putBoolean("control", automatic(link) && link.controls);
                if (durations.containsKey(link.id)) row.putInt("ticks", durations.get(link.id));
                if (p != null) {
                    var path = paths.get(p);
                    if (path != null) {
                        row.putInt("rate", path.rate());
                        row.putInt("hops", path.hops());
                        row.putBoolean("radio", path.wireless());
                        if (debugging && row.getBoolean("access")) {
                            row.put("probe", p.probe(probe));
                        }
                    }
                }
                if (p != null && cachedInfo != null) row.putString("preflight", checkImage(p));
                if (busy() && queue.getFirst().link.equals(link))
                    row.putInt("progress", 100 * sent / transfer.image.length);
                rows.add(row);
            }
        } else if (master != null) {
            var p = found.get(master.id);
            data.putString("ticket", master.ticket.toString());
            data.putBoolean("leave", owns(player, master));
            var online = paired(master, p);
            var row = station(online ? p : null, master);
            row.putBoolean("auto", online && p.room().automatic(master));
            row.putBoolean("control", master.controls && row.getBoolean("auto"));
            rows.add(row);
        } else {
            for (var p : found.values()) {
                if (!p.central() || !allowed(player, p)) continue;
                var row = station(p, null);
                row.putBoolean("access", true);
                row.putBoolean("auto", !p.programDigest().isEmpty() && p.bootFault().isEmpty());
                rows.add(row);
                if (rows.size() >= LIMIT) break;
            }
        }
        data.put("rows", rows);
        return data;
    }

    private static CompoundTag station(@Nullable PlcBlockEntity p, @Nullable Link link) {
        var row = new CompoundTag();
        row.putString("ref", link == null ? ref(p) : ref(link, p));
        row.putString("id", (p == null ? link.id : p.chassisId()).toString());
        row.putString("label", p == null ? link.label : clip(p.label()));
        row.putLong("pos", (p == null ? link.pos : p.getBlockPos()).asLong());
        row.putBoolean("authorized", link != null && !link.program.isEmpty());
        if (p != null) {
            row.putBoolean("live", true);
            row.putBoolean("running", p.running());
            row.putString("fault", Objects.requireNonNullElse(p.fault(), ""));
            row.putString("cpu", p.model() == null ? "-" : p.model().id);
            row.putInt("ram", p.ramCapacity());
            row.putInt("rom", p.romCapacity());
            row.putInt("used", p.romUsed());
            row.putString("image", p.programDigest());
            row.putString("reason", clip(p.bootFault()));
            row.putDouble("temp", p.temperatureC());
            row.putDouble("watts", p.currentWatts());
        }
        return row;
    }

    /** Commands contain only references previously shown in this menu, never coordinates to load or ROM data. */
    public String action(ServerPlayer player, String command) {
        if (!local(player)) return "denied";
        String[] args = command.split(" ", BATCH + 3);
        if (args.length < 2 || args.length > BATCH + 2) return "stale";
        var level = player.serverLevel();
        if (args[0].equals("cancel")) {
            if (!canCancel(player) || !args[1].equals(transfer.id.toString())) return "stale";
            interrupt();
            return "interrupted";
        }
        var found = discover(level);
        if (!self.central()) {
            if (args.length != 2) return "stale";
            return switch (args[0]) {
                case "pair", "auto", "control" -> pair(player, args[1], !args[0].equals("pair"),
                        args[0].equals("control"), found);
                case "leave" -> leave(player, args[1], found);
                default -> "denied";
            };
        }
        if (busy()) return "busy";
        String op = args[0];
        boolean flash = op.equals("flash"), group = op.equals("group"), forget = op.equals("forget");
        boolean step = op.equals("step");
        if (!(flash || group || forget || step || op.equals("start") || op.equals("stop"))) return "denied";
        int first = flash || group ? 2 : 1;
        if (args.length <= first || args.length - first > BATCH) return "stale";
        if (group && !args[1].matches("[1-8]")) return "stale";
        if (!group && !forget && !self.serviceFault().isEmpty()) return self.serviceFault();
        Set<String> refs = new HashSet<>(Arrays.asList(args).subList(first, args.length));
        if (refs.size() != args.length - first) return "stale";
        List<Link> chosen = new ArrayList<>();
        for (var link : members.values()) {
            var target = found.get(link.id);
            if (!paired(link, target)) target = null;
            if (!refs.remove(ref(link, target))) continue;
            if (!owns(player, link) || target != null && !allowed(player, target)) return "denied";
            if (!group && forget != (target == null)) return "offline";
            chosen.add(link);
        }
        if (!refs.isEmpty()) return "stale";
        if (step) {
            // Preflight every target before the first scan. A physical scan may publish real I/O.
            var paths = DataNetwork.routes(level, self, chosen.stream().map(link -> found.get(link.id)).toList());
            for (var link : chosen) {
                var plc = found.get(link.id);
                if (!paths.containsKey(plc)) return "offline";
                String issue = plc.preflightStep(level);
                if (!issue.isEmpty()) return issue;
            }
            for (var link : chosen) {
                var plc = found.get(link.id);
                String result = live(level, plc) && paired(link, plc) && allowed(player, plc)
                        ? plc.remoteStep(level) : "offline";
                results.put(link.id, result);
            }
            return "checked";
        }
        if (flash) {
            byte[] image = source();
            if (cachedInfo == null || !cachedInfo.digest().equals(args[1])) return "source";
            var paths = DataNetwork.routes(level, self, chosen.stream().map(link -> found.get(link.id)).toList());
            for (var link : chosen) {
                var target = found.get(link.id);
                enqueue(link, target, paths.get(target));
            }
            if (!queue.isEmpty()) {
                begin(level, image, player);
                batchFailed = queue.size() != chosen.size();
            }
            return queue.isEmpty() ? "skipped" : "queued";
        }
        for (var link : chosen) {
            if (group) members.put(link.id, link.inGroup(Integer.parseInt(args[1])));
            else if (forget) forget(link.id);
            else {
                var target = found.get(link.id);
                String result = live(level, target) && paired(link, target)
                        ? target.remoteRun(level, op.equals("start")) : "offline";
                results.put(link.id, result);
            }
        }
        self.setChanged();
        return group ? "grouped" : forget ? "forgot" : "checked";
    }

    private boolean automatic(Link link) {
        return !link.program.isEmpty() && link.program.equals(self.programDigest());
    }

    private boolean canCancel(ServerPlayer player) {
        return busy() && (player.hasPermissions(2) || queue.stream().allMatch(j -> owns(player, j.link)));
    }

    /** Cheap rejection first. POST on the actual receiving chassis is still authoritative. */
    private String checkImage(PlcBlockEntity target) {
        if (target.running()) return "stop_first";
        String fault = target.serviceFault();
        if (!fault.isEmpty()) return fault;
        if (cachedInfo == null) return "source";
        if (cachedInfo.digest().equals(target.programDigest())) return "same";
        if (cachedInfo.rom() > target.romCapacity()) return "rom";
        if (cachedInfo.ram() > target.ramCapacity()) return "ram";
        var cpu = target.model().hardware;
        boolean risc = cpu.isa() == io.github.muxue1230.mi.plc.Target.Isa.RISC;
        int bits = risc ? cachedInfo.risc() : cachedInfo.cisc();
        if (bits == 0) return "isa";
        if (risc ? bits != cpu.bits() : bits > cpu.bits()) return "width";
        return "";
    }

    private boolean enqueue(Link link, PlcBlockEntity target, @Nullable DataNetwork.Route route) {
        String fault = checkImage(target);
        if (fault.isEmpty()) {
            if (route == null) fault = "offline";
            else {
                queue.addLast(new Job(link, target.epoch(), route));
                durations.remove(link.id);
            }
        }
        String status = fault.isEmpty() ? "queued" : fault;
        if (!status.equals(results.put(link.id, status))) self.setChanged();
        return fault.isEmpty();
    }

    private void begin(ServerLevel level, byte[] image, @Nullable ServerPlayer actor) {
        transfer = new Transfer(UUID.randomUUID(), self.epoch(), image, actor);
        batchFailed = false;
        topology = DataNetwork.version();
        lastTick = level.getGameTime();
        sent = elapsed = 0;
    }

    boolean busy() { return transfer != null; }

    void interrupt() {
        if (!busy()) return;
        while (!queue.isEmpty()) finish("interrupted");
    }

    private void finish(String result) {
        var link = queue.removeFirst().link;
        if (link.equals(members.get(link.id))) {
            results.put(link.id, clip(result));
            durations.put(link.id, elapsed);
        }
        batchFailed |= !"written".equals(result);
        if (queue.isEmpty()) {
            // One acknowledgement at the operator's hub. Automatic firmware
            // traffic, partial batches and disconnected targets stay silent.
            boolean acknowledge = !batchFailed && transfer != null && transfer.actor != null;
            transfer = null;
            if (acknowledge && self.getLevel() instanceof ServerLevel level)
                level.playSound(null, self.getBlockPos(), MiSounds.ROM_WRITTEN.get(),
                        net.minecraft.sounds.SoundSource.BLOCKS, 0.58f, 1f);
        }
        sent = elapsed = 0;
        self.setChanged();
    }

    void tick(ServerLevel level, long now) {
        var t = transfer;
        if (t == null) return;
        if (t.epoch != self.epoch() || !self.serviceFault().isEmpty()
                || t.actor != null && !allowed(t.actor, self)
                || now - lastTick > 1) {
            interrupt();
            return;
        }
        lastTick = now;
        var job = queue.getFirst();
        elapsed++;
        var link = job.link;
        if (!link.equals(members.get(link.id)) || !level.isLoaded(link.pos)
                || !(level.getBlockEntity(link.pos) instanceof PlcBlockEntity target)
                || !live(level, target) || !paired(link, target)) {
            finish("offline");
            return;
        }
        if (t.actor == null ? !automatic(link) : !allowed(t.actor, target)) {
            finish("denied");
            return;
        }
        if (job.epoch != target.epoch() || target.running()) {
            finish("stale");
            return;
        }
        String fault = target.serviceFault();
        if (!fault.isEmpty()) {
            finish(fault);
            return;
        }
        // Avoid traversing a large network for each KiB. Recheck on cable edits,
        // periodically for relay obstructions, and unconditionally at commit.
        if (topology != DataNetwork.version() || now % 10 == 0 || sent == t.image.length) {
            topology = DataNetwork.version();
            if (discover(level).get(link.id) != target) {
                finish("offline");
                return;
            }
        }
        // A separate commit tick leaves time to pull the cable even for the smallest chip.
        if (!job.route.connected(level)) {
            finish("offline");
            return;
        }
        if (sent < t.image.length) {
            sent += job.route.send(level, t.image.length - sent);
            return;
        }
        if (!Arrays.equals(t.image, source())) {
            interrupt();
            return;
        }
        String result = target.installRemote(t.image);
        finish(result.isEmpty() ? "written" : result);
    }

    /** Executed on the level thread by a yielded CALL. Accepting a request is distinct from completing a write. */
    CompoundTag programRequest(ServerLevel level, PlcBlockEntity target, String command) {
        var link = members.get(target.chassisId());
        if (!self.central() || link == null || !paired(link, target) || !live(level, target))
            throw new IllegalArgumentException("PLC_NOT_PAIRED");
        var result = new CompoundTag();
        var route = DataNetwork.route(level, self, target);
        if (route == null || discover(level).get(link.id) != target) throw new IllegalArgumentException("PLC_OFFLINE");
        boolean enabled = automatic(link);
        boolean match = !target.programDigest().isEmpty()
                && target.programDigest().equals(sourceDigest());
        result.putDouble("group", link.group);
        result.putDouble("rate", route.rate());
        result.putDouble("wireless", route.wireless() ? 1 : 0);
        result.putDouble("control", enabled && link.controls ? 1 : 0);
        result.putDouble("fault", target.fault() == null ? 0 : 1);
        result.putDouble("enabled", enabled ? 1 : 0);
        result.putDouble("current", match ? 1 : 0);
        if (command.equals("start") || command.equals("stop")) {
            // An older flash-only grant never authorizes a change of run state. A firmware START
            // is conditional on the *current* LIB digest, including after interrupted transfers.
            if (!enabled || !link.controls || !self.serviceFault().isEmpty() || busy())
                throw new IllegalArgumentException("PLC_NOT_AUTHORIZED");
            boolean start = command.equals("start");
            if (start && (!match || target.fault() != null)) throw new IllegalArgumentException("PLC_NOT_READY");
            if (target.running() != start) {
                String outcome = target.remoteRun(level, start);
                if (target.running() != start) throw new IllegalArgumentException("PLC_" + outcome);
                results.put(link.id, outcome);
                self.setChanged();
            }
        } else if (command.equals("flash")) {
            if (!enabled || !self.serviceFault().isEmpty()) throw new IllegalArgumentException("PLC_NOT_AUTHORIZED");
            if (!match && !busy()) {
                var image = source();
                if (cachedInfo == null) throw new IllegalArgumentException("PLC_NO_IMAGE");
                if (enqueue(link, target, route)) begin(level, image, null);
                else throw new IllegalArgumentException("PLC_NOT_READY");
            }
        }
        result.putDouble("running", target.running() ? 1 : 0);
        result.putDouble("sent", busy() && queue.getFirst().link.equals(link) ? sent : match ? cachedImage.length : 0);
        result.putDouble("total", cachedImage.length);
        result.putDouble("ticks", durations.getOrDefault(link.id, 0));
        String state = results.getOrDefault(link.id, "");
        result.putDouble("failed", switch (state) {
            case "", "queued", "same", "written", "started", "stopped" -> 0;
            default -> 1;
        });
        result.putDouble("transferring", busy() ? 1 : 0);
        result.putDouble("accepted", queue.stream().anyMatch(j -> j.link.equals(link)) ? 1 : 0);
        return result;
    }
}
