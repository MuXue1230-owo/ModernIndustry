package io.github.muxue1230.mi.plc.image;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.cisc.CiscInstruction;
import io.github.muxue1230.mi.plc.ir.Scalar;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static io.github.muxue1230.mi.plc.image.Firmware.*;
import static io.github.muxue1230.mi.plc.image.Section.Type.*;

/** 首版 MIRM 元数据。符号只包含接口要求和源码位置，不能表示已授予的世界权限。 */
public record Metadata(List<Io> io, List<Mailbox> mailboxes, List<Field> fields, List<Probe> probes) {
    public static final Metadata EMPTY = new Metadata(List.of(), List.of(), List.of(), List.of());

    /** min、max、safe 使用类型的原始位模式。输入、输出各有独立的 512 槽。 */
    public record Io(String name, int slot, boolean output, Scalar.Type type, int min, int max, int safe) {
        public Io {
            checkName(name);
            if (slot < 0 || slot >= 512 || compare(type, min, max) > 0
                    || (output && (compare(type, safe, min) < 0 || compare(type, safe, max) > 0))
                    || (!output && safe != 0)) {
                throw new IllegalArgumentException("Invalid IO descriptor " + name);
            }
        }

        /** BASIC samples both halves from the same input. A missing sensor must skip its ELSE branch. */
        public boolean validity() {
            return !output && type == Scalar.Type.BOOL && name.endsWith(".$VALID");
        }

        public String sampleName() {
            return validity() ? name.substring(0, name.length() - ".$VALID".length()) : name;
        }

        public int address() { return (output ? Region.IO_OUT : Region.IO_IN).base + slot * 4; }

        public boolean accepts(int value) {
            return compare(type, min, value) <= 0 && compare(type, value, max) <= 0;
        }

        private static int compare(Scalar.Type type, int left, int right) {
            var a = new Scalar(type, left);
            var b = new Scalar(type, right);
            return type == Scalar.Type.REAL ? Float.compare(a.asReal(), b.asReal()) : Integer.compare(left, right);
        }
    }

    public record Mailbox(String name, int id) {
        public Mailbox {
            checkName(name);
            if (id < 0 || id > 65535) throw new IllegalArgumentException("Invalid mailbox ID");
        }
    }

    /** offset 相对 NVRAM 起点。复合实例使用稳定类型名和布局版本，整体匹配。 */
    public record Field(String name, String type, int offset, int length, int version, boolean deadband) {
        public Field {
            checkName(name);
            checkName(type);
            if (offset < 0 || length <= 0 || offset > Region.NVRAM.size() - length || version < 0
                    || (deadband && (!type.equals("REAL") || length != 4))) {
                throw new IllegalArgumentException("Invalid retained field " + name);
            }
        }

        public boolean compatible(Field other) {
            return other != null && name.equals(other.name) && type.equals(other.type)
                    && length == other.length && version == other.version;
        }
    }

    public record Probe(Target.Isa isa, int id, int pc, String source, int line, int column, int endColumn) {
        public Probe {
            if (isa == null || id < 0 || id > (isa == Target.Isa.RISC ? 8191 : 65535)
                    || pc < 0 || pc > 0xffffff || source == null || line < 1 || column < 1 || endColumn < column) {
                throw new IllegalArgumentException("Invalid probe");
            }
        }
    }

    public Metadata {
        io = List.copyOf(io);
        mailboxes = List.copyOf(mailboxes);
        fields = List.copyOf(fields);
        probes = List.copyOf(probes);
        Set<String> names = new HashSet<>();
        Set<Integer> ids = new HashSet<>();
        for (var point : io) {
            unique(names, (point.output ? "out." : "in.") + point.name);
            unique(ids, point.address());
        }
        names.clear();
        ids.clear();
        for (var box : mailboxes) {
            unique(names, box.name);
            unique(ids, box.id);
        }
        names.clear();
        var used = new BitSet(Region.NVRAM.size());
        for (var field : fields) {
            unique(names, field.name);
            int i = used.nextSetBit(field.offset);
            if (i >= 0 && i < field.offset + field.length) throw new IllegalArgumentException("Overlapping fields");
            used.set(field.offset, field.offset + field.length);
        }
        ids.clear();
        for (var probe : probes) unique(ids, probe.isa.id << 16 | probe.id);
    }

    private static <T> void unique(Set<T> values, T value) {
        if (!values.add(value)) throw new IllegalArgumentException("Duplicate metadata key " + value);
    }

    private static void checkName(String value) {
        if (value == null || value.isBlank() || value.indexOf('\0') >= 0) throw new IllegalArgumentException("Invalid name");
    }

    public List<Section> sections() { return MetadataCodec.encode(this); }

    public byte[] safeOutputs() {
        var out = ByteBuffer.allocate(Region.IO_OUT.size()).order(ByteOrder.LITTLE_ENDIAN);
        for (Io point : io) if (point.output) out.putInt(point.slot * 4, point.safe);
        return out.array();
    }

    static Metadata read(Firmware firmware) {
        try {
            var result = MetadataCodec.decode(firmware.sections());
            result.validate(firmware);
            return result;
        } catch (IllegalArgumentException ex) {
            throw new ImageException(ImageException.Code.INVALID_FORMAT, "Metadata " + ex.getMessage());
        }
    }

    private void validate(Firmware fw) {
        if ((!mailboxes.isEmpty() && !fw.has(MAILBOX)) || (!probes.isEmpty() && !fw.has(PROBES))) {
            throw new IllegalArgumentException("Missing header capabilities");
        }
        for (var field : fields) {
            int mirror = Firmware.requiredRetain(fw.sections(), 0);
            boolean found = false;
            for (var s : fw.sections()) {
                int offset;
                if (s.type() == RETAIN_INIT) offset = s.address() - Region.NVRAM.base;
                else if (fw.has(PERSIST_ALL) && s.type().ram()) {
                    offset = mirror;
                    mirror += s.size();
                } else continue;
                if (field.offset >= offset && field.offset + field.length <= offset + s.size()) {
                    if (field.deadband && (s.flags() & 1) == 0) {
                        throw new IllegalArgumentException("Field not eligible for deadband");
                    }
                    found = true;
                    break;
                }
            }
            if (!found) throw new IllegalArgumentException("Retained field outside declared storage");
        }
        var starts = new EnumMap<Target.Isa, BitSet>(Target.Isa.class);
        for (var p : probes) {
            var text = fw.text(p.isa);
            if (text == null || p.pc < text.address() || p.pc >= text.end()) {
                throw new IllegalArgumentException("Probe outside target TEXT");
            }
            BitSet index = starts.computeIfAbsent(p.isa, ignored -> {
                var result = new BitSet(text.size());
                byte[] code = text.bytes();
                for (int i = 0; i < code.length;) {
                    result.set(i);
                    i += p.isa == Target.Isa.RISC ? 4 : CiscInstruction.decode(text.target(), code, i).length();
                }
                return result;
            });
            if (!index.get(p.pc - text.address())) throw new IllegalArgumentException("Probe inside instruction");
        }
    }
}
