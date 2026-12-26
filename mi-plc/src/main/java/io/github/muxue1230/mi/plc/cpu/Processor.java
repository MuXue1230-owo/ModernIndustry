package io.github.muxue1230.mi.plc.cpu;

import io.github.muxue1230.mi.plc.Target;
import io.github.muxue1230.mi.plc.bus.BoardBridge;
import io.github.muxue1230.mi.plc.bus.MemoryBus;
import io.github.muxue1230.mi.plc.bus.MemoryLayout;
import io.github.muxue1230.mi.plc.bus.Region;
import io.github.muxue1230.mi.plc.image.Firmware;
import io.github.muxue1230.mi.plc.image.Hardware;
import io.github.muxue1230.mi.plc.image.Loader;
import io.github.muxue1230.mi.plc.isa.EncodingException;
import io.github.muxue1230.mi.plc.isa.InstructionSpec;
import io.github.muxue1230.mi.plc.peripheral.InterruptController;
import io.github.muxue1230.mi.plc.peripheral.Peripherals;
import io.github.muxue1230.mi.plc.profile.CpuProfile;
import io.github.muxue1230.mi.plc.profile.CpuProfiles;
import io.github.muxue1230.mi.plc.risc.RiscOp;
import io.github.muxue1230.mi.plc.risc.RiscWord;
import io.github.muxue1230.mi.plc.runtime.FaultTrace;
import io.github.muxue1230.mi.plc.runtime.ScanCancellation;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.IntConsumer;

import static io.github.muxue1230.mi.plc.bus.MemoryBus.Access.*;
import static io.github.muxue1230.mi.plc.cpu.Arithmetic.*;
import static io.github.muxue1230.mi.plc.cpu.CpuFault.Code.*;

/** Tier-0 指令边界、预算、异常及单层 IRQ。每个实例独占一块已完成 POST 的总线。 */
public final class Processor {
    public enum Status { RUNNING, WAITING, HALTED, FAULTED }

    public record Step(int pc, int nextPc, int opcode, int length, boolean executed, int interrupt,
                       Cycles cycles, Status status, CpuFault fault) {}

    public record Request(int instance, int command, long sequence, long scan, int arg0, int arg1) {}

    @FunctionalInterface
    public interface Schedule {
        long execute(InstructionSpec op, int bits, boolean taken, boolean memory, long count);
        default boolean immutable() { return false; }
    }

    @FunctionalInterface
    public interface Services {
        void invoke(Processor cpu, int number);
    }

    /** Optional debugger hook. Observes a taken BL or CALL without tracing every instruction. */
    @FunctionalInterface
    public interface CallObserver {
        void called(int from, int destination);
    }

    private record Frame(int flags) {}
    public static final Schedule STANDARD = (op, bits, taken, memory, n) -> op.fee().cycles(bits, taken, memory, n);

    final Loader.Boot boot;
    final MemoryBus bus;
    final int[] r;
    final boolean risc;
    final int sp;
    // Two ROM addresses may share the same direct index (e.g. user and soft-float code).
    // Retain exactly the last two misses. No linked history or extra tables per processor.
    private record Decoded(int pc, RiscWord word, int otherPc, RiscWord other) {
        Decoded(int pc, RiscWord word, Decoded old) {
            this(pc, word, old == null ? -1 : old.pc, old == null ? null : old.word);
        }
    }

    private final Decoded[] riscWords;
    private final Decoded[] firmwareWords;
    private long firmwareRevision;
    // Only registers selected by the current POP are consumed, after every value has validated.
    final int[] popScratch;
    private final int riscFetch;
    private final long[] riscFees;
    private Schedule priced;
    private final CiscExecution cisc;
    private final InterruptController irq = new InterruptController();
    private Schedule schedule = STANDARD;
    private Map<Integer, Integer> commandCosts = Map.of();
    private Services services = (cpu, number) -> { throw new CpuFault.Stop(FAULT_TRAP, -1, number); };
    private static final LongConsumer IDLE = ignored -> {};
    private static final boolean DEFAULT_JIT = !Boolean.getBoolean("mi.plc.disableJit");
    private LongConsumer advance = IDLE;
    private long profileVersion = -1;
    private boolean accelerate = DEFAULT_JIT;
    private int warm;
    private BlockCache blocks;
    private Schedule compiledPrices;
    private long compiledVersion, compiledRevision, compiledInstructions;
    private Target compiledMode;
    private int compiledWaits;
    private IntConsumer probes = ignored -> {};
    private Consumer<Step> observer;
    private CallObserver callObserver;
    private BooleanSupplier cancelled = ScanCancellation.NONE;
    private Frame frame;
    private boolean checkpoint = true;
    private long ticks;
    private long scan, sequence;
    private int dtMs = 50;
    private Request request;
    private int depth;
    private int lowestSp;
    private long budget, fetch, execution, extension;
    private boolean executed;
    private int opcode, length;
    private CpuFault fault;
    Status status = Status.RUNNING;
    int flags, pc, next;

