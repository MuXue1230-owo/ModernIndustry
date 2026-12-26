## c mi:programmable_controller Zero-Basis MI-C Core
Start from zero programming experience and master variables, arithmetic pitfalls, control flow, bitwise register manipulation, functions, and fixed-width types.

### scan mi:water_pump First C Program & Scan Cycle
Pick **C** in the editor and keep `#!MI-PLC 2` and `#@language c`. Unlike desktop programs that exit after `main`, bare-metal MI-C runs `void scan(void)` (or `int main(void)`) automatically every `MI_SCAN(n)` ticks (default 1, range `1..20`):

1. **Input snapshot:** all connected device readings latch at scan entry so repeated reads inside one scan always agree.
2. **Atomic commit:** `mi_write*` writes into an output shadow table and applies atomically on clean return; a runtime fault cancels broken outputs.
3. **Safety habit:** point names must be compile-time string literals, and every external read should be guarded by `mi_valid("dev.POINT")`. Hover the trace below to check all 8 scans:

@example drain.c

### vars_ops mi:program_card Variables, Math & Int-Div Trap
Every C variable declares a **type** and **name**, and statements end with `;` (`//` line comment, `/* ... */` block comment):

- **Classic beginner trap—integer division:** dividing two `int`s truncates decimals! `3 / 4` evaluates to **`0`**, not `0.75`. Compute percentages via multiply-first `(level * 100) / capacity` (watching overflow), or cast explicitly `(float)level / (float)capacity`.
- **Modulo & shorthand:** `%` gives integer remainder; `n += 5` equals `n = n + 5`; `n++` increments by 1.
- **Comparisons & short-circuiting:** `==` tests equality (**never confuse `==` with assignment `=`**), `!=` tests inequality, `&&` / `||` / `!` evaluate left-to-right and stop early—making `mi_valid("a.X") && mi_read_bool("a.X")` completely safe when disconnected.

```c
#include <miplcstd.h>
MI_SCAN(4);

int pct_int;
float ratio_f;

void scan(void) {
    if (!mi_valid("tank.LEVEL")) return;
    int lvl = mi_read_i32("tank.LEVEL");
    pct_int = (lvl * 100) / 16000;
    ratio_f = (float)lvl / 16000.0f;
    mi_write_bool("pump.RUN", pct_int < 25);
}
```

### control_flow mi:sync_check_relay Branches, switch & Safe Loops
- **`if / else if / else`:** any nonzero value is true, zero is false; wrap multi-line bodies in `{ ... }`.
- **`switch (expr)`:** clean integer dispatch for state machines—end every branch with **`break;`** to avoid unintended fallthrough, and include `default:`.
- **Watchdog-safe loops:** `for`, `while`, and `do { ... } while` support `break` and `continue`. **Golden industrial rule:** never write `while (!ready) {}` waiting on an external sensor—it burns the entire scan budget and trips the watchdog! Poll across scans with `static` state instead.

```c
#include <miplcstd.h>
MI_SCAN(2);

static int step;
int sum_out;

void scan(void) {
    int acc = 0;
    for (int i = 1; i <= 10; i++) {
        if (i == 5) continue;
        acc += i;
    }
    sum_out = acc;
    switch (step) {
        case 0: mi_write_bool("fan.RUN", false); step = 1; break;
        case 1: mi_write_bool("fan.RUN", true);  step = 0; break;
        default: step = 0; break;
    }
}
```

### bitwise mi:integrated_circuit Bitwise Ops & Register Decoding
Hardware status registers pack multiple flags and fields into one 16/32-bit word. Master these five operations:

| Op | Idiom | Hardware use |
|---|---|---|
| AND `&` | `reg & 0xFF` | Mask low byte; test bit `k`: `(reg & (1u << k)) != 0` |
| OR `|` | `reg |= (1u << k)` | Set bit `k` without disturbing other bits |
| NOT `~` | `reg &= ~(1u << k)` | Clear bit `k` cleanly |
| XOR `^` | `reg ^= (1u << k)` | Toggle bit `k` or compute checksums |
| Shift `<< >>` | `val >> 12` | Extract upper fields; `<< k` multiplies by `2^k` |

**Worked decode:** reading `MI_FAULT_INFO` returns `0x00020103`. Low byte `info & 0xFF = 3` (permission fault); byte 1 `(info >> 8) & 0xFF = 1` (read); upper halfword `info >> 16 = 2` (Display IOMMU domain)!

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(2);

