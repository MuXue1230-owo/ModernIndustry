## arch mi:risc_cpu_3 RISC Architecture & Predicates
Start from zero-basis load/store philosophy and exact 32-bit machine encoding, then master all three MI-RISC tiers, registers, and full predication.

### basics mi:integrated_circuit RISC Basics & 32-Bit Encoding
Why do modern embedded processors favor RISC? Three clean design principles:

- **Load/Store separation:** only `LDR`/`STR` touch memory; every arithmetic and logic op runs register-to-register in 1 cycle with simpler silicon, lower watts, and larger default budgets (RISC III draws just 3 kW for 49,152 cycles!).
- **Fixed 32-bit words & little-endian:** every instruction is exactly **4 bytes** (little-endian RAM, two's-complement signed integers, IEEE 754 binary32 floats), eliminating variable-length decode overhead.
- **Hand-decoding the five 32-bit formats** (bits `[31:28]` = 4-bit condition `cond`, `[27:22]` = 6-bit `op`):
  - **Format A (ALU/FPU):** `cond[31:28] | op[27:22] | S[21] | Rd[20:17] | Rn[16:13] | Rm[12:9] | sh[8:7] | imm5[6:2]`
  - **Format B (Mem / SVC):** `cond | op | Rd[20:17] | Rn[16:13] | s13/u13[12:0]`
  - **Format C (`MOVW`/`MOVT`):** `cond | op | Rd[21:18] | u16[17:2]`
  - **Format D (`B`/`BL`):** `cond | op | s22[21:0]` (word offset from next PC)
  - **Format E (`PUSH`/`POP`):** `cond | op | regmask16[16:1]` (bit per `R0..R15`, excluding `SP`)
- **Hand-encoding a real 32-bit machine word:** take `ADD R0, R1, R2`—`cond = AL(14 = 0xE) << 28 = 0xE0000000`, `op = ADD(3) << 22 = 0x00C00000`, `S = 0`, `Rd = 0`, `Rn = 1 << 13 = 0x2000`, `Rm = 2 << 9 = 0x0400` → OR them into **`0xE0C02400`** (little-endian ROM bytes: `00 24 C0 E0`)! Change it to `ADD.S R0, R1, R2, LSL #2` (add `S = 1<<21` and `imm5 = 2<<2`) → **`0xE0E02408`** (`08 24 E0 E0`)!

### models mi:cpu_1 RISC I / II / III Comparison
MI-RISC is a clean, **fixed 32-bit (4-byte) load/store** architecture with only **53 opcodes** spanning ultra-low-power 8-bit control up to 16 MHz floating-point compute:

| Property | CPU I (`risc_1`) | RISC CPU II (`risc_2`) | RISC CPU III (`risc_3`) |
|---|---|---|---|
| Native ALU width | 8-bit | 16-bit | 32-bit |
| Hardware FPU (`28–30`) | None | None | IEEE 754 binary32 |
| Default budget (PLC / Center) | 4,096 / 16,384 | 12,288 / 49,152 | 49,152 / 196,608 |
| Dynamic clock limit | 1 MHz | 4 MHz | 16 MHz |
| Idle / load power | 100 / 500 W | 200 / 800 W | 600 / 3,000 W |

Every instruction fits one of five regular 32-bit formats: **A** (ALU/shift/FPU/sys), **B** (memory `[Rn, #s13]` and service `#u13`), **C** (16-bit halfword `MOVW`/`MOVT`), **D** (22-bit word-relative `B`/`BL`), and **E** (multi-register `PUSH`/`POP`). All 53 encodings appear in the *RISC Opcodes* appendix.

### regs mi:integrated_circuit Registers & NZCV Flags
Sixteen registers `R0–R15` use standard aliases for the top three:

- **`R0–R3`**: arguments 0–3, return value (`R0`), caller-saved scratch.
- **`R4–R11`**: callee-saved working registers (loop counters, base pointers, state).
- **`R12`**: caller-saved intra-call scratch (ideal for `CMP Rn, #imm, R12`).
- **`R13` (`SP`)**: stack pointer growing downward from `0xC000` (**excluded** from `PUSH`/`POP` lists).
- **`R14` (`LR`)**: link register filled by `BL`.
- **`R15` (`PC`)**: program counter (`RET` encodes `MOV PC, LR`).

**`NZCV` flags & `.S` suffix**: ordinary ALU/move ops leave flags untouched unless you append **`.S`** (`ADD.S`, `SUB.S`, `MOV.S`) or run an explicit compare (`CMP`, `CMN`, `TST`, `TEQ`, `FCMP`), updating `N` (negative), `Z` (zero), `C` (carry), and `V` (signed overflow).

> **Subtraction carry polarity (worked proof):** MI-RISC follows ARM hardware—`Rn - Rm` computes **`Rn + (~Rm) + 1`**, so **NO borrow (unsigned `Rn ≥ Rm`) produces adder carry-out `C = 1`**, and a borrow produces `C = 0`!
> Worked 8-bit proof: `5 - 3 = 5 + (~3) + 1 = 5 + 252 + 1 = 258 = 256 + 2` → carry-out **`C = 1`** (`CS` true); `3 - 5 = 3 + 250 + 1 = 254` (two's-complement `-2`, below 256) → **`C = 0`** (`CC` true). You will never flip `CS`/`CC` again!

### predication mi:level_sensor Full 16-Condition Predication
The top four bits of every 32-bit instruction carry a condition code. Almost **any** instruction accepts a `.cond` suffix (`MOVW.NE`, `ADD.GT`, `STR.EQ`, `RET.LE`), letting you eliminate short branches altogether (a false predicate costs fetch + 1 cycle and changes nothing):

| Suffix | Flag test | Meaning |
|---|---|---|
| `EQ` / `NE` | `Z=1` / `Z=0` | Equal / Not equal |
| `CS` / `CC` | `C=1` / `C=0` | Unsigned `≥` (no borrow) / Unsigned `<` (borrow) |
| `MI` / `PL` | `N=1` / `N=0` | Negative / Non-negative |
| `VS` / `VC` | `V=1` / `V=0` | Signed overflow / No overflow |
| `HI` / `LS` | `C=1 && Z=0` / inv | Unsigned `>` / Unsigned `≤` |
| `GE` / `LT` | `N==V` / `N!=V` | Signed `≥` / Signed `<` |
| `GT` / `LE` | `Z=0 && N==V` / inv | Signed `>` / Signed `≤` |
| `AL` / `NV` | Always / Never | Default unconditional / Never execute |

`B` and `BL` also accept joined shorthands such as `BEQ`, `BNE`, `BGE`, `BLT`, `BLNE` (only `BIC` is bit-clear, not a branch).

### memmap mi:ram_64m 24-Bit Flat Bus & Stack Map
All three MI-RISC tiers share one 24-bit little-endian address space:

| Range | Purpose |
|---|---|
| `0x000000–0x00003F` | Physical IVT (16 × 4 B: vec 0 reset, 4 access fault, 5 SVC, 6–13 IRQs) |
| `0x000040–0x007FFF` | BIOS (`0x0040`), Mask ROM (`0x0800`), User ROM (`0x1000`) |
| `0x008000–0x00BFFF` | Low 16 KiB SRAM; **`SP` (`R13`) grows downward from `0xC000`** |
| `0x00C000–0x00DFFF` | NVRAM retain memory (up to 8 KiB) |
| `0x00E000–0x00EFFF` | 512 input slots (`57344+4n`) and 512 output slots (`59392+4n`) |
| `0x00F000–0x00FBFF` | SYS/GPIO/TIMER/UART, `0xF300` bridge, wide SPI `0xF500`/`0xF900` |
| `0x010000–0x0AFFFF` | Legacy 640 KiB extended SRAM (beyond via `0xF300` MMU up to 256 MiB) |

## native mi:program_card Syntax, Shifts & Addressing
Start from the tier-portable drain interlock, then master immediate expansion, the barrel shifter, and narrow-CPU addressing.

### risc mi:water_pump Cross-Tier Drain Interlock
Set `#@language risc_asm`, `#@isa risc`, and `#@input` / `#@output` headers (inputs start at `0xE000 = 57344`, outputs at `0xE800 = 59392`, 4 bytes per slot—exactly `+2048` apart). Enter at `.global main` / `main:` and end each scan with **`HLT`**.

This single listing runs unmodified on CPU I, RISC II, and RISC III: `MOV.S R0, R0, LSL #1` shifts off the float sign bit and tests all 31 value bits in one cycle, followed by predicated `MOVW.NE R0, #1` with zero branches:

@example drain.mrasm

### imm_shift mi:circuit_board Pseudo-Ops, MOVW/T & Shifter
- **Directives:** `;` comments, `.text`/`.rodata`/`.data`/`.bss`/`.retain`/`.section`, `.global` (**linker rule: `main:` MUST sit at `.text` offset 0—put helper routines after `HLT`!**), `.byte`/`.short`/`.word` (numeric constants), `.space`, `.align 1|2|4`.
- **32-bit load `MOV Rd, #imm32` / `#symbol`**: expands to two words—`MOVW Rd, #lo16` (clears upper 16 bits) + `MOVT Rd, #hi16`. Allowed only for **`R0–R12`** without `.S`. Use a single `MOVW Rd, #u16` whenever the constant fits in 16 bits.
- **Immediate compare `CMP Rn, #imm, Rscratch`**: requires an explicit scratch register (`R0–R12 != Rn`, typically `R12`), expanding to `MOVW` + `MOVT` + `CMP` (12 bytes).
- **Inline barrel shifter**: ALU, move, and compare ops accept a free fourth operand `, LSL #n` / `LSR #n` / `ASR #n` / `ROR #n` (`0..31`) at zero extra cycle cost—e.g. `ADD R0, R1, R2, LSL #2` computes `R1 + R2 * 4` in 1 cycle.

```risc_asm
.global main
main:
    MOV R1, #57344
    LDR R0, [R1]
    ADD R2, R0, R0, LSL #2
    CMP R2, #100, R12
    MOVW.GT R2, #100
    STR R2, [R1, #2048]
    HLT
```

### mem_addr mi:ram_1m Loads, Stores & ADDA/SUBA
Only B-format instructions touch memory, using a signed 13-bit byte offset **`[-4096, +4095]`**:

| Width | Load (unsigned / sign-extended) | Store |
|---|---|---|
| 8-bit byte | `LDRB` (`16`) / `LDRSB` (`17`) | `STRB` (`1B`) |
| 16-bit halfword | `LDRH` (`18`) / `LDRSH` (`19`) | `STRH` (`1C`) |
| 32-bit word | `LDR` (`1A`) | `STR` (`1D`) |

**Why `ADDA` (`32`) and `SUBA` (`33`) matter (worked example):** on 16-bit **RISC II**, ordinary `ADD` truncates to 16 bits—so `0xE000 + 0x2000` wraps to `0x0000` (straight into the IVT!), and on 8-bit CPU I only 8 bits survive! `ADDA` and `SUBA` always run full **24-bit address arithmetic** (`0xE000 + 0x2000 = 0x10000`) with bounds checks—always use them for portable pointer stepping:

```risc_asm
.global main
main:
    MOV R1, #57344
    MOVW R2, #4
    ADDA R3, R1, R2
    LDR R0, [R3]
    STR R0, [R1, #2048]
    HLT
```

## flow mi:program_card Branches, Calls & RISC ABI
Write clean leaf and nested subroutines, multi-register prologues, and C-callable `--module` kernels.

### branch_call mi:program_card B/BL, RET & Multi-Reg Stack
- **`B` (`20`) and `BL` (`21`)**: 22-bit signed **word offset** relative to the next instruction (±8 MiB reach; 2 cycles taken, 1 cycle not taken). `BL` saves the return address into `LR` (`R14`).
- **`RET`**: assembles to `MOV PC, LR`. Leaf functions return in 1 cycle with zero stack traffic and support predicates like `RET.LE`.
- **`PUSH {reglist}` (`22`) / `POP {reglist}` (`23`)**: save or restore any subset of `R0–R12, LR, PC` (**never `SP`**, no duplicates) in one 4-byte instruction (2 base cycles). Classic non-leaf pattern: `PUSH {R4, R5, LR}` on entry and `POP {R4, R5, PC}` to restore and return in one step.

### abi mi:risc_cpu_2 Calling Convention & C Interop
Match this register contract when linking assembly modules with MI-C via `--module`:

| Role | Registers / Stack | Rule |
|---|---|---|
| Args 0–3 | `R0, R1, R2, R3` | First four scalars or pointers |
| Args 4+ | `[SP, #0]`, `[SP, #4]`... | Pushed right-to-left by caller; caller cleans |
| Return | `R0` | Scalar, pointer, or binary32 `float` bits |
| Caller-saved | `R0–R3, R12` | Free for callee to clobber |
| Callee-saved | `R4–R11, SP` | Callee must preserve with `PUSH`/`POP` |

```risc_asm
.global main
main:
    MOV R4, #57344
    LDR R0, [R4]
    MOVW R1, #500
    BL clamp_hi
    STR R0, [R4, #2048]
    HLT
clamp_hi:
    CMP R0, R1
    MOV.GT R0, R1
    RET
```

## math mi:risc_cpu_3 Integer, Multi-Word & FPU
Cover hardware multiply/divide, carry-chained multi-word math, RISC III hardware floating-point, and cycle optimization.

### int_math mi:risc_cpu_2 Multiply, Divide & Carry Chains
- **Core ALU** (1 cycle): `ADD`/`ADC`, `SUB`/`SBC`, `AND`, `ORR`, `EOR`, `BIC` (`Rn & ~Rm`), `MOV`, `MVN`.
- **Register-count shifts** (`12–15`, 1 cycle): `LSL`, `LSR`, `ASR`, `ROR Rd, Rn, Rm` when the shift count lives in a register.
- **Multiply & divide**: `MUL` (`2 × W/8` cycles), `SDIV`/`UDIV` (`4 × W/8` cycles; divide by zero faults).
- **Multi-word arithmetic:** run `ADD.S` / `SUB.S` on the low half to set `C`, then chain `ADC` / `SBC` on the upper half—32-bit addition on 16-bit RISC II takes just two ALU instructions:

```risc_asm
.global main
main:
    MOV R4, #57344
    LDRH R0, [R4, #0]
    LDRH R1, [R4, #2]
    LDRH R2, [R4, #4]
    LDRH R3, [R4, #6]
    ADD.S R0, R0, R2
    ADC R1, R1, R3
    STRH R0, [R4, #2048]
    STRH R1, [R4, #2050]
    HLT
```

### fpu mi:risc_cpu_3 RISC III Hardware FPU & Tuning
**RISC III** provides hardware binary32 floating-point directly on `R0–R12` (`28–30`; faults as illegal on CPU I / RISC II):

| Opcode | Mnemonic | Cycles | Operation |
|---|---|---:|---|
| `28` / `29` | `FADD` / `FSUB Rd, Rn, Rm` | 4 | Binary32 add / subtract |
| `2A` / `2B` | `FMUL` / `FDIV Rd, Rn, Rm` | 5 / 12 | Binary32 multiply / divide |
| `2C` | `FSQRT Rd, Rm` | 16 | Square root |
| `2D` | `FCMP Rn, Rm` | 4 | Compare floats, set `NZCV` |
| `2E` / `2F` / `30` | `I2F` / `F2I` / `FROUND Rd, Rm` | 4 | Int→float, trunc float→int, round |

```risc_3_asm
.global main
main:
    MOV R4, #57344
    LDR R0, [R4]
    I2F R1, R0
    MOVW R2, #2
    I2F R2, R2
    FDIV R1, R1, R2
    FROUND R1, R1
    F2I R0, R1
    STR R0, [R4, #2048]
    HLT
```

**Optimization tips**: replace short `if/else` blocks with predicated instructions; fold ×2/×4/×8 into barrel shifts; pin I/O and bridge base pointers in `R4–R11` and reach nearby registers via `[Rn, #offset]`.

### idioms mi:program_card Branchless & Shifter Idioms
Expert RISC engineers replace slow branches and multiplies with 1-cycle straight-line idioms:

- **1-cycle constant multiply** (`MUL` takes `2 × W/8` cycles; shifted add/sub takes **1 cycle**!):
  - `x × 3`: `ADD R0, R1, R1, LSL #1` (1 cycle)
  - `x × 5`: `ADD R0, R1, R1, LSL #2` (1 cycle)
  - `x × 9`: `ADD R0, R1, R1, LSL #3` (1 cycle)
  - `x × 10`: `ADD R0, R1, R1, LSL #2` then `MOV R0, R0, LSL #1` (2 cycles)
- **Branchless `abs` and `clamp`:** combine `.S` compares with predicated ops for zero branch penalties:

```risc_asm
.global main
main:
    MOV R4, #57344
    LDR R0, [R4]
    MOVW R1, #0
    CMP R0, R1
    SUB.LT R0, R1, R0
    ADD R0, R0, R0, LSL #2
    CMP R0, #1000, R12
    MOVW.GT R0, #1000
    STR R0, [R4, #2048]
    HLT
```

That sequence computes `min(abs(x) * 5, 1000)` with zero branches and zero multiplies!

## system mi:rom_3 SVC, BIOS & 0xF300 Bridge
Drive BIOS display calls, interrupts, dynamic clocks, MMU paging, DMA, and GBR888 directly from RISC assembly.

### svc_irq mi:dot_matrix_display SVC Console, IRQs & Probes
- **`SVC #u13` (`24`, 4 cycles)**: invoke BIOS/board services. `SVC #16` writes byte `R0` to console; `SVC #18` sends `(cmd, x0, y, x1)` in `R0..R3`; `SVC #21` queries hardware info via `R0`; `SVC #24` registers a B-slot display entry in `R0`.
- **`IRET` (`31`, 4 cycles)**: restores flags and returns to `EPC` (IVT `0x10` access fault, `0x14` custom service; IRQ 6=GPIO, 7=TIMER, 8/9=UART, 10/11=X0/X1, 12/13=DMA/display fault).
- **`WFI` (`26`)** idles resident firmware until an IRQ; **`TRAP #u13` (`25`)** raises a debug trap; **`PROBE #u13` (`3F`)** emits a 0-cycle profiler marker; **`HLT` (`27`)** ends the scan.

```risc_asm
.global main
main:
    MOVW R0, #79
    SVC #16
    MOVW R0, #75
    SVC #16
    MOVW R0, #10
    SVC #16
    HLT
```

### bridge mi:ram_64m Direct 0xF300 Bridge & Peripherals
With its 24-bit flat bus and 32-bit `LDR`/`STR`, RISC III drives the entire 0.8.0 board cleanly with offset addressing:

- **Wide SPI sockets**: load `R4` with `0xF500` (`X0`) or `0xF900` (`X1`) and reach ID/TX/RX/STATUS/IRQ at `[R4, #0/4/8/12/16]`.
- **Clocks, MMU, DMA & GBR888**: pin `R5` to `0xF300`—read `MI_CPU_MAX` at `[R5, #132]`, write `MI_CPU_HZ` at `[R5, #128]`, configure CPU MMU at `#0/#4/#8`, launch DMA at `#96..#108`, and switch `MI_VIDEO_GBR888` at `#112/#116`.
- **Full opcode appendix**: flip to *RISC Opcodes* at the back of this book for all 53 opcodes, encodings, cycle formulas, and the `ADDA`/`SUBA` slot-stepping drill.

### kernel mi:plc_backplane Bare-Metal IRQ & MMU Driver
Multi-register `PUSH`/`POP` makes RISC interrupt handlers remarkably tight: one `PUSH {R0, R1, R2, R3, R12, LR}` saves all caller-saved context, and one `POP` plus `IRET` returns cleanly to `MI_EPC`.

This RISC III kernel skeleton boosts `MI_CPU_HZ` to `MI_CPU_MAX` through bridge base `0xF300` (`62208`), installs both a **fault handler** at IVT `0x10` (16, vector 4) and a **timer ISR** at IVT `0x1C` (28, IRQ 7), and returns cleanly with `IRET`:

```risc_3_asm
.global main
main:
    MOV R5, #62208
    LDR R0, [R5, #132]
    STR R0, [R5, #128]
    MOV R1, #isr_fault
    MOVW R2, #16
    STR R1, [R2]
    MOV R1, #isr_timer
    MOVW R2, #28
    STR R1, [R2]
    HLT
isr_fault:
    PUSH {R0, R1, R12, LR}
    MOV R0, #62288
    LDR R1, [R0]
    POP {R0, R1, R12, LR}
    IRET
isr_timer:
    PUSH {R0, R1, R2, R3, R12, LR}
    MOV R0, #62092
    MOVW R1, #1
    STR R1, [R0]
    POP {R0, R1, R2, R3, R12, LR}
    IRET
```
