package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.Scalar;
import io.github.muxue1230.mi.plc.link.BuildException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Named I/O declarations in the source header, using the same point permissions as high-level code. */
final class AssemblyIo {
    private AssemblyIo() {}

    static Metadata parse(String file, String source, IoCatalog catalog) {
        List<Metadata.Io> io = new ArrayList<>();
        int row = 0;
        for (String raw : source.split("\\R")) {
            row++;
            String line = raw.strip();
            if (line.isEmpty()) continue;
            if (!line.startsWith("#")) break;
            String[] parts = line.split("\\s+");
            boolean output = parts[0].equalsIgnoreCase("#@output");
            if (!output && !parts[0].equalsIgnoreCase("#@input")) continue;
            try {
                if (parts.length != 3 && parts.length != 4) throw new IllegalArgumentException("Expected slot and point");
                int field = parts[2].indexOf('.');
                String name = field < 0 ? parts[2] : parts[2].substring(0, field);
                String key = field < 0 ? "" : parts[2].substring(field + 1);
                var point = catalog.resolve(name, key);
                if (point == null || parts.length == 4 && point.type() != Scalar.Type.valueOf(parts[3].toUpperCase(Locale.ROOT))) {
                    throw new IllegalArgumentException("Unknown or incompatible point");
                }
                var descriptor = point.map(IoCatalog.key(name, key), output, Integer.parseInt(parts[1]));
                if (io.stream().anyMatch(p -> p.output() == output
                        && (p.slot() == descriptor.slot() || p.name().equals(descriptor.name())))) {
                    throw new IllegalArgumentException("Duplicate point or slot");
                }
                io.add(descriptor);
            } catch (IllegalArgumentException ex) {
                throw new BuildException("asm.io", file, row, raw.indexOf('#') + 1, raw.length() + 1, line);
            }
        }
        return new Metadata(io, List.of(), List.of(), List.of());
    }
}
