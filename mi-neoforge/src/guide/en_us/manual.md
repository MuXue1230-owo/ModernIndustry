## power mi:lv_cable Power, AC/DC & Synchronization

Start with a dedicated LV feeder, then master five voltage tiers, AC/DC conversion, grid synchronization, energy storage and shaft torque.

### tiers - Five Voltage Tiers & Loss

Run a steam turbine into a substation, wire a breaker on the LV side, and pull a short LV copper feeder. Water pumps require LV AC—never wire them to a rectifier's DC output.

Verify one pump fills a tank, then add a second pump (~8 kW total plus line loss). Compare single vs dual load using a power sensor or the breaker's `POWER` reading.

**Why not eight pumps on one LV line?** Eight pumps already hit the 32 kW LV circuit cap before line loss. If far-end loads slow down, cut half the load to confirm, then split a dedicated feeder from the substation.

Nominal voltage, circuit cap & resistance per block:

- LV: 400 V, 32 kW (copper 0.8 mΩ)
- MV: 10 kV, 1 MW (copper 0.5 mΩ)
- HV: 110 kV, 20 MW (ACSR 0.2 mΩ)
- EHV: 500 kV, 200 MW (bundled 0.05 mΩ)
- UHV: 1,000 kV, 1 GW (arc contacts + UHV breaker)

AC loss multiplies by `1 + L / 1000` (skin/reactive drop). Do the math: sending 20 MW across 1,000 blocks on HV (110 kV, ~182 A, 0.2 mΩ/block) loses only ~13.2 kW, whereas MV would overload and waste megawatts; beyond **~2,000 blocks**, AC length penalty exceeds 3× so an EHV HVDC link (two ~98.5% stations, ~3% fixed overhead) wins cleanly. Place substations beside loads and run long spans at HV or EHV.

### acdc mi:rectifier_station_controller AC/DC Grids & DC Breakers

Each isolated cable network adopts AC, DC or undetermined from connected sources; cables carry both.

- **AC sources:** steam/gas turbines, grid-forming inverters.
- **DC sources:** battery banks, flow batteries, DC generators (16 kW, 90%), thermoelectric modules (6% waste heat to LV DC).
- **Load rules:** motors, blowers, pumps, arms and general plants need AC; electrolysis, aluminum potlines, copper-zinc plants and battery charging need DC; resistive heat-tracing and LED lamps take either.

**Mismatch & shorts:** coils, transformers and batteries on the wrong current near-short (tripping a valid breaker or burning out); electrochemical plants on AC heat up with zero output. Joining live AC and DC nets trips a **DC breaker** at the junction or burns out the meeting cable. Ordinary breakers cannot clear DC arcs—always install **LV–EHV DC Breakers** (usable on both AC and DC).

- Rectifier / Inverter (LV single block, 96%); 3×3×4 Rectifier Station (97%), Inverter Station (grid-following 96%), **Grid-Forming Inverter** (islanded AC 96%), DC-DC Converter (96%).
- **5×3×5 HVDC Converter Station** (EHV 200 MW, 98.5%): pair two stations and flip rectify/invert via wrench or `.inverting`. Beats AC line loss beyond ~2,000 blocks.

### sync mi:synchroscope Synchronization & PMU

Connected AC grids share one frequency and phase (`miGridFrequency`: 50 or 60 Hz). Closing a breaker or cable between two live AC systems requires:

- Phase difference within **±10°**
- Frequency difference within **±0.2 Hz**
- Voltage difference within **±5%**

**Three protection devices:**

- **Synchroscope:** beside a breaker; shows live Δf, ΔV and phase bar, lighting green and emitting redstone in-window.
- **Sync Relay:** beside a breaker; blocks out-of-sync closures automatically.
- **Generator Protection:** beside a generator energy port; trips and locks out for 30 s on bad sync or **reverse power** (fuel-starved turbine motored by the grid at 5× blade wear).

**Synchronization physics & slip math:** picture an AC grid as a vector rotating at 50/60 Hz. Setting your incoming generator `+0.05 Hz` faster than the grid (preventing reverse-power motoring on closure) rotates the phase vector `0.05 × 360° = 18°/s`, completing a beat every 20 s—so the `±10°` (20° wide) green window stays open for `20 ÷ 18 ≈ 1.11 s`!

