package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.runtime.ProgramLayout;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.link.LinkedProgram;

import java.util.List;
import java.util.Map;

/** Build report. Only image() belongs on the executable medium. */
public record NativeProgram(LinkedProgram linked, String assembly, ProgramLayout layout, MiIr ir,
                            Map<String, String> headers) {
    public NativeProgram(LinkedProgram linked, String assembly, ProgramLayout layout, MiIr ir) {
        this(linked, assembly, layout, ir, Map.of());
    }

    NativeProgram withHeaders(Map<String, String> manifest) {
        return new NativeProgram(linked, assembly, layout, ir, manifest);
    }

    public int programBytes() { return layout.programBytes(); }
    public Map<String, Integer> entries() { return layout.entries(); }
    public List<ProgramLayout.Gate> checkpoints() { return layout.gates(); }
    public byte[] image() { return linked.image(); }

    public int sharedBytes() {
        return linked.firmware().sections().stream().filter(s -> s.type().text()).mapToInt(s -> s.size()).sum() - programBytes();
    }
}
