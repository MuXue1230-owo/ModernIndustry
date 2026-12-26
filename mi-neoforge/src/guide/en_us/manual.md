## power mi:lv_cable Power & Drives

Test an isolated branch. Measure the load first, then try storage, gearing and chunk loading.

### tiers - Power Two Pumps

Run MV cable from the steam turbine to the MV side of a step-down substation. Fit a breaker and a short copper cable on the LV side. Pumps take LV AC. Keep them off the DC output of a rectifier.

Set a pump beside a water source. Connect an empty tank and close the breaker. Check that the level rises. Add another pump to the same branch. Two pumps at full speed need about 8 kW plus line losses.

Compare one pump and two with a power sensor or the breaker's `POWER` reading. Why leave headroom? Eight pumps alone reach the 32 kW rating. The cable and other loads still need power.

If the far pump slows down, turn off half the loads and measure again. If it recovers, split the loads across independent circuits at the source.

Rated voltage and limit per circuit

- LV  400 V, 32 kW
- MV  10 kV, 1 MW
- HV  110 kV, 20 MW
- EHV  500 kV, 200 MW
- UHV  1,000 kV, 1 GW

LV copper adds 0.8 mΩ per block, MV copper 0.5 mΩ. For a long run, move the substation near the pumps so most of the route uses the higher voltage. Collect water for the same time and compare.

### storage mi:lv_supercapacitor Ride Out a Cut

Connect an LV supercapacitor and an industrial chunk loader downstream of one breaker. Leave other loads off. Let the capacitor fill. Stay nearby and open the breaker. Charge should fall while the loader stays on.

The loader draws 2 kW of LV AC. After ten seconds the load alone has taken 20 kJ. Compare charge before and after to include leakage and line losses. Close the breaker and let the store refill before leaving.

Four minutes takes at least 480 kJ. A full LV unit has only 500 kJ. Put pumps on a separate branch. Energy determines how long the reserve lasts. Its power rating limits what can run together.

- LV capacitor, 500 kJ at 30 kW
- MV capacitor, 5 MJ at 1 MW
- Shaft flywheel, 20 MJ at 100 kW

The loader covers its own chunk and eight neighbors. It releases them after 40 unpowered ticks. Check that the source, pumps and destination all lie inside the loaded area.

### shaft mi:electric_motor Gear a Motor

Run a motor on LV AC. Take a shaft to the back of a gearbox and a separate shaft from the front to a machine's shaft port. Leave the machine empty. Check for around 120 rpm at the input. Use the wrench to change gears.

Compare `RATIO` settings 0 and 2. At 120 rpm in, expect about 240 and 60 rpm out. If only the input turns, check which side faces the load. Keep the shafts separate around the gearbox.

**Try a load.** Put one raw iron into a jaw crusher. If the high gear stalls under load, disconnect other loads and try reduction. More speed costs torque. Look for crushed ore. A spinning idle shaft alone proves little.

The motor takes up to 10 kW at 90% efficiency, giving about 9 kW at its shaft. The gearbox is 97% efficient with a 2,000 N·m output limit. Settings 0, 1, 2 and 3 multiply speed by 2, 4, 0.5 and 0.25.

### pump mi:water_pump Time One Bucket

Put a standard pump beside a still water source and an empty fluid inlet. Connect LV AC. Use normal mode at 100%. Expect 1,000 mB in about 20 ticks. The source stays in place.

Each mB takes 4 J. At 4 kW the pump moves up to 50 mB per tick. Label it `pump` and connect a test PLC. Step this ST program once. Now a bucket should take about 40 ticks. Let the 1,000 mB buffer drain before timing.

```st
pump.SPEED := 50;
```

Change 50 back to 100, burn and step again. Check that flow recovers. Leave enough room in the inlet and use a test line.

**To remove a source**, see First Pump Test in the green guide. Choose an intake face and authorize drainage at the pump. Keep room for a whole bucket. Check that the source vanishes and `DRAINED` rises even if `RUN` already reads one.

## parts mi:plc_backplane Controller Hardware

Use a stopped test unit. Back up production programs before changing chips, wiring or power.

### slots mi:rom_1 Fit ROM and SRAM

Fit a CPU, main ROM and S1 memory to a PLC. Choose small chips that fit the test program. Connect LV power. Burn the example from Wire a Test Bench in the purple guide. Note the image size and data usage.

