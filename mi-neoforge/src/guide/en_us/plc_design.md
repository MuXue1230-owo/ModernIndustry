## logic mi:integrated_circuit Digital Logic & Control Theory

Even if you have never written a line of code, these three pages build the core engineering mindset behind both industrial automation and software design.

### binary mi:integrated_circuit Signals, Bases & Boolean Math

Controllers handle two signal classes: **digital (`0`/`1` on/off)** and **analog (continuous temperature, level, pressure)**.

**1. Hand-converting Decimal ↔ Binary ↔ Hex**

- One bit holds `0` or `1`; 8 bits form 1 byte (`0..255`) with weights `1, 2, 4, 8, 16, 32, 64, 128` (`2⁰..2⁷`) from right to left.
- **Worked example:** convert `165` to binary and hex. `165 = 128 + 32 + 4 + 1` → bits 7, 5, 2, 0 set → **`1010_0101₂`**. Group by 4 bits into hex (`0–9, A=10..F=15`): `1010 = A`, `0101 = 5` → **`0xA5`**! Likewise `0xE000 = 14 × 4096 = 57344` (input slot 0).

**2. Truth Table & De Morgan's Law**

| A | B | A AND B | A OR B | A XOR B | NOT A |
|---|---|---|---|---|---|
| 0 | 0 | 0 | 0 | 0 | 1 |
| 0 | 1 | 0 | 1 | 1 | 1 |
| 1 | 0 | 0 | 1 | 1 | 0 |
| 1 | 1 | 1 | 1 | 0 | 0 |

- **De Morgan's Law:** `NOT (A OR B) = (NOT A) AND (NOT B)`. "Stop if E-stop 1 OR E-stop 2 trips" equals wiring two normally-closed contacts `[/estop1] [/estop2]` in **series**—any trip or broken wire cuts power immediately.
- **Level vs. Edge:** levels check current state; a **rising edge** fires for one scan on `0 → 1`—always use edges for counting, maintenance triggers, or step advances.

### scan_theory mi:sync_check_relay Scan Cycle, Order Trap & Hysteresis

Unlike desktop programs that may block waiting for input, an industrial PLC **must never stall**. Every `SCAN 1..20` ticks it runs three deterministic phases:

1. **Sample snapshot:** latch every input at scan start so repeated reads see one consistent snapshot.
2. **Top-to-bottom execution:** lines run in strict order; exceeding the budget trips the **watchdog**. Watch out for the **scan-order trap**: reading variable `ok` on line 1 when line 5 computes `ok` uses *last scan's* stale value! Separate every program into **Read Inputs → Compute State → Write Outputs**.
3. **Atomic commit:** push all output writes together at scan end.

**Two essential engineering habits:**

- **Fail-safe & stop-dominant latches:** wire emergency stops normally-closed outside the latch (`([start] | [run]) [/stop]`) so simultaneous start+stop always halts safely.
- **Debounce (`TON`) & hysteresis:** `pump.RUN := tank.LEVEL < 5000` causes rapid chattering around 5,000! Use two thresholds (on below 3,000, off above 8,000, hold between) plus `TON` on noisy contacts:

```st
VAR pumping : BOOL; END_VAR
IF tank.LEVEL < 3000 THEN
  pumping := TRUE;
ELSIF tank.LEVEL > 8000 THEN
  pumping := FALSE;
END_IF
pump.RUN := pumping;
```

### pid_theory mi:temperature_sensor PID Tuning & Response Table

On/off switching oscillates around a target. To hold a valve or heater smoothly at setpoint `SP`, use **PID** feedback on error `e = SP - PV`:

- **P (`KP × e`):** stronger push farther from setpoint; pure P leaves steady-state droop.
- **I (`KI × ∫e dt`):** accumulates persistent error to eliminate droop; MI's PID includes **anti-windup** at `MIN`/`MAX`.
- **D (`KD × de/dt`):** brakes fast swings to damp overshoot; filter noisy sensors with `AVG` first.

**Symptom-to-action tuning guide:**

| Observed curve | Cause & fix |
|---|---|
| Crawls slowly toward setpoint | Under-driven: increase `KP` |
| Settles below setpoint permanently | Steady-state droop: add or raise `KI` |
| Rings back and forth across setpoint | Excess gain: halve `KP`, then trim `KI` |
| Large first overshoot then settles | Add small `KD` or ramp `SP` via `RAMP` |