**Automated PLC synchroscope closer:** trim `EXCITATION` until `|DV| < 5%`, hold a slight positive frequency slip, and close the instant `ALLOW` turns on:

```st
IF sync.DV > 3 THEN
  gen.EXCITATION := 98;
ELSIF sync.DV < -3 THEN
  gen.EXCITATION := 102;
END_IF
IF sync.ALLOW <> 0 THEN
  sync.CLOSE := 1;
END_IF
```

**UFLS & PMU:** under-frequency load shedding drops 25% of loads below 97% rated frequency and 50% below 95%, auto-restoring on recovery. Use **PMUs** to compare absolute phase across distant or DC-separated grids.

### storage mi:lv_supercapacitor Storage & Chunk Loading

Wire an LV supercapacitor and an industrial chunk loader behind one breaker with no other loads. Charge fully, open the breaker while standing nearby, and confirm the loader stays active.

The chunk loader uses 2 kW LV AC to keep a **3×3 chunk** area loaded, releasing after 40 unpowered ticks (2 s). Holding through 4 minutes of dual gas-turbine service takes 480 kJ—almost an entire LV supercap—so keep pumps on separate feeders.

- LV Supercapacitor: 500 kJ, 30 kW
- MV Supercapacitor: 5 MJ, 1 MW
- Flywheel: 20 MJ, 100 kW (shaft-mounted)
- Battery Storage Station: 100 MJ / 250 kW per section (2× with high-density modules), 95% each way
- Flow Battery Station: 50 kJ/mB vanadium electrolyte, up to 800 MJ / 1 MW per section, 90% each way

Verify power source, pumps, plants and destination all sit inside the loaded 3×3 chunks.

### shaft mi:electric_motor Motors, Gearboxes & Stall

Connect an LV AC electric motor (10 kW, 120 rpm, 90% → ~9 kW shaft, ~1,590 N·m stall torque) to a gearbox rear and run a separate output shaft to a jaw crusher.

Gearboxes run at 97% efficiency (max 2,000 N·m output). Wrench or write `RATIO` for 0 = ×2, 1 = ×4, 2 = ×0.5, 3 = ×0.25.

**Loaded test:** feed raw iron into the jaw crusher. Stepping speed up multiplies input torque (`load × ratio ÷ efficiency`). If high gear stalls under load, shed other machines on the shaft and drop to a lower ratio. Free-spinning RPM does not guarantee work—check actual output.

### pump mi:water_pump Pump Speed & Seawater Fouling

Place a water pump between a still water source and an empty fluid input on LV AC (4 J/mB, 50 mB/tick max, 4 kW, preserves water source). Label it `pump` and step this ST line; emptying the 1,000 mB buffer first, the next bucket should take 40 ticks instead of 20:

```st
pump.SPEED := 50;
```

For pit drainage that actually removes water sources, see "Mining Rig & Pit Drainage" under Logistics & Maintenance.

**Seawater & fouling:** ocean/beach **Seawater Pumps** concentrate 4:1 into brine in a heated reactor. Over ~3 in-game days marine fouling halves flow (`FOULING`); scrub with a brush or fit a **Prismarine Intake Screen** (`SCREEN`) for permanent protection. For bulk intake, build a **3×3×3 Seawater Intake** (9 submerged screens, up to 4,500 mB/s at 3 J/mB, halts at moderate water pollution).

## materials mi:reverse_engineering_lab_controller Advanced Tech & MI-P Quality

Navigate T3–T5 metallurgy and silicon fabs, plus built-in engineering properties and optional MI-P quality grading and component swapping.

### t3_t5 mi:gas_turbine_controller T3 to T5 Core Chains