    public Processor(Loader.Boot boot) {
        this.boot = Objects.requireNonNull(boot);
        bus = boot.bus();
        risc = boot.target().isa() == Target.Isa.RISC;
        accelerate &= boot.firmware().text(boot.target().isa()) != null && !bus.serviceWindow();
        r = new int[risc ? 16 : 8];
        sp = risc ? 13 : 4;
        riscFetch = risc ? 4 / boot.target().busBytes() : 0;
        riscWords = risc ? new Decoded[256] : null;
        firmwareWords = risc ? new Decoded[128] : null;
        popScratch = risc ? new int[16] : null;
        riscFees = risc ? new long[64] : null;
        cisc = risc ? null : new CiscExecution(this);
        r[sp] = lowestSp = boot.stackTop();
        pc = boot.entry();
        irq.attach(bus);
        bus.bridge().connect(irq::latch, boot.hardware().ram().stream().mapToInt(Integer::intValue).min().orElse(0),
                boot.hardware().cpu().bits());
    }

    public Loader.Boot boot() { return boot; }
    public MemoryBus bus() { return bus; }
    public InterruptController interrupts() { return irq; }
    public Status status() { return status; }
    public CpuFault fault() { return fault; }
    public int pc() { return pc; }
    public int flags() { return flags; }
    public boolean negative() { return flag(N); }
    public boolean zero() { return flag(Z); }
    public boolean carry() { return flag(C); }
    public boolean overflow() { return flag(V); }
    public boolean parity() { return flag(P); }
    public boolean rlo() { return flag(RLO); }
    public boolean inHandler() { return frame != null; }
    public long ticks() { return ticks; }
    public long scan() { return scan; }
    public int dtMs() { return dtMs; }
    public Request request() { return request; }
    public long commandSequence() { return sequence; }

    /** Restore clocks only when loading a complete committed boundary, never on a task switch. */
    public void restoreBoundary(long scan, int dtMs, long ticks, long sequence, Continuation main) {
        if (scan < 0 || scan >= Long.MAX_VALUE - 1 || dtMs < 50 || dtMs > 1000 || dtMs % 50 != 0
                || ticks < 0 || ticks > Long.MAX_VALUE - Integer.MAX_VALUE
                || sequence < 0 || sequence > Long.MAX_VALUE - 32) {
            throw new IllegalArgumentException("Invalid saved counters");
        }
        this.scan = scan;
        this.dtMs = dtMs;
        this.ticks = ticks;
        this.sequence = sequence;
        resume(main);
    }
    public int callDepth() { return depth; }
    public int stackPointer() { return r[sp]; }
    public int stackUsed() { return boot.stackTop() - lowestSp; }
    public int bits() { return bus.target().bits(); }
    public int register(int index) { return risc && index == 15 ? pc : r[index]; }

    public int[] registers() {
        int[] result = r.clone();
        if (risc) result[15] = pc;
        return result;
    }

    /** 指令边界快照。只保留客户机数据，调度器、探针和取消回调由恢复端持有。 */
    public static final class State {
        private final Firmware firmware;
        private final Hardware hardware;
        private final MemoryBus.State memory;
        private final Registers core;

        private State(Processor cpu) {
            firmware = cpu.boot.firmware();
            hardware = cpu.boot.hardware();
            memory = cpu.bus.save();
            core = new Registers(cpu);
        }

        public MemoryBus.State memory() { return memory; }
        public Request request() { return core.request; }
        public long scan() { return core.scan; }
        public long ticks() { return core.ticks; }
        public int pc() { return core.pc; }

        public boolean compatible(Loader.Boot boot) {
            return hardware.equals(boot.hardware()) && firmware.equals(boot.firmware());
        }
    }

    private static final class Registers {
        private final int[] registers;
        private final int pc, flags, depth, lowestSp, dtMs;
        private final long ticks, scan, sequence;
        private final Frame frame;
        private final boolean checkpoint;
        private final Request request;
        private final Status status;
        private final CpuFault fault;
        private final Map<Integer, Integer> commandCosts;

        private Registers(Processor cpu) {
            registers = cpu.r.clone();
            pc = cpu.pc;
            flags = cpu.flags;
            depth = cpu.depth;
            lowestSp = cpu.lowestSp;
            dtMs = cpu.dtMs;
            ticks = cpu.ticks;
            scan = cpu.scan;
            sequence = cpu.sequence;
            frame = cpu.frame;
            checkpoint = cpu.checkpoint;
            request = cpu.request;
            status = cpu.status;
            fault = cpu.fault;
            commandCosts = cpu.commandCosts;
        }
    }