uint32_t fault_code, fault_op, fault_domain;

void scan(void) {
    uint32_t info = mi_reg_read(MI_FAULT_INFO);
    fault_code   = info & 0xFFu;
    fault_op     = (info >> 8) & 0xFFu;
    fault_domain = info >> 16;
}
```

### functions mi:program_card Functions, Value Pass & Stack Safety
Break repeated logic into clean helper functions:

- **Prototypes & `static`:** declare helpers before callers (or write prototypes at file top). Mark file-private helpers **`static`** to prevent name clashes and aid inlining.
- **Pass by value:** calling `f(x)` copies `x`, so modifying the parameter never changes the caller's variable—use pointers (`&x`, next chapter) when a function must update caller state.
- **Stack discipline:** each call pushes return address and locals onto the downward stack from `0xC000`. Avoid deep recursion and large stack-allocated arrays.

```c
#include <miplcstd.h>
MI_SCAN(2);

static int clamp_i(int v, int lo, int hi) {
    if (v < lo) return lo;
    if (v > hi) return hi;
    return v;
}

void scan(void) {
    int raw = mi_valid("kiln.TEMP") ? mi_read_i32("kiln.TEMP") : 0;
    int pct = clamp_i((raw - 200) / 10, 0, 100);
    mi_write_i32("valve.OPEN", pct);
}
```

### types mi:integrated_circuit Freestanding Data Model & Alignment
MI-C shares one consistent little-endian layout across all five RISC and CISC CPUs:

| Type | Bytes | Notes & natural alignment |
|---|---:|---|
| `_Bool`, `char` | 1 | `char` is **unsigned** (`0..255`); use `int8_t` / `signed char` for signed bytes |
| `short`, `uint16_t` | 2 | 16-bit little-endian integer, 2-byte aligned |
| `int`, `long`, `enum` | 4 | 32-bit two's-complement (`-2147483648..2147483647`), 4-byte aligned |
| `float` | 4 | IEEE 754 binary32; soft-float on no-FPU CPUs |
| Pointer (`T *`) | 4 | Guest bus address (24-bit flat bus; 16-bit on CISC II) |

**Unsupported:** `double`, `long long`, VLAs, function pointers, and `malloc`/`free`. Include `<stdint.h>` whenever exact bit width matters.

## memory mi:ram_1m Pointers, Arrays, Structs & Storage
Conquer the real heart of C: pointers, array decay, struct padding, union bit-punning, memory sections, and `volatile`.

### pointers mi:ram_1m Pointers Demystified: Address, & and *
One mental model explains every pointer: **memory is an array of numbered byte boxes, and a pointer simply holds a box's street address**.

- **`&x` (address-of):** returns the SRAM address where `x` lives (e.g. `0x8020`).
- **`int *p = &x;`:** stores `0x8020` in pointer `p`.
- **`*p = 99;` (dereference):** walks to `0x8020` and writes `99` straight into `x`.
- **Pointer arithmetic:** for `uint32_t *p` at `0x8020`, **`p + 1` equals `0x8024` (+ `sizeof(*p)` = 4 bytes)**—pointing to the next 32-bit word!
- **Safety:** use `const int *p` for read-only parameters and guard nullable pointers with `if (!p) return;`.

```c
#include <miplcstd.h>
MI_SCAN(2);

static void swap_i(int *a, int *b) {
    int tmp = *a;
    *a = *b;
    *b = tmp;
}

int lo_v, hi_v;

void scan(void) {
    lo_v = mi_valid("a.TEMP") ? mi_read_i32("a.TEMP") : 0;
    hi_v = mi_valid("b.TEMP") ? mi_read_i32("b.TEMP") : 0;
    if (lo_v > hi_v) swap_i(&lo_v, &hi_v);
}
```

### arrays_str mi:ram_1m Arrays, Pointer Decay & C Strings
- **Decay & bounds:** `uint16_t buf[8];` occupies 16 contiguous bytes and `buf[i]` equals `*(buf + i)`. Known-size arrays get automatic bounds checks; once passed as `const uint16_t *p`, an array decays to a bare pointer—**always pass `int count` alongside it**.
- **C strings:** null-terminated `char` arrays ending with `'\0'` (`"OK"` takes 3 bytes: `'O', 'K', 0`). Writing `my_strlen` and `zero_buf` by hand:

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(4);

static int my_strlen(const char *s) {
    int n = 0;
    while (s[n] != '\0') n++;
    return n;
}

static void zero_buf(uint32_t *dst, int count) {
    for (int i = 0; i < count; i++) dst[i] = 0;
}

static uint32_t hist[4];
int msg_len;

void scan(void) {
    msg_len = my_strlen("MI-PLC");
    zero_buf(hist, 4);
}
```

