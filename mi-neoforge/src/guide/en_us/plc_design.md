## diagrams mi:programmable_controller Contacts & Steps

Try three ways of controlling one sump. Which ones would start a pump for a single wet reading?

### bench mi:data_cable Wire a Test Bench

Follow First Drain Pump in the Starter Guide. Connect the rig, ordinary pump and a spare PLC with data cable. Label the rig `rig` and the pump `drain`.

Install a CPU, ROM and RAM. Stop the PLC. Save any existing program with Copy Pkg. These exercises replace the ROM image. Single step operates real devices.

On the next example, click Copy. In the editor choose Paste. Match each alias on the bindings page to the correct device. Resolve duplicate names before building. Press Ctrl+S to build and flash.

Choose Full to see the language, target and bindings. Body hides the header. The numbers match the source file. A dot means the previous line continues. Copy always includes the whole listing.

### trace mi:program_card Read the Traces

The teal line is the rig's `FLOODED` signal. Purple is the pump's `RUN` command. High means 1, low means 0. Hover over column 2 to read both values.

Each column is a scan. Scan 1 is dry. Water appears on scans 2 through 6. Scans 7 and 8 are dry. Cover the bottom line and predict when the pump will start.

To repeat this in a pit, make room for a bucket at the inlet. Aim the pump at the source, select pit drainage and authorize it locally. Once RUN goes high, watch `DRAINED`. It changes only after a bucket arrives.

To compare commands without losing the water source, leave less than a bucket of space in the inlet. The pump will be blocked. Restore free space, clear all forces and check the wiring when done.

### ladder - Ladder Diagram

Read left to right. A normally open contact in brackets reads the flood signal. The coil in parentheses writes the answer to the pump.

Flash the `.ld` file. Step once while wet. The contact and coil should turn green together, as in column 2.

@example drain.ld

**Add a stop switch**

Insert `[/stop]` after the first contact. Adjacent contacts are in series. The slash marks a normally closed contact. Water must be present and stop must be off.

```ladder
[rig.FLOODED] [/stop] -> (drain.RUN)
```

Enter `stop=1` in the force field and step. The second contact opens even if water is present. Enter `-stop` to release it, then step again. If nothing changes, check whether the output is also forced.

A plain coil clears on a false rung. A set coil `(S x)` stays on when the condition disappears. Give it a separate reset rung with `(R x)` before testing a latch.

### fbd mi:level_sensor Function Blocks

Ignore short floods with an on-delay timer. Name the `TON` instance `wet`. Feed the signal to IN, set PT to one second and drive the pump from Q.

One second is 20 ticks. At four ticks per scan, count five wet samples starting in column 2. The pump starts in column 6.

@example drain.fbd

**Interrupt the delay**

Keep the inlet blocked. Give the timer three wet scans. Force `rig.FLOODED=0` and step once. Check that `wet.Q` is still 0. Release the force and give it five wet samples. The full delay starts again.

Change PT to `400ms`. Two wet scans should now be enough. If it still takes five, check the build result and the scan interval.

For a delay after the input falls, try `TOF`. For a fixed pulse, try `TP`. Give each timer a separate instance name so they keep separate state.

### sfc - Sequential Charts

Require two wet scans in a row. Begin in `dry`. One wet sample moves to `check`. Another moves to `pump`. Losing the input returns to dry.

Watch the active step. Scan 2 checks, scan 3 starts the pump and scan 7 returns to dry. The new step acts in the scan that selected it.

@example drain.sfc

**Try one wet scan**

Stop and flash again to start in the INITIAL step. Force `rig.FLOODED=1`. Step once, change it to 0 and step again. You should see dry, check, dry. RUN stays low.

Try two wet scans. Inspect `pump.X` to see whether the pump step is active. `pump.T` tracks seconds spent there. Ordinary actions reset on exit. Latched actions need an explicit reset.

If the chart sticks at check, inspect both outgoing TRANS statements. One tests the flood signal and the other tests its inverse. Clear the force when done.

## text mi:program_card Text & Rules

Follow an input all the way to an output. Then disconnect the input. Use the correct controller for each program.

### st - Structured Text

Read `:=` from right to left. `<> 0` asks whether the reading is nonzero. The pump receives the answer.

Flash this `.st` file. Step once dry and once wet. RUN rises in column 2. When water recedes, the same line stops the pump.

@example drain.st

**Require permission**

Keep the header and replace the body. Let `permit` read redstone at the controller. With the lever off, the pump must be off even in a flooded pit.

```st
permit := redstone > 0;
IF permit THEN
  drain.RUN := rig.FLOODED <> 0;
ELSE
  drain.RUN := 0;
END_IF
```

Flip the lever while the pit is flooded. Step after each change. Check permit first, then RUN. With the lever off, permit should read 0. If the pump stays on, check the ELSE assignment and any output forces.

### strings mi:rom_1 Functions and strings

Use a CISC III or RISC III. Flash the program on the next page and step once. Look for A-水泵 in name. Both n and pos should be 4. The first character is at position 1.

@example station.st

Replace Tag('水泵') with Tag(). The default input '01' gives A-01. Try Tag('') to pass an empty string. RETURN exits the function early with ---. FIND now returns 0.

**Budget memory**

