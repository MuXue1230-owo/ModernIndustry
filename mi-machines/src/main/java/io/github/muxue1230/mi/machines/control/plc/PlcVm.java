package io.github.muxue1230.mi.machines.control.plc;

import io.github.muxue1230.mi.machines.control.plc.PlcProgram.Step;
import io.github.muxue1230.mi.machines.control.plc.vm.PlcBytecode;
import io.github.muxue1230.mi.machines.control.plc.vm.PlcBytecode.FbDesc;
import io.github.muxue1230.mi.machines.control.plc.vm.PlcBytecode.SfcStep;
import io.github.muxue1230.mi.machines.control.plc.vm.PlcBytecode.SfcTrans;
import io.github.muxue1230.mi.machines.control.plc.vm.PlcBytecode.SubDesc;
import io.github.muxue1230.mi.machines.control.plc.vm.PlcCompiler;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static io.github.muxue1230.mi.machines.control.plc.vm.PlcBytecode.*;

/**
 * PLC 栈式字节码虚拟机（M5a 重写）：
 * <ul>
 *   <li>把 AST 编译为扁平 {@link PlcBytecode}，由显式 {@code pc}、值栈 {@code double[]} 与显式调用帧栈 {@link Frame} 驱动；</li>
 *   <li>在通用 I 模式下，扫描入口预扣 {@code program.cost()}，循环首轮后在 {@code LOOP_CHARGE} 扣 {@code max(1, bodyCost)}，
 *       与原 AST 解释器保持 100% 费用与语义一致；</li>
 *   <li>支持 {@code callStates} NBT 持久化，为 M5b–M5e 硬件资源、自定义子程序、后台任务挂起与 ISA 分叉奠定基础。</li>
 * </ul>
 */
public final class PlcVm {
    /** 与外界的接口：设备读写、扩展指令。 */
    public interface Io {
        /** 读设备；field 为空读主读数。没有这个设备返回 NaN。 */
        double read(String device, @Nullable String field);

        /**
         * 写设备：RUN（1 开机 / 0 停机）、OPEN（阀门开度，-1 = 自动）、RECIPE（配方序号）；
         * device 为空、field = SIGNAL 时是 PLC 自己的红石输出。
         * @return 设备是否存在
         */
        boolean write(String device, String field, double value);

        /** 扩展指令（{@code MiApi.plc()} 注册的）。 */
        default CallStatus call(String command, Map<String, Object> args, Map<String, Object> state, Map<String, Double> out) {
            out.put("ERR", 1.0);
            return CallStatus.FAILED;
        }
    }

    public enum CallStatus { DONE, PENDING, FAILED }

    /** 显式调用帧（M5c 自定义函数/功能块递归 & M5d 挂起态）。 */
    public static final class Frame {
        public int returnPc;
        public int prevBaseLocal;
        public int prevLocalTop;
        public @Nullable String prevFbInstance;
        public boolean isFb;
    }

    private static final int INITIAL_STACK = 256;
    private static final int MAX_STACK = 4096;
    private static final int MAX_FRAMES_HARD = 256;

    private final Map<String, Double> mem = new LinkedHashMap<>();
    /**
     * 强制变量（主规格 8.2）：键是变量名、数组元素（名字[下标]）或设备点（设备.字段，字段大写）。
     * 强制期间读到的都是强制值，程序写它也只会写进强制值（输出点照样把强制值送到设备）。
     */
    private final Map<String, Double> forced = new LinkedHashMap<>();
    /** 程序包 #@param 注入的只读常量（可被 PLC 界面参数覆写，不修改正文）。 */
    private final Map<String, Double> constants = new LinkedHashMap<>();
    private final Map<String, Map<String, Object>> callStates = new HashMap<>();
    private final Set<String> missing = new LinkedHashSet<>();

    private PlcProgram program = PlcProgram.EMPTY;
    private PlcBytecode bytecode = PlcBytecode.EMPTY;
    /** 声明式大数组扁平格存储（规格 §3.6.5：按格编号寻址，避免数千元素拼接字符串键）。 */
    private final Map<String, double[]> declaredArrayBuffers = new LinkedHashMap<>();

    // 显式字节码执行状态（可暂停/序列化骨架）
    private double[] stack = new double[INITIAL_STACK];
    private int sp;
    private double[] locals = new double[64];
    private int baseLocal;
    private int localTop;
    private @Nullable String currentFb;
    private final Frame[] frames = new Frame[MAX_FRAMES_HARD];
    private int fp;
    private int pc;

