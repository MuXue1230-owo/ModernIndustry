package io.github.muxue1230.mi.machines.control.plc.vm;

import io.github.muxue1230.mi.machines.control.plc.PlcCpuProfiles;
import io.github.muxue1230.mi.machines.control.plc.PlcHardware;
import io.github.muxue1230.mi.machines.control.plc.PlcProgram;
import io.github.muxue1230.mi.plc.frontend.ParsedProgram.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.muxue1230.mi.machines.control.plc.vm.PlcBytecode.*;

/**
 * 将 {@link PlcProgram}（LD / FBD / ST / SFC 混合 AST）编译为 {@link PlcBytecode}。
 * <p>严格遵守 M5a 语义与费用保真红线：
 * <ul>
 *   <li>二元 {@code AND}/{@code OR} 及梯形图 {@code Series}/{@code Parallel} 禁止短路；</li>
 *   <li>{@code SEL}/{@code IF}/{@code MUX} 编成条件跳转懒求值；</li>
 *   <li>{@code FOR}/{@code WHILE}/{@code REPEAT} 仅首轮之后发射 {@code LOOP_CHARGE(bodyCost)}；</li>
 *   <li>循环临时槽走帧内 {@code locals}，绝不污染 {@code mem}。</li>
 * </ul>
 */
public final class PlcCompiler {
    private final List<Byte> ops = new ArrayList<>();
    private final List<Integer> a1 = new ArrayList<>();
    private final List<Integer> a2 = new ArrayList<>();
    private final List<Double> nums = new ArrayList<>();
    private final Map<Double, Integer> numIdx = new LinkedHashMap<>();
    private final List<String> strs = new ArrayList<>();
    private final Map<String, Integer> strIdx = new LinkedHashMap<>();
    private final List<FbDesc> fbs = new ArrayList<>();
    private final List<SubDesc> subs = new ArrayList<>();
    private final List<TaskDesc> compiledTasks = new ArrayList<>();
    private final Map<String, Integer> funcSubIdx = new LinkedHashMap<>();
    private final Map<String, Integer> fbSubIdx = new LinkedHashMap<>();
    private final Map<String, Integer> taskIdxMap = new LinkedHashMap<>();
    private PlcProgram program = PlcProgram.EMPTY;
    /** 当前编译中的 FUNCTION 局部槽映射（变量名大写 → 帧内槽号）。null 表示不在 FUNCTION 中。 */
    private Map<String, Integer> activeFuncLocals;
    /** 当前编译中的 FUNCTION_BLOCK 实例字段集合（大写）。null 表示不在 FUNCTION_BLOCK 中。 */
    private java.util.Set<String> activeFbFields;
    private final PlcHardware.Isa isa;
    private final PlcCpuProfiles.Profile profile;
    private double romAcc;
    private boolean countRom = true;
    private final Deque<List<Integer>> exitPatches = new ArrayDeque<>();
    private int nextLocal;
    private int maxLocals;

    private PlcCompiler(PlcHardware.Isa isa) {
        this.isa = isa == null ? PlcHardware.Isa.GENERIC : isa;
        this.profile = PlcCpuProfiles.of(this.isa);
    }

    public static PlcBytecode compile(PlcProgram program) {
        return compile(program, PlcHardware.Isa.GENERIC);
    }

    public static PlcBytecode compile(PlcProgram program, PlcHardware.Isa isa) {
        if (program == null || program.isEmpty()) return PlcBytecode.EMPTY;
        return new PlcCompiler(isa).doCompile(program);
    }

    /** 静态估算指定架构落地后的 ROM 条数（供编辑器三栏对比）。 */
    public static int estimateRomInstructions(PlcProgram program, PlcHardware.Isa isa) {
        if (program == null || program.isEmpty()) return 0;
        if (isa == null || isa == PlcHardware.Isa.GENERIC) return program.cost();
        return compile(program, isa).romInstructions();
    }

    private void addRom(double n) {
        if (countRom) romAcc += n;
    }

    private void emitIsaCharge(double cycles) {
        if (isa == PlcHardware.Isa.GENERIC) return;
        int tenths = Math.max(1, (int) Math.round(cycles * 10.0));
        emit(OP_ISA_CHARGE, tenths, 0);
    }

