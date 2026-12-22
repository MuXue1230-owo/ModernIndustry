package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.MiConstants;
import io.github.muxue1230.mi.api.energy.VoltageTier;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** Calibrate once per material/grade combination. MI-P has no access to the machine or its buffers. */
public record ServiceProfile(double resistance, double alpha, double loss, double throughput,
                             double torque, double capacity, double cooling, double limit, double lifeJ) {
    public static final String CHANNEL = "mi_physics:service/v1";
    private static volatile Function<CompoundTag, CompoundTag> model;
    private static final Map<Key, Optional<ServiceProfile>> CACHE = new ConcurrentHashMap<>();
    private record Key(Design design, ResourceLocation stock, int grade, int treatment) {}

    public enum Role { CABLE, PIPE, SHAFT, MOTOR, GEARBOX, HEATER, TURBINE_BLADE, GENERATOR }

    public record Design(Role role, ResourceLocation reference, long watts, TagKey<Item> parts) {
        Design(Role role, String reference, long watts, String parts) {
            this(role, MiConstants.id(reference), watts, TagKey.create(Registries.ITEM, MiConstants.id("service/" + parts)));
        }

        public boolean accepts(ItemStack stack) {
            return !stack.isEmpty() && stack.is(parts) && valid(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        }

        public @Nullable ServiceProfile rating(ResourceLocation stock, int grade, int treatment) {
            if (!enabled() || !valid(stock)) return null;
            return CACHE.computeIfAbsent(new Key(this, stock, Math.clamp(grade, 0, 8), Math.clamp(treatment, 0, 3)), ServiceProfile::compute).orElse(null);
        }
    }

    public static final Design BLADES = new Design(Role.TURBINE_BLADE, "turbine_blade", 1_000_000, "turbine_blades");
    public static final Design GENERATOR = new Design(Role.GENERATOR, "copper_coil", 1_000_000, "windings");
    private static final Design PIPE = new Design(Role.PIPE, "steel_pipe", 200_000, "pipes");
    private static final Design SHAFT = new Design(Role.SHAFT, "steel_rod", 25_000, "rods");
    private static final Design MOTOR = new Design(Role.MOTOR, "copper_wire", ElectricMotorBlock.RATED_POWER, "windings");
    private static final Design GEARBOX = new Design(Role.GEARBOX, "alloy_steel_gear", 20_000, "gears");
    private static final Design ELECTRIC = new Design(Role.HEATER, "steel_pipe", HeaterBlock.ELECTRIC_POWER, "pipes");
    private static final Design FUEL = new Design(Role.HEATER, "steel_pipe", HeaterBlock.COMBUSTION_POWER, "pipes");
    private static final Map<VoltageTier, Design> CABLES = new java.util.EnumMap<>(VoltageTier.class);
    static {
        for (var tier : VoltageTier.values()) CABLES.put(tier, new Design(Role.CABLE,
                tier.ordinal() < VoltageTier.HV.ordinal() ? "copper_wire" : "aluminum_wire",
                tier.lineCapacity(), "conductors"));
    }

    public static @Nullable Design design(Block block) {
        if (block instanceof ShaftBlock) return SHAFT;
        if (block instanceof ServiceLineBlock line) return line.tier() == null ? PIPE : CABLES.get(line.tier());
        if (block instanceof GearboxBlock) return GEARBOX;
        if (block instanceof ElectricMotorBlock) return MOTOR;
        if (block instanceof HeaterBlock heater) return heater.electric() ? ELECTRIC : FUEL;
        return null;
    }

    public static boolean enabled() { return model != null; }

    @SuppressWarnings("unchecked")
    public static void install(Object hook) {
        if (hook instanceof Function<?, ?> f) {
            model = (Function<CompoundTag, CompoundTag>) f;
            CACHE.clear();
            MiCore.LOGGER.info("Enabled optional {} component ratings", CHANNEL);
        }
    }

    private static boolean valid(ResourceLocation stock) {
        var s = MaterialCatalogue.lookup(stock);
        return s != null && s.family() == MaterialCatalogue.Family.METAL && s.conductivity() > 0
                && s.strength() > 0 && s.toughness() > 0;
    }

    private static CompoundTag input(ResourceLocation id, int grade, int treatment) {
        var s = MaterialCatalogue.lookup(id).effective(grade, treatment);
        var t = new CompoundTag();
        t.putInt("density", s.density());
        t.putInt("cp", s.heatCapacity());
        t.putDouble("thermal", s.thermal());
        t.putInt("electrical", s.conductivity());
        t.putInt("strength", s.strength());
        t.putInt("toughness", s.toughness());
        t.putInt("hardness", Math.max(1, s.hardness()));
        t.putInt("grade", grade);
        return t;
    }

    private static double field(CompoundTag t, String key, double min, double max) {
        double d = t.getDouble(key);
        if (!t.contains(key) || !Double.isFinite(d) || d < min || d > max) throw new IllegalArgumentException(key);
        return d;
    }

    private static Optional<ServiceProfile> compute(Key key) {
        try {
            var d = key.design;
            var request = new CompoundTag();
            request.putString("role", d.role.name());
            request.putLong("watts", d.watts);
            request.put("stock", input(key.stock, key.grade, key.treatment));
            request.put("reference", input(d.reference, 8, 0));
            var t = model.apply(request);
            return Optional.of(new ServiceProfile(field(t, "resistance", .01, 100), field(t, "alpha", 0, .02),
                    field(t, "loss", 0, .95), field(t, "throughput", .01, 5), field(t, "torque", 1, 1e7),
                    field(t, "capacity", .001, 1e12), field(t, "cooling", .001, 1e6),
                    field(t, "limit", 1, 5000), field(t, "life_j", 1, 1e18)));
        } catch (RuntimeException failure) {
            MiCore.LOGGER.warn("Ignoring invalid MI-P service calibration {}", key, failure);
            return Optional.empty();
        }
    }
}