    private Io io;
    private double dt;
    private int instructionLimit = PlcProgram.MAX_INSTRUCTIONS;
    private int maxCallDepth = PlcHardware.RAM_1.maxCallDepth();
    private int maxRamCells = PlcHardware.RAM_1.cells();
    private int used;
    private boolean watchdog;
    private boolean indexFault;
    private boolean stackFault;

    /** 跳出执行循环的轻量内部故障信号（不带调用栈）。 */
    private static final class Fault extends RuntimeException {
        Fault() { super(null, null, false, false); }
    }

    private static final Fault WATCHDOG_FAULT = new Fault();
    private static final Fault INDEX_FAULT = new Fault();
    private static final Fault STACK_FAULT = new Fault();

    public PlcVm() {
        for (int i = 0; i < frames.length; i++) frames[i] = new Frame();
    }

    public void setInstructionLimit(int limit) {
        instructionLimit = limit;
    }

    public int instructionLimit() {
        return instructionLimit;
    }

    public void setRamLimits(int cells, int callDepth) {
        this.maxRamCells = Math.max(1, cells);
        this.maxCallDepth = Math.max(1, Math.min(MAX_FRAMES_HARD, callDepth));
    }

    public int maxCallDepth() {
        return maxCallDepth;
    }

    /** 最近一次扫描实际消耗的指令预算（供 M5b .scan_used 与双跑回归验证）。 */
    public int lastUsed() {
        return used;
    }

    /** 上次扫描是否因为 ST 循环超出指令上限被看门狗中止。 */
    public boolean watchdogTripped() {
        return watchdog;
    }

    /** 上次扫描因为数组下标越界中止。 */
    public boolean indexFault() {
        return indexFault;
    }

    /** 显式帧栈 / 值栈溢出故障（供 M5c 子程序递归使用）。 */
    public boolean stackFault() {
        return stackFault;
    }

    public PlcBytecode bytecode() {
        return bytecode;
    }

    public Map<String, Double> memory() {
        return mem;
    }

    public Map<String, Double> forced() {
        return Collections.unmodifiableMap(forced);
    }

    public void setConstants(Map<String, Double> values) {
        constants.clear();
        if (values != null) constants.putAll(values);
    }

    public Map<String, Double> constants() {
        return Collections.unmodifiableMap(constants);
    }

    /** 把名字规整成内存键：设备点的字段转大写，去掉空白。 */
    public static String forceKey(String name) {
        String n = name.strip();
        int dot = n.indexOf('.');
        if (dot > 0 && n.indexOf('[') < 0) {
            n = n.substring(0, dot) + "." + n.substring(dot + 1).strip().toUpperCase(Locale.ROOT);
        }
        return n;
    }

    public void force(String name, double value) {
        String k = forceKey(name);
        if (k.isEmpty() || Double.isNaN(value)) return;
        forced.put(k, value);
        if (mem.containsKey(k)) mem.put(k, value);
    }

    public boolean release(String name) {
        return forced.remove(forceKey(name)) != null;
    }

    public void releaseAll() {
        forced.clear();
    }

    public Set<String> missing() {
        return missing;
    }

    /** 持久化挂起中 CALL 的内部状态（$tag），避免重载存档丢失异步 CALL 上下文。 */
    public CompoundTag saveCallStates() {
        CompoundTag root = new CompoundTag();
        for (var e : callStates.entrySet()) {
            Object tag = e.getValue().get("$tag");
            if (tag instanceof CompoundTag ct && !ct.isEmpty()) {
                root.put(e.getKey(), ct.copy());
            }
        }
        return root;
    }