**Image too large.** Stop and save your source. Fit a larger main ROM and burn for the same model. The central controller's `LIB` slot holds a library or recovery chip. It adds no space to the main chip.

Sneak and right-click with a ROM in hand to switch its role. Check the mark before refitting it.

Both the regular PLC and the factory controller have a B socket. Leave it empty for the stock monochrome BIOS. Back up your work, insert a blank ROM and select BIOS. Follow Write a BIOS in the purple book.

**Short of data space.** Try a larger S1. For a second chip on a PLC, fit a backplane in `BP` first. A central unit needs one from S3 up. Remove the dependent chips before taking the backplane out.

Main ROMs and early SRAM come in 16, 32, 64, 128 and 256 KiB sizes. Research unlocks 1, 8 and 64 MiB SRAM. Four slots hold 256 MiB in total. Use the N sockets for retained data.

### memory_bus mi:ram_64m Tune the Memory Bus

Bring RAM III and a nether star to the Reverse Engineering Lab. Select the memory bus project. Clone the prototype so you can compare it with each change.

**Find a safe sampling point**

Read the open interval on the eye diagram. Change drive strength once, then termination. Which widened the opening? Put the strobe near the center. If the far end fails first, adjust its offset.

**Raise throughput**

Increase burst length or the number of banks. If margin falls to zero on a turnaround, undo the last change. Check heat and routing cost before reading the final word count.

Virtual tests are free. Review the kit list before a physical trial. Pass or fail, the lab consumes the entire batch. A pass gives you production data. Take the next challenge on the same prototype.

**Try it in the rack**

Leave the data in a wafer fab at cleanliness 4. Upgrade RAM III to 1, 8 and 64 MiB in sequence. With a backplane, four 64 MiB chips fill S1 through S4 for a total of 256 MiB.

Swap one for an early SRAM chip. All slots now run at the slowest installed speed. Follow Read the Last Page in the purple book to compare the clock and scan time.

### display mi:dot_matrix_display Light a Display

Place three glass panes across the top of the crafting grid. Put a circuit between two piles of redstone dust in the middle row. Place a data cable in the bottom centre slot.

Stand facing a powered PLC and place the display on its side with the glass facing you. Fit a CPU and a 64 KiB chip in S1. Even an empty main ROM slot lets you see the BIOS self-test.

**Read the first frame**

Right-click to zoom in. Press Esc to leave. Look for NO PROGRAM with an empty main chip. After burning a working program, check for POST OK. The next 20 rows hold program output.

Add a second screen on the opposite side. Both show the same 640×360 monochrome image. Check the PLC again. The second screen uses no extra SRAM.

**Reclaim the memory**

Each dot takes one bit. A 640-dot row takes 80 bytes. Multiply by 360 rows for 28,800 bytes.

Stop the program and note its RAM usage. Sneak and right-click either panel with an empty hand. Both go dark. Usage falls by 28,800 bytes. Repeat to turn them back on. Removing the last panel also releases that space.

A 16 or 32 KiB board can run a small program with the screen dark. Try 32 plus 16 KiB for a small image. A regular PLC needs a backplane for S2. If the display goes dark after a new burn, check power, the debug switch and free SRAM.

**Watch a scan**

Burn the C line exercise from the purple book. Step once and wait a few ticks. READY should appear below the heading. Step again to draw a line.

The rear connector wins. If it is empty, place just one controller against any other side. A factory controller works too. The display leaves X0 and X1 free.

**Check a diagnostic chip**

Put a blank ROM in B. Choose BIOS, then Diagnostics and Burn BIOS. On a 64 KiB board look for `00010000` beside SRAM and `00007080` beside VRAM. Both use hexadecimal. Stop and remove B to restore the short self-test page.

### retained mi:fram_1 Cut the Power

Fit a backplane and a FRAM chip in N1 on a test unit. Leave the UPS out. Step the green guide's Power Cut Test twice. With the controller stopped, note both the retained and ordinary counts.

Open the supply breaker. Wait for the chassis to report loss of power. Restore power and read before starting. The ordinary count should be zero and the retained count should match the last successful scan. Reloading a save does not simulate this cut.

**Try EEPROM.** Change the test value. Wait at least 20 powered ticks before cutting power. Each changed 16-byte page can take one million writes. An early cut can leave the old value. Prefer FRAM for changes on every scan.