### structs_unions mi:circuit_board Struct Padding, Unions & Enums
- **Packing structs cleanly:** fields align to their own size and structs pad to their largest member. Reordering `uint8_t a; uint32_t b; uint8_t c;` into `uint32_t b; uint8_t a; uint8_t c;` shrinks the struct from **12 bytes to 8 bytes** (saving 33% SRAM!). Through a pointer, write `p->field` (`(*p).field`).
- **Union bit-inspection:** all members of a `union` start at offset 0, letting you inspect raw IEEE 754 `float` bits as a `uint32_t` with zero overhead:

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(2);

typedef union {
    float f;
    uint32_t u;
} FloatBits;

typedef struct {
    int32_t sum;
    uint16_t count;
    uint8_t fault;
} Meter;

static Meter m;
uint32_t raw_ieee;

void scan(void) {
    FloatBits fb;
    fb.f = mi_valid("boiler.TEMP") ? mi_read("boiler.TEMP") : 0.0f;
    raw_ieee = fb.u;
    m.sum += (int32_t)fb.f;
    m.count++;
}
```

### storage mi:fram_8 Five Memory Sections & volatile
Know where every byte lives before shipping long-running firmware:

- **`.text` (ROM code):** read-only compiled instructions.
- **`.rodata` (ROM constants):** `static const` tables and string literals stay in ROM, using **0 bytes of SRAM**.
- **`.data` / `.bss` (SRAM globals & `static`):** persist across scans; reset on power loss.
- **`.retain` (NVRAM):** mark with `MI_RETAIN` (`__mi_retain`) with EEPROM/FRAM fitted (main programs only, not B-slot BIOS).
- **Stack (`0xC000` downward):** return addresses, saved regs, and local variables.
- **Why hardware registers MUST be `volatile`:** without `volatile`, the compiler assumes memory changes only when your code writes it and can optimize a polling loop into a single cached read! `*(volatile uint32_t *)addr` guarantees every hardware bus access actually executes.

```c
#include <miplcstd.h>
MI_SCAN(4);

static const int THRESH[3] = {20, 50, 80};
MI_RETAIN int total_cycles;
static mi_edge run_edge;

void scan(void) {
    bool active = mi_valid("press.BUSY") && mi_read_bool("press.BUSY");
    if (mi_rising(&run_edge, active)) total_cycles++;
    mi_write_bool("alarm.RUN", total_cycles >= THRESH[2]);
}
```

## headers mi:circuit_board Preprocessor & Modular Headers
Write bug-free macros, leverage all seven standard headers, and structure multi-controller projects cleanly.

### preproc mi:circuit_board Preprocessor, Macro Traps & Target Flags
Supports `#define`, `#undef`, `#if`/`#elif`/`#else`/`#endif`, `#ifdef`/`#ifndef`, `#error`, `#pragma once`, `#pragma mi scan N`, `#` stringize, and `##` paste.

**Three macro hygiene rules:**

1. **Parenthesize every argument and the whole expression:** `#define MUL(a, b) ((a) * (b))` so `MUL(1+2, 3)` evaluates to `9`, not `7`.
2. **Avoid double evaluation:** `MAX(i++, 5)` increments `i` twice—prefer `static inline` functions whenever expressions have side effects.
3. **Wrap multi-statement macros in `do { ... } while (0)`** so `if (ok) MACRO(); else ...` always parses cleanly.

**Predefined target macros:** `__MI_PLC__` (1), `__STDC_HOSTED__` (0), `__MI_RISC__` / `__MI_CISC__`, `__MI_BITS__` (8/16/32), `__MI_FPU__` (0/1):