- **T3 Metallurgy & Rubber:** **Direct Reduction Furnace** (3×3×6) turns iron concentrate to sponge iron via natural gas or hydrogen without coke; deep chromite & pentlandite unlock stainless/alloy steel and corrosion-proof stainless pipe; naphtha → butadiene → synthetic rubber; **HV Substation** (3×3×5) brings 20 MW HV grids.
- **T4 Silicon & Cleanrooms:** quartz sand → metallurgical silicon → trichlorosilane → petrochemical rectification (≥5 trays, ≥60 °C) to electronic grade → polysilicon → **Crystal Puller** (3×3×4, consumes quartz crucible) → Wafer Fab (cleanliness 2 wafers, 4 ICs). Sealed cleanrooms add `min(4, filters × 128 ÷ volume)` cleanliness.
- **T5 Endgame & 50% Combined-Cycle Ledger:** **Cubic Press** (3×3×3) makes industrial diamond; ancient debris (wolframite) yields tungsten carbide tools/dies; End sperrylite yields Pt/Rh/Ir for Pt-Rh thermocouples; Haber ammonia + GaN make white LEDs; **Gas Turbine** (modular 3×1×3, 35% electrical, 550 °C exhaust) + **Heat Recovery Boiler** (3×3×4, fuel-free 40 bar steam adding ~15% via steam turbine) hits ~**50%** combined Brayton+Rankine efficiency; **Precision Casting Furnace** (3×3×4) pours superalloy blades; Ti-Sn wire builds zero-loss EHV superconducting cable.

### mip_quality mi:forge_press_controller Properties & Production Quality

Hold **Shift** over any item, block or fluid bucket to view built-in density, specific heat, hardness, strength, toughness, thermal/electrical conductivity and phase temperatures.

With optional **MI-P** installed, supported mining, crushing, smelting, chemical, rolling, machining, assembly and wafer processes sample each batch across 8 positions (`g = 0..8`; legacy items count as 8):

**Heat-treatment metallurgy:** heating steel to 820–950 °C and quenching forms hard martensite—water quench + temper (level 1, hardness +2, life ×1.5) balances toughness and wear; untempered brine quench (level 3, +3, ×1.25) maximizes hardness; sand annealing (level 2, −1, ×0.8) relieves stress. Pair purity, speed, coolant and heat treatment to hold all 8 strip positions at grade 8.

**Worked grade math:** with `d = 8 - g`, strength, toughness, electrical and thermal conductivity retain `(100-5d)%`, `(100-6d)%`, `(100-4d)%` and `(100-3d)%`; spare base life scales by `(8+g)/16` alongside heat treatment. Example: copper wire (`59,600 kS/m` nominal) drops to `84% = 50,064 kS/m` at grade 4 and `68% = 40,528 kS/m` at grade 0—spiking grid I²R losses and heating!
- **Multi-slot outputs:** graded stacks share the item ID but split by grade—leave spare output slots. Hover the yield line in the screen for pass rate, root defect and suggested adjustment.
- **Forge Press die mode:** place a reusable MI-P precision die in a 3×3×3 Forge Press (rated 60 rpm) to stamp structural plates with matching scrap returns (8 scrap re-form on the forming bench); remove the die to return to standard plates.

### mip_service mi:lv_cable Re-Coring Cables, Pipes & Drives

With an MI-P build providing `mi_physics:service/v1`, electrical, thermal and mechanical lines compute real loss, heat, torque and lifetime from their fitted parts:

- **Cables (LV–UHV):** craft 6 LV cables from 3 matching metal wires between insulation rows. Empty-hand right-click live cables for segment resistance, current, local/network loss, temperature and remaining life; right-click with another wire to swap the core (consumes 1). Overheating throttles, trips and auto-resets after cooling.
- **Heat Pipes & Heaters:** craft or right-click with metal pipes to swap material; higher conductivity moves more heat while losing more through insulation.
- **Shafts & Gearboxes:** craft or right-click with metal rods/gears; gearboxes also accept **bronze bushings** to preserve shaft condition. Strength/toughness set max torque and stall limits. Exposes `EFFICIENCY`, `MAX_TORQUE`, `PART_TEMP`, `PART_LIFE`.
- **Motors & Turbines:** re-wind motors with wires or copper coils; turbines swap blades/coils via maintenance ports and expose `blades.grade`/`flow_factor`/`efficiency_factor` and `generator.grade`/`efficiency_factor`.
- **Heat & Recovery:** temperature sensors read part temperature; adjacent thermoelectric generators convert 6% of waste heat to DC. Swapping keeps residual heat; breaking preserves fitted parts and wear; Shift shows the active material.

## experiments mi:reverse_engineering_lab_controller Ten Reverse Engineering Labs

Start from a failing pulse trace. Jump to the first red violation, clone a reference, tweak one variable and validate physically only after all bars go green.

### first mi:sectioning_stage First Teardown & Simulation

