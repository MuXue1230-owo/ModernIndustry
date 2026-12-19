package io.github.muxue1230.mi.plc.c;

import io.github.muxue1230.mi.plc.ir.Scalar;

import java.util.LinkedHashMap;
import java.util.Map;

/** The MI data model is identical on all supported CPUs. Guest pointers occupy a four-byte container. */
record CType(Kind kind, int width, boolean unsigned, CType element, int count, RecordType record, boolean readOnly) {
    enum Kind { VOID, BOOL, INT, FLOAT, POINTER, ARRAY, RECORD }
    static final CType VOID = simple(Kind.VOID, 0, false), BOOL = simple(Kind.BOOL, 1, false);
    static final CType I8 = simple(Kind.INT, 1, false), U8 = simple(Kind.INT, 1, true);
    static final CType I16 = simple(Kind.INT, 2, false), U16 = simple(Kind.INT, 2, true);
    static final CType I32 = simple(Kind.INT, 4, false), U32 = simple(Kind.INT, 4, true);
    static final CType F32 = simple(Kind.FLOAT, 4, false);

    record Field(CType type, int offset) {}
    static final class RecordType {
        final String name;
        final boolean union;
        final Map<String, Field> members = new LinkedHashMap<>();
        int size, alignment = 1;
        boolean complete;

        RecordType(String name, boolean union) { this.name = name; this.union = union; }

        void add(CToken at, CType type) {
            int n = type.size(at);
            int offset = union ? 0 : align(size, type.alignment());
            if (offset > 65536 - n || members.size() >= 256) throw at.error("limit", name);
            if (members.putIfAbsent(at.text(), new Field(type, offset)) != null) throw at.error("duplicate", at.text());
            size = Math.max(size, offset + n);
            alignment = Math.max(alignment, type.alignment());
        }

        void finish(CToken at) {
            if (size == 0) throw at.error("incomplete", name);
            size = align(size, alignment);
            complete = true;
        }
    }

    static int align(int offset, int boundary) { return (offset + boundary - 1) & -boundary; }
    private static CType simple(Kind k, int n, boolean unsigned) { return new CType(k, n, unsigned, null, 0, null, false); }
    static CType aggregate(RecordType r) { return new CType(Kind.RECORD, 0, false, null, 0, r, false); }
    CType pointer() { return new CType(Kind.POINTER, 4, false, this, 0, null, false); }
    CType array(int n) { return new CType(Kind.ARRAY, 0, false, this, n, null, false); }
    CType constant() { return new CType(kind, width, unsigned, element, count, record, true); }
    CType decay() { return kind == Kind.ARRAY ? element.pointer() : this; }
    CType promote() { return integer() && width < 4 ? I32 : decay(); }
    boolean integer() { return kind == Kind.INT || kind == Kind.BOOL; }
    boolean real() { return kind == Kind.FLOAT; }
    boolean scalar() { return integer() || real() || ptr(); }
    boolean ptr() { return kind == Kind.POINTER; }
    boolean object() { return kind == Kind.RECORD || kind == Kind.ARRAY; }
    boolean matches(CType t) {
        return kind == t.kind && width == t.width && unsigned == t.unsigned && count == t.count
                && record == t.record && (element == null || element.matches(t.element));
    }

    int size(CToken at) {
        if (kind == Kind.ARRAY) {
            int stride = element.size(at);
            if (count <= 0 || count > 655360 / stride) throw at.error("size", "Array extent");
            return stride * count;
        }
        if (kind == Kind.RECORD && record.complete) return record.size;
        if (width <= 0) throw at.error("incomplete", at.text());
        return width;
    }

    int alignment() {
        return kind == Kind.RECORD ? record.alignment : kind == Kind.ARRAY ? element.alignment() : Math.max(1, width);
    }

    Scalar.Type storage() {
        return switch (kind) {
            case BOOL -> Scalar.Type.BOOL;
            case FLOAT -> Scalar.Type.REAL;
            case POINTER -> Scalar.Type.ADDRESS;
            case INT -> Scalar.Type.INT;
            default -> throw new IllegalStateException("Aggregate has no scalar slot");
        };
    }
}
