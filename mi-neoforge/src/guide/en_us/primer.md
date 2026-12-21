## workshop mi:programmable_controller PLC Workshop

Start with a pump, try a power cut and take a steel line from ore to orders.

### pump mi:water_pump First Pump Test

Place a pump beside a single water source. The opposite side must touch the fluid inlet of a formed tank with room for a bucket. Supply the pump and PLC with LV AC.

1. Link the mining rig, pump and PLC with data cable. Name the rig `rig` and the pump `drain`.
2. Select drainage mode and the intake face. Authorize drainage. Let the rig stop at the flooded pit.
3. Fit a CPU, ROM and RAM in the PLC. Select ST, keep the header and enter this statement.

```st
drain.RUN := rig.FLOODED <> 0;
```

Burn with Ctrl+S. With the PLC stopped, step once. At full speed the pump moves a bucket in 20 ticks. Look for a rise in `DRAINED` and a bucket at the inlet. Step again to check that the pump stops.

### trouble mi:data_cable Water in the Pit

- When `DRAIN_ARMED` is zero, check the pump type and intake face. A face change or pasted configuration needs fresh authorization.
- For `DRAIN_BLOCKED`, check power, inlet space, pollution and claim permissions. The pump must touch the fluid inlet.
- Block any incoming flow. Drainage removes individual water sources. Flowing water and waterlogged blocks stay in place.
- Watch `DRAINED` for new buckets. `DRY` turns on after six dry ticks at the intake.

### retain mi:fram_1 Power Cut Test

Stop the PLC. Fit a backplane in BP and FRAM in N1. Burn this ST program.

```st
VAR RETAIN
  n : INT := 5;
END_VAR
n := n + 1;
temp := temp + 1;
```

Step twice. Check that n is 7 and temp is 2. Disconnect power. Let any backup run down, wait for the power fault and reconnect. With the PLC stopped, n should still be 7 and temp should be 0. Reloading a save preserves memory.

### headers mi:program_card Sharing C Headers

Select C and open Headers. Insert the built-in `miplcstd.h`. Each scan calls `scan` once.

Drop a UTF-8 `plant.h` file into the editor. Insert it from the header list. Dropping it again updates the attachment. Remove private files before sharing.

For a server library, put `pumps.h` under `data/factory/mi/plc_include/` in a world data pack. Run `/reload` and refresh the list. Everyone can read and include it. The purple book lists the include forms.

### backup mi:rom_1 Move a Program

Use Copy Package or a share code for editable source. Check the new CPU and bindings before burning. To send a runnable copy, export the image. Look for a `.mirm` file under `mi-plc` in the game folder.

For offline trials, install ModernIndustry PLC in VS Code. Create a project with the same CPU. Fill in `inputs` and `expect`. Test normal operation and a disconnected input before building a ROM.

Back up the destination program. Stop the controller, drop in the image, save the local bindings and step once before starting.

### mill mi:factory_controller Steel to Order

Connect the mine, crusher, flotation, direct reduction, arc furnace, caster, flat rolls and flying shear. Send plates to an empty barrel. Aim an inventory sensor at it. Enable the built-in `mi_examples` data pack.

Load each example on a separate PLC. Bind its aliases to your devices.

- `mining_pit_interlock` uses rig and drain. Authorize drainage and stock four cutter picks.
- `auto_maintenance` uses crusher. Stock two jaw plates.
- `turbine_service` uses drive for the gas turbine. Stock 16 superalloy blades and 8 copper coils. Charge storage for four minutes of service.

Load `steel_orders` on the factory controller. Bind furnace to the arc furnace, stand to the rolling stand and dock to the sensor. Stock three carbon electrodes and a flat roll.

Enter `mi:steel_plate 9 1 12` for nine plates due in 12 minutes. The furnace starts 220 seconds before the deadline. Increase LEAD for a slower line.

Use steel plate orders only. Delivered plates stay in the barrel. A second equal order needs a total of 18. After the entire batch, stop the line, empty the barrel and reset the counter.

## experiments mi:reverse_engineering_lab_controller Reverse Engineering

Start with a failed pulse test. Find the bottleneck, make one change and replay the same case before committing real materials.

### first mi:sectioning_stage First Teardown

Set aside two samples if possible. You will dismantle one and can use the other in a physical trial. For processors, start with an integrated circuit and check the trial bill for wafers and bonding wire.

Find the lab projection in the blue manual. Install the sectioning stage, microscope and composition analyzer. Supply MV power and check that cleanliness reaches 2. Inspect the roof filters or cleanroom seal if it falls short.

Place a Nether Star and one intact sample in the controller's internal input slots. Open Lab, choose a subject and check the preview. Confirming consumes both items and 100 kJ. You can keep revising that project.

**Keep a failed trace**

Choose Standard. Read the limits and click a red value to jump to the first breach. Pause with Space and step with the arrow keys. Use the sectioning stage for structure, the microscope for the current state and the analyzer for material or parts.

Clone the design to keep an amber reference. Change one setting and compare the same step on both curves. Left-click advances a setting and right-click reverses it. Undo a change that did not help. Simulations, replays and rewiring are free. A PLC is optional.

### cell mi:battery_module Trace a Voltage Dip

Start with a battery module. Six standard cells give a total capacity of 72, just enough. Select the minimum voltage probe. Can the terminals stay at 80 as load rises?

Click the red voltage to reach the first dip. Probe a near terminal and a distant one. Note which reads lower. Check the sectioning stage for the number of cells on buses A and B.

**Rewire first**

Clone the design. Move the worst branch to the other bus. Replay the pulse. If that terminal improves but the minimum stays low, probe the other distant cells. Another branch may now set the minimum.

