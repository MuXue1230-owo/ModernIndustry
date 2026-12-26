package io.github.muxue1230.mi.neoforge.client;

/** State for exactly one machine. Arrival and chunk load are not a change in power. */
final class MachinePlayback {
    enum Cue { NONE, START, STOP }

    private boolean observed, running;
    private int lead;

    Cue update(boolean active, boolean audible, int leadTicks) {
        Cue cue = Cue.NONE;
        if (lead > 0) lead--;
        if (observed && audible && active != running) {
            cue = active ? Cue.START : Cue.STOP;
            lead = active ? leadTicks : 0;
        }
        observed = audible;
        running = active;
        if (!audible) lead = 0;
        return cue;
    }

    boolean loop() { return observed && running && lead == 0; }
}
