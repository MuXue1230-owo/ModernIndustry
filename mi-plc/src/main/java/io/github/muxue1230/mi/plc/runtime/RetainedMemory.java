package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Loader;
import io.github.muxue1230.mi.plc.image.Metadata.Field;
import io.github.muxue1230.mi.plc.image.Section;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

import static io.github.muxue1230.mi.plc.bus.Region.NVRAM;

/** CPU-visible shadow and the independently committed contents of the installed nonvolatile chips. */
public final class RetainedMemory {
    public static final int CHECK_TICKS = 20;
    private record Range(int offset, int address, int length) {}
    private record Bank(RetainChip chip, int base, int length, List<Field> fields) {}

    private final String image;
    private final List<Bank> banks = new ArrayList<>();
    private final List<Range> ranges = new ArrayList<>();
    private final byte[] committed;
    private final List<Field> deadband;
    private final BitSet changed = new BitSet(4);

    public RetainedMemory(Loader.Boot boot, String identity, List<RetainChip> chips) {
        this(identity, boot.metadata().fields(), initial(boot), chips);
        if (!boot.hardware().nvram().equals(chips.stream().map(RetainChip::capacity).toList()))
            throw new IllegalArgumentException("NVRAM geometry mismatch");
        var firmware = boot.firmware();
        int mirror = explicit(firmware);
        for (var section : firmware.sections()) {
            if (section.type() == Section.Type.RETAIN_INIT) {
                ranges.add(new Range(section.address() - NVRAM.base, section.address(), section.size()));
            } else if (firmware.has(Firmware.PERSIST_ALL) && section.type().ram()) {
                ranges.add(new Range(mirror, section.address(), section.size()));
                mirror += section.size();
            }
        }
        if (committed.length > 0) boot.bus().initialize(NVRAM.base, committed);
        for (var r : ranges) {
            if (r.address < NVRAM.base || r.address >= NVRAM.end)
                boot.bus().initialize(r.address, Arrays.copyOfRange(committed, r.offset, r.offset + r.length));
        }
    }

    private static byte[] initial(Loader.Boot boot) {
        int size = boot.firmware().retainBytes();
        return size == 0 ? new byte[0] : boot.bus().snapshot(NVRAM.base, size);
    }

    private static int explicit(Firmware firmware) {
        int offset = 0;
        for (var s : firmware.sections()) {
            if (s.type() == Section.Type.RETAIN_INIT) offset = Math.max(offset, s.end() - NVRAM.base);
        }
        return offset;
    }

    RetainedMemory(String identity, List<Field> fields, byte[] initial, List<RetainChip> chips) {
        image = identity;
        committed = initial.clone();
        int base = 0;
        if (chips.size() > 4) throw new IllegalArgumentException("Too many NVRAM chips");
        for (var chip : chips) {
            if (chip.readOnly()) throw new IllegalStateException("FAULT_NVRAM_WORN");
            int offset = base, length = Math.clamp(initial.length - offset, 0, chip.capacity());
            var directory = fields.stream().filter(f -> f.offset() < offset + length
                    && f.offset() + f.length() > offset).toList();
            banks.add(new Bank(chip, base, length, directory));
            base += chip.capacity();
        }
        if (base < initial.length || base > NVRAM.size()) throw new IllegalArgumentException("NVRAM layout");
        deadband = fields.stream().filter(Field::deadband).filter(f -> banks.stream().anyMatch(b ->
                b.chip.kind() == RetainChip.Kind.EEPROM && f.offset() >= b.base && f.offset() < b.base + b.length)).toList();
        restore(initial, fields);
    }

    private record Piece(RetainChip chip, Field field, byte[] bytes) {}

    private void restore(byte[] initial, List<Field> requested) {
        var pieces = new HashMap<String, List<Piece>>();
        for (var bank : banks) {
            var chip = bank.chip;
            byte[] bytes = chip.contents();
            if (chip.image().equals(image) && chip.base() == bank.base && chip.length() == bank.length)
                System.arraycopy(bytes, 0, committed, bank.base, bank.length);
            for (var field : chip.fields()) {
                pieces.computeIfAbsent(field.name(), k -> new ArrayList<>()).add(new Piece(chip, field, bytes));
            }
        }
        for (var field : requested) {
            int filled = 0;
            var old = pieces.getOrDefault(field.name(), List.of());
            // A retained instance spanning multiple chips migrates only as a whole.
            for (var piece : old) {
                var first = old.getFirst();
                if (!field.compatible(piece.field) || !piece.field.equals(first.field)
                        || !piece.chip.image().equals(first.chip.image())) {
                    filled = -1;
                    break;
                }
                int from = Math.max(piece.chip.base(), piece.field.offset());
                int to = Math.min(piece.chip.base() + piece.chip.length(), piece.field.offset() + field.length());
                if (from - piece.field.offset() != filled) {
                    filled = -1;
                    break;
                }
                System.arraycopy(piece.bytes, from - piece.chip.base(), committed, field.offset() + filled, to - from);
                filled += to - from;
            }
            if (filled != field.length()) System.arraycopy(initial, field.offset(), committed, field.offset(), field.length());
        }
    }

    public byte[] committed() { return committed.clone(); }
    public boolean readOnly() { return banks.stream().anyMatch(b -> b.chip.readOnly()); }
    public boolean warning() { return banks.stream().anyMatch(b -> b.chip.warning()); }

    /** Call on each successful scan for FRAM and every 20 powered ticks for EEPROM. */
    public BitSet commit(MemoryBus bus, boolean scan, boolean check) {
        return commit(bus, scan, check, true);
    }

    /** Initial programming of a migrated declaration must not silently round a small REAL change to zero. */
    public BitSet program(MemoryBus bus) {
        return commit(bus, true, true, false);
    }

    private BitSet commit(MemoryBus bus, boolean scan, boolean check, boolean sampling) {
        if (committed.length == 0) return new BitSet();
        byte[] live = committed.clone();
        for (var r : ranges) System.arraycopy(bus.snapshot(r.address, r.length), 0, live, r.offset, r.length);
        return commit(live, scan, check, sampling);
    }

    BitSet commit(byte[] live, boolean scan, boolean check) {
        return commit(live, scan, check, true);
    }

    private BitSet commit(byte[] live, boolean scan, boolean check, boolean sampling) {
        if (live.length != committed.length) throw new IllegalArgumentException("NVRAM shadow size");
        if (readOnly()) throw new IllegalStateException("FAULT_NVRAM_WORN");
        changed.clear();
        byte[] next = live.clone();
        if (sampling && check && !deadband.isEmpty()) {
            var prior = ByteBuffer.wrap(committed).order(ByteOrder.LITTLE_ENDIAN);
            var sample = ByteBuffer.wrap(live).order(ByteOrder.LITTLE_ENDIAN);
            for (var field : deadband) {
                int at = field.offset();
                double delta = Math.abs((double) sample.getFloat(at) - prior.getFloat(at));
                if (!(delta > 0.001f)) System.arraycopy(committed, at, next, at, 4);
            }
        }
        for (int i = 0; i < banks.size(); i++) {
            var b = banks.get(i);
            if (b.length == 0 || !(b.chip.kind() == RetainChip.Kind.FRAM ? scan : check)) continue;
            if (b.chip.apply(image, b.base, next, b.length, b.fields)) changed.set(i);
            System.arraycopy(next, b.base, committed, b.base, b.length);
        }
        return (BitSet) changed.clone();
    }
}
