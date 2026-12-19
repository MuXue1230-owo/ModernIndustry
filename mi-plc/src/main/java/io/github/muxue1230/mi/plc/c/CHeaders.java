package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.link.BuildException;
import io.github.muxue1230.mi.plc.runtime.Binary;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** Header names are virtual, independent of the host file system. A colon reserves a data pack namespace. */
public final class CHeaders {
    public static final String DIRECTORY = "mi/plc_include";
    public static final int MAX_FILE = 32768, MAX_TOTAL = 131072, MAX_COUNT = 64;
    private static final Pattern LOCAL = Pattern.compile("[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*\\.h");
    private static final Pattern SHARED = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_.-]+(?:/[a-z0-9_.-]+)*\\.h");
    private static final Map<String, String> STANDARD = bundled();

    private CHeaders() {}

    private static Map<String, String> bundled() {
        var headers = new LinkedHashMap<String, String>();
        for (String name : List.of("miplcstd.h", "stdint.h", "stddef.h", "stdbool.h", "math.h", "limits.h", "stdarg.h")) {
            try (var in = CHeaders.class.getResourceAsStream("/mi-plc/include/" + name)) {
                if (in == null) throw new IllegalStateException("Missing MI PLC header " + name);
                headers.put(name, normalize(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            } catch (IOException ex) { throw new UncheckedIOException(ex); }
        }
        return Collections.unmodifiableMap(headers);
    }

    public static Map<String, String> standard() { return STANDARD; }
    public static String normalize(String text) {
        if (text.startsWith("\ufeff")) text = text.substring(1);
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    public static boolean valid(String name, boolean shared) {
        if (name == null || name.length() > 160 || name.contains("..") || name.startsWith(".")
                || name.contains("/.") || name.contains(":.") || STANDARD.containsKey(name)) return false;
        return (shared ? SHARED : LOCAL).matcher(name).matches();
    }

    public static String read(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(MAX_FILE + 1);
        if (bytes.length > MAX_FILE) throw new IOException("Header exceeds " + MAX_FILE + " bytes");
        String text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        if (text.indexOf('\0') >= 0) throw new IOException("Invalid C header");
        return normalize(text);
    }

    public static String digest(String text) {
        return Binary.digest(normalize(text).getBytes(StandardCharsets.UTF_8));
    }

    /** Mutable inputs are copied once, then all includes in a build use that snapshot. */
    public static Map<String, String> snapshot(Map<String, String> input, boolean shared) {
        if (input.size() > MAX_COUNT) throw new BuildException("c.limit", "Too many headers");
        var headers = new TreeMap<String, String>();
        int total = 0;
        for (var entry : input.entrySet()) {
            String name = entry.getKey();
            if (!valid(name, shared)) throw new BuildException("c.header", Objects.toString(name));
            String source = normalize(entry.getValue());
            int bytes = source.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > MAX_FILE || (total += bytes) > MAX_TOTAL || source.indexOf('\0') >= 0)
                throw new BuildException("c.limit", name);
            headers.put(name, source);
        }
        return Collections.unmodifiableMap(headers);
    }

    public static Map<String, String> combine(Map<String, String> shared, Map<String, String> local) {
        var all = new LinkedHashMap<>(snapshot(shared, true));
        all.putAll(snapshot(local, false));
        return Collections.unmodifiableMap(all);
    }

    static String resolve(Map<String, String> headers, String origin, String name, boolean quoted) {
        if (STANDARD.containsKey(name)) return name;
        if (name.indexOf(':') >= 0) return valid(name, true) ? name : null;
        if (!valid(name, false)) return null;
        int ns = origin.indexOf(':');
        if (quoted && !origin.equals("program.c")) {
            String relative = origin.substring(0, Math.max(ns, origin.lastIndexOf('/')) + 1) + name;
            if (headers.containsKey(relative)) return relative;
        }
        // A shared header can never pull a player's local file into the program implicitly.
        if (ns >= 0) return origin.substring(0, ns + 1) + name;
        return name;
    }
}