STRING[8] reserves 36 bytes. The length and each of the eight Unicode code points take four bytes each. Local copies use the stack. Try LEFT(name, 2) before writing to a shorter variable. An overflow stops the scan.

**Share the function**

Move the function to data/plant/mi/plc_library/tag.mipl in a data pack. Put #!MI-PLC 2, #@kind library and #@license followed by your license name on separate lines at the top. Reload the pack and add #@use plant:tag to the main header. Flash again and repeat all three tests.

Libraries can import libraries too. Try #@use mi:st/percent and put pct := PercentOf(15, 20); in the body. Look for 75. This imports ClampInt from mi:st/interval. For a circular import, check the module and line in the diagnostic.

### mixed - Mixed Programs

A rung stores the flood signal in coil `wet`. Structured Text reads that coil to drive the pump. Paste the `.mipl` file in mixed mode.

Change the input from 0 to 1. Step and inspect wet. Lines run in order. The next line can already use the new value.

@example drain.mipl

**Swap the lines**

Save a copy. Put the assignment before the rung and flash. Step through a change from dry to wet. The assignment now reads the previous value of wet. Start and stop both lag by one scan.

Restore the original order. Watch the rung in the diagram and wet in the variable list. If wet is right and RUN is wrong, check later assignments and forced values. Keep one writer per output.

### rules minecraft:redstone Basic Rules

Use a Basic Controller with its built-in CPU and memory. Label the rig `rig` and pump `drain`. Connect both by data cable. Select pit drainage and leave it unarmed.

Copy the `.rules` program to the Basic Controller. You can also write the body in a Book and Quill and use it on the controller.

@example drain.rules

**Test local permission**

The default Basic Controller interval is ten ticks. Flood the pit and wait two scans. The pump should reject START. Check the source, intake face and inlet before authorizing the pump locally.

Wait another scan. Watch the receiving inlet after the pump starts. Once a bucket arrives and the rig clears the flood signal, the next scan should issue STOP.

**Disconnect the input**

Stop the pump locally first. Disconnect the rig's data cable. The controller should report the missing point. It skips the entire rule, including ELSE. Do not rely on that branch to stop equipment after a disconnection. Reconnect and check the error clears.

To test with a lamp, use `SIGNAL 15` and `SIGNAL 0` as the actions. Place a redstone lamp beside the controller. A target mismatch usually means you picked a PLC instead of the Basic Controller.

### faults mi:rom_1 Find a Fault

Use a spare PLC with a RISC II and no production equipment attached. Back up the program, stop the PLC and choose ST. Flash these three lines and step once.

```st
VAR seconds, rate : INT; END_VAR
seconds := 0;
rate := 12 / seconds;
```

Division by zero stops the scan. Reopen the editor and press F8. The red line number and underline point to the expression. PC gives the address of the instruction that stopped the CPU.

**Check before dividing**

Keep the first two lines. Replace the third with this guard, flash and step. With zero seconds, rate should be 0.

```st
IF seconds > 0 THEN
  rate := 12 / seconds;
ELSE
  rate := 0;
END_IF
```

Change the 0 in line 2 to 3. Flash and step again. Look for rate = 4 in the variable list. If a sensor supplies the divisor, check that it is online too.

F8 also opens a matching C header. Check the original files if the source or header changed. With a binary-only ROM, look up the PC in the map from the original build.

**Match the map**

Press F3 + H and hover over the ROM. Compare MIRM with the first 16 digits of the image SHA-256. If MAP appears, compare it with the .map file too.

A blank line can move the line numbers without changing the executable. Keep the original map when sharing a binary.

## c mi:rom_1 C & Headers

Start with a scan function. Add a timer, move its delay into a local header and share the setting with another player.

### scan - C Entry Point

Select C and flash this example. Each scan calls `scan` once. Check that the point is valid, then read it. Both conditions must be true to send 1.

Column 1 is a valid zero. Column 2 is a valid one. Check that the names in quotes match the device bindings.

@example drain.c

**Trace a decision**

`mi_valid` checks the validity bit. When the left side of `&&` is false, the right side is skipped. Store validity and the reading in separate variables to distinguish a missing signal from a zero reading.

A missing device binding can stop the controller before scan starts. Reconnect the device and correct the binding before debugging the function.

Use one entry point, either `void scan(void)` or `int main(void)`. Return at the end of the scan. A loop waiting for the next flood would keep checking the same snapshot.

### std mi:temperature_sensor Delay in C

Keep the drain header and replace the body with this program. `MI_SCAN(2)` asks for a scan every two ticks. The preset of 10 in `mi_ton` counts ticks.

Hold the input high. The fifth wet scan should start the pump. Change 10 to 20 and flash again. It should now take ten scans.

```c
#include <miplcstd.h>
MI_SCAN(2);
static mi_timer delay;

void scan(void) {
  bool wet = mi_valid("rig.FLOODED")
    && mi_read_bool("rig.FLOODED");
  mi_write_bool("drain.RUN",
    mi_ton(&delay, wet, 10));
}
```

Declaring the timer outside the function keeps elapsed time across scans. Clearing delay every scan would prevent it reaching ten ticks. Try dropping the input on scan 4. The delay starts over.

Give each pump its own `mi_timer`. Sharing one state would let two signals overwrite each other. For an off-delay use `mi_tof`. For a fixed pulse use `mi_tp`.