    private PlcBytecode doCompile(PlcProgram p) {
        this.program = p;
        // 预先为所有 FUNCTION 与 FUNCTION_BLOCK 分配子程序索引，支持递归和前向调用
        for (String fnKey : p.functions().keySet()) {
            funcSubIdx.put(fnKey, subs.size());
            subs.add(null);
        }
        for (String fbKey : p.functionBlocks().keySet()) {
            fbSubIdx.put(fbKey, subs.size());
            subs.add(null);
        }
        for (int ti = 0; ti < p.tasks().size(); ti++) {
            taskIdxMap.put(p.tasks().get(ti).name().toUpperCase(java.util.Locale.ROOT), ti);
        }

        int mainStart = pc();
        for (Network n : p.networks()) {
            compileStmt(n.stmt());
        }
        emit(OP_HALT, 0, 0);
        int mainLocals = maxLocals;

        List<SfcTrans> trans = new ArrayList<>();
        for (Transition t : p.transitions()) {
            int start = pc();
            addRom(profile.romSfc());
            emitIsaCharge(profile.cycSfc());
            compileExpr(t.condition());
            emit(OP_HALT, 0, 0);
            trans.add(new SfcTrans(t.from(), t.to(), start));
        }

        List<SfcStep> steps = new ArrayList<>();
        for (Step s : p.steps()) {
            addRom(profile.romSfc());
            int resetStart = pc();
            for (Stmt a : s.actions()) {
                if (a instanceof Assign as && as.kind() == AssignKind.NORMAL) {
                    emitStoreRefWithValue(as.target(), () -> emitNum(0.0));
                } else if (a instanceof Act act && act.verb().equals("START")) {
                    emitNum(0.0);
                    emit(OP_DIRECT_IO_WRITE, str(act.target()), str("RUN"));
                } else if (a instanceof Act act && act.verb().equals("VALVE")) {
                    emitNum(0.0);
                    emit(OP_DIRECT_IO_WRITE, str(act.target()), str("OPEN"));
                }
            }
            emit(OP_HALT, 0, 0);

            int actStart = pc();
            for (Stmt a : s.actions()) {
                compileStmt(a);
            }
            emit(OP_HALT, 0, 0);
            steps.add(new SfcStep(s.name(), s.initial(), resetStart, actStart));
        }
        mainLocals = Math.max(mainLocals, maxLocals);

        // 编译自定义 FUNCTION 子程序
        for (var e : p.functions().entrySet()) {
            FuncDef fn = e.getValue();
            countRom = !fn.externalRom();
            int subId = funcSubIdx.get(e.getKey());
            int entry = pc();
            activeFuncLocals = new LinkedHashMap<>();
            activeFbFields = null;
            int slot = 0;
            activeFuncLocals.put(fn.name().toUpperCase(java.util.Locale.ROOT), slot++); // slot 0 = 返回值
            for (String in : fn.inputs()) activeFuncLocals.put(in.toUpperCase(java.util.Locale.ROOT), slot++);
            for (String loc : fn.locals()) activeFuncLocals.putIfAbsent(loc.toUpperCase(java.util.Locale.ROOT), slot++);
            nextLocal = slot;
            maxLocals = slot;
            for (var init : fn.initialLocals().entrySet()) {
                Integer ls = activeFuncLocals.get(init.getKey().toUpperCase(java.util.Locale.ROOT));
                if (ls != null) {
                    emitNum(init.getValue());
                    emit(OP_STORE_LOCAL, ls, 0);
                }
            }
            for (Stmt st : fn.body()) compileStmt(st);
            emit(OP_RET, 0, 0);
            subs.set(subId, new SubDesc(fn.name(), false, entry, fn.inputs().size(), maxLocals,
                    fn.inputs().toArray(String[]::new), new String[0], new double[0], fn.bodyCost()));
            activeFuncLocals = null;
        }

        // 编译自定义 FUNCTION_BLOCK 子程序
        for (var e : p.functionBlocks().entrySet()) {
            FbDef fb = e.getValue();
            countRom = !fb.externalRom();
            int subId = fbSubIdx.get(e.getKey());
            int entry = pc();
            activeFuncLocals = null;
            activeFbFields = new java.util.LinkedHashSet<>();
            activeFbFields.addAll(fb.inputs());
            activeFbFields.addAll(fb.outputs());
            activeFbFields.addAll(fb.stateVars());
            nextLocal = 0;
            maxLocals = 0;
            for (Stmt st : fb.body()) compileStmt(st);
            emit(OP_RET, 0, 0);
            String[] initKeys = fb.initialStates().keySet().toArray(String[]::new);
            double[] initVals = new double[initKeys.length];
            for (int k = 0; k < initKeys.length; k++) initVals[k] = fb.initialStates().get(initKeys[k]);
            subs.set(subId, new SubDesc(fb.name(), true, entry, fb.inputs().size(), maxLocals,
                    fb.inputs().toArray(String[]::new), initKeys, initVals, fb.bodyCost()));
            activeFbFields = null;
        }

        // 编译跨扫描后台任务（M5d）
        countRom = true;
        for (TaskDef td : p.tasks()) {
            int trigPc = -1;
            if (!td.continuous() && td.trigger() != null) {
                trigPc = pc();
                nextLocal = 0;
                maxLocals = 0;
                compileExpr(td.trigger());
                emit(OP_HALT, 0, 0);
                mainLocals = Math.max(mainLocals, maxLocals);
            }
            int bodyPc = pc();
            nextLocal = 0;
            maxLocals = 0;
            for (Stmt st : td.body()) compileStmt(st);
            emit(OP_HALT, 0, 0);
            compiledTasks.add(new TaskDesc(td.name(), td.continuous(), trigPc, bodyPc, maxLocals, td.timeoutScans()));
        }

        byte[] opArr = new byte[ops.size()];
        int[] arg1Arr = new int[a1.size()];
        int[] arg2Arr = new int[a2.size()];
        for (int i = 0; i < ops.size(); i++) {
            opArr[i] = ops.get(i);
            arg1Arr[i] = a1.get(i);
            arg2Arr[i] = a2.get(i);
        }
        double[] numArr = new double[nums.size()];
        for (int i = 0; i < nums.size(); i++) numArr[i] = nums.get(i);
        int finalRom = isa == PlcHardware.Isa.GENERIC ? p.cost() : Math.max(1, (int) Math.round(romAcc));
        return new PlcBytecode(isa, finalRom, opArr, arg1Arr, arg2Arr, numArr, strs.toArray(String[]::new),
                fbs.toArray(FbDesc[]::new), subs.toArray(SubDesc[]::new), compiledTasks.toArray(TaskDesc[]::new),
                mainStart, mainLocals, steps, trans);
    }

