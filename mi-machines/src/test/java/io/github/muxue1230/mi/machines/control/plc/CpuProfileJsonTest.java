package io.github.muxue1230.mi.machines.control.plc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static org.junit.jupiter.api.Assertions.*;

class CpuProfileJsonTest {
    private static JsonObject read(String name) throws IOException {
        try (var file = CpuProfileJsonTest.class.getResourceAsStream("/data/mi/mi/plc_cpu/" + name + ".json")) {
            return JsonParser.parseString(new String(Objects.requireNonNull(file, name).readAllBytes(),
                    StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("mi", path); }

    private static Map<ResourceLocation, JsonElement> bundled() throws IOException {
        var all = new LinkedHashMap<ResourceLocation, JsonElement>();
        for (var model : CpuModel.values()) all.put(id(model.item), read(model.item));
        for (var old : List.of("generic_1", "cisc_2", "risc_2", "cisc_3", "risc_3")) all.put(id(old), read(old));
        return all;
    }

    @Test
    void resourcePricesMatchTheCompleteOpcodeTablesAndM6KeepsItsBudgets() throws IOException {
        var files = bundled();
        var loaded = PlcCpuProfiles.load(files, CpuProfiles.defaults());
        assertEquals(5, loaded.legacy().size());
        assertEquals(1, loaded.machine().version());
        assertEquals(CpuProfiles.defaults().models(), loaded.machine().models());
        for (var model : CpuModel.values()) {
            var p = loaded.machine().models().get(model);
            assertEquals(PlcHardware.describe(p), loaded.specs().get(model));
            var legacy = loaded.legacy().get(model == RISC_1 ? "generic_1" : model.id);
            assertEquals(legacy.plcBudget() * 16, p.plcBudget());
            assertEquals(legacy.centralBudget() * 16, p.centralBudget());
            assertEquals(legacy.idleWatts(), p.idleWatts());
            assertEquals(legacy.fullWatts(), p.fullWatts());
        }
        files.get(id("cpu_1")).getAsJsonObject().addProperty("plc_budget", 8000);
        files.get(id("cpu_1")).getAsJsonObject().getAsJsonObject("cycles").addProperty("0F", 7);
        var next = PlcCpuProfiles.load(files, loaded.machine());
        assertEquals(2, next.machine().version());
        assertEquals(8000, next.machine().models().get(RISC_1).plcBudget());
        assertEquals(8000, next.specs().get(RISC_1).plcBudget());
        assertEquals(4096, loaded.specs().get(RISC_1).plcBudget());
        assertEquals(7, next.machine().models().get(RISC_1).prices().get(15).base());
        assertEquals(256, next.legacy().get("generic_1").plcBudget());
        assertEquals(4096, loaded.machine().models().get(RISC_1).plcBudget());
    }

    @Test
    void invalidOrUntrustedFieldsRejectTheWholeReplacementAndIdentifyTheResource() throws IOException {
        List<Consumer<JsonObject>> edits = List.of(
                o -> o.remove("schema"), o -> o.addProperty("schema", 3),
                o -> o.addProperty("bits", 8), o -> o.addProperty("fpu", true), o -> o.addProperty("isa", "risc"),
                o -> o.addProperty("tier", 3), o -> o.addProperty("permissions", 7),
                o -> o.addProperty("plc_budget", "1"), o -> o.addProperty("central_budget", 1.5),
                o -> o.addProperty("idle_watts", Integer.MAX_VALUE), o -> o.addProperty("full_watts", -1),
                o -> o.addProperty("plc_budget", 4294967297L), o -> o.addProperty("plc_budget", 0),
                o -> o.getAsJsonObject("cycles").remove("F3A5"),
                o -> o.getAsJsonObject("cycles").getAsJsonObject("61").remove("per_pair"),
                o -> o.getAsJsonObject("cycles").getAsJsonObject("87").addProperty("taken", 1),
                o -> o.getAsJsonObject("cycles").addProperty("6C", 42),
                o -> o.getAsJsonObject("cycles").addProperty("00", false));
        var files = bundled();
        var current = PlcCpuProfiles.load(files, CpuProfiles.defaults()).machine();
        files.get(id("cpu_1")).getAsJsonObject().addProperty("plc_budget", 100);
        var name = id("high_speed_processor");
        var good = files.get(name).getAsJsonObject();
        for (var edit : edits) {
            var candidate = good.deepCopy();
            edit.accept(candidate);
            files.put(name, candidate);
            var error = assertThrows(IllegalArgumentException.class, () -> PlcCpuProfiles.load(files, current));
            assertTrue(error.getMessage().contains(name.toString()), error.getMessage());
        }
        files.remove(name);
        assertThrows(IllegalArgumentException.class, () -> PlcCpuProfiles.load(files, current));
        files.put(name, good);
        files.put(ResourceLocation.fromNamespaceAndPath("second", "high_speed_processor"), good);
        assertThrows(IllegalArgumentException.class, () -> PlcCpuProfiles.load(files, current));
        assertEquals(1, current.version());
        assertEquals(4096, current.models().get(RISC_1).plcBudget());
    }
}