To count rising edges give each signal a `mi_edge` and pass it to `mi_rising`. A string of ones counts once. Use `mi_read` and `mi_write` for floats and the `_i32` versions for integers. Limit speed to 0 through 100 with `mi_clamp`.

### video mi:dot_matrix_display Draw a Line in C

Place a panel on a PLC with 64 KiB of SRAM. Wait for the BIOS to light up. Select C and burn this program on a stopped test bench.

Step once. Wait a few ticks and look for READY below the heading. Step again. The status page gives way to a line with one dot missing. Right-click to zoom in.

```c
#include <miplcstd.h>
static int step;
void scan(void) {
  if (step == 0)
    mi_print("READY\n");
  if (step == 1) {
    mi_screen(MI_SCREEN_CLEAR);
    mi_hline(160,180,479,true);
    mi_pixel(320,180,false);
  }
  if (step < 2) step=step+1;
}
```

**Find the missing dot**

Start at the top left. Count x to the right and y down, both from zero. On row 180, `mi_hline` lights columns 160 through 479, including both ends. That makes 320 dots. Passing false to `mi_pixel` erases column 320, leaving 319 lit.

Change false to true, burn again and step twice. The gap should close. A reversed line or an endpoint outside the screen discards the whole line.

**Try another page**

Call `mi_screen(MI_SCREEN_TEXT)` before the first print for 40 columns and 22 rows. Use `MI_SCREEN_BIOS` to return to the built-in page with 20 log rows. `MI_SCREEN_CLEAR` clears the graphics page. Clear once when switching pages to keep earlier strokes.

Use `mi_print` for a literal or `mi_putc(65)` for A. The font uses ASCII and substitutes a question mark for unsupported characters.

Each scan accepts 256 bytes. Count one per text byte and eight per page change, pixel or line. For a large drawing, save the next row in a static variable and continue on the next scan.

**Watch the log scroll**

Stop and save the line exercise. Leave the built-in BIOS in place. Run the next program on the main chip. It prints one letter and one line feed per scan.

@example scroll.c

After Z, the heading stays put. H through Z fill 19 rows. The cursor sits on a blank row. Change 10 to 13 and burn again. Each letter overwrites the start of the same row until only Z remains. The display firmware handles line feeds and scrolling.

### include - Share a Header

Make the start delay easy to adjust on site. Create a UTF-8 file called `plant.h` with the lines shown here. Drag it into the editor. Find it under Headers and choose Include.

```c
#ifndef PLANT_H
#define PLANT_H
#define WET_TICKS 10
#endif
```

Keep the standard library at the top of the timer program and add the quoted include. Change the final argument of `mi_ton` to `WET_TICKS`. Build and repeat the five-scan test.

```c
#include <miplcstd.h>
#include "plant.h"
```

Replace 10 with 20. Drop the file again and flash. Expect one second. Copy Pkg includes local headers, so remove unused ones before sharing.

**Server-wide settings**

In a data pack use `data/factory/mi/plc_include/pumps.h`. Reload the pack and refresh Headers. Change the include.

```c
#include <factory:pumps.h>
```

Ask another player on the server to check that pumps.h appears. An installed ROM keeps its old values until you rebuild it. On a new server, install the shared header before rebuilding.

One file can hold 32 KiB. Local and shared collections each allow 64 files and 128 KiB total. Source and encoded local attachments also share a 32,000-character editor limit.

### hysteresis mi:water_pump Two Level Limits

Start at the high mark and stop at the low mark. A single threshold can switch the pump on and off with every small fluctuation.

Leave the output disconnected. Force `tank.LEVEL` to 4, 20, 12 and 5. Step once per value and watch pumping.

```c
#include <miplcstd.h>
static bool pumping;
void scan(void) {
  float v = mi_read("tank.LEVEL");
  if (v >= 20) pumping = true;
  if (v <= 5) pumping = false;
}
```

Expect off, on, on, off. At 12 neither comparison succeeds, so pumping stays on. Return to 12 from 5 and it stays off. This memory between two thresholds is hysteresis.

These levels are for the exercise. Check units, range and loss of signal before connecting an output. Release all forces, check `mi_valid` in the live program and send the result to the intended pump.

## native mi:cpu_1 Native Assembly

Use one input slot to test for a nonzero value on two processor families. Calculate addresses first, then check each write against the traces.

### maps mi:data_cable Find Slot Zero

Inputs and outputs each have 512 slots of four bytes. Inputs begin at `0xE000` and outputs at `0xE800`. Add `4 × n` to the base for slot n.

Select Full on an assembly page. In the header check slot 0, both aliases, point names and types.

```io
#@input 0 rig.FLOODED REAL
#@output 0 drain.RUN BOOL
```

In decimal, input 0 is 57344 and output 0 is 59392. They differ by 2048. For slot 1 use 57348 and 59396. Change both the declarations and the addresses in the program.

Input is a snapshot at the start of a scan. Writes go to an output area and reach the pump after a successful scan. HLT ends the scan. Check the pump itself to see how much water moved.

### risc mi:risc_cpu_2 RISC ASM

Install a RISC processor and flash the `.mrasm` file. Find the line loading 57344 into R1. LDR fetches all 32 bits from input slot 0.

