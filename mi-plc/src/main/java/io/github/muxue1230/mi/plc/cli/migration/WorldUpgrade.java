package io.github.muxue1230.mi.plc.cli.migration;

import io.github.muxue1230.mi.plc.frontend.ParsedProgram.LibrarySource;
import io.github.muxue1230.mi.plc.profile.CpuModel;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

/** Offline only. Convert in a private sibling directory and publish the entire world in one rename. */
public final class WorldUpgrade {
    private static final String HISTORY = ".mi-upgrade", RECEIPT = HISTORY + "/completed";
    private WorldUpgrade() {}

    public static void run(Path world, Path output, CpuModel loose, Map<String, LibrarySource> libraries, PrintStream out)
            throws IOException {
        run(world, output, loose, libraries, out, stage -> {});
    }

    interface Checkpoint { void reach(String stage) throws IOException; }

    static void run(Path world, Path output, CpuModel loose, Map<String, LibrarySource> libraries, PrintStream out,
                    Checkpoint checkpoint) throws IOException {
        Path source = world.toRealPath();
        if (!Files.isRegularFile(source.resolve("level.dat"), NOFOLLOW_LINKS)) throw new IOException("Missing level.dat");
        Path lock = source.resolve("session.lock");
        try (FileChannel channel = Files.exists(lock, NOFOLLOW_LINKS) ? FileChannel.open(lock, READ, NOFOLLOW_LINKS) : null;
             FileLock lease = channel == null ? null : channel.tryLock(0, Long.MAX_VALUE, true)) {
            if (channel != null && lease == null) throw new IOException("Close the world before upgrading");
            var files = inventory(source);
            if (output == null) {
                convert(source, null, files, loose, libraries, out, checkpoint);
                return;
            }
            Path requested = output.toAbsolutePath().normalize();
            if (requested.getParent() == null) throw new IOException("Choose a new world directory");
            Path target = requested.getParent().toRealPath().resolve(requested.getFileName());
            if (target.startsWith(source)) throw new IOException("Destination must be outside the source world");
            String identity = identity(source, files, loose, libraries);
            if (Files.exists(target, NOFOLLOW_LINKS)) {
                Path receipt = target.resolve(RECEIPT);
                if (Files.isDirectory(target, NOFOLLOW_LINKS) && Files.isDirectory(target.resolve(HISTORY), NOFOLLOW_LINKS)
                        && Files.isRegularFile(receipt, NOFOLLOW_LINKS) && Files.size(receipt) <= 128
                        && Files.readString(receipt).equals(identity)) {
                    out.println("已转换，目标保持不变 " + target);
                    return;
                }
                throw new IOException("Destination already exists " + target);
            }
            Path stage = Files.createTempDirectory(target.getParent(), ".mi-upgrade-");
            boolean published = false;
            try {
                for (Path relative : files) {
                    Path dest = stage.resolve(relative);
                    if (Files.isDirectory(source.resolve(relative))) Files.createDirectory(dest);
                    else Files.copy(source.resolve(relative), dest, NOFOLLOW_LINKS);
                }
                if (!identity(stage, files, loose, libraries).equals(identity)) throw new IOException("World changed during copy");
                convert(source, stage, files, loose, libraries, out, checkpoint);
                checkpoint.reach("before-receipt");
                Files.writeString(stage.resolve(RECEIPT), identity, CREATE, TRUNCATE_EXISTING, WRITE, SYNC);
                checkpoint.reach("after-receipt");
                if (Files.exists(target, NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(target.toString());
                Files.move(stage, target, StandardCopyOption.ATOMIC_MOVE);
                published = true;
                out.println("转换完成 " + target.resolve(HISTORY) + " · 请核对安全输出、绑定、材料预留与订单后再启动");
            } finally {
                if (!published) {
                    // Only our newly created staging directory is disposable. Never follow links.
                    try (var paths = Files.walk(stage)) {
                        for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
                    }
                }
            }
        } catch (OverlappingFileLockException e) {
            throw new IOException("Close the world before upgrading", e);
        }
    }

    private static List<Path> inventory(Path root) throws IOException {
        try (var walk = Files.walk(root)) {
            var files = walk.filter(path -> !path.equals(root) && !path.equals(root.resolve("session.lock")))
                    .map(root::relativize).sorted().toList();
            for (var relative : files) {
                var file = root.resolve(relative);
                if (!Files.isDirectory(file, NOFOLLOW_LINKS) && !Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                    throw new IOException("Unsupported file or symlink " + file);
                }
            }
            return files;
        }
    }

    private static String identity(Path root, List<Path> files, CpuModel loose, Map<String, LibrarySource> libraries)
            throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new AssertionError(missing);
        }
        try (var sink = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), md))) {
            sink.writeUTF("MI-PLC 2 " + loose);
            sink.writeInt(libraries.size());
            for (var entry : new TreeMap<>(libraries).entrySet()) {
                sink.writeUTF(entry.getKey());
                sink.writeBoolean(entry.getValue().externalRom());
                byte[] bytes = entry.getValue().source().getBytes(UTF_8);
                sink.writeInt(bytes.length);
                sink.write(bytes);
            }
            for (var relative : files) {
                var file = root.resolve(relative);
                sink.writeUTF(relative.toString().replace('\\', '/'));
                if (Files.isDirectory(file, NOFOLLOW_LINKS)) sink.writeLong(-1);
                else {
                    if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) throw new IOException("Unsupported file " + file);
                    sink.writeLong(Files.size(file));
                    Files.copy(file, sink);
                }
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static void convert(Path source, Path stage, List<Path> files, CpuModel loose,
                                Map<String, LibrarySource> libraries, PrintStream out, Checkpoint checkpoint) throws IOException {
        Path audit = null;
        if (stage != null) {
            Path history = Files.createDirectories(stage.resolve(HISTORY));
            int version = 1;
            while (Files.exists(history.resolve("run-" + version))) version++;
            audit = Files.createDirectory(history.resolve("run-" + version));
        }
        try (var report = new Report(audit, out, checkpoint)) {
            var upgrade = new Upgrade(report, loose, libraries);
            for (var relative : files) {
                if (relative.startsWith(HISTORY) || !region(relative) || !folder(relative).equals("entities")) continue;
                Anvil.walk(source.resolve(relative), null, name(relative), (location, root) -> {
                    upgrade.index(dimension(relative), root.value());
                    return false;
                });
            }
            for (var relative : files) {
                Path input = source.resolve(relative), copy = stage == null ? null : stage.resolve(relative);
                if (relative.startsWith(HISTORY) || !Files.isRegularFile(input, NOFOLLOW_LINKS)) continue;
                String key = name(relative);
                if (region(relative)) {
                    Anvil.walk(input, copy, key, (location, root) -> upgrade.apply(dimension(relative), location, root));
                } else if (key.toLowerCase(Locale.ROOT).matches(".*\\.(dat|nbt|schem|schematic)")) {
                    try (var stream = new BufferedInputStream(Files.newInputStream(input))) {
                        stream.mark(2);
                        int first = stream.read();
                        boolean nbt = first == Nbt.COMPOUND || first == 31 && stream.read() == 139;
                        if (!nbt && !key.equals("level.dat")) continue;
                        stream.reset();
                        byte[] bytes = Nbt.bounded(stream);
                        var doc = Nbt.read(bytes);
                        if (upgrade.apply("", key, doc) && copy != null) {
                            Files.write(copy, Nbt.write(doc, Nbt.gzip(bytes)));
                        }
                    } catch (IOException e) {
                        throw new IOException(key + " " + e.getMessage(), e);
                    }
                }
            }
            out.printf("记录 %d · 归档 %d · 待核对 %d%n", report.records, report.backups, report.review);
        }
    }

    private static boolean region(Path relative) {
        return Anvil.REGION.matcher(relative.getFileName().toString()).matches();
    }

    private static String folder(Path relative) {
        return relative.getParent() == null ? "" : relative.getParent().getFileName().toString();
    }

    private static String dimension(Path relative) {
        return relative.getNameCount() <= 2 ? "" : name(relative.getParent().getParent());
    }

    private static String name(Path path) { return path.toString().replace('\\', '/'); }

    private static final class Report implements Upgrade.Log, AutoCloseable {
        final Path directory;
        final PrintStream console;
        final PrintWriter tsv;
        final Checkpoint checkpoint;
        int records, backups, review;

        Report(Path directory, PrintStream console, Checkpoint checkpoint) throws IOException {
            this.directory = directory;
            this.console = console;
            this.checkpoint = checkpoint;
            tsv = directory == null ? null : new PrintWriter(Files.newBufferedWriter(directory.resolve("report.tsv"), UTF_8, CREATE_NEW));
            if (tsv != null) tsv.println("位置\t对象\t处理\t说明");
        }

        @Override public void row(String path, String type, String result, String details) {
            String line = String.join("\t", clean(path), type, result, clean(details));
            console.println(line);
            if (tsv != null) tsv.println(line);
            records++;
            if (result.equals("REVIEW")) review++;
        }

        private static String clean(String s) {
            String text = s.replaceAll("[\\p{Cntrl}]+", " ");
            return text.stripLeading().matches("^[=+@-].*") ? "'" + text : text;
        }

        @Override public void backup(String path, Nbt.Tag original) throws IOException {
            String name = "original-" + (++backups) + ".nbt";
            if (directory != null) Files.write(directory.resolve(name), Nbt.write(new Nbt.Root("", original), true), CREATE_NEW);
            row(path, "original", "ARCHIVE", name);
        }

        @Override public void checkpoint(String name) throws IOException { checkpoint.reach(name); }

        @Override public void close() throws IOException {
            if (tsv != null) {
                tsv.close();
                if (tsv.checkError()) throw new IOException("Could not write upgrade report");
            }
        }
    }
}
