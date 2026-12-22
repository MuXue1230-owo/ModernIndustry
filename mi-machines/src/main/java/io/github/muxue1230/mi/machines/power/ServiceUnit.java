package io.github.muxue1230.mi.machines.power;

import io.github.muxue1230.mi.api.unit.Temperature;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.material.MaterialCatalogue;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** One installed part. Heat is conserved as joules, even when the replacement has a different heat capacity. */
public final class ServiceUnit {
    private final ServiceProfile.Design design;
    private ResourceLocation stock;
    private int grade = 8;
    private int treatment;
    private boolean fitted;
    private ServiceProfile rating;
    private double damage, heat, remainder;
    private long updated = -1, measured = -1;
    private double watts, dissipated, current;
    private boolean tripped;

    public ServiceUnit(ServiceProfile.Design design) {
        this.design = design;
        stock = design.reference();
    }

    public ServiceProfile.Design design() { return design; }
    public ResourceLocation stock() { return stock; }
    public int grade() { return grade; }
    public int treatment() { return treatment; }
    public boolean fitted() { return fitted; }
    public double remaining() { return 1 - damage; }

    /** Comparable nominal work budget. Actual hours also depend on load, heat and server settings. */
    public double ratedHours() {
        var r = rating();
        return r == null ? 0 : r.lifeJ() * MiDataComponents.lifeFactor(treatment) / design.watts() / 3600;
    }
    public Component label() {
        var m = MaterialCatalogue.lookup(stock);
        return m == null ? Component.literal(stock.toString()) : Component.translatable(m.translation());
    }

    /** Unmarked legacy drives retain their original rating. Cables still use their actual reference metal. */
    public @Nullable ServiceProfile rating() {
        if (!fitted && design.role() != ServiceProfile.Role.CABLE && design.role() != ServiceProfile.Role.PIPE) return null;
        if (rating == null) rating = design.rating(stock, grade, treatment);
        return rating;
    }

    private double cooled(long now) {
        var r = rating();
        return heat <= 0 || r == null || updated < 0 || now <= updated ? heat :
                heat * Math.exp(-(now - updated) * .05 * r.cooling() / r.capacity());
    }

    public double storedHeat(long now) { return cooled(now); }

    public double rise(long now) {
        var r = rating();
        return r == null ? 0 : cooled(now) / r.capacity();
    }

    public double temperature(long now) { return Temperature.toCelsius(Temperature.AMBIENT) + rise(now); }

    public boolean tripped(long now) {
        var r = rating();
        return r != null && tripped && rise(now) > r.limit() * .75;
    }

    public boolean unavailable(long now) { return rating() != null && (damage >= 1 || tripped(now)); }

    /** Limit effective rating above the continuous temperature or at end of life. */
    public double derating(long now) {
        var r = rating();
        if (r == null) return 1;
        if (unavailable(now)) return 0;
        double overload = Math.max(0, rise(now) / r.limit() - 1);
        return (1 - .4 * Math.max(0, (damage - .75) * 4)) * Math.clamp(1 - overload, .25, 1);
    }

    public double resistance(double baseOhm, long now) {
        var r = rating();
        return r == null ? baseOhm : baseOhm * r.resistance() * (1 + r.alpha() * rise(now)) * (1 + damage * .15);
    }

    public double efficiency(double nominal, long now) {
        var r = rating();
        if (r == null) return nominal;
        double temp = design.role() == ServiceProfile.Role.MOTOR ? 1 + r.alpha() * rise(now) : 1;
        return Math.clamp(1 - r.loss() * temp * (1 + .5 * damage), .05, 1);
    }

    public double throughput(long now) { return rating() == null ? 1 : rating.throughput() * derating(now); }
    public double torque(double nominal, long now) { return rating() == null ? nominal : rating.torque() * derating(now); }
    public double lastPower(long now) { return recent(now) ? watts : 0; }
    public double lastLoss(long now) { return recent(now) ? dissipated : 0; }
    public double lastCurrent(long now) { return recent(now) ? current : 0; }
    private boolean recent(long now) { return measured >= 0 && now >= measured && now - measured <= 20; }

    /** An active thermoelectric sink has to withdraw heat before it can generate electricity. */
    public double takeHeat(long now, double request) {
        if (!(request > 0) || !Double.isFinite(request) || rating() == null) return 0;
        double available = cooled(now);
        double taken = Math.min(request, available);
        heat = available - taken;
        updated = now;
        return taken;
    }

    /** Input and heat are energies for this period. Idle and blocked ticks cause no new damage. */
    public void work(long now, double seconds, double input, double waste, double amps) {
        var r = rating();
        if (r == null || !(seconds > 0)) return;
        measured = now;
        watts = input / seconds;
        dissipated = waste / seconds;
        current = amps;
        if (!(input > 0 || waste > 0)) return;
        boolean hot = tripped(now);
        heat = cooled(now) + Math.max(0, waste);
        updated = now;
        double relative = heat / (r.capacity() * r.limit());
        tripped = hot || relative >= 1.5;
        // Temperature accelerates degradation. A loaded part wears by processed work, not by wall time.
        double stress = Math.clamp(watts / (design.watts() * r.throughput()), 0, 3);
        double accel = (1 + Math.max(0, stress * stress - 1)) * Math.min(32, 1 + 8 * Math.pow(Math.max(0, relative - .75), 2));
        if (fitted) damage = Math.min(1, damage + Math.max(0, input) * accel * MiServerConfig.wearMultiplier
                / (r.lifeJ() * MiDataComponents.lifeFactor(treatment)));
    }