Balance the branches or try a thicker bus. Each upgrade costs two material units. Standard requires capacity of at least 72, minimum voltage of at least 80 and a material cost of at most 16.

**Then change cells**

A low-resistance cell has capacity 9 and costs 1. Replacing a standard cell loses 3 capacity. A high-capacity cell can restore those 3, at the cost of higher resistance. Compare both types near and far from the feed.

After a physical standard pass, Economy limits material to 10. High throughput brings stronger pulses. Keep the standard trace and decide whether materials or production time matter more to your line.

### igbt mi:power_valve Switch Two Arms

Start with a power valve. Pause at the first overlap and inspect the conducting arm count. Two means both arms are on. Zero is a gap. Only one conducting arm delivers a useful beat.

Check the upper and lower probes, then step back once. Find the handover where one arm starts before the other stops. Inspect the frame boundary as well.

**Trade overlap for gaps**

With a shared driver, increase both intervals by one. Compare the overlap and the new gap. Read delivered beats at the end of each frame to compare complete frames.

If just one direction starts early, try independent drivers and change only that interval. Compensation can reduce drift but adds driver cost in Economy.

Check all four frames. Overlap must be zero, the weakest frame must deliver at least 14 beats and skew must stay within 3. High throughput requires 16 beats. In Economy check that extra driver cost is zero.

### spindle mi:milling_machine Avoid a Clamp

Start with a milling machine. Select the collision probe and jump to the first failure. Step back and forward while checking the cutter coordinates. Both clamps lie at X = 4. Find which one crosses the tool path.

Clone the design. Move only the obstructing clamp one position. Replay that point, then inspect error at the cut. Less support near a cut increases error.

**Compare three routes**

Undo the move and lift over the clamp. Record the extra beats. Undo again and reverse the path. The four cuts change order. Check which horizontal moves still cross a clamp.

Standard requires no collisions, maximum error of 5 and at most 30 beats. If only upper cuts fail, reduce feed A first. Use B for lower cuts. Moving both at once makes it harder to explain the extra time.

Economy drops allowed error to 4. High throughput cuts the time limit to 24 beats. Run your old design in the new case first. Let the earliest breach guide the next change.

### cpu mi:integrated_circuit Find a Stalled Order

Use an integrated circuit. Start with tier II. All eight orders must write back in sequence by beat 30. The parts limit is 9. Counting starts at beat 0.

Try Serial first. Each write takes two beats. Clone the design and select Pipe. Compare completed writes, work in flight and queue length. Pause at the first lost order or long stall.

**Diagnose the wait**

If work arrives at a full queue, enable Stall. Did lost orders turn into short waits? If the queue and in-flight counts are often low, reduce Gap. If an order waits for an earlier result, try Fwd and check the dependency delay.

Change one setting at a time. A deeper queue absorbs bursts but costs parts. Check peak occupancy in the analyzer. If the last slot never fills, remove it and repeat the test.

**Take tier II to III**

After physical tier II validation, clone the passing design and select tier III stress. Writeback is blocked on beats 9 through 12 and 23 through 24. Inspect one beat on either side. Complete 16 orders in sequence by beat 50 with at most 11 parts.

A dossier covers both CISC and RISC at its tier. Moving to III costs no second sample or star. II Eco limits time to 24 beats and cost to 6. III Eco keeps the stalls and limits parts to 10.

### link mi:network_card Trace a Lost Packet

Craft a basic network card. You can already flash a station, read status and get receipts on a basic link. To improve its speed, open Network at the lab and sacrifice one intact card and one nether star.

**Find the first loss**

Select Wired. Deliver all 64 KiB in at most 12 steps with at most 14 parts. Select Lost to jump to the first breach. The left number is the amount admitted this step. The right number is the amount sent. The boxes hold the remainder.

Clone the original. It offers 8 KiB but can only hold 4 KiB, so it loses data on the first step. Enable flow control alone. Compare the loss curves. Extra data now waits upstream. Check the finish time.

**Separate the bottlenecks**

Speed up the output. At steps 5 and 10 even the fastest output stops. Enlarge the FIFO one step at a time. Watch Pending to find the first configuration that finishes on time without losing data.

Spend one advanced control board, two integrated circuits and two gold bonding wires on the wired trial. Bring the dossier, basic card and wires to the first soldering station. Supply the board at the second soldering station. Finish at a test bench.

**Switch to Radio**

Reuse the same project. You have 10 parts and 18 steps. A radio can send at most 4 KiB per step. Replay steps 3 through 6 and 11 through 14 with and without diversity. Find three parts to save elsewhere.

Pass the physical wired trial first. Add one frequency reference to each wired kit and spend three kits on a radio trial. Take the new dossier to the assembly line to upgrade both microwave relays.

### proof mi:technical_dossier Spend a Trial Batch

After a virtual pass check the selected case. Fill the internal input slots and leave an internal output slot free. Open the physical trial preview. Check the predicted outcome, materials and power before committing.

**The entire batch is spent on confirmation.** Neither a pass nor a failure returns materials or finished goods. Standard uses one set. Economy and high throughput each use three. Each set requires 100 kJ. Use the receipt number to replay the paid design.

Take the resulting dossier to the matching wafer or assembly line. Load the visible production recipe. Leave the dossier at the head of the line. Check the first batch and make sure the dossier remains in place.

For another line, copy it with eight sheets of paper, one ink sac and one advanced control board. Keep the original. Compare four-unit Economy batches if stock is scarce. Faster cell, IGBT and spindle routes cut time by 20% and raise power by 25%. Check spare capacity.
