package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.api.energy.EnergyMedium;
import io.github.muxue1230.mi.core.registry.MiSounds;
import io.github.muxue1230.mi.machines.MiPower;
import io.github.muxue1230.mi.machines.power.ElectricMotorBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** MI_GUICHECK_SCENE=audio, MI_GUICHECK_CREATE=1. Test world only. */
final class DevGuiCheckAudio {
    private static final BlockPos FIRST = new BlockPos(4, 90, 0);
    private static final int COUNT = 20;
    private static BlockPos motor(int n) { return FIRST.offset(n / 4, 0, n % 4); }
    private static final BlockPos LAST = motor(COUNT - 1);
    private static final BlockPos FAR = FIRST.east(32);
    private static int starts, loops, stops;
    private static final java.util.Map<BlockPos, SoundInstance> drives = new java.util.HashMap<>();

    private DevGuiCheckAudio() {}

    static void tick(Minecraft mc, int t) {
        var manager = mc.getSoundManager();
        if (t == 0) {
            manager.addListener((sound, event, range) -> {
                if (sound.getLocation().equals(MiSounds.MOTOR_RUN_SOUNDS.start().id())) starts++;
                else if (sound.getLocation().equals(MiSounds.MOTOR_RUN.id())) {
                    drives.put(BlockPos.containing(sound.getX(), sound.getY(), sound.getZ()), sound);
                    loops++;
                } else if (sound.getLocation().equals(MiSounds.MOTOR_RUN_SOUNDS.stop().id())) stops++;
                else return;
                com.mojang.logging.LogUtils.getLogger().info("[mi-audio] " + sound.getLocation() + " " + counts());
            });
            DevGuiCheck.server((level, sp) -> {
                for (int x : new int[]{0, 32})
                    level.setBlockAndUpdate(new BlockPos(x, 89, 0), Blocks.STONE.defaultBlockState());
                sp.teleportTo(.5, 90, .5);
            });
        }
        if (t == 20) {
            DevGuiCheck.server((level, sp) -> {
                for (int i = 0; i <= COUNT; i++) {
                    BlockPos pos = i == COUNT ? FAR : motor(i);
                    level.removeBlock(pos, false);
                    level.setBlockAndUpdate(pos, MiPower.ELECTRIC_MOTOR.get().defaultBlockState());
                }
            });
        }
        if (t >= 50 && t < 425) DevGuiCheck.server((level, sp) -> {
            if (t < 105) for (int i = 0; i < COUNT - 1; i++) drive(level, motor(i));
            if (t < 265) drive(level, LAST);
            drive(level, FAR);
            if (t == 340) sp.teleportTo(32.5, 90, .5);
            if (t == 396) sp.teleportTo(.5, 90, .5);
        });
        if (t == 45) require(!powered(mc, FIRST) && !powered(mc, LAST), "idle drives");
        if (t == 325 || t == 355 || t == 383) {
            com.mojang.logging.LogUtils.getLogger().info("[mi-audio] test {} listener={} state={} entity={} camera={}",
                    t, manager.getListenerTransform().position(), mc.level.getBlockState(FAR),
                    mc.level.getBlockEntity(FAR), mc.gameRenderer.getMainCamera().getPosition());
            DevGuiCheck.server((level, sp) -> com.mojang.logging.LogUtils.getLogger().info(
                    "[mi-audio] test {} server={} entity={}", t, level.getBlockState(FAR), level.getBlockEntity(FAR)));
        }
        if (t == 95 || t == 245 || t == 383) {
            int expectedStops = t == 95 ? 0 : t == 245 ? COUNT - 1 : COUNT;
            require(starts == COUNT && loops == (t == 383 ? COUNT + 1 : COUNT) && stops == expectedStops, "edges at " + t);
            for (int i = 0; i < COUNT; i++) {
                boolean running = t == 95 || t == 245 && i == COUNT - 1;
                if (t != 383) require(powered(mc, motor(i)) == running, "power at " + i);
                var sound = drives.get(motor(i));
                require(sound != null && manager.isActive(sound) == running, "voice at " + i);
                if (running) require(sound.isLooping() && sound.getDelay() == 0 && sound.getVolume() > 0
                        && !sound.getSound().shouldStream(), "static loop at " + i);
            }
            if (t == 383) require(powered(mc, FAR) && drives.containsKey(FAR) && manager.isActive(drives.get(FAR)),
                    "walk into active station");
        }
        if (t == 328) require(!powered(mc, LAST) && stops == COUNT && !manager.isActive(drives.get(LAST)), "actual stop");
        if (t == 460) {
            require(starts == COUNT && loops == COUNT + 1 && stops == COUNT
                    && drives.values().stream().noneMatch(manager::isActive), "departure");
            com.mojang.logging.LogUtils.getLogger().info("[mi-audio] PASS " + counts());
            mc.stop();
        }
    }

    private static boolean powered(Minecraft mc, BlockPos pos) {
        var state = mc.level.getBlockState(pos);
        require(state.is(MiPower.ELECTRIC_MOTOR.get()), "motor missing at " + pos);
        return state.getValue(BlockStateProperties.POWERED);
    }

    private static void drive(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof ElectricMotorBlock.MotorBlockEntity motor) {
            motor.endpoint(EnergyMedium.MECHANICAL).extract(500);
            motor.endpoint(EnergyMedium.ELECTRIC).accept(500, 0);
        }
    }

    private static String counts() {
        return "starts=" + starts + " loops=" + loops + " stops=" + stops;
    }

    private static void require(boolean ok, String label) {
        if (!ok) throw new IllegalStateException("[mi-audio] " + label + " " + counts());
    }
}
