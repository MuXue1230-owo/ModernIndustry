package io.github.muxue1230.mi.machines.control.plc.vm;

import io.github.muxue1230.mi.machines.control.plc.PlcHardware;

import java.util.List;
import java.util.Map;

/**
 * PLC 栈式字节码（M5a）：由 {@link PlcCompiler} 从 {@link io.github.muxue1230.mi.machines.control.plc.PlcProgram} 编译生成，
 * 为后续硬件容量计费（M5b）、显式帧栈子程序（M5c）、协作式后台任务挂起（M5d）和 RISC/CISC 降级（M5e）奠定统一底座。
 */
public final class PlcBytecode {
    // ---- 栈与常量 ----
    public static final byte OP_NOP = 0;
    public static final byte OP_PUSH_NUM = 1;      // a = numPool idx
    public static final byte OP_POP = 2;
    public static final byte OP_DUP = 3;

    // ---- 局部变量槽（帧内临时槽，不污染 mem）----
    public static final byte OP_LOAD_LOCAL = 4;    // a = local slot
    public static final byte OP_STORE_LOCAL = 5;   // a = local slot

    // ---- 全局内存 / 设备点 / 数组 ----
    public static final byte OP_LOAD_REF = 6;      // a = name strIdx, b = field strIdx (-1 = null)
    public static final byte OP_STORE_REF = 7;     // a = name strIdx, b = field strIdx (-1 = null)
    public static final byte OP_LOAD_ARR = 8;      // a = name strIdx (pops index)
    public static final byte OP_STORE_ARR = 9;     // a = name strIdx (pops value, then index)
    public static final byte OP_EDGE = 10;         // a = 0(P)/1(N), b = edgeKey strIdx

    // ---- 一元与二元运算（全部非短路，保证沿触点与缺失设备收集与旧 VM 100% 一致）----
    public static final byte OP_NOT = 11;
    public static final byte OP_NEG = 12;
    public static final byte OP_ADD = 13;
    public static final byte OP_SUB = 14;
    public static final byte OP_MUL = 15;
    public static final byte OP_DIV = 16;
    public static final byte OP_MOD = 17;
    public static final byte OP_EQ = 18;
    public static final byte OP_NEQ = 19;
    public static final byte OP_LT = 20;
    public static final byte OP_GT = 21;
    public static final byte OP_LE = 22;
    public static final byte OP_GE = 23;
    public static final byte OP_AND = 24;
    public static final byte OP_OR = 25;
    public static final byte OP_XOR = 26;

    // ---- 内建函数 ----
    public static final byte OP_FN_MIN = 27;       // a = argc
    public static final byte OP_FN_MAX = 28;       // a = argc
    public static final byte OP_FN_LIMIT = 29;
    public static final byte OP_FN_ABS = 30;
    public static final byte OP_FN_SQRT = 31;
    public static final byte OP_FN_ROUND = 32;
    public static final byte OP_FN_FLOOR = 33;
    public static final byte OP_FN_CEIL = 34;
    public static final byte OP_FN_SCALE = 35;

    // ---- 控制流、循环计费与子程序预留 ----
    public static final byte OP_JMP = 36;          // a = target pc
    public static final byte OP_JZ = 37;           // a = target pc (pops cond)
    public static final byte OP_JNZ = 38;          // a = target pc (pops cond)
    public static final byte OP_FIX_BY = 39;       // replaces top 0/NaN with 1.0
    public static final byte OP_FOR_COND = 40;     // pops by, to, i -> pushes (by>0 ? i<=to : i>=to)
    public static final byte OP_LOOP_CHARGE = 41;  // a = bodyCost (回跳计费点 + M5d 协作暂停点)
    public static final byte OP_YIELD = 42;        // M5d 显式让出点（M5a 周期任务为空操作）
    public static final byte OP_CALL_SUB = 43;     // M5c 子程序调用预留
    public static final byte OP_RET = 44;          // M5c 子程序返回预留

