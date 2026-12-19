package io.github.muxue1230.mi.neoforge.gametest;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.machines.control.plc.PlcScans;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static io.github.muxue1230.mi.neoforge.gametest.FactoryLine.expect;

/** Opt in with -Pmi_factory_ticks=24000 or 240000. A separate template namespace isolates the server. */
@GameTestHolder("mi_soak")
public final class UnattendedFactoryGameTests {
    private UnattendedFactoryGameTests() {}
    private static final int WARMUP = 600;

    @GameTestGenerator
    public static List<TestFunction> factory() {
        int ticks = Integer.getInteger("mi.factoryTicks", 0);
        if (ticks <= 0) return List.of();
        return List.of(new TestFunction("mi_soak", "productionline", "mi_soak:" + MvpGameTests.TEMPLATE,
                2 * (ticks + WARMUP) + 400, 0, true, h -> new Run(h, ticks).start()));
    }

    private static final class Run {
        final GameTestHelper helper;
        final ServerLevel level;
        final int ticks;
        final FactorySamples idle, active;
        final ArrayList<String> interactions = new ArrayList<>();
        final Consumer<ServerTickEvent.Post> sampler = this::sample;
        final Consumer<PlayerInteractEvent.RightClickBlock> use = this::interaction;
        final Consumer<PlayerInteractEvent.LeftClickBlock> hit = this::interaction;
        FactoryLine plant;
        PlcScans.Sample batch;
        AutoCloseable trace;
        int elapsed;
        boolean measuring;

        Run(GameTestHelper helper, int ticks) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.ticks = ticks;
            idle = new FactorySamples("idle", ticks);
            active = new FactorySamples("factory", ticks);
        }

        private void interaction(PlayerInteractEvent event) {
            if (!measuring || event.getLevel() != level) return;
            var id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(event.getPos()).getBlock());
            if (id.getNamespace().equals(MiConstants.MOD_ID))
                interactions.add(active.count() + "," + event.getClass().getSimpleName() + "," + id + "," + event.getPos().asLong());
        }

        void start() {
            plant = new FactoryLine(level);
            var bus = NeoForge.EVENT_BUS;
            bus.addListener(PlayerInteractEvent.RightClickBlock.class, use);
            bus.addListener(PlayerInteractEvent.LeftClickBlock.class, hit);
            bus.addListener(ServerTickEvent.Post.class, sampler);
            System.out.println("[MI-M8] warming up " + WARMUP + " ticks before " + ticks + " idle and " + ticks + " production samples");
        }

        // ServerTickEvent.Post follows MinecraftServer's tick accounting. One listener avoids
        // GameTestHelper.onEachTick scheduling half a million callbacks up front.
        private void sample(ServerTickEvent.Post e) {
            if (e.getServer() != level.getServer()) return;
            try {
                int tick = ++elapsed;
                if (tick == WARMUP) idle.begin();
                if (tick > WARMUP && tick <= WARMUP + ticks) {
                    idle.record(e.getServer(), null);
                    if (idle.count() == ticks) {
                        System.out.println("[MI-M8] " + idle.report());
                        plant.build();
                    }
                }
                if (tick == 2 * WARMUP + ticks) {
                    plant.commission(ticks);
                    trace = PlcScans.observe(level, s -> batch = s);
                    active.begin();
                    measuring = true;
                } else if (measuring) {
                    active.record(e.getServer(), batch);
                    batch = null;
                    plant.observe(active.count());
                    if (active.count() == ticks) {
                        plant.verify(ticks);
                        expect(interactions.isEmpty(), "MI player interactions " + interactions.size());
                        expect(active.jobs() > 0 && active.faults() == 0, "Missing or failed PLC scans");
                        expect(active.mspt() - idle.mspt() <= 5.0, "Factory overhead exceeded 5 ms");
                        finish(null);
                    }
                }
            } catch (Exception | AssertionError failure) {
                finish(failure);
            }
        }

        private void finish(Throwable failure) {
            measuring = false;
            var bus = NeoForge.EVENT_BUS;
            bus.unregister(sampler);
            bus.unregister(use);
            bus.unregister(hit);
            try {
                if (trace != null) trace.close();
                var dest = Path.of(System.getProperty("mi.factorySamples"));
                Files.createDirectories(dest);
                String result = failure == null ? "PASS" : "FAIL " + failure;
                var report = String.format(Locale.ROOT, "factory_ticks=%d warmup_ticks=%d mi_interactions=%d delta_mspt=%.6f%n",
                        ticks, WARMUP, interactions.size(), active.mspt() - idle.mspt())
                        + idle.report() + "\n" + active.report() + "\n" + String.join("\n", plant.events()) + "\n" + result + "\n";
                System.out.println("[MI-M8] " + report);
                Files.writeString(dest.resolve("report.txt"), report);
                Files.writeString(dest.resolve("interactions.csv"), "tick,event,block,pos\n" + String.join("\n", interactions));
                idle.write(dest);
                active.write(dest);
            } catch (Exception ex) {
                if (failure == null) failure = ex;
                else failure.addSuppressed(ex);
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
