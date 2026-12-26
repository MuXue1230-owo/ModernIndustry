#ifndef MIPLCSTD_H
#define MIPLCSTD_H
#include <stdint.h>
#include <stdbool.h>

/* A program has one void scan(void) or int main(void) entry. The controller
 * calls it once per scan. A #@target bios chip runs on reset and can opt into
 * additional calls for input requests after boot.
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

/* These calls yield to the world and return on a subsequent scan. A device
 * is a unique station label (string literal). Check ok before using a reply.
 * accepted means queued, current means the main image now matches LIB. */
typedef struct {
    int ok, err, group, running, fault, enabled, current, transferring;
    int accepted, control, rate, wireless, sent, total, ticks, failed;
} mi_plc_reply;

mi_plc_reply mi_plc_status(const char *device);
mi_plc_reply mi_plc_flash(const char *device);
mi_plc_reply mi_plc_start(const char *device);
mi_plc_reply mi_plc_stop(const char *device);

/* Select X0 or X1. The high nibble is the command, the low 12 bits its
 * argument. A register write and a call share one frame per slot per scan. */
typedef struct {
    int ok, err, rx, clocks, card;
} mi_spi_reply;

mi_spi_reply mi_spi(int slot, int frame);

#define MI_SPI_ID 0x0000
#define MI_ADC_READ 0x1000
#define MI_PWM_PERIOD 0x2000
#define MI_PWM_DUTY 0x3000
#define MI_PWM_READ_PERIOD 0x4000
#define MI_PWM_READ_DUTY 0x5000
#define MI_NIC_RATE 0x1000
#define MI_NIC_MEMBERS 0x2000
#define MI_NIC_PENDING 0x3000
#define MI_NIC_SENT_LO 0x4000
#define MI_NIC_SENT_HI 0x5000
/* Select reciprocal 12-bit addresses locally. Zero disables that direction.
 * A SEND returning 0 keeps the TX buffer for an explicit retry or ABORT. */
#define MI_NIC_ADDRESS 0x6000
#define MI_NIC_PEER 0x7000
#define MI_NIC_PUSH 0x8000
#define MI_NIC_SEND 0x9000
#define MI_NIC_LENGTH 0xa000
#define MI_NIC_POP 0xb000
#define MI_NIC_DROP 0xc000
#define MI_NIC_ABORT 0xd000
#define MI_NIC_COUNT 0xe000
#define MI_NIC_MTU 256
#define MI_NIC_DEPTH 4

/* Keyboard and pointer slave. POP consumes one edge. Other commands are
 * level reads, independent of the FIFO. A key number is a GLFW key token. */
#define MI_HID_ID 0x3101
#define MI_HID_POP 0x1000
#define MI_HID_STATUS 0x2000
#define MI_HID_KEY 0x3000
#define MI_HID_BUTTONS 0x4000
#define MI_HID_X 0x5000
#define MI_HID_Y 0x6000
#define MI_HID_ACTIVE 0x8000
#define MI_HID_OVERFLOW 0x4000
#define MI_HID_DEPTH 64
/* POP high nibble denotes the edge. Wheel counts use signed 12-bit data. */
#define MI_HID_DOWN 0x1000
#define MI_HID_UP 0x2000
#define MI_HID_BUTTON_CHANGE 0x3000
#define MI_HID_WHEEL 0x4000
#define MI_HID_HORIZONTAL 0x5000
#define MI_HID_RELEASE_ALL 0x6000
#define MI_HID_RESYNC 0x6001

/* The board exposes little-endian 32-bit registers. Firmware owns every mapping.
 * PTE = 4 KiB physical page base | flags. Write COUNT last, zero disables it.
 * RAM_BASE is a physical address for PTEs, DMA and scanout, never a C pointer. */
