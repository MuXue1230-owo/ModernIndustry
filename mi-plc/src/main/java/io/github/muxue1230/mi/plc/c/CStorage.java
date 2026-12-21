package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.image.Metadata;
import io.github.muxue1230.mi.plc.ir.IoCatalog;
import io.github.muxue1230.mi.plc.ir.MiIr;
import io.github.muxue1230.mi.plc.ir.MiIr.Initial;
import io.github.muxue1230.mi.plc.ir.MiIr.Routine;
import io.github.muxue1230.mi.plc.ir.MiIr.Slot;
import io.github.muxue1230.mi.plc.ir.MiIr.Space;
import io.github.muxue1230.mi.plc.ir.MiIr.Value;
import io.github.muxue1230.mi.plc.ir.Scalar;

import java.util.*;

import static io.github.muxue1230.mi.plc.c.CType.*;

/** One allocation per object. Interior pointers retain the guest address, never a JVM reference. */
final class CStorage {
    record ObjectRef(CType type, Slot base, Value pointer) {
        static ObjectRef direct(CType type, Space space, int offset) {
            return new ObjectRef(type, slot(type, space, offset), null);
        }
        ObjectRef at(CType member, int delta) {
            return direct(member, base.space(), base.offset() + delta);
        }
    }

    private final IoCatalog catalog;
    private final Map<String, Slot> symbols = new LinkedHashMap<>();
    private final Map<String, MiIr.Array> arrays = new LinkedHashMap<>();
    private final Map<String, Metadata.Io> inputs = new LinkedHashMap<>(), outputs = new LinkedHashMap<>();
    private final List<Metadata.Field> fields = new ArrayList<>();
    private final List<Initial> initial = new ArrayList<>();
    private final List<MiIr.Command> commands = new ArrayList<>();
    private final Map<String, Integer> mailboxes = new LinkedHashMap<>();
    private final Map<String, ObjectRef> strings = new HashMap<>();
    private final Map<RecordType, String> recordLayouts = new IdentityHashMap<>();
    private int ram, nvram, debugObjects;

    CStorage(IoCatalog catalog) { this.catalog = catalog; }

    static Slot slot(CType type, Space space, int offset) {
        if (type.object()) return new Slot(space, offset, Scalar.Type.BOOL, 1);
        return new Slot(space, offset, type.storage(), type.width(), type.unsigned());
    }

    MiIr program(int ticks, List<Routine> routines) {
        var points = new ArrayList<>(inputs.values());
        points.addAll(outputs.values());
        var boxes = new ArrayList<Metadata.Mailbox>();
        mailboxes.forEach((name, id) -> boxes.add(new Metadata.Mailbox(name, id)));
        return new MiIr(ticks, routines, List.of(), commands, symbols, arrays, initial,
                align(ram, 4), align(nvram, 4), new Metadata(points, boxes, fields, List.of()), List.of());
    }

    // Like an ST CALL instance, the descriptor and its reply must outlive a yield.
    // Each call site owns its storage, even when two calls share a command id.
    MiIr.Command mailbox(CToken at, String name, Map<String, String> literals, List<String> parameters,
                         ObjectRef result) {
        var descriptor = allocate(at, null, I32.array(7), false);
        int id = mailboxes.computeIfAbsent(name, key -> mailboxes.size() + 1);
        var in = new LinkedHashMap<String, Slot>();
        for (String key : parameters) in.put(key, allocate(at, null, I32, false).base());
        var out = new LinkedHashMap<String, Slot>();
        result.type().record().members.forEach((key, field) ->
                out.put(key.toUpperCase(Locale.ROOT), result.at(field.type(), field.offset()).base()));
        var call = new MiIr.Command("__mi_call_" + commands.size(), name, id, descriptor.base().offset(), literals, in, out);
        commands.add(call);
        return call;
    }