    /** Carry fractional useful energy. It is not available until a whole joule has accumulated. */
    public long convert(long now, long input, double efficiency) {
        if (input <= 0) return 0;
        double useful = input * efficiency;
        long output = (long) Math.floor(useful + remainder);
        remainder = useful + remainder - output;
        work(now, .05, input, input - useful, 0);
        return output;
    }

    /** A gearbox is billed on extraction. Unused fractional output is kept across demands. */
    long available(long input, double efficiency) {
        return (long) Math.floor(input * efficiency + remainder);
    }

    long draw(long now, double seconds, long output, double efficiency) {
        if (output <= 0) return 0;
        long cost = (long) Math.ceil(Math.nextDown((output - remainder) / efficiency));
        remainder = Math.clamp(remainder + cost * efficiency - output, 0, Math.nextDown(1.0));
        work(now, seconds, cost, cost * (1 - efficiency), 0);
        return cost;
    }

    public boolean canReplace(ItemStack stack) {
        if (!ServiceProfile.enabled() || !design.accepts(stack)) return false;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        int g = MiDataComponents.workmanship(stack);
        int t = MiDataComponents.treatment(stack);
        return design.rating(id, g, t) != null
                && (!fitted || !stock.equals(id) || grade != g || treatment != t || damage > .001);
    }

    public void replace(ItemStack stack, long now) {
        boolean cooling = tripped(now);
        heat = cooled(now);
        updated = now;
        stock = BuiltInRegistries.ITEM.getKey(stack.getItem());
        grade = MiDataComponents.workmanship(stack);
        treatment = MiDataComponents.treatment(stack);
        fitted = true;
        rating = null;
        damage = 0;
        measured = -1;
        var r = rating();
        tripped = r != null && (rise(now) >= r.limit() * 1.5 || (cooling && rise(now) > r.limit() * .75));
    }

    public void place(ItemStack stack) {
        if (stack.has(MiDataComponents.SERVICE_PART.get()) || stack.has(MiDataComponents.WORKMANSHIP.get())) {
            stock = stack.getOrDefault(MiDataComponents.SERVICE_PART.get(), design.reference());
            grade = MiDataComponents.workmanship(stack);
            treatment = MiDataComponents.treatment(stack);
            fitted = true;
            rating = null;
        }
        var state = stack.get(MiDataComponents.SERVICE_STATE.get());
        if (state != null) readState(state);
    }

    public void drop(ItemStack stack) {
        if (fitted) {
            stack.set(MiDataComponents.SERVICE_PART.get(), stock);
            stack.set(MiDataComponents.WORKMANSHIP.get(), grade);
            if (treatment != 0) stack.set(MiDataComponents.HEAT_TREATMENT.get(), treatment);
        }
        var state = state();
        if (!state.isEmpty()) stack.set(MiDataComponents.SERVICE_STATE.get(), state);
    }

    private CompoundTag state() {
        var t = new CompoundTag();
        if (damage > 0) t.putDouble("damage", damage);
        if (remainder > 0) t.putDouble("remainder", remainder);
        if (heat > 0) {
            t.putDouble("heat_j", heat);
            t.putLong("at", updated);
            t.putBoolean("tripped", tripped);
        }
        return t;
    }

    public void save(CompoundTag root) {
        var t = state();
        if (fitted) {
            t.putString("part", stock.toString());
            t.putInt("grade", grade);
            if (treatment != 0) t.putInt("treatment", treatment);
        }
        if (!t.isEmpty()) root.put("service", t);
    }

    private static double read(CompoundTag t, String k, double ceiling) {
        double v = t.getDouble(k);
        return Double.isFinite(v) ? Math.clamp(v, 0, ceiling) : 0;
    }

    private void readState(CompoundTag t) {
        heat = read(t, "heat_j", 1e13);
        damage = read(t, "damage", 1);
        remainder = read(t, "remainder", Math.nextDown(1.0));
        updated = Math.max(0, t.getLong("at"));
        tripped = t.getBoolean("tripped");
    }

    public void load(CompoundTag root) {
        var t = root.getCompound("service");
        var id = ResourceLocation.tryParse(t.getString("part"));
        fitted = id != null && !t.getString("part").isBlank();
        stock = fitted ? id : design.reference();
        grade = fitted ? Math.clamp(t.getInt("grade"), 0, 8) : 8;
        treatment = fitted ? Math.clamp(t.getInt("treatment"), 0, 3) : 0;
        rating = null;
        measured = -1;
        readState(t);
    }
}
