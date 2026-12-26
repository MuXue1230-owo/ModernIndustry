package io.github.muxue1230.mi.plc.cli;

import io.github.muxue1230.mi.plc.frontend.ParsedProgram;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;
import io.github.muxue1230.mi.plc.profile.CpuModel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

final class Options {
    final List<Path> inputs = new ArrayList<>(), modules = new ArrayList<>();
    final HeaderFiles headers = new HeaderFiles();
    final List<CpuModel> models = new ArrayList<>();
    final Map<String, ParsedProgram.LibrarySource> libraries = new LinkedHashMap<>();
    final Map<String, String> expectedText = new LinkedHashMap<>();
    final Map<String, Path> libraryFiles = new LinkedHashMap<>();
    private int packCharacters;
    final Map<String, Double> parameters = new LinkedHashMap<>(), readings = new LinkedHashMap<>(), expected = new LinkedHashMap<>();
    Path output, map, listing, mainRom, rescueRom, libRom;
    final BiosPreview.Socket[] sockets = new BiosPreview.Socket[2];
    int mainCapacity;
    SourceLanguage language;
    boolean central;
    boolean scanCountSpecified;
    int scans = 1, rom = 262144, nvram = 8192;
    private String ram = "65536";

    List<Integer> chips() {
        if (ram.contains(",")) return java.util.Arrays.stream(ram.split(",", -1)).map(Integer::parseInt).toList();
        int bytes = Integer.parseInt(ram);
        List<Integer> chips = new java.util.ArrayList<>(4);
        for (int capacity : new int[]{64 << 20, 8 << 20, 1 << 20, 262144, 131072, 65536, 32768, 16384}) {
            while (bytes >= capacity && chips.size() < 4) {
                chips.add(capacity);
                bytes -= capacity;
            }
        }
        if (bytes != 0 || chips.isEmpty()) throw new IllegalArgumentException("Cannot fit --ram in four SRAM slots");
        return chips;
    }

