package io.github.muxue1230.mi.machines.effect;

import java.util.HashMap;
import java.util.Map;

/** One active copy of an ambient cue per four-block cell. Quieter than
 * layering identical waveforms on tightly packed production lines. */
final class SoundSpacing<T> {
    static final int LIMIT = 24;
    private record Voice<T>(long cell, T sound) {}
    private final Map<Voice<T>, Long> until = new HashMap<>();
    private long last = Long.MIN_VALUE;

    boolean admit(long now, long cell, T sound, int duration) {
        if (now < last) until.clear();
        if (now != last) until.values().removeIf(end -> end <= now);
        last = now;
        if (until.size() >= LIMIT) return false;
        return until.putIfAbsent(new Voice<>(cell, sound), now + duration) == null;
    }
}
