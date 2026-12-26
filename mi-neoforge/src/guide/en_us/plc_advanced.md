## factory mi:factory_controller Factory Controller, Orders & Stock

Factory Controllers offer 4× the default scan and call budgets of a plain PLC for the same CPU, plus a built-in order book, LIB slot and X0/X1 expansion slots.

### orders mi:inventory_sensor Order Book & Async CALL

Enter `mi:steel_plate 9 1 12` on the Order page (item, qty, priority, deadline minutes; `-id` deletes). Every `CALL("mi:...")` runs on the main server thread and returns its receipt on a **subsequent scan**—always check `OK` before reading fields:

```mixed
orders := CALL("mi:order_count");
IF orders.COUNT > 0 THEN
  head := CALL("mi:order_read", INDEX := 0);
  IF head.OK THEN
    need := head.REMAIN;
    due := head.DEADLINE;
  END_IF;
END_IF;
```

**Built-in data commands:**

- Orders: `mi:order_count`, `mi:order_read(INDEX)` (priority/deadline sorted: `ID`, `ITEM`, `QTY`, `REMAIN`, `DEADLINE`), `mi:order_deliver(ID, QTY)` (`OK`, `FINISHED`).
- Recipes & dispatch: `mi:recipe_query(ITEM, RECIPE)`, `mi:recipe_input(...)`, `mi:dispatch(DEVICE, RECIPE, QTY)`, `mi:item_id(ITEM)`.
- Plant ops: `mi:device_status(DEVICE)`, `mi:energy_status(DEVICE)`, `mi:maintain(DEVICE, PART)`, `mi:inventory_count(DEVICE, ITEM)`.

**Unconfirmed requests (`PLC_REQUEST_UNCONFIRMED`):** if power drops mid-delivery, disconnect the trigger input, enter `?7` (your order ID) in the receiving controller's order box to inspect delivered/remaining/last posted qty, then `?` to return. Fix startup logic before clicking **Reviewed, Reset** and stepping once.

### stock mi:inventory_sensor Two-Phase Reservations & Concurrency

**Why not check inventory count and then dispatch directly?** If two PLCs inspect a 10-ingot chest on the same tick, both see ≥ 8 and dispatch simultaneously—starving one line. That is a textbook **TOCTOU concurrency race**.

The distributed-systems fix is **TTL-leased two-phase commit**: call `mi:inventory_reserve` (60 s lease auto-expires to prevent deadlocks; accounting lock only), then atomically pull via `mi:inventory_commit` with `r.ID` (all-or-nothing), or cancel via `mi:inventory_release`. Load 20 iron ingots into a chest with inventory sensor `warehouse` and step through `stage`:

```mixed
VAR stage : INT; END_VAR
IF stage = 0 THEN
  r := CALL("mi:inventory_reserve", DEVICE := "warehouse", ITEM := "minecraft:iron_ingot", QTY := 3);
  IF r.OK THEN
    stage := 1;
  ELSIF r.ERR THEN
    stage := -1;
  END_IF;
END_IF;

IF stage = 1 THEN
  c := CALL("mi:inventory_commit", DEVICE := "warehouse", ID := r.ID);
  IF c.OK AND c.STATUS = 0 THEN
    stage := 2;
  ELSIF c.ERR OR c.STATUS <> 0 THEN
    stage := -2;
  END_IF;
END_IF;
```

Step 1 reserves (20 still in chest); step 2 commits `r.ID` (17 left, 3 dropped above); step 3 latches `stage = 2`. Only the originating controller in the same boot generation and same dimension may commit its `ID`.

### mill mi:blast_furnace_controller Steel Line On-Demand

Enable the bundled `mi_examples` data pack and wire mining → crushing → flotation → DRI → EAF → caster → flat stand → shear into a dedicated empty barrel monitored by inventory sensor `dock`.

Load the four official examples and bind real labels:

- PLC 1 (`mining_pit_interlock`): `rig` mining rig + `drain` pump (authorized; 4 picks in maintenance port).
- PLC 2 (`auto_maintenance`): `crusher` jaw crusher (2 jaw plates).
- PLC 3 (`turbine_service`): `drive` gas turbine (16 superalloy blades + 8 copper coils; back chunk loader with storage for 4 min of dual service).
- Factory Controller (`steel_orders`): `furnace` EAF, `stand` rolling stand (3 electrodes, 1 flat roll) and `dock`.

