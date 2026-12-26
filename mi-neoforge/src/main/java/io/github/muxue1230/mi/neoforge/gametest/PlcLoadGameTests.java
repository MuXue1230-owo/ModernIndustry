package io.github.muxue1230.mi.neoforge.gametest;

import com.mojang.authlib.GameProfile;
import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcRomItem;
import io.github.muxue1230.mi.machines.control.plc.PlcScans;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.runtime.Binary;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Opt-in level ticks. -Pmi_plc_ticks=1200 runs the original 0/1/5/10 controller load.
 * Select the actual installed CPU and a sum from the player's SCAN 1 example with
 * -Pmi_plc_cpu=cisc_3 -Pmi_plc_terms=1190. The default remains 512 terms on RISC III.
 * Use -Pmi_plc_clock for a 16 MHz C program and 64 MiB SRAM per tier III board.
 * Add -Pmi_plc_ice to put one real packed ice block over every 16 MHz room station.
 * Add -Pmi_plc_paced to sample at 20 TPS instead of running GameTest ticks back to back.
 * Add -Pmi_plc_room for 64 T5 stations. With -Pmi_plc_clock they start on the same
 * tick and each run the full SCAN 1 workload. Without it they keep staggered SCAN 5.
 */
@GameTestHolder("mi_soak")
public final class PlcLoadGameTests {
    private PlcLoadGameTests() {}

    private static final boolean CLOCK = Boolean.getBoolean("mi.plcLoadClock");
    private static final boolean ICE = Boolean.getBoolean("mi.plcLoadIce");
    private static final boolean PACED = Boolean.getBoolean("mi.plcLoadPaced");
    private static final boolean CATCH_UP = Boolean.getBoolean("mi.plcLoadCatchup");
    private static final long PERIOD_NS = 1_000_000_000L / 20;
    private static final boolean ROOM = Boolean.getBoolean("mi.plcLoadRoom");
    private static final int STATIONS = 64;
    // Optional comparison only. Let the normal scheduler see a measured full scan
    // on every board, without changing its queue capacity, workers or deadline.
    private static final int PRIME_STEPS = ROOM && CLOCK && Boolean.getBoolean("mi.plcLoadPrime") ? 8 : 0;
    private static final int[] COUNTS = ROOM ? new int[]{0, STATIONS} : CLOCK ? new int[]{0, 1} : new int[]{0, 1, 5, 10};
    private static final CpuModel MODEL = CpuModel.fromId(
            System.getProperty("mi.plcLoadCpu", ROOM && !CLOCK ? "risc_2" : "risc_3"));
    private static final int PERIOD = ROOM && !CLOCK ? 5 : 1;
    private static final int WARMUP = 600;
    private static final int CLOCK_HZ = 16_000_000;
    private static final int CYCLES_PER_TICK = CLOCK_HZ / 20;
    private static final int MIN_CYCLES = CYCLES_PER_TICK - CYCLES_PER_TICK / 1000;
    private static final String ST = """
            SCAN %d
            %ssum := 0;
            FOR i := 1 TO %d DO
                sum := sum + i;
            END_FOR;
            frames := frames + 1;
            """;

    // Keep both variants above 99.9% of a tick on the stock tier III profiles.
    // The first scan changes the oscillator, so charge full work starting at scan 2.
    private static final String MHZ = """
            #!MI-PLC 2
            #@language c
            #@target %s
            #include <miplcstd.h>
            MI_SCAN(1);
            int frames, sum;
            void scan(void) {
                frames++;
                if (!mi_reg_read(MI_CPU_HZ)) {
                    mi_reg_write(MI_CPU_HZ, %d);
                    return;
                }
                sum = 0;
                int i;
                for (i = 1; i <= %d; i++) sum = sum + i;
            }
            """;

    private static boolean saturated(PlcBlockEntity board, int cycles) {
        return board.instructionLimit() == CYCLES_PER_TICK && cycles >= MIN_CYCLES && cycles <= CYCLES_PER_TICK;
    }

    private static ItemStack processor() {
        return new ItemStack(switch (MODEL) {
            case RISC_1 -> MiItems.CPU_1.get();
            case RISC_2 -> MiItems.RISC_CPU_2.get();
            case RISC_3 -> MiItems.RISC_CPU_3.get();
            case CISC_2 -> MiItems.HIGH_SPEED_PROCESSOR.get();
            case CISC_3 -> MiItems.CISC_CPU_3.get();
        });
    }

