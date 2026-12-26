## workshop mi:blast_furnace_controller Zero-Basis Physics & First Plant

Even with zero background in thermodynamics, circuits or mechanics, work through the first three hands-on physics lessons—with real calculations—before building your first steelworks.

### thermo mi:small_boiler_controller Thermodynamics & Fluid Basics

**1. Energy (J), Power (W) and Ticks**

- **Joules (J)** measure total stored energy or work; **Watts (W)** measure rate (`1 W = 1 J/s`, `1 kW = 1,000 W`, `1 MJ = 1,000,000 J`).
- Minecraft runs at 20 ticks/s (0.05 s/tick), so a `1 kW` machine draws `1000 ÷ 20 = 50 J/tick`.
- **Worked example:** how long does a `100 MJ` (`100,000 kJ`) battery module run a `10 kW` motor? `100,000 ÷ 10 = 10,000 s` (~2.78 h). How long does a `500 kJ` LV supercapacitor back up a `2 kW` chunk loader? `500 ÷ 2 = 250 s` (slightly less with self-discharge).

**2. Temperature (°C) ≠ Heat Energy (J)**

- **Temperature** decides *whether* a reaction can proceed (brick furnaces require 1100 °C for iron; blast furnaces need 1200 °C); **heat** decides *how much* mass heats up.
- Higher specific heat (`J/(kg·K)`) and larger shells warm slowly yet hold temperature steadily. Every `2 kJ` lost along a steam pipe condenses `1 mB` of steam back to water—use **insulated steel pipe** on long steam runs.

**3. Pressure (bar) and Pipe Rules**

- Flow scales with pressure drop: `flow = min_pipe_rating × √(ΔP / 1 bar)` (capped at 4×). If a gas receiver's backpressure meets or exceeds source pressure, flow halts completely.
- **Match the pipe:** 10 bar LP steam fits copper (16 bar / 250 °C); 40 bar HP steam from a large boiler bursts copper instantly—use steel (64 bar / 600 °C); 1500 °C molten iron needs refractory-lined pipe (1800 °C / 6 bar); acids/chlorine corrode non-resistant pipe every 8 m³ until it leaks at level 3.
- **Tank stratification:** fluid tanks hold up to 4 fluids layered by density (heavy liquid on bottom, gas on top); lower outlets draw bottom layers and upper outlets draw top layers.

### circuits mi:lv_cable Circuits, Ohm's Law & Line Loss

**1. Voltage (V), Current (A) and Resistance (Ω)**

Picture a cable network as water pipes: **voltage U** is electrical pressure, **current I** is flow rate, **resistance R** is narrowness. Three formulas explain every grid in the mod:

- Ohm's law: `I = U ÷ R`
- Power: `P = U × I` (so `I = P ÷ U`)
- Cable heat loss: `P_loss = I² × R`

**2. Worked calculation: why step up voltage for long spans?**

Transmit **32 kW** across **20 blocks** of copper cable:

- **Plan A (LV 400 V, 0.8 mΩ/block):** `R = 20 × 0.0008 = 0.016 Ω`, `I = 32000 ÷ 400 = 80 A`, heat loss `80² × 0.016 = 102.4 W` (at 200 blocks, > 1 kW wasted plus AC length factor!).
- **Plan B (MV 10,000 V, 0.5 mΩ/block):** `R = 20 × 0.0005 = 0.010 Ω`, `I = 32000 ÷ 10000 = 3.2 A`, heat loss `3.2² × 0.010 = 0.102 W`—**1,000× less waste!**

**3. Why AC and DC never mix directly**

- **AC** reverses at 50/60 Hz, steps cleanly through transformers, drives AC induction motors (pumps, blowers, arms), and crosses zero 100 times/s so ordinary breakers extinguish arcs cleanly.
- **DC** flows steadily for electrolysis (aluminum, chlor-alkali, copper-zinc) and battery charging. With no zero-crossings, ordinary AC breakers cannot clear DC arcs—**always fit DC Breakers** on DC grids, and never short live AC straight to live DC.

### mechanics mi:electric_motor Mechanics, Torque & Stall Math

**1. Rigid Shafts and Torque**

Connected shafts form one rigid body sharing one **RPM**. Angular velocity `ω = 2π × rpm ÷ 60` (`120 rpm ≈ 12.57 rad/s`), giving:

- `P = T × ω`, so `load torque T = P ÷ ω`

**2. Worked calculation: why a ×4 gearbox stalls a jaw crusher**

Plug in real MI numbers:

- **LV Electric Motor:** 10 kW input × 90% = `9,000 W` shaft at `120 rpm` → rated torque `9000 ÷ 12.57 ≈ 716 N·m`, **stall limit ≈ 1,590 N·m** (2× rated).
- **Jaw Crusher:** draws `~400 N·m`.
- **Gearbox (97% efficient):** stepping speed up multiplies input torque by `load × ratio ÷ 0.97`:
  - At **×4**: input needs `400 × 4 ÷ 0.97 = 1,649 N·m > 1,590 N·m` → **INSTANT STALL!**
  - At **×2**: input needs `400 × 2 ÷ 0.97 = 825 N·m < 1,590 N·m` → **RUNS AT FULL 240 RPM!**
- If torque stays below stall yet total power exceeds 9 kW, the shaft slows smoothly to `ω = P ÷ T`.

