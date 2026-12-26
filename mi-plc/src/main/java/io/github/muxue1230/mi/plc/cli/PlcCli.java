package io.github.muxue1230.mi.plc.cli;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;
import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bios.Bios;
import io.github.muxue1230.mi.plc.bios.BoardBios;
import io.github.muxue1230.mi.plc.bios.MaskRom;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.cli.migration.WorldUpgrade;
import io.github.muxue1230.mi.plc.codegen.NativeProgram;
import io.github.muxue1230.mi.plc.codegen.PlcToolchain;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.image.*;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.IrCompiler;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.link.*;
import io.github.muxue1230.mi.plc.profile.CpuModel;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.risc.RiscWord;
import io.github.muxue1230.mi.plc.runtime.Binary;
import io.github.muxue1230.mi.plc.runtime.PlcMachine;
import io.github.muxue1230.mi.plc.runtime.SegmentPlan;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.*;

import static io.github.muxue1230.mi.plc.profile.CpuModel.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Offline compiler, disassembler and firmware runner. Shares the game's frontend, POST and Tier-0 CPU. */
public final class PlcCli {
    private static final String HELP = """
            MI PLC CLI | Java 21
              bios-example MODEL                  Print editable diagnostic BIOS assembly
              build SOURCE [--cpu risc_2,cisc_2] [-o FILE.mirm] [--asm FILE] [--map FILE.map]
              check SOURCE [--cpu MODEL]          Validate without writing files
              ir SOURCE | asm SOURCE              Print IR or target assembly
              assemble FILE.mrasm|FILE.mcasm       Write an assembly object
              link OBJECT... [-o FILE.mirm]        Link same-ISA objects with global main
              verify FILE.mirm | disasm FILE.mirm  Check firmware or list active TEXT
              analyze FILE | simulate FILE         Execute with the selected scan budget
              cluster FILE.micluster               Run a bounded rack of 1..64 independent PLCs
              test FILE --expect NAME=VALUE        Assert final symbol or output values
                      --expect-text NAME=TEXT    Compare a complete ST string (empty text allowed)
                      --expect-text-file NAME=PATH  Compare exact UTF-8 text including whitespace
              world-check WORLD [--cpu MODEL]      Preview conversion of a closed world
              migrate WORLD -o NEW_WORLD           Upgrade a separate copy, never overwrite
            CPUs    risc_1  cisc_2  risc_2  cisc_3  risc_3
            Inputs  --lang mixed|ld|fbd|sfc|st|c|basic|risc_asm|cisc_asm  --param NAME=VALUE
                    --lib NAME=PATH  --external NAME=PATH  --input NAME=VALUE  --scans N
            Pack    --pack DIR_OR_ZIP (ST libraries and C headers)
            C       -I INCLUDE_DIR  --header NAME=PATH
            C/ASM   --module FILE.mrasm|FILE.mcasm
            Machine --central  --rom BYTES  --ram BYTES  --nvram BYTES  --rescue-rom FILE
                    --ram accepts a total up to 268435456 or up to four comma-separated chip sizes
            B chip  #@target bios, --scans N powers N more board ticks. --main-rom FILE  --main-capacity BYTES
                    --lib-rom FILE or --rescue-rom FILE
                    --x0 hid|nic|fast-nic|adc=0..15  --x1 hid|nic|fast-nic|adc=0..15
                    --expect @HOLD=0 --expect @VIDEO=1 --expect @TTY_BYTES=0 --expect @FRAMES=3 --expect @INPUT_MASK=0
                    --expect @RESIDENT=1 --expect @CPU_HZ=16000000 --expect @RAM_BYTES=268435456 --expect @BOARD_CONTROL=4
                    --expect @RAM_HZ=4000000 --expect @VIDEO_FORMAT=2 --expect @VIDEO_BASE=268500992 --expect @PC=4096
            """;
    private final Options options = new Options();
    private final CpuProfiles profiles = CpuProfiles.defaults();
    private final PrintStream out, err;
    private EditorBridge editor;
    private NativeProgram active;
    private Path stationFile;

