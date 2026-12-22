package io.github.muxue1230.mi.api;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** Read class files without loading Minecraft. Keep the published API as a reviewable, offline baseline. */
class PublishedApiTest {
    private static final String ROOT = "io/github/muxue1230/mi/api/";
    private static final String BASE = "/compat/mi-api-0.8.0.txt";

    @Test void acceptAdditionsButPreserveExistingConsumersAndImplementors() throws Exception {
        var published = new TreeSet<String>();
        try (var input = Objects.requireNonNull(getClass().getResourceAsStream(BASE))) {
            new String(input.readAllBytes(), UTF_8).lines().filter(l -> !l.startsWith("#")).forEach(published::add);
        }
        assertTrue(published.contains("MiConstants type 17 java/lang/Object"));
        var origin = MiConstants.class.getProtectionDomain().getCodeSource().getLocation();
        var current = snapshot(Path.of(origin.toURI()));
        var issues = compare(published, current);
        assertTrue(issues.isEmpty(), () -> "mi-api 0.8.0 compatibility:\n" + String.join("\n", issues));
    }

    @Test void anOldProviderDoesNotImplementNewRequirements() {
        var old = Set.of("View type 1537 java/lang/Object", "View method 1 size()I", "View requires size()I");
        var next = new TreeSet<>(old);
        next.remove("View requires size()I"); // default implementation added
        next.add("View method 1 count()J");
        next.add("NewView type 1537 java/lang/Object");
        next.add("NewView requires opened()Z");
        assertTrue(compare(old, next).isEmpty());
        next.add("View requires count()J");
        assertEquals(List.of("new requirement: View requires count()J"), compare(old, next));
        next.remove("View method 1 size()I");
        assertTrue(compare(old, next).contains("missing: View method 1 size()I"));
    }

    private static List<String> compare(Set<String> old, Set<String> current) {
        var issues = new ArrayList<String>();
        var types = new HashSet<String>();
        for (String s : old) {
            if (s.contains(" type ")) types.add(s.substring(0, s.indexOf(' ')));
            if (!s.contains(" requires ") && !current.contains(s)) issues.add("missing: " + s);
        }
        for (String s : current) {
            if (s.contains(" requires ") && !old.contains(s) && types.contains(s.substring(0, s.indexOf(' '))))
                issues.add("new requirement: " + s);
        }
        return issues;
    }

    private static Set<String> snapshot(Path source) throws IOException {
        if (Files.isDirectory(source)) return classes(source);
        try (var fs = FileSystems.newFileSystem(source)) {
            return classes(fs.getPath("/"));
        }
    }

    private static Set<String> classes(Path root) throws IOException {
        var lines = new TreeSet<String>();
        try (var walk = Files.walk(root.resolve(ROOT))) {
            for (var file : walk.filter(p -> p.toString().endsWith(".class")).toList()) {
                var c = new ClassNode();
                new ClassReader(Files.readAllBytes(file)).accept(c,
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                var inner = c.innerClasses.stream().filter(n -> n.name.equals(c.name)).findFirst();
                int access = inner.isPresent() ? inner.get().access : c.access;
                if (!visible(access)) continue;
                String name = c.name.substring(ROOT.length());
                int flags = access & (ACC_PUBLIC | ACC_PROTECTED | ACC_STATIC | ACC_FINAL | ACC_ABSTRACT
                        | ACC_INTERFACE | ACC_ENUM | ACC_ANNOTATION);
                lines.add(name + " type " + flags + " " + c.superName + signature(c.signature));
                for (var parent : c.interfaces) lines.add(name + " implements " + parent);
                int ordinal = 0;
                for (var f : c.fields) {
                    if (!visible(f.access)) continue;
                    String suffix = f.value == null || name.equals("MiConstants") && f.name.equals("API_VERSION")
                            ? "" : "=" + f.value;
                    if ((f.access & ACC_ENUM) != 0) suffix = "#" + ordinal++;
                    String field = f.name + ":" + f.desc + signature(f.signature) + suffix;
                    lines.add(name + " field " + modifiers(f.access) + " " + field);
                }
                for (var m : c.methods) {
                    if (!visible(m.access)) continue;
                    String method = m.name + m.desc;
                    lines.add(name + " method " + modifiers(m.access) + " " + method + signature(m.signature));
                    if ((m.access & ACC_ABSTRACT) != 0) lines.add(name + " requires " + method);
                }
            }
        }
        return lines;
    }

    private static boolean visible(int flags) { return (flags & (ACC_PUBLIC | ACC_PROTECTED)) != 0; }
    private static int modifiers(int flags) { return flags & (ACC_PUBLIC | ACC_PROTECTED | ACC_STATIC | ACC_FINAL); }
    private static String signature(String s) { return s == null ? "" : " " + s; }

    /** Print a candidate only. Never replace the checked-in baseline during a build. */
    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected path to a published mi-api jar");
        snapshot(Path.of(args[0])).forEach(System.out::println);
    }
}
