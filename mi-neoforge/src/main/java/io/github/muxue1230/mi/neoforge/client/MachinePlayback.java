package io.github.muxue1230.mi.neoforge.client;

/** One acoustic cell. Only observed changes in power can fire a contact or a brake.
 * Visibility, chunk lifetime and the sound engine's voice budget are independent. */
final class MachinePlayback {
    enum Cue { NONE, START, STOP }

    private boolean running, heard;
    private int lead, lockout;

    Cue update(boolean active, boolean changedOn, boolean changedOff, boolean selected, int leadTicks) {
        Cue cue = Cue.NONE;
        if (lockout > 0) lockout--;
        if (lead > 0) lead--;
        if (active && selected && !running && changedOn && lockout == 0) {
            cue = Cue.START;
            lead = leadTicks;
            lockout = 6;
        } else if (!active && running && changedOff && heard && selected && (lockout == 0 || lead > 0)) {
            cue = Cue.STOP;
            lockout = 6;
        }
        running = active;
        heard = active && selected;
        if (!heard) lead = 0;
        return cue;
    }

    boolean loop() { return heard && lead == 0; }
}