Build the **5×3×3 Reverse Engineering Lab** with sectioning stage, microscopy station and composition spectrometer, MV+ power and cleanliness ≥ 2.

Put 1 nether star + 1 intact sample in the controller's **Internal** input (external ports are never taken). Open the workbench, press **T** for the roadmap and confirm teardown (100 kJ, once per project).

**Save a baseline failure first:** click any red readout to jump to the first limit breach. Use Space to pause, Left/Right to step, and switch all three instruments. Click **Clone** for a yellow reference trace and test one change at a time; undo if worse. Simulation and layout codes are completely free.

### cell mi:battery_module 1 Battery Cell: Busbar Sag

Open with a battery module. Six standard cells total 72 capacity (just enough). Switch probe to min terminal voltage, jump to the first dip, click near/far terminals and inspect busbars A and B on the sectioning stage.

**Rewire before swapping cells:** clone and move the worst-sagging branch to the other busbar. Balance branches or thicken busbars (+2 cost each). Standard requires capacity ≥ 72, min voltage ≥ 80, material ≤ 16.

**Hardware principle (IR Drop):** under heavy discharge, terminal voltage drops by `V_term = V_oc - I × (R_cell + R_bus)`. Balancing branch current, thickening shared busbars and placing low-impedance cells on far branches mirrors real power-delivery IR-drop optimization.

Low-impedance cells hold 9 capacity (cost 1); high-capacity cells add 3 capacity with higher resistance. Place types strategically near vs far. Saving drops cost to 10; throughput hits harder pulses. Unlocks 2× high-density battery modules.

### igbt mi:power_valve 2 IGBT: Zero Bridge Overlap

Open with a power valve. Pause at first overlap on the conduction probe: 2 means shoot-through overlap, 0 dead time, 1 useful power delivery.

Step back one beat to catch where one arm opens before the other closes (including wrap-around at frame end). Widen shared dead-time first to kill overlap, then check end-of-frame effective beats. Use split drivers only if one edge leads early—extra drivers squeeze the saving budget.

**Power-electronics principle (Shoot-Through & Dead-Time):** if high-side and low-side IGBTs overlap even briefly, the DC bus shorts straight across the leg; dead-time guarantees safe turn-off at the cost of duty cycle—the exact trade-off in real inverter gate drivers.

Standard requires 0 overlap across 4 frames, ≥ 14 effective beats on worst frame, skew ≤ 3; throughput raises beats to 16; saving requires 0 extra drivers. Full IGBT stations halve converter losses.

### spindle mi:milling_machine 3 5-Axis Spindle: Clamp Clearance

Open with a milling machine. Select the collision probe, jump to the first hit and step around it to see whether the tool strikes the upper or lower clamp at X=4.

Clone and move only the blocking clamp by 1 cell, then jump to cutting points to read deflection (farther support increases deflection). Compare moving clamps, retracting the tool and reversing toolpath order.

**CNC mechanics principle (Cantilever Deflection):** tool deflection scales steeply with unsupported overhang; slowing feed only in the offending zone cuts force and restores tolerance without ruining cycle time.

Standard requires 0 collisions, max deflection ≤ 5, time ≤ 30 beats; lower feed A or B only in the offending zone. Saving caps deflection at 4; throughput caps time at 24 beats. Counts as 2 mills in a Machining Center.

### cpu mi:integrated_circuit 4 Processors II & III

Open with an integrated circuit. Run II Standard: 8 orders retired in order by beat 30, part cost ≤ 9 (starts at beat 0). Compare serial vs pipelined using retired, in-flight and queue traces:

- Drops while queue is full → enable **backpressure**.
- Queue often empty → tighten **issue interval**.
- Stalled on previous result → enable **forwarding**.
- Check queue peak on the spectrometer and trim unused depth.

**Computer-architecture principle (Hazards & Forwarding):** backpressure prevents FIFO overflow, while bypass forwarding feeds ALU results straight to the next instruction to eliminate Read-After-Write (RAW) pipeline stalls without wasting die area on oversized queues.

After passing II physically, clone and select **III Stress** (writeback blocked beats 9–12 and 23–24; 16 orders by beat 50, cost ≤ 11). One dossier serves both RISC and CISC at that tier—Tier III requires no second nether star.

### link mi:network_card 5 Network: Wired & Wireless

