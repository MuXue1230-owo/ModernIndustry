package io.github.muxue1230.mi.machines.effect;

import io.github.muxue1230.mi.core.registry.MiSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 设施运行时的装饰效果（光照、粒子、环境音）与接触危害，按设施类型分组。
 * 只看控制器方块状态里的 active（运行中），不读方块实体，客户端和服务端都能直接用。
 */
public final class MachineEffects {
    private MachineEffects() {}

    /** 接触危害：站在 / 贴着运行中的设施时。 */
    public enum Hazard { NONE, HOT, ELECTRIC, MECHANICAL }

    public enum Kind {
        /** 燃料炉、冶炼炉：火光、浓烟、偶尔迸出火星。 */
        FURNACE(13, Hazard.HOT),
        /** 电弧炉：强光、电火花、火焰。 */
        ARC(15, Hazard.HOT),
        /** 燃煤锅炉：炉火、烟、蒸汽。 */
        BOILER(10, Hazard.HOT),
        /** 汽轮机、余热锅炉：白色蒸汽。 */
        STEAM(0, Hazard.MECHANICAL),
        /** 燃气轮机：小火焰、热烟。 */
        GAS_TURBINE(7, Hazard.HOT),
        /** 变电与变流设备、储能：零星电火花，低频嗡鸣。 */
        ELECTRIC(5, Hazard.ELECTRIC),
        /** 电化学、化工：气泡、液滴。 */
        CHEMICAL(0, Hazard.NONE),
        /** 石化：火炬火焰和烟。 */
        FLARE(9, Hazard.HOT),
        /** 破碎、轧制、加工：粉尘、金属屑。 */
        MECHANICAL(0, Hazard.MECHANICAL),
        /** 单晶炉、晶圆线：微光。 */
        CLEAN(6, Hazard.NONE),
        NONE(0, Hazard.NONE);

        public final int light;
        public final Hazard hazard;

        Kind(int light, Hazard hazard) {
            this.light = light;
            this.hazard = hazard;
        }
    }

    private static final Map<String, Kind> BY_NAME = Map.ofEntries(
            Map.entry("blast_furnace_controller", Kind.FURNACE),
            Map.entry("hot_stove_controller", Kind.FURNACE),
            Map.entry("coke_oven_controller", Kind.FURNACE),
            Map.entry("converter_controller", Kind.FURNACE),
            Map.entry("brick_furnace_controller", Kind.FURNACE),
            Map.entry("copper_zinc_plant_controller", Kind.FURNACE),
            Map.entry("direct_reduction_furnace_controller", Kind.FURNACE),
            Map.entry("precision_casting_controller", Kind.FURNACE),
            Map.entry("aluminum_smelter_controller", Kind.FURNACE),
            Map.entry("caster_controller", Kind.FURNACE),
            Map.entry("electric_arc_furnace_controller", Kind.ARC),
            Map.entry("small_boiler_controller", Kind.BOILER),
            Map.entry("large_boiler_controller", Kind.BOILER),
            Map.entry("steam_turbine_controller", Kind.STEAM),
            Map.entry("heat_recovery_boiler_controller", Kind.STEAM),
            Map.entry("gas_turbine_controller", Kind.GAS_TURBINE),
            Map.entry("substation_controller", Kind.ELECTRIC),
            Map.entry("hv_substation_controller", Kind.ELECTRIC),
            Map.entry("ehv_substation_controller", Kind.ELECTRIC),
            Map.entry("uhv_substation_controller", Kind.ELECTRIC),
            Map.entry("rectifier_station_controller", Kind.ELECTRIC),
            Map.entry("inverter_station_controller", Kind.ELECTRIC),
            Map.entry("grid_forming_inverter_controller", Kind.ELECTRIC),
            Map.entry("dcdc_converter_controller", Kind.ELECTRIC),
            Map.entry("hvdc_converter_station_controller", Kind.ELECTRIC),
            Map.entry("battery_bank_controller", Kind.ELECTRIC),
            Map.entry("flow_battery_controller", Kind.ELECTRIC),
            Map.entry("acid_plant_controller", Kind.CHEMICAL),
            Map.entry("electrolysis_plant_controller", Kind.CHEMICAL),
            Map.entry("alumina_refinery_controller", Kind.CHEMICAL),
            Map.entry("chemical_reactor_controller", Kind.CHEMICAL),
            Map.entry("flue_gas_scrubber_controller", Kind.CHEMICAL),
            Map.entry("water_treatment_plant_controller", Kind.CHEMICAL),
            Map.entry("flotation_plant_controller", Kind.CHEMICAL),
            Map.entry("petrochemical_plant_controller", Kind.FLARE),
            Map.entry("jaw_crusher_controller", Kind.MECHANICAL),
            Map.entry("heat_treatment_furnace_controller", Kind.FURNACE),
            Map.entry("forge_press_controller", Kind.MECHANICAL),
            Map.entry("steam_engine_controller", Kind.STEAM),
            Map.entry("steam_hammer_controller", Kind.STEAM),
            Map.entry("drawing_bench_controller", Kind.MECHANICAL),
            Map.entry("rolling_stand_controller", Kind.MECHANICAL),
            Map.entry("flying_shear_controller", Kind.MECHANICAL),
            Map.entry("coiler_controller", Kind.MECHANICAL),
            Map.entry("machining_center_controller", Kind.MECHANICAL),
            Map.entry("assembly_station_controller", Kind.MECHANICAL),
            Map.entry("oil_pump_controller", Kind.MECHANICAL),
            Map.entry("mining_rig_controller", Kind.MECHANICAL),
            Map.entry("crystal_puller_controller", Kind.CLEAN),
            Map.entry("wafer_fab_controller", Kind.CLEAN));