**Four-step tuning:** zero `KI` and `KD` → raise `KP` until mild steady oscillation → halve `KP` → slowly raise `KI` to clear droop → add tiny `KD` only if overshoot remains:

```st
filt := AVG(IN := boiler.TEMP, T := 1s);
ctrl := PID(PV := filt.OUT, SP := 300, KP := 1.5, KI := 0.08, KD := 0.02, MIN := 0, MAX := 100);
fuel_valve.OPEN := ctrl.OUT;
```

## diagrams mi:programmable_controller Contacts, Blocks & Steps

Test Ladder, Function Blocks and SFC on the exact same flooded mining pit and compare how each responds to a brief surge.

### bench mi:data_cable Wire a Test Bench

Build a Stationary Mining Rig, ordinary Water Pump and formed receiving tank as shown in the **Senior Engineer’s Guide** ("Mining Rig & Pit Drainage"). Connect rig, pump and an idle PLC on one data cable, labeling them `rig` and `drain`.

Fit CPU, ROM and SRAM in the PLC and wire LV AC. Stop the PLC and click **Copy Package** to back up existing code—these exercises overwrite ROM and single-step operates the real pump.

Click **Copy** on the next listing, click **Paste** in the editor, check **Bindings** so left aliases match right devices (rename duplicates first), and press **Ctrl+S** to flash.

Click **Full** in the listing header to reveal `#@language`, `#@target` and `#@bind` lines; collapsing headers only changes the view while Copy always grabs the complete file. Dots in the gutter mark wrapped lines.

### trace mi:program_card Read the Trace First

Plots in this book replay one eight-scan test: teal is `rig.FLOODED`, purple is `drain.RUN`, high = 1, low = 0. Hover any column 1–8 to inspect both values together.

The input sequence is dry on scan 1, flooded on scans 2–6 and dry on scans 7–8. Cover the purple trace and predict when the pump starts before hovering.

- In world, leave at least 1,000 mB free in the tank's fluid input, set the pump to Drain mode, pick the intake face and authorize locally.
- To compare multiple languages on the same water block without deleting it, leave less than 1,000 mB free so the pump blocks; free space afterward for a live test.
- Clear all forced values before switching exercises.

### ladder - Ladder Diagram (LD)

Ladder diagrams express relay interlocks cleanly from left to right: contacts (conditions) on the left, coils or actions on the right of `->`.

Normally-open `[rig.FLOODED]` passes power when nonzero; ordinary coil `(drain.RUN)` writes 1 when true and clears to 0 when false. Flash the listing and step while flooded—both elements turn green in the live diagram.

@example drain.ld

**Full contact & coil reference:**

- Contacts: normally-open `[a]`, normally-closed `[/a]`, rising edge `[P a]`, falling edge `[N a]`, compare `[temp > 1100]`.
- Adjacent contacts wire in **series (AND)**; parentheses with pipes `([a] | [b])` wire in **parallel (OR)**.
- Coils & outputs: `(c)`, negated `(/c)`, latch `(S c)`, unlatch `(R c)`, assign `(x := expr)`, actions `(START dev)` `(STOP dev)` `(VALVE dev pct)` `(SIGNAL n)` `(RECIPE dev n)`, and power-flow blocks `{TON t PT := 5s}`.

**Exercise: emergency stop & latching**

Insert a normally-closed stop contact in series before the arrow:

```ladder
[rig.FLOODED] [/stop] -> (drain.RUN)
```

Force `stop=1` and step—the pump stays off despite flooding. Clear with `-stop`. When using `(S x)` latches, always pair a matching `(R x)` reset rung so outputs never stick on forever.

### fbd mi:level_sensor Function Block Diagram (FBD)

Function blocks encapsulate stateful industrial algorithms: timers, counters, edges, latches, alarms, ramps, filters and PID loops.

To ignore brief splashes, wire `TON` instance `wet` with `PT := 1s`. At default `SCAN 4` (4 ticks/scan), 1 second is 20 ticks—five consecutive flooded scans starting at scan 2 finally start the pump on scan 6.

@example drain.fbd

**Built-in function block catalog:**

