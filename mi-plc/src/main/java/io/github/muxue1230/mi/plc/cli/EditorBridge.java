package io.github.muxue1230.mi.plc.cli;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;
import io.github.muxue1230.mi.plc.c.CHeaders;
import io.github.muxue1230.mi.plc.frontend.ProgramText;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Local language-service pipe. Each UTF-8 frame has a four-byte big-endian length and NUL-separated
 * fields. V1 requests carry version, source, overlay count, path/text pairs and ordinary read-only CLI
 * arguments. Responses carry version, exit code, output, error and seven fields per diagnostic.
 * There is no listener socket and client requests cannot select a command that writes files.
 */
final class EditorBridge {
    private static final int MAX_FRAME = 1024 * 1024;
    private static final String VERSION = "mi-editor-1";
    private final List<String> diagnostics = new ArrayList<>();
    private final Map<Path, String> overlays = new HashMap<>();
    private String source;

    /** A separate, one-shot CLI process for an explicit editor command. The Windows launcher can
     * convert arguments through the active ANSI code page before Java even sees main(String[]). */
    static String[] command(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(MAX_FRAME + 1);
        if (bytes.length > MAX_FRAME) throw new IOException("Editor command too large");
        String[] args = UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().split("\0", -1);
        if (args.length < 2 || !Set.of("check", "build", "simulate", "test", "asm", "disasm", "bios-example", "cluster").contains(args[0]))
            throw new IOException("Invalid editor command");
        return args;
    }

    static void serve(InputStream input, OutputStream output) throws IOException {
        var in = new DataInputStream(new BufferedInputStream(input));
        var out = new DataOutputStream(output);
        while (true) {
            int n;
            try { n = in.readInt(); } catch (EOFException done) { return; }
            if (n < 1 || n > MAX_FRAME) throw new IOException("Editor frame length");
            var bytes = new byte[n];
            in.readFully(bytes);
            byte[] reply;
            try {
                String request = UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                reply = new EditorBridge().handle(request.split("\0", -1));
            } catch (RuntimeException | java.nio.charset.CharacterCodingException invalid) {
                reply = error(Objects.toString(invalid.getMessage(), "Invalid editor request"));
            }
            if (reply.length > MAX_FRAME) reply = error("Editor response too large");
            out.writeInt(reply.length);
            out.write(reply);
            out.flush();
        }
    }

    private static byte[] error(String message) {
        return String.join("\0", VERSION, "1", "", message.replace('\0', ' ')).getBytes(UTF_8);
    }

    private byte[] handle(String[] fields) {
        if (fields.length < 5 || !VERSION.equals(fields[0])) return error("Editor protocol mismatch");
        source = ProgramText.decodeClipboard(fields[1]);
        int count = Integer.parseInt(fields[2]);
        if (count < 0 || count > 2 * CHeaders.MAX_COUNT || fields.length < 5 + 2 * count)
            return error("Invalid overlays");
        int pos = 3;
        for (int i = 0; i < count; i++) {
            Path path = Path.of(fields[pos++]).toAbsolutePath().normalize();
            String content = CHeaders.normalize(fields[pos++]);
            if (content.getBytes(UTF_8).length > CHeaders.MAX_FILE || overlays.put(path, content) != null)
                return error("Invalid header overlay");
        }
        String[] args = Arrays.copyOfRange(fields, pos, fields.length);
        if (!Set.of("check", "simulate", "analyze", "headers", "libraries", "cluster").contains(args[0])) return error("Read-only editor request");
        var stdout = new ByteArrayOutputStream();
        var stderr = new ByteArrayOutputStream();
        int code = PlcCli.run(args, new PrintStream(stdout, true, UTF_8), new PrintStream(stderr, true, UTF_8), this);
        var fieldsOut = new ArrayList<>(List.of(VERSION, Integer.toString(code),
                stdout.toString(UTF_8).replace('\0', ' '), stderr.toString(UTF_8).replace('\0', ' ')));
        fieldsOut.addAll(diagnostics);
        return String.join("\0", fieldsOut).getBytes(UTF_8);
    }

    String read(Path path) throws IOException {
        String overlay = overlays.get(path.toAbsolutePath().normalize());
        return overlay != null ? overlay : Options.source(path);
    }

    String source(Options options) {
        options.headers.paths.forEach((name, path) -> {
            if (path.getFileSystem() != java.nio.file.FileSystems.getDefault()) return;
            String content = overlays.get(path.toAbsolutePath().normalize());
            if (content != null) options.headers.sources.put(name, content);
        });
        return source;
    }

    /** Use the compiler's include roots, duplicate checks and ZIP reader for editor navigation as well.
     * A virtual path in a pack is not a file on the host. Send its contents without extracting it. */
    void headers(PrintStream out, Options options) {
        source(options);
        CHeaders.standard().forEach((name, text) -> header(out, name, "sdk", "", text));
        options.headers.paths.forEach((name, path) -> {
            boolean physical = path.getFileSystem() == java.nio.file.FileSystems.getDefault();
            header(out, name, physical ? "file" : "pack", path.toString(), options.headers.sources.get(name));
        });
    }

    void libraries(PrintStream out, Options options) {
        options.libraryFiles.forEach((name, path) -> {
            boolean physical = path.getFileSystem() == java.nio.file.FileSystems.getDefault();
            header(out, name, physical ? "file" : "pack", path.toString(), options.libraries.get(name).source());
        });
    }

    private static void header(PrintStream out, String name, String kind, String path, String text) {
        var enc = Base64.getEncoder();
        out.println(name + "\t" + kind + "\t" + enc.encodeToString(path.getBytes(UTF_8))
                + "\t" + enc.encodeToString(text.getBytes(UTF_8)));
    }

    void diagnostic(PlcDiagnostic d, String path, boolean warning) {
        if (diagnostics.size() >= 7 * 128) return;
        Collections.addAll(diagnostics, warning ? "warning" : "error", path, Integer.toString(d.line()),
                Integer.toString(d.column()), Integer.toString(d.endColumn()), d.code(),
                String.join(" ", d.arguments()).replace('\0', ' '));
    }

    void report(PrintStream out, byte[] image) {
        out.println("MIRM_SHA256=" + io.github.muxue1230.mi.plc.runtime.Binary.digest(image));
    }
}
