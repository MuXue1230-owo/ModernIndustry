package io.github.muxue1230.mi.plc.runtime;

import java.util.Objects;

/** TON、TOF、TP 的公共参考语义。时间单位为逻辑毫秒，调用方为每个 FB 实例保存一个状态。 */
public record TimerBlock(Kind kind, boolean input, boolean output, int elapsedMs, long lastScan) {
    public enum Kind { TON, TOF, TP }

    public TimerBlock {
        Objects.requireNonNull(kind);
        if (elapsedMs < 0 || lastScan < -1) throw new IllegalArgumentException("Invalid timer state");
    }

    public static TimerBlock reset(Kind kind) {
        return new TimerBlock(kind, false, false, 0, -1);
    }

    /** 重复调用仍处理输入边沿和复位，但只有第一次调用能消费本次扫描的 DT。 */
    public TimerBlock update(long scan, int dtMs, boolean in, int presetMs) {
        if (scan < 0 || scan < lastScan || dtMs < 0 || presetMs < 0) {
            throw new IllegalArgumentException("Invalid scan or timer duration");
        }
        int next = (int) Math.min(presetMs, (long) elapsedMs + (scan == lastScan ? 0 : dtMs));
        return switch (kind) {
            case TON -> new TimerBlock(kind, in, in && next >= presetMs, in ? next : 0, scan);
            case TOF -> {
                if (in) yield new TimerBlock(kind, true, true, 0, scan);
                yield new TimerBlock(kind, false, output && next < presetMs, output ? next : elapsedMs, scan);
            }
            case TP -> {
                if (output) yield new TimerBlock(kind, in, next < presetMs, next, scan);
                if (in && !input) yield new TimerBlock(kind, true, presetMs > 0, 0, scan);
                yield new TimerBlock(kind, in, false, in ? elapsedMs : 0, scan);
            }
        };
    }
}
