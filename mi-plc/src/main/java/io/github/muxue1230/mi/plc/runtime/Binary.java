package io.github.muxue1230.mi.plc.runtime;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Little-endian, length-bounded records shared by firmware descriptors and scan snapshots. */
public final class Binary {
    private Binary() {}

    public static String digest(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** CRC covers the complete versioned payload, excluding the checksum itself. */
    public static byte[] checked(byte[] body) {
        return finishChecked(ByteBuffer.allocate(body.length + 4).put(body));
    }

    /** Finish a privately owned, exactly sized record with space for its checksum. */
    static byte[] finishChecked(ByteBuffer record) {
        if (record.remaining() != 4 || record.arrayOffset() != 0 || record.limit() != record.array().length)
            throw new IllegalArgumentException("Invalid checksum position");
        var crc = new java.util.zip.CRC32C();
        crc.update(record.array(), 0, record.position());
        return record.order(ByteOrder.LITTLE_ENDIAN).putInt((int) crc.getValue()).array();
    }

    public static Reader verify(byte[] bytes, int max) {
        if (bytes.length < 4 || bytes.length > max) throw new IllegalArgumentException("Invalid record length");
        int n = bytes.length - 4;
        var crc = new java.util.zip.CRC32C();
        crc.update(bytes, 0, n);
        if ((int) crc.getValue() != ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(n)) {
            throw new IllegalArgumentException("Record CRC mismatch");
        }
        return new Reader(ByteBuffer.wrap(bytes, 0, n).slice());
    }

    public static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final int limit;
        public Writer(int limit) { this.limit = limit; }
        private void require(int n) {
            if (n > limit - out.size()) throw new IllegalArgumentException("Binary record too large");
        }
        public void u8(int n) {
            if (n != (n & 255)) throw new IllegalArgumentException("Invalid u8");
            require(1);
            out.write(n);
        }
        public void bool(boolean b) { u8(b ? 1 : 0); }
        public void u16(int n) {
            if (n != (n & 65535)) throw new IllegalArgumentException("Invalid u16");
            require(2);
            out.write(n);
            out.write(n >>> 8);
        }
        public void i32(int n) { u16(n & 65535); u16(n >>> 16); }
        public void i64(long n) { i32((int) n); i32((int) (n >>> 32)); }
        public void raw(byte[] data) { require(data.length); out.writeBytes(data); }
        public void blob(byte[] data) { i32(data.length); raw(data); }
        public void string(String s) {
            byte[] data = s.getBytes(StandardCharsets.UTF_8);
            u16(data.length);
            raw(data);
        }
        public byte[] finish() { return out.toByteArray(); }
    }

    public static final class Reader {
        private final ByteBuffer in;
        private Reader(ByteBuffer data) { in = data.order(ByteOrder.LITTLE_ENDIAN); }
        ByteBuffer remainder() { return in; }
        public Reader(byte[] bytes, int limit) {
            if (bytes.length > limit) throw new IllegalArgumentException("Binary record too large");
            in = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        }
        private void require(int n) {
            if (n < 0 || n > in.remaining()) throw new IllegalArgumentException("Truncated binary record");
        }
        public int u8() { require(1); return in.get() & 255; }
        public boolean bool() {
            int n = u8();
            if (n > 1) throw new IllegalArgumentException("Invalid flag");
            return n != 0;
        }
        public int u16() { require(2); return in.getShort() & 65535; }
        public int i32() { require(4); return in.getInt(); }
        public long i64() { require(8); return in.getLong(); }
        public byte[] raw(int length) {
            require(length);
            byte[] data = new byte[length];
            in.get(data);
            return data;
        }
        public byte[] blob(int max) {
            int n = i32();
            if (n > max) throw new IllegalArgumentException("Invalid blob length");
            return raw(n);
        }
        public String string() {
            try {
                return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw(u16()))).toString();
            } catch (CharacterCodingException ex) {
                throw new IllegalArgumentException("Malformed UTF-8", ex);
            }
        }
        public String name() {
            String s = string();
            if (s.isBlank() || s.indexOf('\0') >= 0) throw new IllegalArgumentException("Invalid name");
            return s;
        }
        public <E> E choice(E[] choices) {
            int n = u8();
            if (n >= choices.length) throw new IllegalArgumentException("Invalid enum");
            return choices[n];
        }
        public void end() {
            if (in.hasRemaining()) throw new IllegalArgumentException("Trailing bytes");
        }
    }
}