    @GameTestGenerator
    public static List<TestFunction> controllers() {
        int ticks = Integer.getInteger("mi.plcLoadTicks", 0);
        if (ticks <= 0) return List.of();
        int terms = Integer.getInteger("mi.plcLoadTerms", ROOM ? 16 : 512);
        return List.of(new TestFunction("mi_soak", "plcload", "mi_soak:" + MvpGameTests.TEMPLATE,
                (ticks + WARMUP) * COUNTS.length + (ROOM ? 1200 : 200), 0, true, h -> new Run(h, ticks, terms).start()));
    }

    /** One stopped T6, 64 empty T5 stations, and the same service actions used by the player menu. */
    private static final class Room {
        private static final int BATCH = 16;
        private final PlcBlockEntity hub;
        private final ServerPlayer operator;
        private final byte[] image;
        private final List<PlcBlockEntity> boards;
        private int requested, verified, primed, started, elapsed;

        Room(ServerLevel level, String source, List<PlcBlockEntity> boards) {
            this.boards = boards;
            for (int x = 4; x < 12; x++) for (int z = 4; z < 12; z++)
                level.setBlockAndUpdate(new BlockPos(x, 69, z), MiControl.DATA_CABLE.get().defaultBlockState());
            var center = new BlockPos(7, 68, 7);
            level.setBlockAndUpdate(center, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
            hub = (PlcBlockEntity) level.getBlockEntity(center);
            PlcGameTests.equipStandard(hub);
            hub.setRunning(false);
            hub.setLabel("hub");
            if (!hub.writeProgramToRom("ready := 1;")) throw new AssertionError(hub.buildError());
            image = PlcToolchain.compile(MODEL.hardware, source).image();
            var lib = new ItemStack(MiItems.ROM_2.get());
            if (!PlcRomItem.writeImage(lib, image, "")) throw new AssertionError("Cannot write LIB");
            hub.setItem(hub.libRomSlot(), lib);
            operator = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "[MI Room]"));
            operator.setGameMode(GameType.SURVIVAL);
            operator.setPos(Vec3.atCenterOf(center));
            for (int i = 0; i < STATIONS; i++) {
                var pos = new BlockPos(4 + i % 8, 70, 4 + i / 8);
                if (CLOCK) level.setBlockAndUpdate(pos.above(), (ICE ? Blocks.PACKED_ICE : Blocks.AIR).defaultBlockState());
                level.setBlockAndUpdate(pos, MiControl.PLC.get().defaultBlockState());
                var p = (PlcBlockEntity) level.getBlockEntity(pos);
                p.setItem(p.mainRomSlot(), new ItemStack(MiItems.ROM_2.get()));
                p.setItem(p.ramSlot1(), new ItemStack((CLOCK ? MiItems.RAM_64M : MiItems.RAM_2).get()));
                p.setItem(p.cpuSlot(), processor());
                p.accept(20_000, 0);
                p.setRunning(false);
                p.setLabel("rack-" + i);
                if (p.central() || PlcRomItem.hasProgram(p.getItem(p.mainRomSlot())))
                    throw new AssertionError("Station " + i + " is not blank");
                var candidates = p.room().view(operator).getList("rows", Tag.TAG_COMPOUND);
                if (candidates.size() != 1) throw new AssertionError("Expected one hub for " + i);
                var result = p.room().action(operator, "pair " + candidates.getCompound(0).getString("ref"));
                if (!result.equals("paired")) throw new AssertionError("Pair " + i + " " + result);
                boards.add(p);
            }
        }

        private ListTag links(CompoundTag menu) {
            var rows = menu.getList("rows", Tag.TAG_COMPOUND);
            if (rows.size() != STATIONS) throw new AssertionError("Lost stations " + rows.size());
            for (int i = 0; i < STATIONS; i++) {
                var row = rows.getCompound(i);
                if (!row.getBoolean("live") || !row.getBoolean("access") || !row.getString("label").equals("rack-" + i))
                    throw new AssertionError("Station " + i + " " + row);
            }
            return rows;
        }

        boolean ready() { return started == STATIONS; }