    /** IRQ 锁存器和外设快照由 Bios 统一持有，直接保存处理器只含核心和内存。 */
    public State save() { return new State(this); }

    public void restore(State state) {
        if (!state.compatible(boot)) throw new IllegalArgumentException("Hardware or firmware changed");
        bus.restore(state.memory);
        restoreRegisters(state.core);
    }

    public boolean compatible(Processor source) {
        return boot.hardware().equals(source.boot.hardware()) && boot.firmware().equals(source.boot.firmware());
    }

    public void copyBoundaryFrom(Processor source) {
        if (!compatible(source)) throw new IllegalArgumentException("Hardware or firmware changed");
        bus.copyBanksFrom(source.bus);
        System.arraycopy(source.r, 0, r, 0, r.length);
        pc = next = source.pc;
        flags = source.flags;
        depth = source.depth;
        lowestSp = source.lowestSp;
        dtMs = source.dtMs;
        ticks = source.ticks;
        scan = source.scan;
        sequence = source.sequence;
        frame = source.frame;
        checkpoint = source.checkpoint;
        request = source.request;
        status = source.status;
        fault = source.fault;
        commandCosts = source.commandCosts;
        compiledInstructions = source.compiledInstructions;
    }

    private void restoreRegisters(Registers state) {
        System.arraycopy(state.registers, 0, r, 0, r.length);
        pc = next = state.pc;
        flags = state.flags;
        depth = state.depth;
        lowestSp = state.lowestSp;
        dtMs = state.dtMs;
        ticks = state.ticks;
        scan = state.scan;
        sequence = state.sequence;
        frame = state.frame;
        checkpoint = state.checkpoint;
        request = state.request;
        status = state.status;
        fault = state.fault;
        commandCosts = state.commandCosts;
    }

    /**
     * A suspended computation. The clock, command sequence, IRQ lines, SRAM globals and devices belong
     * to the chassis. Only bytes at and above the live SP are private to this invocation.
     */
    public record Continuation(int pc, int flags, int depth, int lowestSp, boolean checkpoint,
                               Status status, Request request, int[] registers, byte[] stack) {
        public Continuation {
            registers = registers.clone();
            stack = stack.clone();
        }

        public int[] registers() { return registers.clone(); }
        public byte[] stack() { return stack.clone(); }
        public int stackBytes() { return stack.length; }
    }

    // SP is an ordinary register. Scheduling copies only the ABI stack in low SRAM.
    // A program can move its stack elsewhere. Such storage stays shared, like other globals.
    private int stackBytes(int value) {
        return Region.LOW_RAM.contains(value, 1) ? boot.stackTop() - value : 0;
    }

    public Continuation suspend() {
        if (frame != null || status == Status.FAULTED) throw new IllegalStateException("Not at a task boundary");
        return suspendBoard();
    }

    /** A powered-off board may stop between any two instructions, even inside an ISR. */
    public int savedInterruptFlags() { return frame == null ? -1 : frame.flags; }

    public void restoreInterruptFlags(int saved) {
        if (saved < -1 || saved > 127) throw new IllegalArgumentException("Invalid saved flags");
        frame = saved < 0 ? null : new Frame(saved);
    }

    public Continuation suspendBoard() {
        int bytes = stackBytes(r[sp]);
        return new Continuation(pc, flags, depth, lowestSp, checkpoint, status, request,
                r, bytes == 0 ? new byte[0] : bus.snapshot(r[sp], bytes));
    }

    public void validate(Continuation state) {
        int[] registers = state.registers;
        if (registers.length != r.length || state.stack.length != stackBytes(registers[sp])
                || state.lowestSp < Region.LOW_RAM.base || state.lowestSp > boot.stackTop() - state.stack.length
                || (state.flags & ~127) != 0 || state.depth < 0 || state.depth > 0xffff || state.status == null
                || state.status == Status.FAULTED || state.request != null && state.status != Status.WAITING) {
            throw new IllegalArgumentException("Invalid task context");
        }
        try {
            if (risc) validateRegister(14, registers[14]);
            if (state.status == Status.RUNNING || state.request != null) checkPc(state.pc);
            else if (state.pc < 0 || state.pc > 0x1000000) throw new IllegalArgumentException("Invalid saved PC");
        } catch (MemoryBus.Fault | CpuFault.Stop ex) {
            throw new IllegalArgumentException("Invalid task PC or SP", ex);
        }
        var req = state.request;
        if (req != null && ((req.instance & 3) != 0 || req.instance < 0 || req.instance > bus.addressLimit() - 27
                || req.sequence <= 0 || req.sequence > sequence || req.scan < 0 || req.scan > scan
                || boot.metadata().mailboxes().stream().noneMatch(box -> box.id() == req.command))) {
            throw new IllegalArgumentException("Invalid pending request");
        }
    }

