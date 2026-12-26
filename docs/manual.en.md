# Industrial Continuum (InCon) Player Manual

Welcome to **Industrial Continuum (InCon, mod ID `mi`)**. This mod centers on multiblock industrial plants, real thermodynamic and metallurgical processes, synchronized AC/DC power grids, unattended mining and maintenance, and dual-ISA native firmware PLCs. Start with a hand crusher and brick furnace, then grow into integrated steelworks, nonferrous refineries, petrochemical crackers, cleanroom wafer fabs, an interactive reverse engineering lab, and a networked fleet of programmable controllers.

For exact dimensions, port rules and complete recipes of all 55 facilities, see the [Facility Reference](manual-reference.en.md). For line sizing and ratios, see [production ratios](balance.md) (Chinese). For PLC programming, hardware selection and assembly, see the [PLC guide](plc.md) and [assembly reference](plc-asm.md). For engineering properties and optional MI-P inspection, see [MI-P documentation](mi-p.md); for tech-pack interoperability, see the [compatibility matrix](compat.md).

### Seven In-Game Guides (Patchouli)

With Patchouli installed, every player receives the green **Industrial Foundations** book on first joining a world, and all seven guide recipes unlock automatically in the recipe book:

| Guide | Cover | How to obtain | What it covers |
|---|---|---|---|
| **Industrial Foundations** | Green | Starter gift (spare: book + stick) | Day-one steelworks, building rules, T0–T2 tech path, energy, fluids, logistics, safety and worldgen |
| **Senior Engineer’s Guide** | Blue | Book + flint | All 55 3D layouts & trial runs, AC/DC synchronized grids, T3–T5 & MI-P service parts, all 10 R&D lab projects, maintenance and PLC hardware |
| **PLC Fundamentals** | Red | Book + redstone dust | Test bench wiring, basic rules, LD, FBD, SFC, ST, Unicode strings, shared `#@use` libraries, forcing and F8 fault jump |
| **PLC Advanced Control** | Purple | Book + redstone + repeater | Factory Controller orders, inventory transactions, 64-PLC rooms, fiber/wireless trunks, SPI cards, HID input, displays/GBR888, BIOS, MMU paging and 16 MHz clocks |
| **PLC: Mastering MI-C** | Cyan | Book + redstone + copper ingot | Complete freestanding MI-C textbook: types & ABI, preprocessor, 7 standard headers, shared headers, full `miplcstd.h`, bare-metal MMU/DMA/BIOS and C/ASM interop |
| **PLC: Mastering MI-CISC** | Brown | Book + redstone + iron ingot | Dual-mode CISC II (16-bit) & CISC III (32-bit FPU), register aliases, CR0/CR_LIMIT, SIB addressing, hardware RLO ladder ops, 16 HW Function Blocks, atomic blocks and all 204 opcodes |
| **PLC: Mastering MI-RISC** | Gray | Book + redstone + gold ingot | RISC I/II/III fixed 32-bit architecture, 5 formats, barrel shifter, full predication, `ADDA`/`SUBA`, multi-register frames, FPU vs soft-float and all 53 opcodes |

Every core facility in MI is a multiblock: throughput, power draw, purity, temperature, pressure and yield come from the physical structure and operating conditions rather than upgrade cards inside a single block. Facilities expose clear capabilities and physical limits; plant layout, byproduct loops, grid stability and control software are yours to engineer.

## 1 Building Multiblocks

1. **Lay out the shell**: follow the dimensions in the [Facility Reference](manual-reference.en.md) or project the 3D hologram from the **Senior Engineer’s Guide**, centering the controller on the front face (facing outward). Fixed and modular structures form in all 8 horizontal/mirrored orientations.
2. **Swap casing for ports**: replace permitted casing cells with the ports you need—item input/output, fluid input/output, LV/MV/HV/EHV/UHV energy, shaft, line link, heat or maintenance ports—within each type's min/max rules.
   - **Item and fluid ports are optional**: every process controller includes small internal storage (9 input slots, 9 output slots, plus 3 output fluid tanks when no fluid ports are fitted). You can form a plant without ports and move items by hand in its screen, though fluids and gases cannot enter or leave without fluid ports (and full internal tanks halt production). Fit ports whenever automating or piping fluids.
3. **Forming and diagnostics**: structures form automatically once complete. Right-clicking any member block (controller, casing, glass or port) with a **wrench** checks and forms immediately, printing the exact first wrong or missing cell in chat if unformed. Empty-hand right-clicking an unformed controller reports missing blocks instead of opening a screen. Blocks with native wrench actions (breakers, gearboxes, valves) keep their own action—wrench another member cell instead. Sneak-right-clicking a controller with a wrench rotates its facing.
4. **Once formed**: casings merge into seamless connected textures and ports open. Output ports automatically push products into adjacent inventories, pipes, conveyors or downstream input ports, overflowing into internal storage if blocked. Internal storage never auto-pushes; breaking the controller drops its items and spills its fluids (counting toward pollution).

**Modular structures** (coke oven, flotation plant, copper-zinc plant, electrolysis plant, alumina refinery, aluminum potline, petrochemical plant, wafer fab, fluid tank, steam turbine, gas turbine, battery bank, flow battery, mining rig) consist of a head, repeating middle sections and a tail. Adding sections scales capacity, parallel batches or output up to each plant's limit.

**Module slots**: specialized internal cells unlock capabilities when fitted with matching modules:
- Acid plant & copper-zinc plant head: **catalyst bed** enables sulfuric acid synthesis.
- Flotation plant sections: **flotation cell**, **magnetic separator** or **eddy current separator**.
- Machining center (4 stations): **lathe**, **milling machine**, **drill press**, **grinder** (or researched **5-axis spindle**, worth two milling machines). All operations listed by a recipe must be present; duplicate tools run in parallel.
- Chemical reactor (2 slots): mix **agitator**, **heating jacket**, **cooling coil** and **catalyst bed** for target reactions.
- Reverse engineering lab (3 slots): **precision sectioning stage**, **microscopy station** and **composition spectrometer**.

### Screens & Status

**Facility screen**: right-click any block of a formed structure with an empty hand to open its screen; sneak-right-click a port to open the port's own screen, or sneak-right-click the controller/casing for a quick chat status readout. Right-clicking any member while holding a matching wear replacement performs a manual swap; holding ordinary blocks or tools behaves normally.
- Left and right 3×3 grids map to item input and output ports (Shift-click moves items in; arrows cycle multiple ports; the final page is **Internal** storage).
- The center shows progress, on/off control and recipe selection; the right sidebar lists fluid levels (hover for temperature, pressure and purity), energy/shaft telemetry and exposed data points. Facilities without item ports automatically use a compact layout.
- Single-block machines (ports, valves, motors, gearboxes, assembly benches, robotic arms, sorters, sensors, pumps, blowers, basic controllers, environment monitors, chimneys and outfalls) also open screens on empty-hand right-click.

