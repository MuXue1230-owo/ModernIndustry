## risc_1

**CPU I (8-bit Starter RISC · 0.8 MHz rated · 1 MHz max)**

Fit main ROM and S1 SRAM in a plain PLC, wire the pit drain bench from **PLC Fundamentals**, and flash `drain.st` for `risc_1`. Leave one bucket free in the receiving tank before single-stepping.

Step with flooding active and verify `RUN = 1`; once dry, step again for `0`. Missing-device faults come from wiring or bindings—faster chips will not fix a broken cable.

Its 8-bit bus fetches 4 beats per word, ideal for simple interlocks and counters. `MI_CPU_HZ` scales up to 1 MHz (50,000 cycles/tick). Upgrade to Tier II/III for heavy float math or strings.

At 1 MHz, sustained full load draws about 0.65 kW with the default profile.

## cisc_2

**High-Speed Processor (16-bit CISC · 3 MHz rated · 4 MHz max)**

Back up existing code, pick `cisc_2`, and flash the 16-bit AX drain example from **PLC: Mastering MI-CISC**. Step dry then flooded to confirm `RUN` toggles 0 → 1.

Because IEEE-754 float `1.0` has zero in its low 16 bits, you must mask the sign bit of the high half at 57346 and OR with 57344. Its strength is hardware RLO ladder ops, 16 hardware industrial Function Blocks and atomic array ops—compact ROM and fast scans for ladder/PID loops.

Clocks scale up to 4 MHz. Direct addressing stays in 16-bit low space and rejects 32-bit EAX assembly.

At 4 MHz, sustained full load draws about 2.83 kW with the default profile.

## risc_2

**RISC CPU II (16-bit Efficient RISC · 3.5 MHz rated · 4 MHz max)**

Flash the FBD delay drain program from **PLC Fundamentals** onto `risc_2` at `SCAN 4`. Pulse flooding for two scans to verify `RUN` stays 0, then hold five scans so the 1 s delay turns the pump on at scan 5 and clears on drying.

Compared to `cisc_2`, `risc_2` offers 50% more default cycles (12,288 PLC / 49,152 central) at less than half the wattage (200 W idle / 800 W at rated full load), leaving generous thermal headroom.

Pair this CPU with SRAM rated for at least 4 MHz to avoid extra wait states.

At 4 MHz, sustained full load draws about 0.93 kW with the default profile.

## cisc_3

**CISC CPU III (32-bit FPU Flagship · 14 MHz rated · 16 MHz max)**

Keep your Tier II copy, install `cisc_3` and flash the 32-bit EAX drain program from **PLC: Mastering MI-CISC**. EAX reads a full 32-bit slot in one move, backed by hardware single-precision FPU (`0F10–0F18`), 24-bit linear addressing and MMU paging up to 256 MiB.

At 14 MHz the chip draws 8,000 W under full load and 1,200 W at idle. Install a 64 MiB SRAM chip and increase `MI_CPU_HZ` from 14 to 16 MHz. You now have 800,000 cycles per tick. Place packed ice above the case and watch `TEMP`. Above 85 °C the budget halves.

At 16 MHz, sustained full load draws about 9.42 kW with the default profile.

## risc_3

**RISC CPU III (32-bit High-Throughput FPU · 15 MHz rated · 16 MHz max)**

Install `risc_3` in a Factory Controller and run the order-book or GBR888 color bar tutorials from **PLC Advanced Control**. Default budgets reach 196,608 cycles/scan in a central controller (49,152 in a plain PLC) with hardware FPU at 3,000 W rated full load (600 W idle).

Clocks scale up to 16 MHz; combined with four 64 MiB (256 MiB) 16 MHz SRAM chips and board DMA, it drives 640×360 true-color displays, resident BIOS firmware and 64-station PLC rooms. Note that upgrading a plain PLC CPU never adds an order book or X0/X1 slots.

At 16 MHz, sustained full load draws about 3.23 kW with the default profile.
