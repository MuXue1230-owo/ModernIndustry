package io.github.muxue1230.mi.plc.cpu;

/** 普通非对齐罚时已计入 data。五项互斥。 */
public record Cycles(long fetch, long execute, long data, long waitCycles, long extension) {
    public long total() { return fetch + execute + data + waitCycles + extension; }
}
