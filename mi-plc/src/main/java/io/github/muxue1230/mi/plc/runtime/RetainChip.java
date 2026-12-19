package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.image.Metadata.Field;

import java.util.*;

/** Contents that travel with one physical chip. The running CPU only sees a shadow in its memory bus. */
public final class RetainChip {
    public enum Kind { EEPROM, FRAM }
    public static final int PAGE = 16, ENDURANCE = 1_000_000, MAX_BYTES = 8192;
    public static final int MAX_RECORD = 384 * 1024;
    private static final int VERSION = 1;
    private final Kind kind;
    private final byte[] data;
    private final int[] writes;
    private String image = "";
    private int base, length;
    private List<Field> fields = List.of();
    private int peak;

    public RetainChip(Kind kind, int capacity) {
        if (capacity < 1024 || capacity > MAX_BYTES || Integer.bitCount(capacity) != 1)
            throw new IllegalArgumentException("Invalid NVRAM capacity");
        this.kind = Objects.requireNonNull(kind);
        data = new byte[capacity];
        writes = new int[kind == Kind.EEPROM ? capacity / PAGE : 0];
    }

    public Kind kind() { return kind; }
    public int capacity() { return data.length; }
    public int remaining() { return ENDURANCE - peak; }
    public boolean warning() { return remaining() <= ENDURANCE / 10; }
    public boolean readOnly() { return remaining() == 0; }
    public int writes(int page) { return writes[page]; }
    public byte[] contents() { return data.clone(); }
    String image() { return image; }
    int base() { return base; }
    int length() { return length; }
    List<Field> fields() { return fields; }

    /** Count each physical page at most once per flush, even if several fields on it changed. */
    boolean apply(String identity, int offset, byte[] candidate, int size, List<Field> directory) {
        if (readOnly()) throw new IllegalStateException("FAULT_NVRAM_WORN");
        boolean changed = !image.equals(identity) || base != offset || length != size || !fields.equals(directory);
        for (int at = 0; at < size; at += PAGE) {
            int end = Math.min(size, at + PAGE);
            if (Arrays.equals(data, at, end, candidate, offset + at, offset + end)) continue;
            System.arraycopy(candidate, offset + at, data, at, end - at);
            if (kind == Kind.EEPROM) peak = Math.max(peak, ++writes[at / PAGE]);
            changed = true;
        }
        image = identity;
        base = offset;
        length = size;
        fields = List.copyOf(directory);
        return changed;
    }

    public byte[] save() {
        var out = new Binary.Writer(MAX_RECORD - 8);
        out.u8(VERSION);
        out.u8(kind.ordinal());
        out.u16(data.length);
        out.u16(base);
        out.u16(length);
        out.string(image);
        out.raw(data);
        for (int count : writes) out.i32(count);
        out.u16(fields.size());
        for (var f : fields) {
            out.string(f.name());
            out.string(f.type());
            out.u16(f.offset());
            out.u16(f.length());
            out.i32(f.version());
            out.bool(f.deadband());
        }
        return Binary.checked(out.finish());
    }

    public static RetainChip load(Kind kind, int capacity, byte[] raw) {
        var chip = new RetainChip(kind, capacity);
        if (raw.length == 0) return chip;
        var in = Binary.verify(raw, MAX_RECORD);
        if (in.u8() != VERSION || in.choice(Kind.values()) != kind || in.u16() != capacity)
            throw new IllegalArgumentException("NVRAM chip mismatch");
        chip.base = in.u16();
        chip.length = in.u16();
        chip.image = in.string();
        if (chip.base % 1024 != 0 || chip.base + capacity > MAX_BYTES || chip.length > capacity
                || (!chip.image.isEmpty() && !chip.image.matches("[a-f0-9]{64}")))
            throw new IllegalArgumentException("Invalid NVRAM extent");
        System.arraycopy(in.raw(capacity), 0, chip.data, 0, capacity);
        for (int i = 0; i < chip.writes.length; i++) {
            int count = in.i32();
            if (count < 0 || count > ENDURANCE) throw new IllegalArgumentException("Invalid EEPROM wear");
            chip.peak = Math.max(chip.peak, chip.writes[i] = count);
        }
        int size = in.u16();
        if (size > capacity) throw new IllegalArgumentException("Invalid NVRAM directory");
        var fields = new ArrayList<Field>();
        var used = new BitSet(MAX_BYTES);
        var names = new HashSet<String>();
        for (int i = 0; i < size; i++) {
            var field = new Field(in.name(), in.name(), in.u16(), in.u16(), in.i32(), in.bool());
            int overlap = used.nextSetBit(field.offset());
            if (field.offset() + field.length() <= chip.base || field.offset() >= chip.base + chip.length
                    || overlap >= 0 && overlap < field.offset() + field.length() || !names.add(field.name()))
                throw new IllegalArgumentException("Invalid NVRAM field");
            used.set(field.offset(), field.offset() + field.length());
            fields.add(field);
        }
        chip.fields = List.copyOf(fields);
        in.end();
        return chip;
    }
}