    // ---------------- 辅助发射 ----------------

    private int pc() { return ops.size(); }

    private int emit(byte op, int x, int y) {
        int idx = ops.size();
        ops.add(op);
        a1.add(x);
        a2.add(y);
        return idx;
    }

    private void patchJump(int instrPc, int targetPc) {
        a1.set(instrPc, targetPc);
    }

    private int num(double v) {
        return numIdx.computeIfAbsent(v, k -> {
            nums.add(k);
            return nums.size() - 1;
        });
    }

    private void emitNum(double v) {
        emit(OP_PUSH_NUM, num(v), 0);
    }

    private int str(String s) {
        return strIdx.computeIfAbsent(s, k -> {
            strs.add(k);
            return strs.size() - 1;
        });
    }

    private int allocLocal() {
        int slot = nextLocal++;
        if (nextLocal > maxLocals) maxLocals = nextLocal;
        return slot;
    }

    private void freeLocals(int prev) {
        nextLocal = prev;
    }

    // ---------------- 语句编译 ----------------

    private void compileStmt(Stmt s) {
        switch (s) {
            case Assign a -> {
                addRom(profile.romAlu());
                emitIsaCharge(profile.cycAlu());
                switch (a.kind()) {
                    case NORMAL -> emitStoreRefWithValue(a.target(), () -> compileExpr(a.value()));
                    case SET -> {
                        compileExpr(a.value());
                        int skip = emit(OP_JZ, 0, 0);
                        emitStoreRefWithValue(a.target(), () -> emitNum(1.0));
                        patchJump(skip, pc());
                    }
                    case RESET -> {
                        compileExpr(a.value());
                        int skip = emit(OP_JZ, 0, 0);
                        emitStoreRefWithValue(a.target(), () -> emitNum(0.0));
                        patchJump(skip, pc());
                    }
                }
            }
            case Act act -> compileAct(act);
            case FbCall fb -> compileFb(fb, -1);
            case UserFbCall ufb -> compileUserFb(ufb, -1);
            case Rung r -> compileRung(r);
            case If f -> compileIf(f);
            case Case c -> compileCase(c);
            case For f -> compileFor(f);
            case While w -> compileWhile(w);
            case Repeat r -> compileRepeat(r);
            case Return ignored -> throw new UnsupportedOperationException("RETURN requires native ST");
            case Exit ignored -> {
                if (!exitPatches.isEmpty()) {
                    exitPatches.peek().add(emit(OP_JMP, 0, 0));
                }
            }
            case Yield ignored -> emit(OP_YIELD, 0, 0);
            case TaskCtrl tc -> {
                Integer idx = taskIdxMap.get(tc.taskName().toUpperCase(java.util.Locale.ROOT));
                if (idx != null) emit(OP_TASK_CTRL, tc.verb().equals("START") ? 0 : 1, idx);
            }
        }
    }