Test both 0 and 1. Start dry and confirm a zero output. When the rig reports water the output should become 1.

@example drain.mrasm

**Preserve the flags**

Positive and negative floating-point zero differ in the sign bit. A left shift discards it. `MOV.S` updates the zero flag. The next MOV clears R0 without S, leaving that flag intact.

`MOVW.NE` writes 1 to R0 only for a nonzero reading. STR writes to R1 plus 2048. If the pump never starts, look for an extra S on the MOV that clears R0. It would replace the flag you need.

Compute the output address from the STR offset. It should be 59392. Each RISC instruction uses four bytes. Numeric branches count words relative to the next instruction.

R0 through R12 are general registers. R13 is the stack pointer, R14 holds the return address and R15 is the program counter. The drain program uses just R0 and R1.

### cisc mi:high_speed_processor CISC ASM

CISC II uses 16-bit AX. Read the upper half from 57346. Mask its sign with 32767 and OR in the lower half from 57344.

Try it on the High-Speed Processor. Reading just the lower half would miss a float of 1.0. Those bits are all zero.

@example drain.mcasm

Switch to **CISC III** for the next 32-bit program. EAX reads the entire slot. Decimal 2147483647 clears the top bit, leaving the other 31.

Both programs use `SETCC NE` to save the result in RLO. Clear the destination, store RLO to the low byte with `RLO.ST AL` and write the result back.

@example drain32.mcasm

**Swap the programs**

Stop and back up the controller. Build the AX version for CISC III. Look for the invalid register diagnostic. Switch back to EAX, rebuild and confirm that RUN follows the water signal.

Use AX, CX, DX and BX in 16-bit mode. Their 32-bit counterparts are EAX, ECX, EDX and EBX. CISC instructions vary in size. Short .S and long .L jumps both count bytes.

### video mi:dot_matrix_display Screen Calls

Start on the BIOS page. Choose RISC ASM, burn the next listing and step twice. Each step writes A followed by a newline. The service numbers and characters here are decimal.

```risc_asm
.global main
main:
    MOV R0, #65
    SVC #16
    MOV R0, #10
    SVC #16
    HLT
```

Choose CISC ASM on CISC II. For CISC III change both occurrences of AX to EAX. Both architectures should print the same A.

```cisc_asm
.global main
main:
    MOV AX, 65
    INT 16
    MOV AX, 10
    INT 16
    HLT
```

**Plot one dot**

Load 3, 320, 180 and 0 into R0 through R3. Run `SVC #18` and halt. Zoom in and check the centre. On CISC II use AX, CX, DX and BX with `INT 18`.

Change 3 to 4 to erase the dot. Commands 5 and 6 draw and erase a span. The fourth value is its final column. Use 0, 1 and 2 for BIOS, text and blank graphics. Zero in the first register means queued. A full queue returns minus one.

**When the stack paints the screen**

Pixels share SRAM with variables and the stack. Lower rows can sit just below the stack. It grows down from `0xC000`. If stripes appear along the bottom, stop. Check for unmatched PUSH and POP instructions. On a factory controller with Diagnostics installed, note SP, PEAK/B and V.LO.

Writes to mapped SRAM can change pixels. Continuing into unmapped memory triggers a bus fault. With Diagnostics installed, check ADDR and then inspect the instruction at PC.

### bios mi:factory_controller Write a BIOS

Run a simple program on a factory controller. Stop it and back up its source. Leave the main ROM in place. Fit 64 KiB of SRAM and a display. Place a blank 16 KiB ROM in B. You can do this on a regular PLC too.

Choose BIOS and C. Use Copy on the code page and paste the whole program. Choose Full to see the `#@target bios` line. Keep it. Press Burn BIOS. The controller stops and repeats its self-test. This example runs once per cold boot.

@example boot.c

**Test the handoff**

64 KiB is 65,536 bytes. Look for SRAM OK. Go back to the controller and step once. The original program should advance by one scan.

Change the threshold to 131072 and burn again. Look for ADD SRAM on the panel and `BIOS_HOLD 64` on the controller. The main program cannot start. You chose 64 as the reason code. Restore the threshold or remove B while stopped. Try another step.

**Replace the display routine**

Save the C source first. Choose Diagnostics and confirm the draft change. The editor fills in the complete assembly for this CPU. Find main, then debug_console. Burning installs it.

On RISC, load the routine address into R0 and use `SVC #24`. On CISC, use AX or EAX and `INT 24`. HLT ends the startup code and hands off to the main chip. The display routine must also return with HLT before its watchdog trips.

**Move the log down**

In debug_console, change the value 13 to 14. Leave the address alone. This moves the first log row down by one. Follow newline and scroll to see how the firmware makes room at the bottom while keeping the heading still.

Burn the edit. In the main editor, run the scrolling exercise from the C display lesson. Expect T through Z and a blank line. Change 14 back to 13 and try again. S should now appear at the top.

**Hand control to MAIN**

By default, returning or executing HLT hands off to MAIN. Write MI_KEEP_BOARD to MI_BOARD_CONTROL first to keep memory and page mappings. Reserve any live ranges in the main program.

For a standalone B chip, write MI_RESIDENT. The firmware keeps running across powered ticks without MAIN. An endless loop has no overall time limit. Stop and remove B to recover.

**Backup and recovery**