    // ---- 设备动作、功能块与 CALL ----
    public static final byte OP_ACT = 45;          // a = verb strIdx, b = target strIdx (flags in top/separate? use OP_ACT_VAL for with-value)
    public static final byte OP_ACT_VAL = 46;      // a = verb strIdx, b = target strIdx (pops value)
    public static final byte OP_CALL_ACTIVE = 47;  // a = instance strIdx (pops en; if !en && !busy sets BUSY=0 pushes 0, else pushes 1)
    public static final byte OP_FB_EXEC = 48;      // a = fbPool idx
    public static final byte OP_DIRECT_IO_WRITE = 49; // a = target strIdx, b = field strIdx (pops value; SFC 离开步直接写设备)
    public static final byte OP_TRUNC = 50;        // (double)(int) top
    public static final byte OP_LOAD_FB_FIELD = 51;  // a = fieldUpper strIdx (M5c 读当前 FB 实例字段)
    public static final byte OP_STORE_FB_FIELD = 52; // a = fieldUpper strIdx (M5c 写当前 FB 实例字段)
    public static final byte OP_TASK_CTRL = 53;      // a = 0(START)/1(STOP), b = taskIdx (M5d 启停后台任务)
    public static final byte OP_ARR_SUM = 54;        // a = arrName strIdx (M5e 数组块求和，最多 256 格)
    public static final byte OP_ARR_FIND = 55;       // a = arrName strIdx (M5e 数组块查找)
    public static final byte OP_ARR_COPY = 56;       // a = dstArr strIdx, b = srcArr strIdx (M5e 数组块复制)
    public static final byte OP_ISA_CHARGE = 57;     // a = 0.1 周期单位的 ISA 计费（仅 RISC/CISC 发射）

    public static final byte OP_HALT = 58;

    /** 编译后的内置功能块 / CALL 描述符。 */
    public record FbDesc(
            String instance,
            String type,
            String primaryArg,
            boolean hasPowerFlow,
            String[] argNames,
            Map<String, String> strArgs
    ) {}

    /** 编译后的自定义 FUNCTION / FUNCTION_BLOCK 子程序描述符（M5c）。 */
    public record SubDesc(
            String name,
            boolean isFb,
            int entryPc,
            int paramCount,
            int localCount,
            String[] inputNames,
            String[] stateInitKeys,
            double[] stateInitVals,
            int bodyCost
    ) {}

    /** 编译后的 SFC 步信息：离开步复位子程序 + 活动步动作子程序。 */
    public record SfcStep(String name, boolean initial, int resetStartPc, int actionStartPc) {}

    /** 编译后的 SFC 转移信息：条件求值子程序（栈顶留结果）。 */
    public record SfcTrans(String from, String to, int condStartPc) {}

    /** 编译后的跨扫描后台任务描述符（M5d）。 */
    public record TaskDesc(
            String name,
            boolean continuous,
            int triggerStartPc,
            int bodyStartPc,
            int localCount,
            int timeoutScans
    ) {}

    public static final PlcBytecode EMPTY = new PlcBytecode(
            PlcHardware.Isa.GENERIC, 0,
            new byte[]{OP_HALT}, new int[]{0}, new int[]{0},
            new double[0], new String[0], new FbDesc[0], new SubDesc[0], new TaskDesc[0],
            0, 0, List.of(), List.of());

    private final PlcHardware.Isa isa;
    private final int romInstructions;
    private final byte[] ops;
    private final int[] arg1;
    private final int[] arg2;
    private final double[] numPool;
    private final String[] strPool;
    private final FbDesc[] fbPool;
    private final SubDesc[] subPool;
    private final TaskDesc[] taskPool;
    private final int mainStartPc;
    private final int localCount;
    private final List<SfcStep> sfcSteps;
    private final List<SfcTrans> sfcTransitions;

    public PlcBytecode(PlcHardware.Isa isa, int romInstructions, byte[] ops, int[] arg1, int[] arg2, double[] numPool, String[] strPool, FbDesc[] fbPool,
                       SubDesc[] subPool, TaskDesc[] taskPool, int mainStartPc, int localCount, List<SfcStep> sfcSteps, List<SfcTrans> sfcTransitions) {
        this.isa = isa == null ? PlcHardware.Isa.GENERIC : isa;
        this.romInstructions = romInstructions;
        this.ops = ops;
        this.arg1 = arg1;
        this.arg2 = arg2;
        this.numPool = numPool;
        this.strPool = strPool;
        this.fbPool = fbPool;
        this.subPool = subPool;
        this.taskPool = taskPool;
        this.mainStartPc = mainStartPc;
        this.localCount = localCount;
        this.sfcSteps = List.copyOf(sfcSteps);
        this.sfcTransitions = List.copyOf(sfcTransitions);
    }

    public PlcHardware.Isa isa() { return isa; }
    /** 针对当前架构落地后的 ROM 指令条数（通用 I 等于 program.cost()）。 */
    public int romInstructions() { return romInstructions; }
    public byte[] ops() { return ops; }
    public int[] arg1() { return arg1; }
    public int[] arg2() { return arg2; }
    public double[] numPool() { return numPool; }
    public String[] strPool() { return strPool; }
    public FbDesc[] fbPool() { return fbPool; }
    public SubDesc[] subPool() { return subPool; }
    public TaskDesc[] taskPool() { return taskPool; }
    public int mainStartPc() { return mainStartPc; }
    public int localCount() { return localCount; }
    public List<SfcStep> sfcSteps() { return sfcSteps; }
    public List<SfcTrans> sfcTransitions() { return sfcTransitions; }
    public int instructionCount() { return ops.length; }
}
