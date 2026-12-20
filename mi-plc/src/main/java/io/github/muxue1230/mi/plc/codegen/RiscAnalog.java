package io.github.muxue1230.mi.plc.codegen;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.link.Assembler;
import io.github.muxue1230.mi.plc.link.ObjectFile;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

import static io.github.muxue1230.mi.plc.codegen.SoftFloat.Op.*;

/** 放不进 Mask ROM 的 RISC 模拟量功能块。仅链接程序调用的入口，所有浮点计算完成后才写实例。 */
public final class RiscAnalog {
    public enum Block {
        PID, RAMP, AVG, SCALE;

        public String symbol() { return "mi_" + name().toLowerCase(Locale.ROOT); }
    }

    public record Library(ObjectFile object, Set<SoftFloat.Op> required) {
        public Library { required = Set.copyOf(required); }
    }

    private final Target target;
    private final int scanTicks;
    private final StringBuilder source = new StringBuilder();
    private final Set<SoftFloat.Op> required = EnumSet.noneOf(SoftFloat.Op.class);
    private int next;

    private RiscAnalog(Target target, int scanTicks) {
        this.target = target;
        this.scanTicks = scanTicks;
    }

    public static Library build(Target target, Set<Block> blocks) {
        return build(target, blocks, 0);
    }

    static Library build(Target target, Set<Block> blocks, int scanTicks) {
        if (target.isa() != Target.Isa.RISC || blocks.isEmpty() || scanTicks < 0 || scanTicks > 20)
            throw new IllegalArgumentException("RISC FB selection");
        var library = new RiscAnalog(target, scanTicks);
        for (var block : EnumSet.copyOf(blocks)) library.emitBlock(block);
        return new Library(Assembler.assemble(target, "analog.mrasm", library.source.toString()), library.required);
    }

    private void emit(String line) { source.append(line).append('\n'); }
    private void load(int reg, int slot) { emit("LDR R" + reg + ", [R4, #" + slot * 4 + "]"); }
    private void store(int slot, int reg) { emit("STR R" + reg + ", [R4, #" + slot * 4 + "]"); }
    private void mov(int dest, int src) { if (dest != src) emit("MOV R" + dest + ", R" + src); }
    private void literal(int dest, float value) { emit("MOV R" + dest + ", #" + Float.floatToRawIntBits(value)); }
    private void math(SoftFloat.Op operation) { emit(RiscFloat.instruction(target, operation, required)); }

    private void emitBlock(Block block) {
        emit(".global " + block.symbol());
        emit(block.symbol() + ":");
        emit("PUSH {R4, R5, R6, R7, R8, R9, R10, R11, LR}");
        mov(4, 0);
        if (block != Block.SCALE && scanTicks > 0) {
            // Native scan periods are immutable. Match FunctionBlocks' binary32
            // multiply exactly. The standalone ABI still reads DT_MS at runtime.
            literal(5, scanTicks * 50 * 0.001f);
        } else if (block != Block.SCALE) {
            emit("MOV R0, #0xf004");
            emit("LDR R0, [R0]");
            math(I2F);
            literal(1, 0.001f);
            math(FMUL);
            mov(5, 0);
        }
        switch (block) {
            case PID -> pid();
            case RAMP -> ramp();
            case AVG -> average();
            case SCALE -> scale();
        }
        store(1, 0);
        emit("POP {R4, R5, R6, R7, R8, R9, R10, R11, PC}");
    }

    private void finite(int reg) {
        emit("MOV R0, R" + reg + ", LSL #1");
        emit("MOV R0, R0, LSR #24");
        emit("CMP R0, #255, R1");
        emit("SVC.EQ #242");
    }

    private void absolute(int reg) {
        emit("MOV R" + reg + ", R" + reg + ", LSL #1");
        emit("MOV R" + reg + ", R" + reg + ", LSR #1");
    }

    private void compare(int a, int b) {
        mov(0, a);
        mov(1, b);
        math(FCMP);
    }

    /** min 与 max 在正负零相等时分别取负零、正零。 */
    private void bound(int value, int limit, boolean lower) {
        int id = next++;
        compare(value, limit);
        emit("BEQ bound_eq_" + id);
        emit("MOV." + (lower ? "MI" : "PL") + " R" + value + ", R" + limit);
        emit("B bound_end_" + id);
        emit("bound_eq_" + id + ": MOV.S R0, R" + limit);
        emit("MOV." + (lower ? "PL" : "MI") + " R" + value + ", R" + limit);
        emit("bound_end_" + id + ":");
    }

    private void enabled() {
        load(0, 0);
        emit("MOV.S R0, R0");
        emit("MOV.NE R0, #1");
    }