```c
#include <miplcstd.h>
#define CLAMP_HI(x, hi) ((x) > (hi) ? (hi) : (x))
#if __MI_FPU__
#define LOOP_STEPS 32
#else
#define LOOP_STEPS 8
#endif
MI_SCAN(2);
int cap_out;
void scan(void) {
    int v = mi_valid("line.LOAD") ? mi_read_i32("line.LOAD") : 0;
    cap_out = CLAMP_HI(v, LOOP_STEPS * 10);
}
```

### stdlib mi:rom_3 Seven Standard Headers & stdarg
Seven headers ship built in: `<miplcstd.h>`, `<stdint.h>`, `<stdbool.h>`, `<stddef.h>`, `<limits.h>`, `<math.h>` (`fabsf`, `sqrtf`, `roundf`, `fminf`, `fmaxf` on hardware FPU in Tier III), and `<stdarg.h>` (`va_list`, `va_start`, `va_arg`, `va_end`):

```c
#include <miplcstd.h>
#include <stdarg.h>
MI_SCAN(4);

static int sum_all(int count, ...) {
    va_list ap;
    va_start(ap, count);
    int total = 0;
    for (int i = 0; i < count; i++) total += va_arg(ap, int);
    va_end(ap);
    return total;
}

int check_sum;
void scan(void) { check_sum = sum_all(3, 10, 20, 30); }
```

### sharing mi:data_cable Header Architecture & Datapacks
- **Clean header discipline:** start every `.h` with `#pragma once`; keep macros, typedefs, `static inline` helpers and `extern` declarations in headers—never non-`static` variable definitions.
- **Local attachments (`#include "plant.h"`):** drag UTF-8 `.h` files into the editor; re-dropping updates them. Bundled with Copy Package and share codes, omitted from `.mirm` binary exports.
- **Server datapack headers (`#include <ns:path.h>`):** place at `data/<ns>/mi/plc_include/<path>.h` and run `/reload` (built-in sample: `<mi:control/hysteresis.h>`).
- **Quotas:** 32 KiB/file; 64 files & 128 KiB total each for local and server headers; 32,000 chars shared across editor source + local headers:

@example tank.c

## control mi:level_sensor Control Software & Embedded Patterns
Combine industrial blocks with timeout-safe state machines, O(1) ring buffers, fixed-point math, and non-blocking room/SPI drivers.

### io_fb mi:sync_check_relay I/O, Timers & Anti-Windup PID
`mi_timer`, `mi_edge`, and `mi_pid_state` are plain value structs you can pack into arrays to drive many identical lines:

- `mi_ton` / `mi_tof` advance by `mi_scan_ticks()`, keeping presets in ticks across `MI_SCAN` changes.
- `mi_rising` / `mi_falling` fire for one scan per transition (dedicated `mi_edge` per signal).
- `mi_pid` uses `dt = mi_scan_ticks() * 0.05f` seconds and freezes integration while saturated.

```c
#include <miplcstd.h>
MI_SCAN(2);

static mi_timer warm;
static mi_pid_state temp_pid;

void scan(void) {
    bool ok = mi_valid("kiln.TEMP");
    float pv = ok ? mi_read("kiln.TEMP") : 0.0f;
    bool ready = mi_ton(&warm, ok && pv > 400.0f, 40);
    float cmd = ready
        ? mi_pid(&temp_pid, 900.0f, pv, 0.4f, 0.05f, 0.02f, 0.0f, 100.0f)
        : 0.0f;
    mi_write("valve.OPEN", cmd);
}
```

### patterns mi:factory_controller FSMs, Ring Buffers & Fixed-Point
Three hallmarks of rock-solid embedded firmware:

1. **Timeout-guarded FSM:** bound every active wait with a tick counter so stuck valves or lost sensors always return to safe idle/fault.
2. **Power-of-two Ring Buffer:** choose length 8/16/32/64 and wrap via `(idx + 1) & (N - 1)` in constant O(1) time with zero division.
3. **Fixed-point math on no-FPU CPUs:** replace `x * 0.15f` with integer `(x * 38) >> 8` (`38/256 ≈ 0.148`) on CPU I / RISC II / CISC II to skip soft-float libraries and run 10× faster!

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(2);

#define RING_N 8
static int ring[RING_N];
static uint8_t wr;
enum { ST_IDLE, ST_RUN, ST_FAULT };
static int state = ST_IDLE;
static int hold;

