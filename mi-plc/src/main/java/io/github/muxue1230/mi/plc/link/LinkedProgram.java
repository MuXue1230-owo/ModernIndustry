package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Mirm;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HexFormat;
import java.util.Map;

/** 供模拟器、调试器和构建报告使用。地址均为最终目标的物理地址。 */
public record LinkedProgram(Target target, Firmware firmware, Map<String, Integer> exports, List<Location> locations,
                            int stackBottom) {
    public record Location(int address, int end, String source, ObjectFile.Line line) {}

    public LinkedProgram {
        exports = Collections.unmodifiableMap(new LinkedHashMap<>(exports));
        locations = List.copyOf(locations);
    }

    public byte[] image() { return Mirm.write(firmware); }

    public Location locate(int pc) {
        int lo = 0, hi = locations.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (locations.get(mid).address() > pc) hi = mid;
            else lo = mid + 1;
        }
        if (lo == 0) return null;
        var result = locations.get(lo - 1);
        return pc < result.end() ? result : null;
    }

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    private static String hex(int address) {
        // End addresses may be the exclusive upper bound of the 24-bit address space.
        return (address >>> 24) == 0 ? HEX.toHexDigits(address, 6)
                : Integer.toHexString(address).toUpperCase(java.util.Locale.ROOT);
    }

    public String map() {
        var out = new StringBuilder(target.isa().name()).append(' ').append(target.bits())
                .append(target.fpu() ? " FPU\n" : "\n");
        for (var s : firmware.sections()) {
            out.append(s.type()).append(' ').append(hex(s.address())).append(' ').append(s.size()).append('\n');
        }
        out.append("STACK ").append(hex(stackBottom)).append(" 00C000\n");
        exports.forEach((name, value) -> out.append("GLOBAL ").append(hex(value)).append(' ').append(name).append('\n'));
        for (var location : locations) {
            var l = location.line();
            out.append("LINE ").append(hex(location.address)).append(' ').append(hex(location.end)).append(' ')
                    .append(l.number()).append(' ').append(l.column()).append(' ').append(l.endColumn()).append(' ')
                    .append(location.source).append('\n');
        }
        return out.toString();
    }
}