    public void resume(Continuation state) {
        if (frame != null || status == Status.FAULTED) throw new IllegalStateException("Reset required");
        validate(state);
        if (state.stack.length > 0) bus.initialize(state.registers[sp], state.stack);
        System.arraycopy(state.registers, 0, r, 0, r.length);
        pc = next = state.pc;
        flags = state.flags;
        depth = state.depth;
        lowestSp = state.lowestSp;
        checkpoint = state.checkpoint;
        status = state.status;
        request = state.request;
    }

    /** Begin a newly triggered task without resetting the shared machine. */
    public void enterTask(int address) {
        if (frame != null || status == Status.FAULTED) throw new IllegalStateException("Reset required");
        checkPc(address);
        java.util.Arrays.fill(r, 0);
        r[sp] = lowestSp = boot.stackTop();
        flags = depth = 0;
        request = null;
        startAt(address);
    }

    public void schedule(Schedule schedule) { schedule(schedule, -1); }
    public void schedule(Schedule schedule, long version) {
        this.schedule = Objects.requireNonNull(schedule);
        this.profileVersion = version;
    }
    public void commandCosts(Map<Integer, Integer> costs) {
        var snapshot = Map.copyOf(costs);
        snapshot.forEach((number, cost) -> {
            if (number < 0 || number > 65535 || cost < 0) throw new IllegalArgumentException("Invalid command fee");
        });
        commandCosts = snapshot;
    }
    public void services(Services services) { this.services = Objects.requireNonNull(services); }
    public void clock(LongConsumer advance) { this.advance = Objects.requireNonNull(advance); }
    public void probes(IntConsumer probes) { this.probes = Objects.requireNonNull(probes); }
    void probe(int id) { probes.accept(id); }
    public void observe(Consumer<Step> observer) { this.observer = observer; }
    public void observeCalls(CallObserver observer) { callObserver = observer; }
    public void cancellation(BooleanSupplier cancelled) { this.cancelled = Objects.requireNonNull(cancelled); }

    public void setRegister(int index, int value) {
        if (risc && index == 15) throw new IllegalArgumentException("Use startAt for the instruction pointer");
        write(index, value);
    }

    public void installVector(int vector, int address) {
        if (vector < 0 || vector > 15) throw new IllegalArgumentException("Invalid vector");
        checkPc(address);
        bus.initialize(vector * 4, ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(address).array());
    }

    public void startAt(int address) {
        if (status == Status.FAULTED || frame != null || request != null) throw new IllegalStateException("Reset required");
        checkPc(address);
        pc = address;
        status = Status.RUNNING;
        checkpoint = true;
    }

    /** A cyclic PLC restarts at the installed entry point. Its actual first fetch
     * belongs to the guest, including any page fault caused by the preceding scan. */
    public void restartScan() {
        if (status != Status.HALTED || frame != null || request != null) throw new IllegalStateException("Not halted");
        pc = next = boot.entry();
        status = Status.RUNNING;
        checkpoint = true;
    }

    public void scanEntry() { checkpoint = true; }

    public void scanEntry(long scan, int dtMs) {
        if (scan < this.scan || scan == Long.MAX_VALUE || dtMs < 50 || dtMs > 1000 || dtMs % 50 != 0) {
            throw new IllegalArgumentException("Invalid scan clock");
        }
        this.scan = scan;
        this.dtMs = dtMs;
        checkpoint = true;
    }

    /** 同步 BIOS 调用与 CISC HW.MBOX 使用同一份实例和声明表。 */
    public void mailbox(int instance) { FunctionBlocks.execute(this, 0x0f9c, instance); }

    public void trap(CpuFault.Code code, int detail) { throw new CpuFault.Stop(code, -1, detail); }

    void request(int instance, int command, int arg0, int arg1, long writeCycles) {
        if (request != null || boot.metadata().mailboxes().stream().noneMatch(m -> m.id() == command)) {
            throw new CpuFault.Stop(FAULT_CAPABILITY, instance, command);
        }
        int cost = commandCosts.getOrDefault(command, 8);
        require(cost + writeCycles);
        chargeExtension(cost);
        request = new Request(instance, command, ++sequence, scan, arg0, arg1);
        halt(true);
    }

