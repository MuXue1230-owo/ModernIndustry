package io.github.muxue1230.mi.neoforge.client;

import io.github.muxue1230.mi.core.registry.MiSounds;
import io.github.muxue1230.mi.machines.effect.MachineControllerBlock;
import io.github.muxue1230.mi.machines.power.AirBlowerBlock;
import io.github.muxue1230.mi.machines.power.ElectricMotorBlock;
import io.github.muxue1230.mi.machines.power.WaterPumpBlock;
import net.minecraft.world.level.block.Block;

enum MachineTrack {
    MOTOR_RUN(MiSounds.MOTOR_RUN_SOUNDS, 0.43f, 1f),
    PUMP(MiSounds.PUMP_SOUNDS, 0.47f, 1f),
    BLOWER(MiSounds.BLOWER_SOUNDS, 0.42f, 1f),
    TRANSFORMER_HUM(MiSounds.TRANSFORMER_HUM_SOUNDS, 0.38f, 1f),
    CLEAN_HUM(MiSounds.CLEAN_HUM_SOUNDS, 0.37f, 1f),
    CHEMICAL_LOOP(MiSounds.CHEMICAL_LOOP_SOUNDS, 0.44f, 1f);

    final MiSounds.Cycle cycle;
    final float volume, pitch;

    MachineTrack(MiSounds.Cycle cycle, float volume, float pitch) {
        this.cycle = cycle;
        this.volume = volume;
        this.pitch = pitch;
    }

    static MachineTrack of(Block block) {
        if (block instanceof ElectricMotorBlock) return MOTOR_RUN;
        if (block instanceof WaterPumpBlock) return PUMP;
        if (block instanceof AirBlowerBlock) return BLOWER;
        if (!(block instanceof MachineControllerBlock controller)) return null;
        return switch (controller.kind()) {
            case ELECTRIC -> TRANSFORMER_HUM;
            case CLEAN -> CLEAN_HUM;
            case CHEMICAL -> CHEMICAL_LOOP;
            default -> null;
        };
    }
}