Copy Pkg preserves the source. Export Image reads the installed binary. Drag it into another BIOS editor, check the CPU and capacity and confirm. An image alone has no editable source.

If boot stops, read the error and reason code. Stop the controller and remove B. Leave the main ROM and LIB in place. Check that the built-in BIOS starts. Repair your firmware on a spare controller.

### table - Read an Opcode

Hover over an instruction for its format, operands, flags and checks. Look up hexadecimal `1A` in the RISC tables. The first line gives LDR and its base cycle count. Rd is the destination. Inside the brackets are a base address and an offset.

Compare `LDR R0, [R1]` with that entry. With no offset it reads the address in R1. For a write, look up `1D STR`. Both check the address.

Find `0F8B` and `0F86` in the CISC tables. The first writes a condition to RLO. The second stores it to a single byte. That explains why the example clears the register first.

To compare programs, record cycles and the share of the scan budget for the same input and chassis. W means the current width and N is the element count. Fetches, memory access and peripheral costs affect the total.

## io mi:factory_controller Scans & Devices

Start with one scan and an image. Use actual readings for maintenance, experiments and orders. Check the result before acting on it.

### last_page mi:ram_1m Read the Last Page

Use a spare PLC with a RISC III CPU, one 1 MiB SRAM chip and a main ROM. Leave room for a table at 0x9000 and a temporary window at 0xA000. The C program writes the last four bytes of physical memory.

@example clock-page.c

**Step twice**

Check passes and echo. Both should go from 1 to 2. Look for 1048576 in capacity, 16000000 in cpu_hz and 4000000 in ram_hz.

A normal pointer cannot reach the end of 256 MiB. The program maps virtual page 0xA000 to the final 4 KiB with read and write access. A read at 0xAFFC gets the last word. Set the page count last. Zero turns the mapping off.

**Swap a chip**

Stop and fit a 64 MiB chip. Its 16 MHz bus removes three wait cycles per transfer beat. Add one early chip and repeat the test. Which chip sets ram_hz now?

**Set a cycle budget**

Write zero to MI_CPU_HZ for the default profile. Tiers I, II and III top out at 1, 4 and 16 MHz. At 16 MHz a scan every tick gets 800000 cycles. Above 85 °C the budget halves.

**Speed up an existing program**

On a spare tier II PLC, fit a MAIN chip that scans every two ticks. Note its cycle budget. Stop the PLC and burn this C program into B. Leave MAIN in place.

@example boot-clock.c

At 4 MHz the very first scan has 400000 cycles. Step once, check the initial variable values and watch the temperature. Stop and remove B to restore the original budget.

MI_KEEP_CLOCK retains only the selected clock. MI_KEEP_BOARD transfers the entire RAM of the B program, which can overwrite initial values in MAIN. Use it only when the two programs agree on a memory layout.

### gbr mi:dot_matrix_display Draw Color Bars

The stock BIOS always uses monochrome output. For color, fit a spare PLC with RISC III, at least 1 MiB of SRAM, a blank B chip and a dot matrix display. Leave MAIN empty. Open BIOS, choose C and burn this program.

@example boot-gbr.c

**Read the bars**

The first three bars should be green, blue and red. Zoom in on the lower ramp. It runs from black on the left to white on the right. The firmware fills one row and uses DMA to copy it to the following rows.

Starting at MI_VIDEO_BASE, write three bytes per pixel in green, blue, red order. A row uses 1920 bytes and a full frame takes 691200 bytes of SRAM. Try changing one bar. Pure blue is 0, 255, 0.

**If the screen stays dark**

Check that the full frame fits. The CPU and display have separate address windows. If the display IOMMU is active, give it read access to every page of the frame. Look at interrupt 13 and MI_FAULT_ADDR for a failed transfer.

MI_RESIDENT keeps B in charge after the program returns. Stop and remove B to restore the stock monochrome screen.

### runtime mi:ram_2 Scans & Images

Take the working ST drain program. Record the CPU, interval and cycles used. Add `SCAN 5` at the start of the body and build. At 20 ticks per second, expect four scans per second.

Shortening the interval does not raise the per-scan budget. If the watchdog trips, stop the machine, preserve your readings and check loop bounds. Move a long inventory pass into a background task. Keep the pump interlock in the cyclic program.

**Move the program**

Export the image in the editor. Find the `.mirm` file in the game's `mi-plc` directory. Back up the target controller and drag in the image. Check architecture and size before confirming. Verify bindings and single step after flashing.

The compiler produces target assembly before assembling and linking. A dual image has separate code sections. The ROM must fit the entire file. A RISC-only image cannot run on CISC.

An export contains the installed version. An image alone has no editable source. Use Copy Pkg or a share code to move source and local attachments. For retention and extra memory, see the Engineer’s Manual.

### points mi:data_cable Labels & Fields

Use the network monitor on a data cable. Look for `rig` and `drain`. Check wiring if one is missing. Give duplicates unique names. Sneak and use the monitor on the rig controller to see its fields.

Compare `rig.FLOODED` and `drain.RUN`. The first reports water. The second requests a pump state. The part before the dot is a device label or alias. The part after it is a field. A running pump can still have a blocked inlet.

**Keep spare picks**

Read `rig.cutter_pick.remaining` and `rig.cutter_pick.spares`. A remaining fraction of 0.05 means 5%. The second field counts spares at the maintenance port. Add picks and check that it rises.