    private void compileAct(Act a) {
        addRom(profile.romAlu());
        emitIsaCharge(profile.cycAlu());
        if (a.value() != null) {
            compileExpr(a.value());
            emit(OP_ACT_VAL, str(a.verb()), str(a.target()));
        } else {
            emit(OP_ACT, str(a.verb()), str(a.target()));
        }
    }

    private static int countContacts(Contact c) {
        return switch (c) {
            case Series s -> s.items().stream().mapToInt(PlcCompiler::countContacts).sum();
            case Parallel p -> p.branches().stream().mapToInt(PlcCompiler::countContacts).sum();
            case Element ignored -> 1;
        };
    }

    private void compileRung(Rung r) {
        int contacts = countContacts(r.condition());
        addRom(profile.romRungBase() + contacts * profile.romRungContact());
        emitIsaCharge(profile.cycRungBase() + contacts * profile.cycRungContact());
        int mark = nextLocal;
        int powerSlot = allocLocal();
        compileContact(r.condition());
        emit(OP_STORE_LOCAL, powerSlot, 0);
        for (Out o : r.outputs()) {
            switch (o.kind()) {
                case "COIL" -> emitStoreRefWithValue(o.target(), () -> emit(OP_LOAD_LOCAL, powerSlot, 0));
                case "NCOIL" -> emitStoreRefWithValue(o.target(), () -> {
                    emit(OP_LOAD_LOCAL, powerSlot, 0);
                    emit(OP_NOT, 0, 0);
                });
                case "SET" -> {
                    emit(OP_LOAD_LOCAL, powerSlot, 0);
                    int skip = emit(OP_JZ, 0, 0);
                    emitStoreRefWithValue(o.target(), () -> emitNum(1.0));
                    patchJump(skip, pc());
                }
                case "RESET" -> {
                    emit(OP_LOAD_LOCAL, powerSlot, 0);
                    int skip = emit(OP_JZ, 0, 0);
                    emitStoreRefWithValue(o.target(), () -> emitNum(0.0));
                    patchJump(skip, pc());
                }
                case "MOVE" -> {
                    emit(OP_LOAD_LOCAL, powerSlot, 0);
                    int skip = emit(OP_JZ, 0, 0);
                    emitStoreRefWithValue(o.target(), () -> compileExpr(o.value()));
                    patchJump(skip, pc());
                }
                case "ACT" -> {
                    emit(OP_LOAD_LOCAL, powerSlot, 0);
                    int skip = emit(OP_JZ, 0, 0);
                    compileAct(o.act());
                    patchJump(skip, pc());
                }
                case "FB" -> compileFb(o.fb(), powerSlot);
                case "USER_FB" -> compileUserFb(o.userFb(), powerSlot);
                default -> {}
            }
        }
        freeLocals(mark);
    }

    private void compileContact(Contact c) {
        switch (c) {
            case Series s -> {
                if (s.items().isEmpty()) {
                    emitNum(1.0);
                } else {
                    compileContact(s.items().getFirst());
                    for (int i = 1; i < s.items().size(); i++) {
                        compileContact(s.items().get(i));
                        emit(OP_AND, 0, 0); // 禁止短路：所有触点都必须执行
                    }
                }
            }
            case Parallel p -> {
                if (p.branches().isEmpty()) {
                    emitNum(0.0);
                } else {
                    compileContact(p.branches().getFirst());
                    for (int i = 1; i < p.branches().size(); i++) {
                        compileContact(p.branches().get(i));
                        emit(OP_OR, 0, 0); // 禁止短路：所有并联支路都必须执行
                    }
                }
            }
            case Element e -> {
                compileExpr(e.expr());
                switch (e.kind()) {
                    case "NC" -> emit(OP_NOT, 0, 0);
                    case "P" -> emit(OP_EDGE, 0, str(e.edgeKey()));
                    case "N" -> emit(OP_EDGE, 1, str(e.edgeKey()));
                    default -> {
                        // NO: 归一化布尔值（非 0 且非 NaN -> 1 else 0）通过 NOT NOT
                        emit(OP_NOT, 0, 0);
                        emit(OP_NOT, 0, 0);
                    }
                }
            }
        }
    }