**Optional overlays & previews**:
- **Jade**: inspect any member block of a formed structure for live status, reason codes, progress, temperature, fluids, power and wear life; aim at pipes for temperature/pressure ratings, flow and corrosion level.
- **JEI & native EMI**: dedicated categories for every process (time, energy, temperature, pressure, purity, cleanliness, required modules and byproduct chances) plus a rotatable, sliceable 3D **Multiblock Structure** view with full bill of materials (press U on a wrench or R on a controller). Unified ingots are hidden cleanly.
- **Ponder** (bundled with Create on 1.21.1): hold **W** on any facility controller for a layer-by-layer animated build walkthrough highlighting ports and modules.
- **Viewing windows**: replace casing beside/above steam turbine rotor stages, machining center walls/roof or reactor module slots with **industrial glass** to watch animated rotors, machine tools and agitators run at actual speed.

**Status and sleep**: top indicators show machine state (off, idle, running, blocked, maintenance, faulted) and exact reason codes (no input, output full, no power, too cold, low pressure, low purity, low cleanliness, missing module, flooded, worn out, overpressure, hardware fault). Idle plants sleep with near-zero server cost and wake immediately when inputs arrive; faults latch until resolved.

### Service & Spares

**Wear parts**: jaw plates, blast furnace refractory linings, EAF carbon electrodes, machining tools, drawing dies, rolling stand rolls, turbine blades and generator windings, mining rig cutter picks and catalyst beds wear with use (accelerated by overheating or reverse power) and stop the plant when exhausted.

**Manual and unattended replacement**:
- Manual swap: right-click any member of a formed structure while holding enough replacement parts (stop/cool first if safety conditions apply).
- Automatic maintenance: install a **maintenance port** (`mi:maintenance`, max 1 per structure) in a port cell. It offers **4 spare slots** (accepting only valid replacements for that plant) and **2 scrap slots** (receiving spent parts; worn jaw plates, tools, dies, rolls, blades and picks remelt in the EAF). Spares placed in ordinary item inputs are never used for maintenance.
- **Hot-swap vs safe-shutdown swap**: machining tools, drawing dies and catalyst beds hot-swap in 2–5 s without stopping. Jaw plates, electrodes, furnace linings, rolls, cutter picks, turbine blades and windings require the plant to be stopped and safe (e.g. blast furnace below 600 °C, turbines below 300 rpm), entering maintenance mode until complete.
- **Control commands**: trigger swaps via PLC (`<dev>.<part>.replace := 1`), basic controller (`REPLACE <dev> <part>`) or Factory Controller (`CALL("mi:maintain", ...)`). Monitor `<dev>.maint` (`0` idle, `1` swapping, `2` missing spares, `3` rejected by safety condition), `<dev>.<part>.remaining` (`0–1`), `.spares`, `.swapping` and `.life_factor`. Writing `<stand>.roll := 1/2/3` on a rolling stand switches roll profiles and returns the old roll with remaining durability intact to the scrap slot.

### Blueprints & Builders

**Engineering blueprint**: craft from 8 paper around 1 lapis lazuli. Right-click an unformed controller to project the full structure: missing cells show cyan ghost frames, wrong cells red frames, and the action bar names the expected vs actual block under your crosshair. Right-click air to cycle layer views; sneak-right-click air to clear. Modular plants project at minimum length.

**Auto builder**: place against an unformed controller, attach a chest of building blocks and supply LV power. It places one block every 5 ticks bottom-up (1 kJ per block), automatically forming the plant on completion. It only fills air, never breaks wrong blocks, and skips cells lacking materials.

### Copy a Production Line

**Config Copier** (single-device safe copy): sneak-right-click a source machine to capture settings, right-click a matching target to apply, with optional label/binding prefix remapping. Like the Create 6.0.11 safe-NBT schematic bridge, it copies **only settings**—never items, fluids, stored energy, wear, programmed chips, prismarine screens, rolls or pump drain authorization.

**Factory Surveyor & Factory Builder** (whole-line construction from real materials):
1. **Survey**: sneak-right-click two opposite corners with a Factory Blueprint (inclusive, skips air). Maximum 64 blocks per edge, 32,768 volume and 2,048 non-air blocks. Only layout and safe settings are stored.
2. **Stage and align**: place a single chest or barrel directly beneath a **Factory Builder** containing plain, unrenamed materials. Right-click the builder with the blueprint, then open its screen. Construction anchors one block south and expands east, south and up. In **Layout**, rotate, mirror and press Enter to save a prefix for labels and bindings.
3. **Preview and build**: enable **Preview** and hold the blueprint to verify placement; check **Parts** for red shortages and supply everything before starting. Matching blocks already in place are skipped; obstacles or shortages pause construction until cleared. Cancelling keeps placed blocks.
4. **Optional PLC commissioning**: by default only empty PLC chassis are placed. Enable **Fit PLC** to take one CPU, one RAM and one blank ROM per sourced program in chest order and flash them (leaving controllers stopped). Missing libraries or build failures return parts and keep source pending; binary-only chassis record ROM requirements only. Wrench each machine to form, then verify bindings, drain permissions and room pairings before starting.

### Cleanrooms & Rolling

**Cleanroom** (spatial structure): enclose a completely sealed room (floor and ceiling included) with **clean wall panels** and **clean glass** (use iron doors or iron trapdoors—open doors always count as leaks). Embed a **cleanroom controller** into a wall from outside (facing inward) and place **HEPA filter units** in the ceiling or walls. The controller flood-fills up to 32,768 interior blocks (max 64 per edge). Once sealed and powered (5 W/m³, min 100 W), it purges for 30 s and grants every facility inside a cleanliness bonus of `min(4, filters × 128 ÷ volume)` on top of its own filters. Any breach removes the bonus on the next 5-second rescan.

**Hot rolling line order** (composite structure): chain from a **Continuous Caster** through link ports into **0–6 Rolling Stands**, up to **1 Flying Shear** and up to **1 Coiler** in strict order. If the caster reports an invalid line, check downstream station order, counts and link port facings.

### Chunk Loading & Admin

**Industrial chunk loader**: draws 2 kW LV AC to keep its 3×3 chunk area loaded while powered, releasing after 40 ticks (2 s) without power. Overlapping loaders release safely by reference count. Back critical loaders with a supercapacitor or battery bank.

**Server administration**:
- `/mi profile [count]` (op level 2): ranks formed multiblocks by average logic tick time (µs); `/mi profile reset` clears stats.
- **Legacy placeholders & save migration**: removed block IDs remap to legacy placeholders that report their old ID and drop stored items when broken; controllers and structure indices migrate cleanly via `mi_data_version`.

## 2 Getting Started (from day one to your first steel)

You do not need electricity, PLCs or reverse engineering on day one. Follow these eight steps to go from raw iron to your first steel line. Before building each multiblock, open its entry in the **Senior Engineer’s Guide** for a 3D hologram projection and wrench-check the controller once assembled.

### Step 1: Hand Crusher

Craft a **Hand Crusher** from vanilla materials (stick top-center, flint center, cobblestone sides and bottom). Bring food—cranking costs hunger—and keep at least one air block open above it.

1. Right-click with 1 raw iron, then empty-hand right-click **8 times** and pick up the crushed iron before loading the next piece.
2. Direct smelting yields 1 ingot per raw iron; hand crushing averages **1.5 ingots** (1 guaranteed crushed ore + 50% bonus).
3. Raw copper, sphalerite, bauxite, cassiterite, magnetite, hematite and chalcopyrite all crush here; cobblestone also crushes to gravel and sand. Set aside 3 crushed copper and 1 crushed tin for bronze.