Submit `mi:steel_plate 9 1 12` (starts `LEAD` = 220 s before due). **Delivery only records count—plates stay in the barrel**, so a second 9-plate order requires 18 plates total. Stop, empty the barrel and reset between campaigns.

### tasks mi:ram_2 Background TASKs & Scan Budgets

At steady 20 TPS, logical throughput equals `avg_cycles_used × 20 ÷ scan_ticks` (divide by 1,000,000 for MHz). Idle ticks between scans never carry budget forward.

**Measure 1 MHz live:** fit a Factory Controller with RISC III, 32 KiB ROM and 64 KiB SRAM and run:

```st
SCAN 1
sum := 0;
FOR i := 1 TO 1470 DO
    sum := sum + i;
END_FOR;
frames := frames + 1;
```

Default tariffs cost 50,039 cycles/scan (~1.001 MHz), well under the central 196,608 cap. Moving to a plain PLC (49,152 cap) requires trimming the loop to 512 or splitting long audits into resumable background **`TASK`s** while keeping safety interlocks in the periodic scan. Another PLC can read `line.SCAN_USED` and `line.SCAN_CAP`.

## room mi:factory_controller PLC Server Rooms & Fast Trunks

One Factory Controller manages up to **64 paired PLCs across 8 groups** with staged testing, remote LIB flashing and synchronized frame debugging.

### setup mi:factory_controller Pairing 64 Stations & Flashing

1. **Stage the master image:** compile, flash and single-step on a compatible test PLC, then move that plain ROM into the central controller's **`LIB`** slot (keep the central program in Main; swapping chips stops the controller).
2. **Three-tier slave consent:** on each slave PLC open **Room Pairing**, select the central controller and choose:
   - **Manual management only:** UI stop, flash, step and live inspection.
   - **Allow current program to flash:** binds to the central program's digest for stopped remote flashing (revoked automatically if the central program changes).
   - **Allow program flash & start/stop:** adds `plc_start` / `plc_stop` authority.
3. **Group & flash:** assign groups 1–8 and operate up to 16 stations at a time. Stop first, then **Flash ROM**: transfers carry compiled `.mirm` only (preserving local bindings; no source/debug maps). New images replace old chips only after passing POST; interrupted transfers leave finished units untouched and aborted units on their previous image. Use dual-ISA FAT images for mixed RISC/CISC racks.

### inspect mi:factory_controller Pinned-Frame Diff & Batch Step

Load the counter below onto two stopped slave PLCs, then open **PLC Room → Inspect** on the Factory Controller:

```st
VAR n : INT; END_VAR
n := n + 1;
```

1. **Watch up to four items:** enter comma-separated expressions (`n, levels[2], in:rig.FLOODED, out:drain.RUN`, or leave blank for hardware telemetry), refreshed every 10 ticks. `T` is world tick, `#` each station's scan count; `—` missing, `∅` invalid input, `!` invalid read, strings truncate at 47 chars.
2. **Pin baseline:** click **Pin Baseline** to highlight any change in amber and errors/missing points in red; hover for baseline, PC, stack peak and missing inputs; **Copy** exports the whole group as TSV.
3. **Batch single-step:** select stopped stations in the room list and confirm **Step**. **Stepping drives real outputs and later faults never roll back earlier writes**—disconnect hazardous machinery first.

### deploy mi:rom_2 Automated Flashing & Start/Stop

On a safe bench with a NIC in X0, master ROM in LIB and `line` granted **Allow program flash & start/stop**, run an automated deploy-and-test state machine:

```st
SCAN 2
VAR stage : INT; END_VAR
s := CALL("mi:plc_status", DEVICE := "line");
IF s.OK AND s.CONTROL AND NOT s.TRANSFERRING AND NOT s.FAILED THEN
  IF stage = 0 AND NOT s.CURRENT AND NOT s.RUNNING THEN
    w := CALL("mi:plc_flash", DEVICE := "line");
    IF w.OK AND w.ACCEPTED THEN stage := 1; END_IF;
  ELSIF stage = 1 AND s.CURRENT AND NOT s.RUNNING THEN
    a := CALL("mi:plc_start", DEVICE := "line");
    IF a.OK AND a.RUNNING THEN stage := 2; END_IF;
  ELSIF stage = 2 AND s.RUNNING THEN
    b := CALL("mi:plc_stop", DEVICE := "line");
    IF b.OK AND NOT b.RUNNING THEN stage := 3; END_IF;
  END_IF;
END_IF;
```

