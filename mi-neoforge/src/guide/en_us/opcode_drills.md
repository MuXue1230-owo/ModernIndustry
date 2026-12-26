## risc_ops/31

**Step I/O slots across all three tiers with ADDA/SUBA**

Input slot 0 sits at `0xE000` (57344), and each slot is 4 bytes wide. On 8-bit CPU I or 16-bit RISC II, plain `ADD` truncates to native ALU width; use `ADDA` to add 4 and reach slot 1 at `57348`, then `SUBA` by 4 to return to `57344`.

Both instructions always perform full 24-bit address arithmetic with bounds checks. When debugging an offset read, confirm you stepped by **bytes** (4) rather than slot index (1) first.

## cisc_ops/00

**Check which operand changes—and watch C**

Compare `00 ADD.M8` (`r/m8, r8`) with `02 ADD.R8` (`r8, r/m8`). Both add bytes, and the **left (first) operand** receives the sum: with 3 in memory and 2 in a register, `ADD.M8` updates memory to 5 while `ADD.R8` updates the register.

Now compare `08 ADC.M8`: `ADC` adds carry `C` as well, so 3 + 2 yields 6 when `C=1`. If a running total is off by one, trace the last instruction that touched `C` (remember `INC`/`DEC` preserve `C`).

## cisc_ops/60

**Count the cycles on atomic array blocks**

Look up `61 ARR_SUM`, `62 ARR_FIND`, and `63 ARR_COPY`. All three read a 16-byte descriptor at `ESI`/`SI` with base cost `2 + ceil(N/2)`: 8 elements cost 6 cycles, 9 elements round up to 7, and 10 elements still cost 7.

Bus transfers and SRAM wait states add on top of base cost, so always measure `SCAN_USED` on your actual target board.

## cisc_ops/c2

**Keep CALL, RET, and HLT distinct**

Compare `C4 CALL`, `C3 RET`, `C2 RET imm16`, and `F4 HLT`. `CALL` pushes a return address and `RET` pops it back. On a stack fault, confirm the routine was entered via `CALL` and every `PUSH` pairs with a `POP`.

`F4 HLT` ends the entire scan immediately—use it at the end of `main`, never to return from a subroutine.

## cisc_ops/0f80

**Carry a comparison into RLO**

Flip back to the drain example: `SETCC NE` captures a non-zero test into the 1-bit `RLO` flag, then clearing the register and running `RLO.ST AL` writes 0 or 1 into the low byte before storing to output slot `59392`.

If input is 1 and `RLO` is set yet the pump stays off, check that `RLO.ST` targets the cleared register's low byte and verify the slot address matches `#@output 0`.

## cisc_ops/0ff0

**Copy or fill 32-bit blocks**

To move 8 doublewords (32 bytes), use `F3A5 REP MOVSD` (`ESI → EDI`); to fill them with `EAX`, use `F3AB REP STOSD`, placing `N = 8` in `ECX`/`CX`.

Both cost `2 + N` base cycles (10 here), advance pointers by `4*N`, and zero `ECX`. Measure both on the same SRAM speed and alignment when benchmarking.
