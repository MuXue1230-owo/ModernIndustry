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
    CHEMICAL_LOOP(MiSounds.CHEMICAL_LOOP_SOUNDS, 0.44f, 1f),
    FURNACE_ROAR(MiSounds.FURNACE_ROAR_SOUNDS, 0.61f, 1f),
    ARC_FURNACE(MiSounds.ARC_FURNACE_SOUNDS, 0.63f, 1f),
    GAS_TURBINE(MiSounds.GAS_TURBINE_SOUNDS, 0.63f, 1f),
    STEAM_TURBINE(MiSounds.STEAM_TURBINE_SOUNDS, 0.54f, 1f),
    STEAM_HAMMER(MiSounds.STEAM_HAMMER_SOUNDS, 0.72f, 1f),
    STEAM_ENGINE(MiSounds.STEAM_ENGINE_SOUNDS, 0.57f, 1f),
    ROLLING_MILL(MiSounds.ROLLING_MILL_SOUNDS, 0.57f, 1f),
    HYDRAULIC_PRESS(MiSounds.HYDRAULIC_PRESS_SOUNDS, 0.66f, 1f),
    SHEAR(MiSounds.SHEAR_SOUNDS, 0.59f, 1f),
    CRUSHER(MiSounds.CRUSHER_SOUNDS, 0.64f, 1f),
    MINING_DRILL(MiSounds.MINING_DRILL_SOUNDS, 0.61f, 1f),
    PUMPJACK(MiSounds.PUMPJACK_SOUNDS, 0.56f, 1f),
    MACHINING(MiSounds.MACHINING_SOUNDS, 0.53f, 1f),
    ASSEMBLY(MiSounds.ASSEMBLY_SOUNDS, 0.49f, 1f),
    BOILER(MiSounds.BOILER_SOUNDS, 0.51f, 1f),
    FLARE(MiSounds.FLARE_SOUNDS, 0.47f, 1f),
    DRAWING(MiSounds.ROLLING_MILL_SOUNDS, 0.44f, 1.19f),
    RECOVERY(MiSounds.BOILER_SOUNDS, 0.41f, 0.91f);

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
        return switch (controller.machineName()) {
            case "oil_pump_controller" -> PUMPJACK;
            case "jaw_crusher_controller" -> CRUSHER;
            case "machining_center_controller" -> MACHINING;
            case "assembly_station_controller" -> ASSEMBLY;
            case "flying_shear_controller" -> SHEAR;
            case "mining_rig_controller" -> MINING_DRILL;
            case "forge_press_controller" -> HYDRAULIC_PRESS;
            case "steam_hammer_controller" -> STEAM_HAMMER;
            case "steam_engine_controller" -> STEAM_ENGINE;
            case "drawing_bench_controller" -> DRAWING;
            case "heat_recovery_boiler_controller" -> RECOVERY;
            default -> switch (controller.kind()) {
                case ELECTRIC -> TRANSFORMER_HUM;
                case CLEAN -> CLEAN_HUM;
                case CHEMICAL -> CHEMICAL_LOOP;
                case FURNACE -> FURNACE_ROAR;
                case BOILER -> BOILER;
                case FLARE -> FLARE;
                case ARC -> ARC_FURNACE;
                case GAS_TURBINE -> GAS_TURBINE;
                case STEAM -> STEAM_TURBINE;
                case MECHANICAL -> ROLLING_MILL;
                default -> null;
            };
        };
    }
}