    private void compileIf(If f) {
        List<Integer> endJumps = new ArrayList<>();
        for (int i = 0; i < f.conditions().size(); i++) {
            addRom(profile.romBranch());
            emitIsaCharge(profile.cycBranchFall());
            compileExpr(f.conditions().get(i));
            int nextArm = emit(OP_JZ, 0, 0);
            for (Stmt st : f.bodies().get(i)) compileStmt(st);
            endJumps.add(emit(OP_JMP, 0, 0));
            patchJump(nextArm, pc());
        }
        for (Stmt st : f.otherwise()) compileStmt(st);
        int endPc = pc();
        for (int j : endJumps) patchJump(j, endPc);
    }

    private void compileCase(Case c) {
        addRom(profile.romBranch());
        emitIsaCharge(profile.cycBranchFall());
        int mark = nextLocal;
        int selSlot = allocLocal();
        compileExpr(c.selector());
        emit(OP_FN_ROUND, 0, 0);
        emit(OP_STORE_LOCAL, selSlot, 0);
        List<Integer> endJumps = new ArrayList<>();
        for (CaseArm arm : c.arms()) {
            List<Integer> hitJumps = new ArrayList<>();
            for (Range r : arm.labels()) {
                // v >= lo && v <= hi
                emit(OP_LOAD_LOCAL, selSlot, 0);
                emitNum(r.lo());
                emit(OP_GE, 0, 0);
                emit(OP_LOAD_LOCAL, selSlot, 0);
                emitNum(r.hi());
                emit(OP_LE, 0, 0);
                emit(OP_AND, 0, 0);
                hitJumps.add(emit(OP_JNZ, 0, 0));
            }
            int skipArm = emit(OP_JMP, 0, 0);
            int armPc = pc();
            for (int hj : hitJumps) patchJump(hj, armPc);
            for (Stmt st : arm.body()) compileStmt(st);
            endJumps.add(emit(OP_JMP, 0, 0));
            patchJump(skipArm, pc());
        }
        for (Stmt st : c.otherwise()) compileStmt(st);
        int endPc = pc();
        for (int j : endJumps) patchJump(j, endPc);
        freeLocals(mark);
    }

    private void compileFor(For f) {
        addRom(profile.romLoop());
        int mark = nextLocal;
        int locI = allocLocal();
        int locTo = allocLocal();
        int locBy = allocLocal();
        int locFirst = allocLocal();

        compileExpr(f.from());
        emit(OP_STORE_LOCAL, locI, 0);
        compileExpr(f.to());
        emit(OP_STORE_LOCAL, locTo, 0);
        if (f.by() == null) emitNum(1.0);
        else compileExpr(f.by());
        emit(OP_FIX_BY, 0, 0);
        emit(OP_STORE_LOCAL, locBy, 0);
        emitNum(1.0);
        emit(OP_STORE_LOCAL, locFirst, 0);

        List<Integer> exits = new ArrayList<>();
        exitPatches.push(exits);

        int headPc = pc();
        emit(OP_LOAD_LOCAL, locI, 0);
        emit(OP_LOAD_LOCAL, locTo, 0);
        emit(OP_LOAD_LOCAL, locBy, 0);
        emit(OP_FOR_COND, 0, 0);
        int exitJump = emit(OP_JZ, 0, 0);

        emit(OP_LOAD_LOCAL, locFirst, 0);
        int skipCharge = emit(OP_JNZ, 0, 0);
        emit(OP_LOOP_CHARGE, f.bodyCost(), 0);
        patchJump(skipCharge, pc());
        emitNum(0.0);
        emit(OP_STORE_LOCAL, locFirst, 0);

        emitStoreRefWithValue(f.variable(), () -> emit(OP_LOAD_LOCAL, locI, 0));
        for (Stmt st : f.body()) compileStmt(st);

        emitLoadRef(f.variable());
        emit(OP_LOAD_LOCAL, locBy, 0);
        emit(OP_ADD, 0, 0);
        emit(OP_STORE_LOCAL, locI, 0);
        emit(OP_JMP, headPc, 0);

        int endPc = pc();
        patchJump(exitJump, endPc);
        for (int ej : exits) patchJump(ej, endPc);
        exitPatches.pop();
        freeLocals(mark);
    }

    private void compileWhile(While w) {
        addRom(profile.romLoop());
        int mark = nextLocal;
        int locFirst = allocLocal();
        emitNum(1.0);
        emit(OP_STORE_LOCAL, locFirst, 0);

        List<Integer> exits = new ArrayList<>();
        exitPatches.push(exits);

        int headPc = pc();
        compileExpr(w.condition());
        int exitJump = emit(OP_JZ, 0, 0);

        emit(OP_LOAD_LOCAL, locFirst, 0);
        int skipCharge = emit(OP_JNZ, 0, 0);
        emit(OP_LOOP_CHARGE, w.bodyCost(), 0);
        patchJump(skipCharge, pc());
        emitNum(0.0);
        emit(OP_STORE_LOCAL, locFirst, 0);

        for (Stmt st : w.body()) compileStmt(st);
        emit(OP_JMP, headPc, 0);

        int endPc = pc();
        patchJump(exitJump, endPc);
        for (int ej : exits) patchJump(ej, endPc);
        exitPatches.pop();
        freeLocals(mark);
    }