### Step 2: Brick Furnace

Smelt 4 iron ingots in a vanilla furnace to craft a **wrench**. Craft the **Brick Furnace Controller** (furnace + 7 brick blocks) and build a **3×3×3** shell with 24 more brick blocks (solid base, controller centered on front, hollow center on upper two layers). Right-click the controller with the wrench to form.

1. Fit 1–2 item ports on the front or use internal storage directly.
2. Add coal or charcoal to the fuel slot and wait for temperature to climb past **1100 °C**; crushed iron smelts in ~10 s per ingot.
3. Next load **3 crushed copper + 1 crushed tin** together to smelt **4 bronze ingots** (if a single-metal recipe triggers first, stop and lock the bronze recipe).
4. Stockpile iron and bronze ingots for casings, ports, the coke oven and the blast furnace.

### Step 3: Coke Oven

Craft coke oven bricks from bricks and sand and build a modular **Coke Oven** (head 3×1×5; 1–2 sections are plenty to start) with at least 1 item input, 1 item output and 2 fluid outputs (coal tar and coke oven gas).

1. Preheat above **1000 °C** using 4 coal before coking begins.
2. Each section turns **8 coal → 6 coke + 250 mB coal tar + 600 mB coke oven gas** every 60 s (bituminous coal yields 7 coke). Logs dry-distill into charcoal and pine oil (an early flotation reagent substitute).
3. If batch two stalls, make sure tar and gas outlets have space. Blast furnaces burn coke only, so keep the coke oven running early.

### Step 4: Blast Furnace and Hot Blast Stove

Build a **5×5×11 Blast Furnace** from refractory bricks (ports fit on bottom, tuyere and top layers).

1. **First run without hot blast**: load 8 raw iron (or iron concentrate), 4 coke and 2 limestone, plus heating coke. Above **1200 °C**, molten pig iron exits the fluid output, slag exits the item output and blast furnace gas leaves a second fluid output.
2. **Add a Hot Blast Stove** (3×3×7): pipe blast furnace gas into the stove to blow **1000 °C hot blast** back into the blast furnace, cutting batch time from 10 s to 6.7 s and coke from 4 to 3.
3. Watch refractory lining life (100 running hours, faster wear above 1800 °C) and keep 32 refractory bricks on hand.

### Step 5: First Power

Build a **3×3×5 Small Coal Boiler** burning coal, charcoal or spare blast furnace gas (~30 s warm-up) to produce 120 mB/s of **10 bar low-pressure steam** (copper pipe handles this).

1. Pipe steam into a **3×2×3 Small Steam Engine** for 120 rpm, up to 20 kW shaft power (80% exhaust condenses back to 60 °C water for boiler return).
2. Connect its shaft port to a **3×3×4 Jaw Crusher** to automate crushing. Flowing water can also power a single-block **Water Wheel** (up to 2 kW) or **Large Water Wheel** (up to 6 kW) with zero fuel.
3. Add a **Grinding & Flotation Plant** (head 5×3×4 + 1–8 sections) with pine oil to raise iron recovery to ~**2.5 ingots per raw iron**. A **Steam Hammer** (3×3×4) forges ingots into plates directly from low-pressure steam.

### Step 6: Electricity

Build a modular **Steam Turbine Generator** (head 3×1×3 + 1–8 rotor stages; start with iron rotors and upgrade to forged steel rotors for full steam flow) to generate **MV AC** power.

1. Run MV copper cable to a **Substation** (3×3×4, MV → LV, 500 kW, 98% efficiency), fit an LV **breaker** on the output and pull LV copper cable.
2. Circuit caps are **32 kW** for LV and **1 MW** for MV; split heavy loads across dedicated feeders.
3. **Power check**: place an **Air Blower** (LV 8 kW, 200 mB/s compressed air) against a dedicated fluid inlet and wire LV. Rising compressed air confirms the full power chain. When demand grows, step up to a **Large Coal Boiler** (5×5×9, producing 40 bar high-pressure steam—switch to **steel pipe**).

### Step 7: First Steel

1. Build a **5×5×6 Converter** (autothermal, no fuel). Feed 1,296 mB of molten pig iron (≥ 1200 °C) and 4,000 mB compressed air into separate inlets (plus 0–2 scrap steel for bonus yield) to blow 1,296 mB molten steel and 1 steel slag in 20 s.
2. Build a minimal casting line: place a **Continuous Caster** (3×3×4) with its output link port flush against a **Flying Shear** (3×3×4) input link port.
3. Supply LV power (8 kW) and dedicated cooling water (144 mB steel + 50 mB water per ingot) and collect 9 steel ingots.
4. Insert **1–6 Rolling Stands** (fitted with rolls) between caster and shear/coiler for shapes: 1/2 flat stands → 1/2 plates; 3 groove stands → 2 rods; 4 groove stands + coiler → 4 wires; 2 piercing stands → 1 pipe. For small batches, use a **Forge Press** (3×3×3) for plates and **Drawing Bench** (5×3×2) for rods/wire.

### Step 8: Parts and Assembly

1. Build a **5×5×4 Machining Center** with lathe, milling machine, drill press and grinder modules (lathe/mill crafting requires heat-treated tools) to make gears, machined shafts, steel balls, bearings, bolts and turbine blades; add **cutting fluid** (100 mB heavy oil + 900 mB water in an agitated reactor) to double tool life.
2. Verify with 1 steel rod → 8 bolts using lathe + drill press.
3. Fastening-only assemblies (motor/pump assemblies) work on the unpowered **Assembly Bench** (20 s per op); welding/testing electronics (control boards, advanced control boards and researched lines) require chained **3×3×3 Assembly Stations** (robot arm, welding unit, test bench; 4 s per step at full line).

With your first steelworks running, advance through Chapter 3 into nonferrous metallurgy, petrochemicals, HV grids, silicon fabs, reverse engineering and PLC automation.

## 3 Tech Path

| Era | Key Facilities | Milestones & Capabilities |
|---|---|---|
| **T0 Early** | Hand Crusher, Brick Furnace, Coke Oven | Iron/copper/tin/bronze ingots, coke, coal tar, pine oil |
| **T1 Iron & Steam** | Blast Furnace, Hot Blast Stove, Small Boiler, Small Steam Engine, Steam Hammer, Water Wheels, Steam Turbine, Substation, Jaw Crusher, Flotation Plant | Concentrates, pig iron, LV/MV power, early lead-acid storage |
| **T2 Steel & Chem** | Converter, EAF, Rolling Line, Forge Press, Drawing Bench, Heat Treatment, Copper-Zinc Plant, Acid Plant, Electrolysis, Alumina Refinery, Aluminum Potline, Machining Center, Assembly Line, Oil Pump, Petrochemical Plant, Chemical Reactor | Steel/aluminum/high-purity Cu & Zn/alloys, chlor-alkali, plastics, mechanical parts & control boards |
| **T3 HV & Alloys** | Direct Reduction Furnace, HV Substation, Stainless Pipe, Rectifier/Inverter Stations | Sponge iron, Cr/Ni stainless & alloy steel, synthetic rubber, HV grids & AC/DC conversion |
| **T4 Electronics & PLC** | Crystal Puller, Wafer Fab, Cleanroom, Battery Bank, Programmable Controller (PLC), Dot-Matrix Display | Electronic silicon, wafers, ICs, advanced control boards, dual-ISA MIRM PLC automation |
| **T5 Advanced** | Cubic Press, Gas Turbine, Heat Recovery Boiler, Precision Casting, Flow Battery, EHV/UHV Substations, Reverse Engineering Lab, Stationary Mining Rig | Industrial diamond, tungsten carbide, PGMs, white LEDs, combined-cycle power, superalloy blades, superconducting cable, 10 R&D routes & unattended mining |
| **T6 Plant Control** | Factory Controller, Telemetry Board, PLC Server Room, Fiber/Wireless Trunks, SPI Expansion, Custom BIOS & Paged High-Speed RAM | Order book, 64-station centralized ops, 16 MHz / 256 MiB / GBR888 bare-metal platform |