**Reply fields:** `OK`, `CURRENT` (matches LIB), `ACCEPTED`, `TRANSFERRING`, `RUNNING`, `FAULT`, `GROUP`, `ENABLED` (flash permission), `CONTROL` (flash + start/stop), `RATE` (bytes/tick), `WIRELESS`, `SENT`, `TOTAL`, `TICKS`, `FAILED`. C provides `mi_plc_status`, `mi_plc_flash`, `mi_plc_start` and `mi_plc_stop`.

### wiring mi:network_switch Copper, Wireless & Fiber Trunks

Use data cables for small benches; scale up with **Network Ports** flush against PLCs, straight trunks, 6-sided **Switches** at corners/branches and facing **Microwave Relays** or **Fast Wireless Bridges** across buildings (256-block line of sight; opaque blocks or unloaded chunks break links).

| Link Tier | Peak Rate | Hardware & Unlock |
|---|---:|---|
| Base copper / radio | 1 KiB/t | Data cable, base NIC, copper port/switch/trunk, microwave relay (craftable) |
| Fast wireless bridge | 4 KiB/t | Research Network project → wireless validation |
| Fast optical fiber | 8 KiB/t | Research Network project → wired validation (fast NIC/port/switch/fiber) |

- A Fast NIC inside a Factory Controller connects straight to fast switches/fiber; plain PLCs use external Fast Network Ports.
- **Bottleneck rule:** a single copper/data-cable block throttles the entire path down to 1 KiB/t. Concurrent transfers share bandwidth; uncontested time = `ceil(image_bytes ÷ rate) + 1` ticks (final tick verifies & writes).

## spi mi:spi_analog_card SPI Expansion, NIC & HID Input

Factory Controllers provide **X0 and X1** independent 16-bit SPI Mode 0 masters (MSB-first, 1/4 CPU clock, 64 CPU cycles/frame).

### analog mi:spi_analog_card SPI Analog Card (ADC & PWM)

**Register windows:** 16-bit base X0 = `0xF400`, X1 = `0xF800` (+0 ID, +2 TX, +4 RX, +6 status/write-1-clear, +8 IRQ enable; IRQ 10/11); 32-bit stride-4 windows at `0xF500`/`0xF900`. Never mix raw TX writes and `CALL("mi:spi")` on the same slot in one scan.

Install an **SPI Analog Card (`0x1101`)** in X0 (world North redstone input, West PWM output; X1 uses South in, East out). Place a redstone block north and dust west, then flash:

```st
SCAN 1
v := CALL("mi:spi", SLOT := 0, FRAME := 4096);
p := CALL("mi:spi", SLOT := 0, FRAME := 8196);
d := CALL("mi:spi", SLOT := 0, FRAME := 14335);
```

- `0x0000` ID; `0x1000` (4096) ADC (`redstone × 273`, 0–4095); `0x2nnn` (8192 + 2..4095) PWM period ticks; `0x3nnn` (12288 + 0..4095) duty; `0x4000`/`0x5000` read back period/duty.
- Here `p = 8196` sets a 4-tick period and `d = 14335` sets 50% duty (2 ticks on, 2 off); stopping or pulling the card clears output.

### datagram mi:network_card Raw NIC Datagrams Between Hubs

Beyond room telemetry (`0x1000` rate, `0x2000` members, `0x3000` pending, `0x4000/5000` sent bytes), base (`0x2101`) and fast (`0x2102`) NICs exchange raw datagrams up to **256 bytes** (4-packet RX FIFO):

| 16-bit Frame | C Constant | Action |
|---|---|---|
| `0x6nnn` / `0x7nnn` | `MI_NIC_ADDRESS` / `MI_NIC_PEER` | Set local/peer 12-bit address (1–4095, 0 disables; clears buffers) |
| `0x80bb` | `MI_NIC_PUSH` | Append 1 byte to TX buffer, returns current length |
| `0x9000` / `0xd000` | `MI_NIC_SEND` / `MI_NIC_ABORT` | Send packet (0 = undelivered, keeps buffer) / drop TX buffer |
| `0xa000` / `0xb000` | `MI_NIC_LENGTH` / `MI_NIC_POP` | Query head RX bytes left / pop 1 byte |
| `0xc000` / `0xe000` | `MI_NIC_DROP` / `MI_NIC_COUNT` | Drop rest of head packet / queued RX packets (0–4) |