    public static Kind of(String controllerName) {
        return BY_NAME.getOrDefault(controllerName, Kind.NONE);
    }

    /**
     * 客户端每帧随机调用（方块的 animateTick）：在控制器正面和上方放粒子、偶尔放环境音。
     * facing 是控制器正面。
     */
    public static void animate(Kind kind, Level level, BlockPos pos, Direction facing, RandomSource r) {
        animate(kind, "", level, pos, facing, r);
    }

    /** 同上；controllerName 用来挑这台设施自己的环境音（蒸汽锤、破碎机等），没有专门的就按类型放。 */
    public static void animate(Kind kind, String controllerName, Level level, BlockPos pos, Direction facing, RandomSource r) {
        // animateTick 对每个方块大约每秒只调用 0.4 次（和原版熔炉一样），一次放几团才看得出来
        // 渲染细节（客户端配置）：完整 4 团、精简 2 团、最简 1 团（环境音照放）
        int passes = io.github.muxue1230.mi.core.config.MiClientConfig.effectPasses(4);
        for (int i = 0; i < passes; i++) animateOnce(kind, level, pos, facing, r);
        ambient(kind, controllerName, level, pos, r);
    }

    /** Throttle nearby arm strokes without adding a packet or a server ticker. */
    private static final Map<Level, SoundSpacing<SoundEvent>> VOICES = new WeakHashMap<>();
    private record Ambient(java.util.function.Supplier<SoundEvent> sound, int oneIn, float volume, float pitch) {}

    private static Ambient amb(java.util.function.Supplier<SoundEvent> sound, int oneIn, float volume, float pitch) {
        return new Ambient(sound, oneIn, volume, pitch);
    }

    private static final Map<String, Ambient> AMBIENT_BY_NAME = Map.ofEntries(
            Map.entry("steam_engine_controller", amb(MiSounds.STEAM_ENGINE, 1, 0.8f, 1f)),
            Map.entry("steam_hammer_controller", amb(MiSounds.STEAM_HAMMER, 2, 1f, 1f)),
            Map.entry("forge_press_controller", amb(MiSounds.STEAM_HAMMER, 3, 0.9f, 0.7f)),
            Map.entry("jaw_crusher_controller", amb(MiSounds.CRUSHER, 1, 0.9f, 1f)),
            Map.entry("machining_center_controller", amb(MiSounds.MACHINING, 2, 0.7f, 1f)),
            Map.entry("assembly_station_controller", amb(MiSounds.MACHINING, 2, 0.6f, 1.2f)),
            Map.entry("oil_pump_controller", amb(MiSounds.PUMPJACK, 2, 0.8f, 1f)),
            Map.entry("drawing_bench_controller", amb(MiSounds.ROLLING_MILL, 2, 0.6f, 1.3f)),
            Map.entry("heat_recovery_boiler_controller", amb(MiSounds.STEAM_TURBINE, 2, 0.4f, 0.7f)));