    private void compileRepeat(Repeat r) {
        addRom(profile.romLoop());
        int mark = nextLocal;
        int locFirst = allocLocal();
        emitNum(1.0);
        emit(OP_STORE_LOCAL, locFirst, 0);

        List<Integer> exits = new ArrayList<>();
        exitPatches.push(exits);

        int headPc = pc();
        emit(OP_LOAD_LOCAL, locFirst, 0);
        int skipCharge = emit(OP_JNZ, 0, 0);
        emit(OP_LOOP_CHARGE, r.bodyCost(), 0);
        patchJump(skipCharge, pc());
        emitNum(0.0);
        emit(OP_STORE_LOCAL, locFirst, 0);

        for (Stmt st : r.body()) compileStmt(st);
        compileExpr(r.until());
        emit(OP_JZ, headPc, 0);

        int endPc = pc();
        for (int ej : exits) patchJump(ej, endPc);
        exitPatches.pop();
        freeLocals(mark);
    }

    private void compileFb(FbCall f, int powerSlot) {
        addRom(profile.romFbBuiltin());
        emitIsaCharge(profile.cycFbBuiltin());
        String primary = PlcProgram.FB_TYPES.getOrDefault(f.type(), "");
        boolean hasPower = powerSlot >= 0;
        if (f.type().equals("CALL")) {
            // 保持与旧 VM 相同：!en && !busy 时不求值参数，直接清 BUSY=0 并跳过
            if (hasPower) emit(OP_LOAD_LOCAL, powerSlot, 0);
            else if (f.args().containsKey("EN")) compileExpr(f.args().get("EN"));
            else emitNum(1.0);
            emit(OP_CALL_ACTIVE, str(f.instance()), 0);
            int skipCall = emit(OP_JZ, 0, 0);

            List<String> dynNames = new ArrayList<>();
            Map<String, String> strArgs = new LinkedHashMap<>();
            for (var e : f.args().entrySet()) {
                if (e.getKey().equals("EN")) continue;
                if (e.getValue() instanceof Str s) strArgs.put(e.getKey(), s.value());
                else {
                    dynNames.add(e.getKey());
                    compileExpr(e.getValue());
                }
            }
            int fbIdx = fbs.size();
            fbs.add(new FbDesc(f.instance(), f.type(), primary, false, dynNames.toArray(String[]::new), strArgs));
            emit(OP_FB_EXEC, fbIdx, 0);
            patchJump(skipCall, pc());
            return;
        }

        if (hasPower) emit(OP_LOAD_LOCAL, powerSlot, 0);
        List<String> dynNames = new ArrayList<>();
        Map<String, String> strArgs = new LinkedHashMap<>();
        for (var e : f.args().entrySet()) {
            if (hasPower && e.getKey().equals(primary)) continue;
            if (e.getValue() instanceof Str s) strArgs.put(e.getKey(), s.value());
            else {
                dynNames.add(e.getKey());
                compileExpr(e.getValue());
            }
        }
        int fbIdx = fbs.size();
        fbs.add(new FbDesc(f.instance(), f.type(), primary, hasPower, dynNames.toArray(String[]::new), strArgs));
        emit(OP_FB_EXEC, fbIdx, 0);
    }

    private void compileUserFb(UserFbCall call, int powerSlot) {
        FbDef def = program.functionBlocks().get(call.fbType());
        Integer subId = fbSubIdx.get(call.fbType());
        if (def == null || subId == null) return;
        addRom(profile.romSubCall());
        boolean hasEn = def.inputs().contains("EN");
        int skip = -1;
        if (powerSlot >= 0 && !hasEn) {
            emit(OP_LOAD_LOCAL, powerSlot, 0);
            skip = emit(OP_JZ, 0, 0);
        }
        List<String> ins = def.inputs();
        for (int k = 0; k < ins.size(); k++) {
            String inKey = ins.get(k);
            if (powerSlot >= 0 && inKey.equals("EN")) {
                emit(OP_LOAD_LOCAL, powerSlot, 0);
            } else if (call.namedArgs().containsKey(inKey)) {
                compileExpr(call.namedArgs().get(inKey));
            } else if (k < call.positionalArgs().size()) {
                compileExpr(call.positionalArgs().get(k));
            } else {
                // 未传入的可选输入保持实例原值
                emit(OP_LOAD_REF, str(call.instance()), str(inKey));
            }
        }
        emit(OP_CALL_SUB, subId, str(call.instance()));
        if (skip >= 0) patchJump(skip, pc());
    }

