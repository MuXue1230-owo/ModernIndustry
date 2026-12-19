package io.github.muxue1230.mi.plc.link;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.image.Mirm;

import java.io.ByteArrayOutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

import static io.github.muxue1230.mi.plc.image.Formats.*;

/** 有界小端 MIOB 容器。对象版本、ISA 修订号、内部 ABI 修订号逐一检查。 */
public final class ObjectCodec {
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAGIC = 0x424f494d;
    private static final int HEADER = 44;

    private ObjectCodec() {}

    private static final class Writer {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        void number(int n) {
            for (int i = 0; i < 4; i++) out.write(n >>> (8 * i));
        }

        void string(String value) {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > 65535 || out.size() + bytes.length + 2 > MAX_BYTES
                    || !new String(bytes, StandardCharsets.UTF_8).equals(value)) {
                throw new IllegalArgumentException("Invalid or oversized object name");
            }
            out.write(bytes.length);
            out.write(bytes.length >>> 8);
            out.writeBytes(bytes);
        }
    }

    public static byte[] write(ObjectFile obj) {
        var w = new Writer();
        w.number(MAGIC);
        w.out.write(OBJECT_VERSION);
        w.out.write(ISA_REVISION);
        w.out.write(ABI_REVISION);
        w.out.write(obj.target().isa().id);
        w.number(obj.target().textFlags());
        for (var segment : ObjectFile.Segment.values()) w.number(obj.size(segment));
        w.number(obj.symbols().size());
        w.number(obj.relocations().size());
        w.number(obj.lines().size());
        w.string(obj.source());
        w.out.writeBytes(obj.text());
        w.out.writeBytes(obj.rodata());
        w.out.writeBytes(obj.data());
        w.out.writeBytes(obj.retain());
        for (var symbol : obj.symbols()) {
            w.out.write(symbol.segment().ordinal() + 1);
            w.out.write(symbol.global() ? 1 : 0);
            w.number(symbol.offset());
            w.string(symbol.name());
        }
        for (var r : obj.relocations()) {
            w.out.write(r.kind().ordinal() + 1);
            w.number(r.offset());
            w.number(r.addend());
            w.string(r.symbol());
        }
        if (w.out.size() + 16L * obj.lines().size() + 2 > MAX_BYTES) throw new IllegalArgumentException("Object size");
        for (var line : obj.lines()) {
            w.number(line.offset());
            w.number(line.number());
            w.number(line.column());
            w.number(line.endColumn());
        }
        int crc = Mirm.crc16(w.out.toByteArray());
        w.out.write(crc);
        w.out.write(crc >>> 8);
        return w.out.toByteArray();
    }

    private static byte[] payload(ByteBuffer in, int length) {
        if (length < 0 || length > in.remaining()) throw new IllegalArgumentException("Truncated object section");
        byte[] bytes = new byte[length];
        in.get(bytes);
        return bytes;
    }

    private static String string(ByteBuffer in) throws CharacterCodingException {
        int length = in.getShort() & 65535;
        if (length > in.remaining()) throw new IllegalArgumentException("Truncated object string");
        var data = in.slice(in.position(), length);
        in.position(in.position() + length);
        return StandardCharsets.UTF_8.newDecoder().decode(data).toString();
    }

    private static int count(ByteBuffer in) {
        int n = in.getInt();
        if (n < 0 || n > ObjectFile.MAX_ROWS) throw new IllegalArgumentException("Invalid row count");
        return n;
    }

    private static <T> T item(T[] values, ByteBuffer in) {
        int id = in.get() & 255;
        if (id < 1 || id > values.length) throw new IllegalArgumentException("Invalid object tag");
        return values[id - 1];
    }

    public static ObjectFile read(byte[] bytes, Target.Isa expected) {
        if (bytes.length < HEADER + 4 || bytes.length > MAX_BYTES) throw new IllegalArgumentException("Object length");
        int length = bytes.length - 2;
        byte[] copy = java.util.Arrays.copyOf(bytes, length);
        int crc = (bytes[length] & 255) | (bytes[length + 1] & 255) << 8;
        if (Mirm.crc16(copy) != crc) throw new IllegalArgumentException("Object CRC");
        var in = ByteBuffer.wrap(copy).order(ByteOrder.LITTLE_ENDIAN);
        try {
            if (in.getInt() != MAGIC || in.get() != OBJECT_VERSION || in.get() != ISA_REVISION
                    || in.get() != ABI_REVISION || (in.get() & 255) != expected.id) {
                throw new IllegalArgumentException("Wrong object format, revision or ISA");
            }
            var target = Target.fromTextFlags(expected, in.getInt());
            int codeSize = in.getInt(), roSize = in.getInt(), dataSize = in.getInt();
            int bss = in.getInt(), retainSize = in.getInt();
            int ns = count(in), nr = count(in), nl = count(in);
            if (ns * 8L + nr * 11L + nl * 16L + 2 > in.remaining()) {
                throw new IllegalArgumentException("Truncated tables");
            }
            String source = string(in);
            byte[] code = payload(in, codeSize), ro = payload(in, roSize), data = payload(in, dataSize);
            byte[] retain = payload(in, retainSize);
            var symbols = new ArrayList<ObjectFile.Symbol>();
            for (int i = 0; i < ns; i++) {
                var segment = item(ObjectFile.Segment.values(), in);
                int global = in.get() & 255, offset = in.getInt();
                if (global > 1) throw new IllegalArgumentException("Reserved symbol flags");
                symbols.add(new ObjectFile.Symbol(string(in), segment, offset, global != 0));
            }
            var relocs = new ArrayList<Relocation>();
            for (int i = 0; i < nr; i++) {
                var kind = item(Relocation.Kind.values(), in);
                int offset = in.getInt(), addend = in.getInt();
                relocs.add(new Relocation(offset, kind, string(in), addend));
            }
            var lines = new ArrayList<ObjectFile.Line>();
            for (int i = 0; i < nl; i++) {
                lines.add(new ObjectFile.Line(in.getInt(), in.getInt(), in.getInt(), in.getInt()));
            }
            if (in.hasRemaining()) throw new IllegalArgumentException("Unexpected trailing object bytes");
            return new ObjectFile(target, source, code, ro, data, bss, retain, symbols, relocs, lines);
        } catch (BufferUnderflowException | CharacterCodingException ex) {
            throw new IllegalArgumentException("Truncated or malformed object", ex);
        }
    }
}
