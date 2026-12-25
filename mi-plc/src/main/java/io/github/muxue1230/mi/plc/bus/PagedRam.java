package io.github.muxue1230.mi.plc.bus;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.BitSet;

/**
 * Additional SRAM is zero-filled on demand. Forking at a scan boundary copies
 * at most 256 pointers. Neither owner can modify a shared directory or page.
 * The two legacy banks stay dense for the existing low-memory fast paths.
 */
final class PagedRam {
    static final int PAGE = 4096;
    static final int BASE = MemoryLayout.LINEAR + MemoryLayout.LEGACY_RAM;
    private static final int GROUP = 256;
    private static final byte[] ZERO = new byte[PAGE];
    private final int pages;
    private final byte[][][] directory;
    private final BitSet privateGroups = new BitSet(), privatePages = new BitSet();

    PagedRam(int bytes) {
        pages = Math.ceilDiv(bytes, PAGE);
        directory = new byte[Math.ceilDiv(pages, GROUP)][][];
    }

    void share(PagedRam source) {
        System.arraycopy(source.directory, 0, directory, 0, directory.length);
        source.privateGroups.clear();
        source.privatePages.clear();
        privateGroups.clear();
        privatePages.clear();
    }

    byte[] page(int address, boolean writing) {
        int index = (address - BASE) >>> 12;
        int group = index / GROUP, slot = index % GROUP;
        var table = directory[group];
        if (!writing) return table == null || table[slot] == null ? ZERO : table[slot];
        if (!privateGroups.get(group)) {
            directory[group] = table = table == null ? new byte[GROUP][] : table.clone();
            privateGroups.set(group);
        }
        if (!privatePages.get(index)) {
            table[slot] = table[slot] == null ? new byte[PAGE] : table[slot].clone();
            privatePages.set(index);
        }
        return table[slot];
    }

    int save(ByteBuffer out) {
        int size = Integer.BYTES;
        int countAt = out == null ? 0 : out.position();
        if (out != null) out.putInt(0);
        for (int group = 0; group < directory.length; group++) {
            var table = directory[group];
            if (table == null) continue;
            for (int slot = 0; slot < GROUP; slot++) {
                byte[] data = table[slot];
                if (data == null || Arrays.equals(data, ZERO)) continue;
                if (out != null) out.putInt(group * GROUP + slot).put(data);
                size += Integer.BYTES + PAGE;
            }
        }
        if (out != null) out.putInt(countAt, (size - 4) / (4 + PAGE));
        return size;
    }

    void restore(ByteBuffer in) {
        int count = in.getInt();
        if (count < 0 || count > pages || count > in.remaining() / (4 + PAGE))
            throw new IllegalArgumentException("Invalid SRAM page count");
        Arrays.fill(directory, null);
        privateGroups.clear();
        privatePages.clear();
        int previous = -1;
        for (int i = 0; i < count; i++) {
            int index = in.getInt();
            if (index <= previous || index >= pages) throw new IllegalArgumentException("Invalid SRAM page");
            in.get(page(BASE + index * PAGE, true));
            previous = index;
        }
    }
}