        void advance() {
            if (++elapsed > 900) throw new AssertionError("Commissioning stalled");
            for (var p : boards) p.accept(20_000, 0);
            var menu = hub.room().view(operator);
            if (menu.getInt("queue") != 0) return;
            var rows = links(menu);
            // Demand a receipt and read back each ROM while every newly flashed station is still stopped.
            while (verified < requested) {
                var p = boards.get(verified);
                var row = rows.getCompound(verified);
                if (!row.getString("result").equals("written") || p.running() || p.scans() != 0
                        || !Arrays.equals(image, p.installedImage())) throw new AssertionError("Readback " + row);
                verified++;
            }
            if (requested < STATIONS) {
                var cmd = new StringBuilder("flash ").append(menu.getString("source"));
                for (int i = requested; i < requested + BATCH; i++) cmd.append(' ').append(rows.getCompound(i).getString("ref"));
                var result = hub.room().action(operator, cmd.toString());
                if (!result.equals("queued") || hub.room().view(operator).getInt("queue") != BATCH)
                    throw new AssertionError("Batch " + requested + " " + result);
                requested += BATCH;
                return;
            }
            // Each command still respects the menu's batch limit. At 16 MHz issue
            // every start in the same Post so the first scan is simultaneous.
            boolean step = primed < PRIME_STEPS;
            int end = CLOCK ? STATIONS : started + 1;
            for (int first = started; first < end; first += BATCH) {
                var cmd = new StringBuilder(step ? "step" : "start");
                int stop = Math.min(end, first + BATCH);
                for (int i = first; i < stop; i++) cmd.append(' ').append(rows.getCompound(i).getString("ref"));
                var result = hub.room().action(operator, cmd.toString());
                for (int i = first; i < stop; i++) {
                    var p = boards.get(i);
                    if (!result.equals("checked") || p.running() == step || p.fault() != null
                            || step && (p.scans() != primed + 1 || primed > 0 && !saturated(p, p.lastUsed())))
                        throw new AssertionError("Station " + i + " " + result + " " + p.fault());
                }
            }
            if (step) primed++;
            else started = end;
        }