    /** 主机在后续扫描验证回执后恢复。过期或重复回执不能唤醒新的请求。 */
    public boolean complete(Request expected, boolean success, int value) {
        if (request == null || !request.equals(expected) || status != Status.WAITING || request.scan >= scan) return false;
        try {
            bus.reply(request.instance, success, value);
        } catch (MemoryBus.Fault invalid) {
            bus.bridge().fault(BoardBridge.CPU, (int) invalid.address, invalid.access, invalid.reason);
            request = null;
            fail(FAULT_SEGFAULT, invalid.address, invalid.bytes);
            return false;
        }
        request = null;
        flags(RLO, success ? RLO : 0);
        irq.latch(3);
        checkpoint = true;
        status = Status.RUNNING;
        return true;
    }

    private int pending() {
        return checkpoint && frame == null && request == null && !flag(I) && status != Status.FAULTED ? irq.next() : -1;
    }

    public boolean runnable() { return status == Status.RUNNING || pending() >= 0; }

    private void enter(int vector) {
        int address = ByteBuffer.wrap(bus.snapshot(4L * vector, 4)).order(ByteOrder.LITTLE_ENDIAN).getInt();
        checkPc(address);
        bus.bridge().epc(pc);
        frame = new Frame(flags);
        flags |= I;
        irq.clear(1 << vector);
        pc = address;
        status = Status.RUNNING;
    }

    void interruptReturn() {
        if (frame == null) throw new CpuFault.Stop(FAULT_ILLEGAL_INSTRUCTION);
        checkPc(bus.bridge().epc());
        next = bus.bridge().epc();
        flags = frame.flags;
        frame = null;
    }

    public long run(long budget) {
        if (budget < 0) throw new IllegalArgumentException("Negative budget");
        long start = ticks;
        if (warm < BlockCache.WARM_SCANS) warm++;
        // A first scan can itself contain thousands of loop iterations. Cross
        // the same hotness threshold at a control-flow checkpoint, then let
        // the rest of this scan use any blocks already published by a peer.
        if (warm < BlockCache.WARM_SCANS && budget >= BlockCache.WARM_CYCLES && accelerate && eligible()) {
            while (runnable() && (ticks < BlockCache.WARM_CYCLES || !checkpoint))
                perform(budget - (ticks - start), false);
            if (!runnable()) return ticks - start;
            warm = BlockCache.WARM_SCANS;
        }
        if (accelerate && warm == BlockCache.WARM_SCANS && eligible()) {
            if (!currentBlocks()) prepareBlocks();
            while (runnable()) {
                long left = budget - (ticks - start);
                if (!currentBlocks() || !eligible() || !runBlock(left, Integer.MAX_VALUE, true)) perform(left, false);
            }
        } else {
            while (runnable()) perform(budget - (ticks - start), false);
        }
        return ticks - start;
    }

    // A callback may inspect or mutate the processor at each instruction. Only
    // the built-in additive clocks and monotonic cancellation token may be folded.
    private boolean eligible() {
        return observer == null && (advance == IDLE || advance instanceof Peripherals)
                && cancelled instanceof ScanCancellation && (schedule == STANDARD || schedule instanceof CpuProfile);
    }

    private boolean currentBlocks() { return matches(schedule, profileVersion); }

    private boolean matches(Schedule prices, long version) {
        return blocks != null && compiledPrices == prices && compiledVersion == version
                && compiledMode == bus.target() && compiledRevision == bus.codeRevision()
                && compiledWaits == bus.bridge().waits();
    }

    /** The two worker snapshots alternate. Warmth belongs to the executed program,
     * so one long scan or eight short scans should warm both. Resolve the immutable
     * cache key before dispatch, without changing the price table or running code. */
    public void prepareScan(CpuProfile profile, long version) {
        if (!accelerate || (bus.bridge().clock() == 0 && ticks < BlockCache.WARM_CYCLES && scan < BlockCache.WARM_SCANS)
                || matches(profile, version) || !eligible()) return;
        activate(profile, version).at(boot.entry());
    }

    /** Register an immutable image for asynchronous compilation. */
    public void predecode(CpuProfiles profiles, boolean central) {
        if (accelerate && eligible() && boot.hardware().cpu().bits() == 32) {
            var table = activate(profiles.profile(boot.hardware().cpu()), profiles.version());
            table.at(boot.firmware().text(bus.target().isa()).address());
            table.installed(boot.hardware(), boot.firmware(), profiles, central);
        }
    }

    BlockCache prepareBlocks() {
        if (!eligible()) throw new IllegalStateException("Instruction observer or dynamic pricing");
        return activate(schedule, profileVersion);
    }

    BlockCache activate(Schedule prices, long version) {
        var table = BlockCache.acquire(this, prices, version);
        compiledPrices = prices;
        compiledVersion = version;
        compiledMode = bus.target();
        compiledWaits = bus.bridge().waits();
        compiledRevision = bus.codeRevision();
        warm = BlockCache.WARM_SCANS;
        return blocks = table;
    }

