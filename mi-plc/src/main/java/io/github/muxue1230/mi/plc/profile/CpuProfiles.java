package io.github.muxue1230.mi.plc.profile;

import io.github.muxue1230.mi.plc.Target;

import java.util.EnumMap;
import java.util.Map;

/** 一次重载发布整个型号表。扫描拿到的 Selection 始终引用原有的不可变版本。 */
public record CpuProfiles(long version, Map<CpuModel, CpuProfile> models) {
    public record Selection(long version, CpuProfile profile) {}

    public CpuProfiles {
        if (version < 0) throw new IllegalArgumentException("Negative profile version");
        models = Map.copyOf(models);
        for (var model : CpuModel.values()) {
            var profile = models.get(model);
            if (profile == null || profile.model() != model) throw new IllegalArgumentException("Missing " + model.id);
        }
    }

    public static CpuProfiles defaults() {
        var models = new EnumMap<CpuModel, CpuProfile>(CpuModel.class);
        for (var model : CpuModel.values()) models.put(model, model.defaults());
        return new CpuProfiles(0, models);
    }

    public CpuProfiles replace(Map<CpuModel, CpuProfile> replacement) {
        return new CpuProfiles(Math.incrementExact(version), replacement);
    }

    public CpuProfile profile(Target hardware) { return models.get(CpuModel.installed(hardware)); }

    public Selection select(Target hardware) { return new Selection(version, profile(hardware)); }
}
