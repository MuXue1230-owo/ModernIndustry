package io.github.muxue1230.mi.machines.control.plc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.muxue1230.mi.plc.isa.Fee;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfile;

import java.util.HashMap;
import java.util.Locale;
import java.util.Set;

/** schema 2 只接受硬件表中已有的物品。严格读取数字，避免 Gson 将字符串、小数或溢出值隐式截断。 */
final class CpuProfileJson {
    private static final Set<String> FIELDS = Set.of("schema", "isa", "tier", "bits", "fpu",
            "plc_budget", "central_budget", "idle_watts", "full_watts", "cycles");

    private CpuProfileJson() {}

    static CpuProfile read(String path, JsonObject json) {
        CpuModel model = CpuModel.fromItem(path);
        fields(json, FIELDS, "");
        if (number(json, "schema") != CpuProfile.SCHEMA) throw invalid("schema");
        var isa = json.get("isa");
        if (!isa.isJsonPrimitive() || !isa.getAsJsonPrimitive().isString()
                || !model.hardware.isa().name().toLowerCase(Locale.ROOT).equals(isa.getAsString())) throw invalid("isa");
        if (number(json, "tier") != model.tier) throw invalid("tier");
        if (number(json, "bits") != model.hardware.bits()) throw invalid("bits");
        var fpu = json.get("fpu");
        if (!fpu.isJsonPrimitive() || !fpu.getAsJsonPrimitive().isBoolean()
                || fpu.getAsBoolean() != model.hardware.fpu()) throw invalid("fpu");
        if (!json.get("cycles").isJsonObject()) throw invalid("cycles");
        var cycles = json.getAsJsonObject("cycles");
        var prices = new HashMap<Integer, Fee.Price>();
        var remaining = new java.util.TreeSet<>(cycles.keySet());
        for (var op : model.instructions()) {
            String code = String.format(Locale.ROOT, op.code() < 256 ? "%02X" : "%04X", op.code());
            JsonElement value = cycles.get(code);
            String field = "cycles." + code;
            if (!remaining.remove(code)) throw invalid(field);
            String extra = op.fee().extraField();
            if (extra == null) {
                prices.put(op.code(), new Fee.Price(nonNegative(value, field), 0));
            } else {
                if (!value.isJsonObject()) throw invalid(field);
                var pair = value.getAsJsonObject();
                fields(pair, Set.of("base", extra), field + ".");
                prices.put(op.code(), new Fee.Price(nonNegative(pair.get("base"), field + ".base"),
                        nonNegative(pair.get(extra), field + "." + extra)));
            }
        }
        if (!remaining.isEmpty()) throw invalid("cycles." + remaining.first());
        return new CpuProfile(model, number(json, "plc_budget"), number(json, "central_budget"),
                number(json, "idle_watts"), number(json, "full_watts"), prices);
    }

    private static void fields(JsonObject json, Set<String> expected, String prefix) {
        for (String key : expected) if (!json.has(key)) throw invalid(prefix + key);
        for (String key : json.keySet()) if (!expected.contains(key)) throw invalid(prefix + key);
    }

    private static int number(JsonObject json, String name) { return nonNegative(json.get(name), name); }

    private static int nonNegative(JsonElement raw, String field) {
        if (raw == null || !raw.isJsonPrimitive() || !raw.getAsJsonPrimitive().isNumber()) throw invalid(field);
        String text = raw.getAsString();
        if (text.isEmpty() || text.length() > 10 || !text.chars().allMatch(c -> c >= '0' && c <= '9')) throw invalid(field);
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            throw invalid(field);
        }
    }

    private static IllegalArgumentException invalid(String field) {
        return new IllegalArgumentException("Invalid or missing " + field);
    }
}