    void acceleration(boolean enabled) { accelerate = enabled; }
    /** Host telemetry for accepted scans. Never part of saved guest state or its timing. */
    public long compiledInstructions() { return compiledInstructions; }

    private boolean runBlock(long available, int fence, boolean repeat) {
        if (status != Status.RUNNING || pending() >= 0) return false;
        var block = blocks.at(pc);
        if (block == null || block.last.next() > fence || block.last.elapsed() > available
                || block.last.next() - 1 > bus.addressLimit()
                || block.layout.link() >= 0 && block.last.next() > bus.addressLimit()) return false;
        if (bus.bridge().paged()) {
            // A taken jump also checks its target, even outside this block.
            int start = block.layout.backEdge() >= 0 ? Math.min(pc, block.layout.backEdge()) : pc;
            if (!bus.bridge().direct(start, block.last.next() - start)) return false;
        }
        int entry = pc, size = block.layout.symbols().size();
        boolean retired = false;
        // A pure block cannot touch device registers, IRQ enables or the clock.
        // With all interrupts masked, additive clocks need only see the elapsed
        // total. Otherwise keep the per-edge poll. Tasks always stop on edge one.
        var port = block.touchesRam ? bus.blockRam() : null;
        boolean batch = repeat && block.layout.backEdge() == entry && (irq.mask() == 0 || flag(I) || frame != null);
        do {
            // Short initial calls let the host compiler see a hot method before
            // a fast board finishes its first scan. The cap never changes guest time.
            int cap = compiledInstructions < 131_072 ? 4 : 1024;
            int admitted = batch ? (int) Math.min(cap, available / block.last.elapsed()) : 1;
            int count = block.run(this, r, admitted, (ScanCancellation) cancelled, port);
            if (count == 0) return retired;
            int whole = count == size * admitted ? admitted - 1 : (count - 1) / size;
            int tail = count - whole * size;
            var exit = tail == size ? block.last : block.layout.symbols().get(tail - 1);
            long elapsed = whole * block.last.elapsed() + exit.elapsed();
            // Any failed memory guard or cancellation resumes at the first instruction
            // not retired. Budget exhaustion is resolved by Tier 0, including partial costs.
            bus.retireBlock(exit.pc(), exit.transfer());
            int link = exit == block.last ? block.layout.link() : HotBlock.NO_LINK;
            if (link == HotBlock.NO_LINK) {
                checkpoint = exit == block.last && block.layout.backEdge() >= 0;
                pc = next = checkpoint ? block.layout.backEdge() : exit.next();
            } else if (link == HotBlock.RETURN) {
                returned();
                pc = next;
                checkpoint = pc <= exit.pc();
            } else {
                // The built-in source trace only records (call PC, target). Arbitrary
                // debugger callbacks must run at the exact Tier 0 instruction boundary.
                pc = exit.pc();
                call(link);
                pc = next;
            }
            ticks += elapsed;
            compiledInstructions += count;
            budget = available - elapsed + exit.fetch() + exit.execution() + exit.transfer() * (1 + compiledWaits);
            fetch = exit.fetch();
            execution = exit.execution();
            extension = 0;
            advance.accept(elapsed);
            retired = true;
            available -= elapsed;
        } while (repeat && checkpoint && pc == entry && available >= block.last.elapsed() && pending() < 0);
        return true;
    }

    // Entry points called only by the fixed templates in BlockCode.
    boolean jitLink(int address) {
        if (callObserver != null && !(callObserver instanceof FaultTrace)) return false;
        if (risc) return blocks.containsWord(address) && address <= bus.addressLimit() - 3
                && bus.bridge().direct(address, 4);
        return blocks.mapped(address) && address <= bus.addressLimit() && bus.bridge().direct(address, 1);
    }

    // RET ends the block. Set the pending PC only after validating the link,
    // before the non-faulting stack update and final register writeback.
    boolean jitReturn(int address) {
        if (!jitLink(address)) return false;
        next = address;
        return true;
    }

    void accountStack(int value) {
        if (Region.LOW_RAM.contains(value, 1)) lowestSp = Math.min(lowestSp, value);
    }

    // Retain the carry from SIB arithmetic. An out-of-range address must
    // never wrap into ordinary RAM, even on a narrowed address bus.
    int jitAddress(int base, int index, int scale, int displacement) {
        long address = Integer.toUnsignedLong(base) + Integer.toUnsignedLong(index) * scale + displacement;
        return address >= 0 && address <= bus.addressLimit() ? (int) address : -1;
    }

    long jitRead(int address, int width) { return bus.tryReadRam(address, width); }
    boolean jitWrite(int address, int width, int value) { return bus.tryWriteRam(address, width, value); }

