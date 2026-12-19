package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.link.LinkedProgram;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Build report. Only image() belongs on the executable medium. */
public record NativeProgram(LinkedProgram linked, String assembly, int programBytes,
                            Map<String, Integer> entries, List<Checkpoint> checkpoints, MiIr ir) {
    public record Checkpoint(int pc, MiIr.Reason reason, Span at) {}

    public NativeProgram {
        entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
        checkpoints = List.copyOf(checkpoints);
    }

    public byte[] image() { return linked.image(); }

    public int sharedBytes() {
        return linked.firmware().sections().stream().filter(s -> s.type().text()).mapToInt(s -> s.size()).sum() - programBytes;
    }
}