Example: Board A sends `0x6001`, `0x7002`; Board B sends `0x6002`, `0x7001`; A pushes `0x8000`, `0x80ff` and sends `0x9000` (returns 2); B reads `0xa000` and pops 0 and 255. If `SEND` returns 0, retry `0x9000` alone without re-pushing bytes. Datagrams never grant flashing or run authority.

### protocol mi:network_card Reliable Protocols Over Raw NIC

Raw NIC frames deliver best-effort 256-byte datagrams. Build dependable multi-factory SCADA by layering a compact transport frame on top:

- **Packet layout:** `[magic 0xA5, type, seq, len, payload..., xor_checksum]`.
- **Idempotency & ACK:** track `last_seq` on the receiver so retries resend the ACK without double-dispatching orders or inventory commits.
- **Retry state machine:** hold `WAIT_ACK` with a tick timeout; if `MI_NIC_SEND` returns 0, the NIC retains your TX buffer so retry `0x9000` directly without re-pushing bytes.
- **Non-blocking 1-frame/scan TX state machine (C):** pushes one byte per scan (`step 0..5`: magic, type, seq, len, payload, XOR checksum; `step 6`: `MI_NIC_SEND`) so safety interlocks never stall:

```c
#include <miplcstd.h>
#include <stdint.h>
MI_SCAN(2);

static uint8_t seq, step, payload;

void scan(void) {
    if (step == 0) {
        if (!mi_valid("tank.LEVEL")) return;
        payload = (uint8_t)(mi_read_i32("tank.LEVEL") >> 8);
    }
    if (step < 6) {
        uint8_t c = (uint8_t)(0xA5 ^ 1 ^ seq ^ 1 ^ payload);
        uint8_t b = step == 0 ? 0xA5 : step == 1 ? 1 : step == 2 ? seq
                  : step == 3 ? 1 : step == 4 ? payload : c;
        if (mi_spi(0, MI_NIC_PUSH | b).ok) step++;
    } else {
        mi_spi_reply r = mi_spi(0, MI_NIC_SEND);
        if (r.ok && r.rx > 0) { step = 0; seq++; }
    }
}
```

### keyboard mi:spi_hid_card HID Card & BIOS Key Remapper

Fit an **SPI HID Card (`0x3101`)** in Factory Controller X0 with RISC II, 64 KiB SRAM, 32 KiB main ROM, 32 KiB B ROM and a Dot-Matrix Display flush against the controller.

**Stock BIOS ignores HID cards.** A B-slot input driver must enable the card before the screen shows **Capture Input**. Flash this ST main program first (watches only for B key-down, `0x1042 = 4162`):

```st
SCAN 1
v := CALL("mi:spi", SLOT := 0, FRAME := 4096);
IF v.OK AND NOT v.BUSY AND v.RX = 4162 THEN
    seen := 1;
END_IF;
```

Open **BIOS**, select C, and flash the B-slot driver below (enables X0/X1 at boot, then intercepts A = 65 down/up and remaps to B = 66):

@example boot-input.c

Start the controller, right-click the screen, click **Capture Input**, tap **A**, press **Ctrl+Alt+Z** to release, close with Esc, and confirm `seen = 1`!

**HID frames & safety:**

- `0x1000` (`MI_HID_POP`) pops one edge (high nibble: 1 down, 2 up, 3 mouse buttons, 4/5 wheel, `0x6000` release all, `0x6001` 64-entry overflow resync); `0x2000` status (bit 15 captured, bit 14 overflow, low 8 count); `0x3000+key` live GLFW key state; `0x4000` buttons (L=1/R=2/M=4); `0x5000`/`0x6000` pointer X (0–639) / Y (0–359).
- Use the on-screen **Win** latch, **Alt+Tab** and **Ctrl+Alt+Del** buttons for OS-reserved combos; Esc forwards to the guest while captured. Only one operator at a time; leaving 8 blocks or losing focus releases automatically. **Never type real passwords.**
- Input handlers run on a fresh 256-byte stack with at most `min(8192, scan_budget)` cycles, one SPI read and one `mi_bios_input_reply`.