Leave room for scrap. Check spare stock before sending one `rig.cutter_pick.replace` request. Watch for maintenance, consumed parts and restored life before resuming. Try a manual change before automating it.

### lab mi:reverse_engineering_lab_controller Log a Lab Test

Start a cell project and save a prototype. Name the lab `bench`, connect the cable and select ST on the PLC.

Run every two ticks. The first scan sees the old result. Step again. Wait for `run_id` to change before taking a reading.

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

`LAB_PASS` reports a virtual pass. On failure, locate the first breach with `LAB_STEP`, then inspect `LAB_PROBE` and `LAB_METRIC`. Cell voltage uses half units, so 136 means 68 in the replay.

Change one wire and rerun the same case. If the first breach moved, compare the traces. Write 0 to stop triggering tests and keep the previous result. Each lab accepts at most one virtual test per tick.

**Select a case**

- Cells use 1, 2 and 3 for standard, material saving and high throughput.
- IGBT uses 4, 5 and 6. Spindles use 7, 8 and 9 in the same order.
- CPUs use 10 for tier II and 11 for tier III. Their material-saving cases are 12 and 13.
- Use 14 for wired networks and 15 for radio.
- Use 16, 17, 18 for casting and 19, 20, 21 for polymer. Each group runs standard, economy and fast in that order.
- Use 22, 23, 24 for wire and 25, 26, 27 for dust recovery in the same order.
- Use 28, 29 and 30 for 1, 8 and 64 MiB memory. Metrics 32 through 35 report margin, words delivered, heat and routing cost.

Save the original wire design and change the example to test 22. Wait for the run counter to advance. Check for a value of 20 at step 4 on probe 2. Replay the full trace. Heat A peaks at 67. The PLC reports the first violation.

Virtual runs cost no materials. Confirm a physical run at the bench to obtain a dossier. The PLC cannot authorize that expenditure.

### orders mi:inventory_sensor Read an Order

Enter `mi:steel_plate 9 1 12` on a Factory Controller. Order nine plates at priority 1, due in twelve minutes. Keep the machines stopped.

Run this mixed program. CALL results arrive across scans. Check COUNT, then wait for head.OK before trusting a zero.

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

With just that order, need should read 9. The seconds in due should fall. Add a higher priority order and watch the head change. Save the original ID before a delivery so it cannot go to the next order by mistake.

**Check physical stock**

Point an inventory sensor named `dock` at the finished goods barrel. Query plates with `mi:inventory_count`. Once COUNT is sufficient, pass ID and QTY to `mi:order_deliver`. Wait for its response before crediting the shipment.

For a full delivery, check both OK and FINISHED. Plates remain in the barrel. Subtract previously credited stock on the next order. Follow the Starter Guide's steel line exercise twice. The second order should wait for 18 plates in total.

**Unknown result**

If power fails while reporting three plates, disable the delivery trigger. At the receiving controller, enter `?7` for order 7. Use your own ID. Check the delivered count, balance and last credit. Enter `?` for the queue. Six remaining out of nine means three were credited. All nine can still be in the barrel.

Check completed orders before clearing them. A missing order tells you nothing about delivery. Make sure the program starts with delivery disabled. Click “Reset after review” on the sending controller. This clears working variables and leaves it stopped. Step once and check the balance before you run. A CPU swap or a world reload cannot acknowledge a delivery.

### stock mi:inventory_sensor Take Three Ingots

Use an isolated chest with 20 iron ingots. Point an inventory sensor named `warehouse` at the chest. Wire it to a stopped PLC. Remove any funnels or arms so you can count loose ingots. Build the program below.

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

**Step through the transfer**

- Step once to reserve three ingots. All 20 stay in the chest. The hold lasts 60 seconds by default.
- Step again to read r.ID. Only this controller can use the handle during this boot. Stage 1 sends the withdrawal. Look for 17 in the chest and three above it.
- Step once more. With c.OK true and c.STATUS at zero, stage reaches 2. Further steps leave the chest at 17.

**If the count looks wrong**

A failed reservation sets stage to -1. A failed withdrawal sets it to -2. Check stock, the sensor face and the time limit.

For an unknown result, collect any loose items and count them with the contents of the chest. A reset or power loss clears stage. Remove the test stock before resetting to prevent another withdrawal.

### room mi:factory_controller Build a PLC Room

Place one factory controller and two PLCs on a test line. Fit each with a CPU, SRAM and a main ROM. Supply LV power to each and connect them to one data cable. Label the PLCs `line` and `spare`.

**One valve per line**

Connect two pump outlet valves to the network. Label them `west` and `east`. Set both to 25%. Stop the first PLC, bind pipe to west in the editor and flash this program.

```st
#!MI-PLC 2
#@target plc
#@bind pipe : valve
pipe.open := 90;
```

Move this ROM to the controller’s LIB slot. Fit a blank ROM in the first PLC. The controller uses its main slot for its own program. Schedule downtime before swapping chips.

**Try one station**

At each PLC open Link to PLC room, select the controller, then choose Manual only. Open PLC room on the controller. Identify the first PLC by position. Back up old programs, select the station, press Flash ROM and check the LIB fingerprint.

