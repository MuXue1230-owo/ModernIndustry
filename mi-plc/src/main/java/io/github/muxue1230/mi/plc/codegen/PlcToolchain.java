package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.IrCompiler;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.link.*;

import java.util.List;
import java.util.Map;

/** The source entry points end at the same assembler / linker. No text is needed by the loader. */
public final class PlcToolchain {
    private PlcToolchain() {}

    public static NativeProgram compile(Target target, SourceLanguage language, String source) {
        return compile(target, language, source, IoCatalog.offline(), Map.of(), ignored -> null);
    }

    public static NativeProgram compile(Target target, SourceLanguage language, String source,
                                        IoCatalog points, Map<String, Double> parameters,
                                        ParsedProgram.LibraryResolver libraries) {
        if (!language.accepts(target)) throw new BuildException("asm.target", language.id(), target.isa().name());
        if (language.assembly()) return assemble(target, "program." + language.extension(), source, Metadata.EMPTY);
        if (language == SourceLanguage.BASIC) return generate(target, IrCompiler.basic(source, 10, points));
        var parsed = ParsedProgram.compile(source, libraries);
        var constants = ProgramText.parse(source).resolveParams(parameters);
        return generate(target, IrCompiler.compile(parsed, points, constants));
    }

    public static NativeProgram generate(Target target, MiIr program) {
        AssemblyBackend emitter = switch (target.isa()) {
            case RISC -> new RiscBackend(target, program);
            case CISC -> new CiscBackend(target);
        };
        return emitter.build(program);
    }

    public static NativeProgram assemble(Target target, String file, String source, Metadata metadata) {
        String code = source.replaceAll("(?m)^[\\t ]*#(?:!MI-PLC|@)[^\\r\\n]*", "");
        var object = Assembler.assemble(target, file, code);
        var script = new LinkScript(0, 0, 0, 0, 0, 16, 0, AssemblyBackend.runtime(target), metadata.sections());
        var program = Linker.link(List.of(object), "main", script);
        return new NativeProgram(program, code, object.size(ObjectFile.Segment.TEXT),
                Map.of("scan", program.exports().get("main")), List.of(), null);
    }
}