## bios mi:dot_matrix_display Displays, GBR888 & Custom BIOS

Drive 640×360 monochrome shared VRAM and 24-bit GBR888 color scanout, and author B-slot boot, diagnostic, pre-boot networking and resident firmware.

### mono mi:dot_matrix_display Monochrome VRAM & Scrolling

Stock monochrome VRAM uses 28,800 B (80 B/row, bit 0 left) via `mi_screen` (`0` BIOS, `1` 40×22 text, `2` clear canvas), `mi_print`/`mi_putc` and `mi_pixel`/`mi_hline` (256 event bytes/scan: 1 per text byte, 8 per mode/pixel/hline). Flash `scroll.c` to watch A–Z scrolling (LF 10 scrolls, CR 13 rewrites row start):

@example scroll.c

**Direct dual-segment VRAM:** read 32-bit registers `0xF040`/`0xF044` (seg 1 base/len) and `0xF048`/`0xF04C` (seg 2 base/len), verify total = 28,800, then address byte `p = y * 80 + (x >> 3)`, mask `1 << (x & 7)`. The stack grows downward from `0xC000`—bottom-edge stripes warn of stack overflow into low VRAM.

### gbr mi:dot_matrix_display True-Color GBR888 Scanout

Stock BIOS is always monochrome. For 24-bit color on a 640×360 display, fit RISC III, ≥ 1 MiB SRAM, a blank B chip and a display (main slot optional), open BIOS → C and flash:

@example boot-gbr.c

- **Pixel layout:** `640 × 360 × 3 = 691,200` contiguous bytes from physical `MI_VIDEO_BASE`, ordered **Green, Blue, Red** per pixel at offset `1920 * y + 3 * x` (pure red = `0, 0, 255`).
- **`MI_VIDEO_FORMAT`:** `0` auto/BIOS, `1` direct mono (80 B/row), `2` GBR888 color, `3` off (disable while drawing, enable when ready).
- This listing fills one row through a 4 KiB MMU aperture and DMA-copies the other 359 rows to render 8 color bars (green, blue, red first) over a grey ramp. Unreadable Display IOMMU pages raise IRQ 13 and show black. Pull the B chip while stopped to restore stock monochrome.

### custom mi:rom_1 Custom BIOS, Diagnostics & Services

Both PLCs and Factory Controllers run removable B-slot firmware (`#@target bios`) in C, RISC ASM or CISC ASM. Flash `boot.c` to enforce a 64 KiB SRAM check (change `65536` to `131072` to observe `BIOS_HOLD 64`):

@example boot.c

**Customizing diagnostics:** click **Diagnostic Example** in the BIOS editor to load full assembly for your CPU. `main` registers `debug_console` via service 24 (`SVC #24` / `INT 24`) and executes `HLT`; changing the log start row `13` to `14` trims one visible line. Keep display code/rodata inside `0x1000–0x3FFF`.

**Complete BIOS service table (decimal):**

- `16` putc byte (10 LF, 13 CR, 8 BS, 9 TAB, 12 FF); `18` video cmd (0–2 mode, 3–4 pixel, 5–6 hline).
- `19`/`20`/`29` read byte `i` of Rescue / Main / LIB image (−1 out of bounds).
- `21` hardware info (0 ISA, 1 bits, 2 FPU, 3 ROM size, 4 usable RAM, 5 NVRAM, 6 rescue len, 7 X-slot mask, 8 total RAM, 9 VRAM bytes, 10 main cap, 11 main len, 12 LIB len, 13 code bits, 14–15 input slot & frame).
- `22`/`25` enable/reply HID input service; `23` nonzero `BIOS_HOLD`; `24` register display entry; `30`/`31` `mi_bios_keep(addr, len)`.
- Display-routine registers: `0xE000–0xE004` (pins/free pages), `0xE100` (event queue), `0xE806–0xE807` (high/low page counts = 225), `0xF040` (write 1 to map raster `0x4000–0xB07F`).

### preboot mi:network_card Cold-Boot Dual-Board Handshake

Set up two Factory Controllers—A with RISC II, B with CISC III—each with 64 KiB SRAM, 32 KiB main ROM, X0 base NIC and X1 analog card linked via data cable and base switch; mount a display on A's north face, redstone block south of A, nothing south of B.