    private void compileUserFunc(UserCallExpr call) {
        FuncDef def = program.functions().get(call.name());
        Integer subId = funcSubIdx.get(call.name());
        if (def == null || subId == null) {
            emitNum(0.0);
            return;
        }
        addRom(profile.romSubCall());
        List<String> ins = def.inputs();
        for (int k = 0; k < ins.size(); k++) {
            String inKey = ins.get(k).toUpperCase(java.util.Locale.ROOT);
            if (call.namedArgs().containsKey(inKey)) {
                compileExpr(call.namedArgs().get(inKey));
            } else if (k < call.positionalArgs().size()) {
                compileExpr(call.positionalArgs().get(k));
            } else {
                emitNum(0.0);
            }
        }
        emit(OP_CALL_SUB, subId, -1);
    }

    // ---------------- 表达式编译 ----------------

    private void emitLoadRef(Ref r) {
        if (r.index() != null) {
            compileExpr(r.index());
            emit(OP_LOAD_ARR, str(r.name()), 0);
        } else if (r.field() == null) {
            String up = r.name().toUpperCase(java.util.Locale.ROOT);
            if (activeFuncLocals != null && activeFuncLocals.containsKey(up)) {
                emit(OP_LOAD_LOCAL, activeFuncLocals.get(up), 0);
                return;
            }
            if (activeFbFields != null && activeFbFields.contains(up)) {
                emit(OP_LOAD_FB_FIELD, str(up), 0);
                return;
            }
            emit(OP_LOAD_REF, str(r.name()), -1);
        } else {
            emit(OP_LOAD_REF, str(r.name()), str(r.field()));
        }
    }

    /** 与旧 VM 保持完全一致的求值顺序：数组赋值先求值右值，再求值下标（见 LegacyPlcVm.exec(Assign) -> write(target, eval(val))）。 */
    private void emitStoreRefWithValue(Ref target, Runnable emitValue) {
        if (target.index() != null) {
            // LegacyPlcVm: write(a.target(), eval(a.value())) -> 先算 value，再算 slot(r) 即 index
            emitValue.run();
            compileExpr(target.index());
            emit(OP_STORE_ARR, str(target.name()), 0);
        } else if (target.field() == null) {
            String up = target.name().toUpperCase(java.util.Locale.ROOT);
            emitValue.run();
            if (activeFuncLocals != null && activeFuncLocals.containsKey(up)) {
                emit(OP_STORE_LOCAL, activeFuncLocals.get(up), 0);
                return;
            }
            if (activeFbFields != null && activeFbFields.contains(up)) {
                emit(OP_STORE_FB_FIELD, str(up), 0);
                return;
            }
            emit(OP_STORE_REF, str(target.name()), -1);
        } else {
            emitValue.run();
            emit(OP_STORE_REF, str(target.name()), str(target.field()));
        }
    }

    private void compileExpr(Expr e) {
        switch (e) {
            case Num n -> emitNum(n.value());
            case Str ignored -> emitNum(0.0);
            case Ref r -> emitLoadRef(r);
            case Unary u -> {
                addRom(profile.romAlu() * 0.5);
                emitIsaCharge(profile.cycAlu() * 0.5);
                compileExpr(u.e());
                emit(u.op().equals("NOT") ? OP_NOT : OP_NEG, 0, 0);
            }
            case Binary b -> {
                addRom(profile.romAlu() * 0.5);
                emitIsaCharge(profile.cycAlu() * 0.5);
                compileExpr(b.a());
                compileExpr(b.b());
                emit(binaryOp(b.op()), 0, 0);
            }
            case Fn f -> compileFn(f);
            case UserCallExpr u -> compileUserFunc(u);
        }
    }

    private static byte binaryOp(String op) {
        return switch (op) {
            case "OR" -> OP_OR;
            case "XOR" -> OP_XOR;
            case "AND" -> OP_AND;
            case "=" -> OP_EQ;
            case "<>" -> OP_NEQ;
            case "<" -> OP_LT;
            case ">" -> OP_GT;
            case "<=" -> OP_LE;
            case ">=" -> OP_GE;
            case "+" -> OP_ADD;
            case "-" -> OP_SUB;
            case "*" -> OP_MUL;
            case "/" -> OP_DIV;
            case "%" -> OP_MOD;
            default -> OP_NOP;
        };
    }