Open with one intact SPI Network Card. Wired target: deliver 64 KiB lossless in ≤ 12 beats, cost ≤ 14. Click Dropped to hit beat 1 overflow (8 KiB/beat ingress into a 4 KiB buffer). Enable **flow control** first, speed up egress, inspect beats 5 and 10 stalls, then step buffer size up until zero drops meet the deadline.

Wired trial (1 set): 1 advanced control board, 2 ICs, 2 gold bonding wires. Unlocks 8 KiB/t fast NIC, port, switch and optical trunk.

**Networking principle (Bufferbloat & Diversity):** unchecked ingress overflows queues instantly, while oversized buffers waste area without fixing egress bottlenecks; radio diversity combines independent fade paths to survive deep multipath dips.

Switch to **Wireless** on the same project (cost ≤ 10, ≤ 18 beats, 4 KiB/beat cap): inspect fading on beats 3–6 and 11–14, enable **diversity**, and trim extra ingress/egress cost. Requires passing wired first; costs 3 sets (+1 ender frequency reference/set) and unlocks 4 KiB/t fast wireless bridges.

### plant mi:technical_dossier 6 Process R&D Roadmap

Press **T** for the Process R&D tree (or keys 6–9). Green nodes are qualified at this bench; dossiers copied from other players also work immediately.

All four branches are independent and legacy recipes keep making every sample: pick ceramic shells (casting), butadiene (rubber), copper (superconducting wire) or acid (EAF dust) based on your bottleneck. Pass Standard (1 set) before optional Saving or Throughput (3 sets each). Lock the recipe in the machine so low stock never falls back to the base recipe.

### casting mi:superalloy_turbine_blade 7 Blade Casting: Gate Freeze

Press 6 and strip a superalloy turbine blade. On the sectioning stage, cavity A freezes at 35 on beat 7—raising total flow just overflows.

Raise Preheat A to 2 (keeps gate A open through beat 9) and Preheat B to 1 with default split/flow: final shallow fill reaches 45 and overflow drops from 22 to 7. Trial set: 2 superalloy ingots, 2 ceramic shells, 1 alumina.

Standard in 3×3×4 Precision Casting: 2 shells + 576 mB molten superalloy (≥1350 °C) → 4 blades in 720 t. Saving uses 1 shell (800 t); Throughput runs 8 beats fast (raise flow, trim early B flow) for 560 t at 30 kW.

### polymer mi:synthetic_rubber 8 Rubber Polymer: Peak Cooling

Press 7 and strip synthetic rubber. Jump to beat 3 hotspot and compare feed vs reaction on the sectioning stage to see monomer buildup.

Lower early feed, boost agitation, and check the residual curve clears during the final 2 feed-off beats (mid-run residual spikes are allowed). Replace part of constant cooling with burst cooling triggered at heat ≥ 9 to save power.

Trial set: 2 synthetic rubber, 1 polymerization catalyst, 1 stainless plate. Standard in an agitated+cooled 3×3×4 reactor: 1,000 mB butadiene → 12 rubber in 720 t (80% catalyst return). Saving uses 900 mB (800 t); Throughput 18 kW in 560 t.

### wire mi:superconducting_wire 9 Wire Stability: Split Cooling

Press 8 and strip Ti-Sn superconducting wire. Compare Hot A (beat 4) and Hot B (beats 8–10)—they peak at different times on one cooling loop.

Tune total cooling and A split first, then align brief current shunting onto heavy pulse beats (each shunted beat costs 3 delivered charge). Once both zones stay cool, thin the copper cladding to pass material limits.

Trial set: 2 Ti-Sn wires, 2 copper wires, 1 titanium sponge. Standard in 5×5×5 EAF: 4 Ti sponge + 2 Sn + 2 Cu → 8 wires (1,080 t). Saving makes 16 wires from 3 Cu (2,400 t); Throughput 900 kW in 840 t.

### recovery mi:eaf_dust 10 Dust Recovery: Backwash

Press 9 and strip EAF dust. Raise acid dosing and filtration grade, comparing impurity vs pressure drop—finer beds catch more impurity but clog faster.

Tune backwash period and phase so washing fires right before pressure trips (phase 0 washes beat 1; phase 1 waits until end of first period; each wash loses 1 zinc). Increase recycle loop for acid-saving while watching returned impurities.

