package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Private CISC II calls may pass the address of a complete word instead of loading
 * its two halves at every site. Keep a variant only when its callers collectively
 * pay for the extra instructions in the linked image. */
final class CiscPairLoads {
    static final int LEFT = 1, RIGHT = 2, BOTH = 4;
    private record Site(int call, int first, String left, String right) {
        int variant(int enabled) {
            if (right == null) return enabled & LEFT;
            if (left != null && (enabled & BOTH) != 0) return BOTH;
            return enabled & RIGHT;
        }
    }

    private final Map<String, List<Site>> calls = new HashMap<>();
    private final Set<String> entries = new HashSet<>();

    void record(String symbol, int call, int first, String left, String right) {
        if (left != null || right != null)
            calls.computeIfAbsent(symbol, k -> new ArrayList<>()).add(new Site(call, first, left, right));
    }

    static String name(String base, int variant) {
        return base + switch (variant) {
            case LEFT -> "_load_a";
            case RIGHT -> "_load_b";
            case BOTH -> "_load_ab";
            default -> throw new AssertionError(variant);
        };
    }

    Set<String> entries() { return entries; }

    // Each indirect word costs five bytes in the helper. BOTH falls into RIGHT.
    // A separate left-only entry jumps over the right load. The high-half MOV
    // removed at the call site is at least three bytes, except for [DI].
    private static int size(int modes) {
        boolean left = (modes & LEFT) != 0, both = (modes & BOTH) != 0;
        boolean right = both || (modes & RIGHT) != 0;
        return (left ? 5 : 0) + (right ? 5 : 0) + (both ? 5 : 0) + (left && right ? 2 : 0);
    }

    private static int gain(String high) { return high.endsWith("[DI]") ? 2 : 3; }

    private static int choose(List<Site> group, String[] rows) {
        int best = 0, saved = 0;
        for (int modes = 1; modes <= (LEFT | RIGHT | BOTH); modes++) {
            int bytes = -size(modes);
            for (var s : group) {
                int v = s.variant(modes);
                if (v == LEFT || v == BOTH) bytes += gain(rows[s.first + 1]);
                if (v == RIGHT || v == BOTH) bytes += gain(rows[s.call - 1]);
            }
            if (bytes > saved) {
                saved = bytes;
                best = modes;
            }
        }
        return best;
    }

    String rewrite(String source, List<Span> positions) {
        if (calls.isEmpty()) return source;
        String[] rows = source.split("\n", -1);
        for (var group : calls.entrySet()) {
            int modes = choose(group.getValue(), rows);
            for (var s : group.getValue()) {
                int v = s.variant(modes);
                if (v == 0) continue;
                if (v == LEFT || v == BOTH) {
                    rows[s.first] = "LEA DX, " + s.left;
                    rows[s.first + 1] = null;
                }
                if (v == RIGHT || v == BOTH) {
                    rows[s.call - 2] = "LEA CX, " + s.right;
                    rows[s.call - 1] = null;
                }
                String entry = name(group.getKey(), v);
                entries.add(entry);
                rows[s.call] = "CALL " + entry;
            }
        }
        if (entries.isEmpty()) return source;
        // Keep line-to-source spans aligned even with mixed, multiline instructions.
        var compact = new StringBuilder(source.length());
        int kept = 0;
        for (int i = 0; i < positions.size(); i++) {
            if (rows[i] == null) continue;
            positions.set(kept++, positions.get(i));
            compact.append(rows[i]).append('\n');
        }
        positions.subList(kept, positions.size()).clear();
        return compact.toString();
    }
}
