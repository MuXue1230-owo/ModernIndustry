package io.github.muxue1230.mi.machines.gui.client;

import io.github.muxue1230.mi.machines.research.Experiment;
import io.github.muxue1230.mi.machines.research.Prototype;
import io.github.muxue1230.mi.machines.research.Prototype.Mode;
import io.github.muxue1230.mi.machines.research.Prototype.Subject;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayDeque;

/** Local edits survive subject changes. Replaying a trace never sends packets. */
final class LabDraft {
    private record Pair(Prototype work, Prototype reference) {}
    private final ArrayDeque<Pair> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    final Subject subject;
    private Pair base;
    Prototype work, reference;
    Mode mode = Mode.STANDARD;
    Experiment trace, overlay;
    boolean compare, conflict, playing;
    int revision, step, probe, tool, speed = 1;

    LabDraft(Subject subject, CompoundTag project) {
        this.subject = subject;
        sync(project, true);
    }

    private Pair pair() { return new Pair(work, reference); }
    boolean dirty() { return !pair().equals(base); }
    boolean canUndo() { return !undo.isEmpty(); }
    boolean canRedo() { return !redo.isEmpty(); }

    void sync(CompoundTag project, boolean reload) {
        int rev = project.getInt("rev");
        if (!reload && revision == rev) return;
        Pair remote = new Pair(new Prototype(subject, project.getInt("draft")), new Prototype(subject, project.getInt("ref")));
        if (!reload && !remote.equals(pair()) && dirty()) {
            conflict = true;
            return;
        }
        revision = rev;
        conflict = false;
        base = remote;
        if (reload || !remote.equals(pair())) {
            undo.clear();
            redo.clear();
            set(remote);
        }
    }

    private void set(Pair next) {
        work = next.work;
        reference = next.reference;
        simulate();
    }

    private void simulate() {
        trace = Experiment.run(work, mode);
        overlay = Experiment.run(reference, mode);
        var fail = trace.failure();
        step = fail == null ? trace.length() - 1 : fail.step();
        probe = fail == null ? Math.min(probe, subject.probes - 1) : fail.probe();
        playing = false;
    }

    void select(Mode mode) {
        this.mode = mode;
        simulate();
    }

    void edit(Prototype design, Prototype other) {
        if (design.subject() != subject || other.subject() != subject) throw new IllegalArgumentException();
        Pair next = new Pair(design, other);
        if (pair().equals(next)) return;
        if (undo.size() == 64) undo.removeFirst();
        undo.addLast(pair());
        redo.clear();
        set(next);
    }

    void edit(Prototype design) { edit(design, reference); }
    void cloneWork() {
        edit(work, work);
        compare = true;
    }

    void history(boolean forward) {
        var from = forward ? redo : undo;
        if (from.isEmpty()) return;
        (forward ? undo : redo).addLast(pair());
        set(from.removeLast());
    }

    void seek(int n) {
        step = Math.clamp(n, 0, trace.length() - 1);
        playing = false;
    }

    void play() {
        if (step == trace.length() - 1) step = 0;
        playing = !playing;
    }

    void tick() {
        if (!playing) return;
        step = Math.min(trace.length() - 1, step + speed);
        if (step == trace.length() - 1) playing = false;
    }
}
