package io.github.muxue1230.mi.machines.control.plc;

import java.util.Map;

/**
 * 可编程设备（PLC、工厂中控、基础控制器）的统一程序包宿主接口（M4）：
 * 供分段传输、全屏 32K 编辑器、程序包绑定表与数据包程序库统一读写。
 */
public interface ProgramHost {
    String programSource();

    void setProgram(String text);

    /** Return an empty string only after the server accepts the complete editor transaction. */
    String install(String text, Map<String, String> requested, Map<String, Double> parameters);

    byte[] installedImage();

    default String installImage(byte[] image) { return "TARGET_MISMATCH"; }

    /** "plc" / "central" / "basic" */
    String programTarget();

    Map<String, String> bindings();

    void setBindings(Map<String, String> map);

    Map<String, Double> paramOverrides();

    void setParamOverrides(Map<String, Double> map);

    /** 解析别名 → 本地设备标签（未绑定时原样返回）。 */
    default String resolveAlias(String name) {
        if (name == null || name.isEmpty()) return "";
        String mapped = bindings().get(name);
        return mapped != null && !mapped.isEmpty() ? mapped : name;
    }

    /** A single transaction so a compilation never sees the previous parameter table. */
    record Draft(String source, Map<String, String> bindings, Map<String, Double> params) {
        public Draft {
            if (source.length() > ProgramPackage.MAX_LENGTH) throw new IllegalArgumentException("SOURCE_LENGTH");
            bindings = Map.copyOf(bindings);
            params = Map.copyOf(params);
        }

        public String encode() {
            String text = source.length() + "\n" + source + encodeBindingsText(bindings, params);
            if (text.length() > 64000) throw new IllegalArgumentException("BINDING_LENGTH");
            return text;
        }

        public static Draft decode(String payload) {
            int end = payload.indexOf('\n');
            if (end <= 0 || end > 5 || payload.length() > 64000) throw new IllegalArgumentException("DRAFT_LENGTH");
            int size = Integer.parseInt(payload.substring(0, end));
            if (size < 0 || size > ProgramPackage.MAX_LENGTH || size > payload.length() - end - 1)
                throw new IllegalArgumentException("SOURCE_LENGTH");
            int offset = end + 1 + size;
            return parse(payload.substring(end + 1, offset), payload.substring(offset));
        }

        static Draft parse(String source, String text) {
            Map<String, String> b = new java.util.LinkedHashMap<>();
            Map<String, Double> p = new java.util.LinkedHashMap<>();
            for (String raw : text.lines().toList()) {
                if (raw.isBlank()) continue;
                int eq = raw.indexOf('=', 2);
                if (eq < 3 || eq == raw.length() - 1) throw new IllegalArgumentException("BINDING_FORMAT");
                String key = raw.substring(2, eq).strip();
                String value = raw.substring(eq + 1).strip();
                if (key.isEmpty() || value.isEmpty()) throw new IllegalArgumentException("BINDING_FORMAT");
                if (raw.startsWith("B:") && b.putIfAbsent(key, value) == null) continue;
                if (raw.startsWith("P:")) {
                    double v = Double.parseDouble(value);
                    if (Double.isFinite(v) && p.putIfAbsent(key, v) == null) continue;
                }
                throw new IllegalArgumentException("BINDING_FORMAT");
            }
            return new Draft(source, b, p);
        }
    }

    default void applyBindingsText(String text) {
        var draft = Draft.parse(programSource(), text);
        install(draft.source(), draft.bindings(), draft.params());
    }

    static String encodeBindingsText(Map<String, String> bindings, Map<String, Double> params) {
        StringBuilder sb = new StringBuilder();
        bindings.forEach((k, v) -> {
            if (!k.isEmpty() && !v.isEmpty()) sb.append("B:").append(k).append('=').append(v).append('\n');
        });
        params.forEach((k, v) -> {
            if (!k.isEmpty() && v != null && !v.isNaN() && !v.isInfinite()) sb.append("P:").append(k).append('=').append(v).append('\n');
        });
        return sb.toString();
    }
}