        String check() {
            var menu = hub.room().view(operator);
            links(menu);
            if (menu.getInt("queue") != 0 || !ready()) throw new AssertionError("Pending room operations");
            return "paired=" + boards.size() + " batches=" + requested / BATCH + " flashed=" + verified
                    + " started=" + started + " staging_ticks=" + elapsed + " prime_steps=" + primed;
        }
    }

    private static final class Run {
        final GameTestHelper helper;
        final ServerLevel level;
        final int ticks, terms;
        final String source;
        final List<FactorySamples> samples = new ArrayList<>();
        final List<PlcBlockEntity> boards = new ArrayList<>();
        final List<String> checks = new ArrayList<>();
        final List<String> failures = new ArrayList<>();
        final Consumer<ServerTickEvent.Post> collect = this::tick;
        AutoCloseable trace;
        PlcScans.Sample batch;
        FactorySamples warmup, measured;
        int phase, checked;
        long minCycles, maxCycles;
        int fullTicks;
        long deliveredCycles;
        double peakWatts, peakTemperature;
        int firstThrottle, throttledBoardTicks;
        long nextTick, sampleStart;
        byte[] program;
        Room room;

        Run(GameTestHelper helper, int ticks, int terms) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.ticks = ticks;
            this.terms = CLOCK ? (MODEL == CpuModel.RISC_3 ? 19500 : 22200) : terms;
            source = CLOCK ? String.format(Locale.ROOT, MHZ, ROOM ? "plc" : "central", CLOCK_HZ, this.terms)
                    : ROOM && terms == 1
                    ? "SCAN " + PERIOD + "\nVAR frames : INT; END_VAR\nframes := frames + 1;\n"
                    : String.format(Locale.ROOT, ST, PERIOD, ROOM ? "VAR sum, i, frames : INT; END_VAR\n" : "", terms);
        }

        void start() {
            // GameTest randomizes the structure coordinates. Keep the measured chunk and its neighbors fixed.
            level.setChunkForced(0, 0, true);
            level.getChunk(0, 0);
            trace = PlcScans.observe(level, s -> batch = s);
            NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, collect);
            setup();
        }

        private void setup() {
            for (var board : boards) level.setBlockAndUpdate(board.getBlockPos(), Blocks.AIR.defaultBlockState());
            boards.clear();
            minCycles = Long.MAX_VALUE;
            maxCycles = 0;
            fullTicks = 0;
            deliveredCycles = 0;
            peakWatts = peakTemperature = 0;
            firstThrottle = throttledBoardTicks = 0;
            int count = COUNTS[phase];
            String label = count == 0 ? "idle" : "plc-" + count;
            if (ROOM && count > 0) room = new Room(level, source, boards);
            else installControllers(count);
            warmup = new FactorySamples(label + "-warmup", WARMUP);
            measured = new FactorySamples(label, ticks);
            samples.add(warmup);
            samples.add(measured);
            batch = null;
            if (room == null) warmup.begin();
        }

        private void installControllers(int count) {
            for (int i = 0; i < count; i++) {
                var pos = new BlockPos(1 + i % 4 * 2, 70, 1 + i / 4 * 2);
                level.setBlockAndUpdate(pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
                var board = (PlcBlockEntity) level.getBlockEntity(pos);
                board.setItem(board.mainRomSlot(), new ItemStack(MiItems.ROM_2.get()));
                board.setItem(board.ramSlot1(), new ItemStack((CLOCK ? MiItems.RAM_64M : MiItems.RAM_2).get()));
                board.setItem(board.cpuSlot(), processor());
                board.accept(20_000, 0);
                if (!board.writeProgramToRom(source)) throw new IllegalStateException("Cannot compile " + board.buildError());
                board.setRunning(true);
                verifyBoard(board);
                boards.add(board);
            }
        }

        private void verifyBoard(PlcBlockEntity board) {
            var image = board.installedImage();
            var firmware = Mirm.read(image);
            if (board.model() != MODEL || board.romCapacity() != 32768 || board.ramCapacity() != (CLOCK ? 64 << 20 : 65536)
                    || board.scanTicks() != PERIOD || !board.running() || firmware.arch() != MODEL.hardware.isa().id
                    || !firmware.text(MODEL.hardware.isa()).target().equals(MODEL.hardware)) {
                throw new IllegalStateException("Unexpected load fixture at " + board.getBlockPos()
                        + " model=" + board.model() + " ROM=" + board.romCapacity() + " RAM=" + board.ramCapacity()
                        + " period=" + board.scanTicks() + " running=" + board.running() + " scans=" + board.scans()
                        + " last=" + board.lastUsed() + "/" + board.instructionLimit() + " fault=" + board.fault());
            }
            if (program == null) program = image;
            else if (!Arrays.equals(program, image)) throw new IllegalStateException("PLC load images differ");
            checked++;
        }

        private void tick(ServerTickEvent.Post event) {
            if (event.getServer() != level.getServer()) return;
            try {
                if (batch != null && batch.failed() != 0) {
                    // Correlate misses with -Xlog:gc,safepoint:stdout:timemillis,tags without
                    // adding a clock read per instruction or changing the recorded tick.
                    checks.add("event_time_ms=" + System.currentTimeMillis() + " server_tick="
                            + event.getServer().getTickCount() + " plcs=" + boards.size()
                            + " startup=" + (room != null && !room.ready())
                            + " warmup=" + (warmup.count() < WARMUP) + " " + batch);
                }
                if (room != null) {
                    room.hub.accept(20_000, 0);
                    if (!room.ready()) {
                        room.advance();
                        batch = null;
                        if (room.ready()) {
                            for (int i = 0; i < boards.size(); i++) {
                                var p = boards.get(i);
                                verifyBoard(p);
                                if (p.scans() != expected(i, 0)) throw new AssertionError("Startup scans on " + i);
                            }
                            // Commissioning runs unpaced. Start a fresh pacing
                            // clock here so the first two live scans get the
                            // same inter-tick interval as all later scans.
                            nextTick = 0;
                            warmup.begin();
                        }
                        return;
                    }
                }
                boolean warming = warmup.count() < WARMUP;
                var current = warming ? warmup : measured;
                current.record(event.getServer(), batch);
                if (CLOCK) {
                    for (var board : boards) {
                        peakWatts = Math.max(peakWatts, board.currentWatts());
                        peakTemperature = Math.max(peakTemperature, board.temperatureC());
                        if (board.temperatureC() > 85 && board.instructionLimit() < CYCLES_PER_TICK) {
                            if (firstThrottle == 0) firstThrottle = warmup.count() + measured.count();
                            throttledBoardTicks++;
                        }
                    }
                }
                if (CLOCK && !warming && !boards.isEmpty()) {
                    // Count only a scan actually committed on this tick. A tripped
                    // station may otherwise report a stale, perfectly valid lastUsed.
                    int expected = PRIME_STEPS + WARMUP + measured.count();
                    boolean full = batch != null && batch.jobs() == boards.size() && batch.failed() == 0;
                    for (var board : boards) {
                        int cycles = board.running() && board.scans() == expected ? board.lastUsed() : 0;
                        minCycles = Math.min(minCycles, cycles);
                        maxCycles = Math.max(maxCycles, cycles);
                        full &= saturated(board, cycles);
                        deliveredCycles += cycles;
                    }
                    if (full) fullTicks++;
                }
                batch = null;
                // Refill identical LV buffers between samples, outside the server's timed section.
                for (int i = 0; i < boards.size(); i++) boards.get(i).accept(20_000, 0);
                if (warming && current.count() == WARMUP) {
                    measured.begin();
                    // Start just before the first inter-tick wait, and end just
                    // after the last measured tick. Include slow and idle ticks.
                    sampleStart = System.nanoTime();
                }
                if (measured.count() == ticks) {
                    verify(System.nanoTime() - sampleStart);
                    if (++phase == COUNTS.length) {
                        finish(null);
                        return;
                    }
                    setup();
                }
                if (PACED) pace();
            } catch (Exception | AssertionError e) {
                finish(e);
            }
        }

        // The last station starts at tick zero. Exclude manual steps from automatic
        // job counts, but include them when checking each station's scan and frame counters.
        private int expected(int index, int elapsed) {
            return ROOM && !CLOCK ? Math.ceilDiv(STATIONS - 1 - index + elapsed, PERIOD) : PRIME_STEPS + elapsed;
        }

        // GameTestServer normally drains tasks without waiting for the next tick.
        // ServerTickEvent.Post follows the level's scan barrier and the server's
        // own tick timer. Never add time between Pre and Post or change a timeout.
        private void pace() throws InterruptedException {
            long now = System.nanoTime();
            if (nextTick == 0) nextTick = now;
            // Diagnostic only. Reproduce a long pause followed by two back-to-back
            // server ticks. The pair still gets 100 ms in total, with no extra
            // time at the world's scan barrier or inside the CPU watchdog.
            int periods = 1;
            if (CATCH_UP && !boards.isEmpty() && warmup.count() == WARMUP) {
                int n = measured.count();
                if (n % 10 == 8 && n + 2 <= ticks) periods = 2;
                if (n % 10 == 9) periods = 0;
            }
            nextTick += periods * PERIOD_NS;
            long remaining = nextTick - now;
            if (remaining > 0) java.util.concurrent.TimeUnit.NANOSECONDS.sleep(remaining);
            else nextTick = now; // Do not burst to make up for a missed tick.
        }

        private void verify(long elapsedNanos) {
            int before = failures.size();
            if (room != null) checks.add(room.check());
            int sum = terms * (terms + 1) / 2;
            for (var sample : List.of(warmup, measured)) {
                int start = sample == warmup ? 0 : WARMUP;
                long jobs = 0;
                for (int i = 0; i < boards.size(); i++)
                    jobs += expected(i, start + sample.count()) - expected(i, start);
                if (sample.jobs() != jobs || sample.faults() != 0)
                    failures.add("Incomplete batch " + sample.report().lines().findFirst().orElseThrow());
            }
            int completed = 0;
            long boundaryBytes = 0;
            int saved = 0;
            for (int i = 0; i < boards.size(); i++) {
                var board = boards.get(i);
                int expected = expected(i, WARMUP + ticks);
                var memory = board.variables();
                if (CLOCK && board.running() && board.fault() == null) {
                    // Exercise the actual block save after stopping the measurement clock.
                    var tag = board.saveWithFullMetadata(level.registryAccess());
                    var chunks = tag.getList("plc_boundary", Tag.TAG_BYTE_ARRAY);
                    if (!chunks.isEmpty()) saved++;
                    for (var chunk : chunks) boundaryBytes += ((net.minecraft.nbt.ByteArrayTag) chunk).getAsByteArray().length;
                }
                String line = "plcs=" + boards.size() + " pos=" + board.getBlockPos().toShortString()
                        + (ROOM ? " startup=" + expected(i, 0) : "")
                        + " scans=" + board.scans() + " sum=" + memory.get("sum") + " frames=" + memory.get("frames")
                        + " jit_instructions=" + board.compiledInstructions()
                        + " temperature_c=" + board.temperatureC() + " watts=" + board.currentWatts()
                        + " last=" + board.lastUsed() + "/" + board.instructionLimit() + " fault=" + board.fault();
                checks.add(line);
                if (board.scans() != expected || !board.running() || board.fault() != null
                        || (CLOCK && (!saturated(board, board.lastUsed()) || board.compiledInstructions() == 0))
                        || ((!ROOM || terms != 1) && memory.getOrDefault("sum", -1d) != sum)
                        || memory.getOrDefault("frames", -1d) != expected)
                    failures.add(line);
                else completed++;
            }
            // Include idle ticks in the simulated rate and exclude failed scans.
            if (CLOCK && !boards.isEmpty()) {
                checks.add("min_cycles=" + minCycles + " max_cycles=" + maxCycles);
                checks.add(String.format(Locale.ROOT,
                        "rated_hz=%d cooling=%s peak_watts=%.2f peak_c=%.3f first_throttle=%d throttled_board_ticks=%d"
                                + " saved_boards=%d boundary_bytes=%d",
                        MODEL.ratedHz(), ICE ? "packed_ice" : "ambient", peakWatts, peakTemperature,
                        firstThrottle, throttledBoardTicks, saved, boundaryBytes));
                if (saved != boards.size()) failures.add("PLC boundary save coverage " + saved + "/" + boards.size());
                checks.add(String.format(Locale.ROOT,
                        "demand_boards=%d completed_boards=%d full_ticks=%d/%d delivered_cycles=%d"
                                + " over_50ms=%d elapsed_ns=%d observed_tps=%.6f",
                        boards.size(), completed, fullTicks, measured.count(), deliveredCycles,
                        measured.ticksOver(PERIOD_NS), elapsedNanos, measured.count() * 1e9 / elapsedNanos));
                if (fullTicks != measured.count() || minCycles < MIN_CYCLES || maxCycles > CYCLES_PER_TICK
                        || deliveredCycles != measured.cycles())
                    failures.add("CPU did not sustain 99.9% simulated load on every tick");
            }
            if (failures.size() == before && measured.jobs() > 0) {
                long cycles = measured.cycles();
                checks.add(String.format(Locale.ROOT,
                        "load_boards=%d cycles_per_scan=%.3f simulated_mhz_per_board_at_20tps=%.8f",
                        boards.size(), (double) cycles / measured.jobs(),
                        cycles * 20.0 / measured.count() / boards.size() / 1_000_000));
                checks.add(String.format(Locale.ROOT,
                        "wall_boards=%d wall_ns=%d observed_tps=%.6f host_mcycles_per_second_per_board=%.8f",
                        boards.size(), elapsedNanos, measured.count() * 1e9 / elapsedNanos,
                        cycles * 1e3 / elapsedNanos / boards.size()));
            }
        }

        private void finish(Throwable failure) {
            NeoForge.EVENT_BUS.unregister(collect);
            try {
                trace.close();
                level.setChunkForced(0, 0, false);
                var dir = Files.createDirectories(Path.of(System.getProperty("mi.plcLoadSamples")));
                var text = new StringBuilder("cpu=" + MODEL.id + (CLOCK ? " ram=RAM_64M clock=" + CLOCK_HZ : " ram=RAM_2")
                        + " rom=ROM_2 period=" + PERIOD + " seed=" + level.getSeed()
                        + " terms=" + terms + " warmup=" + WARMUP + " samples=" + ticks
                        + " host_cpus=" + Runtime.getRuntime().availableProcessors()
                        + " pacing=" + (CATCH_UP ? "catchup" : PACED ? "20tps" : "unpaced") + "\n");
                text.append("java=").append(Runtime.version()).append(" max_heap=").append(Runtime.getRuntime().maxMemory())
                        .append(" gc=").append(java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()
                                .stream().map(java.lang.management.MemoryManagerMXBean::getName).toList()).append('\n');
                if (program != null) {
                    Files.write(dir.resolve("program.mirm"), program);
                    text.append("verified_boards=").append(checked).append(" image_bytes=").append(program.length)
                            .append(" image_sha256=").append(Binary.digest(program)).append('\n');
                }
                for (var sample : samples) {
                    sample.write(dir);
                    text.append(sample.report()).append('\n');
                }
                for (var line : checks) text.append(line).append('\n');
                for (var line : failures) text.append("FAIL ").append(line).append('\n');
                if (failure == null && !failures.isEmpty()) failure = new AssertionError(failures.getFirst());
                text.append(failure == null ? "PASS" : "FAIL " + failure).append('\n');
                Files.writeString(dir.resolve(CLOCK ? "input.c" : "input.st"), source);
                Files.writeString(dir.resolve("report.txt"), text);
                System.out.println("[MI-PLC-LOAD] " + text);
            } catch (Exception e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
            if (failure == null) helper.runAfterDelay(1, helper::succeed);
            else {
                failure.printStackTrace();
                String message = failure.toString();
                helper.runAfterDelay(1, () -> helper.fail(message));
            }
        }
    }
}