void scan(void) {
    if (!mi_valid("tank.LEVEL")) { state = ST_FAULT; }
    else {
        ring[wr] = mi_read_i32("tank.LEVEL");
        wr = (uint8_t)((wr + 1) & (RING_N - 1));
    }
    int latest = ring[(wr - 1) & 7];
    if (state == ST_IDLE && latest < 2000) {
        state = ST_RUN; hold = 0;
    } else if (state == ST_RUN) {
        hold++;
        if (latest > 7000 || hold > 200) state = ST_IDLE;
    }
    mi_write_bool("pump.RUN", state == ST_RUN);
}
```

### room_spi mi:network_switch Control Room & SPI Drivers
- **Fleet calls:** `mi_plc_status` / `mi_plc_flash` / `mi_plc_start` / `mi_plc_stop` return `mi_plc_reply` asynchronously; always check `r.ok` before reading `r.control`, `r.current`, `r.transferring`, or `r.running`.
- **SPI frames:** `mi_spi(slot, frame)` covers analog (`MI_ADC_READ`/`MI_PWM_*`), NIC (`MI_NIC_*`) and HID (`MI_HID_*`). Only the last TX per slot commits per scan—never mix `mi_spi` and raw `0xF400`/`0xF800` writes on the same slot in one scan.

```c
#include <miplcstd.h>
MI_SCAN(2);

int adc_val, nic_rate;

void scan(void) {
    mi_spi_reply a = mi_spi(0, MI_ADC_READ);
    if (a.ok) adc_val = a.rx;
    mi_spi_reply n = mi_spi(1, MI_NIC_RATE);
    if (n.ok) nic_rate = n.rx;
}
```

## graphics mi:dot_matrix_display Graphics: Monochrome & GBR888
Drive the BIOS console, plot directly into split monochrome VRAM, and blast 640×360 true-color frames via DMA.

### console mi:dot_matrix_display Console API & Direct Split VRAM
- **BIOS console API:** `mi_screen(0/1/2)`, `mi_print`/`mi_putc`, `mi_pixel`/`mi_hline` (256 event bytes/scan: 1 B/char, 8 B/graphics op). See `scroll.c` below.
- **Direct 1-bpp VRAM plotting:** read `0xF040`/`0xF044` (seg 1 base/len) and `0xF048`/`0xF04C` (seg 2 base/len), verify `len1 + len2 == 28800`, and plot pixel `(x, y)` at byte offset `p = y * 80 + (x >> 3)` with bit mask `1u << (x & 7)` in segment 1 (`p < len1`) or segment 2 (`p - len1`).

@example scroll.c

### gbr888 mi:dot_matrix_display 640×360 True-Color GBR888 & DMA
True color packs **Green, Blue, Red** per pixel (stride `1,920` B/row, **691,200 B** total in physical SRAM; needs ≥ 1 MiB SRAM).

Write `MI_VIDEO_OFF` while rendering to prevent tearing, draw template rows through a 4 KiB MMU window at `0xA000`, blast all 360 rows with hardware DMA (`MI_DMA_GO`), then enable `MI_VIDEO_BASE` and `MI_VIDEO_GBR888` in one clean switch:

@example boot-gbr.c

## system mi:ram_64m Bare-Metal: MMU, Peripherals & BIOS
Drop below all abstractions to drive 4 KiB page tables, DMA/IOMMU sandboxes, on-chip timers/GPIO/UART, and B-slot C firmware.

### paging mi:ram_64m 256 MiB 4 KiB Paging & Clocks
Physical SRAM starts at `MI_RAM_BASE` (`0x10000000`) while C pointers are 24-bit (16-bit on CISC II)—**never** cast `0x10000000` to a C pointer! Reach memory beyond 656 KiB via 4 KiB MMU windows:

1. Write `MI_MMU + MI_PAGE_COUNT = 0` to disable before editing PTEs.
2. Fill 4-byte-aligned PTEs with `phys_page | MI_PAGE_R | MI_PAGE_W` (plus `MI_PAGE_X` for executable code).
3. Write `TABLE`, `FIRST`, and finally non-zero `COUNT`; close with `COUNT = 0` when done.
4. After raising `MI_CPU_HZ`, inspect `MI_RAM_HZ` to verify wait states `max(0, ceil(cpu_hz / ram_hz) - 1)`.

@example clock-page.c

### periph_dma mi:plc_backplane DMA, IOMMU & On-Chip Drivers
`mi_reg_read` / `mi_reg_write` (`*(volatile uint32_t *)addr`) give C direct control over all on-chip hardware:

- **DMA & IOMMU verification:** write `MI_DMA_SRC`, `MI_DMA_DST`, `MI_DMA_DESC` (`1..4096` B or `MI_DMA_X0_TX/RX`), then `MI_DMA_GO = 1` (reads `1` ok / `2` fault). Removing `W` from a `MI_IOMMU_COPY` destination page immediately yields `GO == 2` and pinpoints the blocked address in `MI_FAULT_ADDR`.
- **On-chip GPIO (`0xF240`), Timers (`0xF280`), UART (`0xF2C0`):** 32-bit aligned registers with write-1-to-clear (`w1c`) status flags. Pure C periodic Timer 0 driver:

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(1);

#define TMR0_BASE 0xF280
int ticks_fired;

void scan(void) {
    if (mi_reg_read(TMR0_BASE + 4) == 0) {
        mi_reg_write(TMR0_BASE + 4, 4000);
        mi_reg_write(TMR0_BASE + 8, 3);
    }
    if (mi_reg_read(TMR0_BASE + 12) & 1u) {
        mi_reg_write(TMR0_BASE + 12, 1);
        ticks_fired++;
    }
}
```

