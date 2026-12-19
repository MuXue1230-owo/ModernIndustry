#ifndef MIPLCSTD_H
#define MIPLCSTD_H
#include <stdint.h>
#include <stdbool.h>

/* A program has one void scan(void) or int main(void) entry. The controller
 * calls it once per scan, or once at reset for a #@target bios chip.
 * Only applications may use MI_RETAIN with a fitted EEPROM/FRAM. */
#define MI_RETAIN __mi_retain
#define MI_SCAN(ticks) __mi_scan(ticks)

/* A point is a string literal such as "rig.FLOODED" or "drain.RUN".
 * Reads see the scan snapshot. Writes update the output shadow table. */
bool  mi_valid(const char *point);
float mi_read(const char *point);
int   mi_read_i32(const char *point);
bool  mi_read_bool(const char *point);
void  mi_write(const char *point, float value);
void  mi_write_i32(const char *point, int value);
void  mi_write_bool(const char *point, bool value);
int   mi_scan_ticks(void);

/* Basic board information. Selectors 10 and 11, Main ROM access and the boot
 * decision are only available to a factory controller's B-bank firmware. */
#define MI_HW_ISA 0
#define MI_HW_BITS 1
#define MI_HW_FPU 2
#define MI_HW_ROM_BYTES 3
#define MI_HW_RAM_BYTES 4
#define MI_HW_NVRAM_BYTES 5
#define MI_HW_RESCUE_BYTES 6
#define MI_HW_EXPANSION_MASK 7
#define MI_HW_INSTALLED_RAM 8
#define MI_HW_VRAM_BYTES 9
#define MI_HW_MAIN_CAPACITY 10
#define MI_HW_MAIN_BYTES 11
int mi_bios_info(int selector);
int mi_bios_main(int offset);
int mi_bios_rescue(int offset);
/* Nonzero holds the board at POST. Zero hands off to the main ROM on return. */
void mi_bios_hold(int reason);

/* BIOS display. Output commits with the scan. mi_print expects a UTF-8 literal.
 * Up to 256 event bytes per scan. A text byte costs one byte, a video command eight. */
void mi_putc(int byte_value);
void mi_print(const char *literal);
void mi_bios_video(int command, int x, int y, int end);

#define MI_SCREEN_BIOS 0
#define MI_SCREEN_TEXT 1
#define MI_SCREEN_CLEAR 2
#define MI_SCREEN_WIDTH 640
#define MI_SCREEN_HEIGHT 360

static inline void mi_screen(int mode) {
    if (mode >= 0 && mode <= MI_SCREEN_CLEAR) mi_bios_video(mode, 0, 0, 0);
}

void mi_pixel(int x, int y, bool lit);
/* The last column is inclusive. Invalid spans leave the screen unchanged. */
void mi_hline(int x, int y, int end, bool lit);

typedef struct {
    int elapsed;
    bool active;
} mi_timer;

typedef struct {
    bool previous;
} mi_edge;

typedef struct {
    float sum;
    float previous;
    bool initialized;
} mi_pid_state;

static inline float mi_clamp(float x, float low, float high) {
    return x < low ? low : (x > high ? high : x);
}

static inline bool mi_rising(mi_edge *edge, bool input) {
    bool pulse = input && !edge->previous;
    edge->previous = input;
    return pulse;
}

static inline bool mi_falling(mi_edge *edge, bool input) {
    bool pulse = !input && edge->previous;
    edge->previous = input;
    return pulse;
}

/* Call once per scan. Presets are in game ticks. */
static inline bool mi_ton(mi_timer *timer, bool input, int preset) {
    if (!input) timer->elapsed = 0;
    else if (timer->elapsed < preset) {
        int remaining = preset - timer->elapsed;
        timer->elapsed += remaining < mi_scan_ticks() ? remaining : mi_scan_ticks();
    }
    timer->active = input && timer->elapsed >= preset;
    return timer->active;
}

static inline bool mi_tof(mi_timer *timer, bool input, int preset) {
    if (input) {
        timer->elapsed = 0;
        timer->active = true;
    } else if (timer->active) {
        int remaining = preset - timer->elapsed;
        if (remaining > 0) timer->elapsed += remaining < mi_scan_ticks() ? remaining : mi_scan_ticks();
        timer->active = timer->elapsed < preset;
    }
    return timer->active;
}

/* Time in seconds. Freeze the integral while saturation would increase. */
static inline float mi_pid(mi_pid_state *state, float setpoint, float actual,
                           float kp, float ki, float kd, float low, float high) {
    float dt = mi_scan_ticks() * 0.05f;
    float e = setpoint - actual;
    float delta = state->initialized ? (e - state->previous) / dt : 0.0f;
    float next = state->sum + ki * e * dt;
    float out = kp * e + next + kd * delta;
    if (!((out > high && e > 0) || (out < low && e < 0))) state->sum = next;
    state->previous = e;
    state->initialized = true;
    return mi_clamp(out, low, high);
}

#endif
