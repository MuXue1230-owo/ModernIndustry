## risc_ops/31

**Find the next input**

Start at 57344. A slot is 4 bytes. Add 4 with `ADDA` to reach 57348. Take 4 away with `SUBA` and you are back at the first slot.

Both check the address. When tracing a wrong reading, check that the offset counts bytes before checking the value in the slot.

## cisc_ops/00

**Which value changes?**

Compare `00` with `02`. Both add bytes. The first operand receives the sum. Add a 3 in memory to a 2 in a register. The destination becomes 5 and the source stays put.

Now find `08`. ADC includes carry. With C set, 3 plus 2 gives 6. If the result is one off, trace the last change to C.

## cisc_ops/60

**One extra value**

Check `61 ARR_SUM`. For 8 elements, 2 plus half of 8 gives 6 base cycles. For 9, round the half up and get 7.

Try 10 elements. It still costs 7. Before scanning a whole array, measure fetch and memory costs on the target machine too.

## cisc_ops/c2

**Return to the caller**

Find `C4 CALL` and `C3 RET`. The call saves a return address on the stack. RET takes it back. For a stack fault, check that the routine was called and its pushes and pops balance.

`F4 HLT` ends this scan. Use a return when the caller still has work to do.

## cisc_ops/0f80

**Trace a flood**

Open CISC ASM. `SETCC NE` puts a nonzero test in RLO. Clear the destination and use `RLO.ST` to write its low byte.

Try an input of 1. If RLO is set but the pump command is wrong, check the low byte destination, then the output slot address.

## cisc_ops/0ff0

**Copy or fill**

To move 8 doublewords into a work area, look up `REP MOVSD`. To fill that area with one repeated value, use `REP STOSD`.

Both have a base cost of 2 plus N, or 10 cycles here. Check that the span is 8 doublewords or 32 bytes. Use the same memory setup to compare them.