Industrial chains reward integration: 1 raw iron via crushing → flotation → blast furnace yields ~**2.5 ingots**; copper and zinc via smelting → electrolysis yield **1.25 high-purity ingots**; recycling aluminum scrap in an EAF uses only **5.5%** of primary smelting energy.

### Non-ferrous Metallurgy

- **Copper-Zinc Plant** (modular, 5×3×4 coal smelter head + 1–8 electrolysis sections): smelts copper concentrate + quartz sand + coal into copper anodes, slag and SO₂; roasts zinc concentrate to calcine; roasts sulfur/nether sulfur to SO₂; reduces galena to lead. Anodes and calcine buffer internally (64 each). Fitting a **catalyst bed** in the head converts SO₂ + compressed air into sulfuric acid in an internal tank (overflowing above 1000 mB). Electrolysis sections refine high-purity copper and zinc in parallel.
- **Sulfuric Acid Plant** (3×3×5, catalyst bed) & **Electrolysis Plant** (modular 5×2×3, 1–8 cells): handle external SO₂, anodes, electronic-grade copper refining, **chlor-alkali** (brine → caustic soda + chlorine + hydrogen) and gallium recovery.
- **Alumina Refinery** (modular 5×2×3, 1–4 digesters): bauxite concentrate + caustic soda + **≥ 10 bar steam** → alumina + red mud; also makes cryolite and hydrothermal Overworld quartz.
- **Aluminum Reduction Potline** (modular 5×2×3, 2–16 pots, DC power): electric heating at ~**960 °C** reduces alumina + carbon anodes in molten cryolite to molten aluminum. 8 pots draw 480 kW and match one 4-section alumina refinery; dropping below 920 °C halts output.
- **Ratio-based Alloying (Electric Arc Furnace 5×5×5)**: brass and bronze have no fixed recipes. When no other recipe matches, the EAF draws 9 items proportional to the copper, zinc, tin and off-spec alloy stock in its inputs: brass requires 60–70% Cu / 30–40% Zn (e.g. 6 Cu + 3 Zn), bronze 85–92% Cu / 8–15% Sn (e.g. 8 Cu + 1 Sn), yielding 1,296 mB molten alloy (300 kW, 20 s). Ratios outside every range produce 9 **off-spec alloy ingots** tagged with their composition that must be remelted with missing metal.

### Machining and Assembly

- **Machining Center** (5×5×4, 4 tool stations): cuts gears, shafts, steel balls, bearings, bolts and turbine blades. Workpieces route automatically between stations; duplicate tools parallelize bottlenecks (and a researched **5-axis spindle** counts as two mills). Each active tool uses 6 kW, yields 20% steel scrap, and wears tools every 500 parts (×1.5 quenched/tempered, ×3 carbide, ×2 with 50 mB **cutting fluid** per part).
- **Assembly Bench**: unpowered 9-input bench (20 s/op) for fastening-only recipes without non-consumed inputs. Supports hoppers, arms and belts.
- **Assembly Line**: chain **3×3×3 Assembly Stations** via link ports with **Assembly Robot** (fastening), **Welding Unit** (welding) or **Test Bench** (testing) modules (4 kW, 4 s/step). Outputs exit at any station with an item output port once all ops complete.

### Petrochemicals

- **Oil Survey & Pumping**: right-click a **Prospector** to find the nearest Overworld oil reservoir (500k–5M mB) within 3×3 chunks. A **3×3×5 Oil Pump** (8 kW LV or shaft) yields 50 mB/s crude oil plus **40% associated natural gas** via a second fluid output (vents safely if unused), dropping to 10% flow after 90% depletion without ever running dry.
- **Basic Petrochemical Plant** (modular, 3×3×3 head + distillation trays):
  - At ≥ 350 °C, 1,000 mB crude oil splits every 10 s into 300 naphtha, 250 diesel, 200 fuel oil, 150 heavy oil and 100 refinery gas (fewer than 5 trays yields only light mix + heavy oil). Two oil pumps feed one tower.
  - Internal naphtha feeds the steam cracker (12 bar ethylene, propylene, fuel gas). Cracking yield depends on coil temperature: none below 780 °C, baseline at 850 °C, **peak ethylene at 875 °C (~×1.06)**, more propylene cooler, overcracking to fuel gas above 900 °C. Default control holds 865 °C and can be overridden via PLC.
  - Supplying polymerization catalyst polymerizes ethylene/propylene internally into pellets (90% catalyst recovery). With ≥ 5 trays at ≥ 60 °C, the tower also rectifies industrial trichlorosilane to electronic grade (1,000 → 900 mB).
- **Chemical Reactor** (3×3×4, 2 module slots, 20 bar relief valve): handles standalone polymerization, naphtha → butadiene → synthetic rubber, TiCl₄ / V₂O₅, catalysts, flotation reagent, copper-clad boards, cutting fluid, Haber ammonia, tungsten chemistry, EAF dust zinc recovery, plastic pyrolysis, seawater concentration and vanadium electrolyte.

### T3

- **Direct Reduction Furnace** (3×3×6 refractory): reduces 4 iron concentrate → 3 sponge iron using 500 mB natural gas (30 kW LV + 250 mB flue gas) or 1,000 mB hydrogen (40 kW), feeding the EAF without coke; also reduces tungsten oxide to tungsten powder.
- **Chromium, Nickel & Specialty Steels**: deep **chromite** reduces with coke to ferrochrome; mid-deep **pentlandite** floats and electro-wins to high-purity nickel. EAF smelts **stainless steel** (6 steel + 2 ferrochrome + 1 Ni) and **alloy steel** (8 steel + 1 ferrochrome) for casting, rolling and machining.
- **Stainless Pipe** (800 °C, 100 bar, 1,500 mB/s, corrosion-resistant), **Synthetic Rubber**, and **HV Power** (0.2 mΩ/block ACSR cable, HV ports/breakers and **3×3×5 HV Substation**, 20 MW, 98.5%).

### Materials & Metallurgy Additions

