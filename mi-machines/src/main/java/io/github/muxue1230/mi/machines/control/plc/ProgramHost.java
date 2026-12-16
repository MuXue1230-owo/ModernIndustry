package io.github.muxue1230.mi.machines.control.plc;

import java.util.Map;

/**
 * 可编程设备（PLC、工厂中控、基础控制器）的统一程序包宿主接口（M4）：
 * 供分段传输、全屏 32K 编辑器、程序包绑定表与数据包程序库统一读写。
 */
public interface ProgramHost {
    String programSource();

    void setProgram(String text);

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

    /** 接收客户端发来的绑定表与参数覆写文本（行格式：{@code B:alias=label} / {@code P:name=value}）。 */
    default void applyBindingsText(String text) {
        Map<String, String> b = new java.util.LinkedHashMap<>();
        Map<String, Double> p = new java.util.LinkedHashMap<>();
        if (text != null) {
            for (String raw : text.split("\r?\n")) {
                String line = raw.strip();
                if (line.startsWith("B:")) {
                    int eq = line.indexOf('=', 2);
                    if (eq > 2) {
                        String k = line.substring(2, eq).strip();
                        String v = line.substring(eq + 1).strip();
                        if (!k.isEmpty() && !v.isEmpty()) b.put(k, v);
                    }
                } else if (line.startsWith("P:")) {
                    int eq = line.indexOf('=', 2);
                    if (eq > 2) {
                        String k = line.substring(2, eq).strip();
                        try {
                            double v = Double.parseDouble(line.substring(eq + 1).strip());
                            if (!k.isEmpty() && !Double.isNaN(v) && !Double.isInfinite(v)) p.put(k, v);
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
        }
        setBindings(b);
        setParamOverrides(p);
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