### bios_c mi:rom_3 B-Slot C BIOS & Board Handoff
Add `#@target bios` to flash C firmware into the B slot (runs at reset before MAIN):

1. **POST guard:** check `mi_bios_info(MI_HW_INSTALLED_RAM)` and call `mi_bios_hold(reason)` on failure (`boot.c`).
2. **Zero-rebuild clock boost:** raise `MI_CPU_HZ` with `MI_BOARD_CONTROL = MI_KEEP_CLOCK` so MAIN keeps clean initializers at full clock:

@example boot-clock.c

3. **Resident (`MI_RESIDENT`) & full handoff (`MI_KEEP_BOARD`):** run standalone kernels across ticks or hand live IVT, page tables and peripherals directly to MAIN.
4. **Pre-boot links & HID:** see `boot-link.c` and `boot-input.c` in purple *PLC Advanced Control*.

## interop mi:program_card C + ASM Interop, ABI & Tuning
Combine C's clarity with hand-tuned assembly kernels and profile every cycle.

### abi mi:risc_cpu_3 Calling Convention, --module & .map
Link assembly modules with C via `mi-plc-cli.jar --module` (declare `extern` in C, `.global` in assembly):

| Contract | MI-RISC ABI | MI-CISC ABI |
|---|---|---|
| Arguments | First 4 in `R0–R3`; extras pushed right-to-left (`[SP, #0]`) | All pushed right-to-left by caller, caller cleans (`SP+2` CISC II, `ESP+4` CISC III) |
| Scalar return | `R0` | `EAX` (CISC III); `AX` or `DX:AX` (CISC II) |
| Struct return | Caller passes hidden result-buffer pointer as arg 0 | Same—hidden pointer first |
| Callee-saved | `R4–R11`, `SP` | `EBX/BX`, `ESI/SI`, `EDI/DI`, `EBP/BP`, `SP` |

- Export `.map` files with `build --map out.map`; press **F8** in-game to jump straight to faulting source (including headers), or match `PC` against `.map` `LINE` records for binary `.mirm` images.

### perf mi:cisc_cpu_3 Cycle, Memory-Wall & ROM Tuning
Five practices that separate senior embedded engineers on 1–16 MHz boards:

1. **Eliminate accidental soft-float:** even `x * 0.5f` pulls in soft-float routines on CPU I / RISC II / CISC II—stick to fixed-point and shifts on Tier I/II, and unleash hardware `float` on Tier III.
2. **Strength reduction & ROM LUTs:** replace power-of-two divides with `>> k`, and store nonlinear curves in `static const` `.rodata` tables.
3. **Hardware block copies:** use `MI_DMA_*` (or CISC `REP MOVSD`/`ARR_*`) instead of byte loops for multi-KiB transfers.
4. **Beat the Memory Wall:** one legacy 1 MHz SRAM stick forces 15 wait cycles per beat on a 16 MHz CPU—keep hot variables in locals/registers and match SRAM speed across all slots.
5. **Slice heavy tasks:** keep safety interlocks in fast `scan()` and spread large inventories or frame renders across scans.