- **Timers:** `TON` (on-delay), `TOF` (off-delay, keeps pumping after drying), `TP` (fixed pulse). Give every timer a unique instance name.
- **Counters:** `CTU`, `CTD`, `CTUD` (`QU`/`QD`/`CV`).
- **Edges & latches:** `R_TRIG`, `F_TRIG`, `SR` (set-dominant), `RS` (reset-dominant).
- **Analog & alarms:** `PID(PV, SP, KP, KI, KD, MIN, MAX)` (anti-windup), `ALARM(IN, ACK)` (latched alarm with acknowledge), `RAMP`, `AVG` (first-order filter), `SCALE` and `CALL` (async world commands).

**Interrupt test:** apply 3 flooded scans, force `rig.FLOODED=0` on scan 4 (`wet.Q` stays 0), clear force, and verify it takes a full 5 new scans to trigger. Change `1s` to `400ms` to fire on scan 2.

### sfc - Sequential Function Chart (SFC)

SFC models ordered multi-step processes: active steps run their actions until a `TRANS` condition advances to the next step.

Require two consecutive flooded scans: `dry` (initial) → first wet scan enters `check` → second wet scan enters `pump`; drying returns straight to `dry`. Active steps highlight green in the diagram screen.

@example drain.sfc

**Step & transition rules:**

- `STEP name [INITIAL] : action1; action2` defines a step (include an `INITIAL` step).
- `TRANS from -> to : condition` defines transitions.
- `step.X` is true while that step is active; `step.T` measures active duration in seconds (e.g. `TRANS heat -> cool : heat.T >= 30s`).
- Ordinary assignments reset when leaving a step; `S`/`R` latched actions persist until explicitly reset.

**Single-pulse check:** re-flash while stopped, force `rig.FLOODED=1` for one step then `0` for the next—it walks `dry → check → dry` without ever starting the pump.

## text mi:program_card Text, Rules & Debugging

Master basic controller rules, full Structured Text, functions, Unicode strings, mixed programs, forcing and F8 fault jumps.

### rules minecraft:redstone Basic Controller Rules

The Basic Controller embeds RISC I with 16 KiB ROM/RAM (no chips needed, default 10-tick scan). Edit directly in its GUI or write in a book and quill and right-click the controller (book is kept).

@example drain.rules

**Rule syntax (English or Chinese keywords):**

- `IF cond THEN act1; act2 [ELSE act3]` with `> < >= <= = !=` and left-to-right `AND` / `OR`; `redstone` reads the controller's own input (0–15).
- Actions: `START dev`, `STOP dev`, `VALVE dev pct`, `SIGNAL 0..15`, `REPLACE dev part` (automatic maintenance port swap).

**Missing-sensor safety:** test without drain authorization first to see the write failure, then authorize on site so one bucket drains and `STOP` fires once dry. Unplugging `rig`'s data cable causes the controller to skip the entire rule including `ELSE`—never rely on `ELSE` for wire-break shutdown.

### st - Structured Text (ST)

Structured Text resembles industrial Pascal and handles complex branches, loops, math and state machines cleanly. Read `:=` right-to-left:

@example drain.st

**Exercise: redstone master permit**

Keep the header and replace the body with an `IF`/`ELSE` permit gate wired to a lever next to the PLC:

```st
permit := redstone > 0;
IF permit THEN
  drain.RUN := rig.FLOODED <> 0;
ELSE
  drain.RUN := 0;
END_IF
```

Always write an explicit `ELSE` turn-off; if the pump stays on when the lever drops, check for a missing `ELSE` or an active output force.

### st_basics mi:program_card ST Basics: Vars, Loops & Arrays

Master four core constructs to handle almost any text-based industrial controller:

- **Variables (`VAR ... END_VAR`):** `BOOL`, `INT` (32-bit), `REAL` (float), `STRING[N]` and 1D arrays `ARRAY[0..7] OF INT`. Globals persist across scans; `VAR RETAIN` survives power loss.
- **Multi-way `CASE`:** cleaner than deep `IF` ladders for state machines: `CASE state OF 0: ... 1, 2: ... ELSE ... END_CASE`.
- **Three loops:** `FOR i := 0 TO 7 DO ... END_FOR` (optional `BY`), `WHILE cond DO ... END_WHILE`, and `REPEAT ... UNTIL cond END_REPEAT`, with `EXIT;` to break early (keep loop bounds well within scan budget).
- **Worked example: 8-sample sliding average filter:**

