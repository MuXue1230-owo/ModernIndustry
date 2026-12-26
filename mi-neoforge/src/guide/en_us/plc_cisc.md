## arch mi:cisc_cpu_3 CISC Architecture & Bus
Start from zero-basis computer fundamentals (two's complement, little-endian, IEEE 754) and master the variable-length MI-CISC ISA, register file, flags, and memory map.

### basics mi:integrated_circuit Assembly Basics: Bits, Endian, Float
Four hardware concepts turn assembly from magic into crystal-clear engineering:

- **Fetch–Decode–Execute:** the CPU fetches bytes from `PC`, decodes opcode and addressing mode, executes in registers/ALU, and advances `PC`. Assembly mnemonics map 1-to-1 to those hardware bytes.
- **Two's Complement:** negative integers are encoded as `~x + 1`: `-1` flips `0x0001` → `0xFFFE` + 1 = **`0xFFFF`** (32-bit **`0xFFFFFFFF`**); signed 8-bit spans `-128` (`0x80`) to `+127` (`0x7F`). One hardware adder handles signed and unsigned math identically!
- **Little-Endian Order:** least-significant byte lives at the lowest address—`0x12345678` sits in RAM as **`78 56 34 12`** (`+0=0x78, +1=0x56, +2=0x34, +3=0x12`). That is why 16-bit CISC II reads a 32-bit slot's low half at `[57344]` and high half at `[57346]`.
- **IEEE 754 binary32 anatomy:** `1 sign | 8 biased exp (+127) | 23 mantissa`. Worked `1.0f`: sign `0`, exp `0+127=127` (`01111111₂`), mantissa `0` → **`0x3F800000`**! Both `+0.0` (`0x00000000`) and `-0.0` (`0x80000000`) have all low 31 bits clear—so `AND EAX, 2147483647` (`0x7FFFFFFF`) tests float zero in 1 cycle!

### models mi:high_speed_processor CISC II vs. CISC III
MI-CISC is a variable-length (1–7 bytes/instruction) ISA optimized for code density and hardware industrial acceleration:

| Property | High-Speed Data CPU (`cisc_2`) | CISC CPU III (`cisc_3`) |
|---|---|---|
| Native width / default mode | 16-bit (`CR0 = 1`) | 32-bit (`CR0 = 2`) |
| General registers | `AX..DI` (16b), `AL..BH` (8b) | `EAX..EDI` (32b), `AL..BH` (8b) |
| Direct bus reach | 16-bit (`0x0000–0xFFFF`) | 24-bit flat (`0x000000–0xFFFFFF`) |
| Hardware FPU (`0F10–0F18`) | None (illegal instruction fault) | IEEE 754 binary32 FPU |
| Default budget (PLC / Center) | 8,192 / 32,768 | 32,768 / 131,072 |
| Dynamic clock limit | 4 MHz | 16 MHz |

Both CPUs share the signature industrial extensions: **hardware RLO ladder ops** (`0F80–0F8D`), **16 hardware function blocks** (`0F90–0F9F`), **atomic array ops** (`61–63`), and **`REP MOVSD`/`STOSD`**. All **204 opcodes** are indexed in the *CISC Opcodes* appendix.

### regs mi:integrated_circuit Registers, CR & Flags
Eight numbered general registers (`0..7`) expose 32-, 16-, and 8-bit views:

| Id | 32-bit | 16-bit | Explicit `r8` | Mode-0 low | Typical role |
|---:|---|---|---|---|---|
| 0 | `EAX` | `AX` | `AL` | `AL` | Accumulator, return value, `REP STOSD` fill |
| 1 | `ECX` | `CX` | `CL` | `CL` | `LOOP` and `REP` counter |
| 2 | `EDX` | `DX` | `DL` | `DL` | CISC II high half of 32-bit return |
| 3 | `EBX` | `BX` | `BL` | `BL` | General base, callee-saved |
| 4 | `ESP` | `SP` | `AH` | `SPL` | Stack pointer (grows down; never SIB index) |
| 5 | `EBP` | `BP` | `CH` | `BPL` | Frame pointer, callee-saved |
| 6 | `ESI` | `SI` | `DH` | `SIL` | Source pointer, array descriptor pointer |
| 7 | `EDI` | `DI` | `BH` | `DIL` | Destination pointer for `REP` ops |

- **Control registers** (`RDCR r32, CRx` / `WRCR CRx, r32`, opcode `0F 01`): `CR0` (`0=8b`, `1=16b`, `2=32b`) and `CR_LIMIT` (≤ `0xFFFFFF`). Note `RDCR`/`WRCR`, `MMIO.R32`/`W32`, and FPU instructions always use 32-bit register names (`EAX..EDI`).
- **Flags**: `S` (sign), `Z` (zero), `P` (low-byte even parity), `C` (carry / sub borrow), `O` (signed overflow), plus a dedicated 1-bit **`RLO`** (Result of Logic Operation).
- **16 condition codes**: `O/NO`, `B/AE` (unsigned `<`/`≥`), `E(Z)/NE(NZ)`, `BE/A` (unsigned `≤`/`>`), `S/NS`, `P/NP`, `L/GE` (signed `<`/`≥`), `LE/G` (signed `≤`/`>`).

### memmap mi:ram_64m Memory Map & I/O Slots
All memory and peripherals share one little-endian address space:

| Range | Purpose |
|---|---|
| `0x000000–0x00003F` | IVT (16 × 4 B entries; vec 4 access fault, vec 5 sync service) |
| `0x000040–0x000FFF` | BIOS (`0x0040`) and Mask ROM (`0x0800`) |
| `0x001000–0x007FFF` | Primary User ROM (extended ROM at `0x0B0000–0x0FFFFF`) |
| `0x008000–0x00BFFF` | Low 16 KiB SRAM; **stack grows downward from `0xC000`** |
| `0x00C000–0x00DFFF` | NVRAM retain memory (up to 8 KiB) |
| `0x00E000–0x00E7FF` | **512 input slots** (`0xE000 + 4*n`, decimal `57344 + 4*n`) |
| `0x00E800–0x00EFFF` | **512 output slots** (`0xE800 + 4*n`, decimal `59392 + 4*n`) |
| `0x00F000–0x00F3FF` | SYS, MBOX, PROBE, GPIO, TIMER, UART, board bridge (`0xF300`) |
| `0x00F400–0x00FBFF` | Control Center SPI `X0` (`0xF400`/`0xF500`) & `X1` (`0xF800`/`0xF900`) |
| `0x010000–0x0AFFFF` | Legacy 640 KiB extended SRAM (32-bit direct; beyond via `0xF300` MMU) |

## native mi:program_card Syntax, Addressing & Drain
Compare 16-bit and 32-bit drain interlocks, assembler directives, operand suffixes, and ModR/M + SIB addressing.

### cisc mi:water_pump 16-bit & 32-bit Drain
Declare `#@language cisc_asm`, `#@isa cisc`, and `#@input` / `#@output` bindings in the header. Execution enters at `.global main` / `main:` and ends each scan with **`HLT`**.

Since `rig.FLOODED` is an IEEE 754 float (zero has its low 31 bits clear regardless of sign), compare **CISC II** (splitting the 32-bit slot with 16-bit `AX`) against **CISC III** (one 32-bit `EAX` read), both writing `RLO` via `SETCC NE` + `RLO.ST AL` to slot `59392` (`0xE800`):

@example drain.mcasm

@example drain32.mcasm

### syntax mi:circuit_board Directives, Sections & Suffixes
The MI-CISC assembler uses `;` line comments and standard linker directives:

- **Sections**: `.text`, `.rodata`, `.data`, `.bss`, `.retain`, `.section <name>`.
- **Symbols & data:** `.global <sym>` (**linker rule: `main:` MUST sit at `.text` offset 0—place helper subroutines after `main`'s `HLT`!**), `.byte`, `.short`, `.word` (numeric constants), `.space <bytes>`, `.align 1|2|4` (always put **`.align 4`** before every hardware function block instance!).
- **Explicit forms**: plain `ADD`/`MOV`/`CMP` picks the encoding automatically, or force exact forms via `.M8`/`.MW` (r/m left), `.R8`/`.RW` (reg left), `.A8`/`.AW` (accumulator + imm), `.I8`/`.IW` (reg + imm).
- **Branches**: `JZ`/`JNZ` alias `JE`/`JNE`. Symbolic jumps default to 16-bit `.L`; add `.S` when the target fits within `-128..+127` bytes.

### addressing mi:ram_1m ModR/M & SIB Addressing
All memory operands use square brackets `[...]` and fit in at most **7 encoded bytes**:

| Mode | Example | Notes |
|---|---|---|
| Absolute / symbol | `[57344]`, `[buf]` | 16-bit on CISC II, 24-bit on CISC III |
| Register indirect | `[ESI]`, `[BX]` | Zero-disp ModR/M (`BP`/`EBP` uses 8-bit 0 disp) |
| Base + disp | `[EBP-8]`, `[SI+12]` | Auto 8/16-bit signed disp; `:8`/`:16` forces width |
| **Scaled index (SIB)** | `[EBX+ECX*4+8]` | Scale `1/2/4/8`; **`ESP`/`SP` cannot be index**; optional `[SIB:...]` |
| Address arithmetic | `LEA EAX, [EBX+ECX*4+16]` | Computes address in 1 cycle with no memory read |

Note CISC does not accept `[symbol+8]` directly—load the base first (`MOV EBX, sym`) then index `[EBX+8]`. Also master the **`LEA` trick**: `LEA EAX, [EBX+EBX*4+10]` computes `5 * EBX + 10` in **1 cycle** (8× faster than `MUL`!). This CISC III loop sums four 32-bit slots using SIB addressing:

```cisc_3_asm
.global main
main:
    MOV EBX, 57344
    MOV ECX, 0
    MOV EAX, 0
loop_sum:
    ADD EAX, [EBX+ECX*4]
    INC ECX
    CMP ECX, 4
    JL.S loop_sum
    MOV [59392], EAX
    HLT
```

## flow mi:cisc_cpu_3 ALU, Control, Stack & FPU
Build subroutines, loops, C-compatible stack frames, and hardware floating-point kernels.

### alu_flow mi:high_speed_processor Arithmetic, Shifts & LOOP
- **ALU**: `ADD`/`ADC`, `SUB`/`SBB`, `AND`, `OR`, `XOR`, `CMP`, `INC`, `DEC` (`INC`/`DEC` update `SZPO` while **preserving `C`**, ideal for multi-word loops).
- **Multiply, divide & shifts**: `MUL` (`2 × W/8` cyc), `SDIV`/`UDIV` (`4 × W/8` cyc, divide-by-zero traps). `SHL`, `SHR` (logical), and `SAR` (arithmetic) use `RW` form—the shift count comes from a register or memory operand, not an immediate.
- **`LOOP rel8` (`C9`)**: decrements `CX`/`ECX` and branches while non-zero (1 cyc fall-through, 2 cyc taken; leaves flags intact).

```cisc_2_asm
.global main
main:
    MOV AX, [57344]
    MOV BX, 2
    SHL AX, BX
    MOV CX, 3
acc:
    ADD AX, 5
    LOOP acc
    MOV [59392], AX
    HLT
```

### traps mi:level_sensor Signed vs. Unsigned & Multi-Word
The #1 assembly pitfall is confusing signed and unsigned branches. `CMP A, B` runs the exact same subtraction either way: `0xFFFF` vs. `0x0001` is **`-1 < 1` (`JL`, signed)** AND **`65535 > 1` (`JA`, unsigned)**:

| Relation | Signed (`int`) | Unsigned (addresses, `uint`) |
|---|---|---|
| `<` / `≤` | `JL` / `JLE` | `JB` / `JBE` |
| `>` / `≥` | `JG` / `JGE` | `JA` / `JAE` |
| `=` / `≠` | `JE` (`JZ`) / `JNE` (`JNZ`) | `JE` (`JZ`) / `JNE` (`JNZ`) |

**32-bit addition on 16-bit CISC II:** run `ADD` on the low half to set `C`, then `ADC` on the high half (or `SUB` + `SBB` for subtraction):

```cisc_2_asm
.global main
main:
    MOV AX, [57344]
    MOV DX, [57346]
    ADD AX, [57348]
    ADC DX, [57350]
    MOV [59392], AX
    MOV [59394], DX
    HLT
```

### stack_abi mi:program_card Subroutines, Frames & ABI
`CALL` (`C4`/`C5`) pushes the return address; `RET` (`C3`) or `RET imm16` (`C2`) returns. Follow the MI-CISC ABI to interop cleanly with MI-C via `--module`:

- **Physical RAM stack-frame layout (CISC III, growing downward):**

```text
High    [EBP+12]  arg1
        [EBP+8]   arg0
        [EBP+4]   return address (pushed by CALL)
  EBP → [EBP+0]   saved caller EBP
        [EBP-4]   local0
Low     [ESP]     top of stack
```

- **Arguments**: caller pushes right-to-left and cleans up after return (first arg at `SP+2` on CISC II, `ESP+4` on CISC III).
- **Return**: `EAX` on CISC III; `AX` (16-bit) or `DX:AX` (32-bit) on CISC II.
- **Preservation**: caller-saved `EAX/ECX/EDX` (`AX/CX/DX`); callee-saved `EBX/ESI/EDI/EBP` (`BX/SI/DI/BP`) and `ESP/SP`.

```cisc_3_asm
.global main
main:
    MOV EAX, [57344]
    PUSH EAX
    CALL clamp_pos
    ADD ESP, 4
    MOV [59392], EAX
    HLT
clamp_pos:
    PUSH EBP
    MOV EBP, ESP
    MOV EAX, [EBP+8]
    CMP EAX, 0
    JGE.S done
    MOV EAX, 0
done:
    POP EBP
    RET
```

### fpu mi:cisc_cpu_3 CISC III Hardware FPU
**CISC III** executes binary32 floating-point directly on `EAX..EDI` and 32-bit memory (`0F10–0F18`):

| Opcode | Mnemonic | Cycles | Operation |
|---|---|---:|---|
| `0F10` / `0F11` | `FADD` / `FSUB` | 4 | `r32 = r32 ± r/m32` |
| `0F12` / `0F13` | `FMUL` / `FDIV` | 5 / 12 | `r32 = r32 ×/÷ r/m32` |
| `0F14` | `FSQRT` | 16 | `r32 = sqrt(r/m32)` |
| `0F15` | `FCMP` | 4 | Compare floats, set `SZPCO` |
| `0F16` / `0F17` / `0F18` | `I2F` / `F2I` / `FROUND` | 4 | Int→float, trunc float→int, round |

```cisc_3_asm
.global main
main:
    MOV EAX, [57344]
    I2F EBX, EAX
    MOV ECX, 2
    I2F EDX, ECX
    FDIV EBX, EDX
    FROUND EAX, EBX
    F2I EAX, EAX
    MOV [59392], EAX
    HLT
```

## industrial mi:sync_check_relay Industrial Hardware Ops
The heart of MI-CISC: single-instruction ladder RLO, 16 silicon function blocks, and atomic array engines.

### rlo mi:level_sensor Hardware RLO Ladder Ops
Opcodes `0F80–0F8D` evaluate PLC contact networks directly in the 1-bit `RLO` flag:

- **Contacts** (`r/m8`, nonzero = 1): `RLO.LD` / `RLO.LDN`, `RLO.AND` / `RLO.ANDN`, `RLO.OR` / `RLO.ORN`.
- **Coils**: `RLO.ST` (write 0/1 byte), `RLO.SET` (set to 1 if `RLO=1`), `RLO.RST` (clear to 0 if `RLO=1`).
- **Nesting & flow**: `RLO.PUSH` / `RLO.POP`, `SETCC <cc>` (capture any of the 16 condition codes into `RLO`), `JR rel16` / `JNR rel16` (branch on `RLO`).

```cisc_2_asm
.bss
start_btn: .space 1
stop_btn:  .space 1
motor_run: .space 1
.text
.global main
main:
    RLO.LD [start_btn]
    RLO.OR [motor_run]
    RLO.ANDN [stop_btn]
    RLO.ST [motor_run]
    HLT
```

### hw_fb1 mi:sync_check_relay Hardware FBs I: Timers & Counters
Opcodes `0F90–0F9F` update an entire PLC function block in one instruction and **copy `x[1] != 0` into `RLO`**. Every instance must be **4-byte aligned** (`.align 4`) in SRAM (misalignment faults with `SEGFAULT`), laid out as consecutive 32-bit words `x[0..n-1]`:

| Opcode | Words | Cyc | 32-bit word layout `x[0..n-1]` |
|---|---:|---:|---|
| `HW.TRIGP` (`0F90`) / `HW.TRIGN` (`0F91`) | 3 (12 B) | 2 | `0:IN`, `1:Q`, `2:prev` |
| `HW.SR` (`0F9E`) / `HW.RS` (`0F9F`) | 3 (12 B) | 2 | `0:S`, `1:Q`, `2:R` (`SR` set-dom, `RS` reset-dom) |
| `HW.TON` (`0F92`) / `HW.TOF` (`0F93`) / `HW.TP` (`0F94`) | 7 (28 B) | 4 | `0:IN`, `1:Q`, `2:PT(ms)`, `3:ET(ms)`, `4:prev`, `5..6:64b scan` |
| `HW.CTU` (`0F95`) / `HW.CTD` (`0F96`) / `HW.CTUD` (`0F9D`) | 10 (40 B) | 4 | `0:CU(CD)`, `1:Q`, `2:CD`, `3:R`, `4:LD`, `5:PV`, `6:CV`, `7:pCU`, `8:pCD`, `9:QD` |

```cisc_3_asm
.bss
.align 4
ton_box: .space 28
.text
.global main
main:
    MOV EBX, ton_box
    MOV EAX, [57344]
    MOV [EBX], EAX
    MOV EAX, 1000
    MOV [EBX+8], EAX
    HW.TON [EBX]
    MOV EAX, 0
    RLO.ST AL
    MOV [59392], EAX
    HLT
```

### hw_fb2 mi:temperature_sensor Hardware FBs II: PID, Ramp & Scale
The remaining analog and mailbox blocks follow the same 4-byte alignment and `x[1] → RLO` rule (float fields hold IEEE 754 binary32 bits):

| Opcode | Words | Cyc | 32-bit word layout `x[0..n-1]` |
|---|---:|---:|---|
| `HW.PID` (`0F97`) | 15 (60 B) | 16 | `0:EN`, `1:OK`, `2:PV`, `3:SP`, `4:MIN`, `5:MAX`, `6:Kp`, `7:Ki`, `8:Kd`, `9:rev`, `10:err`, `11:sum`, `12:prevE`, `13:init`, `14:OUT` |
| `HW.ALARM` (`0F98`) | 6 (24 B) | 6 | `0:fault`, `1:active`, `2:ACK`, `3:prev`, `4:acked`, `5:unacked` |
| `HW.RAMP` (`0F99`) | 6 (24 B) | 6 | `0:EN`, `1:done`, `2:TARGET`, `3:RATE(/s)`, `4:OUT`, `5:rsv` |
| `HW.AVG` (`0F9A`) | 6 (24 B) | 8 | `0:EN`, `1:EN`, `2:VAL`, `3:T(s)`, `4:OUT`, `5:init` |
| `HW.SCALE` (`0F9B`) | 7 (28 B) | 6 | `0:IN`, `1:1`, `2:inLo`, `3:inHi`, `4:outLo`, `5:outHi`, `6:OUT` |
| `HW.MBOX` (`0F9C`) | 7 (28 B) | 4 | `0:REQ`, `1:DONE`, `2:cmd`, `3:a0`, `4:a1`, `5:BUSY`, `6:res` |

Executing full clamped `HW.PID` in 16 base cycles beats hand-coded soft-float routines by an order of magnitude. Here is a 6-cycle latching `HW.ALARM` block in CISC III assembly:

```cisc_3_asm
.bss
.align 4
alm: .space 24
.text
.global main
main:
    MOV EBX, alm
    MOV EAX, [57344]
    MOV [EBX], EAX
    MOV EAX, [57348]
    MOV [EBX+8], EAX
    HW.ALARM [EBX]
    MOV EAX, 0
    RLO.ST AL
    MOV [59392], EAX
    HLT
```

### blocks mi:ram_1m Atomic Array & REP Block Ops
Two hardware block engines pre-validate bounds and budget before writing (RAM only—never MMIO):

1. **Atomic array ops**: `ARR_SUM` (`61`), `ARR_FIND` (`62`), `ARR_COPY` (`63`) take no operands and cost **`2 + ceil(N/2)`** base cycles. Point `ESI`/`SI` at a 16-byte descriptor:
   - `+0`: `src` (u32 address)
   - `+4`: search target (`ARR_FIND`), `dst` (`ARR_COPY`), or unused (`ARR_SUM`)
   - `+8`: element count `N` (`0..256`)
   - `+12`: element width (`1`, `2`, or `4` bytes)
   - `ARR_SUM` writes the sum to `EAX`/`AX`; `ARR_FIND` writes first matching index or `-1`; `ARR_COPY` buffers internally so overlapping ranges are safe.
2. **Dword string ops** (**`2 + N`** base cycles):
   - `REP MOVSD` (`F3A5`): copies `ECX`/`CX` dwords from `ESI`/`SI` to `EDI`/`DI`, advancing both pointers and zeroing `ECX`.
   - `REP STOSD` (`F3AB`): fills `ECX`/`CX` dwords at `EDI`/`DI` with `EAX`.

```cisc_3_asm
.data
.align 4
vals: .word 10, 20, 30, 40
desc: .word 0, 0, 4, 4
.bss
.align 4
scratch: .space 16
.text
.global main
main:
    MOV EDI, scratch
    MOV ECX, 4
    MOV EAX, 0
    REP STOSD
    MOV EAX, vals
    MOV [desc], EAX
    MOV ESI, desc
    ARR_SUM
    MOV [59392], EAX
    HLT
```

## system mi:rom_3 System Ops, BIOS & Bridge
Drive interrupts, BIOS display services, and the `0xF300` board bridge directly from CISC assembly.

### interrupts mi:dot_matrix_display Interrupts, SVC & Console
- **Services**: `INT imm8` (`CA`) and `SVC imm8` (`CD`) cost 4 cycles. Key services: `INT 16` (print byte in `AX`/`EAX`), `INT 18` (`AX,CX,DX,BX` or `EAX..EBX` video command), `INT 21` (hardware info), `INT 24` (register B-slot display entry).
- **Control**: `IRET` (`CB`) restores flags and returns from IRQ/fault; `WFI` (`CE`) idles a resident BIOS until an IRQ arrives; `TRAP` (`CC`) raises a debug trap; `PROBE imm16` (`0FF0`) inserts a 0-cycle profiler marker; `HLT` (`F4`) ends the scan.

```cisc_2_asm
.global main
main:
    MOV AX, 79
    INT 16
    MOV AX, 75
    INT 16
    MOV AX, 10
    INT 16
    HLT
```

### fault_irq mi:plc_backplane Writing IVT & Fault Handlers
To handle hardware IRQs or page faults (IVT `0x10` vector 4 = access fault, `0x14` vector 5 = sync service, IRQ 6–13 at `0x18..0x34`) in bare-metal firmware, obey three rules:

1. **Preserve all touched registers:** `PUSH` every modified register on entry, `POP` in reverse order, and finish with **`IRET`** (`CB`) to restore flags and return to `MI_EPC`.
2. **Clear w1c status bits:** acknowledge GPIO/Timer/UART/SPI IRQ flags by writing `1`, or the IRQ re-fires immediately after `IRET`.
3. **Fault retry:** read `MI_FAULT_ADDR` (`0xF350`) and `MI_FAULT_INFO` (`0xF354`), fix the PTE, and `IRET` to re-execute the faulting instruction.

```cisc_3_asm
.global main
main:
    MOV EAX, isr_stub
    MOV [28], EAX
    HLT
isr_stub:
    PUSH EAX
    MOV EAX, 1
    MOV [62092], EAX
    POP EAX
    IRET
```

### bridge mi:ram_64m MMIO.R32 & 16-bit Bridge Writes
- **CISC III**: access `0xF300–0xF3AC` with `MOV EAX, [0xF38C]` or explicitly ordered **`MMIO.R32 r32, m`** (`64`) and **`MMIO.W32 m, r32`** (`65`).
- **CISC II halfword commit**: when writing a 32-bit bridge register from 16-bit code, always write the **low 16 bits (`addr`) first, followed immediately by the high 16 bits (`addr+2`)** with no intervening bridge writes.
- **CISC III `0xF300` clock boost:** read `MI_CPU_MAX` (`0xF384 = 62340`) via `MMIO.R32` and write `MI_CPU_HZ` (`0xF380 = 62336`) via `MMIO.W32`:

```cisc_3_asm
.global main
main:
    MMIO.R32 EAX, [62340]
    MMIO.W32 [62336], EAX
    HLT
```

- **Optimization & reference:** keep hot pointers in `EBX`/`ESI`/`EDI`, replace small multiplies with `LEA`, batch transfers with `LOOP`/`REP`/`ARR_*`, and consult the *CISC Opcodes* appendix for all 204 opcodes and drills.
