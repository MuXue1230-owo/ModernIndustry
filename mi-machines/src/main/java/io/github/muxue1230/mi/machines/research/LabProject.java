package io.github.muxue1230.mi.machines.research;

import io.github.muxue1230.mi.machines.research.Prototype.Mode;
import io.github.muxue1230.mi.machines.research.Prototype.Subject;
import net.minecraft.nbt.CompoundTag;

/** One lab's notebook for one subject. A draft never implies a paid trial or a right to print. */
public final class LabProject {
    private final Subject subject;
    private Prototype draft, reference;
    private int revision, passed, serial;
    private boolean started;
    private int lastCode, lastMode;
    private boolean lastPass;

    public LabProject(Subject subject) {
        this.subject = subject;
        draft = reference = subject.original();
    }

    public Prototype draft() { return draft; }
    public int revision() { return revision; }
    public int passed() { return passed; }
    public boolean started() { return started; }
    public boolean available(Mode mode) {
        return started && subject.modes().contains(mode) && (passed & mode.prerequisite()) == mode.prerequisite();
    }

    public void saveDraft(Prototype design, Prototype other) {
        if (design.subject() != subject || other.subject() != subject) throw new IllegalArgumentException("Subject mismatch");
        draft = design;
        reference = other;
        revision++;
    }

    public void start() {
        if (!started) {
            started = true;
            revision++;
        }
    }

    /** An existing CPU II dossier can resume the project once. The old dossier stays in its slot. */
    public void restoreProcessor() {
        if (subject != Subject.CPU || (passed & Mode.STANDARD.bit()) != 0) return;
        started = true;
        passed |= Mode.STANDARD.bit();
        saveDraft(subject.original().with(0, 1), subject.original());
    }

    public void record(Experiment test, Prototype other) {
        if (!available(test.mode())) throw new IllegalStateException("Missing prerequisite");
        saveDraft(test.design(), other);
        serial++;
        lastCode = draft.code();
        lastMode = test.mode().ordinal();
        lastPass = test.pass();
        if (lastPass) passed |= test.mode().bit();
    }

    public CompoundTag save() {
        CompoundTag out = new CompoundTag();
        out.putInt("rev", revision);
        out.putBoolean("started", started);
        out.putInt("passed", passed);
        out.putInt("draft", draft.code());
        out.putInt("ref", reference.code());
        if (serial > 0) {
            out.putInt("serial", serial);
            out.putInt("last", lastCode);
            out.putInt("mode", lastMode);
            out.putBoolean("pass", lastPass);
        }
        return out;
    }

    private Prototype read(CompoundTag tag, String key) {
        int code = tag.getInt(key);
        return tag.contains(key) && code >= 0 && code < subject.combinations ? new Prototype(subject, code) : subject.original();
    }

    public void load(CompoundTag tag) {
        revision = tag.getInt("rev");
        draft = read(tag, "draft");
        reference = read(tag, "ref");
        started = tag.getBoolean("started");
        passed = 0;
        for (Mode m : subject.modes()) {
            if (available(m) && (tag.getInt("passed") & m.bit()) != 0) passed |= m.bit();
        }
        serial = started ? Math.max(0, tag.getInt("serial")) : 0;
        lastCode = read(tag, "last").code();
        lastMode = tag.getInt("mode");
        if (lastMode < 0 || lastMode >= Mode.values().length || !subject.modes().contains(Mode.values()[lastMode])) serial = 0;
        lastPass = tag.getBoolean("pass");
    }

    public void importDraft(int code) {
        if (code >= 0 && code < subject.combinations && code != draft.code()) {
            saveDraft(new Prototype(subject, code), draft);
        }
    }
}
