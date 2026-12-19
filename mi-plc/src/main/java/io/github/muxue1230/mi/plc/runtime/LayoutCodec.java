package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.frontend.SourceInfo.Span;
import io.github.muxue1230.mi.plc.image.ImageException;
import io.github.muxue1230.mi.plc.image.Mirm;
import io.github.muxue1230.mi.plc.image.Section;
import io.github.muxue1230.mi.plc.ir.MiIr.*;
import io.github.muxue1230.mi.plc.ir.Scalar.Type;
import io.github.muxue1230.mi.plc.runtime.Binary.Reader;
import io.github.muxue1230.mi.plc.runtime.Binary.Writer;
import io.github.muxue1230.mi.plc.runtime.ProgramLayout.Gate;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static io.github.muxue1230.mi.plc.runtime.ProgramLayout.invalid;

/** MIAB v2 adds an optional device contract. V1 images retain their original bytes. All counts are u16. No AST, expressions, source text or world permissions. */
final class LayoutCodec {
    private static final int MAGIC = 0x4241494d;
    private static final int VERSION = 2;
    private LayoutCodec() {}

    record Entry(Target.Isa isa, ProgramLayout layout) {}

    static boolean directory(Section s) {
        return s.type() == Section.Type.RODATA && s.size() >= 4 && new Reader(s.bytes(), Mirm.MAX_BYTES).i32() == MAGIC;
    }

    private static void slot(Writer w, Slot s) {
        w.i32(s.offset());
        // Existing BOOL/word records keep their exact bytes. C subwords have an explicit width marker.
        int width = s.bytes() == 4 ? 32 : s.type() == Type.INT ? (s.bytes() == 2 ? 72 : 64) : 0;
        w.u8(s.type().ordinal() | (s.space() == Space.RETAIN ? 16 : 0) | width | (s.unsigned() ? 128 : 0));
    }

    private static Slot slot(Reader r) {
        int offset = r.i32(), tag = r.u8();
        Type type = Type.values()[tag & 7];
        int width = switch (tag & 0x68) {
            case 0 -> type == Type.BOOL ? 1 : -1;
            case 32 -> 4;
            case 64 -> type == Type.INT ? 1 : -1;
            case 72 -> type == Type.INT ? 2 : -1;
            default -> -1;
        };
        boolean unsigned = (tag & 128) != 0;
        if (width < 0 || (unsigned && type != Type.INT)) throw invalid("Slot type");
        return new Slot((tag & 16) == 0 ? Space.RAM : Space.RETAIN, offset, type, width, unsigned);
    }

    private static <T> void write(Writer w, Map<String, T> map, Consumer<T> writer) {
        w.u16(map.size());
        map.forEach((key, value) -> { w.string(key); writer.accept(value); });
    }

    private static <T> Map<String, T> read(Reader r, Supplier<T> reader) {
        Map<String, T> map = new LinkedHashMap<>();
        for (int i = r.u16(); i > 0; i--) {
            if (map.put(r.name(), reader.get()) != null) throw invalid("Duplicate name");
        }
        return map;
    }

    static byte[] encode(Target.Isa isa, ProgramLayout layout) {
        var w = new Writer(Mirm.MAX_BYTES);
        w.i32(MAGIC);
        var contract = layout.contract();
        boolean includeContract = !contract.equals(ProgramLayout.Contract.EMPTY);
        w.u16(includeContract ? VERSION : 1);
        w.u8(isa.id);
        w.u8(layout.scanTicks());
        w.i32(layout.programBytes());
        write(w, layout.symbols(), s -> slot(w, s));
        write(w, layout.arrays(), a -> {
            slot(w, a.first());
            w.i32(a.lower());
            w.i32(a.count());
        });
        write(w, layout.entries(), w::i32);
        w.u16(layout.gates().size());
        for (var gate : layout.gates()) {
            w.i32(gate.pc());
            w.u8(gate.reason().ordinal());
            w.string(gate.at().source());
            w.u16(gate.at().line());
            w.u16(gate.at().column());
            w.u16(gate.at().endColumn());
        }
        w.u16(layout.tasks().size());
        for (Task t : layout.tasks()) {
            w.string(t.name());
            w.bool(t.continuous());
            w.i32(t.timeout());
            w.bool(t.trigger() != null);
        }
        w.u16(layout.commands().size());
        for (Command c : layout.commands()) {
            w.string(c.instance());
            w.string(c.name());
            w.u16(c.id());
            w.i32(c.address());
            write(w, c.strings(), w::string);
            write(w, c.inputs(), s -> slot(w, s));
            write(w, c.outputs(), s -> slot(w, s));
        }
        write(w, layout.libraries(), digest -> w.raw(HexFormat.of().parseHex(digest)));
        if (includeContract) {
            w.string(contract.target());
            write(w, contract.bindings(), w::string);
            w.string(contract.license());
        }
        return w.finish();
    }

    private static Slot status(Map<String, Slot> symbols, String field) {
        var result = symbols.get(field);
        if (result == null) throw invalid(field);
        return result;
    }

    static Entry decode(byte[] payload) {
        try {
            var r = new Reader(payload, Mirm.MAX_BYTES);
            if (r.i32() != MAGIC) throw invalid("Signature");
            int version = r.u16();
            if (version < 1 || version > VERSION) throw invalid("Version");
            var isa = Target.Isa.fromId(r.u8());
            int period = r.u8(), bytes = r.i32();
            var symbols = read(r, () -> slot(r));
            var arrays = read(r, () -> new Array(slot(r), r.i32(), r.i32()));
            var entries = read(r, r::i32);
            List<Gate> gates = new ArrayList<>();
            for (int i = r.u16(); i > 0; i--) gates.add(new Gate(r.i32(), r.choice(Reason.values()),
                    new Span(r.string(), r.u16(), r.u16(), r.u16())));
            List<Task> tasks = new ArrayList<>();
            for (int i = r.u16(); i > 0; i--) {
                String n = r.name();
                tasks.add(new Task(n, "task:" + n, r.bool(), r.i32(), r.bool() ? status(symbols, n + ".$TRIGGER") : null,
                        status(symbols, n + ".$CONTROL"), status(symbols, n + ".BUSY"), status(symbols, n + ".DONE"),
                        status(symbols, n + ".SCANS"), status(symbols, n + ".FAULT")));
            }
            List<Command> commands = new ArrayList<>();
            for (int i = r.u16(); i > 0; i--) {
                commands.add(new Command(r.name(), r.name(), r.u16(), r.i32(), read(r, r::string),
                        read(r, () -> slot(r)), read(r, () -> slot(r))));
            }
            Map<String, String> external = read(r, () -> HexFormat.of().formatHex(r.raw(32)));
            var contract = version == 1 ? ProgramLayout.Contract.EMPTY :
                    new ProgramLayout.Contract(r.string(), read(r, r::name), r.string());
            r.end();
            return new Entry(isa, new ProgramLayout(period, bytes, symbols, arrays, tasks, commands, entries, gates,
                    external, contract));
        } catch (ImageException ex) {
            throw ex;
        } catch (IllegalArgumentException ex) {
            throw invalid(ex.getMessage());
        }
    }
}
