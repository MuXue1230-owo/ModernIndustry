#ifndef MI_CONTROL_HYSTERESIS_H
#define MI_CONTROL_HYSTERESIS_H
#include <miplcstd.h>

/* Keep the prior output between thresholds. Invalid thresholds fail closed. */
static inline bool mi_hysteresis(bool previous, float sample, float low, float high) {
    if (low >= high || sample <= low) return false;
    return sample >= high || previous;
}

#endif