Trial set: 4 EAF dust, 1 limestone, 1 zinc dust. Standard in heated 3×3×4 reactor: 8 dust + 450 mB acid → 4 zinc dust + 2 slag (360 t). Saving drops acid to 350 mB (400 t); Throughput 500 mB in 280 t.

### memory_bus mi:ram_64m 11 Memory Bus: 1 to 64 MiB

Strip one RAM III (256 KiB) with a nether star to qualify **4 MHz (1 MiB)**, **8 MHz (8 MiB)** and **16 MHz (64 MiB)** high-speed SRAM sequentially. This lab models real high-speed PCB **signal integrity**:

- **Impedance & eye diagrams:** excessive drive with mismatched termination creates line reflections that collapse the far-end eye; overly heavy termination damps ringing at the cost of DC heat. Balance drive and termination first to widen both near and far eyes.
- **Setup/hold & bus turnaround:** center the sample point to maximize setup and hold margin, trim far skew for trace flight time so all 16 beats stay ≥ 1, then scale burst length and parallel banks. If read/write turnaround beats drop to 0, back off one step and watch heat and routing budgets.
- **Trial sets & wafer fab:** 4 MHz takes 1 set (2 wafers, 3 ICs, 2 gold wire); 8 MHz takes 2 sets (3 wafers, 4 ICs, 3 gold wire, 1 ender freq ref); 16 MHz takes 3 sets (4 wafers, 5 ICs, 4 gold wire, 1 ender freq ref, 1 Ti-Sn wire). Upgrade RAM III → 1 MiB → 8 MiB → 64 MiB in a cleanliness-4 Wafer Fab (four 64 MiB sticks + backplane = **256 MiB**).

### joint mi:superconducting_cable 12 Joint Dossier Production

Leaving two specific specialized dossiers together in one station unlocks cross-line recipes:

- **Powder Galvanizing:** Casting Saving + Recovery Throughput in a heated 3×3×4 reactor turns 8 steel plates + 1 zinc dust into 8 galvanized plates in 320 t (10 kW), skipping zinc smelting.
- **Superconducting Cable:** Polymer Saving + Wire Throughput in Assembly Station 1 (robot arm) with 5 Ti-Sn wires + 8 insulation, Station 2 (robot arm) with 2 rubber, and a Test Bench outputs 8 cables. Keep both dossiers in Station 1.

### proof mi:technical_dossier 13 Physical Trials & Copying

Once simulation passes, verify the selected tier, load trial materials into Internal input with an empty Internal output slot, and confirm **Physical Trial**.

**Every confirmed trial consumes the full batch** whether it passes or fails (100 kJ/set). Click failed receipt numbers to inspect that attempt.

Keep earned dossiers in the target machine input or line head (never consumed). Copy dossiers with 8 paper + 1 ink sac + 1 advanced control board.

## handling mi:maintenance_port Logistics, Maintenance & Mining

Solid logistics rules, unattended maintenance across 13 wearing plants, mining rig pit drainage, whole-line blueprints and pollution control.

### transfer mi:robotic_arm Belts, Arms & Chest Rule

Attach a **Logistics Funnel** to a source chest (back against chest), run conveyors to a receiving funnel on the destination chest. Redstone pauses extraction; set item filters in the screen (up to 16 items per 8 ticks).

- **Golden Rule:** inserting into ordinary chests/barrels **requires a Logistics Funnel**—belts and arms cannot push straight into chests. Multiblock item outputs push directly into adjacent chests.
- **Belts:** Standard 2.5, Fast 5, Express 10 blocks/s—unpowered and mixable.
- **Sorter:** right-click with filter item (matches go left, others straight); networked `.divert` / `.filter`.
- **Robotic Arm:** LV powered (500 J/move), grabs a stack behind and places ahead.

### spares mi:maintenance_port Maintenance Port & Spares

Fit at most 1 **Maintenance Port** (4 spare slots + 2 scrap slots) per wearing plant. Ordinary item inputs never supply maintenance; feed spares and pull scrap (remeltable in EAF) via arms/belts.

Example ST swap for a Jaw Crusher named `crusher`:

```st
worn := crusher.jaw_plate.remaining < 0.1;
ready := crusher.jaw_plate.spares >= 2;
IF worn AND ready THEN
  crusher.jaw_plate.replace := 1;
END_IF;
```

