package io.github.muxue1230.mi.machines.control.plc;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * PLC 处理器架构周期表与 ROM 展开系数（M5e，规格 §3.6.8）：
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

    private volatile Map<String, Profile> byId = defaultMap();
    private volatile Map<PlcHardware.Isa, Profile> byIsa = defaultIsaMap();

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

    private static Map<PlcHardware.Isa, Profile> defaultIsaMap() {
        Map<PlcHardware.Isa, Profile> m = new EnumMap<>(PlcHardware.Isa.class);
        m.put(PlcHardware.Isa.GENERIC, DEFAULT_GENERIC_1);
        m.put(PlcHardware.Isa.RISC, DEFAULT_RISC_2);
        m.put(PlcHardware.Isa.CISC, DEFAULT_CISC_2);
        return m;
    }

    public static Profile of(PlcHardware.Isa isa) {
        return INSTANCE.byIsa.getOrDefault(isa == null ? PlcHardware.Isa.GENERIC : isa, DEFAULT_GENERIC_1);
    }

    public static Profile ofId(String id) {
        return INSTANCE.byId.getOrDefault(id, DEFAULT_GENERIC_1);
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
        return byId;
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> objects, ResourceManager manager, ProfilerFiller profiler) {
        Map<String, Profile> loaded = defaultMap();
        for (var e : objects.entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject obj = e.getValue().getAsJsonObject();
            String id = e.getKey().getPath();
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
        Map<PlcHardware.Isa, Profile> isaMap = new EnumMap<>(PlcHardware.Isa.class);
        isaMap.put(PlcHardware.Isa.GENERIC, loaded.getOrDefault("generic_1", DEFAULT_GENERIC_1));
        isaMap.put(PlcHardware.Isa.RISC, loaded.getOrDefault("risc_2", DEFAULT_RISC_2));
        isaMap.put(PlcHardware.Isa.CISC, loaded.getOrDefault("cisc_2", DEFAULT_CISC_2));
        this.byId = Map.copyOf(loaded);
        this.byIsa = isaMap;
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