Flash `boot-loader.c` to each main ROM and copy each to its own plain LIB ROM:

@example boot-loader.c

Cut power and remove UPS so both go cold. Insert blank 32 KiB B ROMs and flash `boot-link.c` (keep `LOCAL 1` on A, change to `LOCAL 2` on B), then power both together:

@example boot-link.c

A sends `4D 49 00 FF`, B increments the first two bytes and replies `4E 4A`, and both hand off 4 bytes at `0x10000` via `mi_bios_keep(0x10000, 4)`. Step once: A reads `reply=20042, sample=4095`, B reads `reply=19785, sample=0`. Unplugging the link holds A at `BIOS_HOLD 2` and B at `BIOS_HOLD 3`; saving mid-SPI reports `BIOS_INTERRUPTED` on reload.

### takeover mi:cpu_1 Resident Mode & Three Handoffs

Writing `MI_BOARD_CONTROL` (`0xF390`) selects how a B chip hands off (or retains) the board:

- **Default (0):** returning or `HLT` launches Main, preserving only the single `mi_bios_keep` slice.
- **Keep clock only (`MI_KEEP_CLOCK = 4`):** set `MI_CPU_HZ` then write `MI_KEEP_CLOCK` so Main gets the faster clock from scan 1 while keeping its own variable initializers (`boot-clock.c` below).
- **Keep entire board (`MI_KEEP_BOARD = 2`, overrides keep clock):** Main inherits full IVT, SRAM, NVRAM, page tables, bridge registers and peripherals—coordinate memory layout carefully because Main's initializers are skipped.
- **Resident (`MI_RESIDENT = 1`):** stays in B across powered ticks even without a main ROM (`HLT` remains resident; use `WFI` for IRQs). Clear bit 0 outside an IRQ handler before `HLT` to hand off. Pull the B chip while stopped to escape runaway loops.
- **RAM chainloading:** write matching native machine code (not a raw `.mirm` header) into an `X`-permitted RAM page and jump to an aligned entry.

@example boot-clock.c

## board mi:ram_64m Paged SRAM, Clocks, DMA & IRQs

Master the 0.8.0 board bridge (`0xF300–0xF3AC`), MMU/IOMMU paging, 16 MHz clocking, DMA and on-chip peripherals.

### last_page mi:ram_1m MMU Paging & 256 MiB Access

CPU pointers stay 24-bit (16-bit on CISC II), covering low SRAM (`0x8000–0xBFFF`, 16 KiB) and legacy extended SRAM (`0x10000–0xAFFFF`, 640 KiB). Full physical SRAM up to **256 MiB** begins at `MI_RAM_BASE = 0x10000000`—never cast physical addresses to C pointers; map them with MMU PTEs or move them via DMA.

Fit RISC III with 1 MiB (or 4×64 MiB) high-speed SRAM and step `clock-page.c` twice:

@example clock-page.c

It raises `MI_CPU_HZ` to 16 MHz, places a page table at `0x9000`, maps virtual `0xA000` to the final 4 KiB physical page with `R | W`, writes `MI_PAGE_COUNT = 1` last (0 disables), and reads/writes `0xAFFC`.

**Worked 4 KiB page translation & the Memory Wall:**

- **Hand-translating `0xA3FC`:** set `MI_PAGE_TABLE = 0x9000`, `MI_PAGE_FIRST = 0xA000`, `MI_PAGE_COUNT = 1`, and store PTE **`0x100FF003`** at `0x9000` (last 4 KiB page of 1 MiB RAM `0x100FF000` | `R=1` | `W=2`). When the CPU reads virtual **`0xA3FC`**:
  1. Inside `[0xA000, 0xB000)` → `idx = (0xA3FC - 0xA000) >> 12 = 0`, page offset `off = 0xA3FC & 0xFFF = 0x3FC`.
  2. Read `PTE[0] = 0x100FF003` → `R` bit (bit 0) = 1 → permitted!
  3. Combine `(0x100FF003 & ~0xFFF) | 0x3FC =` **`0x100FF3FC`**!
Write `mi_reg_read(MI_CPU_RATED)` to `MI_CPU_HZ` to start at the fitted chip’s rated frequency (register `0xF398`). Check `POWER` and `TEMP` before trying `MI_CPU_MAX`. Overclocking raises voltage, power and heat. Above 85 °C the scan budget halves. Check cooling before trying again. Write 0 to restore the original cycle table.