    ObjectRef allocate(CToken at, String name, CType type, boolean retained) {
        int length = type.size(at);
        int start = align(retained ? nvram : ram, type.alignment());
        ObjectRef ref;
        if (retained) {
            if (length > Region.NVRAM.size() - start) throw at.error("retain_capacity", name);
            nvram = start + length;
            String layout = layout(type);
            fields.add(new Metadata.Field(name, layout, start, length, 1, type.real()));
            ref = ObjectRef.direct(type, Space.RETAIN, Region.NVRAM.base + start);
        } else {
            int low = Region.LOW_RAM.size();
            if (start + length > low - 2048) start = Math.max(low, start);
            if (length > low + Region.EXT_RAM.size() - start) throw at.error("ram_capacity", name);
            ram = start + length;
            int bank = start < low ? Region.LOW_RAM.base : Region.EXT_RAM.base - low;
            ref = ObjectRef.direct(type, Space.RAM, bank + start);
        }
        if (name != null) publish(at, name, ref);
        return ref;
    }

    private String layout(CType type) {
        if (type.real()) return "REAL";
        if (type.integer()) return (type.unsigned() ? "U" : "") + type.kind() + type.width() * 8;
        if (type.ptr()) return "POINTER";
        if (type.kind() == Kind.ARRAY) return "C_" + CHeaders.digest(type.count() + ":" + layout(type.element()));
        String cached = recordLayouts.get(type.record());
        if (cached != null) return cached;
        StringBuilder key = new StringBuilder(type.record().union ? "union" : "struct");
        type.record().members.forEach((name, f) -> key.append('|').append(name).append('@')
                .append(f.offset()).append(':').append(layout(f.type())));
        String description = "C_" + CHeaders.digest(key.toString());
        recordLayouts.put(type.record(), description);
        return description;
    }

    private void publish(CToken at, String name, ObjectRef ref) {
        if (++debugObjects > 4096 || symbols.size() + arrays.size() >= 2048 || name.length() > 200)
            throw at.error("limit", "Debug symbols");
        CType t = ref.type();
        if (t.scalar()) symbols.put(name, ref.base());
        else if (t.kind() == Kind.ARRAY && t.element().scalar()) {
            arrays.put(name, new MiIr.Array(ref.at(t.element(), 0).base(), 0, t.count()));
        } else if (t.kind() == Kind.RECORD) {
            t.record().members.forEach((field, member) ->
                    publish(at, name + "." + field, ref.at(member.type(), member.offset())));
        }
    }

    ObjectRef string(CSyntax.Text text) {
        return strings.computeIfAbsent(text.content(), s -> {
            var ref = allocate(text.at(), null, U8.constant().array(s.length() + 1), false);
            for (int i = 0; i < s.length(); i++) {
                if (s.charAt(i) > 255) throw text.at().error("character", s);
                initialize(ref.at(U8, i), s.charAt(i));
            }
            return ref;
        });
    }

    void initialize(ObjectRef ref, int bits) { initial.add(new Initial(ref.base(), bits)); }

    Metadata.Io io(CToken at, String name, boolean write, boolean validity) {
        int dot = name.indexOf('.');
        if (dot == 0 || dot == name.length() - 1 || name.isBlank() || name.contains("$") ||
                name.length() > 200 || name.indexOf('\0') >= 0) throw at.error("point", name);
        String label = dot < 0 ? name : name.substring(0, dot);
        String field = dot < 0 ? "" : name.substring(dot + 1);
        String key = IoCatalog.key(label, field);
        var point = catalog.resolve(label, field);
        if (point == null) throw at.error("unknown_io", key);
        if (write && !point.write()) throw at.error("read_only", key);
        if (!write && !point.read()) throw at.error("write_only", key);
        if (validity) {
            // The host samples ordinary descriptors. A validity-only test still needs a snapshot slot.
            io(at, name, false, false);
            point = catalog.resolve(key, "$VALID");
            key = IoCatalog.key(key, "$VALID");
        }
        var table = write ? outputs : inputs;
        var entry = table.get(key);
        if (entry == null) {
            if (table.size() >= 512) throw at.error("io_capacity", key);
            entry = point.map(key, write, table.size());
            table.put(key, entry);
        }
        return entry;
    }
}
