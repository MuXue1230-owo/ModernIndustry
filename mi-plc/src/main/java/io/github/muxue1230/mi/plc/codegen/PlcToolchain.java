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

import io.github.muxue1230.mi.plc.runtime.Binary;
import io.github.muxue1230.mi.plc.runtime.ProgramLayout;
import io.github.muxue1230.mi.plc.image.Mirm;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The source entry points end at the same assembler / linker. No text is needed by the loader. */
public final class PlcToolchain {
    private PlcToolchain() {}

    public static NativeProgram compile(Target target, String source) {
        return compile(target, ProgramText.parse(source).sourceLanguage(), source);
    }

    public static NativeProgram compile(Target target, SourceLanguage language, String source) {
        return compile(target, language, source, IoCatalog.offline(), Map.of(), ignored -> null);
    }

    public static NativeProgram compile(Target target, SourceLanguage language, String source,
                                        IoCatalog points, Map<String, Double> parameters,
                                        ParsedProgram.LibraryResolver libraries) {
        var pkg = ProgramText.parse(source);
        if (pkg.formatVersion() > 2) throw new BuildException("plc.package_version", Integer.toString(pkg.formatVersion()));
        if (!pkg.language().isBlank()) {
            var declared = pkg.sourceLanguage();
            if (language == SourceLanguage.MIXED) language = declared;
            if (language != declared) throw new BuildException("plc.language_conflict", language.id(), pkg.language());
        }
        if (!language.accepts(target) || !pkg.isa().isBlank() && !pkg.isa().equals("auto")
                && !pkg.isa().equalsIgnoreCase(target.isa().name())) {
            throw new BuildException("asm.target", language.id(), target.isa().name());
        }
        if (language.assembly()) {
            String file = "program." + language.extension();
            return assemble(target, file, source, AssemblyIo.parse(file, source, points));
        }
        if (language == SourceLanguage.BASIC) return generate(target, IrCompiler.basic(source, 10, points));
        Map<String, String> external = new LinkedHashMap<>();
        var parsed = ParsedProgram.compile(source, name -> {
            var library = libraries.resolve(name);
            if (library != null && library.externalRom() && library.source() != null) {
                external.put(name, Binary.digest(library.source().getBytes(StandardCharsets.UTF_8)));
            }
            return library;
        });
        var constants = pkg.resolveParams(parameters);
        return generate(target, IrCompiler.compile(parsed, points, constants), external);
    }

    public static NativeProgram generate(Target target, MiIr program) {
        return generate(target, program, Map.of());
    }

    private static NativeProgram generate(Target target, MiIr program, Map<String, String> libraries) {
        AssemblyBackend emitter = switch (target.isa()) {
            case RISC -> new RiscBackend(target, program);
            case CISC -> new CiscBackend(target);
        };
        return emitter.build(program, libraries);
    }

    public static NativeProgram assemble(Target target, String file, String source, Metadata metadata) {
        String code = source.replaceAll("(?m)^[\\t ]*#[^\\r\\n]*", "");
        var object = Assembler.assemble(target, file, code);
        var script = new LinkScript(0, 0, 0, 0, 0, 16, 0, AssemblyBackend.runtime(target), metadata.sections());
        var program = Linker.link(List.of(object), "main", script);
        return new NativeProgram(program, code, ProgramLayout.read(program.firmware(), target.isa(), metadata), null);
    }

    private static LinkedProgram executable(LinkedProgram p) {
        return new LinkedProgram(p.target(), ProgramLayout.withoutDirectory(p.firmware()), p.exports(),
                p.locations(), p.stackBottom());
    }

    public static Linker.Fat pack(NativeProgram risc, NativeProgram cisc) {
        var pair = Linker.pack(executable(risc.linked()), executable(cisc.linked()));
        var fw = pair.firmware();
        if (risc.ir() != null) fw = risc.layout().attach(fw, Target.Isa.RISC);
        if (cisc.ir() != null) fw = cisc.layout().attach(fw, Target.Isa.CISC);
        Mirm.write(fw);
        return new Linker.Fat(risc.linked(), cisc.linked(), fw);
    }
}