When the row reads Written, stopped, check that pipe still points to west. Step once at the PLC. West should open to 90% and east should stay at 25%. Flash the second PLC, bind pipe to east in its editor, save the binding and step once. East should reach 90% too.

**Add a row of PLCs**

Select both, cycle Group to 2 and press Assign. Use the top left filter to show G2. For the next upgrade, stop the group, flash, check each result and start it separately. One room supports 64 stations in eight groups. Select up to 16 at once.

A power cut, a lost link or a chip swap can interrupt a write. The old ROM changes only after the new image passes POST. Source, debug maps and live variables stay off the wire. Finished stations keep their updates if another fails. Pair replacements again.

### inspect mi:factory_controller Inspect a Group

**Step one PLC**

Load this counter on two test PLCs. Leave both stopped. On the controller open PLC room, then Inspect. Enter n and press Watch. Note both values.

```st
VAR n : INT; END_VAR
n := n + 1;
```

Return to the room. Select only the first PLC, press Step and check its position. Watch n again. Only the first value increases by one. Both stay stopped. A step drives real outputs. Make sure the line can move safely before trying the valve exercise.

**Compare a sample**

Start the first PLC. Watch n and press Pin. Wait half a second. Amber marks changes. Hover for the pinned value and peak stack use. T shows the world tick. Each # counts scans on one PLC. Scan periods may differ.

Watch up to four names, such as `n, levels[2], out:pipe.open`. A dash means absent. Clear the field to see hardware. Copy takes one sample across this group's pages. Going back clears the pin.

### deploy mi:rom_2 Flash from a Program

Use the LIB chip from the room exercise. Install a different program in the PLC named `line` and stop it. Back up the controller program and flash this code. Stay in single-step mode.

```st
r := CALL("mi:plc_flash", DEVICE := "line");
```

Unlink at the PLC and select the controller again. Check the main program fingerprint and choose Allow this program. Step the controller, wait a few ticks and step again. r.ACCEPTED at 1 means the request entered the queue. Check the row for the final result. Start the updated PLC separately.

For a read-only check, step this program twice on the controller. Changing the controller program does not transfer automatic write access to the new program.

```st
s := CALL("mi:plc_status", DEVICE := "line");
```

With s.OK at 1, s.CURRENT at 1 means the station image matches LIB. s.RUNNING and s.FAULT show its state. s.GROUP is the group number. s.ENABLED shows write permission for the current program. s.TRANSFERRING means the controller queue is still active.

Duplicate labels prevent program addressing. Check labels, facing relay pairs, line of sight and loaded chunks. You can unlink at the station even when its controller is offline.

### wiring mi:network_switch Find the Slow Hop

Supply power to both machines. Put a port against each PLC. Line up the sockets with the cable. Run the copper trunk straight. A switch connects on all six sides. Place one at every corner or fork. Existing data cables and microwave relays work at base speed.

**Replace a span with radio**

Remove three consecutive trunk blocks. Put a microwave relay at either end of the gap with their antennas facing one another. Leave the middle clear. Use an empty hand to check the peer and speed. Maximum range is 256 blocks. Check facing, loaded chunks and opaque blocks along the path.

**Compare the same image**

Flash a station with a different program. Hover over its row and note the rate and ticks. Restore the old chip at the station. Keep LIB unchanged. Try a faster switch on its own. The slowest segment still sets the rate.

Basic links carry 1 KiB/t. Upgrade both ports, all switches and all trunks for 8 KiB/t wired. A fast X-slot card can replace the external port at the central controller. Regular PLCs use external ports.

Upgrade both radio bridges to reach 4 KiB/t over the air. Uploads share any common segments. With no contention, divide the image size by bytes per tick, round up and add one tick for final validation.

### analog mi:spi_analog_card Wire an ADC and PWM

Stop the central controller. Fit the analog card in X0 and a high-speed network card in X1. Put a redstone block on the north side and dust on the west. Use world directions. Burn this ST program to the main ROM.

```st
SCAN 1
v := CALL("mi:spi", SLOT := 0, FRAME := 4096);
n := CALL("mi:spi", SLOT := 1, FRAME := 4096);
p := CALL("mi:spi", SLOT := 0, FRAME := 8196);
d := CALL("mi:spi", SLOT := 0, FRAME := 14335);
```

**Step through the replies**

Each CALL waits for a later scan. Step five times. Check all four OK flags. Expect v.RX to read 4095 and n.RX to read 8192. Remove the redstone block and step again until v.RX returns to zero. Each signal level adds 273.

p sets a period of four ticks. d sets the duty value to 2047. Run continuously. The dust lights for two ticks and goes dark for two. Stop to turn it off. An analog card in X1 takes input from the south and drives the east. Select SLOT 1 for that card.

**Change one frame**

A frame is 16 bits. Send 4096 to read the ADC. Add 2 through 4095 to 8192 for a period. Add 0 through 4095 to 12288 for duty. Send 12288 for off or 16383 for steady on. Each socket commits one frame per scan. Keep direct TX writes and calls to the same card in separate scans.

### preboot mi:network_card Talk Before MAIN Starts

Use two factory controllers. Fit RISC II in A and CISC III in B. Give each 64 KiB SRAM, a 32 KiB main ROM, a basic NIC in X0 and an analog card in X1. Join them with data cable and a basic switch. Put a display north of A and a redstone block south of A. Leave the south of B clear.

