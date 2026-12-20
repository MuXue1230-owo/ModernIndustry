package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.api.plc.PlcDiagnostic;
import io.github.muxue1230.mi.plc.c.CHeaders;
import io.github.muxue1230.mi.plc.c.CProject;
import io.github.muxue1230.mi.plc.link.LinkedProgram.Location;
import io.github.muxue1230.mi.plc.runtime.Binary;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Optional ROM editor attachment. Only the assembler's user TEXT ranges are
 * recorded. No instruction bytes, source text, world references or CPU state.
 * A bad or absent map must never prevent loading or executing the image.
 */
public final class ProgramSourceMap {
    public static final int LIMIT = 128 * 1024;
    private static final int VERSION = 2;
    private record Decoded(Site site, String mapDigest) {}
    private static final int MAX_FILES = 255;
    private static final int ROW_BYTES = 15;

    private ProgramSourceMap() {}

    public record Site(String project, String source, String fileDigest, int line, int column, int endColumn) {}

    public static String project(String text) {
        return Binary.digest(text.getBytes(StandardCharsets.UTF_8));
    }

    /** The front ends assign these virtual names to the editor's main document. */
    public static String document(String name) {
        return switch (name) {
            case "program.c", "program.mrasm", "program.mcasm" -> "";
            default -> name;
        };
    }

    public static Site buildSite(PlcDiagnostic diagnostic, String text, Map<String, String> shared) {
        if (diagnostic.line() <= 0 || !validName(diagnostic.source())) return null;
        String name = document(diagnostic.source());
        String file = null;
        if (CHeaders.valid(name, false)) {
            try {
                file = CProject.unpack(text).local().get(name);
            } catch (IllegalArgumentException badProject) {
                return null;
            }
        } else if (CHeaders.valid(name, true)) file = shared.get(name);
        else if (!name.isEmpty()) file = CHeaders.standard().get(name);
        return new Site(project(text), name, file == null ? "" : CHeaders.digest(file),
                diagnostic.line(), diagnostic.column(), diagnostic.endColumn());
    }

    private static boolean validName(String name) {
        return name.length() <= 160 && name.codePoints().noneMatch(c ->
                Character.isISOControl(c) || Character.getType(c) == Character.FORMAT || c == 0xa7);
    }

    private static boolean contiguous(Location a, Location b) {
        return a.end() == b.address() && a.source().equals(b.source())
                && a.line().number() == b.line().number() && a.line().column() == b.line().column()
                && a.line().endColumn() == b.line().endColumn();
    }

    public static byte[] encode(NativeProgram program, byte[] image, String text) {
        if (program == null || text.isEmpty()) return new byte[0];
        var linked = program.linked();
        int first = linked.firmware().text(linked.target().isa()).address();
        int end = first + program.programBytes();
        var files = new LinkedHashMap<String, Integer>();
        var ranges = new ArrayList<Location>();
        for (var row : linked.locations()) {
            if (row.address() < first || row.end() > end || row.end() <= row.address()) continue;
            if (!ranges.isEmpty() && contiguous(ranges.getLast(), row)) {
                var prior = ranges.getLast();
                ranges.set(ranges.size() - 1, new Location(prior.address(), row.end(), prior.source(), prior.line()));
                continue;
            }
            files.putIfAbsent(row.source(), files.size());
            ranges.add(row);
            if (files.size() > MAX_FILES || ranges.size() > LIMIT / ROW_BYTES) return new byte[0];
        }
        if (ranges.isEmpty()) return new byte[0];
        try {
            var out = new Binary.Writer(LIMIT - 4);
            out.u8(VERSION);
            out.string(Binary.digest(image));
            out.string(project(text));
            // Retain the fingerprint only. Source symbols never enter executable sections.
            out.string(Binary.digest(program.symbolMap()));
            out.u8(files.size());
            for (var name : files.keySet()) {
                if (!validName(name)) return new byte[0];
                out.string(document(name));
                out.string(program.headers().getOrDefault(name, ""));
            }
            out.u16(ranges.size());
            for (var range : ranges) {
                out.i32(range.address());
                out.i32(range.end());
                out.u8(files.get(range.source()));
                out.u16(range.line().number());
                out.u16(range.line().column());
                out.u16(range.line().endColumn());
            }
            return Binary.checked(out.finish());
        } catch (IllegalArgumentException tooLarge) {
            return new byte[0];
        }
    }

    public static Site locate(byte[] data, String imageId, String text, int pc) {
        var decoded = pc < 0 ? null : decode(data, imageId, text, pc);
        return decoded == null ? null : decoded.site();
    }

    /** Version 1 contained line numbers only. Never invent a digest by recompiling old media. */
    public static String mapDigest(byte[] data, String imageId, String text) {
        var decoded = decode(data, imageId, text, -1);
        return decoded == null ? "" : decoded.mapDigest();
    }

    /** Validate even the tail before exposing a location or a fingerprint. */
    private static Decoded decode(byte[] data, String imageId, String text, int pc) {
        if (data.length == 0 || text.isEmpty()) return null;
        try {
            var in = Binary.verify(data, LIMIT);
            int version = in.u8();
            if ((version != 1 && version != VERSION) || !in.string().equals(imageId)) return null;
            String project = in.string();
            if (!project.equals(project(text))) return null;
            String digest = version == 1 ? "" : in.string();
            if (version != 1 && !digest.matches("[0-9a-f]{64}")) return null;
            int count = in.u8();
            if (count == 0) return null;
            var files = new String[count];
            var hashes = new String[count];
            for (int i = 0; i < count; i++) {
                files[i] = in.string();
                hashes[i] = in.string();
                if (!validName(files[i]) || !hashes[i].isEmpty() && !hashes[i].matches("[0-9a-f]{64}")) return null;
            }
            Site match = null;
            int rows = in.u16();
            if (rows == 0) return null;
            int previous = 0;
            for (int i = 0; i < rows; i++) {
                int start = in.i32(), end = in.i32(), index = in.u8();
                int line = in.u16(), column = in.u16(), last = in.u16();
                if (start < previous || end <= start || end > 0x1000000 || index >= count
                        || line == 0 || column == 0 || last < column) return null;
                if (pc >= start && pc < end) match = new Site(project, files[index], hashes[index], line, column, last);
                previous = end;
            }
            in.end();
            return new Decoded(match, digest);
        } catch (IllegalArgumentException damaged) {
            return null;
        }
    }
}