Check `<dev>.maint`: `0` idle, `1` swapping, `2` missing spares, `3` safety condition unmet (still running, blast furnace > 600 °C, turbine > 300 rpm).

- Hot-swap (2–5 s live): machining tools, drawing dies, catalyst beds.
- Safe-shutdown swap: mining rig 4 picks; jaw crusher 2 plates (60 s); EAF 3 electrodes; blast furnace 32 fire bricks; rolling stand 1 roll after clearing workpiece (old roll keeps durability); gas turbine 16 superalloy blades + 8 copper coils (120 s each).

### mining mi:mining_rig_controller Mining Rig & Pit Drainage

The **Stationary Mining Rig** (modular 3×2×3, 1–4 drill segments) excavates PLC bounds (`X0/X1/Z0/Z1` clamped to ±16, `YMIN/YMAX` down to world bottom): `MODE = 0` selectively mines `#mi:mining_targets` ores & limestone; `MODE = 1` strips all rock and routes waste to the second item output. Honors fake-player claim checks, skips bedrock/block entities and blocks on unloaded chunks (`CHUNK_UNLOADED`).

**Flood interlock & drain authorization:** hitting any fluid source stops the rig with `FLOODED`. Place an ordinary Water Pump:

1. One face flush with the isolated water source, another flush with a formed tank's **fluid input port** (≥ 1,000 mB free; pipes alone will not drain), wired to LV AC.
2. Switch to **Drain** mode, select the intake face and click **Authorize Drain** on site (re-authorize after changing face or pasting configs).
3. At full speed it removes 1 isolated source block in 20 ticks (4,000 J). If `DRAIN_BLOCKED = 1`, check power, tank space, water pollution and claim permissions; isolate infinite water and waterlogged blocks first. Verify `DRAINED` increments and `DRY = 1` (6 empty ticks).

### blueprints mi:factory_builder Blueprints & Factory Builder

- **Engineering Blueprint:** 8 paper + 1 lapis; right-click controller for hologram, air right-click cycles layers. Pair with LV **Auto Builder** (1 kJ/block, 1 block / 5 ticks).
- **Config Copier:** sneak-right-click source, right-click target to copy settings with optional label/binding prefix remap. Matches Create 6.0.11 safe schematics—never duplicates stock, fluids, power, wear, chips, rolls or drain permission.
- **Factory Surveyor & Builder:** survey opposite corners (≤ 64/side, ≤ 32,768 vol, ≤ 2,048 blocks). Place plain blocks in a single chest/barrel beneath the builder, load plan, rotate/mirror/prefix, preview and check BOM. Optional **Fit PLC** auto-loads CPU/RAM/blank ROM and flashes sourced programs (leaving PLCs stopped).

### environment mi:flue_gas_scrubber_controller Environmental Engineering

Chunks track air, water and soil pollution (mild/moderate/severe at 1,000 / 4,000 / 12,000), decaying and spreading every 400 ticks by wind and connected water:

- Mild slows crops & tints water; moderate halves breeding & halts water pumps/seawater intakes; severe air weakens survival players.
- **Mitigation:** **Flue Gas Scrubber** (3×3×5, limestone + water → gypsum), **Water Treatment Plant** (5×3×3, reclaims clean water), **Tailings Pond** (5×5×2, unpowered, 4,096 capacity, settles 12/min), Soil Conditioner (−3,000 soil) and growing trees (−300 air, −50 soil).
- Monitor via **Environment Monitor** (`AIR`/`WATER`/`SOIL`/`LEVEL`/`WIND`); chimneys and outfalls expose `FLOW` and `RUN`.

## parts mi:plc_backplane Controller Hardware & Sensors

Hardware expansion, four-speed memory bus, display VRAM, retention chips, thermal limits and all 14 sensors.

### slots mi:rom_1 ROM, SRAM & Backplane

Both PLCs and Factory Controllers require a CPU, main ROM and S1 SRAM.

- **Main ROM & LIB slot:** 16 / 32 / 64 / 128 / 256 KiB. Factory Controllers add a **LIB** slot for libraries, room master images or rescue ROMs (sneak-right-click a ROM to toggle role; LIB never expands main capacity).
- **B slot:** present on both chassis; leave blank for stock monochrome BIOS or insert a blank ROM for custom boot/input/display firmware.
- **Backplane (BP):** required from S2+ on PLCs, S3+ on Factory Controllers, and for N1–N4 retention slots. Remove expanded chips before pulling BP.
- **SRAM:** 16–256 KiB standard, or 1 / 8 / 64 MiB researched high-speed sticks (up to **256 MiB** across S1–S4).