- **Six extra deposits**: cassiterite, magnetite, hematite, chalcopyrite, bituminous coal (cokes 8 → 7) and natural cryolite.
- **Heat Treatment Furnace** (3×3×3, electric 880 °C, 820–950 °C range): **water quench + temper** (20 s, hardness +2, life ×1.5), **brine quench** (10 s, hardness +3, life ×1.25), **sand anneal** (30 s, hardness −1, life ×0.8, resets prior treatment).
- **Forge Press** (3×3×3) & **Drawing Bench** (5×3×2): direct ingot → plate forging and **forged steel turbine rotors** (vanilla-crafted iron rotors work in steam turbines only with reduced flow, halved at all-iron; gas turbines require forged steel); ingot → rod → 2 wire drawing (dies wear every 800 items).
- **Scrap & Byproduct Loops**: shred iron scrap/casings in the jaw crusher → magnetic & eddy-current separation in flotation → EAF remelt; recover zinc from EAF dust; pyrolyze plastics; turn slag into **slag cement** (dye-free concrete powder), steel slag into bone meal, tailings into sand, red mud into bricks, quartz sand into glass, polypropylene into string, galena into lead (sheathed LV cable & T1 **lead-acid battery modules**), gallium slag into gallium, hot-dip galvanized steel plates, and **bronze bushings** (gearbox/motor alternative that preserves shaft condition with MI-P).
- **Vanilla Materials in Core**: basalt → rock wool; Nether quartz → single-use quartz crucibles; diamond → diamond dust → diamond wire saws; gold → gold bonding wire; End sperrylite → Pt/Rh/Ir → Pt-Rh thermocouples; coke → graphite + Fe-Ni catalyst → **Cubic Press** (3×3×3, 1550 °C, 200 kW) industrial diamond; Haber ammonia; ancient debris (wolframite) → netherite scrap + tungsten → tungsten carbide tools/dies; netherite → arc contacts; blaze powder → thermoelectric legs (high-range sensors & **thermoelectric generators**, 6% waste heat to LV DC); GaN-on-Si → white LEDs & industrial LED lamps (LV 100 W, light 15).
- **Seawater & Pit Drainage**: ocean/beach **Seawater Pump** (fouls over ~3 in-game days to half flow; brush clean or fit a prismarine intake screen) and **3×3×3 Seawater Intake** (9 submerged screens, up to 4,500 mB/s at 3 J/mB, stops at moderate water pollution). Ordinary **Water Pumps** preserve water sources by default; pit drainage requires switching to drain mode, choosing an intake face, granting local **drain authorization** and abutting a formed tank fluid input with 1,000 mB free (4,000 J / 20 ticks per isolated source block).

### T4 Electronics & Storage

- **Electronic Silicon**: quartz sand + coke → metallurgical silicon → trichlorosilane → petrochemical tower rectification (≥ 5 trays, ≥ 60 °C) to **electronic grade** → Siemens polysilicon.
- **Crystal Puller** (3×3×4, LV 30 kW): 4 electronic polysilicon + 1 quartz crucible → 1 silicon boule (60 s).
- **Wafer Fab** (modular 5×2×3, 1 HEPA slot/section): cleanliness ≥ 2 slices boules + diamond wire saws into 8 wafers; cleanliness ≥ 4 produces 4 ICs from wafers, electronic copper, gold wire, photoresist and sulfuric acid.
- **Battery Storage Station** (modular 5×2×3, 1–16 sections, DC): 100 MJ / 250 kW per standard module (doubled with researched high-density modules), 95% charge/discharge efficiency.

### T5 Manufacturing

- **Gas Turbine** (modular 3×1×3) & **Heat Recovery Boiler** (3×3×4): burns gas/liquid fuels at 35% thermal efficiency (800 kW fuel/stage) and exhausts 550 °C gas into the HRSB for fuel-free 40 bar steam—~**50% combined-cycle efficiency** with a steam turbine. Blades last 400 h (4 superalloy blades/stage).
- **Superalloy & Precision Casting Furnace** (3×3×4): EAF smelts 6 Ni + 2 ferrochrome + 1 Al; casting furnace (≥ 1350 °C) pours into ceramic shells for superalloy turbine blades.
- **Superconductors & Flow Battery**: TiCl₄ + Al → titanium sponge → Ti-Sn wire → zero-resistance EHV **superconducting cable**. **Flow Battery Station** (modular 5×2×3) scales energy by vanadium electrolyte volume (50 kJ/mB, up to 800 MJ / 1 MW per section, 90% efficiency).
- **EHV & UHV Grids**: **EHV Substation** (5×3×5, 200 MW, 99%) and **UHV Substation** (7×3×6, 1 GW, arc contacts + UHV breaker).

### Reverse Engineering Lab

Build a **5×3×3 Reverse Engineering Lab** fitted with a precision sectioning stage, microscopy station and composition spectrometer, MV+ power and cleanliness ≥ **2** (roof filters or cleanroom).

1. **Strip a sample**: place 1 nether star + 1 intact sample in the controller's **Internal** input, open the Workbench, press **T** for the roadmap and confirm teardown (once per project, 100 kJ; external ports are never consumed).
2. **Free virtual simulation**: click any red failed metric to jump to the first limit violation, step with Left/Right, inspect all three instruments, click **Clone** for a yellow reference trace and tweak one parameter at a time. Simulation, undo and sharing layout codes are **100% free**.
3. **Paid physical validation**: load trial materials in Internal input with an empty Internal output slot and click **Physical Trial**. Standard takes 1 set, material-saving or high-throughput takes 3 sets (memory bus tiers 2 & 3 take 2 and 3 sets), plus 100 kJ/set. **Pass and fail both consume the full batch.** Passing awards 1 reusable **technical dossier**.
4. **Mass production & copying**: keep the dossier in the machine's item input or assembly line head (it is **never consumed**). Copy a dossier with 8 paper + 1 ink sac + 1 advanced control board.

