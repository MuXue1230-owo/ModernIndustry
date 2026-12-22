package io.github.muxue1230.mi.machines.logic;

import io.github.muxue1230.mi.api.machine.DataPointSink;
import io.github.muxue1230.mi.core.config.MiServerConfig;
import io.github.muxue1230.mi.core.machine.WearState;
import io.github.muxue1230.mi.core.registry.MiDataComponents;
import io.github.muxue1230.mi.machines.power.ServiceProfile;
import io.github.muxue1230.mi.machines.power.ServiceUnit;
import net.minecraft.nbt.CompoundTag;

/**
 * A turbine keeps its existing wear meters, wet-steam penalties, scrap and maintenance timer.
 * The fitted sample sets the initial lifetime and the correction to the plant's design efficiency.
 */
final class TurbineParts {
    private ServiceUnit blades = new ServiceUnit(ServiceProfile.BLADES);
    private ServiceUnit coils = new ServiceUnit(ServiceProfile.GENERATOR);

    void complete(MaintenanceSession.Completed done, WearState bladeWear, WearState coilWear) {
        boolean rotor = "blades".equals(done.part());
        if (!rotor && !"generator".equals(done.part())) return;
        var part = new ServiceUnit(rotor ? ServiceProfile.BLADES : ServiceProfile.GENERATOR);
        if (rotor) blades = part;
        else coils = part;
        double life = done.lifeFactor();
        // Saves from older versions only carry the life multiplier, with no installed sample.
        if (!done.newStack().isEmpty()) {
            part.replace(done.newStack(), 0);
            var r = part.rating();
            var nominal = part.design().rating(part.design().reference(), 8, 0);
            if (r != null && nominal != null) {
                life = r.lifeJ() / nominal.lifeJ() * MiDataComponents.lifeFactor(part.treatment());
            }
        }
        (rotor ? bladeWear : coilWear).repair(life);
    }

    double bladeFlow() { return blades.throughput(0); }
    double bladeEfficiency() { return blades.efficiency(1, 0); }
    double coilEfficiency() { return coils.efficiency(1, 0); }

    /** Equivalent full-load hours in addition to the existing synchronisation faults. */
    void generated(WearState generator, long electricJ, long ratedW) {
        if (coils.rating() == null || electricJ <= 0 || ratedW <= 0) return;
        double fullLoad = electricJ / (double) ratedW;
        generator.damageFraction(fullLoad * MiServerConfig.wearMultiplier / (400 * 3600 * generator.lifeFactor()));
    }

    void report(DataPointSink sink) {
        if (blades.rating() != null) {
            sink.put("blades.grade", blades.grade());
            sink.put("blades.flow_factor", bladeFlow());
            sink.put("blades.efficiency_factor", bladeEfficiency());
        }
        if (coils.rating() != null) {
            sink.put("generator.grade", coils.grade());
            sink.put("generator.efficiency_factor", coilEfficiency());
        }
    }

    void save(CompoundTag tag) {
        if (blades.fitted()) {
            var b = new CompoundTag();
            blades.save(b);
            tag.put("fitted_blades", b);
        }
        if (coils.fitted()) {
            var g = new CompoundTag();
            coils.save(g);
            tag.put("fitted_coils", g);
        }
    }

    void load(CompoundTag tag) {
        blades.load(tag.getCompound("fitted_blades"));
        coils.load(tag.getCompound("fitted_coils"));
    }
}