    /** Time still reaches the peripherals while the core is waiting for an edge. */
    public void idle(long cycles) {
        if (cycles < 0 || runnable() || status == Status.FAULTED || request != null)
            throw new IllegalStateException("Not asleep");
        ticks = Math.addExact(ticks, cycles);
        advance.accept(cycles);
    }

    public Step step(long available) {
        return executeOne(available, true);
    }

    /** Execute a task instruction without retaining a debugger record unless a trace is attached. */
    public void runInstruction(long available) {
        executeOne(available, false);
    }

    /** Execute one instruction or a hot straight-line prefix within the admitted task segment.
     * The scheduler must inspect every resume point, including an explicit YIELD between ALU ops. */
    public void runTaskStep(long available, int fence) {
        if (available < 0 || !runnable()) throw new IllegalStateException("CPU cannot step");
        if (!accelerate || !currentBlocks() || !eligible() || !runBlock(available, fence, false))
            perform(available, false);
    }

    /** Unlike a watchdog, a board tick is a time slice. Only the last single
     * instruction may run into the next slice. All MMIO remains an exit. */
    public void runFirmwareStep(long remaining) {
        if (remaining <= 0 || !runnable()) throw new IllegalStateException("CPU cannot step");
        if (!accelerate || !currentBlocks() || !eligible() || !runBlock(remaining, Integer.MAX_VALUE, true))
            perform(BoardBridge.MAX_HZ / 20, false);
    }

    private Step executeOne(long available, boolean stepping) {
        if (available < 0 || !runnable()) throw new IllegalStateException("CPU cannot step");
        return perform(available, stepping);
    }

    private Step perform(long available, boolean stepping) {
        budget = available;
        fetch = execution = extension = 0;
        opcode = -1;
        length = 0;
        executed = false;
        int vector = pending();
        int start = pc;
        bus.beginInstruction(pc);
        try {
            if (cancelled.getAsBoolean()) throw new CpuFault.Stop(FAULT_CANCELLED);
            if (vector >= 0) {
                enter(vector);
                start = pc;
                bus.beginInstruction(pc);
            }
            checkpoint = false;
            if (risc) {
                length = 4;
                next = pc + 4;
                int cost = riscFetch + bus.fetchWait(pc, 4);
                if (available < cost) throw new CpuFault.Stop(FAULT_WATCHDOG);
                fetch = cost;
                RiscExecution.execute(this, decodeRisc());
            } else {
                var insn = cisc.decode();
                fetch(insn.length());
                cisc.execute(insn);
            }
            pc = next;
        } catch (MemoryBus.Fault ex) {
            bus.bridge().fault(BoardBridge.CPU, (int) ex.address, ex.access, ex.reason);
            if (!dispatchFault()) fail(FAULT_SEGFAULT, ex.address, ex.bytes);
        } catch (EncodingException ex) {
            fail(FAULT_ILLEGAL_INSTRUCTION, -1, 0);
        } catch (CpuFault.Stop stop) {
            fail(stop.code, stop.address, stop.detail);
        }
        long elapsed = spent();
        ticks += elapsed;
        if (!stepping && observer == null) {
            advance.accept(elapsed);
            return null;
        }
        var cost = new Cycles(fetch, execution, bus.transferCycles(), bus.waitCycles(), extension);
        advance.accept(elapsed);
        var step = new Step(start, pc, opcode, length, executed, vector, cost, status, fault);
        if (observer != null) observer.accept(step);
        return step;
    }

    // The physical IVT works even while the guest edits its virtual page zero.
    // A missing handler or a second fault inside a handler stops the processor.
    private boolean dispatchFault() {
        if (frame != null || bus.serviceWindow() || spent() >= budget) return false;
        try {
            int entry = bus.inspect(4 * 4, 4);
            if (entry == 0 || entry == 0x64) return false;
            checkPc(entry);
            bus.bridge().epc(pc);
            frame = new Frame(flags);
            flags |= I;
            pc = entry;
            extension++;
            status = Status.RUNNING;
            return true;
        } catch (MemoryBus.Fault | CpuFault.Stop invalidVector) {
            return false;
        }
    }

    private void fail(CpuFault.Code code, long address, int detail) {
        fault = new CpuFault(code, pc, address, detail);
        status = Status.FAULTED;
    }

    private RiscWord decodeRisc() {
        // Firmware writes bump the executable revision. Keep the two tables
        // separate so a mask call cannot evict its return site in user TEXT.
        if (!bus.bridge().direct(pc, 4) || pc < Region.BIOS.base) return new RiscWord(bus.fetchWord(pc));
        var cache = riscWords;
        if (pc < Region.USER_ROM.base) {
            cache = firmwareWords;
            if (firmwareRevision != bus.codeRevision()) {
                java.util.Arrays.fill(cache, null);
                firmwareRevision = bus.codeRevision();
            }
        }
        int index = (pc >>> 2) & (cache.length - 1);
        var hit = cache[index];
        if (hit != null) {
            if (hit.pc == pc) return hit.word;
            if (hit.otherPc == pc && hit.other != null) return hit.other;
        }
        var word = new RiscWord(bus.fetchWord(pc));
        if (cache == firmwareWords || MemoryLayout.inUserRom(pc, 4)) cache[index] = new Decoded(pc, word, hit);
        return word;
    }

