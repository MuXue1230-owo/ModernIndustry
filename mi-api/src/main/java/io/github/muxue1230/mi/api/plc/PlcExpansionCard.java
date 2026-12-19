package io.github.muxue1230.mi.api.plc;

import org.jetbrains.annotations.ApiStatus;

import java.util.BitSet;
import java.util.List;
import java.util.Objects;

/**
 * 单张 PLC 扩展卡的寄存器声明，所有偏移相对 1 KiB 插槽窗口。
 * 主机在扫描边界交换值及 IRQ，声明中不含访问世界的回调。
 */
@ApiStatus.Experimental
public record PlcExpansionCard(String id, List<Register> registers) {
    public static final int WINDOW_BYTES = 1024;

    public enum Access { READ, WRITE, READ_WRITE, W1C }

    /** width 以字节计，waitCycles 为每次成功访问额外消耗的逻辑周期。 */
    public record Register(int offset, int width, int resetValue, int waitCycles, Access access) {
        public Register {
            Objects.requireNonNull(access);
            if ((width != 1 && width != 2 && width != 4) || offset < 0 || offset > WINDOW_BYTES - width
                    || offset % width != 0 || waitCycles < 0 || (resetValue & ~mask(width)) != 0) {
                throw new IllegalArgumentException("Invalid expansion register at " + offset);
            }
        }

        private static int mask(int width) { return -1 >>> (32 - width * 8); }
        public boolean fits(int value) { return (value & ~mask(width)) == 0; }
    }

    public PlcExpansionCard {
        if (id.isBlank() || id.length() > 256) throw new IllegalArgumentException("Invalid card id");
        registers = List.copyOf(registers);
        BitSet occupied = new BitSet(WINDOW_BYTES);
        for (Register reg : registers) {
            int end = reg.offset + reg.width;
            int bit = occupied.nextSetBit(reg.offset);
            if (bit >= 0 && bit < end) throw new IllegalArgumentException("Overlapping register at " + bit);
            occupied.set(reg.offset, end);
        }
    }
}
