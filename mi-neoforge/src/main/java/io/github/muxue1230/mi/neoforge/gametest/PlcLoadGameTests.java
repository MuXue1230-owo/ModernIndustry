package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.machines.MiControl;
import io.github.muxue1230.mi.machines.MiItems;
import io.github.muxue1230.mi.machines.control.plc.PlcBlock.PlcBlockEntity;
import io.github.muxue1230.mi.machines.control.plc.PlcScans;
import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.runtime.Binary;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Opt-in, full level ticks. Run with -Pmi_plc_ticks=1200 and optionally -Pmi_plc_terms=2000. */
@GameTestHolder("mi_soak")
public final class PlcLoadGameTests {
    private PlcLoadGameTests() {}

    private static final int[] COUNTS = {0, 1, 5, 10};
    private static final int WARMUP = 600;
    private static final String ST = """
            SCAN 1
            sum := 0;
            FOR i := 1 TO %d DO
                sum := sum + i;
            END_FOR;
            frames := frames + 1;
            """;

    @GameTestGenerator
    public static List<TestFunction> controllers() {
        int ticks = Integer.getInteger("mi.plcLoadTicks", 0);
        if (ticks <= 0) return List.of();
        int terms = Integer.getInteger("mi.plcLoadTerms", 512);
        return List.of(new TestFunction("mi_soak", "plcload", "mi_soak:" + MvpGameTests.TEMPLATE,
                (ticks + WARMUP) * COUNTS.length + 200, 0, true, h -> new Run(h, ticks, terms).start()));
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
        byte[] program;

        Run(GameTestHelper helper, int ticks, int terms) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.ticks = ticks;
            this.terms = terms;
            source = String.format(Locale.ROOT, ST, terms);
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
            int count = COUNTS[phase];
            String label = count == 0 ? "idle" : "plc-" + count;
            for (int i = 0; i < count; i++) {
                var pos = new BlockPos(1 + i % 4 * 2, 70, 1 + i / 4 * 2);
                level.setBlockAndUpdate(pos, MiControl.FACTORY_CONTROLLER.get().defaultBlockState());
                var board = (PlcBlockEntity) level.getBlockEntity(pos);
                board.setItem(board.mainRomSlot(), new ItemStack(MiItems.ROM_2.get()));
                board.setItem(board.ramSlot1(), new ItemStack(MiItems.RAM_2.get()));
                board.setItem(board.cpuSlot(), new ItemStack(MiItems.RISC_CPU_3.get()));
                board.accept(20_000, 0);
                if (!board.writeProgramToRom(source)) throw new IllegalStateException("Cannot compile " + board.buildError());
                board.setRunning(true);
                verifyBoard(board);
                boards.add(board);
            }
            warmup = new FactorySamples(label + "-warmup", WARMUP);
            measured = new FactorySamples(label, ticks);
            samples.add(warmup);
            samples.add(measured);
            batch = null;
            warmup.begin();
        }

        private void verifyBoard(PlcBlockEntity board) {
            var image = board.installedImage();
            var firmware = Mirm.read(image);
            if (board.model() != CpuModel.RISC_3 || board.romCapacity() != 32768 || board.ramCapacity() != 65536
                    || board.scanTicks() != 1 || !board.running() || firmware.arch() != Target.Isa.RISC.id
                    || !firmware.text(Target.Isa.RISC).target().equals(CpuModel.RISC_3.hardware)) {
                throw new IllegalStateException("Unexpected load fixture at " + board.getBlockPos());
            }
            if (program == null) program = image;
            else if (!Arrays.equals(program, image)) throw new IllegalStateException("PLC load images differ");
            checked++;
        }

        private void tick(ServerTickEvent.Post event) {
            if (event.getServer() != level.getServer()) return;
            try {
                boolean warming = warmup.count() < WARMUP;
                var current = warming ? warmup : measured;
                current.record(event.getServer(), batch);
                if (batch != null && batch.failed() != 0) {
                    // Correlate misses with -Xlog:gc,safepoint:stdout:timemillis,tags without
                    // adding a clock read per instruction or changing the recorded tick.
                    checks.add("event_time_ms=" + System.currentTimeMillis() + " server_tick="
                            + event.getServer().getTickCount() + " plcs=" + boards.size()
                            + " warmup=" + warming + " " + batch);
                }
                batch = null;
                // Refill identical LV buffers between samples, outside the server's timed section.
                for (int i = 0; i < boards.size(); i++) boards.get(i).accept(20_000, 0);
                if (warming && current.count() == WARMUP) measured.begin();
                if (measured.count() == ticks) {
                    verify();
                    if (++phase == COUNTS.length) finish(null);
                    else setup();
                }
            } catch (Exception | AssertionError e) {
                finish(e);
            }
        }

        private void verify() {
            int expected = WARMUP + ticks;
            int sum = terms * (terms + 1) / 2;
            for (var sample : List.of(warmup, measured)) {
                if (sample.jobs() != (long) boards.size() * sample.count() || sample.faults() != 0)
                    failures.add("Incomplete batch " + sample.report().lines().findFirst().orElseThrow());
            }
            for (var board : boards) {
                var memory = board.variables();
                String line = "plcs=" + boards.size() + " pos=" + board.getBlockPos().toShortString()
                        + " scans=" + board.scans() + " sum=" + memory.get("sum") + " frames=" + memory.get("frames")
                        + " last=" + board.lastUsed() + "/" + board.instructionLimit() + " fault=" + board.fault();
                checks.add(line);
                if (board.scans() != expected || !board.running() || board.fault() != null
                        || memory.getOrDefault("sum", -1d) != sum || memory.getOrDefault("frames", -1d) != expected)
                    failures.add(line);
            }
        }

        private void finish(Throwable failure) {
            NeoForge.EVENT_BUS.unregister(collect);
            try {
                trace.close();
                level.setChunkForced(0, 0, false);
                var dir = Files.createDirectories(Path.of(System.getProperty("mi.plcLoadSamples")));
                var text = new StringBuilder("cpu=risc_3 ram=RAM_2 rom=ROM_2 period=1 seed=" + level.getSeed()
                        + " terms=" + terms + " warmup=" + WARMUP + " samples=" + ticks
                        + " host_cpus=" + Runtime.getRuntime().availableProcessors() + "\n");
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
                Files.writeString(dir.resolve("input.st"), source);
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