    private static Ambient ambientOf(Kind kind) {
        return switch (kind) {
            case FURNACE -> amb(MiSounds.FURNACE_ROAR, 2, 0.8f, 1f);
            case ARC -> amb(MiSounds.ARC_FURNACE, 1, 1f, 1f);
            case BOILER -> amb(MiSounds.FURNACE_ROAR, 2, 0.7f, 0.85f);
            case STEAM -> amb(MiSounds.STEAM_TURBINE, 2, 0.6f, 1f);
            case GAS_TURBINE -> amb(MiSounds.GAS_TURBINE, 1, 0.8f, 1f);
            case ELECTRIC -> amb(MiSounds.TRANSFORMER_HUM, 2, 0.5f, 1f);
            case MECHANICAL -> amb(MiSounds.ROLLING_MILL, 2, 0.7f, 1f);
            case CLEAN -> amb(MiSounds.CLEAN_HUM, 2, 0.4f, 1f);
            default -> null;
        };
    }

    private static void ambient(Kind kind, String controllerName, Level level, BlockPos pos, RandomSource r) {
        switch (kind) {
            // 化工的气泡和火炬的火声原版就很像，继续用原版
            case CHEMICAL -> sound(level, pos, r, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, 30, 0.3f, 1.2f);
            case FLARE -> sound(level, pos, r, SoundEvents.FIRE_AMBIENT, 12, 0.6f, 0.9f);
            default -> {
                Ambient a = AMBIENT_BY_NAME.getOrDefault(controllerName, ambientOf(kind));
                if (a != null) sound(level, pos, r, a.sound().get(), a.oneIn(), a.volume(), a.pitch());
            }
        }
    }