    private PlcCli(PrintStream out, PrintStream err) {
        this.out = out;
        this.err = err;
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("editor")) {
            EditorBridge.serve(System.in, System.out);
            return;
        }
        if (args.length == 1 && args[0].equals("editor-run")) args = EditorBridge.command(System.in);
        // Keep redirected diagnostics and migration reports readable on non-UTF-8 Windows hosts.
        boolean redirected = System.console() == null;
        int rc = run(args, redirected ? new PrintStream(System.out, true, UTF_8) : System.out,
                redirected ? new PrintStream(System.err, true, UTF_8) : System.err);
        if (rc != 0) System.exit(rc);
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, out, err, null);
    }

    static int run(String[] args, PrintStream out, PrintStream err, EditorBridge bridge) {
        if (args.length == 0 || args[0].equals("--help") || args[0].equals("help")) {
            out.print(HELP);
            return 0;
        }
        var cli = new PlcCli(out, err);
        cli.editor = bridge;
        try {
            if (args[0].equals("bios-example") && bridge == null) {
                if (args.length != 2) throw new IllegalArgumentException("Expected bios-example MODEL");
                var cpu = CpuModel.fromId(args[1].toLowerCase(Locale.ROOT).replace('-', '_'));
                out.print(BoardBios.diagnosticSource(cpu.hardware));
                return 0;
            }
            cli.options.parse(args, bridge);
            if (bridge != null && (cli.options.scans > 16 || extension(cli.options.input()).equals("mirm")))
                throw new IllegalArgumentException("The editor accepts source and up to 16 preview scans");
            if (bridge != null && args[0].equals("libraries")) {
                bridge.libraries(out, cli.options);
                return 0;
            }
            if (bridge != null && args[0].equals("headers")) {
                bridge.headers(out, cli.options);
                return 0;
            }
            return cli.execute(args[0]);
        } catch (BoardBios.BootFault stop) {
            cli.faultDiagnostic(stop.sourcePc(), stop.fault().pc(), "BIOS_" + stop.fault().code().name());
            err.println("mi-plc " + stop.getMessage());
        } catch (BuildException ex) {
            cli.diagnostic(ex.diagnostic);
        } catch (IrCompiler.Failure ex) {
            ex.diagnostics().forEach(cli::diagnostic);
        } catch (IOException | IllegalArgumentException ex) {
            err.println("mi-plc " + ex.getMessage());
        }
        return 1;
    }

    private void faultDiagnostic(int sourcePc, int pc, String code) {
        if (active == null) return;
        var where = active.linked().locate(sourcePc);
        if (where == null) where = active.linked().locate(pc);
        if (where == null) return;
        var row = where.line();
        diagnostic(new PlcDiagnostic(where.source(), row.number(), row.column(), row.endColumn(),
                code, List.of(String.format(Locale.ROOT, "PC=%06X", pc))));
    }

    private void diagnostic(PlcDiagnostic d) { diagnostic(d, false); }

    private void diagnostic(PlcDiagnostic d, boolean warning) {
        String file = d.source().isEmpty() || d.source().startsWith("program.") ? (stationFile == null ? options.input() : stationFile).toString() : d.source();
        if (options.headers.paths.containsKey(file)) file = options.headers.paths.get(file).toString();
        else if (options.libraryFiles.containsKey(file)) {
            var library = options.libraryFiles.get(file);
            if (library.getFileSystem() == java.nio.file.FileSystems.getDefault()) file = library.toString();
        }
        if (editor != null) editor.diagnostic(d, file, warning);
        err.printf("%s:%d:%d: %s %s%n", file, d.line(), d.column(), d.code(), String.join(" ", d.arguments()));
    }

    private static String extension(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private SourceLanguage language(Path file, String source) {
        if (options.language != null) return options.language;
        var pkg = ProgramText.parse(source);
        String ext = extension(file);
        if (ext.equals("txt") || ext.equals("mipl") || ext.equals("miplc")) return pkg.sourceLanguage();
        return SourceLanguage.fromFile(file.toString());
    }

    private int execute(String action) throws IOException {
        if (action.equals("world-check") || action.equals("migrate")) {
            if (action.equals("migrate") && options.output == null) throw new IllegalArgumentException("Missing -o NEW_WORLD");
            WorldUpgrade.run(options.input(), options.output, options.models.isEmpty() ? null : options.models.getFirst(),
                    options.libraries, out);
            return 0;
        }
        if (action.equals("link")) return link();
        if (action.equals("cluster")) {
            String plan = editor == null ? Options.source(options.input()) : editor.source(options);
            return new ClusterBench(this, profiles, out, err).run(options.input(), plan, editor != null);
        }
        if (extension(options.input()).equals("mirm")) {
            if (!Set.of("verify", "disasm", "simulate", "test", "analyze").contains(action)) {
                throw new IllegalArgumentException("Operation requires source or an assembly object");
            }
            byte[] image = Options.bytes(options.input(), 262144);
            Firmware fw = Mirm.read(image);
            List<CpuModel> models = options.models;
            if (models.isEmpty()) {
                for (var isa : Target.Isa.values()) {
                    Section text = fw.text(isa);
                    if (text == null) continue;
                    models.add(Arrays.stream(CpuModel.values()).filter(m -> text.target().runsOn(m.hardware))
                            .findFirst().orElseThrow(() -> new IllegalArgumentException("No matching CPU")));
                }
            }
            for (var model : models) {
                if (!inspect(action, model, image)) return 2;
            }
            return 0;
        }
        if (!Set.of("build", "check", "ir", "asm", "assemble", "simulate", "test", "analyze").contains(action)) {
            throw new IllegalArgumentException("Expected build/check/ir/asm/assemble/simulate/analyze/test or a .mirm file");
        }
        String source = editor == null ? Options.source(options.input()) : editor.source(options);
        var language = language(options.input(), source);
        if (options.models.isEmpty()) {
            boolean cisc = language == SourceLanguage.CISC_ASM || ProgramText.parse(source).isa().equals("cisc");
            options.models.add(cisc ? CISC_2 : RISC_2);
        }
        if (action.equals("assemble")) return assemble(source, language);
        Map<Target.Isa, NativeProgram> programs = new EnumMap<>(Target.Isa.class);
        for (var model : options.models) {
            var build = compile(model, language, source, options.models, options.modules);
            programs.put(model.hardware.isa(), build);
            if (action.equals("ir")) {
                if (build.ir() == null) throw new IllegalArgumentException("Hand-written assembly has no MI-IR");
                for (var routine : build.ir().routines()) {
                    out.println(routine.kind() + " " + routine.name() + " frame=" + routine.frameBytes());
                    for (var line : routine.code()) out.println("  " + line.at().line() + " " + line.instruction());
                }
                return 0;
            }
            if (action.equals("asm")) {
                out.print(build.assembly());
                return 0;
            }
        }
        var first = programs.values().iterator().next();
        byte[] image = programs.size() == 1 ? first.image()
                : PlcToolchain.pack(programs.get(Target.Isa.RISC), programs.get(Target.Isa.CISC)).image();
        if (editor != null) editor.report(out, image);
        for (var model : options.models) {
            active = programs.get(model.hardware.isa());
            if (!inspect(action, model, image)) return 2;
        }
        if (action.equals("build")) {
            var file = options.destination("mirm");
            if (options.listing != null) options.checkPath(options.listing, first.linked().target().isa().sourceExtension);
            if (options.map != null) options.checkPath(options.map, "map");
            if (options.listing != null) Options.save(options.listing, first.assembly().getBytes(UTF_8));
            if (options.map != null) Options.save(options.map, first.symbolMap());
            Options.save(file, image);
            out.println(file);
        }
        return 0;
    }

    private NativeProgram compile(CpuModel model, SourceLanguage language, String source,
                                  Collection<CpuModel> targets, List<Path> sources) throws IOException {
        List<ObjectFile> modules = new ArrayList<>();
        for (Path path : sources) {
            var asm = SourceLanguage.fromFile(path.toString());
            if (!asm.assembly() || targets.stream().noneMatch(m -> asm.accepts(m.hardware)))
                throw new IllegalArgumentException("Wrong assembly target " + path);
            if (!asm.accepts(model.hardware)) continue;
            modules.add(Assembler.assemble(model.hardware, path.getFileName().toString(),
                    editor == null ? Options.source(path) : editor.read(path)));
        }
        var build = PlcToolchain.compile(model.hardware, language, source,
                IoCatalog.offline(), options.parameters, options::library, options.headers.sources, modules);
        if (build.ir() != null) build.ir().warnings().forEach(d -> diagnostic(d, true));
        return build;
    }

    private Bios post(CpuModel model, byte[] image) throws IOException {
        var hw = new Hardware(model.hardware, options.rom, options.chips(),
                options.nvram == 0 ? List.of() : List.of(options.nvram));
        var rescue = options.rescueRom == null ? null : Options.bytes(options.rescueRom, 262144);
        var post = Bios.post(hw, image, null, new byte[2048], new Bios.Options(f -> true, f -> true, rescue,
                options.sockets[0] == null ? null : options.sockets[0].card(),
                options.sockets[1] == null ? null : options.sockets[1].card()));
        if (!post.ready()) throw post.failure();
        return post.machine();
    }

    private PlcMachine machine(Bios bios) {
        for (var lib : bios.layout().libraries().entrySet()) {
            var actual = options.library(lib.getKey());
            if (actual == null || !actual.externalRom() || !Binary.digest(actual.source().getBytes(UTF_8)).equals(lib.getValue())) {
                throw new ImageException(ImageException.Code.MISSING_LIBRARY, lib.getKey());
            }
        }
        return new PlcMachine(bios, profiles, options.central);
    }

    record StationImage(Path file, CpuModel cpu, byte[] image, NativeProgram program) {}

    StationImage stationImage(Path file, CpuModel cpu, List<Path> modules) throws IOException {
        stationFile = file;
        if (extension(file).equals("mirm")) {
            if (!modules.isEmpty()) throw new IllegalArgumentException("Cannot link modules into a compiled ROM");
            return new StationImage(file, cpu, Options.bytes(file, 262144), null);
        }
        String text = editor == null ? Options.source(file) : editor.read(file);
        var language = language(file, text);
        var build = compile(cpu, language, text, List.of(cpu), modules);
        return new StationImage(file, cpu, build.image(), build);
    }

    PlcMachine bootStation(StationImage image) throws IOException {
        stationFile = image.file();
        var bios = post(image.cpu(), image.image());
        if (bios.layout().contract().target().equals("bios"))
            throw new IllegalArgumentException("A station requires a program ROM");
        var plc = machine(bios);
        if (image.program() != null && image.program().ir() != null) plc.traceFaults();
        return plc;
    }

    void stationFault(StationImage image, int sourcePc, int pc, String code) {
        stationFile = image.file();
        active = image.program();
        faultDiagnostic(sourcePc, pc, code);
    }

    private boolean inspect(String action, CpuModel model, byte[] image) throws IOException {
        var bios = post(model, image);
        if (action.equals("disasm")) {
            disassemble(bios.cpu().boot().firmware().text(model.hardware.isa()));
            return true;
        }
        if (bios.layout().contract().target().equals("bios")) {
            if (!options.expectedText.isEmpty()) throw new IllegalArgumentException("No ST string table on BIOS chips");
            return BiosPreview.run(action, model, image, bios, options, profiles, out, err,
                    active != null && active.ir() != null);
        }
        if (options.mainRom != null || options.mainCapacity != 0 || options.libRom != null
                || options.sockets[0] != null || options.sockets[1] != null) {
            throw new IllegalArgumentException("Use B-chip media and socket options with #@target bios");
        }
        var plc = machine(bios);
        summary(model, plc, image.length);
        return switch (action) {
            case "simulate", "test", "analyze" -> simulate(action, plc);
            default -> true;
        };
    }

    private void summary(CpuModel model, PlcMachine plc, int bytes) {
        var layout = plc.layout();
        var cpu = plc.bios().cpu();
        long max = plc.segments().all().stream().mapToLong(SegmentPlan.Segment::maximum).max().orElse(0);
        out.printf(Locale.ROOT, "%s MIRM=%d B TEXT=%d B user=%d B RAM=%d B RETAIN=%d B scan=%d tick budget=%d cycles maxSegment=%d%n",
                model.id, bytes, cpu.boot().firmware().text(model.hardware.isa()).size(), layout.programBytes(),
                plc.ramUsed(), cpu.boot().firmware().retainBytes(), layout.scanTicks(),
                model.defaults().budget(options.central), max);
    }

    private int assemble(String source, SourceLanguage language) throws IOException {
        Target target = options.models.getFirst().hardware;
        if (!language.assembly() || !language.accepts(target)) throw new BuildException("asm.target", language.id());
        if (java.util.regex.Pattern.compile("(?im)^\\s*#@(input|output)\\b").matcher(source).find()) {
            throw new IllegalArgumentException("Use build for an image with an I/O header");
        }
        var obj = Assembler.assemble(target, options.input().getFileName().toString(),
                source.replaceAll("(?m)^[\\t ]*#[^\\r\\n]*", ""));
        byte[] bytes = ObjectCodec.write(obj);
        var file = options.destination(target.isa().objectExtension);
        Options.save(file, bytes);
        out.println(file + " " + bytes.length + " B");
        return 0;
    }

    private int link() throws IOException {
        List<ObjectFile> objects = new ArrayList<>();
        for (var path : options.inputs) {
            var isa = switch (extension(path)) {
                case "mrobj" -> Target.Isa.RISC;
                case "mcobj" -> Target.Isa.CISC;
                default -> throw new IllegalArgumentException("Expected .mrobj or .mcobj");
            };
            objects.add(ObjectCodec.read(Options.bytes(path, ObjectCodec.MAX_BYTES), isa));
        }
        Target target = objects.getFirst().target();
        var model = options.models.isEmpty() ? CpuModel.installed(target) : options.models.getFirst();
        Map<String, Integer> mask = target.isa() == Target.Isa.RISC ? MaskRom.code(target).exports() : Map.of();
        byte[] image = Linker.link(objects, "main", new LinkScript(0, 0, 0, 0, 0, 16, 0, mask, List.of())).image();
        if (!inspect("link", model, image)) return 2;
        var file = options.destination("mirm");
        Options.save(file, image);
        out.println(file);
        return 0;
    }

    private void disassemble(Section text) {
        byte[] code = text.bytes();
        for (int pos = 0; pos < code.length;) {
            int pc = text.address() + pos;
            if (text.target().isa() == Target.Isa.RISC) {
                out.printf("%06X  %s%n", pc, RiscWord.decode(code, pos).assembly());
                pos += 4;
            } else {
                var ins = CiscInstruction.decode(text.target(), code, pos);
                out.printf("%06X  %s%n", pc, ins.assembly());
                pos += ins.length();
            }
        }
    }

    /** Keep literal assembly names and device labels intact. Only PLC fields use catalog spelling. */
    static String pointName(String name, Set<String> points) {
        int dot = name.indexOf('.');
        if (points.contains(name) || dot <= 0 || dot == name.length() - 1) return name;
        return IoCatalog.key(name.substring(0, dot), name.substring(dot + 1));
    }

    private boolean simulate(String action, PlcMachine plc) {
        if (action.equals("test") && options.expected.isEmpty() && options.expectedText.isEmpty())
            throw new IllegalArgumentException("Missing --expect or --expect-text");
        var cpu = plc.bios().cpu();
        if (active != null && active.ir() != null) plc.traceFaults();
        var inputs = new LinkedHashMap<String, Double>();
        var sensors = new HashSet<String>();
        var outputs = new HashMap<String, Metadata.Io>();
        for (var port : cpu.boot().metadata().io()) {
            if (port.output()) outputs.put(port.name(), port);
            else sensors.add(port.sampleName());
        }
        options.readings.forEach((name, value) -> {
            String point = pointName(name, sensors);
            if (!sensors.contains(point)) throw new IllegalArgumentException("Unknown input " + name);
            if (inputs.put(point, value) != null) throw new IllegalArgumentException("Duplicate input " + point);
        });
        var assertions = new HashMap<String, Metadata.Io>();
        var checked = new HashSet<Integer>();
        for (var key : options.expected.keySet()) {
            var port = outputs.get(key);
            if (port == null && !plc.layout().symbols().containsKey(key))
                port = outputs.get(pointName(key, outputs.keySet()));
            if (port == null) continue;
            if (!checked.add(port.slot())) throw new IllegalArgumentException("Duplicate output " + port.name());
            assertions.put(key, port);
        }
        int period = plc.layout().scanTicks();
        long total = 0;
        double joules = 0;
        for (int i = 1; i <= options.scans; i++) {
            var s = plc.scan((long) period * i, inputs, profiles);
            total += s.cycles();
            joules += s.watts() * period * 0.05;
            if (!action.equals("analyze") || !s.success()) {
                out.printf(Locale.ROOT, "scan=%d cycles=%d/%d stack=%d B power=%.2f W tasks=%d writes=%s missing=%s requests=%d%n",
                        i, s.cycles(), s.budget(), s.stackPeak(), s.watts(), plc.activeTasks(), s.outputs(),
                        s.missing(), s.requests().size());
            }
            if (!s.success()) {
                faultDiagnostic(plc.faultSourcePc(), s.fault().pc(), s.fault().code().name());
                err.printf("%s PC=%06X address=%d detail=%d%n", s.fault().code(), s.fault().pc(),
                        s.fault().address(), s.fault().detail());
                return false;
            }
        }
        out.printf(Locale.ROOT, "scans=%d cycles=%d peakStack=%d B energy=%.3f J %s=%d%n",
                options.scans, total, plc.stackPeak(), joules,
                cpu.boot().target().isa() == Target.Isa.RISC ? "R0" : "EAX", cpu.register(0));
        for (var pair : options.expectedText.entrySet()) {
            String actual = plc.inspectText(pair.getKey());
            String preview = actual.replaceAll("\\p{Cc}", "�");
            if (!actual.equals(pair.getValue())) {
                err.println(pair.getKey() + " text mismatch, got " + preview);
                return false;
            }
            out.println(pair.getKey() + "=" + preview);
        }
        for (var pair : options.expected.entrySet()) {
            String key = pair.getKey();
            var slot = assertions.get(key);
            boolean real = false;
            double actual;
            if (slot != null) {
                int raw = cpu.bus().inspect(slot.address(), 4);
                real = slot.type() == Scalar.Type.REAL;
                actual = real ? (double) Float.intBitsToFloat(raw) : raw;
            } else if (key.equals(cpu.boot().target().isa() == Target.Isa.RISC ? "@R0" : "@EAX")) {
                actual = cpu.register(0);
            } else {
                actual = plc.symbol(key);
                real = plc.layout().symbols().get(key).type() == Scalar.Type.REAL;
            }
            double expected = real ? (double) pair.getValue().floatValue() : pair.getValue();
            if (actual != expected) {
                err.println(key + " expected " + pair.getValue() + " got " + actual);
                return false;
            }
            out.println(key + "=" + actual);
        }
        return true;
    }
}
