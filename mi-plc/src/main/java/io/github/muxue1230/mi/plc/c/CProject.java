package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.frontend.ProgramText;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** A source attachment can travel with a program card or clipboard share. Firmware never needs it. */
public record CProject(String source, Map<String, String> local) {
    private static final String MARKER = "\n#@local_header ";

    public CProject {
        if (source.length() > ProgramText.MAX_LENGTH) throw new IllegalArgumentException("SOURCE_LENGTH");
        local = CHeaders.snapshot(local, false);
    }

    public String pack() {
        StringBuilder out = new StringBuilder(source);
        for (var header : local.entrySet()) {
            String code = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(ProgramText.compressSource(header.getValue()));
            out.append(MARKER).append(header.getKey()).append(' ').append(code);
            if (out.length() > ProgramText.MAX_LENGTH) throw new IllegalArgumentException("SOURCE_LENGTH");
        }
        return out.toString();
    }

    public static CProject unpack(String text) {
        var files = new LinkedHashMap<String, String>();
        int start = text.indexOf(MARKER);
        if (start < 0) return new CProject(text, files);
        int total = 0;
        for (int from = start; from >= 0;) {
            int name = from + MARKER.length();
            int end = text.indexOf('\n', name);
            if (end < 0) end = text.length();
            int space = text.indexOf(' ', name);
            if (space < name || space >= end || files.size() >= CHeaders.MAX_COUNT)
                throw new IllegalArgumentException("C_HEADER");
            String path = text.substring(name, space);
            if (!CHeaders.valid(path, false) || files.containsKey(path)) throw new IllegalArgumentException("C_HEADER " + path);
            String header = ProgramText.decompressSource(Base64.getUrlDecoder().decode(text.substring(space + 1, end).strip()));
            total += header.getBytes(StandardCharsets.UTF_8).length;
            if (total > CHeaders.MAX_TOTAL) throw new IllegalArgumentException("C_HEADER_LENGTH");
            files.put(path, header);
            if (end == text.length() || text.substring(end).isBlank()) break;
            if (!text.startsWith(MARKER, end)) throw new IllegalArgumentException("C_HEADER_TRAILER");
            from = end;
        }
        return new CProject(text.substring(0, start), files);
    }
}
