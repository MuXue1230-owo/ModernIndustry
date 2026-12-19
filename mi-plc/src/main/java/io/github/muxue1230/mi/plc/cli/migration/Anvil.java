package io.github.muxue1230.mi.plc.cli.migration;

import java.io.*;
import java.nio.file.*;
import java.util.BitSet;
import java.util.regex.Pattern;
import java.util.zip.*;

/** Changed chunks are written only into the unpublished copy. Unchanged sectors and timestamps stay intact. */
final class Anvil {
    static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final int SECTOR = 4096;
    private Anvil() {}

    interface Visitor {
        boolean visit(String location, Nbt.Root root) throws IOException;
    }

    static void walk(Path source, Path copy, String relative, Visitor visitor) throws IOException {
        var coords = REGION.matcher(source.getFileName().toString());
        if (!coords.matches()) throw new IOException("Invalid region name " + source);
        int x = Math.multiplyExact(Integer.parseInt(coords.group(1)), 32);
        int z = Math.multiplyExact(Integer.parseInt(coords.group(2)), 32);
        try (var in = new RandomAccessFile(source.toFile(), "r");
             var out = copy == null ? null : new RandomAccessFile(copy.toFile(), "rw")) {
            if (in.length() == 0) return;
            if (in.length() < 2L * SECTOR) throw new IOException("Truncated header " + relative);
            BitSet used = new BitSet();
            used.set(0, 2);
            for (int i = 0; i < 1024; i++) {
                in.seek(4L * i);
                int entry = in.readInt();
                if (entry == 0) continue;
                int start = entry >>> 8, count = entry & 255;
                String location = relative + " [" + (x + i % 32) + "," + (z + i / 32) + "]";
                if (count == 0 || used.nextSetBit(start) >= 0 && used.nextSetBit(start) < start + count
                        || (long) start * SECTOR + 5 > in.length()) throw new IOException("Invalid sectors " + location);
                used.set(start, start + count);
                in.seek((long) start * SECTOR);
                int length = in.readInt();
                int code = in.readUnsignedByte();
                if (length < 1 || length > count * SECTOR - 4) throw new IOException("Invalid chunk size " + location);
                String name = "c." + (x + i % 32) + "." + (z + i / 32) + ".mcc";
                boolean external = (code & 128) != 0;
                InputStream input;
                if (external) {
                    var sidecar = source.resolveSibling(name);
                    if (length != 1 || !Files.isRegularFile(sidecar, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("Missing external chunk " + location);
                    }
                    input = Files.newInputStream(sidecar);
                } else {
                    byte[] payload = new byte[length - 1];
                    in.readFully(payload);
                    input = new ByteArrayInputStream(payload);
                }
                Nbt.Root chunk;
                try (input) {
                    chunk = Nbt.read(Nbt.bounded(decompress(input, code & 127)));
                } catch (IOException e) {
                    throw new IOException(location + " " + e.getMessage(), e);
                }
                if (!visitor.visit(location, chunk) || out == null) continue;
                byte[] encoded = encode(chunk);
                int required = Math.ceilDiv(encoded.length + 5, SECTOR);
                boolean spill = external || required > 255;
                if (spill) {
                    Path sidecar = copy.resolveSibling(name);
                    if (!external && Files.exists(sidecar)) throw new IOException("Conflicting sidecar " + name);
                    Files.write(sidecar, encoded);
                    required = 1;
                }
                long sector = required <= count ? start : Math.ceilDiv(out.length(), SECTOR);
                if (sector >= (1 << 24)) throw new IOException("Region offset overflow " + location);
                out.seek(sector * SECTOR);
                out.writeInt(spill ? 1 : 1 + encoded.length);
                out.writeByte(spill ? 130 : 2);
                if (!spill) out.write(encoded);
                int pad = required * SECTOR - 5 - (spill ? 0 : encoded.length);
                out.write(new byte[pad]);
                out.seek(i * 4L);
                out.writeInt(((int) sector << 8) | required);
            }
        }
    }

    private static InputStream decompress(InputStream input, int code) throws IOException {
        return switch (code) {
            case 1 -> new GZIPInputStream(input);
            case 2 -> new InflaterInputStream(input);
            case 3 -> input;
            case 4 -> {
                // LZ4 is optional in offline tools. The game ships this codec in its libraries directory.
                try {
                    yield (InputStream) Class.forName("net.jpountz.lz4.LZ4BlockInputStream")
                            .getConstructor(InputStream.class).newInstance(input);
                } catch (ReflectiveOperationException e) {
                    throw new IOException("LZ4 region. Include lz4-java on the CLI classpath.", e);
                }
            }
            default -> throw new IOException("Unsupported region compression " + code);
        };
    }

    static byte[] encode(Nbt.Root root) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var stream = new DeflaterOutputStream(bytes)) {
            stream.write(Nbt.write(root, false));
        }
        return bytes.toByteArray();
    }
}