### mass_balance mi:blast_furnace_controller Mass Balance & Closed Loops

Real factories obey mass and energy conservation—nothing appears from thin air:

- **Iron yield progression:** vanilla furnace gives `1 ingot/raw iron`; hand crushing averages `1.5 ingots`; jaw crusher (`1 → 2` crushed) + reagent flotation (`2 → 2.5` concentrate) + blast furnace yields **`2.5 ingots` per raw iron** (+150% over vanilla!).
- **Closing heat and byproduct loops:** burn blast furnace gas in a hot blast stove to cut coke by 25% and boost speed by 50%, send surplus gas to boilers, grind slag into cement, pipe smelter SO₂ into a sulfuric acid plant, and settle tailings to reclaim clean water. Engineering rule: **there is no waste—only an unconnected downstream line.**

### checklist mi:hand_crusher Site Scouting & Early Ores

Gather four basics first: coal, vanilla iron ore, riverbed clay and flat ground. Brick furnaces take lots of clay, and coke oven bricks take bricks and sand.

**Craft a Prospector early.** Once you have your first iron, scout Overworld ore veins and oil reservoirs. Deposits spawn in large concentrated clusters—note coordinates for magnetite, hematite, cassiterite, chalcopyrite, sphalerite, limestone and oil before mining heavily.

- Keep 3 crushed copper and 1 crushed tin ready so your brick furnace can smelt 4 bronze ingots right away.
- Limestone is both blast furnace flux and slag cement feedstock—bring home a couple of stacks.
- Bauxite spawns shallow and bituminous coal yields extra coke per batch; mark both when found.

### brick_coke mi:brick_furnace_controller Brick Furnace & Coke Pitfalls

Two mistakes account for almost every stalled **Brick Furnace** (3×3×3): putting fuel coal in the material input slot instead of the fuel slot, or letting a single-metal recipe grab copper before tin finishes loading.

1. Load fuel coal first and watch temperature climb past 1100 °C.
2. For bronze, turn the furnace off, load 3 crushed copper + 1 crushed tin, lock the bronze recipe in the screen, then turn it on.
3. Without item ports, insert and collect everything on the Internal page.

On your **Coke Oven** (3×1×5 head + 1–2 sections), preheat with 4 coal until temperature passes 1000 °C, and always attach two separate fluid outputs for coal tar and coke oven gas—otherwise batch two immediately blocks on output full. Store coal tar for electrodes and anodes, and dry-distill logs for charcoal plus pine oil (early flotation reagent).

### blast_steel mi:blast_furnace_controller Blast Furnace & First Steel

After forming the **Blast Furnace** (5×5×11), run your first batch without hot blast: load 8 raw iron, 4 coke, 2 limestone plus heating coke. Above 1200 °C verify all three exits flow cleanly—molten pig iron into refractory-lined pipe or a tank, slag out an item port, and blast furnace gas to storage or your stove.

Next build a **Hot Blast Stove** (3×3×7) to burn blast furnace gas into 1000 °C hot blast, cutting blast time from 10 s to 6.7 s and coke from 4 to 3.

**Converter** (5×5×6) & Casting Line:

- Place an LV air blower flush against a dedicated converter fluid input and wait for 4,000 mB compressed air.
- Chain only a **Continuous Caster** (3×3×4) and **Flying Shear** (3×3×4) (output link flush against input link) for your first 9 steel ingots.
- Pipe cooling water into its own dedicated fluid input; mixed fluids in that port stall casting.

### power_start mi:small_boiler_controller First Steam & LV Grid

Build a **Small Coal Boiler** (3×3×5), supply water and fuel, and warm up for ~30 s to get 10 bar low-pressure steam. Pipe it via copper pipe into a **Small Steam Engine** (3×2×3) to drive a **Jaw Crusher** (3×3×4) over shafts.

When moving to electricity, run a modular **Steam Turbine Generator** (3×1×3 head + 1–8 rotor stages) over MV cable into a **Substation** (3×3×4) for LV output:

- Each LV feeder caps at 32 kW; fit a breaker right after the output.
- Upgrading to a **Large Coal Boiler** (5×5×9) raises steam to 40 bar—replace every copper pipe with steel pipe first or it will burst.
- Electrolysis, aluminum potlines and copper-zinc plants need DC power, not direct AC.

### next_books minecraft:book Zero-to-Expert 7-Book Roadmap

All seven guides form one continuous curriculum from first ore to bare-metal systems engineering:

- **Hardware & Process Engineering:** craft the blue **Senior Engineer’s Guide** (book + flint) for 55 3D layouts, HV/HVDC grid math, AC sync control, MI-P metallurgy & service parts, and all 10 R&D labs (including signal integrity).
- **Digital Logic & Control:** craft the red **PLC Fundamentals** (book + redstone) for binary/hex/Boolean math, deterministic scan cycles, PID tuning, LD/FBD/SFC/ST and F8 debugging.
- **Systems & OS Architecture:** craft the purple **PLC Advanced Control** (book + redstone + repeater) for two-phase inventory commits, 64-PLC rooms, reliable NIC protocols, SPI/HID, GBR888 displays, 4 KiB MMU paging, DMA+IOMMU and RAM chainloaders.
- **Embedded C & Dual Assembly:** combine book + redstone with copper, iron or gold ingots for full zero-to-expert textbooks on **MI-C**, **MI-CISC** and **MI-RISC**.
