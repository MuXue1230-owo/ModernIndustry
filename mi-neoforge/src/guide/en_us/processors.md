## risc_1

**Test CPU I with one pump**

Fit main ROM and S1 in a PLC. Wire and authorize the green guide's First Pump Test. Burn the ST program for `risc_1`. Leave a bucket of space at the outlet. A single step really drives the pump.

Step while the rig reports a flood. Expect `RUN` to be 1. After the source is gone and the rig is dry, step again. Expect 0. If a device is missing, fix the labels and bindings before changing chips.

Record image size and cycles used. Try adding temperature conversion or a long counter in a copy. Run the busiest scan before deciding on an upgrade.

## cisc_2

**Sample two halves**

Back up the old program. Select `cisc_2` and burn the AX version in CISC ASM in the purple guide. Step once with the rig dry and once when flooded. Expect 0 and then 1 at `RUN`.

If even a flood reads zero, check both input reads. All low 16 bits of floating-point 1 are zero. Read the upper half, mask off the sign and combine both halves before testing for zero.

Run the ST version on those same inputs. Compare outputs and check how much main ROM is left for another interlock. An EAX register error can mean you picked the tier III source.

## risc_2

**Delay the pump**

Burn Function Blocks from the purple guide for `risc_2`. Keep four ticks between scans. Apply two wet samples and one dry sample. Watch `RUN`. The pump should stay off because the delay has not elapsed.

Now keep the flood active. The fifth consecutive wet input completes the one-second timer. When the rig dries again the next scan clears the output. Compare against the eight samples in the book.

If the pump starts early, check scan interval and timer preset. If the trace looks right but no water moves, check authorization, intake face and inlet capacity. A faster chip cannot shorten a delay set in seconds.

## cisc_3

**Move from AX to EAX**

Save the tier II source. Select `cisc_3` and try compiling the old AX program. Check the register diagnostic. Now take the second example in CISC ASM in the purple guide and burn the EAX version.

One read now covers all 32 bits of the input. Verify dry and flooded behavior before comparing image sizes. Renaming a file leaves its instructions unchanged.

When adding floating-point calculations to a line, recheck its busiest scan. If power cuts out only under load, check full-load power and other equipment on that circuit. Try a dedicated supply.

## risc_3

**Read the first order**

Fit `risc_3` to a factory controller. Burn the mixed program in Read an Order in the purple guide. Start with an empty queue and wait for a reply. Add an order for 9 steel plates. After a few scans the head should request 9.

A zero on the first scan may be an old result. Wait for the request to return. Check the chassis. A chip upgrade alone cannot give a regular PLC the order interface. Add a higher priority order and check the head and time left.

If device calls run out first, split inventory work across several scans. Keep pump interlocks in every scan. Check temperature and power under the busiest load and leave headroom for throttling.
