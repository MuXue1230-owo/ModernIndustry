package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.c.CCompiler;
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
        return compile(target, language, source, points, parameters, libraries, Map.of());
    }

    public static NativeProgram compile(Target target, SourceLanguage language, String source,
                                        IoCatalog points, Map<String, Double> parameters,
                                        ParsedProgram.LibraryResolver libraries, Map<String, String> headers) {
        return compile(target, language, source, points, parameters, libraries, headers, List.of());
    }

    public static NativeProgram compile(Target target, SourceLanguage language, String source,
                                        IoCatalog points, Map<String, Double> parameters,
                                        ParsedProgram.LibraryResolver libraries, Map<String, String> headers,
                                        List<ObjectFile> modules) {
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
        if (language == SourceLanguage.C) {
            var exported = new java.util.LinkedHashSet<String>();
            for (ObjectFile module : modules) {
                if (!module.target().runsOn(target)) throw new BuildException("asm.target", module.source());
                // C owns the layout of mutable data and retained fields. Pass their addresses as arguments.
                if (module.bss() != 0 || module.size(ObjectFile.Segment.DATA) != 0
                        || module.size(ObjectFile.Segment.RETAIN) != 0)
                    throw new BuildException("c.module_data", module.source());
                for (var symbol : module.symbols()) {
                    if (symbol.global() && symbol.segment() == ObjectFile.Segment.TEXT) exported.add(symbol.name());
                }
            }
            var c = CCompiler.compile(target, source, points, pkg.resolveParams(parameters), headers, exported);
            return backend(target, c.ir()).build(c.ir(), Map.of(), contract(pkg), modules).withHeaders(c.headers());
        }
        if (language.assembly()) {
            String file = "program." + language.extension();
            return assemble(target, file, source, AssemblyIo.parse(file, source, points), modules);
        }
        if (!modules.isEmpty()) throw new BuildException("c.module_language", language.id());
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
        return generate(target, IrCompiler.compile(parsed, points, constants), external, contract(pkg));
    }

    private static ProgramLayout.Contract contract(ProgramText pkg) {
        var types = new LinkedHashMap<String, String>();
        for (var binding : pkg.binds()) {
            if (types.putIfAbsent(binding.alias(), binding.type()) != null) {
                throw new BuildException("plc.duplicate_binding", binding.alias());
            }
        }
        return new ProgramLayout.Contract(pkg.target(), types, pkg.license());
    }

    public static NativeProgram generate(Target target, MiIr program) {
        return generate(target, program, Map.of(), ProgramLayout.Contract.EMPTY);
    }

    private static NativeProgram generate(Target target, MiIr program, Map<String, String> libraries,
                                          ProgramLayout.Contract contract) {
        return backend(target, program).build(program, libraries, contract, List.of());
    }

    private static AssemblyBackend backend(Target target, MiIr program) {
        return switch (target.isa()) {
            case RISC -> new RiscBackend(target, program);
            case CISC -> new CiscBackend(target);
        };
    }

    public static NativeProgram assemble(Target target, String file, String source, Metadata metadata) {
        return assemble(target, file, source, metadata, List.of());
    }

    private static NativeProgram assemble(Target target, String file, String source, Metadata metadata,
                                          List<ObjectFile> modules) {
        String code = source.replaceAll("(?m)^[\\t ]*#[^\\r\\n]*", "");
        var object = Assembler.assemble(target, file, code);
        var script = new LinkScript(0, 0, 0, 0, 0, 16, 0, AssemblyBackend.runtime(target), metadata.sections());
        // I/O, scan and chassis declarations belong to the entry point. Link the same object files
        // as the standalone linker without discarding the entry point's device metadata.
        var objects = new java.util.ArrayList<ObjectFile>();
        objects.add(object);
        for (var module : modules) {
            if (!module.target().runsOn(target)) throw new BuildException("asm.target", module.source());
            objects.add(module);
        }
        var program = Linker.link(objects, "main", script);
        var layout = ProgramLayout.read(program.firmware(), target.isa(), metadata).withContract(contract(ProgramText.parse(source)));
        if (!layout.contract().equals(ProgramLayout.Contract.EMPTY)) {
            var fw = layout.attach(program.firmware(), target.isa());
            Mirm.write(fw);
            program = new LinkedProgram(target, fw, program.exports(), program.locations(), program.stackBottom());
        }
        return new NativeProgram(program, code, layout, null);
    }

    private static LinkedProgram executable(LinkedProgram p) {
        return new LinkedProgram(p.target(), ProgramLayout.withoutDirectory(p.firmware()), p.exports(),
                p.locations(), p.stackBottom());
    }

    public static Linker.Fat pack(NativeProgram risc, NativeProgram cisc) {
        var pair = Linker.pack(executable(risc.linked()), executable(cisc.linked()));
        var fw = pair.firmware();
        if (risc.ir() != null || !risc.layout().contract().equals(ProgramLayout.Contract.EMPTY)) {
            fw = risc.layout().attach(fw, Target.Isa.RISC);
        }
        if (cisc.ir() != null || !cisc.layout().contract().equals(ProgramLayout.Contract.EMPTY)) {
            fw = cisc.layout().attach(fw, Target.Isa.CISC);
        }
        Mirm.write(fw);
        return new Linker.Fat(risc.linked(), cisc.linked(), fw);
    }
}