```st
SCAN 4
VAR
  buf : ARRAY[0..7] OF INT;
  idx, i, sum, avg_lvl : INT;
END_VAR
buf[idx] := tank.LEVEL;
idx := (idx + 1) MOD 8;
sum := 0;
FOR i := 0 TO 7 DO
  sum := sum + buf[i];
END_FOR
avg_lvl := sum / 8;
pump.RUN := avg_lvl < 4000;
```

### st_deep mi:program_card Full ST Syntax & Built-ins

Structure an ST file as `SCAN` period → `FUNCTION`/`FUNCTION_BLOCK` declarations → `VAR` declarations → main statements:

- **Scan period & time:** `SCAN 1` to `SCAN 20` ticks (default 4); time literals `500ms`, `5s`, `2m`.
- **Variables & retention:** `VAR x : INT; t : REAL := 1.5; END_VAR` lives in volatile SRAM; `VAR RETAIN cnt : INT := 0; END_VAR` persists in N1–N4 FRAM/EEPROM across power loss.
- **Arrays:** implicit `arr[i]` (0–63) or declared `ARRAY[0..31] OF REAL`. Out-of-bounds indices abort the scan and fault cleanly.
- **Control flow:** `IF/ELSIF/ELSE/END_IF`, `CASE v OF 1: ... 2..5, 8: ... ELSE ... END_CASE`, `FOR i := 1 TO 10 BY 2 DO ... END_FOR`, `WHILE ... DO ... END_WHILE`, `REPEAT ... UNTIL ... END_REPEAT`, `EXIT`.
- **Built-in math:** `+ - * / %`, `AND/OR/XOR/NOT`, `MIN`, `MAX`, `LIMIT`, `ABS`, `SQRT`, `ROUND`, `SEL`, `MUX`, `IF`, `SCALE`.

**Multi-stage boiler valve example:**

```st
SCAN 4
VAR
  t : REAL;
  valve : INT;
END_VAR
t := boiler.temperature;
IF t < 200 THEN
  valve := 100;
ELSIF t < 350 THEN
  valve := 60;
ELSE
  valve := 0;
END_IF;
fuel.open := valve;
```

### strings mi:rom_1 Functions, Strings & Libraries

Flash the listing below on CISC III or RISC III and step once: `name` reads `A-水泵`, `n` is 4, and `pos` is 4 (1-based indexing).

@example station.st

**Functions, strings & `#@use` libraries:**

- **Early return, defaults & named arguments:** `Tag()` defaults to `'01'` (`A-01`); `Tag('')` hits early `RETURN '---'`; place positional arguments before named arguments (`PercentOf(15, full := 20)`). `FUNCTION_BLOCK` keeps per-instance state.
- **Bounded Unicode `STRING[N]`:** default length 32, selectable `1..255` (`STRING[8]` or `STRING(8)`). Stores 4-byte length + 4 bytes per code point (36 B for `STRING[8]`). Double single quotes to escape (`'it''s'`). Supports `LEN`, `FIND`, `LEFT`, `RIGHT`, `MID`, `CONCAT`, `+`, `CHR`, `CODE_AT` and case-sensitive code-point comparisons. Truncate with `LEFT` before assigning into smaller strings to avoid overflow faults.
- **Data-pack `#@use` libraries:** place `#!MI-PLC 2`, `#@kind library`, `#@license ...` and your functions in `data/<ns>/mi/plc_library/<path>.mipl`, then add `#@use ns:path` in the program header (built-ins: `mi:st/percent` and `mi:st/interval`). Deduplicated automatically (up to 64 libs, depth 16, 256 uses).

### mixed - Mixed Source

In Mixed (`.mipl`) mode, combine Ladder rungs, Function Blocks, SFC steps and ST blocks in one file executing strictly top to bottom.

@example drain.mipl

**Ordering trap:** move `drain.RUN := wet;` above the rung and step on a 0 → 1 flood transition—ST reads the previous scan's `wet`, delaying start and stop by one full scan! Always sample and compute before writing outputs, and drive each output from one place.

### faults mi:rom_1 Stepping, Forcing & F8 Faults

**Single-stepping & forcing:**

- While stopped, **Step** executes one real scan against attached devices and increments the scan counter.
- Enter `name=value` (`rig.FLOODED=1`, `drain.RUN=0`, `arr[2]=42`, `redstone=15`) in the force bar to override reads and writes (persists in save); remove one with `-name` or clear all at once.

**Locate faults with F8**