- **Clock & Wait-State Wall math:** Tier I/II/III max clocks are **1 / 4 / 16 MHz**; budget = `clock_hz × scan_ticks ÷ 20`. Wait cycles per SRAM beat = `max(0, ceil(cpu_hz / slowest_ram_hz) - 1)`. Running a 16 MHz CPU on legacy 1 MHz SRAM adds **15 wait cycles per beat** (16× memory slowdown!); upgrading to 16 MHz 64 MiB SRAM drops waits to **0 cycles**—a textbook demonstration of the Memory Wall.

### bridge mi:plc_backplane Board Bridge & IOMMU Map

Registers `0xF300–0xF3AC` are little-endian 32-bit (on 16-bit CISC II write low half first, then high half to strobe):

- **`0xF300` CPU MMU / `0xF310` Copy / `0xF320` Display / `0xF330` X0 / `0xF340` X1:** three 32-bit regs each (+0 physical page table base, +4 virtual base, +8 page count 0..65536). Each 4-byte PTE = `4 KiB phys page | R(1) | W(2) | X(4)`. Device domains access physical RAM directly until enabled.
- **`0xF350` `MI_FAULT_ADDR` / `0xF354` `MI_FAULT_INFO`:** low byte 1 range / 2 table / 3 rights / 4 unmapped; byte 1: 1 read / 2 write / 4 fetch; high halfword: 0 CPU / 1 Copy / 2 Display / 3 X0 / 4 X1.
- **`0xF358` `MI_EPC` / `0xF35C` `MI_SERVICE`:** fault handler at physical IVT `0x10` (vector 4) retries via `IRET` after fixing PTEs; custom SVC at `0x14` (vector 5) resumes at next instruction.
- **`0xF360–0xF36C` DMA:** set `SRC`, `DST`, `DESC` (1..4096 bytes or `MI_DMA_X0/X1_TX/RX`), then strobe `GO` (reads back 1 ok / 2 fault; IRQ 12 done / IRQ 13 fault).
- **`0xF370–0xF3AC`:** video format/base, clocks/RAM size, control/panel pins, and 4 read-only media lengths (physical windows `0x01000000` Main, `0x01040000` LIB, `0x01080000` Boot, `0x010C0000` Rescue).

### peripherals mi:data_cable Memory Map, IVT & Peripherals

**24-bit physical map:**

- `0x000000–0x00003F` IVT (16 × 4 B); `0x000040–0x0007FF` stock BIOS; `0x000800–0x000FFF` mask ROM; `0x001000–0x007FFF` user ROM (`0x0B0000–0x0FFFFF` ext ROM).
- `0x008000–0x00BFFF` low SRAM (16 KiB, stack down from `0xC000`); `0x00C000–0x00DFFF` NVRAM (up to 8 KiB); `0x010000–0x0AFFFF` legacy ext SRAM (640 KiB).
- `0x00E000–0x00E7FF` 512 input slots (4 B each); `0x00E800–0x00EFFF` 512 output slots (4 B each).
- `0x00F000` SYS (`0xF020` IRQ mask, `0xF024` IRQ pending, `0xF040–0xF04C` VRAM segments); `0x00F100` MBOX; `0x00F200` PROBE.
- **`0x00F240` 32-bit GPIO (IRQ 6):** +0 dir, +4 pins, +8 out, +12 set, +16 clear, +20 irqEn, +24 rising, +28 falling, +32 w1c pending.
- **`0x00F280` Dual 32-bit Timers (IRQ 7):** 16 B/ch (+0 count, +4 reload, +8 ctrl: 1 en / 2 periodic / 4 irq, +12 w1c expired).
- **`0x00F2C0` 8N1 UART (16 B FIFO, RX IRQ 8 / TX IRQ 9):** +0 data, +4 status, +8 en, +12 divisor (`divisor×10` cycles/frame), +16 irqEn, +20 w1c events.

IRQ priority (vectors 0 RESET, 4 FAULT, 5 SVC are synchronous): `2 > 1 > 3 > 6(GPIO) > 7(Timer) > 8(UART RX) > 9(UART TX) > 10(X0) > 11(X1) > 12(DMA) > 13(IO Fault) > 14 > 15`.