    private void fetch(int bytes) {
        length = bytes;
        next = pc + bytes;
        long cycles = Math.ceilDiv(bytes, bus.target().busBytes()) + bus.fetchWait(pc, bytes);
        require(cycles);
        fetch = cycles;
    }

    // RISC has fixed width, no repeated operands and a fixed memory form per opcode. An
    // inactive condition always costs one cycle. Keep arbitrary tracing schedules dynamic.
    void chargeRisc(RiscOp op, boolean active, boolean memory) {
        opcode = op.code();
        executed = active;
        long cycles = 1;
        if (active) {
            if (priced != schedule) {
                if (schedule != STANDARD && !schedule.immutable()) {
                    charge(op, true, true, memory, 0);
                    return;
                }
                java.util.Arrays.fill(riscFees, -1);
                priced = schedule;
            }
            cycles = riscFees[opcode];
            if (cycles < 0) {
                cycles = schedule.execute(op, bits(), true, memory, 0);
                if (cycles < 0) throw new IllegalStateException("Negative execution fee");
                riscFees[opcode] = cycles;
            }
        }
        require(cycles);
        execution = cycles;
    }

    void charge(InstructionSpec op, boolean active, boolean taken, boolean memory, long n) {
        opcode = op.code();
        executed = active;
        long cycles = active ? schedule.execute(op, bits(), taken, memory, n) : 1;
        if (cycles < 0) throw new IllegalStateException("Negative execution fee");
        require(cycles);
        execution = cycles;
    }

    private long spent() {
        return fetch + execution + bus.transferCycles() + bus.waitCycles() + extension;
    }

    void require(long cost) {
        if (cost < 0 || cost > budget - spent()) throw new CpuFault.Stop(FAULT_WATCHDOG);
    }

    public void chargeExtension(long cost) {
        require(cost);
        extension += cost;
    }

    void service(int number) {
        if (!bus.serviceWindow() && frame == null) {
            int entry = bus.inspect(5 * 4, 4);
            if (entry != 0 && entry != 0x60) {
                checkPc(entry);
                bus.bridge().service(number);
                bus.bridge().epc(next);
                frame = new Frame(flags);
                flags |= I;
                next = entry;
                return;
            }
        }
        services.invoke(this, number);
    }
    void checkpoint() { checkpoint = true; }
    boolean flag(int bit) { return (flags & bit) != 0; }
    void flags(int mask, int value) { flags = (flags & ~mask) | (value & mask); }

    void halt(boolean wait) {
        status = wait ? Status.WAITING : Status.HALTED;
        checkpoint = true;
    }

    int load(long address, int bytes) {
        require(bus.estimate(address, bytes, READ));
        return bus.read(address, bytes);
    }

    void store(long address, int bytes, int value) {
        require(bus.estimate(address, bytes, WRITE));
        bus.write(address, bytes, value);
    }

    void checkPc(long address) {
        if (risc && (address & 3) != 0) throw new CpuFault.Stop(FAULT_SEGFAULT, address, 4);
        bus.checkBlock(address, risc ? 4 : 1, FETCH);
    }

    void branch(long destination) {
        checkPc(destination);
        next = (int) destination;
        if (next <= pc) checkpoint = true;
    }

    void checkCall(long destination) {
        checkPc(destination);
        if (next > bus.addressLimit()) throw new CpuFault.Stop(FAULT_SEGFAULT, next, 0);
    }

    void call(int destination) {
        if (callObserver != null) callObserver.called(pc, destination);
        if (depth < 0xffff) depth++; // Saturating diagnostic counter, never a call gate.
        next = destination;
        checkpoint = true;
    }

    void returned() {
        if (depth > 0) depth--;
    }

    void validateRegister(int index, int value) {
        if (risc && index == 14 && (value < 0 || value > 0xffffff)) {
            throw new CpuFault.Stop(FAULT_SEGFAULT, Integer.toUnsignedLong(value), 0);
        }
        if (risc && index == 15) checkPc(Integer.toUnsignedLong(value));
    }

    void write(int index, int value) {
        if (risc && index == 15) {
            branch(Integer.toUnsignedLong(value));
        } else {
            if (risc && index == 14) validateRegister(index, value);
            if (index == sp) accountStack(value);
            r[index] = value;
        }
    }
}