### memory_bus_hw mi:ram_64m Four-Speed Memory Bus

Four SRAM bus tiers determine memory wait states:

- 16–256 KiB: 1 MHz (+15 wait cycles/beat at 16 MHz CPU)
- 1 MiB: 4 MHz (+3 wait cycles/beat at 16 MHz CPU)
- 8 MiB: 8 MHz (+1 wait cycle/beat at 16 MHz CPU)
- 64 MiB: 16 MHz (**0 wait states** at 16 MHz CPU)

**Slowest-stick rule:** mixing memory tiers drops the entire bus to the **slowest installed stick** (`wait = ceil(cpu_hz / ram_hz) - 1`). If raising CPU clock barely speeds up memory-heavy scans, read `MI_RAM_HZ` to spot any leftover 1 MHz stick.

### display mi:dot_matrix_display Display Wiring & VRAM

Craft a **Dot-Matrix Display** (top: 3 glass panes; mid: redstone, IC, redstone; bottom-center: data cable) and mount glass-out against a PLC or Factory Controller (back face takes priority; does not occupy X0/X1).

- **64 KiB recommended:** stock monochrome framebuffer uses `640 × 360 ÷ 8 = 28,800 B` (~28.13 KiB) of shared SRAM. With only 16/32 KiB the panel stays dark while code keeps running; small programs fit in 32 + 16 KiB.
- **Mirroring & reclaiming RAM:** multiple panels on one controller share one framebuffer. Sneak-right-click any panel with an empty hand to turn it off and reclaim 28,800 B immediately; repeat to restore.
- Right-click to zoom (sampled every 4 ticks; Esc exits). Stock diagnostic BIOS on 64 KiB shows `SRAM 00010000`, `VRAM 00007080`. See **PLC Advanced Control** for GBR888 color scanout.

### retained mi:fram_1 Retention Chips & Power Loss

Stop a test PLC, fit BP and an N1 FRAM (no UPS), flash this ST snippet and step twice (`n = 7`, `temp = 2`):

```st
VAR RETAIN
  n : INT := 5;
END_VAR
n := n + 1;
temp := temp + 1;
```

Cut LV power until the PLC reports power loss, then restore power without starting (reloading the world does not simulate power loss): `n` stays 7 while `temp` resets to 0.

- **FRAM vs EEPROM:** use **FRAM** for counters changing every scan (instant writeback); use **EEPROM** for occasional setpoints (20-tick check on 16-byte pages, 1M writes/page—early power loss can keep old values). N1–N4 hold 1–8 KiB each, max **8 KiB** total.
- **UPS:** keeps full volatile RAM alive through brief outages once charged. Preserve N1–N4 slot order and variable names/types/lengths when relocating.

### limits mi:programmable_controller Thermal Limits & Watchdog

Keep controllers clear of furnaces, boilers and arc furnaces:

- **Above 85 °C:** per-scan cycle budget **halves** (e.g. CPU I PLC drops from 4,096 to 2,048, tripping 3,000-cycle code).
- **Above 105 °C:** thermal shutdown; cool down, single-step to verify outputs, then restart manually.
- **Watchdog:** test your busiest branch (orders + restock together), bound loops, or move long audits into background `TASK`s while keeping safety interlocks in the main scan. Recompile when swapping CPUs.

### network mi:data_cable Sensors & Network Monitor

Mount any of the 14 sensors facing the target block, label it, and wire into the data cable network (max 4,096 cable blocks per search; bridge distant buildings with facing 256-block Microwave Relays).

- **Blank local reading:** check sensor facing, range (plain temp 600 °C / high-range 1300 °C / Pt-Rh 1800 °C / optical pyrometer 1300 °C facilities only) and container state.
- **Missing on network:** right-click a data cable with a **Network Monitor** to list every device and primary reading; sneak-right-click a facility controller to dump all exposed data point names.
- Inventory sensors sum total item counts (including AE2, RS2, Functional/Sophisticated Storage); use Factory Controller `CALL("mi:inventory_...")` for item-specific counts and reservations.