**Try the UPS.** Let it charge and make a short cut. RAM stays live while the chassis has backup power. If neither count ever resets, check for another supply or remaining charge.

N1 to N4 accept 1, 2, 4 and 8 KiB EEPROM or FRAM chips, up to 8 KiB total. When moving the machine, preserve chip order and variable names, types and lengths.

### limits mi:programmable_controller A Sudden Stop

Step the same program twice away from heat sources. Note model, chip temperature, cycles used and budget. Exercise the busiest path. Try receiving a new order just as the line needs more stock.

If it only fails in a hot factory, read temperature first. Above 85 °C the scan budget halves. A default CPU I in a PLC goes from 4,096 cycles to 2,048. A scan that needs 3,000 will now overrun.

Above 105 °C the unit shuts down. Move heat sources away, let the unit cool, check outputs in one step and restart by hand.

If a cold machine also trips the watchdog, split large inventory loops across several scans. Keep critical interlocks in every scan. Check Processors for chassis ratings. Server packs may adjust them. Keep the source and old chip before rebuilding for a new CPU.

### network mi:data_cable Read a Chest

Click an empty chest's side to place an inventory sensor. Open it with an empty hand and label it `stock`. Connect data cable to a controller. Read the sensor locally, then right-click the cable with a network monitor to find that label.

Put in 8 iron ingots and 3 copper. The count should be 11. Remove 2 iron. Expect 9 in both places. To count copper alone use an item query on a central controller, or sort it into its own chest.

**No local reading?** Check that the sensor faces the chest. **Missing on the network?** Check for cable gaps, duplicate labels and wrong bindings. Test one device with one cable first, then restore one section at a time. Each search covers up to 4,096 cable blocks.

Try level, temperature and pressure sensors on a fluid inlet. Give each a distinct label. Add a bucket of water. The level should rise by 1,000 mB. For the amount delivered per second add a flow sensor.

## handling mi:item_funnel Handling & Service

Move iron between two chests. Then arrange a supply of spare parts and a return route for scrap.

### transfer mi:robotic_arm One-Way Transfer

Leave a few blocks between two chests. Place a funnel against the first chest with its back on the chest. Run a belt from its front toward the other chest. Place the receiving funnel on the second chest so the belt feeds its front.

Power the first funnel with redstone to pause extraction. Set its filter to an iron ingot. Put 17 iron and one copper ingot into the source chest. Remove the signal. It can move 16 items every 8 ticks. Once the belt clears, expect 17 iron at the far end and only copper left.

**Items on the ground?** Check the first block in front of the source funnel. **Blocked at the end?** Inspect the receiver's filter and the space in the chest behind it. The belt must point into the funnel to keep it working as an inlet.

Try an arm instead of the first funnel. Put the source behind it and keep the belt in front. Supply LV AC and filter for iron. Each transfer moves up to a stack for 500 J. Arms can also feed a funnel or a machine's item inlet. Keep the receiving funnel for the chest.

### spares mi:maintenance_port A Pair of Jaws

Fit a maintenance port. Name the jaw crusher `crusher`. Connect a test PLC. Let the batch finish and stop. Leave scrap space and stock two jaw plates.

Burn this ST. Step once. Below 10% life, a swap uses both plates.

```st
worn := crusher.jaw_plate.remaining < 0.1;
ready := crusher.jaw_plate.spares >= 2;
IF worn AND ready THEN
  crusher.jaw_plate.replace := 1;
END_IF;
```

**Check the result.** Read `crusher.maint`. A 1 means service is in progress. After about 60 seconds look for two worn plates and restored life. Then restart. If the value stays at 0, check both conditions. A 2 means missing spares and 3 means the machine refused. Check whether it is still running.

Fit at most one maintenance port per machine. It has four spare slots and two scrap slots. Regular item inlets cannot supply replacements. Feed spares by arm and provide a return line for scrap. Stock a full set for each job.

- Mining rig needs 4 cutter picks.
- Jaw crusher needs 2 wear-resistant plates.
- Arc furnace needs 3 carbon electrodes.
- Clear the stand of stock, then fit 1 flat roll. The old roll retains its wear.
- Gas turbine blades and generator coils are separate 120-second jobs. Stock 16 superalloy blades and 8 copper coils.
