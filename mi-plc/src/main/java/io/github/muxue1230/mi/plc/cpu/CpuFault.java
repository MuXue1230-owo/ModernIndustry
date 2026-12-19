package io.github.muxue1230.mi.plc.cpu;

/** 确定性的停机原因。pc 是指令起点，address 保留进位前后的完整地址。 */
public record CpuFault(Code code, int pc, long address, int detail) {
    public enum Code {
        FAULT_WATCHDOG, FAULT_SEGFAULT, FAULT_OVERHEAT, FAULT_NVRAM_WORN,
        FAULT_WORKER_TIMEOUT, FAULT_WORKER_OVERLOAD, FAULT_ILLEGAL_INSTRUCTION,
        FAULT_DIVIDE_BY_ZERO, FAULT_STACK_OVERFLOW, FAULT_CALL_DEPTH,
        FAULT_CAPABILITY, FAULT_TRAP, FAULT_NON_FINITE, FAULT_CONVERSION,
        FAULT_CANCELLED, FAULT_INDEX
    }

    static final class Stop extends RuntimeException {
        final Code code;
        final long address;
        final int detail;

        Stop(Code code, long address, int detail) {
            super(code.name(), null, false, false);
            this.code = code;
            this.address = address;
            this.detail = detail;
        }

        Stop(Code code) { this(code, -1, 0); }
    }
}