**Prepare MAIN**

Stop both controllers. Burn this loader to each main ROM. Copy each controller's own image to a blank chip for its LIB slot. Leave the rescue flag off. The firmware checks both image headers. Compile for each CPU separately.

@example boot-loader.c

**Prepare the BIOS chips**

Fit a blank 32 KiB ROM in each B socket. Disconnect both supplies, remove backup power and let both buffers empty. In the BIOS editor, burn the next listing with LOCAL 1 on the first controller and LOCAL 2 on the second. Power them together. Leave MAIN stopped.

@example boot-link.c

**Check the handoff**

A sends 4D 49 00 FF. B checks the packet and adds one to each of the first two bytes before replying. Each side polls up to 32 times. Look for a short line near the middle of the display. Step each loader once. A should show reply 20042 and sample 4095. B should show reply 19785 and sample 0.

These programs share four bytes at 0x10000. If you move them, change both listings and avoid program data, stack and display memory. CISC II addresses only low memory directly. Use the listed CPUs here.

**Break the link**

Disconnect the cable and cold boot both boards. Expect BIOS_HOLD 2 on A and BIOS_HOLD 3 on B. Both loaders stay stopped. Repair the link and power them up together. Remove the B chip for factory recovery. Packets grant no flash or run permission.

### sequence mi:network_card Sequence a Start in C

Use a basic link. Put a basic card in X0 and a compatible station image in LIB. Name the station line, give it a different program and stop it. Disconnect actuators and back up both programs.

Burn this C program. At the station, select the central controller, check the program fingerprint and choose Allow flash & run control. Confirm, then run the central controller.

```c
#!MI-PLC 2
#@language c
#include <miplcstd.h>
MI_SCAN(2);
int stage, ticks, bytes, rate, radio, members;
void scan(void) {
    mi_spi_reply card = mi_spi(0, MI_NIC_MEMBERS);
    if (!card.ok) return;
    members = card.rx;
    mi_plc_reply s = mi_plc_status("line");
    if (!s.ok || !s.control || s.fault || s.failed) return;
    ticks = s.ticks;
    bytes = s.sent;
    rate = s.rate;
    radio = s.wireless;
    if (s.transferring || s.running) return;
    if (stage == 0 && !s.current) {
        mi_plc_reply w = mi_plc_flash("line");
        if (w.ok && w.accepted) stage = 1;
    } else if (stage == 1 && s.current) {
        mi_plc_reply a = mi_plc_start("line");
        if (a.ok && a.running) stage = 2;
    }
}
```

**Watch stage**

0 waits to submit, 1 means queued and 2 means started. members counts enrolled stations. rate is bytes per tick. radio is 1 on a wireless path. Wait for current even after bytes reaches the full size. ticks records the duration of the last job.

If both chips already match, this example stays at 0. It only starts a station after accepting a write. After a disconnect, check the old chip and the receipt before retrying. A separate mi_plc_stop call can stop the station.

### sequence_st mi:rom_1 Run a Start and Stop Test in ST

Use the same bench with different images in the station and LIB. This program flashes, starts, checks for a running station and sends a stop. Reauthorize the changed firmware. Keep actuators disconnected throughout the test.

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

At stage 3, the station should be stopped. w.ACCEPTED confirms queue entry. s.CURRENT confirms the match. s.CONTROL permits start and stop. With a write-only grant the example stays at 0.

### keyboard mi:spi_hid_card Remap A to B in the BIOS

Stop a factory controller. Fit the SPI keyboard and mouse card in X0, a RISC II, 64 KiB of SRAM and a 32 KiB ROM in each of MAIN and B. Connect LV power. Put the back of a display against the controller.

**Flash MAIN first**

The stock BIOS can display output but has no input driver. Flash this ST to MAIN and leave it stopped. It listens for B.

```st
SCAN 1
v := CALL("mi:spi", SLOT := 0, FRAME := 4096);
IF v.OK AND NOT v.BUSY AND v.RX = 4162 THEN
    seen := 1;
END_IF;
```

**Flash the B chip**

Open BIOS and choose C. Copy the whole example and burn it to B. At boot it enables the card. On each request from MAIN it reads the card, changes A presses and releases into B events and returns the result.

@example boot-input.c

**Try it**

Start MAIN. Right-click the live display and click Connect. Tap A, press Ctrl+Alt+Z to release and close with Esc. Check that seen is 1. The B chip changed 4161 into 4162. For X1, change SLOT to 1 in ST.

Delete both lines that remap keys. Flash B again and restart. Tapping A should now leave seen at 0. Tap B to set it to 1. Removing B restores the stock display and hides Connect.

The server and program receive your input. Never type real passwords. While connected, Esc goes to the guest. Switching windows releases input. Other players can watch, but only one can operate the controller at a time.

**Try the mouse**

Set FRAME to 20480 for X or 24576 for Y. X runs from 0 to 639 and Y from 0 to 359. Frame 16384 reads buttons. Left alone gives 1 and right alone gives 2. Change the condition to v.RX = 1 to latch a left click.

Some shortcuts switch windows. Click Win to hold the guest key, then click it again to release. The Alt+Tab and Ctrl+Alt+Del buttons send the chord only to the guest.
