package io.github.muxue1230.mi.plc.cli;

import io.github.muxue1230.mi.plc.c.CHeaders;

import java.io.IOException;
import java.nio.file.*;
import java.util.LinkedHashMap;
import java.util.Map;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Opt-in filesystem adapter for the CLI. The compiler itself handles virtual names only. */
final class HeaderFiles {
    final Map<String, String> sources = new LinkedHashMap<>();
    final Map<String, Path> paths = new LinkedHashMap<>();
    private int total;

    void add(String name, Path path) throws IOException {
        if (!CHeaders.valid(name, name.contains(":")) || !Files.isRegularFile(path, NOFOLLOW_LINKS))
            throw new IllegalArgumentException("Invalid header " + name);
        if (paths.containsKey(name)) {
            if (paths.get(name).equals(path)) return;
            throw new IllegalArgumentException("Duplicate header " + name);
        }
        if (paths.size() == CHeaders.MAX_COUNT * 2) throw new IllegalArgumentException("Too many headers");
        try (var in = Files.newInputStream(path)) {
            String text = CHeaders.read(in);
            total += text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (total > 2 * CHeaders.MAX_TOTAL) throw new IllegalArgumentException("Header set too large");
            paths.put(name, path);
            sources.put(name, text);
        }
    }

    void include(Path dir) throws IOException {
        var root = dir.toAbsolutePath().normalize();
        visit(root, "");
    }

    private void visit(Path dir, String namespace) throws IOException {
        if (!Files.isDirectory(dir, NOFOLLOW_LINKS)) throw new IOException("Header directory not found " + dir);
        try (var files = Files.walk(dir, 16)) {
            var it = files.filter(p -> p.getFileName() != null && p.getFileName().toString().endsWith(".h")
                    && Files.isRegularFile(p, NOFOLLOW_LINKS)).iterator();
            while (it.hasNext()) {
                Path file = it.next();
                String name = namespace + dir.relativize(file).toString().replace('\\', '/');
                if (CHeaders.standard().containsKey(name)) {
                    try (var input = Files.newInputStream(file)) {
                        if (!CHeaders.read(input).equals(CHeaders.standard().get(name)))
                            throw new IllegalArgumentException("Cannot replace target header " + name);
                    }
                } else add(name, file);
            }
        }
    }

    void pack(Path pack, Options options, EditorBridge editor) throws IOException {
        if (Files.isRegularFile(pack)) {
            try (var fs = FileSystems.newFileSystem(pack)) { data(fs.getPath("/data"), options, editor); }
        } else data(pack.toAbsolutePath().normalize().resolve("data"), options, editor);
    }

    private void data(Path data, Options options, EditorBridge editor) throws IOException {
        if (!Files.isDirectory(data, NOFOLLOW_LINKS)) throw new IOException("Missing pack data directory " + data);
        try (var namespaces = Files.list(data)) {
            var it = namespaces.filter(n -> Files.isDirectory(n, NOFOLLOW_LINKS)).iterator();
            while (it.hasNext()) {
                Path ns = it.next();
                if (Files.isSymbolicLink(ns.resolve("mi"))) continue;
                options.packLibraries(ns, editor);
                Path dir = ns.resolve(CHeaders.DIRECTORY);
                if (Files.isDirectory(dir, NOFOLLOW_LINKS) && !Files.isSymbolicLink(dir.getParent()))
                    visit(dir, ns.getFileName() + ":");
            }
        }
    }
}