    private void compileFn(Fn f) {
        List<Expr> a = f.args();
        switch (f.name()) {
            case "SEL" -> {
                // SEL(G, IN0, IN1) -> G ? IN1 : IN0（懒求值）
                compileExpr(a.get(0));
                int fBranch = emit(OP_JZ, 0, 0);
                compileExpr(a.get(2));
                int end = emit(OP_JMP, 0, 0);
                patchJump(fBranch, pc());
                compileExpr(a.get(1));
                patchJump(end, pc());
            }
            case "IF" -> {
                // IF(COND, T, F)（懒求值）
                compileExpr(a.get(0));
                int fBranch = emit(OP_JZ, 0, 0);
                compileExpr(a.get(1));
                int end = emit(OP_JMP, 0, 0);
                patchJump(fBranch, pc());
                compileExpr(a.get(2));
                patchJump(end, pc());
            }
            case "MUX" -> {
                // MUX(K, V0, V1, ...)（懒求值）
                int mark = nextLocal;
                int kSlot = allocLocal();
                compileExpr(a.get(0));
                emit(OP_TRUNC, 0, 0);
                emit(OP_STORE_LOCAL, kSlot, 0);
                List<Integer> endJumps = new ArrayList<>();
                for (int idx = 0; idx < a.size() - 1; idx++) {
                    emit(OP_LOAD_LOCAL, kSlot, 0);
                    emitNum(idx);
                    emit(OP_EQ, 0, 0);
                    int nextCase = emit(OP_JZ, 0, 0);
                    compileExpr(a.get(idx + 1));
                    endJumps.add(emit(OP_JMP, 0, 0));
                    patchJump(nextCase, pc());
                }
                emitNum(0.0);
                int endPc = pc();
                for (int ej : endJumps) patchJump(ej, endPc);
                freeLocals(mark);
            }
            case "MIN" -> {
                for (Expr x : a) compileExpr(x);
                emit(OP_FN_MIN, a.size(), 0);
            }
            case "MAX" -> {
                for (Expr x : a) compileExpr(x);
                emit(OP_FN_MAX, a.size(), 0);
            }
            case "LIMIT" -> {
                // 与旧 VM 一致：eval(0), eval(2), eval(1)
                compileExpr(a.get(0));
                compileExpr(a.get(2));
                compileExpr(a.get(1));
                emit(OP_FN_LIMIT, 0, 0);
            }
            case "ABS" -> { compileExpr(a.get(0)); emit(OP_FN_ABS, 0, 0); }
            case "SQRT" -> { compileExpr(a.get(0)); emit(OP_FN_SQRT, 0, 0); }
            case "ROUND" -> { compileExpr(a.get(0)); emit(OP_FN_ROUND, 0, 0); }
            case "FLOOR" -> { compileExpr(a.get(0)); emit(OP_FN_FLOOR, 0, 0); }
            case "CEIL" -> { compileExpr(a.get(0)); emit(OP_FN_CEIL, 0, 0); }
            case "SCALE" -> {
                addRom(profile.romAlu());
                emitIsaCharge(profile.cycAlu());
                for (int i = 0; i < 5; i++) compileExpr(a.get(i));
                emit(OP_FN_SCALE, 0, 0);
            }
            case "ARR_SUM" -> {
                addRom(profile.romArrBlock());
                String arrName = a.get(0) instanceof Ref r ? r.name() : "";
                compileExpr(a.get(1)); // start
                compileExpr(a.get(2)); // count
                emit(OP_ARR_SUM, str(arrName), 0);
            }
            case "ARR_FIND" -> {
                addRom(profile.romArrBlock());
                String arrName = a.get(0) instanceof Ref r ? r.name() : "";
                compileExpr(a.get(1)); // start
                compileExpr(a.get(2)); // count
                compileExpr(a.get(3)); // target
                emit(OP_ARR_FIND, str(arrName), 0);
            }
            case "ARR_COPY" -> {
                addRom(profile.romArrBlock());
                String dstName = a.get(0) instanceof Ref r ? r.name() : "";
                String srcName = a.get(2) instanceof Ref r ? r.name() : "";
                compileExpr(a.get(1)); // dstStart
                compileExpr(a.get(3)); // srcStart
                compileExpr(a.get(4)); // count
                emit(OP_ARR_COPY, str(dstName), str(srcName));
            }
            default -> emitNum(0.0);
        }
    }
}