Flash these three ST lines on an isolated RISC II PLC and step once:

```st
VAR seconds, rate : INT; END_VAR
seconds := 0;
rate := 12 / seconds;
```

Divide-by-zero halts the PLC. Reopen the editor and press **F8**: the cursor jumps straight to the division with a red gutter line and underline while keeping the faulting hex **PC** at the bottom. Guard with `IF seconds > 0` and verify.

**Matching `.map` files:** toggle **F3 + H** and hover a ROM item to check `MIRM` and `MAP` (16-hex SHA-256 prefixes)—even a blank line changes line numbers. Back up sources via **Copy Package**, **Share Code** or **Program Cards**; export runnable `.mirm` images via **Export Image**.

## points mi:data_cable Control Surface & Data Points

Check exposed setpoints, manual overrides, safety limits and actuator fields before wiring large lines.

### surface mi:valve Default Control Surface

Every facility with a built-in loop (furnace thermostats, petrochem tower/coil, tank heating jacket, turbine governors, small steam engine, gas turbine, copper-zinc smelter) exposes three unified points:

- **`.sp`:** target setpoint (petrochem splits `.tower_sp` and `.coil_sp`).
- **Actuator (`.heat` / `.open` / `.fuel`):** write `0–100` (%) for manual PLC takeover; write **`-1`** to return control to the built-in controller.
- **`.auto`:** read-only (`1` auto, `0` manual). Server config `controllers.defaultMode = NEW_OFF` starts newly formed facilities in manual mode at 0%.

**Safety limit tuning (always active, clamped to safe max):** `.relief` (bar) on tanks/valved plants and `.overspeed` (rpm, ≤ 3,300) on turbines.

### actuators mi:conveyor Actuators & Facility Fields

Key `label.field` points across the network:

- **Process facilities:** read `.temperature`, `.pressure`, `.status` (0–5), `.batches`, `.maint` (0–3), `.<part>.remaining`/`.spares`/`.swapping`; write `.run`, `.recipe` (0 = auto), `.quota` (−1 = unlimited), `.<part>.replace` (`1` = swap).
- **Logistics:** conveyors/sorters/arms/funnels take `.run` and report `.count`; conveyors report `.speed`; sorters take `.divert` (0 filter / 1 straight / 2 branch); funnels/sorters/arms take `.filter` (numeric ID via `CALL("mi:item_id")`, 0 clears).
- **Fluids & power:** pumps take `.run`/`.speed` (0–100) and report `DRAIN_ARMED`/`DRAIN_BLOCKED`/`DRAINED`/`DRY`; valves take `.open` (−1 auto); gas compressors take `.pressure` (2–250 bar); gearboxes take `.ratio` (0–3); breakers report `.closed`/`.tripped`/`.setting`/`.power` and take `.close`/`.open`/`.setting`; HVDC stations take `.inverting`; substations take `RECLOSE`.
- **Synchroscope & PMU:** `FREQ_A`, `FREQ_B`, `DF`, `DV`, `PHASE` (0.1°), `ALLOW`, `BREAKER`, `CLOSE`, `OPEN`.
- **Cross-PLC reads:** read another PLC's scalar variable with `otherPlc.var`, plus `SCAN_USED` and `SCAN_CAP`.

### runtime mi:ram_2 Scan Cycle, Images & Next Books

Every scan atomically freezes all inputs, executes within its cycle budget, and commits outputs only if fault-free.

- `SCAN 4` scans every 4 ticks (5 Hz at 20 TPS). Shortening scan period never adds cycles per scan; for heavy workloads see background `TASK`s and 16 MHz clocking in **PLC Advanced Control**.
- Compiling lowers LD/FBD/SFC/ST into target ISA machine code inside a `.mirm` binary. Single-ISA images cannot cross between RISC and CISC; use the CLI for dual-ISA FAT images.
- Ready to go deeper? Craft the remaining four PLC books:
  - **PLC Advanced Control** (purple): Factory Controller orders, 64-PLC rooms, SPI/HID, GBR888 displays, custom BIOS, MMU paging & DMA.
  - **PLC: Mastering MI-C** (cyan): complete freestanding MI-C & bare-metal programming.
  - **PLC: Mastering MI-CISC** (brown) & **PLC: Mastering MI-RISC** (gray): full dual-ISA assembly textbooks + all 204 & 53 interactive opcodes.