#define MI_MMU 0xf300
#define MI_IOMMU_COPY 0xf310
#define MI_IOMMU_DISPLAY 0xf320
#define MI_IOMMU_X0 0xf330
#define MI_IOMMU_X1 0xf340
#define MI_PAGE_TABLE 0
#define MI_PAGE_FIRST 4
#define MI_PAGE_COUNT 8
#define MI_PAGE_SIZE 4096
#define MI_PAGE_R 1
#define MI_PAGE_W 2
#define MI_PAGE_X 4
#define MI_FAULT_ADDR 0xf350
#define MI_FAULT_INFO 0xf354
#define MI_EPC 0xf358
#define MI_SERVICE 0xf35c
#define MI_DMA_SRC 0xf360
#define MI_DMA_DST 0xf364
#define MI_DMA_DESC 0xf368
#define MI_DMA_GO 0xf36c
#define MI_DMA_X0_TX 0x10002
#define MI_DMA_X0_RX 0x20002
#define MI_DMA_X1_TX 0x30002
#define MI_DMA_X1_RX 0x40002
#define MI_VIDEO_FORMAT 0xf370
#define MI_VIDEO_BASE 0xf374
#define MI_VIDEO_AUTO 0
#define MI_VIDEO_MONO 1
#define MI_VIDEO_GBR888 2
#define MI_VIDEO_OFF 3
#define MI_CPU_HZ 0xf380
#define MI_CPU_MAX 0xf384
#define MI_RAM_HZ 0xf388
#define MI_RAM_BYTES 0xf38c
#define MI_BOARD_CONTROL 0xf390
#define MI_PANEL_PINS 0xf394
#define MI_CPU_RATED 0xf398
#define MI_PANEL_CONNECTED 1
#define MI_DEBUG_PIN 2
#define MI_RESIDENT 1
#define MI_KEEP_BOARD 2
#define MI_KEEP_CLOCK 4
#define MI_MEDIA_LENGTH 0xf3a0
#define MI_MEDIA_MAIN 0x01000000
#define MI_MEDIA_LIB 0x01040000
#define MI_MEDIA_BOOT 0x01080000
#define MI_MEDIA_RESCUE 0x010c0000
#define MI_RAM_BASE 0x10000000

static inline uint32_t mi_reg_read(int address) {
    return *(volatile uint32_t *)address;
}
static inline void mi_reg_write(int address, uint32_t value) {
    *(volatile uint32_t *)address = value;
}

/* Basic board information. Selectors 10 through 13 and the handoff commands
 * describe the removable B-bank reset ABI. Chip windows remain physical. */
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
#define MI_HW_LIB_BYTES 12
#define MI_HW_CODE_BITS 13
/* At reset INPUT_SLOT is -1. An enabled service re-enters scan() with its own slot
 * and the MAIN request. Only an explicit reply reaches MAIN. */
#define MI_HW_INPUT_SLOT 14
#define MI_HW_INPUT_FRAME 15
#define MI_INPUT_X0 1
#define MI_INPUT_X1 2
int mi_bios_input_enable(int slots);
void mi_bios_input_reply(int word);
int mi_bios_info(int selector);
int mi_bios_main(int offset);
int mi_bios_lib(int offset);
int mi_bios_rescue(int offset);
/* Nonzero holds the board at POST. Zero hands off to the main ROM on return. */
void mi_bios_hold(int reason);

/* B bank only. Keep one contiguous installed SRAM range through the next MAIN POST. */
int mi_bios_keep_address(int address);
int mi_bios_keep_bytes(int length);
static inline int mi_bios_keep(int address, int length) {
    mi_bios_keep_address(address);
    return mi_bios_keep_bytes(length);
}

/* At reset a B-bank TX waits for a powered board tick. Inside the input service one
 * transfer on the selected HID socket can complete within the current request. */
static inline int mi_bios_spi(int slot, int frame) {
    if (slot < 0 || slot > 1 || frame < 0 || frame > 65535 || mi_bios_info(MI_HW_MAIN_BYTES) < 0) return -1;
    if ((mi_bios_info(MI_HW_EXPANSION_MASK) & (1 << slot)) == 0) return -1;
    if (mi_bios_info(MI_HW_CODE_BITS) == 32) {
        volatile uint32_t *wide = (volatile uint32_t *)(slot == 0 ? 0xf500 : 0xf900);
        wide[3] = 3;
        wide[1] = (uint32_t)frame;
        if ((wide[3] & 3) != 1) return -1;
        return (int)wide[2];
    }
    volatile uint16_t *port = (volatile uint16_t *)(slot == 0 ? 0xf400 : 0xf800);
    port[3] = 3;
    port[1] = (uint16_t)frame;
    if ((port[3] & 3) != 1) return -1;
    return port[2];
}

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
