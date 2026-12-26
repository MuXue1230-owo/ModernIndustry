package io.github.muxue1230.mi.core.registry;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.platform.MiPlatform;
import io.github.muxue1230.mi.platform.Registrar;
import io.github.muxue1230.mi.platform.RegistryRef;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;

/**
 * 单声道定位音效。OpenAI Sound 声源经剪辑、分层混音后导出为 Vorbis。
 * assets/mi/sounds/、sounds.json 和中英文字幕键与这里的名字一一对应。
 */
public final class MiSounds {
    private static final Registrar<SoundEvent> SOUNDS = MiPlatform.get().registrar(Registries.SOUND_EVENT, MiConstants.MOD_ID);

    /** Lead is the number of client ticks before the preloaded run loop fades in. */
    public record Cycle(RegistryRef<SoundEvent> start, RegistryRef<SoundEvent> run,
                        RegistryRef<SoundEvent> stop, int leadTicks) {}

    private static Cycle cycle(String stem, int leadTicks) {
        return new Cycle(register(stem + "_start"), register(stem), register(stem + "_stop"), leadTicks);
    }

    public static final Cycle MOTOR_RUN_SOUNDS = cycle("machine.motor_run", 7);
    public static final Cycle PUMP_SOUNDS = cycle("machine.pump", 8);
    public static final Cycle BLOWER_SOUNDS = cycle("machine.blower", 9);
    public static final Cycle TRANSFORMER_HUM_SOUNDS = cycle("machine.transformer_hum", 4);
    public static final Cycle CLEAN_HUM_SOUNDS = cycle("machine.clean_hum", 9);
    public static final Cycle CHEMICAL_LOOP_SOUNDS = cycle("machine.chemical_loop", 8);
    public static final Cycle FURNACE_ROAR_SOUNDS = cycle("machine.furnace_roar", 12);
    public static final Cycle ARC_FURNACE_SOUNDS = cycle("machine.arc_furnace", 6);
    public static final Cycle GAS_TURBINE_SOUNDS = cycle("machine.gas_turbine", 17);
    public static final Cycle STEAM_TURBINE_SOUNDS = cycle("machine.steam_turbine", 14);
    public static final Cycle STEAM_HAMMER_SOUNDS = cycle("machine.steam_hammer", 8);
    public static final Cycle STEAM_ENGINE_SOUNDS = cycle("machine.steam_engine", 10);
    public static final Cycle ROLLING_MILL_SOUNDS = cycle("machine.rolling_mill", 7);
    public static final Cycle HYDRAULIC_PRESS_SOUNDS = cycle("machine.hydraulic_press", 8);
    public static final Cycle SHEAR_SOUNDS = cycle("machine.shear", 5);
    public static final Cycle CRUSHER_SOUNDS = cycle("machine.crusher", 12);
    public static final Cycle MINING_DRILL_SOUNDS = cycle("machine.mining_drill", 13);
    public static final Cycle PUMPJACK_SOUNDS = cycle("machine.pumpjack", 11);
    public static final Cycle MACHINING_SOUNDS = cycle("machine.machining", 12);
    public static final Cycle ASSEMBLY_SOUNDS = cycle("machine.assembly", 5);
    public static final Cycle BOILER_SOUNDS = cycle("machine.boiler", 10);
    public static final Cycle FLARE_SOUNDS = cycle("machine.flare", 8);

    // Keep the original run-event references available to callers.
    public static final RegistryRef<SoundEvent> MOTOR_RUN = MOTOR_RUN_SOUNDS.run();
    public static final RegistryRef<SoundEvent> PUMP = PUMP_SOUNDS.run();
    public static final RegistryRef<SoundEvent> BLOWER = BLOWER_SOUNDS.run();
    public static final RegistryRef<SoundEvent> TRANSFORMER_HUM = TRANSFORMER_HUM_SOUNDS.run();
    public static final RegistryRef<SoundEvent> CLEAN_HUM = CLEAN_HUM_SOUNDS.run();
    public static final RegistryRef<SoundEvent> CHEMICAL_LOOP = CHEMICAL_LOOP_SOUNDS.run();
    public static final RegistryRef<SoundEvent> FURNACE_ROAR = FURNACE_ROAR_SOUNDS.run();
    public static final RegistryRef<SoundEvent> ARC_FURNACE = ARC_FURNACE_SOUNDS.run();
    public static final RegistryRef<SoundEvent> GAS_TURBINE = GAS_TURBINE_SOUNDS.run();
    public static final RegistryRef<SoundEvent> STEAM_TURBINE = STEAM_TURBINE_SOUNDS.run();
    public static final RegistryRef<SoundEvent> STEAM_HAMMER = STEAM_HAMMER_SOUNDS.run();
    public static final RegistryRef<SoundEvent> STEAM_ENGINE = STEAM_ENGINE_SOUNDS.run();
    public static final RegistryRef<SoundEvent> ROLLING_MILL = ROLLING_MILL_SOUNDS.run();
    public static final RegistryRef<SoundEvent> HYDRAULIC_PRESS = HYDRAULIC_PRESS_SOUNDS.run();
    public static final RegistryRef<SoundEvent> SHEAR = SHEAR_SOUNDS.run();
    public static final RegistryRef<SoundEvent> CRUSHER = CRUSHER_SOUNDS.run();
    public static final RegistryRef<SoundEvent> MINING_DRILL = MINING_DRILL_SOUNDS.run();
    public static final RegistryRef<SoundEvent> PUMPJACK = PUMPJACK_SOUNDS.run();
    public static final RegistryRef<SoundEvent> MACHINING = MACHINING_SOUNDS.run();
    public static final RegistryRef<SoundEvent> ASSEMBLY = ASSEMBLY_SOUNDS.run();
    public static final RegistryRef<SoundEvent> BOILER = BOILER_SOUNDS.run();
    public static final RegistryRef<SoundEvent> FLARE = FLARE_SOUNDS.run();
    public static final RegistryRef<SoundEvent> HAND_CRUSHER = register("machine.hand_crusher");
    public static final RegistryRef<SoundEvent> STRUCTURE_FORMED = register("machine.structure_formed");
    public static final RegistryRef<SoundEvent> ARM_MOVE = register("machine.arm_move");
    public static final RegistryRef<SoundEvent> LAB_OPEN = register("machine.lab_open");
    public static final RegistryRef<SoundEvent> LAB_PASS = register("machine.lab_pass");
    public static final RegistryRef<SoundEvent> LAB_FAIL = register("machine.lab_fail");
    public static final RegistryRef<SoundEvent> ROM_WRITTEN = register("machine.rom_written");
    public static final RegistryRef<SoundEvent> BREAKER_TRIP = register("electric.breaker_trip");
    public static final RegistryRef<SoundEvent> BREAKER_CLOSE = register("electric.breaker_close");

    private MiSounds() {}

    private static RegistryRef<SoundEvent> register(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(MiConstants.id(name)));
    }

    public static void init() {
        // 触发静态初始化
    }
}
