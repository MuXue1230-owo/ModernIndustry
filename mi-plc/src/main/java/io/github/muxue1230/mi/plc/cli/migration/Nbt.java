package io.github.muxue1230.mi.plc.cli.migration;

import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Named, big-endian NBT used by Java Edition saves. Keep unknown tags, empty list types and raw float bits. */
final class Nbt {
    static final int MAX = 64 << 20;
    private static final int MAX_TAGS = 1 << 20;
    static final int BYTES = 7, STRING = 8, COMPOUND = 10;
    private Nbt() {}

    record Root(String name, Tag value) {}
    record Values(int elementType, List<?> elements) {
        Values {
            if (elementType < 0 || elementType > 12 || elementType == 0 && !elements.isEmpty()) {
                throw new IllegalArgumentException("Invalid list type " + elementType);
            }
        }
    }

    static final class Tag extends LinkedHashMap<String, Object> {
        String text(String key) { return get(key) instanceof String s ? s : ""; }
        int number(String key) { return get(key) instanceof Number n ? n.intValue() : 0; }
        boolean flag(String key) { return number(key) != 0; }
        Tag compound(String key) { return get(key) instanceof Tag c ? c : new Tag(); }
        List<?> list(String key) { return get(key) instanceof Values l ? l.elements : List.of(); }
        String source(String key) {
            if (!containsKey(key + "_chunks")) return text(key);
            var builder = new StringBuilder();
            for (var part : list(key + "_chunks")) {
                if (!(part instanceof String s) || builder.length() + s.length() > 128 * 1024) {
                    throw new IllegalArgumentException("Invalid long text " + key);
                }
                builder.append(s);
            }
            return builder.toString();
        }
        void removeSource(String key) {
            remove(key);
            remove(key + "_chunks");
        }
        void chunks(String key, byte[] bytes) {
            var list = new ArrayList<byte[]>();
            for (int i = 0; i < bytes.length; i += 16384) {
                list.add(Arrays.copyOfRange(bytes, i, Math.min(i + 16384, bytes.length)));
            }
            put(key, new Values(BYTES, list));
        }
        byte[] bytes(String key, int max) {
            var bytes = new ByteArrayOutputStream();
            var parts = list(key);
            if (containsKey(key) && (parts.isEmpty() || parts.size() > Math.ceilDiv(max, 16384))) {
                throw new IllegalArgumentException("Invalid byte list " + key);
            }
            int index = 0;
            for (var part : parts) {
                if (!(part instanceof byte[] b) || b.length == 0 || b.length > 16384 || max - bytes.size() < b.length
                        || ++index < parts.size() && b.length != 16384) {
                    throw new IllegalArgumentException("Invalid byte chunks " + key);
                }
                bytes.writeBytes(b);
            }
            return bytes.toByteArray();
        }
    }

    static byte[] bounded(InputStream input) throws IOException {
        try (input) {
            byte[] data = input.readNBytes(MAX + 1);
            if (data.length > MAX) throw new IOException("NBT exceeds " + MAX + " bytes");
            return data;
        }
    }

    static boolean gzip(byte[] input) {
        return input.length > 1 && input[0] == 0x1f && input[1] == (byte) 0x8b;
    }

    static Root read(byte[] bytes) throws IOException {
        if (gzip(bytes)) bytes = bounded(new GZIPInputStream(new ByteArrayInputStream(bytes)));
        if (bytes.length > MAX) throw new IOException("Oversized NBT");
        var reader = new Reader(bytes);
        if (reader.in.readUnsignedByte() != COMPOUND) throw new IOException("Expected named NBT compound");
        String name = reader.in.readUTF();
        Tag data = (Tag) reader.read(COMPOUND, 0);
        if (reader.in.available() != 0) throw new IOException("Trailing NBT bytes");
        return new Root(name, data);
    }

    private static final class Reader {
        private final DataInputStream in;
        private int tags;
        Reader(byte[] bytes) { in = new DataInputStream(new ByteArrayInputStream(bytes)); }