    void parse(String[] args, EditorBridge editor) throws IOException {
        for (int i = 1; i < args.length; i++) {
            String option = args[i];
            if (args[0].equals("cluster") && option.startsWith("-")
                    && !Set.of("-I", "--include", "--pack", "--lib", "--external", "--header", "--param",
                    "--central", "--ram", "--rom", "--nvram").contains(option))
                throw new IllegalArgumentException("Unsupported cluster option " + option);
            if ((args[0].equals("world-check") || args[0].equals("migrate")) && option.startsWith("-")
                    && !Set.of("--cpu", "--lib", "-o", "--output").contains(option)) {
                throw new IllegalArgumentException("Unsupported world option " + option);
            }
            if (!option.startsWith("-")) {
                inputs.add(Path.of(option));
                continue;
            }
            if (option.equals("--central")) {
                central = true;
                continue;
            }
            if (++i == args.length) throw new IllegalArgumentException("Missing value for " + option);
            String value = args[i];
            switch (option) {
                case "-o", "--output" -> output = Path.of(value);
                case "-I", "--include" -> headers.include(Path.of(value));
                case "--pack" -> headers.pack(Path.of(value), this, editor);
                case "--module" -> modules.add(Path.of(value));
                case "--map" -> map = Path.of(value);
                case "--asm" -> listing = Path.of(value);
                case "--lang" -> language = SourceLanguage.parse(value);
                case "--cpu" -> {
                    for (String id : value.split(",", -1)) {
                        var model = CpuModel.fromId(id.toLowerCase(Locale.ROOT).replace('-', '_'));
                        if (models.stream().anyMatch(m -> m.hardware.isa() == model.hardware.isa())) {
                            throw new IllegalArgumentException("Choose one CPU per ISA");
                        }
                        models.add(model);
                    }
                }
                case "--scans" -> { scans = Integer.parseInt(value); scanCountSpecified = true; }
                case "--rom" -> rom = Integer.parseInt(value);
                case "--main-capacity" -> mainCapacity = Integer.parseInt(value);
                case "--x0", "--x1" -> {
                    int slot = option.equals("--x0") ? 0 : 1;
                    if (sockets[slot] != null) throw new IllegalArgumentException("Duplicate " + option);
                    sockets[slot] = BiosPreview.Socket.parse(value);
                }
                case "--main-rom", "--rescue-rom", "--lib-rom" -> {
                    if (editor != null) throw new IllegalArgumentException("No external chips in the editor preview");
                    if (option.equals("--main-rom")) mainRom = Path.of(value);
                    else if (option.equals("--lib-rom")) libRom = Path.of(value);
                    else rescueRom = Path.of(value);
                }
                case "--expect-text", "--expect-text-file" -> {
                    int eq = value.indexOf('=');
                    if (!Set.of("test", "simulate", "analyze").contains(args[0]) || eq <= 0
                            || expectedText.containsKey(value.substring(0, eq)))
                        throw new IllegalArgumentException("Expected one --expect-text NAME=VALUE per string");
                    String text = value.substring(eq + 1);
                    if (option.equals("--expect-text-file")) {
                        if (editor != null) throw new IllegalArgumentException("Use --expect-text in the editor preview");
                        text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(
                                bytes(Path.of(text), 4 * 255))).toString();
                    }
                    expectedText.put(value.substring(0, eq), text);
                }
                case "--ram" -> ram = value;
                case "--nvram" -> nvram = Integer.parseInt(value);
                case "--param", "--input", "--expect", "--lib", "--external", "--header" -> {
                    int eq = value.indexOf('=');
                    if (eq <= 0 || eq + 1 >= value.length()) throw new IllegalArgumentException("Expected NAME=VALUE");
                    String name = value.substring(0, eq), data = value.substring(eq + 1);
                    if (option.equals("--header")) headers.add(name, Path.of(data));
                    else if (option.equals("--lib") || option.equals("--external")) {
                        Path path = Path.of(data);
                        var lib = new ParsedProgram.LibrarySource(editor == null ? source(path) : editor.read(path),
                                option.equals("--external"));
                        register(name, lib, path);
                    } else {
                        var table = option.equals("--param") ? parameters : option.equals("--input") ? readings : expected;
                        double n = Double.parseDouble(data);
                        if (!Double.isFinite(n) || table.put(name, n) != null) throw new IllegalArgumentException(value);
                    }
                }
                default -> throw new IllegalArgumentException("Unknown option " + option);
            }
        }
        if (scans < 1 || scans > 1_000_000) throw new IllegalArgumentException("Scans must be in 1..1000000");
        if (libRom != null && rescueRom != null) throw new IllegalArgumentException("Choose one LIB or rescue image");
        if ((libRom != null || sockets[0] != null || sockets[1] != null)
                && !Set.of("build", "check", "simulate", "test", "analyze", "verify").contains(args[0]))
            throw new IllegalArgumentException("Unsupported B-chip option for " + args[0]);
        if (inputs.isEmpty()) throw new IllegalArgumentException("Missing input file");
        if (inputs.size() > 1 && !args[0].equals("link")) throw new IllegalArgumentException("Expected one input");
        if (models.size() > 1 && !Set.of("build", "check", "simulate", "test", "analyze", "verify").contains(args[0])) {
            throw new IllegalArgumentException("Choose one CPU for this operation");
        }
        if (models.size() > 1 && (listing != null || map != null)) {
            throw new IllegalArgumentException("Request each ASM listing and map in a single-target build");
        }
        if (output != null && !Set.of("build", "assemble", "link", "migrate").contains(args[0])) {
            throw new IllegalArgumentException("This command does not produce a binary file");
        }
        if ((listing != null || map != null) && !args[0].equals("build")) {
            throw new IllegalArgumentException("Use build for a map or listing");
        }
    }

    private void register(String name, ParsedProgram.LibrarySource lib, Path path) {
        if (libraries.putIfAbsent(name, lib) != null) throw new IllegalArgumentException("Duplicate library " + name);
        libraryFiles.put(name, path);
    }

    /** Use the same IDs and license rule as the server's PlcLibrary loader. Never extract ZIP entries. */
    void packLibraries(Path namespace, EditorBridge editor) throws IOException {
        var dir = namespace.resolve("mi/plc_library");
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return;
        try (var files = Files.walk(dir, 16)) {
            var it = files.filter(p -> p.getFileName().toString().endsWith(".mipl")
                    && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).iterator();
            while (it.hasNext()) {
                var path = it.next();
                String rel = dir.relativize(path).toString().replace('\\', '/');
                String name = namespace.getFileName() + ":" + rel.substring(0, rel.length() - 5);
                if (!name.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) continue;
                String text = editor != null && path.getFileSystem() == FileSystems.getDefault()
                        ? editor.read(path) : source(path);
                packCharacters += text.length();
                if (packCharacters > 32 * ProgramText.MAX_LENGTH || libraryFiles.size() >= 256)
                    throw new IllegalArgumentException("Too many PLC library sources");
                if (ProgramText.parse(text).hasLicense()) register(name, new ParsedProgram.LibrarySource(text, false), path);
            }
        }
    }

    ParsedProgram.LibrarySource library(String name) {
        var lib = libraries.get(name);
        int slash = name.lastIndexOf('/');
        if (lib == null && slash > 0) lib = libraries.get(name.substring(0, slash));
        return lib;
    }

    Path input() { return inputs.getFirst(); }

    static byte[] bytes(Path path, int limit) throws IOException {
        try (var input = Files.newInputStream(path)) {
            byte[] bytes = input.readNBytes(limit + 1);
            if (bytes.length > limit) throw new IllegalArgumentException("Input too large " + path);
            return bytes;
        }
    }

    static String source(Path path) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(
                bytes(path, ProgramText.MAX_UNCOMPRESSED_BYTES))).toString();
        if (text.startsWith("\ufeff")) text = text.substring(1);
        return ProgramText.decodeClipboard(text);
    }

    Path destination(String ext) throws IOException {
        String name = input().getFileName().toString();
        int dot = name.lastIndexOf('.');
        var dest = output == null ? input().resolveSibling((dot < 0 ? name : name.substring(0, dot)) + "." + ext) : output;
        checkPath(dest, ext);
        return dest;
    }

    void checkPath(Path dest, String ext) throws IOException {
        if (!dest.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("." + ext)) {
            throw new IllegalArgumentException("Output must end in ." + ext);
        }
        var sources = new ArrayList<>(inputs);
        sources.addAll(modules);
        for (Path path : libraryFiles.values()) if (path.getFileSystem() == FileSystems.getDefault()) sources.add(path);
        if (mainRom != null) sources.add(mainRom);
        if (rescueRom != null) sources.add(rescueRom);
        if (libRom != null) sources.add(libRom);
        for (var input : sources) if (Files.exists(dest) && Files.isSameFile(input, dest)) {
            throw new IllegalArgumentException("Output would overwrite input " + input);
        }
    }

    static void save(Path file, byte[] data) throws IOException {
        var dir = file.toAbsolutePath().normalize().getParent();
        Files.createDirectories(dir);
        var temp = Files.createTempFile(dir, ".mi-plc-", ".tmp");
        try {
            Files.write(temp, data);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
