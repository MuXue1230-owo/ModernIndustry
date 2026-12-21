package io.github.muxue1230.mi.machines.control.plc;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.muxue1230.mi.core.MiCore;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfile;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * M6 权重和 schema 2 机器码周期表在同一批次校验并发布。
 * 从数据包 {@code data/<ns>/mi/plc_cpu/*.json} 加载，方便不改代码调平衡。
 */
public final class PlcCpuProfiles extends SimpleJsonResourceReloadListener {
    private static final Gson GSON = new Gson();

    public record Profile(
            String id,
            PlcHardware.Isa isa,
            int tier,
            int plcBudget,
            int centralBudget,
            int idleWatts,
            int fullWatts,
            // ROM 展开条数系数
            double romAlu,
            double romBranch,
            double romLoop,
            double romRungBase,
            double romRungContact,
            double romFbBuiltin,
            double romArrBlock,
            double romSubCall,
            double romSfc,
            // 运行时周期系数
            double cycAlu,
            double cycBranchFall,
            double cycBranchTaken,
            double cycLoopStep,
            double cycRungBase,
            double cycRungContact,
            double cycFbBuiltin,
            double cycArrBase,
            double cycArrPerElem,
            double cycSubBase,
            double cycSubPerArg,
            double cycSfc
    ) {
        public PlcHardware.CpuSpec toCpuSpec() {
            return new PlcHardware.CpuSpec(tier, isa, plcBudget, centralBudget, idleWatts, fullWatts);
        }
    }

    public static final Profile DEFAULT_GENERIC_1 = new Profile(
            "generic_1", PlcHardware.Isa.GENERIC, 1, 256, 1024, 100, 500,
            1.0, 1.0, 2.0, 1.0, 1.0, 2.0, 2.0, 1.0, 2.0,
            1.0, 1.0, 1.0, 2.0, 1.0, 1.0, 2.0, 2.0, 2.0, 2.0, 1.0, 2.0
    );

    public static final Profile DEFAULT_RISC_2 = new Profile(
            "risc_2", PlcHardware.Isa.RISC, 2, 768, 3072, 200, 800,
            2.0, 2.0, 3.0, 1.0, 2.0, 14.0, 12.0, 4.0, 4.0,
            1.0, 1.0, 1.5, 2.0, 1.0, 2.5, 18.0, 4.0, 4.0, 8.0, 2.5, 4.0
    );

    public static final Profile DEFAULT_CISC_2 = new Profile(
            "cisc_2", PlcHardware.Isa.CISC, 2, 512, 2048, 400, 2000,
            1.0, 1.0, 1.0, 1.0, 0.25, 1.0, 1.0, 1.0, 1.0,
            1.5, 2.0, 2.0, 2.0, 2.0, 0.5, 5.0, 2.0, 0.5, 3.0, 0.5, 2.0
    );

    public static final Profile DEFAULT_RISC_3 = new Profile(
            "risc_3", PlcHardware.Isa.RISC, 3, 3072, 12288, 600, 3000,
            2.0, 2.0, 3.0, 1.0, 2.0, 14.0, 12.0, 4.0, 4.0,
            1.0, 1.0, 1.5, 2.0, 1.0, 2.5, 18.0, 4.0, 4.0, 8.0, 2.5, 4.0
    );

    public static final Profile DEFAULT_CISC_3 = new Profile(
            "cisc_3", PlcHardware.Isa.CISC, 3, 2048, 8192, 1200, 8000,
            1.0, 1.0, 1.0, 1.0, 0.25, 1.0, 1.0, 1.0, 1.0,
            1.5, 2.0, 2.0, 2.0, 2.0, 0.5, 5.0, 2.0, 0.5, 3.0, 0.5, 2.0
    );

    public static final PlcCpuProfiles INSTANCE = new PlcCpuProfiles();

    private static final Set<String> ITEMS = java.util.Arrays.stream(CpuModel.values())
            .map(model -> model.item).collect(Collectors.toUnmodifiableSet());

    // Publish the immutable board descriptors together with the corresponding CPU prices.
    record Tables(Map<String, Profile> legacy, CpuProfiles machine, Map<CpuModel, PlcHardware.CpuSpec> specs) {
        Tables(Map<String, Profile> legacy, CpuProfiles machine) {
            this(Map.copyOf(legacy), machine, machine.models().entrySet().stream()
                    .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> PlcHardware.describe(e.getValue()))));
        }
    }

    private volatile Tables tables = new Tables(defaultMap(), CpuProfiles.defaults());

    private PlcCpuProfiles() {
        super(GSON, "mi/plc_cpu");
    }

    private static Map<String, Profile> defaultMap() {
        Map<String, Profile> m = new LinkedHashMap<>();
        m.put("generic_1", DEFAULT_GENERIC_1);
        m.put("risc_2", DEFAULT_RISC_2);
        m.put("cisc_2", DEFAULT_CISC_2);
        m.put("risc_3", DEFAULT_RISC_3);
        m.put("cisc_3", DEFAULT_CISC_3);
        return m;
    }

    public static Profile of(PlcHardware.Isa isa) {
        if (isa == PlcHardware.Isa.RISC) return ofId("risc_2");
        if (isa == PlcHardware.Isa.CISC) return ofId("cisc_2");
        return ofId("generic_1");
    }

    public static Profile ofId(String id) {
        return INSTANCE.tables.legacy.getOrDefault(id, DEFAULT_GENERIC_1);
    }

    public static Profile ofCpu(PlcHardware.CpuSpec cpu) {
        if (cpu == null) return DEFAULT_GENERIC_1;
        String id = switch (cpu.isa()) {
            case GENERIC -> "generic_1";
            case RISC -> cpu.tier() >= 3 ? "risc_3" : "risc_2";
            case CISC -> cpu.tier() >= 3 ? "cisc_3" : "cisc_2";
        };
        return ofId(id);
    }

    public Map<String, Profile> all() {
        return tables.legacy;
    }

    public CpuProfiles machine() { return tables.machine; }
    PlcHardware.CpuSpec spec(CpuModel model) { return tables.specs.get(model); }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> objects, ResourceManager manager, ProfilerFiller profiler) {
        try {
            tables = load(objects, tables.machine);
        } catch (IllegalArgumentException ex) {
            MiCore.LOGGER.error("PLC CPU 数据包重载失败，保留版本 {}。{}", tables.machine.version(), ex.getMessage());
        }
    }

    static Tables load(Map<ResourceLocation, JsonElement> objects, CpuProfiles previous) {
        Map<String, Profile> loaded = defaultMap();
        var profiles = new EnumMap<CpuModel, CpuProfile>(CpuModel.class);
        for (var e : objects.entrySet()) {
            String id = e.getKey().getPath();
            try {
                if (!e.getValue().isJsonObject()) throw new IllegalArgumentException("Expected profile object");
                JsonObject obj = e.getValue().getAsJsonObject();
                if (ITEMS.contains(id) || obj.has("schema") && !isLegacy(obj)) {
                    var profile = CpuProfileJson.read(id, obj);
                    if (profiles.putIfAbsent(profile.model(), profile) != null) {
                        throw new IllegalArgumentException("Duplicate CPU profile " + id);
                    }
                } else {
                    legacy(loaded, id, obj);
                }
            } catch (RuntimeException ex) {
                throw new IllegalArgumentException(e.getKey() + " " + ex.getMessage(), ex);
            }
        }
        return new Tables(loaded, previous.replace(profiles));
    }

    private static boolean isLegacy(JsonObject obj) {
        var schema = obj.get("schema");
        return schema.isJsonPrimitive() && schema.getAsJsonPrimitive().isNumber() && schema.getAsString().equals("1");
    }

    private static void legacy(Map<String, Profile> loaded, String id, JsonObject obj) {
        Profile base = loaded.getOrDefault(id, DEFAULT_GENERIC_1);
        PlcHardware.Isa isa = parseIsa(str(obj, "isa", base.isa.id));
        JsonObject rom = obj.has("rom_weights") && obj.get("rom_weights").isJsonObject()
                ? obj.getAsJsonObject("rom_weights") : new JsonObject();
        JsonObject cyc = obj.has("cycle_weights") && obj.get("cycle_weights").isJsonObject()
                ? obj.getAsJsonObject("cycle_weights") : new JsonObject();
        loaded.put(id, new Profile(
                id, isa,
                intVal(obj, "tier", base.tier),
                intVal(obj, "plc_budget", base.plcBudget),
                intVal(obj, "central_budget", base.centralBudget),
                intVal(obj, "idle_watts", base.idleWatts),
                intVal(obj, "full_watts", base.fullWatts),
                dbl(rom, "alu_op", base.romAlu),
                dbl(rom, "branch", base.romBranch),
                dbl(rom, "loop_step", base.romLoop),
                dbl(rom, "rung_base", base.romRungBase),
                dbl(rom, "rung_contact", base.romRungContact),
                dbl(rom, "fb_builtin", base.romFbBuiltin),
                dbl(rom, "arr_block", base.romArrBlock),
                dbl(rom, "sub_call", base.romSubCall),
                dbl(rom, "sfc_step", base.romSfc),
                dbl(cyc, "alu_op", base.cycAlu),
                dbl(cyc, "branch_fallthrough", base.cycBranchFall),
                dbl(cyc, "branch_taken", base.cycBranchTaken),
                dbl(cyc, "loop_step", base.cycLoopStep),
                dbl(cyc, "rung_base", base.cycRungBase),
                dbl(cyc, "rung_contact", base.cycRungContact),
                dbl(cyc, "fb_builtin", base.cycFbBuiltin),
                dbl(cyc, "arr_block_base", base.cycArrBase),
                dbl(cyc, "arr_block_per_elem", base.cycArrPerElem),
                dbl(cyc, "sub_call_base", base.cycSubBase),
                dbl(cyc, "sub_call_per_arg", base.cycSubPerArg),
                dbl(cyc, "sfc_step", base.cycSfc)
        ));
    }

    private static PlcHardware.Isa parseIsa(String s) {
        return switch (s.toLowerCase(java.util.Locale.ROOT)) {
            case "risc" -> PlcHardware.Isa.RISC;
            case "cisc" -> PlcHardware.Isa.CISC;
            default -> PlcHardware.Isa.GENERIC;
        };
    }

    private static String str(JsonObject o, String k, String def) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : def;
    }

    private static int intVal(JsonObject o, String k, int def) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : def;
    }

    private static double dbl(JsonObject o, String k, double def) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : def;
    }
}
