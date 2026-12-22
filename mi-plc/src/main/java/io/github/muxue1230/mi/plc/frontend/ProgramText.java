package io.github.muxue1230.mi.plc.frontend;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * PLC 程序包头（设计规格 §3.4.1 / D11 / D12）：
 * 解析 {@code #!MI-PLC 1/2} 与 {@code #@language / #@isa / #@name / #@author / #@license / #@target / #@requires / #@kind / #@bind / #@param / #@use}，
 * 并提供 {@code MIPLC2:} 分享码编解码、旧码导入与自动绑定匹配。
 * <p>因为所有头行都以 {@code #} 开头，旧版 PLC 解析器会将其视作注释直接忽略，100% 向后兼容。
 */
public class ProgramText {
    public static final int MAX_LENGTH = 32_000;
    public static final String SHARE_PREFIX = "MIPLC2:";
    public static final String OLD_SHARE_PREFIX = "MIPLC1:";
    /** 分享码解压炸弹上限（字节）：32,000 个中文字符约 96 KB，留余量到 128 KB。 */
    public static final int MAX_UNCOMPRESSED_BYTES = 128 * 1024;

    public static final ProgramText EMPTY = new ProgramText(
            0, "", "", "", "", "", "program", List.of(), List.of(), List.of());

    public record BindSpec(String alias, String type, String hintLabel, String description) {}

    public record ParamSpec(String name, double defaultValue, String description) {}

    public record DeviceInfo(String label, String type) {}

    private static final Pattern HEADER_VERSION = Pattern.compile("^#!MI-PLC\\s+(\\d+)\\s*$");
    // #@bind 别名 : 类型 [= 本地标签] ["说明"]
    private static final Pattern BIND_PATTERN = Pattern.compile(
            "^([^:\\s]+)\\s*:\\s*([^=\\s\"]+)(?:\\s*=\\s*([^\\s\"]+))?(?:\\s+\"([^\"]*)\")?.*$");
    // #@param 名字 := 默认值 ["说明"]
    private static final Pattern PARAM_PATTERN = Pattern.compile(
            "^([^:\\s=]+)\\s*:?=\\s*([-+]?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)(?:\\s+\"([^\"]*)\")?.*$");

    private final int formatVersion;
    private final String language, isa;
    private final String name;
    private final String author;
    private final String license;
    private final String target;
    private final String requires;
    private final String kind;
    private final List<BindSpec> binds;
    private final List<ParamSpec> params;
    private final List<String> uses;

    public ProgramText(int formatVersion, String name, String author, String license, String target,
                          String requires, String kind, List<BindSpec> binds, List<ParamSpec> params, List<String> uses) {
        this(formatVersion, name, author, license, target, requires, kind, binds, params, uses, "", "");
    }

    protected ProgramText(int formatVersion, String name, String author, String license, String target,
                          String requires, String kind, List<BindSpec> binds, List<ParamSpec> params, List<String> uses,
                          String language, String isa) {
        this.formatVersion = formatVersion;
        this.language = language;
        this.isa = isa;
        this.name = name;
        this.author = author;
        this.license = license;
        this.target = target;
        this.requires = requires;
        this.kind = kind;
        this.binds = List.copyOf(binds);
        this.params = List.copyOf(params);
        this.uses = List.copyOf(uses);
    }

    public int formatVersion() { return formatVersion; }
    public String language() { return language; }
    public String isa() { return isa; }
    public SourceLanguage sourceLanguage() {
        return language.isBlank() ? SourceLanguage.MIXED : SourceLanguage.parse(language);
    }
    public String name() { return name; }
    public String author() { return author; }
    public String license() { return license; }
    public String target() { return target; }
    public String requires() { return requires; }
    public String kind() { return kind; }
    public List<BindSpec> binds() { return binds; }
    public List<ParamSpec> params() { return params; }
    public List<String> uses() { return uses; }

    /** 只接收已声明参数，按包内声明次序覆盖默认值。 */
    public Map<String, Double> resolveParams(Map<String, Double> overrides) {
        Map<String, Double> resolved = new LinkedHashMap<>();
        for (ParamSpec param : params) {
            resolved.put(param.name(), overrides.getOrDefault(param.name(), param.defaultValue()));
        }
        return resolved;
    }

    public boolean hasLicense() {
        return !license.isBlank();
    }

    public boolean isLibrary() {
        return "library".equalsIgnoreCase(kind);
    }

    /** 解析程序文本前导注释区中的程序包头；普通无头程序返回空元数据。 */
    public static ProgramText parse(String source) {
        return parse(source, null);
    }

    /** Dependency locations come from the same header parser as the package metadata. */
    static ProgramText parse(String source, List<Integer> useLines) {
        if (source == null || source.isEmpty()) return EMPTY;
        int version = 0;
        String name = "", author = "", license = "", target = "", requires = "", kind = "program";
        String language = "", isa = "";
        List<BindSpec> binds = new ArrayList<>();
        List<ParamSpec> params = new ArrayList<>();
        List<String> uses = new ArrayList<>();

        String[] lines = source.split("\r?\n");
        int lineNumber = 0;
        for (String raw : lines) {
            lineNumber++;
            String line = raw.strip();
            if (line.isEmpty()) continue;
            if (!line.startsWith("#")) break; // 头信息只在文件顶部注释区
            Matcher vm = HEADER_VERSION.matcher(line);
            if (vm.matches()) {
                try { version = Integer.parseInt(vm.group(1)); } catch (NumberFormatException ignored) {}
                continue;
            }
            if (!line.startsWith("#@")) continue;
            String rest = line.substring(2).strip();
            int sp = firstSpace(rest);
            String key = (sp < 0 ? rest : rest.substring(0, sp)).toLowerCase(Locale.ROOT);
            String val = sp < 0 ? "" : stripTrailingComment(rest.substring(sp + 1).strip());
            switch (key) {
                case "language" -> language = unquote(val).toLowerCase(Locale.ROOT);
                case "isa" -> isa = unquote(val).toLowerCase(Locale.ROOT);
                case "name" -> name = unquote(val);
                case "author" -> author = unquote(val);
                case "license" -> license = unquote(val);
                case "target" -> target = unquote(val).toLowerCase(Locale.ROOT);
                case "requires" -> requires = unquote(val);
                case "kind" -> kind = unquote(val).toLowerCase(Locale.ROOT);
                case "use" -> {
                    String u = unquote(val);
                    if (!u.isEmpty()) {
                        uses.add(u);
                        if (useLines != null) useLines.add(lineNumber);
                    }
                }
                case "bind" -> {
                    Matcher bm = BIND_PATTERN.matcher(val);
                    if (bm.matches()) {
                        binds.add(new BindSpec(bm.group(1), bm.group(2),
                                bm.group(3) == null ? "" : bm.group(3),
                                bm.group(4) == null ? "" : bm.group(4)));
                    }
                }
                case "param" -> {
                    Matcher pm = PARAM_PATTERN.matcher(val);
                    if (pm.matches()) {
                        try {
                            params.add(new ParamSpec(pm.group(1), Double.parseDouble(pm.group(2)),
                                    pm.group(3) == null ? "" : pm.group(3)));
                        } catch (NumberFormatException ignored) {}
                    }
                }
                default -> {}
            }
        }
        return new ProgramText(version, name, author, license, target, requires, kind, binds, params, uses, language, isa);
    }

    /** Switch the source entry point without interpreting or dropping the existing program. */
    public static String withLanguage(String source, SourceLanguage language) {
        return header(source, language, language.isaId());
    }

    /** Keep a non-empty working copy intact when changing the editor's language selector. */
    public static String selectLanguage(String source, SourceLanguage language) {
        String text = source;
        String entry = ".global main\nmain:\n    HLT";
        String body = source.replaceAll("(?m)^[\\t ]*#[^\\r\\n]*", "").strip();
        if (language == SourceLanguage.C && body.isEmpty()) {
            String include = source.contains("miplcstd.h") ? "" : "#include <miplcstd.h>\n";
            text = source.stripTrailing() + (source.isBlank() ? "" : "\n") + include + "\nvoid scan(void) {\n    \n}\n";
        } else if (language.assembly() && body.isEmpty()) {
            text = source.stripTrailing() + (source.isBlank() ? "" : "\n\n") + entry;
        }
        return withLanguage(text, language);
    }

    private static String header(String source, SourceLanguage language, String isa) {
        var out = new StringBuilder("#!MI-PLC 2\n#@language ").append(language.id())
                .append("\n#@isa ").append(isa).append('\n');
        boolean leading = true;
        String[] lines = source.split("\\r?\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (leading && !line.isEmpty() && !line.startsWith("#")) leading = false;
            if (leading && (HEADER_VERSION.matcher(line).matches()
                    || line.matches("(?i)^#@(?:language|isa)(?:\\s.*)?$"))) continue;
            out.append(lines[i]);
            if (i < lines.length - 1) out.append('\n');
        }
        if (out.length() > MAX_LENGTH) throw new IllegalArgumentException("Source header exceeds length limit");
        return out.toString();
    }

    private static int firstSpace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return i;
        }
        return -1;
    }

    private static String stripTrailingComment(String s) {
        boolean inQuote = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') inQuote = !inQuote;
            else if (c == '#' && !inQuote) return s.substring(0, i).strip();
        }
        return s.strip();
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) return s.substring(1, s.length() - 1);
        return s;
    }

    /** 导出带当前本地绑定提示（{@code = 本地标签}）的程序包文本，便于复制分享。 */
    public static String exportWithBindings(String source, String defaultTarget,
                                            Map<String, String> bindings, Map<String, Double> paramOverrides) {
        ProgramText pkg = parse(source);
        StringBuilder out = new StringBuilder();
        if (pkg.formatVersion() == 0) {
            if (pkg.target().isEmpty() && !defaultTarget.isEmpty()) out.append("#@target ").append(defaultTarget).append('\n');
            if (pkg.license().isEmpty()) out.append("#@license CC0-1.0\n");
        }
        String[] lines = source.split("\r?\n", -1);
        boolean inHeader = true;
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            String trimmed = raw.strip();
            if (inHeader && !trimmed.isEmpty() && !trimmed.startsWith("#")) inHeader = false;
            if (inHeader && trimmed.startsWith("#@bind ")) {
                String val = stripTrailingComment(trimmed.substring(7).strip());
                Matcher bm = BIND_PATTERN.matcher(val);
                if (bm.matches()) {
                    String alias = bm.group(1);
                    String type = bm.group(2);
                    String local = bindings.getOrDefault(alias, bm.group(3) == null ? "" : bm.group(3));
                    String desc = bm.group(4) == null ? "" : bm.group(4);
                    out.append("#@bind ").append(alias).append(" : ").append(type);
                    if (!local.isEmpty()) out.append(" = ").append(local);
                    if (!desc.isEmpty()) out.append(" \"").append(desc).append('"');
                    if (i < lines.length - 1) out.append('\n');
                    continue;
                }
            }
            if (inHeader && trimmed.startsWith("#@param ")) {
                String val = stripTrailingComment(trimmed.substring(8).strip());
                Matcher pm = PARAM_PATTERN.matcher(val);
                if (pm.matches()) {
                    String pName = pm.group(1);
                    double v = paramOverrides.getOrDefault(pName, Double.parseDouble(pm.group(2)));
                    String desc = pm.group(3) == null ? "" : pm.group(3);
                    out.append("#@param ").append(pName).append(" := ").append(formatNum(v));
                    if (!desc.isEmpty()) out.append(" \"").append(desc).append('"');
                    if (i < lines.length - 1) out.append('\n');
                    continue;
                }
            }
            out.append(raw);
            if (i < lines.length - 1) out.append('\n');
        }
        SourceLanguage lang = pkg.language().isBlank() && "basic".equalsIgnoreCase(
                pkg.target().isBlank() ? defaultTarget : pkg.target()) ? SourceLanguage.BASIC : pkg.sourceLanguage();
        return header(out.toString(), lang, pkg.isa().isBlank() ? lang.isaId() : pkg.isa());
    }

    private static String formatNum(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e12 ? Long.toString((long) v) : Double.toString(v);
    }

    // ---------------- 分享码 MIPLC2: ----------------

    /** 把程序包文本压缩并编码为单行分享码 {@code MIPLC2:<base64url>}。 */
    public static String encodeShareCode(String packageText) {
        return SHARE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(compressSource(packageText));
    }

    /** Optional editor attachment. Boot never inflates or compiles this data. */
    public static byte[] compressSource(String packageText) {
        if (packageText == null) packageText = "";
        if (packageText.length() > MAX_LENGTH) throw new IllegalArgumentException("Source exceeds length limit");
        byte[] input = packageText.getBytes(StandardCharsets.UTF_8);
        Deflater def = new Deflater(Deflater.BEST_COMPRESSION);
        def.setInput(input);
        def.finish();
        ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.min(input.length, 4096));
        byte[] buf = new byte[1024];
        while (!def.finished()) {
            int n = def.deflate(buf);
            if (n > 0) baos.write(buf, 0, n);
        }
        def.end();
        return baos.toByteArray();
    }

    /** 解码新旧分享码，带解压炸弹体积上限与 32,000 字符上限校验。 */
    public static String decodeShareCode(String code) {
        if (code == null) throw new IllegalArgumentException("Empty share code");
        if (code.length() > MAX_UNCOMPRESSED_BYTES * 2) throw new IllegalArgumentException("Oversized share code");
        String trimmed = code.replaceAll("\\s+", "");
        if (!trimmed.startsWith(SHARE_PREFIX) && !trimmed.startsWith(OLD_SHARE_PREFIX)) {
            throw new IllegalArgumentException("Share code must start with " + SHARE_PREFIX);
        }
        return decompressSource(Base64.getUrlDecoder().decode(trimmed.substring(SHARE_PREFIX.length())));
    }

    public static String decompressSource(byte[] compressed) {
        if (compressed.length > MAX_UNCOMPRESSED_BYTES) throw new IllegalArgumentException("Oversized source");
        Inflater inf = new Inflater();
        inf.setInput(compressed);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        try {
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break;
                }
                if (baos.size() + n > MAX_UNCOMPRESSED_BYTES) {
                    throw new IllegalArgumentException("Share code exceeds max uncompressed size (" + MAX_UNCOMPRESSED_BYTES + " bytes)");
                }
                baos.write(buf, 0, n);
            }
            if (!inf.finished() || inf.getRemaining() != 0) throw new IllegalArgumentException("Malformed compressed stream");
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("Corrupt share code: " + e.getMessage(), e);
        } finally {
            inf.end();
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(baos.toByteArray())).toString();
        } catch (java.nio.charset.CharacterCodingException malformed) {
            throw new IllegalArgumentException("Malformed UTF-8 in share code", malformed);
        }
        if (text.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Program exceeds max length (" + MAX_LENGTH + " chars)");
        }
        return text;
    }

    /** 剪贴板粘贴入口：自动识别 {@code MIPLC1:} 和 {@code MIPLC2:} 分享码或明文程序包。 */
    public static String decodeClipboard(String raw) {
        if (raw == null) return "";
        String s = raw.strip();
        if (s.startsWith(SHARE_PREFIX) || s.startsWith(OLD_SHARE_PREFIX)) return decodeShareCode(s);
        if (raw.length() > MAX_LENGTH) throw new IllegalArgumentException("Source exceeds length limit");
        return raw;
    }

    // ---------------- 设备类型与自动匹配 ----------------

    /** 判断实际设备类型是否满足 {@code #@bind} 声明的类型约束。 */
    public static boolean matchesType(String actualType, String expectedType) {
        if (expectedType == null || expectedType.isBlank()) return true;
        String exp = expectedType.trim().toLowerCase(Locale.ROOT);
        if (exp.equals("*") || exp.equals("any") || exp.equals("device")) return true;
        String act = actualType == null ? "" : actualType.trim().toLowerCase(Locale.ROOT);
        if (act.equals(exp)) return true;
        // 省略 mi: 前缀的简写兼容（如 blast_furnace 匹配 mi:blast_furnace）
        if (!exp.contains(":") && act.equals("mi:" + exp)) return true;
        if (exp.startsWith("mi:") && act.equals(exp.substring(3))) return true;
        return false;
    }

    /**
     * 自动绑定匹配算法（规格 §3.4.2）：
     * 1) 优先匹配「提示标签/别名同名 + 类型兼容」的本地设备；
     * 2) 其次对尚未绑定的别名，若全网仅剩唯一一台类型兼容的未占用设备，自动匹配。
     */
    public static Map<String, String> autoMatch(List<BindSpec> binds, List<DeviceInfo> available) {
        Map<String, String> result = new LinkedHashMap<>();
        Set<String> usedLabels = new LinkedHashSet<>();
        // 第一轮：提示标签或别名同名 + 类型匹配
        for (BindSpec b : binds) {
            DeviceInfo hit = null;
            if (!b.hintLabel().isEmpty()) {
                for (DeviceInfo d : available) {
                    if (d.label().equals(b.hintLabel()) && matchesType(d.type(), b.type())) {
                        hit = d;
                        break;
                    }
                }
            }
            if (hit == null) {
                for (DeviceInfo d : available) {
                    if (d.label().equals(b.alias()) && matchesType(d.type(), b.type())) {
                        hit = d;
                        break;
                    }
                }
            }
            if (hit != null) {
                result.put(b.alias(), hit.label());
                usedLabels.add(hit.label());
            }
        }
        // 第二轮：唯一同型未占用设备自动匹配
        for (BindSpec b : binds) {
            if (result.containsKey(b.alias())) continue;
            List<DeviceInfo> candidates = new ArrayList<>();
            for (DeviceInfo d : available) {
                if (!usedLabels.contains(d.label()) && matchesType(d.type(), b.type())) {
                    candidates.add(d);
                }
            }
            if (candidates.size() == 1) {
                result.put(b.alias(), candidates.getFirst().label());
                usedLabels.add(candidates.getFirst().label());
            }
        }
        return result;
    }
}