    public void loadCallStates(CompoundTag root) {
        callStates.clear();
        if (root == null) return;
        for (String k : root.getAllKeys()) {
            if (root.contains(k, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                Map<String, Object> st = new HashMap<>();
                st.put("$tag", root.getCompound(k).copy());
                callStates.put(k, st);
            }
        }
    }

    /** 换程序：编译字节码，保留同名变量的值，分配声明式数组缓冲区，补上初值，顺序功能图没有活动步时激活初始步。 */
    public void load(PlcProgram p) {
        program = p == null ? PlcProgram.EMPTY : p;
        bytecode = PlcCompiler.compile(program);
        if (locals.length < bytecode.localCount() + 16) {
            locals = new double[Math.max(32, bytecode.localCount() + 16)];
        }
        // 分配或保留声明式数组（长度 > ARRAY_SIZE 或显式声明）
        Map<String, double[]> nextArrays = new LinkedHashMap<>();
        for (var e : program.arrays().entrySet()) {
            double[] prev = declaredArrayBuffers.get(e.getKey());
            int sz = e.getValue().size();
            if (prev != null && prev.length == sz) nextArrays.put(e.getKey(), prev);
            else nextArrays.put(e.getKey(), new double[sz]);
        }
        declaredArrayBuffers.clear();
        declaredArrayBuffers.putAll(nextArrays);
        program.initialValues().forEach(mem::putIfAbsent);
        if (!program.steps().isEmpty() && program.steps().stream().noneMatch(s -> truth(mem.getOrDefault(s.name() + ".X", 0.0)))) {
            for (Step s : program.steps()) {
                if (s.initial()) {
                    mem.put(s.name() + ".X", 1.0);
                    mem.put(s.name() + ".T", 0.0);
                }
            }
        }
    }

    public void reset() {
        mem.clear();
        declaredArrayBuffers.clear();
        callStates.clear();
        load(program);
    }

    /** 持久化扁平数组缓冲区（大数组只写非零元素以节省 NBT 空间）。 */
    public CompoundTag saveArrays() {
        CompoundTag root = new CompoundTag();
        for (var e : declaredArrayBuffers.entrySet()) {
            double[] arr = e.getValue();
            boolean any = false;
            for (double v : arr) if (v != 0.0) { any = true; break; }
            if (!any) continue;
            CompoundTag sub = new CompoundTag();
            sub.putInt("len", arr.length);
            net.minecraft.nbt.ListTag entries = new net.minecraft.nbt.ListTag();
            for (int i = 0; i < arr.length; i++) {
                if (arr[i] != 0.0) {
                    CompoundTag cell = new CompoundTag();
                    cell.putInt("i", i);
                    cell.putDouble("v", arr[i]);
                    entries.add(cell);
                }
            }
            sub.put("nz", entries);
            root.put(e.getKey(), sub);
        }
        return root;
    }

    public void loadArrays(CompoundTag root) {
        if (root == null) return;
        for (String name : root.getAllKeys()) {
            double[] buf = declaredArrayBuffers.get(name);
            if (buf == null) continue;
            CompoundTag sub = root.getCompound(name);
            net.minecraft.nbt.ListTag entries = sub.getList("nz", net.minecraft.nbt.Tag.TAG_COMPOUND);
            for (int k = 0; k < entries.size(); k++) {
                CompoundTag cell = entries.getCompound(k);
                int idx = cell.getInt("i");
                if (idx >= 0 && idx < buf.length) buf[idx] = cell.getDouble("v");
            }
        }
    }

    /** 读取指定数组在逻辑下标 idx 处的值（供测试与调试查看）。 */
    public double readArrayValue(String name, int idx) {
        PlcProgram.ArrayDecl decl = program.arrays().get(name);
        if (decl != null) {
            int off = idx - decl.lo();
            double[] buf = declaredArrayBuffers.get(name);
            if (buf != null && off >= 0 && off < buf.length) return buf[off];
        }
        return mem.getOrDefault(name + "[" + idx + "]", 0.0);
    }

    /** 当前 RAM 占用格数（声明式数组总长 + 标量/隐式数组变量格数，不含内部 $ 辅助键）。 */
    public int usedRamCells() {
        int cells = 0;
        for (double[] buf : declaredArrayBuffers.values()) cells += buf.length;
        for (String k : mem.keySet()) {
            if (!k.contains("$")) cells++;
        }
        return Math.max(cells, program.staticRamCells());
    }

    /** 执行一次扫描。dtSeconds：距上次扫描的时间。 */
    public void scan(Io io, double dtSeconds) {
        this.io = io;
        this.dt = dtSeconds;
        missing.clear();
        forced.forEach((k, v) -> {
            if (mem.containsKey(k)) mem.put(k, v);
        });
        used = program.mainCost();
        watchdog = false;
        indexFault = false;
        stackFault = false;
        try {
            runFrom(bytecode.mainStartPc());
            sfc();
        } catch (Fault f) {
            if (f == INDEX_FAULT) indexFault = true;
            else if (f == STACK_FAULT) stackFault = true;
            else watchdog = true;
        }
        forced.forEach((k, v) -> {
            if (mem.containsKey(k)) mem.put(k, v);
        });
    }

    // ---------------- SFC 三阶段 ----------------

    private void sfc() {
        var steps = bytecode.sfcSteps();
        if (steps.isEmpty()) return;
        // 1. 用本周期开始时的状态判转移
        Set<String> leave = new LinkedHashSet<>(), enter = new LinkedHashSet<>();
        for (SfcTrans t : bytecode.sfcTransitions()) {
            if (!active(t.from()) || leave.contains(t.from())) continue;
            runFrom(t.condStartPc());
            double cond = sp > 0 ? pop() : 0.0;
            if (truth(cond)) {
                leave.add(t.from());
                enter.add(t.to());
            }
        }
        // 2. 离开的步：非保持动作（普通赋值、设备写入）复位
        for (SfcStep s : steps) {
            if (!leave.contains(s.name())) continue;
            mem.put(s.name() + ".X", 0.0);
            runFrom(s.resetStartPc());
        }
        for (String s : enter) {
            mem.put(s + ".X", 1.0);
            mem.put(s + ".T", 0.0);
        }
        // 3. 活动步计时、执行动作
        for (SfcStep s : steps) {
            if (!active(s.name())) continue;
            if (!enter.contains(s.name())) mem.merge(s.name() + ".T", dt, Double::sum);
            runFrom(s.actionStartPc());
        }
    }

    private boolean active(String step) {
        return truth(mem.getOrDefault(step + ".X", 0.0));
    }

    // ---------------- 栈式字节码执行引擎 ----------------

    private void push(double v) {
        if (sp >= stack.length) {
            if (stack.length >= MAX_STACK) throw STACK_FAULT;
            stack = Arrays.copyOf(stack, Math.min(MAX_STACK, stack.length * 2));
        }
        stack[sp++] = v;
    }

    private double pop() {
        return sp > 0 ? stack[--sp] : 0.0;
    }

    private void ensureLocals(int needed) {
        if (needed > locals.length) {
            int next = Math.max(needed, locals.length * 2);
            locals = Arrays.copyOf(locals, next);
        }
    }

    private void runFrom(int startPc) {
        sp = 0;
        fp = 0;
        baseLocal = 0;
        localTop = bytecode.localCount();
        ensureLocals(localTop + 16);
        currentFb = null;
        pc = startPc;
        byte[] ops = bytecode.ops();
        int[] a1 = bytecode.arg1();
        int[] a2 = bytecode.arg2();
        double[] nums = bytecode.numPool();
        String[] strs = bytecode.strPool();
        FbDesc[] fbs = bytecode.fbPool();
        SubDesc[] subs = bytecode.subPool();

        while (pc < ops.length) {
            byte op = ops[pc];
            int x = a1[pc];
            int y = a2[pc];
            pc++;
            switch (op) {
                case OP_NOP, OP_YIELD -> {}
                case OP_HALT -> { return; }
                case OP_PUSH_NUM -> push(nums[x]);
                case OP_POP -> pop();
                case OP_DUP -> push(sp > 0 ? stack[sp - 1] : 0.0);
                case OP_LOAD_LOCAL -> push(locals[baseLocal + x]);
                case OP_STORE_LOCAL -> locals[baseLocal + x] = pop();
                case OP_LOAD_FB_FIELD -> {
                    String key = currentFb + "." + strs[x];
                    Double pinned = forced.get(key);
                    push(pinned != null ? pinned : mem.getOrDefault(key, 0.0));
                }
                case OP_STORE_FB_FIELD -> {
                    String key = currentFb + "." + strs[x];
                    double val = pop();
                    mem.put(key, forced.getOrDefault(key, val));
                }
                case OP_LOAD_REF -> push(readRef(strs[x], y < 0 ? null : strs[y]));
                case OP_STORE_REF -> writeRef(strs[x], y < 0 ? null : strs[y], pop());
                case OP_LOAD_ARR -> push(readArr(strs[x], pop()));
                case OP_STORE_ARR -> {
                    double idx = pop();
                    double val = pop();
                    writeArr(strs[x], idx, val);
                }
                case OP_EDGE -> {
                    boolean v = truth(pop());
                    String ek = strs[y];
                    boolean prev = truth(mem.getOrDefault(ek, 0.0));
                    mem.put(ek, v ? 1.0 : 0.0);
                    push((x == 0 ? (v && !prev) : (!v && prev)) ? 1.0 : 0.0);
                }
                case OP_NOT -> push(truth(pop()) ? 0.0 : 1.0);
                case OP_NEG -> push(-pop());
                case OP_ADD -> { double b = pop(), a = pop(); push(a + b); }
                case OP_SUB -> { double b = pop(), a = pop(); push(a - b); }
                case OP_MUL -> { double b = pop(), a = pop(); push(a * b); }
                case OP_DIV -> { double b = pop(), a = pop(); push(b == 0 ? 0.0 : a / b); }
                case OP_MOD -> { double b = pop(), a = pop(); push(b == 0 ? 0.0 : a % b); }
                case OP_EQ -> { double b = pop(), a = pop(); push(Math.abs(a - b) < 1e-9 ? 1.0 : 0.0); }
                case OP_NEQ -> { double b = pop(), a = pop(); push(Math.abs(a - b) >= 1e-9 ? 1.0 : 0.0); }
                case OP_LT -> { double b = pop(), a = pop(); push(a < b ? 1.0 : 0.0); }
                case OP_GT -> { double b = pop(), a = pop(); push(a > b ? 1.0 : 0.0); }
                case OP_LE -> { double b = pop(), a = pop(); push(a <= b ? 1.0 : 0.0); }
                case OP_GE -> { double b = pop(), a = pop(); push(a >= b ? 1.0 : 0.0); }
                case OP_AND -> { double b = pop(), a = pop(); push(truth(a) && truth(b) ? 1.0 : 0.0); }
                case OP_OR -> { double b = pop(), a = pop(); push(truth(a) || truth(b) ? 1.0 : 0.0); }
                case OP_XOR -> { double b = pop(), a = pop(); push(truth(a) ^ truth(b) ? 1.0 : 0.0); }
                case OP_FN_MIN -> {
                    double m = Double.POSITIVE_INFINITY;
                    for (int i = 0; i < x; i++) m = Math.min(m, pop());
                    push(m);
                }
                case OP_FN_MAX -> {
                    double m = Double.NEGATIVE_INFINITY;
                    for (int i = 0; i < x; i++) m = Math.max(m, pop());
                    push(m);
                }
                case OP_FN_LIMIT -> {
                    // 压栈顺序: mn, mx, in -> 弹栈顺序: in, mx, mn
                    double in = pop(), mx = pop(), mn = pop();
                    push(Math.max(mn, Math.min(mx, in)));
                }
                case OP_FN_ABS -> push(Math.abs(pop()));
                case OP_FN_SQRT -> push(Math.sqrt(Math.max(0.0, pop())));
                case OP_FN_ROUND -> push(Math.round(pop()));
                case OP_FN_FLOOR -> push(Math.floor(pop()));
                case OP_FN_CEIL -> push(Math.ceil(pop()));
                case OP_TRUNC -> push((int) pop());
                case OP_FN_SCALE -> {
                    double outHi = pop(), outLo = pop(), hi = pop(), lo = pop(), in = pop();
                    double t = hi == lo ? 0.0 : (in - lo) / (hi - lo);
                    push(outLo + t * (outHi - outLo));
                }
                case OP_JMP -> pc = x;
                case OP_JZ -> { if (!truth(pop())) pc = x; }
                case OP_JNZ -> { if (truth(pop())) pc = x; }
                case OP_FIX_BY -> {
                    double v = pop();
                    push(v == 0 || Double.isNaN(v) ? 1.0 : v);
                }
                case OP_FOR_COND -> {
                    double by = pop(), to = pop(), i = pop();
                    push((by > 0 ? i <= to : i >= to) ? 1.0 : 0.0);
                }
                case OP_LOOP_CHARGE -> {
                    used += Math.max(1, x);
                    if (used > instructionLimit) throw WATCHDOG_FAULT;
                }
                case OP_ACT -> execAct(strs[x], strs[y], false, 0.0);
                case OP_ACT_VAL -> execAct(strs[x], strs[y], true, pop());
                case OP_DIRECT_IO_WRITE -> io.write(strs[x], strs[y], pop());
                case OP_CALL_ACTIVE -> {
                    boolean en = truth(pop());
                    String inst = strs[x];
                    boolean busy = truth(st(inst, "BUSY"));
                    if (!en && !busy) {
                        set(inst, "BUSY", false);
                        push(0.0);
                    } else {
                        push(1.0);
                    }
                }
                case OP_FB_EXEC -> execFb(fbs[x]);
                case OP_CALL_SUB -> {
                    SubDesc sub = subs[x];
                    used += 2 + sub.paramCount() + sub.bodyCost();
                    if (used > instructionLimit) throw WATCHDOG_FAULT;
                    if (fp >= maxCallDepth || fp >= frames.length) throw STACK_FAULT;
                    int newBase = localTop;
                    int newTop = newBase + sub.localCount();
                    if (newTop > maxRamCells) throw STACK_FAULT;
                    ensureLocals(newTop);
                    Arrays.fill(locals, newBase, newTop, 0.0);
                    Frame f = frames[fp++];
                    f.returnPc = pc;
                    f.prevBaseLocal = baseLocal;
                    f.prevLocalTop = localTop;
                    f.prevFbInstance = currentFb;
                    f.isFb = sub.isFb();
                    if (sub.isFb()) {
                        String inst = strs[y];
                        String[] inNames = sub.inputNames();
                        for (int k = inNames.length - 1; k >= 0; k--) {
                            double val = pop();
                            String key = inst + "." + inNames[k];
                            mem.put(key, forced.getOrDefault(key, val));
                        }
                        String[] initK = sub.stateInitKeys();
                        double[] initV = sub.stateInitVals();
                        for (int k = 0; k < initK.length; k++) {
                            mem.putIfAbsent(inst + "." + initK[k], initV[k]);
                        }
                        currentFb = inst;
                    } else {
                        for (int k = sub.paramCount(); k >= 1; k--) {
                            locals[newBase + k] = pop();
                        }
                        currentFb = null;
                    }
                    baseLocal = newBase;
                    localTop = newTop;
                    pc = sub.entryPc();
                }
                case OP_RET -> {
                    if (fp <= 0) return;
                    Frame f = frames[--fp];
                    double retVal = f.isFb ? 0.0 : locals[baseLocal];
                    baseLocal = f.prevBaseLocal;
                    localTop = f.prevLocalTop;
                    currentFb = f.prevFbInstance;
                    pc = f.returnPc;
                    if (!f.isFb) push(retVal);
                }
                default -> {}
            }
        }
    }

    // ---------------- 读写变量与数组 ----------------

    private double readArr(String name, double rawIdx) {
        double d = Math.rint(rawIdx);
        PlcProgram.ArrayDecl decl = program.arrays().get(name);
        int lo = decl != null ? decl.lo() : 0;
        int hi = decl != null ? decl.hi() : PlcProgram.ARRAY_SIZE - 1;
        if (Double.isNaN(d) || d < lo || d > hi) throw INDEX_FAULT;
        int idx = (int) d;
        String k = name + "[" + idx + "]";
        Double f = forced.get(k);
        if (f != null) return f;
        // 大数组走扁平 double[] 避免数千条字符串键污染 mem；≤64 格且无声明的小数组仍保持 mem 同步兼容旧单测
        if (decl != null && decl.size() > PlcProgram.ARRAY_SIZE) {
            double[] buf = declaredArrayBuffers.get(name);
            return buf != null ? buf[idx - lo] : 0.0;
        }
        return mem.getOrDefault(k, 0.0);
    }

    private void writeArr(String name, double rawIdx, double v) {
        double d = Math.rint(rawIdx);
        PlcProgram.ArrayDecl decl = program.arrays().get(name);
        int lo = decl != null ? decl.lo() : 0;
        int hi = decl != null ? decl.hi() : PlcProgram.ARRAY_SIZE - 1;
        if (Double.isNaN(d) || d < lo || d > hi) throw INDEX_FAULT;
        int idx = (int) d;
        String k = name + "[" + idx + "]";
        double val = forced.getOrDefault(k, v);
        if (decl != null && decl.size() > PlcProgram.ARRAY_SIZE) {
            double[] buf = declaredArrayBuffers.get(name);
            if (buf != null) buf[idx - lo] = val;
            return;
        }
        mem.put(k, val);
    }

    private static String refKey(String name, @Nullable String field) {
        return field == null ? name : name + "." + field;
    }

    private static boolean isDeviceField(String f) {
        return f.equals("RUN") || f.equals("OPEN") || f.equals("RECIPE");
    }

    private double readRef(String name, @Nullable String field) {
        String key = refKey(name, field);
        Double pinned = forced.get(key);
        if (pinned != null) return pinned;
        if (field == null && constants.containsKey(name)) return constants.get(name);
        Double m = mem.get(key);
        if (m != null) return m;
        if (program.written().contains(name)) {
            if (field == null) {
                for (String f : new String[]{"Q", "OUT", "Q1", "CV"}) {
                    Double v = mem.get(name + "." + f);
                    if (v != null) return v;
                }
            }
            return 0.0;
        }
        double v = io.read(name, field);
        if (Double.isNaN(v)) {
            missing.add(name);
            return 0.0;
        }
        return v;
    }

    private void writeRef(String name, @Nullable String field, double v) {
        String key = refKey(name, field);
        Double f = forced.get(key);
        if (f != null) v = f;
        if (field == null && constants.containsKey(name)) return;
        if (field == null || program.written().contains(name) && !isDeviceField(field)) {
            mem.put(key, v);
            return;
        }
        if (!io.write(name, field, v)) missing.add(name);
    }

    private void execAct(String verb, String target, boolean hasVal, double val) {
        boolean ok = switch (verb) {
            case "START" -> io.write(target, "RUN", 1);
            case "STOP" -> io.write(target, "RUN", 0);
            case "VALVE" -> io.write(target, "OPEN", hasVal ? val : 0);
            case "RECIPE" -> io.write(target, "RECIPE", hasVal ? val : 0);
            case "SIGNAL" -> io.write("", "SIGNAL", hasVal ? val : 0);
            default -> true;
        };
        if (!ok && !target.isEmpty()) missing.add(target);
    }

    static boolean truth(double v) {
        return v != 0 && !Double.isNaN(v);
    }

    // ---------------- 内置功能块与 CALL ----------------

    private double st(String inst, String k) {
        return mem.getOrDefault(inst + "." + k, 0.0);
    }

    private void set(String inst, String k, double v) {
        mem.put(inst + "." + k, v);
    }

    private void set(String inst, String k, boolean v) {
        mem.put(inst + "." + k, v ? 1.0 : 0.0);
    }

    private void execFb(FbDesc f) {
        int n = f.argNames().length;
        Map<String, Double> dyn = n == 0 ? Map.of() : new LinkedHashMap<>(n * 2);
        double[] popped = new double[n];
        for (int idx = n - 1; idx >= 0; idx--) popped[idx] = pop();
        for (int idx = 0; idx < n; idx++) dyn.put(f.argNames()[idx], popped[idx]);
        Boolean power = f.hasPowerFlow() ? truth(pop()) : null;

        String i = f.instance();
        String p = f.primaryArg();
        switch (f.type()) {
            case "TON" -> {
                boolean x = fbIn(dyn, "IN", power, p);
                double pt = dyn.getOrDefault("PT", 0.0);
                double et = x ? Math.min(pt, st(i, "ET") + dt) : 0;
                set(i, "ET", et);
                set(i, "Q", x && et >= pt);
            }
            case "TOF" -> {
                boolean x = fbIn(dyn, "IN", power, p);
                double pt = dyn.getOrDefault("PT", 0.0);
                if (x) {
                    set(i, "ET", 0);
                    set(i, "Q", true);
                } else if (truth(st(i, "Q"))) {
                    double et = Math.min(pt, st(i, "ET") + dt);
                    set(i, "ET", et);
                    set(i, "Q", et < pt);
                }
            }
            case "TP" -> {
                boolean x = fbIn(dyn, "IN", power, p);
                double pt = dyn.getOrDefault("PT", 0.0);
                boolean prev = truth(st(i, "$IN"));
                set(i, "$IN", x);
                if (truth(st(i, "Q"))) {
                    double et = Math.min(pt, st(i, "ET") + dt);
                    set(i, "ET", et);
                    if (et >= pt) set(i, "Q", false);
                } else if (x && !prev) {
                    set(i, "Q", pt > 0);
                    set(i, "ET", 0);
                } else if (!x) {
                    set(i, "ET", 0);
                }
            }
            case "CTU" -> {
                boolean cu = fbIn(dyn, "CU", power, p);
                boolean edge = cu && !truth(st(i, "$CU"));
                set(i, "$CU", cu);
                double cv = st(i, "CV");
                if (truth(dyn.getOrDefault("R", 0.0))) cv = 0;
                else if (edge) cv++;
                set(i, "CV", cv);
                set(i, "Q", cv >= dyn.getOrDefault("PV", 0.0));
            }
            case "CTD" -> {
                boolean cd = fbIn(dyn, "CD", power, p);
                boolean edge = cd && !truth(st(i, "$CD"));
                set(i, "$CD", cd);
                double cv = st(i, "CV");
                if (truth(dyn.getOrDefault("LD", 0.0))) cv = dyn.getOrDefault("PV", 0.0);
                else if (edge) cv--;
                set(i, "CV", cv);
                set(i, "Q", cv <= 0);
            }
            case "CTUD" -> {
                boolean cu = fbIn(dyn, "CU", power, p);
                boolean cd = truth(dyn.getOrDefault("CD", 0.0));
                boolean up = cu && !truth(st(i, "$CU"));
                boolean down = cd && !truth(st(i, "$CD"));
                set(i, "$CU", cu);
                set(i, "$CD", cd);
                double cv = st(i, "CV");
                if (truth(dyn.getOrDefault("R", 0.0))) cv = 0;
                else if (truth(dyn.getOrDefault("LD", 0.0))) cv = dyn.getOrDefault("PV", 0.0);
                else cv += (up ? 1 : 0) - (down ? 1 : 0);
                set(i, "CV", cv);
                set(i, "QU", cv >= dyn.getOrDefault("PV", 0.0));
                set(i, "QD", cv <= 0);
            }
            case "R_TRIG", "F_TRIG" -> {
                boolean clk = fbIn(dyn, "CLK", power, p);
                boolean prev = truth(st(i, "$CLK"));
                set(i, "$CLK", clk);
                set(i, "Q", f.type().equals("R_TRIG") ? clk && !prev : !clk && prev);
            }
            case "SR" -> {
                boolean q = fbIn(dyn, "S1", power, p) || (truth(st(i, "Q1")) && !truth(dyn.getOrDefault("R", 0.0)));
                set(i, "Q1", q);
                set(i, "Q", q);
            }
            case "RS" -> {
                boolean q = !truth(dyn.getOrDefault("R1", 0.0)) && (fbIn(dyn, "S", power, p) || truth(st(i, "Q1")));
                set(i, "Q1", q);
                set(i, "Q", q);
            }
            case "PID" -> pid(dyn, i, power == null ? truth(dyn.getOrDefault("EN", 1.0)) : power);
            case "ALARM" -> {
                boolean x = fbIn(dyn, "IN", power, p);
                boolean rising = x && !truth(st(i, "ACT"));
                set(i, "ACT", x);
                if (rising) {
                    set(i, "Q", true);
                    set(i, "$ACK", false);
                }
                if (truth(dyn.getOrDefault("ACK", 0.0)) && truth(st(i, "Q"))) set(i, "$ACK", true);
                if (!x && truth(st(i, "$ACK"))) set(i, "Q", false);
                set(i, "UNACK", truth(st(i, "Q")) && !truth(st(i, "$ACK")));
            }
            case "RAMP" -> {
                boolean en = power == null ? truth(dyn.getOrDefault("EN", 1.0)) : power;
                double target = dyn.getOrDefault("IN", 0.0);
                double rate = Math.abs(dyn.getOrDefault("RATE", 1.0));
                double out = st(i, "OUT");
                if (en) out = out < target ? Math.min(target, out + rate * dt) : Math.max(target, out - rate * dt);
                set(i, "OUT", out);
                set(i, "Q", Math.abs(out - target) < 1e-9);
            }
            case "AVG" -> {
                boolean en = power == null ? truth(dyn.getOrDefault("EN", 1.0)) : power;
                double x = dyn.getOrDefault("IN", 0.0);
                double t = Math.max(dt, dyn.getOrDefault("T", 1.0));
                double out = mem.containsKey(i + ".OUT") ? st(i, "OUT") : x;
                if (en) out += (x - out) * Math.min(1, dt / t);
                set(i, "OUT", out);
            }
            case "CALL" -> {
                Map<String, Object> state = callStates.computeIfAbsent(i, k -> new HashMap<>());
                Map<String, Object> args = new LinkedHashMap<>();
                for (var e : f.strArgs().entrySet()) {
                    if (!e.getKey().equals("CMD")) args.put(e.getKey(), e.getValue());
                }
                args.putAll(dyn);
                Map<String, Double> out = new LinkedHashMap<>();
                String cmd = f.strArgs().getOrDefault("CMD", "");
                CallStatus status = io.call(cmd, args, state, out);
                set(i, "BUSY", status == CallStatus.PENDING);
                if (status == CallStatus.PENDING) {
                    set(i, "DONE", false);
                    return;
                }
                state.clear();
                out.forEach((k, v) -> set(i, k, v));
                set(i, "DONE", status == CallStatus.DONE);
                set(i, "ERR", status == CallStatus.FAILED);
                set(i, "Q", status == CallStatus.DONE);
            }
            default -> {}
        }
    }

    private static boolean fbIn(Map<String, Double> dyn, String name, @Nullable Boolean power, String primary) {
        if (name.equals(primary) && power != null) return power;
        return truth(dyn.getOrDefault(name, 0.0));
    }

    private void pid(Map<String, Double> dyn, String i, boolean en) {
        double pv = dyn.getOrDefault("PV", 0.0), sp = dyn.getOrDefault("SP", 0.0);
        double lo = dyn.getOrDefault("MIN", 0.0), hi = dyn.getOrDefault("MAX", 100.0);
        double e = truth(dyn.getOrDefault("REVERSE", 0.0)) ? pv - sp : sp - pv;
        set(i, "E", e);
        if (!en) {
            set(i, "$I", 0);
            set(i, "$E", e);
            set(i, "OUT", lo);
            return;
        }
        double kp = dyn.getOrDefault("KP", 1.0), ki = dyn.getOrDefault("KI", 0.0), kd = dyn.getOrDefault("KD", 0.0);
        double integ = Math.max(lo, Math.min(hi, st(i, "$I") + ki * e * dt));
        double deriv = dt > 0 && mem.containsKey(i + ".$E") ? (e - st(i, "$E")) / dt : 0;
        set(i, "$I", integ);
        set(i, "$E", e);
        set(i, "OUT", Math.max(lo, Math.min(hi, kp * e + integ + kd * deriv)));
    }
}