### os_arch mi:risc_cpu_3 OS Architecture: Faults & Boot

With MMU, IOMMU, DMA, an IVT and resident B-slot ROM, a Factory Controller becomes a real bare-metal computer capable of core OS design:

1. **4 KiB address translation:** any virtual address `va` inside `[FIRST, FIRST + COUNT × 4096)` splits into page index `idx = (va - FIRST) >> 12` and offset `off = va & 0xFFF`, looks up `pte = MEM[TABLE + idx × 4]`, checks `R/W/X`, and emits physical `(pte & ~0xFFF) | off`.
2. **IOMMU sandboxing:** enabling `MI_IOMMU_DISPLAY` or `MI_IOMMU_COPY` confines display and DMA engines strictly to authorized pages; rogue transfers raise IRQ 13 and record offending domain and address in `MI_FAULT_INFO` / `MI_FAULT_ADDR`.
3. **Demand paging via IVT `0x10`:** install a fault handler at vector 4 (keep its code page `X` and stack `R|W`). On an unmapped fault, inspect `MI_FAULT_ADDR`, map a free physical page into the PTE table, and execute `IRET` to transparently retry `MI_EPC`.
4. **RAM chainloader:** a resident B-slot bootloader can stream raw machine code from read-only `MI_MEDIA_LIB` (`0x01040000`) or NIC datagrams, verify a checksum, DMA-copy it into `R|W|X` SRAM, zero BSS, point SP and IVT, and jump to the aligned kernel entry.

## tooling mi:program_card Lab Automation & Offline CLI

Drive virtual reverse-engineering sweeps from a PLC and use `mi-plc-cli.jar` plus the VS Code extension for offline builds, 64-station clusters and world upgrades.

### lab mi:reverse_engineering_lab_controller Automate Lab Virtual Trials

Label an opened lab `bench` and wire it to a PLC (max 1 virtual run/tick, free of materials; write 0 to pause; physical trials remain manual):

```st
SCAN 2
VAR
  run_id : INT;
  fault_step : INT;
  observed : INT;
END_VAR
bench.LAB_TEST := 1;
run_id := bench.LAB_RUN;
fault_step := bench.LAB_STEP;
observed := bench.LAB_VALUE;
```

Once `LAB_RUN` increments, inspect `LAB_PASS`, `LAB_STEP` (first breach), `LAB_PROBE`, `LAB_METRIC` and `LAB_VALUE` (battery terminal voltage is reported in half-units: 136 = 68).

**All 30 `LAB_TEST` IDs:**

- 1–3 Battery, 4–6 IGBT, 7–9 Spindle (each Standard / Saving / Throughput).
- 10–13 Processor (10 II Std, 11 III Std, 12 II Sav, 13 III Sav); 14–15 Network (Wired / Wireless).
- 16–18 Casting, 19–21 Polymer, 22–24 Wire, 25–27 Recovery (each Std / Sav / Fast).
- 28–30 Memory Bus (1 / 8 / 64 MiB; metrics 32–35 = sample margin, transfer words, peak heat, routing). Process metrics 16–31 map to the 4 probes of each process branch.

### cli mi:rom_2 Offline CLI, 64-PLC Cluster & IDE

Keep `mi-plc-cli.jar` (Java 21) outside your game directory:

- `build` / `check` / `verify`: compile single-ISA or `--cpu "risc_2,cisc_2"` FAT `.mirm` with `--pack`, `--lib`, `--header`, `-I`, `--module` and `--map`.
- `test` / `simulate` / `asm` / `disasm`: test scalar/text expectations (`--expect-text-file` for UTF-8), inspect assembly, profile cycles/power, or test B-slot BIOS with `--ram`, `--x0`/`--x1`, `--main-rom`/`--lib-rom`/`--rescue-rom` (`@HOLD`, `@CPU_HZ`, `@VIDEO_FORMAT`, `@INPUT_MASK`, `@PC`).
- `cluster rack.micluster`: launch **64 virtual PLCs** locally with deterministic tick-by-tick scalar wiring and assertions.
- `bios-example <cpu>`: dump the exact stock diagnostic BIOS assembly.
- `world-check` / `migrate`: inspect and safely migrate 0.4.x saves into a new directory.
- Install the **Industrial Continuum PLC** VS Code extension for syntax highlighting, F12 headers, live diagnostics and one-click ROM builds.