All **10 R&D Lab Projects** (step-by-step tuning in the **Senior Engineer’s Guide** and [PLC lab automation](plc.md#用-plc-记录实验)):

| # & Project | Teardown Sample | Unlocks & Specializations |
|---|---|---|
| 1 Battery Cell | Battery Module | High-density battery module (counts as 2 in a bank); saving / throughput |
| 2 IGBT Valve | Power Valve | IGBT valve (halves converter station losses); saving / throughput |
| 3 5-Axis Spindle | Milling Machine | 5-axis spindle (counts as 2 mills); saving / throughput |
| 4 Processor II / III | Integrated Circuit | RISC/CISC Tier II & III CPUs (shared across ISAs; Tier III needs no 2nd star); saving |
| 5 Network (Wired / Wireless) | SPI Network Card | Wired unlocks 8 KiB/t fast NIC/port/switch/fiber; wireless unlocks 4 KiB/t radio bridge |
| 6 Blade Casting | Superalloy Blade | Doubled casting batch; saving (1 shell / 4 blades) & throughput (560 t) |
| 7 Rubber Polymer | Synthetic Rubber | 12 rubber / 1,000 mB butadiene (80% catalyst return); saving (900 mB) & throughput (560 t) |
| 8 Wire Stability | Ti-Sn Wire | 8 wires/batch in EAF; saving (3 Cu → 16 wires) & throughput (840 t) |
| 9 Dust Recovery | EAF Dust | 8 dust → 4 zinc dust + 2 slag; saving (350 mB acid) & throughput (280 t) |
| 10 Memory Bus | RAM III (256 KiB) | Unlocks **4 MHz 1 MiB**, **8 MHz 8 MiB** & **16 MHz 64 MiB** high-speed SRAM (upgraded in cleanliness-4 Wafer Fab; up to **256 MiB** total) |

**Joint Dossier Routes**: placing two specialized dossiers together in one station unlocks cross-line shortcuts—**Powder Galvanizing** (casting saving + recovery throughput: 8 steel plates + 1 zinc dust → 8 galvanized plates in a heated reactor) and **Superconducting Cable** (polymer saving + wire throughput: 2 robot stations + test bench → 8 cables).

### Material Properties & MI-P Integration

Hold **Shift** over any item, block or fluid bucket to view its built-in engineering properties (density, specific heat, hardness, strength, toughness, thermal/electrical conductivity and phase temperatures). With the optional **MI-P (ModernIndustry-Physics)** add-on installed, ore grade, tool wear, speed and thermal/pressure drift grade batches across 8 positions (`0–8`, legacy items count as 8), and cables, heat pipes, shafts, gearboxes, motors, heaters and turbines support **material-based assembly and in-place part swapping** (including bronze-bushing gearboxes and right-clicking cables with wires to re-core them, affecting real resistance, I²R heat, torque limits and lifetime). See [MI-P documentation](mi-p.md).

### Milestones (advancements)

Vanilla advancements include 7 Industrial Continuum tabs (T0–T6) as a progression checklist with no locks or rewards:

<!-- milestones:start -->
- **T0**: Industrial Continuum: Before Power (Get a hand crusher, a brick furnace or coke oven bricks); Crank It (Crush iron ore by hand); Brick by Brick (Form a brick furnace); Dry Distillation (Form a coke oven); Better Than Coal (Get coke)
- **T1**: Iron and Steam (Make a blast furnace or boiler controller); Hot Metal (Form a blast furnace); Let There Be Power (Form a steam turbine); Full Steam Ahead (Form a small steam engine); Step Down (Form a substation); Froth (Form a flotation plant)
- **T2**: The Steel Age (Get a steel ingot); Blow Oxygen (Form a converter); Continuous (Form a continuous caster); Chips Fly (Form a machining center); Nonferrous (Form a copper-zinc plant); Crack It (Form a petrochemical plant); Solid Electricity (Get an aluminum ingot)
- **T3**: A Reason to Go to the Nether (Make rock wool from basalt); No Coke Needed (Form a direct reduction furnace); High Voltage (Form an HV substation)
- **T4**: Wafer Thin (Slice a silicon wafer); Grow a Crystal (Form a crystal puller); Chip Off the Old Block (Make an integrated circuit); Stored Away (Form a battery bank); Automate Everything (Make a programmable controller)
- **T5**: Pressure Makes Diamonds (Make an industrial diamond); Six Anvils (Form a cubic press); Combined Cycle (Form a gas turbine); Single Crystal Blades (Form a precision casting furnace); Failure Analysis (Form a reverse engineering lab); What Was It Made Of? (Write your first technical dossier)
- **T6**: Plant Manager (Make a factory controller); Control Room (Make a telemetry board)
<!-- milestones:end -->

## 4 Energy

- **Shaft Power & Torque**: electric motors (LV 10 kW, 120 rpm, 90%), steam turbines, small steam engines and water wheels drive shaft networks. Connected shafts form one rigid body; torque above source max **stalls** the shaft, while power shortage slows it via ω = P / T. **Gearboxes** (97% efficiency, 2,000 N·m max output) step speed ×2, ×4, ×1/2 or ×1/4; stepping up multiplies input torque.
- **Five Voltage Tiers & Line Loss**: LV (400 V / 32 kW), MV (10 kV / 1 MW), HV (110 kV / 20 MW), EHV (500 kV / 200 MW), UHV (1,000 kV / 1 GW). Real current drives I²R losses, scaled on AC networks by `1 + L / 1000`. Keep substations close to loads and transmit long distances at high voltage.
- **Protection & Auto-Reset**: **Breakers** trip on ~1 s average overload (wrench sets 25/50/75/100%, empty-hand or PLC `.close` recloses; substation breaker modules also accept `RECLOSE`). **Overvoltage Protectors** prevent low-voltage port burnout on higher-voltage lines. Overspeed trips reset once turbines coast below 300 rpm; generator protection lockouts clear after 30 s.
- **Storage & FE Interop**: LV/MV Supercapacitors (500 kJ / 5 MJ), Flywheel (20 MJ shaft), Battery Bank, Flow Battery, and the **Grid-Tie Converter** (1 FE = 2.5 J, 5% conversion loss, selectable LV/MV/HV, direction and AC/DC).

### AC and DC

Each electrically isolated cable network takes its current type (AC, DC or undetermined) from attached sources; cables carry either:

![AC and DC blocks](img/acdc_blocks.png)

- **Sources & Loads**: steam/gas turbines are AC grid-forming; batteries, flow batteries, DC generators and thermoelectric generators are DC; grid-following inverters require an existing AC grid-forming source. Motors, blowers, pumps, arms and general plants need AC; electrolysis, aluminum potlines, copper-zinc plants and battery charging need DC; resistive loads (heat tracing, LED lamps) accept either.
- **Faults & DC Breakers**: wrong current type causes near-short trips/burnout on coils/batteries or zero output on electrochemical plants. Joining live AC and DC nets trips a **DC breaker** at the junction or burns out the meeting cable. Ordinary breakers cannot interrupt DC—always use **DC Breakers** (LV–EHV, work on both AC and DC).
- **Conversion Stations**: single-block Rectifier (96%), Inverter (96%), DC Generator (16 kW, 90%); Rectifier Station (3×3×4, 97%), Inverter Station (3×3×4, 96%), **Grid-Forming Inverter** (3×3×4, 96%, islanded AC grids), DC-DC Converter (3×3×4, 96%); and **HVDC Converter Station** (5×3×5, EHV 200 MW, 98.5%, wrench/PLC flips rectify/invert; beats AC losses beyond ~2,000 blocks).

![Current type mismatch](img/acdc_mismatch.png)

### Synchronization

Connected AC networks share one synchronized frequency and phase (`miGridFrequency` game rule: 50 or 60 Hz). Closing a breaker or cable between two live AC systems requires all **three sync conditions**: phase difference **±10°**, frequency difference **±0.2 Hz** and voltage difference **±5%**.

![Synchroscope, sync relay and generator protection](img/acdc_sync.png)

- **Protection & UFLS**: a **Synchroscope** beside a breaker displays live Δf, ΔV and phase angle (redstone high when in-window); a **Sync Relay** blocks out-of-sync closure; **Generator Protection** trips and locks out for 30 s on out-of-sync shocks or reverse power (motoring a fuel-starved turbine at 5× blade wear). Under-frequency load shedding drops 25% of loads below 97% rated frequency and 50% below 95%, restoring automatically.
- **Manual/PLC Sync & PMU**: PLCs adjust turbine `SETPOINT_RPM` (±5%) and `EXCITATION` (90–110%), or grid-forming inverter `FREQUENCY` (±1 Hz) and `PHASE_OFFSET`, reading synchroscope points before writing `CLOSE`. **Phasor Measurement Units (PMUs)** measure absolute phase against the world time reference so distant grids can be synchronized remotely.

![Synchroscope screen](img/acdc_synchroscope.png)

## 5 Fluids

MI fluids track **temperature, pressure and purity**. Networks solve every 5 ticks from pressure differential (`source pressure + head` vs receiver back-pressure; flow scales by √(ΔP / 1 bar) up to 4× rated).

| Pipe | Max Temp | Max Pressure | Rated Flow | Notes |
|---|---:|---:|---:|---|
| Copper Pipe | 250 °C | 16 bar | 500 mB/s | Early water and 10 bar LP steam |
| Steel Pipe | 600 °C | 64 bar | 1,000 mB/s | 40 bar HP steam and petrochemicals |
| Insulated / Heat-Traced Steel | 600 °C | 64 bar | 1,000 mB/s | 1/10 heat loss; heat-traced uses up to 100 W/block LV to prevent freezing/condensation |
| Refractory-Lined Pipe | 1,800 °C | 6 bar | 500 mB/s | Molten metals, low heat loss, corrosion-resistant |
| Stainless Steel Pipe | 800 °C | 100 bar | 1,500 mB/s | Resists sulfuric acid, chlorine, caustic soda, TiCl₄ |
| High-Pressure Pipe | 400 °C | 250 bar | 2,000 mB/s | Matches Gas Compressor output |

- Exceeding pipe temperature burns through, exceeding pressure bursts, freezing plugs liquid lines, and corrosive fluids advance corrosion 1 stage per 8 m³ (leaking past stage 3).
- **Fluid Tanks** (modular 3×1×4, 16 m³/section, 16 bar rated) stratify up to 4 fluids by density, accept insulation in glass cells and heating jackets in the tail roof. Always fit a **Safety Relief Valve** on pressurized tanks: without one, overpressure blocks above 16 bar and bursts above 64 bar.
- **Gas Compressor** (MV 100 kW): compresses gas from back to front up to 2–250 bar (default 150 bar, `.pressure` writable); use High-Pressure Pipe on the outlet.

## 6 Logistics

- **Three Conveyor Tiers**: Standard (2.5 blocks/s), Fast (5 blocks/s) and Express (10 blocks/s)—unpowered, mixable, 1 stack of up to 16 items per block, auto-picking drops and dropping off open ends.
- **Sorter**: right-click with an item to filter (matching items branch left, others continue straight; sneak-empty clears); networked `.divert` and `.filter` writable.
- **Robotic Arm**: LV powered (500 J/transfer, ~1 kW), grabs a stack behind and places ahead, filterable and redstone-pausable.
- **Logistics Funnel**: attaches to any inventory face (extracting up to 16 items every 8 ticks onto belts/inventories and accepting items from belts/arms into its host inventory).
- **Golden Rule**: **inserting into ordinary chests/barrels requires a Logistics Funnel**; belts and arms cannot push directly into chests, though multiblock item outputs still push directly into adjacent containers.

## 7 Control

Data cables join sensors, actuators and controllers into one data domain addressed as `label.field` (name devices via name tag or GUI). Link distant sites with facing **Microwave Relays** (256-block line of sight; opaque blocks or unloaded chunks break the link). Right-click a cable with a **Network Monitor** to list all devices and primary readings, or sneak-right-click a controller to inspect all exposed points.

**14 Sensors**: Temperature (600 °C), High-Range Temp (1300 °C), Pt-Rh Temp (1800 °C), Optical Pyrometer (Overworld-only, facilities to 1300 °C in 10 °C steps), Vibration (0.5–10.5 mm/s wear velocity, floor 2), High-Sensitivity Vibration (0.01 precision, no floor), Pressure (bar), Level (mB), Inventory (total count, integrates AE2/RS2/storage mods), Power (W/J), Flow (mB/s), Speed (rpm), Item Counter and Structure Status (0–5).

**Basic Controller**: built-in RISC I with 16 KiB ROM/RAM (no chips needed, default 10-tick scan) running English/Chinese `IF / THEN / ELSE` rules (`START`, `STOP`, `VALVE`, `SIGNAL`, `REPLACE`). Missing sensor inputs safely skip the entire rule including `ELSE`.

### Programmable Logic (T4)

**Programmable Controllers (PLCs)** execute compiled **MIRM dual-ISA native firmware** on removable CPU, ROM and SRAM chips (fit a **Backplane** in BP to expand S2–S4 SRAM and N1–N4 EEPROM/FRAM retention, plus optional UPS backup).

- **Eight authoring paths**: mix **LD (Ladder)**, **FBD (Function Blocks)**, **SFC (Sequential Function Charts)** and **ST (Structured Text with `FUNCTION`, `FUNCTION_BLOCK`, early `RETURN`, default/named arguments, Unicode `STRING[1..255]`, `VAR RETAIN`, declared arrays, background `TASK`s and `#@use` shared data-pack libraries)**; write **MI-C** (`miplcstd.h`, 7 standard headers, local & server headers); or hand-write **MI-RISC ASM (`.mrasm`)** and **MI-CISC ASM (`.mcasm`)**.
- **Five CPUs & Dynamic Clocks**: `CPU I (risc_1)` 8-bit, `High-Speed Processor (cisc_2)` 16-bit, `RISC CPU II (risc_2)` 16-bit, `CISC CPU III (cisc_3)` 32-bit FPU and `RISC CPU III (risc_3)` 32-bit FPU. Firmware can program `MI_CPU_HZ` up to **1 / 4 / 16 MHz** across tiers I/II/III, paired with researched high-speed SRAM (up to 4×64 MiB = **256 MiB** paged RAM) and board DMA.
- **Dot-Matrix Displays & Custom BIOS**: attach a 640×360 panel for live monochrome boot status, 40×22 terminal or canvas (28,800 B shared SRAM; sneak-right-click turns off display and frees RAM). Fit a ROM in the **B** slot on any PLC or Factory Controller to run custom boot/input/display BIOS firmware—including **GBR888 true-color scanout** (691,200 B).
- **Debugging & Portability**: single-step while stopped, force variables/points (`name=value` / `-name`), **F8 jump to faulting source/header line**, F3+H `MIRM`/`MAP` SHA-256 verification, program cards, copy package / share codes and `.mirm` binary export/import.
- Full tutorials live in the five dedicated PLC in-game books: **PLC Fundamentals**, **PLC Advanced Control**, **PLC: Mastering MI-C**, **PLC: Mastering MI-CISC** and **PLC: Mastering MI-RISC**, plus the online [PLC guide](plc.md) and [CLI README](../mi-plc/README.md).

### Factory Network (T6)

- **Unified Control Surface**: conveyors, sorters, arms, funnels, pumps, gearboxes, breakers, HVDC converters and all facilities expose live control points (`.run`, `.speed`, `.divert`, `.filter`, `.ratio`, `.closed`/`.close`/`.open`/`.setting`, `.inverting`, `.quota`, `.batches`, `.recipe`). Plants with built-in control loops expose `.sp`, manual actuator override (`0–100%`, `-1` returns to auto) and `.auto`; `.relief` and `.overspeed` allow bounded safety-limit tuning.
- **Factory Controller, Orders & PLC Rooms**: 4× default CPU budget over a plain PLC, built-in order book and async `CALL("mi:...")` commands (orders, recipe tree, 2-phase inventory reserve/commit/release, dispatch, energy, maintenance, remote PLC status/flash/start/stop and SPI). Manage up to **64 paired PLCs in 8 groups** over copper (1 KiB/t), fast wireless bridges (4 KiB/t) or optical fiber (8 KiB/t) with authorized remote flashing, pinned-frame diffing and batch single-stepping. **X0 / X1** slots accept SPI analog (ADC/PWM), base/fast NIC and BIOS-driven HID keyboard/mouse cards.
- **Telemetry Board**: wall display plotting history curves with limit-alarm redstone output.

## 7.5 Mod Compatibility

Industrial Continuum automatically loads isolated compatibility adapters for Create, Mekanism, Immersive Engineering, AE2, Refined Storage 2, JEI, EMI, Jade, Ponder, Patchouli and KubeJS. Choose **Original**, **InCon Balanced** (default) or **Custom** presets at world creation ("More → Industrial Continuum Compatibility…") or toggle adapters in `config/mi-common.toml`. See the [compatibility matrix](compat.md) for the complete C0–C3 ecosystem table, data-driven `unification.json`, Almost Unified config, relocation blacklists and KubeJS `mi:process` schema.

### Create

- **Power Coupler**: front connects Create shafts, back connects MI shafts, bidirectional stress ↔ watts conversion (default 1 SU = 4 W).
- **Safe Schematics & Protection**: integrates Create 6.0.11 `SafeNbtWriterRegistry` (settings only, zero duplication); all 113 `#mi:multiblock_members` are tagged `#create:non_movable`.
- **Interop & Balance**: crushing wheels crush MI ores; mechanical press makes MI plates; MI Balance tunes crushing bonus to 50% and brass to 2 Cu + 1 Zn = 3.

### Mekanism

- **Public Chemical API & Fluid-State Filter**: MI fluid ports expose Mekanism chemical handlers (7 industrial fluids 1:1), strictly filtering out non-default temperature/pressure/purity stacks so thermal and electronic-grade stages cannot be bypassed.
- **Power & Balance**: FE via Grid-Tie Converter; MI Balance scales ore processing to 1.5/2/2.5/3×; multiblock members are blacklisted from Cardboard Boxes.

### Immersive Engineering

- **Interop & Fuels**: crusher, metal press and arc furnace process MI materials; diesel generators burn MI diesel/fuel oil; MI boilers/gas turbines burn biodiesel (36 kJ/mB); coal tar joins `c:creosote` and coke shares `c:coal_coke`.
- **Balance**: MI Balance caps ore crushing to 1.5× (raw ore 1:1) while preserving byproducts and finite veins.

### Applied Energistics 2

- **Read-only Network Inventory**: sensors, funnels and PLC `mi:inventory_count` read powered ME networks (Refined Storage 2 works identically); MI never extracts from ME (deep storage belongs to MI: Storage).
- **Materials & Protection**: jaw crusher grinds Certus Quartz into quartz sand; MI silicon joins `c:silicon`; multiblocks are blacklisted from Spatial IO.

## 7.6 Safety

**Client config** (`config/mi-client.toml`): switch temperature (`CELSIUS` / `KELVIN`) and pressure (`BAR` / `KPA`) across screens, tooltips, JEI, EMI and Jade; set `render.detail` (`FULL`, `REDUCED`, `MINIMAL`); toggle `render.waterTint`.

**Workplace Hazards** (creative immune; configurable via `hazards` and `hazardDamageMultiplier`):

| Hazard | Effect |
|---|---|
| Active furnaces, boilers, EAF, gas turbine, petrochem plant | Burn and fire (fire resistance protects) |
| Active substations, converter stations, battery banks | Electric shock, knockback, slowness |
| Energized HV / EHV / UHV bare lines | Severe electrocution, slowness & weakness (LV/MV insulated cables and unpowered lines are safe) |
| Superconducting cable | Cryogenic freeze damage |
| Active crushers, rolling stands, turbines & spinning shafts | Entanglement damage and knockback |
| Molten metals | Lava-like burn and fire |
| Sulfuric acid, vanadium electrolyte / caustic soda | Armor-piercing chemical burn, poison/weakness |
| Naphtha, photoresist / crude, heavy oil, tar | Nausea or viscous slowness |

**Environmental Engineering**: chunks track air, water and soil pollution (mild/moderate/severe at 1,000 / 4,000 / 12,000), decaying and spreading every 400 ticks by wind and connected water—slowing crops, reducing animal breeding, halting water pumps at moderate water pollution (with murky tinting) and weakening players in severe air pollution. Mitigate with **Flue Gas Scrubbers** (3×3×5), **Water Treatment Plants** (5×3×3), **Tailings Ponds** (5×5×2, capacity 4,096, settles 12/min), **Environment Monitors**, trees and **Soil Conditioner**.

![Active facilities at night](img/effects_night.png)

## 8 World Generation

- **Ore Deposits**: concentrated multi-chunk Overworld veins—sphalerite, bauxite (shallow), fluorite (deep rare), rock salt (arid biomes), limestone, chromite (deep), pentlandite (mid-deep), cassiterite, magnetite (mid-deep), hematite (shallow), chalcopyrite, bituminous coal (shallow) and cryolite (small rare veins). Built for prospecting and stationary mining rigs; vanilla iron/copper remain for early game.
- **Grades & Deepslate**: poor/medium/rich grades (0.7 / 1 / 1.5× drops); deepslate variants bump grade by one tier and require an iron pickaxe.
- **Mining Tiers**: stone pickaxe (sphalerite, bauxite, fluorite, rock salt, bituminous coal, cryolite, Nether sulfur); iron pickaxe (magnetite, hematite, cassiterite, chalcopyrite, all deepslate ores); diamond pickaxe (chromite, pentlandite, End sperrylite).
- **Nether & End**: **Nether native sulfur** burns fuel-free in the copper-zinc smelter for 1,000 mB SO₂ (double sulfur concentrate yield); sparse **End sperrylite** refines to Pt, Rh and Ir.
- **Existing Worlds**: new veins generate in new chunks only; oil reservoirs follow the world seed and are located with a Prospector.

## 9 Known Limitations

- No item pipes: solid logistics use conveyors, sorters, robotic arms and logistics funnels (external pipe mods such as Pipez, LaserIO, Integrated Tunnels, XNet, Modular Routers and SFM interoperate cleanly).
- AC grid frequency tracks generator RPM analytically rather than simulating sub-cycle AC waveforms.
- Factory Controllers do not include a black-box auto-scheduler: splitting orders, reserving stock and handling faults belong to player programs (enable the built-in `mi_examples` data pack for complete reference programs).
- Offline cluster simulation (`mi-plc-cli.jar cluster`) transfers scalar signals only and does not simulate world logistics, physical NIC framing or hardware receipts; test physical hardware and HID input on an in-world test bench.
- Extended minerals (ilmenite, rutile, zircon) and advanced metallurgy live in **MI: Physics (MI-P)**; dedicated bulk warehousing belongs to **MI: Storage**. Industrial Continuum Core runs completely standalone.
