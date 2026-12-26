package io.github.muxue1230.mi.plc.runtime;

import io.github.muxue1230.mi.plc.cpu.Processor;
import io.github.muxue1230.mi.plc.cpu.Processor.Continuation;
import io.github.muxue1230.mi.plc.ir.MiIr.Task;
import io.github.muxue1230.mi.plc.runtime.PlcMachine.Receipt;

import java.util.List;

/** Round-robin task slices use the same physical CPU and the remainder of the periodic scan budget. */
final class TaskScheduler {
    private static final class State {
        final Task task;
        final int entry;
        boolean busy, done, fault, stopped, previous, yielded;
        int scans;
        Continuation suspended;

        State(Task task, int entry) {
            this.task = task;
            this.entry = entry;
        }

        void start() {
            busy = true;
            done = fault = stopped = yielded = false;
            scans = 0;
            suspended = null;
        }

        void finish(boolean timeout, boolean stop) {
            busy = yielded = false;
            fault = timeout;
            stopped = stop;
            done = !timeout && !stop;
            suspended = null;
        }
    }

    private final PlcMachine machine;
    private final Processor cpu;
    private final State[] states;
    private int cursor;

    TaskScheduler(PlcMachine machine) {
        this.machine = machine;
        cpu = machine.cpu;
        states = machine.layout.tasks().stream()
                .map(t -> new State(t, machine.layout.entries().get(t.routine()))).toArray(State[]::new);
    }

    void copyFrom(TaskScheduler previous) {
        if (previous.states.length != states.length) throw new IllegalArgumentException("Different task layout");
        cursor = previous.cursor;
        for (int i = 0; i < states.length; i++) {
            State src = previous.states[i], dst = states[i];
            dst.busy = src.busy;
            dst.done = src.done;
            dst.fault = src.fault;
            dst.stopped = src.stopped;
            dst.previous = src.previous;
            dst.yielded = src.yielded;
            dst.scans = src.scans;
            dst.suspended = src.suspended; // immutable, including register and stack images
        }
    }

    void waiting(java.util.Set<Processor.Request> out) {
        for (var s : states) {
            if (s.suspended != null && s.suspended.request() != null) out.add(s.suspended.request());
        }
    }

    int active() {
        int count = 0;
        for (var s : states) if (s.busy) count++;
        return count;
    }

    int savedBytes() {
        int count = 0;
        for (var s : states) if (s.suspended != null) count += s.suspended.stackBytes();
        return count;
    }

    void save(Binary.Writer w) {
        w.u16(cursor);
        w.u16(states.length);
        for (State s : states) {
            w.string(s.task.name());
            w.bool(s.busy);
            w.bool(s.done);
            w.bool(s.fault);
            w.bool(s.stopped);
            w.bool(s.previous);
            w.bool(s.yielded);
            w.i32(s.scans);
            w.bool(s.suspended != null);
            if (s.suspended != null) MachineSnapshot.continuation(w, s.suspended);
        }
    }

    /** Used only on a fresh scheduler. The caller installs it after the entire snapshot validates. */
    void load(Binary.Reader r) {
        cursor = r.u16();
        if (cursor >= Math.max(1, states.length) || r.u16() != states.length) {
            throw new IllegalArgumentException("Task list mismatch");
        }
        for (State s : states) {
            if (!s.task.name().equals(r.name())) throw new IllegalArgumentException("Task identity changed");
            s.busy = r.bool();
            s.done = r.bool();
            s.fault = r.bool();
            s.stopped = r.bool();
            s.previous = r.bool();
            s.yielded = r.bool();
            s.scans = r.i32();
            if (r.bool()) {
                s.suspended = MachineSnapshot.continuation(r);
                cpu.validate(s.suspended);
                var gate = machine.segments().at(s.suspended.pc());
                if (!s.busy || gate == null || s.yielded && !gate.yield()
                        || s.suspended.status() == Processor.Status.HALTED
                        || s.suspended.status() == Processor.Status.WAITING && s.suspended.request() == null) {
                    throw new IllegalArgumentException("Invalid task resume point");
                }
            }
            if (s.scans < 0 || (s.busy ? 1 : 0) + (s.done ? 1 : 0) + (s.fault ? 1 : 0) + (s.stopped ? 1 : 0) > 1
                    || s.suspended == null && (s.yielded || s.busy && s.scans != 0)) {
                throw new IllegalArgumentException("Invalid task state " + s.task.name());
            }
            publish(s);
        }
    }

    private void publish(State s) {
        machine.supply(s.task.busy(), s.busy ? 1 : 0);
        machine.supply(s.task.done(), s.done ? 1 : 0);
        machine.supply(s.task.fault(), s.fault ? 1 : 0);
        machine.supply(s.task.scans(), s.scans);
    }

    private void trigger(State s) {
        var task = s.task;
        boolean on = task.trigger() != null && machine.inspect(task.trigger()) != 0;
        int control = (int) machine.inspect(task.control());
        if (control != 0) machine.supply(task.control(), 0);
        if (control < 0) s.finish(false, true);
        else if (control > 0 || !s.busy && (on && !s.previous || task.continuous() && !s.fault && !s.stopped)) s.start();
        s.previous = on;
        if (s.busy && task.timeout() > 0 && s.scans >= task.timeout()) s.finish(true, false);
        publish(s);
    }

    void run(long deadline, List<Receipt> receipts) {
        for (var s : states) trigger(s);
        int start = cursor;
        Continuation main = null;
        for (int i = 0; i < states.length && cpu.ticks() < deadline; i++) {
            int index = (start + i) % states.length;
            State s = states[index];
            if (!s.busy) continue;
            if (main == null) main = cpu.suspend();
            if (s.suspended == null) cpu.enterTask(s.entry);
            else cpu.resume(s.suspended);
            cpu.scanEntry();
            s.scans++;
            if (machine.accept(receipts)) {
                s.yielded = execute(cpu, machine.segments(), deadline, s.yielded);
                machine.peak();
                if (cpu.fault() != null) return;
                machine.collect();
            }
            if (cpu.fault() != null) return; // the waiting task may have lost its reply mapping
            if (cpu.status() == Processor.Status.HALTED) s.finish(false, false);
            else s.suspended = cpu.suspend();
            publish(s);
        }
        if (main != null) cpu.resume(main);
        cursor = (start + 1) % states.length;
    }

    /** Run complete segments only. A refused segment leaves the PC and yield latch intact. */
    static boolean execute(Processor cpu, SegmentPlan plan, long deadline, boolean yielded) {
        long segmentEnd = deadline;
        while (cpu.runnable()) {
            int index = plan.locate(cpu.pc());
            var segment = cpu.inHandler() ? null : plan.segment(index);
            if (segment != null) {
                if (segment.yield() && !yielded) return true;
                if (segment.maximum() > deadline - cpu.ticks()) return yielded;
                yielded = false;
                segmentEnd = cpu.ticks() + segment.maximum();
            }
            cpu.runTaskStep(deadline - cpu.ticks(), plan.fence(index));
            assert cpu.ticks() <= segmentEnd : "Unaccounted task cycles at PC " + cpu.pc();
        }
        return yielded;
    }
}
