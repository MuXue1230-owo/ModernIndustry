package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscAssembler;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.risc.RiscAssembler;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.regex.Pattern;

import static io.github.muxue1230.mi.plc.link.ObjectFile.*;

/** 共享文件、段和符号处理。两种汇编器各自处理指令语法与寄存器。 */
public final class Assembler {
    private static final Pattern LABEL = Pattern.compile("^([\\p{L}_.$][\\p{L}\\p{N}_.$]*)\\s*:");
    private final String source;
    private final Target target;
    private final EnumMap<Segment, ByteArrayOutputStream> sections = new EnumMap<>(Segment.class);
    private final LinkedHashMap<String, Symbol> symbols = new LinkedHashMap<>();
    private final LinkedHashMap<String, Line> globals = new LinkedHashMap<>();
    private final ArrayList<Relocation> relocations = new ArrayList<>();
    private final ArrayList<Line> lines = new ArrayList<>();
    private Segment current = Segment.TEXT;
    private int bss;

    private Assembler(Target target, String source) {
        this.target = target;
        this.source = source;
        for (Segment segment : Segment.values()) sections.put(segment, new ByteArrayOutputStream());
    }

    public static ObjectFile assemble(Target target, String source, String program) {
        if (program.length() > ObjectCodec.MAX_BYTES) throw new BuildException("asm.source_size", source);
        var assembler = new Assembler(target, source);
        int n = 0;
        for (var lines = program.lines().iterator(); lines.hasNext();) assembler.parse(lines.next(), ++n);
        return assembler.finish();
    }

    private int offset() { return current == Segment.BSS ? bss : sections.get(current).size(); }

    private void parse(String raw, int number) {
        int comment = raw.indexOf(';');
        String body = (comment < 0 ? raw : raw.substring(0, comment)).stripTrailing();
        int end = body.length() + 1;
        body = body.stripLeading();
        if (body.isEmpty()) return;
        var label = LABEL.matcher(body);
        if (label.find()) {
            String name = label.group(1);
            if (symbols.putIfAbsent(name, new Symbol(name, current, offset(), false)) != null) {
                int column = end - body.length();
                throw new BuildException("asm.duplicate_symbol", source, number, column, column + name.length(), name);
            }
            body = body.substring(label.end()).stripLeading();
            if (body.isEmpty()) return;
        }
        int column = end - body.length();
        var line = new Line(offset(), number, column, end);
        try {
            if (body.startsWith(".")) {
                directive(body, line);
            } else {
                if (current != Segment.TEXT) throw new IllegalArgumentException("Instruction outside .text");
                var encoding = switch (target.isa()) {
                    case RISC -> RiscAssembler.encode(target, body);
                    case CISC -> CiscAssembler.encode(target, body);
                };
                var code = encoding.bytes();
                checkSize(code.length);
                for (var r : encoding.relocations()) relocations.add(r.shifted(line.offset()));
                lines.add(line);
                sections.get(current).writeBytes(code);
            }
        } catch (IllegalArgumentException e) {
            throw new BuildException("asm.invalid_operand", source, number, column, end, e.getMessage());
        }
    }

    private void directive(String body, Line line) {
        String[] parts = body.split("\\s+", 2);
        String name = parts[0].toLowerCase(Locale.ROOT);
        String args = parts.length == 2 ? parts[1] : "";
        switch (name) {
            case ".section" -> changeSection(args);
            case ".text", ".rodata", ".data", ".bss", ".retain" -> {
                if (!args.isEmpty()) throw new IllegalArgumentException("Unexpected section argument");
                changeSection(name);
            }
            case ".global" -> {
                for (String entry : args.split("\\s*,\\s*", -1)) {
                    if (!Relocation.validName(entry)) throw new IllegalArgumentException("Invalid export " + entry);
                    globals.putIfAbsent(entry, line);
                }
            }
            case ".byte" -> constants(args, 1);
            case ".short" -> constants(args, 2);
            case ".word" -> constants(args, 4);
            case ".space" -> space(Integer.parseInt(args));
            case ".align" -> {
                int alignment = Integer.parseInt(args);
                if (alignment != 1 && alignment != 2 && alignment != 4) {
                    throw new IllegalArgumentException("Alignment must be 1, 2 or 4");
                }
                space((-offset()) & (alignment - 1));
            }
            default -> throw new IllegalArgumentException("Unknown directive " + name);
        }
    }

    private void changeSection(String name) {
        if (!name.startsWith(".")) throw new IllegalArgumentException("Expected section name");
        current = Segment.valueOf(name.substring(1).toUpperCase(Locale.ROOT));
    }

    private void checkSize(int added) {
        int max = switch (current) {
            case TEXT, RODATA -> Mirm.MAX_BYTES;
            case BSS, DATA -> MAX_RAM;
            case RETAIN -> Region.NVRAM.size();
        };
        if (added < 0 || added > max - offset()) throw new IllegalArgumentException("Section size limit");
    }

    private void space(int n) {
        if (current == Segment.TEXT) throw new IllegalArgumentException("Use instructions in .text");
        checkSize(n);
        if (current == Segment.BSS) bss += n;
        else sections.get(current).writeBytes(new byte[n]);
    }

    private void constants(String args, int bytes) {
        if (current == Segment.TEXT || current == Segment.BSS) {
            throw new IllegalArgumentException("Initialized data in " + current);
        }
        for (String raw : args.split("\\s*,\\s*", -1)) {
            checkSize(bytes);
            long n = raw.startsWith("0x") || raw.startsWith("0X")
                    ? Long.parseLong(raw.substring(2), 16) : Long.parseLong(raw);
            if (n < -(1L << (bytes * 8 - 1)) || n >= (1L << (bytes * 8))) {
                throw new IllegalArgumentException("Constant out of range " + raw);
            }
            for (int i = 0; i < bytes; i++) sections.get(current).write((int) (n >>> (8 * i)));
        }
    }

    private ObjectFile finish() {
        for (var entry : globals.entrySet()) {
            Symbol s = symbols.get(entry.getKey());
            if (s == null) {
                var l = entry.getValue();
                throw new BuildException("asm.missing_export", source, l.number(), l.column(), l.endColumn(), entry.getKey());
            }
            symbols.put(s.name(), new Symbol(s.name(), s.segment(), s.offset(), true));
        }
        try {
            return new ObjectFile(target, source, sections.get(Segment.TEXT).toByteArray(),
                    sections.get(Segment.RODATA).toByteArray(), sections.get(Segment.DATA).toByteArray(), bss,
                    sections.get(Segment.RETAIN).toByteArray(), new ArrayList<>(symbols.values()), relocations, lines);
        } catch (IllegalArgumentException e) {
            throw new BuildException("asm.invalid_object", source, 0, 0, 0, e.getMessage());
        }
    }
}
