package io.github.muxue1230.mi.plc.image;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.ir.Scalar;

import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiConsumer;

import static io.github.muxue1230.mi.plc.image.Metadata.*;
import static io.github.muxue1230.mi.plc.image.Section.Type.*;

/** 每张非空表以 u16 version、u16 count 开头。多段合并后统一检查唯一性与物理布局。 */
final class MetadataCodec {
    private static final int VERSION = 1;
    private MetadataCodec() {}

    private static void string(ByteBuffer out, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 65535 || !new String(bytes, StandardCharsets.UTF_8).equals(value)) {
            throw new IllegalArgumentException("Invalid UTF-8 metadata name");
        }
        out.putShort((short) bytes.length).put(bytes);
    }

    private static int u16(ByteBuffer in) { return in.getShort() & 65535; }
    private static int u8(ByteBuffer in) { return in.get() & 255; }

    private static String string(ByteBuffer in) throws CharacterCodingException {
        int size = u16(in);
        if (size > in.remaining()) throw new IllegalArgumentException("Truncated name");
        var slice = in.slice(in.position(), size);
        in.position(in.position() + size);
        return StandardCharsets.UTF_8.newDecoder().decode(slice).toString();
    }

    private static boolean flag(ByteBuffer in) {
        int f = u8(in);
        if (f > 1) throw new IllegalArgumentException("Reserved metadata flags");
        return f == 1;
    }

    private static <T> void table(List<Section> out, Section.Type type, List<T> values, BiConsumer<ByteBuffer, T> row) {
        if (values.isEmpty()) return;
        if (values.size() > 65535) throw new IllegalArgumentException("Too many metadata records");
        var bytes = ByteBuffer.allocate(Mirm.MAX_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        try {
            bytes.putShort((short) VERSION).putShort((short) values.size());
            for (var value : values) row.accept(bytes, value);
        } catch (BufferOverflowException ex) {
            throw new IllegalArgumentException("Oversized metadata");
        }
        out.add(Section.data(type, 0, Arrays.copyOf(bytes.array(), bytes.position())));
    }

    static List<Section> encode(Metadata m) {
        var result = new ArrayList<Section>();
        table(result, IO_MAP, m.io(), (out, p) -> {
            out.putShort((short) p.slot()).put((byte) (p.output() ? 1 : 0)).put((byte) (p.type().ordinal() + 1))
                    .putInt(p.min()).putInt(p.max()).putInt(p.safe());
            string(out, p.name());
        });
        table(result, MBOX_SYMTAB, m.mailboxes(), (out, box) -> {
            out.putShort((short) box.id());
            string(out, box.name());
        });
        table(result, RETAIN_SYMTAB, m.fields(), (out, field) -> {
            out.putShort((short) field.offset()).putShort((short) field.length()).putInt(field.version())
                    .put((byte) (field.deadband() ? 1 : 0));
            string(out, field.name());
            string(out, field.type());
        });
        table(result, DEBUG_PROBES, m.probes(), (out, probe) -> {
            out.put((byte) probe.isa().id).putShort((short) probe.id()).putInt(probe.pc())
                    .putInt(probe.line()).putInt(probe.column()).putInt(probe.endColumn());
            string(out, probe.source());
        });
        return List.copyOf(result);
    }

    static Metadata decode(List<Section> sections) {
        var io = new ArrayList<Io>();
        var boxes = new ArrayList<Mailbox>();
        var fields = new ArrayList<Field>();
        var probes = new ArrayList<Probe>();
        for (Section s : sections) {
            if (!s.type().metadata()) continue;
            var in = ByteBuffer.wrap(s.bytes()).order(ByteOrder.LITTLE_ENDIAN);
            try {
                int version = u16(in), count = u16(in);
                if (version != VERSION || count == 0 || count > in.remaining() / 4) {
                    throw new IllegalArgumentException("Invalid table header");
                }
                for (int i = 0; i < count; i++) {
                    switch (s.type()) {
                        case IO_MAP -> {
                            int slot = u16(in);
                            boolean output = flag(in);
                            int type = u8(in);
                            if (type < 1 || type > Scalar.Type.values().length) {
                                throw new IllegalArgumentException("Unknown scalar");
                            }
                            int min = in.getInt(), max = in.getInt(), safe = in.getInt();
                            io.add(new Io(string(in), slot, output, Scalar.Type.values()[type - 1], min, max, safe));
                        }
                        case MBOX_SYMTAB -> {
                            int id = u16(in);
                            boxes.add(new Mailbox(string(in), id));
                        }
                        case RETAIN_SYMTAB -> {
                            int offset = u16(in), length = u16(in), layout = in.getInt();
                            boolean deadband = flag(in);
                            fields.add(new Field(string(in), string(in), offset, length, layout, deadband));
                        }
                        case DEBUG_PROBES -> {
                            var isa = Target.Isa.fromId(u8(in));
                            int id = u16(in), pc = in.getInt(), line = in.getInt(), column = in.getInt(), end = in.getInt();
                            probes.add(new Probe(isa, id, pc, string(in), line, column, end));
                        }
                        default -> throw new AssertionError();
                    }
                }
                if (in.hasRemaining()) throw new IllegalArgumentException("Trailing metadata");
            } catch (BufferUnderflowException | CharacterCodingException ex) {
                throw new IllegalArgumentException("Truncated or malformed " + s.type(), ex);
            }
        }
        return new Metadata(io, boxes, fields, probes);
    }
}