    private static void animateOnce(Kind kind, Level level, BlockPos pos, Direction facing, RandomSource r) {
        double fx = pos.getX() + 0.5 + facing.getStepX() * 0.52;
        double fy = pos.getY() + 0.2 + r.nextDouble() * 0.6;
        double fz = pos.getZ() + 0.5 + facing.getStepZ() * 0.52;
        // 沿正面横向抖开
        double side = (r.nextDouble() - 0.5) * 0.7;
        fx += facing.getStepZ() * side;
        fz += facing.getStepX() * side;
        double tx = pos.getX() + 0.2 + r.nextDouble() * 0.6, ty = pos.getY() + 1.02, tz = pos.getZ() + 0.2 + r.nextDouble() * 0.6;
        switch (kind) {
            case FURNACE -> {
                level.addParticle(ParticleTypes.FLAME, fx, fy, fz, 0, 0, 0);
                level.addParticle(ParticleTypes.SMOKE, fx, fy + 0.2, fz, 0, 0.02, 0);
                if (r.nextInt(5) == 0) level.addParticle(ParticleTypes.LARGE_SMOKE, tx, ty, tz, 0, 0.05, 0);
                if (r.nextInt(8) == 0) level.addParticle(ParticleTypes.LAVA, fx, fy, fz, 0, 0, 0);
            }
            case ARC -> {
                for (int i = 0; i < 3; i++) level.addParticle(ParticleTypes.ELECTRIC_SPARK, fx, fy, fz,
                        (r.nextDouble() - 0.5) * 0.4, r.nextDouble() * 0.3, (r.nextDouble() - 0.5) * 0.4);
                level.addParticle(ParticleTypes.FLAME, fx, fy, fz, 0, 0.01, 0);
                if (r.nextInt(3) == 0) level.addParticle(ParticleTypes.LARGE_SMOKE, tx, ty, tz, 0, 0.06, 0);
            }
            case BOILER -> {
                level.addParticle(ParticleTypes.FLAME, fx, pos.getY() + 0.2 + r.nextDouble() * 0.3, fz, 0, 0, 0);
                if (r.nextInt(3) == 0) level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, tx, ty, tz, 0, 0.04, 0);
                if (r.nextInt(4) == 0) level.addParticle(ParticleTypes.CLOUD, tx, ty, tz, 0, 0.03, 0);
            }
            case STEAM -> {
                if (r.nextInt(2) == 0) level.addParticle(ParticleTypes.CLOUD, tx, ty, tz, (r.nextDouble() - 0.5) * 0.05, 0.05, (r.nextDouble() - 0.5) * 0.05);
            }
            case GAS_TURBINE -> {
                level.addParticle(ParticleTypes.SMALL_FLAME, fx, fy, fz, 0, 0.01, 0);
                if (r.nextInt(2) == 0) level.addParticle(ParticleTypes.SMOKE, tx, ty, tz, 0, 0.06, 0);
            }
            case ELECTRIC -> {
                if (r.nextInt(4) == 0) level.addParticle(ParticleTypes.ELECTRIC_SPARK, fx, fy, fz,
                        (r.nextDouble() - 0.5) * 0.2, r.nextDouble() * 0.15, (r.nextDouble() - 0.5) * 0.2);
            }
            case CHEMICAL -> {
                if (r.nextInt(2) == 0) level.addParticle(ParticleTypes.BUBBLE_POP, tx, ty, tz, 0, 0.02, 0);
                if (r.nextInt(6) == 0) level.addParticle(ParticleTypes.DRIPPING_WATER, fx, pos.getY() + 0.1, fz, 0, 0, 0);
            }
            case FLARE -> {
                level.addParticle(ParticleTypes.FLAME, tx, ty + 0.1, tz, 0, 0.04, 0);
                if (r.nextInt(2) == 0) level.addParticle(ParticleTypes.LARGE_SMOKE, tx, ty + 0.3, tz, 0, 0.07, 0);
            }
            case MECHANICAL -> {
                if (r.nextInt(3) == 0) level.addParticle(ParticleTypes.CRIT, fx, fy, fz,
                        facing.getStepX() * 0.15, 0.1, facing.getStepZ() * 0.15);
                if (r.nextInt(4) == 0) level.addParticle(ParticleTypes.ASH, tx, ty, tz, 0, 0, 0);
            }
            case CLEAN -> {
                if (r.nextInt(5) == 0) level.addParticle(ParticleTypes.END_ROD, tx, ty, tz, 0, 0.01, 0);
            }
            default -> {
            }
        }
    }

    /** 小型动方块（电机、泵、鼓风机）的运转声：从 animateTick 调，约一半的调用放一段。 */
    public static void ambientSound(Level level, BlockPos pos, RandomSource r, SoundEvent sound, float volume) {
        sound(level, pos, r, sound, 2, volume, 1f);
    }

    private static void sound(Level level, BlockPos pos, RandomSource r, SoundEvent sound, int oneIn, float volume, float pitch) {
        if (r.nextInt(oneIn) == 0) level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, sound, SoundSource.BLOCKS,
                volume, pitch * (0.9f + r.nextFloat() * 0.2f), false);
    }


    public static void armSwing(Level level, BlockPos pos) {
        play(level, pos, MiSounds.ARM_MOVE.get(), 0.31f, 1.04f, 10);
    }

    private static void play(Level level, BlockPos pos, SoundEvent sound, float volume, float speed, int ticks) {
        if (!level.isClientSide) return;
        var voices = VOICES.computeIfAbsent(level, unused -> new SoundSpacing<>());
        long cell = BlockPos.asLong(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
        if (voices.admit(level.getGameTime(), cell, sound, ticks))
            level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                    sound, SoundSource.BLOCKS, volume, speed, false);
    }


    /** 服务端：跳闸、烧毁、非同期合闸时的一团电火花和烟。big 时更猛，带火星。 */
    public static void burst(net.minecraft.server.level.ServerLevel level, BlockPos pos, boolean big) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.5, z = pos.getZ() + 0.5;
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y, z, big ? 40 : 14, 0.3, 0.3, 0.3, big ? 0.6 : 0.3);
        level.sendParticles(big ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE, x, y, z, big ? 12 : 5, 0.2, 0.2, 0.2, 0.02);
        if (big) level.sendParticles(ParticleTypes.LAVA, x, y, z, 6, 0.2, 0.2, 0.2, 0);
    }
}