        int length(int width) throws IOException {
            int size = in.readInt();
            if (size < 0 || size > in.available() / width) throw new IOException("Invalid NBT length " + size);
            return size;
        }

        Object read(int type, int depth) throws IOException {
            if (++tags > MAX_TAGS || depth > 256) throw new IOException("NBT complexity limit");
            return switch (type) {
                case 1 -> in.readByte();
                case 2 -> in.readShort();
                case 3 -> in.readInt();
                case 4 -> in.readLong();
                case 5 -> in.readFloat();
                case 6 -> in.readDouble();
                case BYTES -> in.readNBytes(length(1));
                case STRING -> in.readUTF();
                case 9 -> {
                    int kind = in.readUnsignedByte(), n = length(1);
                    if (kind > 12 || kind == 0 && n > 0 || n > MAX_TAGS - tags) throw new IOException("Invalid NBT list");
                    var items = new ArrayList<Object>(n);
                    for (int i = 0; i < n; i++) items.add(read(kind, depth + 1));
                    yield new Values(kind, items);
                }
                case COMPOUND -> {
                    var tag = new Tag();
                    for (int kind; (kind = in.readUnsignedByte()) != 0;) {
                        String key = in.readUTF();
                        if (tag.put(key, read(kind, depth + 1)) != null) throw new IOException("Duplicate NBT key " + key);
                    }
                    yield tag;
                }
                case 11 -> {
                    int[] values = new int[length(4)];
                    for (int i = 0; i < values.length; i++) values[i] = in.readInt();
                    yield values;
                }
                case 12 -> {
                    long[] values = new long[length(8)];
                    for (int i = 0; i < values.length; i++) values[i] = in.readLong();
                    yield values;
                }
                default -> throw new IOException("Unexpected NBT type " + type);
            };
        }
    }

    static byte[] write(Root root, boolean gzip) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(gzip ? new GZIPOutputStream(buffer) : buffer)) {
            out.writeByte(COMPOUND);
            out.writeUTF(root.name);
            write(out, root.value);
        }
        if (buffer.size() > MAX) throw new IOException("Output NBT too large");
        return buffer.toByteArray();
    }

    private static int type(Object value) throws IOException {
        return switch (value) {
            case Byte b -> 1;
            case Short s -> 2;
            case Integer i -> 3;
            case Long l -> 4;
            case Float f -> 5;
            case Double d -> 6;
            case byte[] b -> BYTES;
            case String s -> STRING;
            case Values v -> 9;
            case Tag t -> COMPOUND;
            case int[] a -> 11;
            case long[] a -> 12;
            default -> throw new IOException("Unsupported NBT " + value.getClass());
        };
    }

    private static void write(DataOutputStream out, Object data) throws IOException {
        switch (data) {
            case Byte b -> out.writeByte(b);
            case Short s -> out.writeShort(s);
            case Integer i -> out.writeInt(i);
            case Long l -> out.writeLong(l);
            case Float f -> out.writeInt(Float.floatToRawIntBits(f));
            case Double d -> out.writeLong(Double.doubleToRawLongBits(d));
            case byte[] b -> { out.writeInt(b.length); out.write(b); }
            case String s -> out.writeUTF(s);
            case Values list -> {
                out.writeByte(list.elementType);
                out.writeInt(list.elements.size());
                for (var entry : list.elements) {
                    if (type(entry) != list.elementType) throw new IOException("Mixed NBT list");
                    write(out, entry);
                }
            }
            case Tag tag -> {
                for (var entry : tag.entrySet()) {
                    out.writeByte(type(entry.getValue()));
                    out.writeUTF(entry.getKey());
                    write(out, entry.getValue());
                }
                out.writeByte(0);
            }
            case int[] a -> { out.writeInt(a.length); for (int i : a) out.writeInt(i); }
            case long[] a -> { out.writeInt(a.length); for (long l : a) out.writeLong(l); }
            default -> throw new IOException("Unsupported NBT");
        }
    }
}