    /** R5 为 dt 秒数，R6 为误差，R7 为积分，R8 为微分，R9 为结果，R10/R11 为上下限。 */
    private void pid() {
        load(10, 4);
        load(11, 5);
        finite(10);
        finite(11);
        load(2, 9);
        emit("MOV.S R2, R2");
        load(0, 3);
        load(1, 2);
        emit("MOV.NE R2, R0");
        emit("MOV.NE R0, R1");
        emit("MOV.NE R1, R2");
        math(FSUB);
        mov(6, 0);
        enabled();
        emit("BEQ pid_disabled");
        load(0, 7);
        mov(1, 6);
        math(FMUL);
        mov(1, 5);
        math(FMUL);
        mov(1, 0);
        load(0, 11);
        math(FADD);
        mov(7, 0);
        bound(7, 11, false);
        bound(7, 10, true);

        literal(8, 0);
        load(0, 13);
        emit("MOV.S R0, R0");
        emit("BEQ pid_sum");
        mov(0, 6);
        load(1, 12);
        if (!target.fpu()) {
            // The error is already finite, and DT_MS is positive. Equal bit
            // patterns give +0 for their difference and for the derivative.
            emit("BL mi_cmp32");
            emit("MOV.S R0, R0");
            emit("BEQ pid_sum");
            mov(0, 6);
            load(1, 12);
        }
        math(FSUB);
        mov(1, 5);
        math(FDIV);
        mov(8, 0);
        emit("pid_sum:");
        load(0, 6);
        mov(1, 6);
        math(FMUL);
        mov(1, 7);
        math(FADD);
        mov(9, 0);
        load(0, 8);
        if (!target.fpu()) {
            // A zero derivative cannot change a finite nonzero sum. Check KD
            // even when skipping the multiply. Keep the normal path for ±0.
            emit("MOV.S R1, R8, LSL #1");
            emit("BNE pid_term");
            emit("MOV.S R1, R9, LSL #1");
            emit("BEQ pid_term");
            mov(1, 0);
            finite(1);
            emit("B pid_bound");
            emit("pid_term:");
        }
        mov(1, 8);
        math(FMUL);
        mov(1, 0);
        mov(0, 9);
        math(FADD);
        mov(9, 0);
        if (!target.fpu()) emit("pid_bound:");
        bound(9, 11, false);
        bound(9, 10, true);
        emit("B pid_publish");
        emit("pid_disabled:");
        literal(7, 0);
        mov(9, 10);
        emit("pid_publish:");
        store(10, 6);
        store(11, 7);
        store(12, 6);
        emit("MOV R0, #1");
        store(13, 0);
        store(14, 9);
        enabled();
    }

    private void ramp() {
        load(6, 2);
        load(7, 4);
        load(0, 3);
        absolute(0);
        mov(1, 5);
        math(FMUL);
        mov(8, 0);
        enabled();
        emit("BEQ ramp_check");
        compare(7, 6);
        mov(0, 7);
        mov(1, 8);
        emit("BMI ramp_up");
        math(FSUB);
        mov(7, 0);
        bound(7, 6, true);
        emit("B ramp_check");
        emit("ramp_up:");
        math(FADD);
        mov(7, 0);
        bound(7, 6, false);
        emit("ramp_check:");
        mov(0, 7);
        mov(1, 6);
        math(FSUB);
        absolute(0);
        literal(1, 1e-9f);
        math(FCMP);
        emit("MOV R0, #0");
        emit("MOV.MI R0, #1");
        store(4, 7);
    }

    private void average() {
        load(6, 2);
        finite(6);
        load(7, 3);
        bound(7, 5, true);
        load(0, 5);
        emit("MOV.S R0, R0");
        load(8, 4);
        emit("MOV.EQ R8, R6");
        finite(8);
        enabled();
        emit("BEQ avg_publish");
        // T 取 max(dt, T)，因此 dt / T 在 0..1 之间。
        mov(0, 5);
        mov(1, 7);
        math(FDIV);
        mov(7, 0);
        mov(0, 6);
        mov(1, 8);
        math(FSUB);
        mov(1, 7);
        math(FMUL);
        mov(1, 0);
        mov(0, 8);
        math(FADD);
        mov(8, 0);
        emit("avg_publish:");
        store(4, 8);
        emit("MOV R0, #1");
        store(5, 0);
        enabled();
    }

    private void scale() {
        load(6, 2);
        load(7, 3);
        literal(8, 0);
        compare(7, 6);
        emit("BEQ scale_output");
        load(0, 0);
        mov(1, 6);
        math(FSUB);
        mov(8, 0);
        mov(0, 7);
        mov(1, 6);
        math(FSUB);
        mov(1, 0);
        mov(0, 8);
        math(FDIV);
        mov(8, 0);
        emit("scale_output:");
        load(7, 4);
        load(0, 5);
        mov(1, 7);
        math(FSUB);
        mov(1, 8);
        math(FMUL);
        mov(1, 0);
        mov(0, 7);
        math(FADD);
        store(6, 0);
        emit("MOV R0, #1");
    }
}
