package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.plc.c.CHeaders;
import io.github.muxue1230.mi.plc.c.CProject;
import io.github.muxue1230.mi.plc.frontend.ProgramText;
import io.github.muxue1230.mi.plc.frontend.SourceLanguage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.*;

/** Local attachments change only on explicit drops. Server names never become client filesystem paths. */
final class PlcHeaderDraft {
    enum Kind { LOCAL, SHARED, STANDARD }
    record Entry(String name, Kind kind, String digest) {
        String directive() {
            return kind == Kind.LOCAL ? "#include \"" + name + "\"" : "#include <" + name + ">";
        }
    }

    private Map<String, String> local = Map.of();
    private String lastSource, project;
    private final Map<String, String> shared = new TreeMap<>();
    private final List<Entry> entries = new ArrayList<>();
    Entry viewing;
    String preview;

    PlcHeaderDraft() { refresh(); }

    private void refresh() {
        lastSource = null;
        entries.clear();
        local.forEach((name, text) -> entries.add(new Entry(name, Kind.LOCAL, CHeaders.digest(text))));
        shared.forEach((name, digest) -> entries.add(new Entry(name, Kind.SHARED, digest)));
        CHeaders.standard().forEach((name, text) -> entries.add(new Entry(name, Kind.STANDARD, CHeaders.digest(text))));
    }

    List<Entry> entries() { return Collections.unmodifiableList(entries); }

    void server(String index) {
        shared.clear();
        for (String line : index.split("\n", CHeaders.MAX_COUNT + 1)) {
            int cut = line.indexOf(' ');
            if (cut < 1 || shared.size() >= CHeaders.MAX_COUNT) continue;
            String name = line.substring(0, cut);
            String digest = line.substring(cut + 1);
            if (CHeaders.valid(name, true) && digest.matches("[0-9a-f]{64}")) shared.put(name, digest);
        }
        refresh();
    }

    String load(String input) {
        CProject file = CProject.unpack(input);
        local = file.local();
        close();
        refresh();
        return file.source();
    }

    String pack(String source) { return local.isEmpty() ? source : new CProject(source, local).pack(); }

    /** Reuse the packed project digest across frames while a diagnostic is visible. */
    boolean matches(String source, String fingerprint) {
        if (!source.equals(lastSource)) {
            try {
                project = io.github.muxue1230.mi.plc.codegen.ProgramSourceMap.project(pack(source));
            } catch (IllegalArgumentException tooLarge) {
                project = null;
            }
            lastSource = source;
        }
        return fingerprint.equals(project);
    }

    void attach(String source, List<Path> files) throws IOException {
        if (files.isEmpty() || files.size() > CHeaders.MAX_COUNT) throw new IllegalArgumentException("C_HEADER_COUNT");
        var next = new TreeMap<>(local);
        var batch = new HashSet<String>();
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (!CHeaders.valid(name, false) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !batch.add(name))
                throw new IllegalArgumentException("C_HEADER " + name);
            try (var input = Files.newInputStream(file)) { next.put(name, CHeaders.read(input)); }
        }
        var project = new CProject(source, next);
        project.pack();
        local = project.local();
        close();
        refresh();
    }

    void remove(Entry entry) {
        var next = new TreeMap<>(local);
        if (entry.kind() == Kind.LOCAL) next.remove(entry.name());
        local = CHeaders.snapshot(next, false);
        close();
        refresh();
    }

    String include(String source, Entry entry) {
        String code = ProgramText.selectLanguage(source, SourceLanguage.C);
        String line = entry.directive();
        if (code.lines().noneMatch(s -> s.strip().equals(line))) {
            int index = 0;
            for (String row : code.split("\n", -1)) {
                String s = row.strip();
                if (!s.startsWith("#!") && !s.startsWith("#@") && !s.startsWith("#include")) break;
                index += row.length() + 1;
            }
            if (index > code.length()) code += "\n";
            code = code.substring(0, index) + line + "\n" + code.substring(index);
        }
        pack(code);
        return code;
    }

    void view(Entry entry) {
        viewing = entry;
        preview = switch (entry.kind()) {
            case SHARED -> null;
            case LOCAL -> local.get(entry.name());
            case STANDARD -> CHeaders.standard().get(entry.name());
        };
    }

    boolean receive(String body) {
        if (viewing == null || viewing.kind() != Kind.SHARED || !body.startsWith(viewing.name() + "\n")) return false;
        String source = body.substring(viewing.name().length() + 1);
        if (!CHeaders.digest(source).equals(viewing.digest())) return false;
        preview = source;
        return true;
    }

    void close() { viewing = null; preview = null; }
}
