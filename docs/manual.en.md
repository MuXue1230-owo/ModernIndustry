# Modern Industry (MI Core) Player Manual

Start with a hand crusher and brick furnace, then build power, metallurgy, petrochemical and automation lines. See the [Facility Reference](manual-reference.en.md) for dimensions, ports and recipes, or the [production ratios](balance.md) for line sizing (Chinese).

With Patchouli installed, each player receives a green **Modern Industry Starter Guide** on first joining the world. Combine a book with a stick for a spare, with flint for the blue **Engineer’s Manual**, or with redstone dust for the purple **PLC Design Manual**. The blue book includes projectable layouts. The purple one covers languages, assembly and device interfaces.

MI facilities are all multiblock structures: throughput, energy use and purity come from the structure itself, not from a progress bar inside one block. Facilities only provide capabilities and rules; how lines are laid out, how materials move and when machines start and stop is up to you.

## 1 Building Multiblocks

1. Lay out the casing to the size given in the [Facility Reference](manual-reference.en.md) and put the controller in the middle of the front face (facing outwards).
2. Replace casing cells with the ports you need: item input / output, fluid input / output, LV / MV energy, shaft. Ports only go where the structure allows them, and each type has a minimum and maximum count. Item and fluid ports are optional: every facility has a small internal storage (9 input and 9 output item slots, plus 3 output tanks on facilities with no fluid ports), so it forms without them, but items in that storage can only be moved by hand in the screen, and fluids and gases cannot get in or out at all without ports (the facility stops once its internal output tanks are full). Add ports to automate or to handle fluids.
3. Once every block is in place the structure forms by itself. You can also right-click any block of the structure with a wrench (controller, casing or port) to check and form it right away; if it does not form, chat lists the first wrong cell and why. While a structure is not formed, right-clicking the controller with an empty hand opens no screen and only reports what is missing. Blocks with their own wrench action, such as breakers, gearboxes and valves, keep that action; click another block to form. Sneak-right-clicking the controller with a wrench rotates it.
4. Ports open only after forming. Output ports push products into an adjacent container, pipe, conveyor or another facility's input port automatically; when they are full, products go into the internal storage. The internal storage never pushes out on its own; breaking the controller drops its items and loses its fluids.

Modular structures (coke oven, flotation, electrolysis plant, alumina refinery, aluminum smelter, distillation column, assembly line, fluid tank, steam turbine) are made of "head + some sections + tail". The number of sections sets the throughput; the maximum is in the reference.

**Module slots**: some structures leave gaps that only work with a matching module block. The acid plant needs a catalyst bed; the machining center's 4 stations take a lathe / milling machine / drill press / grinder, and a recipe needs every machine for the operations it lists; the chemical reactor's 2 slots take an agitator / heating jacket / cooling coil / catalyst bed, and what you install decides which reactions it can run.

### Screens & Status

**Screen**: right-click any block of a formed structure with an empty hand to open the facility screen (sneak-right-click a port to open the port screen). The two 3×3 grids on the left and right are the items in the input and output ports; you can take and place items directly, and Shift-click sends items to the input port. With several input / output ports, use the arrows under the grid to switch; the last page, labeled "Internal", is the facility's own storage. The middle shows the progress arrow and the on / off button; the right sidebar shows each fluid port's level (hover for temperature and pressure), energy port storage and speed, and the facility's data points. An unformed structure lists the wrong cells. Sneak-right-clicking the controller still reports the status in chat. Ports, valves, electric motors, gearboxes, assembly benches, robotic arms, sorters, sensors and basic controllers also open a screen with an empty-hand right-click: valves can be opened or closed and relabeled, robotic arms and sorters set their filter from a button while you hold the item, and basic controllers are programmed and saved right in the screen.

**Jade and JEI** (optional): with Jade, looking at a facility or device shows its status, progress, levels and energy, and looking at any block of a formed structure shows which facility it belongs to and that facility's status. With JEI, every process has a recipe page (time, energy, temperature and required modules), and the "Multiblock Structure" page shows the build layout layer by layer with the material counts; look up the uses of the wrench to find them.

With Ponder or Create installed, hold W over a facility controller to watch it being built layer by layer. For an in-world projection, open Facility Trials in the blue Engineer’s Manual. Its crafting recipe takes a book and flint.

**Status**: the indicator light and text at the top of the screen show the status and reason code (no input, output full, no power, too cold, low pressure, missing module, worn out…). Facilities with no work go to sleep and wake up when material arrives at a port, so idle facilities cost almost no server time.

### Service & Spares

**Wear parts and maintenance ports**: jaw plates, blast furnace lining, EAF carbon electrodes, machining tools, drawing dies, rolls, turbine blades and catalyst beds wear out with use and stop the facility when worn through. You can still right-click the controller holding a replacement to swap manually; for unattended replacement, fit a **maintenance port** in a port slot (at most 1 per structure), feed matching spares into its 4 spare slots with a robotic arm or conveyor, and pull scrap from its 2 scrap slots (worn jaw plates, tools, dies, rolls and turbine blades can be remelted in the electric arc furnace). Spares placed in an item input port are never used for maintenance. Trigger automatic swaps from a PLC (`<dev>.<part>.replace := 1`), basic controller (`REPLACE <dev> <part>`), or factory controller (`CALL("mi:maintain", <dev>, <part>)`), monitoring `<dev>.maint` (0 idle / 1 swapping / 2 missing spares / 3 rejected by safety condition) and `<dev>.<part>.spares`. Machining tools, drawing dies and catalyst beds hot-swap in 2–5 s without stopping; jaw plates, electrodes, furnace lining, rolls, turbine blades and windings require the facility to be stopped and safe (e.g. blast furnace below 600 °C, turbines below 300 rpm), entering maintenance mode until done. Writing `<stand>.roll := 1/2/3` on a rolling stand swaps roll profiles via the maintenance port while returning the old roll with its remaining durability intact.

### Blueprints & Builders

**Engineering blueprint**: right-click a controller holding an engineering blueprint (8 paper + 1 lapis) to project the whole structure. Missing cells show a small ghost block with a cyan frame, wrong cells a red frame; aim at one and the action bar says "Place here: Refractory Bricks" or "Wrong block: should be Refractory Bricks, found Stone". Right-click the air to step through layers (all → bottom → … → top), sneak-right-click the air to turn the projection off. Modular structures project at their minimum length.

**Auto builder**: put it against a controller, put a chest of blocks against it and give it LV power. It fills the structure bottom-up, one block every 5 ticks (1 kJ each), and the structure forms by itself once complete. It only places into empty cells and never breaks wrong blocks; cells it has no block for are skipped for now.

### Copy a Production Line

Sneak and right-click two opposite corners with a Factory Blueprint. The survey includes the corners and skips air. Each side can be up to 64 blocks, with a total volume of 32,768 cells and up to 2,048 blocks. It records the layout and settings. Contents, fluids, power, wear, chips and drain permissions stay at the original site.

Put a single chest or barrel directly below a Factory Builder and supply ordinary, unmodified blocks. Right-click the builder with the blueprint, then open it with an empty hand. Construction starts one block south and extends east, south and up. In **Layout**, rotate or mirror the plan and press Enter to save a prefix for labels and bindings. Preview the site while holding the blueprint. **Parts** shows shortages in red. Supply all blocks before starting. Matching blocks stay untouched. Clear obstacles or refill the chest to resume. Cancelling leaves placed blocks in the world.

The default builds empty PLC chassis. **Fit PLC** takes one CPU, one RAM module and one blank ROM per program in chest order. Successful builds stay stopped. If a library is missing or flashing fails, the builder returns the parts and keeps the source pending. A controller without source carries only its ROM requirements. Form machines with a wrench, then check the bindings, permissions and hardware before starting.

### Cleanrooms & Rolling

**Cleanroom**: wall a fully closed room in clean wall panels and clean glass (floor and ceiling included; use iron doors or iron trapdoors, open ones count as leaks), set a **cleanroom controller** into the wall (placed from outside, facing in) and HEPA filters into the ceiling or walls. The controller scans the room from the cell in front of it (at most 32768 blocks inside, at most 64 per side). Once sealed and powered (5 W per cubic metre, at least 100 W) it purges for 30 seconds, after which every facility inside gets cleanliness + filters × 128 ÷ room volume (at most +4) on top of its own filters. Breaking a wall or opening a door loses the bonus at the next scan (within 5 seconds). Right-click the controller for volume, filter count and current bonus.

**Hot rolling line order** — Start with a caster, then add up to six rolling stands, one flying shear and one coiler in that order. If the caster reports an invalid line, follow the link ports downstream and check the number and position of each station.

### Chunk Loading & Admin

**Keeping chunks loaded**: the **industrial chunk loader** draws LV 2 kW and keeps the surrounding 3×3 chunks loaded while powered, so key lines keep running when you leave; it lets go 2 seconds after losing power.

**Server administration**: `/mi profile [count]` lists the structures whose logic takes longest on average (position, average and longest microseconds), and `/mi profile reset` clears the figures. Blocks removed by a mod update turn into a **legacy placeholder**: right-click to see what it was, break it to get back the items stored inside. Controller and structure index saves migrate automatically by data version.

## 2 Getting Started (from day one to your first steel)

Start small. Crush ore by hand, smelt iron and replace the crank with a powered crusher. Finish by making nine steel ingots with a converter, caster and flying shear.

Find each facility by name in the Engineer’s Manual and open its 3D projection. Follow the layout and right-click the controller with a wrench. If it reports a missing or misaligned block, correct the indicated position and try again.

### Step 1: Hand Crusher

Craft a hand crusher from vanilla materials. Bring food, as cranking costs hunger. Right-click with the ore to load it and with an empty hand to crank.

Start with one raw iron. Clear the space above the crusher and crank eight times with an empty hand. Pick up the crushed iron before loading another piece. One drop is a success. A second is a bonus. Save three crushed copper and one crushed tin for bronze.

Raw iron gives one ingot when smelted directly and averages 1.5 after crushing. Try raw copper, sphalerite, bauxite, cassiterite, magnetite, hematite or chalcopyrite next. Cobblestone also crushes into gravel, then sand.

### Step 2: Brick Furnace

Build a 3×3×3 brick furnace. Center the controller on the front. Add two item ports or use internal storage. Heat with coal or charcoal. Above 1100 °C one crushed iron takes about 10 seconds to smelt.

Put coal in the fuel slot and verify that the temperature rises. Load just one crushed iron and start timing at 1100 °C. After collecting the iron, load copper and tin together in a three-to-one ratio. Expect four bronze ingots. If single-metal ingots appear, stop, prepare both inputs and select the bronze recipe explicitly.

The goal here is a stock of iron and bronze ingots: the coke oven and blast furnace need a lot of casings and ports.

### Step 3: Coke Oven

Make coke oven bricks from vanilla materials and build a coke oven. It turns coal into coke with coal tar and coke oven gas on the side, and dry-distills logs into charcoal and pine oil. It's modular, and more sections mean faster coking; one or two sections are enough to start.

Prepare eight coal for the batch and separate coal for heating. Leave an outlet each for tar and gas. At 1000 °C expect six coke, 250 mB of tar and 600 mB of coke oven gas. If the next batch stalls, check byproduct space before adding more coal.

The blast furnace burns nothing but coke, so start the coke oven first and keep it running to build up a stock.

### Step 4: Blast Furnace and Hot Blast Stove

The blast furnace is 5×5×11 and built from fire bricks. Iron concentrate or raw iron, coke and limestone go into the item inputs; molten pig iron, slag and blast furnace gas come out. Take the pig iron out through a fluid output into a tank or the next facility; the slag makes slag cement.

Start without hot blast. Load eight raw iron, four coke and two limestone. Reserve more coke for heating. At 1200 °C check that molten pig iron reaches the receiving port. Make sure slag and gas also have somewhere to go. Collect gas before starting the hot blast stove.

Build a hot blast stove beside it and pipe the blast furnace gas in; it burns the gas and blows hot air back into the furnace, so the same charge runs half again as fast and uses one less coke. The refractory lining wears out; watch its life in Jade or the controller screen and keep bricks ready.

### Step 5: First Power

Build a small coal boiler. It burns coal, charcoal or spare blast furnace gas and makes 10 bar low-pressure steam, which copper pipe can carry. Pipe the steam into a small steam engine; its shaft port gives up to 20 kW of mechanical power, plenty for a jaw crusher to crush ore on its own. If there's running water nearby, a water wheel is power with no fuel at all.

Raise steam first. Couple the engine and jaw crusher shaft ports on one shaft. Feed one raw iron. Check the crushed ore output as well as the speed reading. If adding a second machine stops the whole shaft, disconnect that load and check available torque.

With automatic crushing you can add a grinding and flotation plant to turn crushed ore into concentrate, which yields more ingots than smelting crushed ore. The steam hammer becomes useful now too: it hammers ingots into plates with low-pressure steam, no power or shaft needed.

### Step 6: Electricity

The steam turbine generator turns boiler steam into MV power. Run MV cable to a substation, step down to LV, and run LV cable to your facilities. An LV circuit carries up to 32 kW and MV up to 1 MW; split heavy loads across circuits and put a breaker on each to guard against overload.

Test one low-voltage load. Place an air blower directly against a dedicated converter fluid inlet and supply LV. Rising compressed air in the port proves that electricity reached the load. If only the turbine is turning, trace the MV output, substation input and LV output in order.

Low-pressure steam from the small boiler is enough to get the turbine generator started. As your demand grows, move to a large coal boiler with 40 bar high-pressure steam, and remember that high-pressure steam needs steel pipe.

### Step 7: First Steel

For the first line connect just the caster and flying shear. Feed 1,296 mB of pig iron at 1200 °C or hotter and 4,000 mB of compressed air to separate converter inlets. Make room for steel slag. Collect 1,296 mB of molten steel.

Give the caster a separate cooling water supply. Each ingot takes 144 mB of molten steel and 50 mB of water. Prepare 450 mB of water, watch the shear deliver the first ingot and count to nine. If the line reports no water, check the inlet for another fluid.

Add rolling when you need plates. Put a flat-roll stand between caster and shear. A forge press or steam hammer can also form plates from ingots. A drawing bench makes rods and wire.

### Step 8: Parts and Assembly

With steel plate and rod, a machining center fitted with lathe, mill, drill and grinder modules makes gears, shafts, bearings, bolts and turbine blades; lathes and mills need tools that have been quenched and tempered in the heat treatment furnace. The assembly station puts parts and electronics together into electric motors, centrifugal pumps and control boards.

Test machining with bolts. Install the lathe and drill, check tooling and supply one steel rod. A powered batch should give eight bolts. If no recipe matches, check the modules and tools. Work backwards from the assembly recipe to prepare each station next.

By now you have a small factory that runs on its own. From here, follow the Tech Path into nonferrous metallurgy (copper-zinc smelting, acid, electrolysis, aluminum) and petrochemicals (oil pump, petrochemical plant, chemical reactor), and check the milestones to see how far you've come.

## 3 Tech Path

| Stage | Main facilities | Products |
|---|---|---|
| T0 | Hand crusher, brick furnace, coke oven | Ingots, coke |
| T1 iron & copper | Blast furnace, hot stove, small boiler, steam turbine generator, substation, jaw crusher, flotation plant | Pig iron, power, concentrate |
| T2 steel | Converter, electric arc furnace, casting and rolling line | Steel ingot / plate / rod / wire / pipe |
| Non-ferrous | Copper-zinc plant, acid plant, electrolysis plant, alumina refinery, aluminum smelter | Copper anodes, sulfuric acid, high-purity copper / zinc, chlor-alkali, alumina, aluminum |
| Machining & assembly | Machining center, assembly bench, assembly stations (modular assembly line) | Gears, shafts, bearings, blades, bolts, motor assemblies, pump assemblies, control boards |
| Petrochemicals | Oil pump, petrochemical plant, chemical reactor | Fuel oil, ethylene, polyethylene, flotation reagent, titanium tetrachloride |
| T3 | Direct reduction furnace, HV substation | Sponge iron, stainless steel, alloy steel, synthetic rubber, natural gas |
| T4 electronics & storage | Crystal puller, wafer fab, battery bank, programmable controller | Electronic-grade silicon, integrated circuits, advanced control boards, PLC control |
| T5 advanced manufacturing | Gas turbine, heat recovery boiler, precision casting furnace, flow battery, EHV substation | Superalloy blades, superconducting wire, combined-cycle power |
| T6 factory information | Factory controller, telemetry board | Orders, scheduling programs (written by you) |

Industrial facilities are not just faster: 1 raw ore through crushing, flotation and the blast furnace gives about 2.5 iron ingots; copper and zinc through "smelting + electrolysis" give 1.25 ingots of high purity; recycled aluminum (scrap into the electric arc furnace) takes only 5.5% of the energy of primary aluminum.

### Non-ferrous Metallurgy

- **Copper-Zinc Plant** (modular; the head is a 5×3×4 coal-fired smelter and each section is an electrolytic cell, 1–8 sections): one plant takes concentrate straight to high-purity copper / zinc.
  - Smelter: copper concentrate + quartz sand + coal → blister copper anode + slag + sulfur dioxide; zinc concentrate roasts into calcine; pyrite concentrate roasts into sulfur dioxide.
  - Anodes and calcine stay in the plant's internal bins (64 of each); slag goes to the output.
  - A **catalyst bed** in the slot on the head's back wall makes it an acid plant: sulfur dioxide + compressed air from the input port → sulfuric acid, into the internal acid tank; past 1000 mB the excess is output. Without the catalyst bed, sulfur dioxide leaves through the fluid output port.
  - Each cell runs its own batch: anode → high-purity copper ingot; zinc calcine + sulfuric acid → high-purity zinc ingot. Internal stock is used first, then the input ports.
  - When a bin or the gas holder is full the smelter stops and reports "internal bin or gas holder full".
- **Acid Plant** (3×3×5, catalyst bed in the middle) and **Electrolysis Plant** (modular, 1–8 cells): standalone facilities for outside sulfur dioxide and anodes, and for chlor-alkali electrolysis (brine → caustic soda + chlorine + hydrogen).
- **Alumina Refinery** (modular, 1–4 digesters): bauxite concentrate + caustic soda + steam **above 10 bar** → alumina + red mud.
- **Aluminum Smelter** (modular, 2–16 pots): electrically heated to about 960 °C; alumina + carbon anode + molten cryolite → liquid aluminum. 8 pots need 480 kW and take exactly the output of a 4-section alumina refinery.
- **Alloys by charge ratio** (electric arc furnace): brass and bronze have no fixed recipe. When the electric arc furnace has no other recipe to run, it takes copper, zinc and tin ingots (or dusts) and off-spec alloy ingots from its input ports as charge, 9 items per heat, split by the **stock ratio** of each charge in the input ports, and judges the actual composition: brass needs 60–70% copper and 30–40% zinc (for example 6 copper + 3 zinc), bronze needs 85–92% copper and 8–15% tin (for example 8 copper + 1 tin). On spec it pours 1296 mB of molten alloy (300 kW, 20 s). A ratio outside every range gives 9 **off-spec alloy ingots** whose tooltip shows the composition; they can only be remelted: charge them again with the missing metal and a corrected ratio makes on-spec alloy. A single metal never starts a heat. So the feed has to be metered: sorters, rate limits or a controller feeding in proportion. The ranges live in the data pack `data/<namespace>/mi/alloy/*.json` and modpacks can change them.

### Machining and Assembly

- **Machining Center** (5×5×4, 4 station slots): mills gears from steel plate, turns and grinds steel rod into finished shafts or steel balls, turns and grinds steel pipe + steel balls into bearings, mills and grinds steel plate into turbine blades, and turns and drills steel rod into bolts. With **cutting fluid** in a fluid input port it uses 50 mB per piece and tools last twice as long; mix it in a chemical reactor (agitator) from 100 mB heavy oil + 900 mB water.
  - Each machine tool is a station that holds one part at a time. Parts move between machines in operation order: after turning they go to the grinder, and if the grinder is busy they wait on the transfer rack.
  - So the lathe and grinder work on different parts at once; adding one more machine at the bottleneck operation nearly doubles throughput.
  - Each machine at work draws 6 kW, and machining yields 20% chips (steel scrap, back to the electric arc furnace). Tools are replaced with a high-speed steel tool every 500 parts.
- **Assembly Bench**: no power; 9 part slots + 1 product slot. It starts by itself once the base part and all parts are in, 20 s per operation. Right-click holding an item to insert it, right-click with an empty hand to take the product, and sneak-right-click with an empty hand to get the parts back. Funnels, robotic arms and conveyors can feed it and take from it.
- An **assembly line** is built from individual **assembly stations** (3×3×3); you decide how many and in what order:
  - The slot in the middle of a station takes one tool: assembly robot (fastening), welding unit (welding) or inspection bench (inspection).
  - Stations pass work pieces through link ports: one station's output link touches the next station's input link. A station without an input link is the head of the line and takes base parts from its own input port.
  - When a work piece reaches a station whose tool matches its next operation, the station takes that operation's parts from its own input port, does it (4 s) and passes it on. Each station does one operation per piece; a full line outputs one piece every 4 s.
  - A finished work piece leaves at a station with an item output port; if it reaches the end of the line unfinished it stops there and reports "assembly line is missing a station". Each working station draws 4 kW.
- Assembly recipes:
  - Electric motor assembly = motor housing → copper coil ×2 → finished shaft → bearing ×2 → bolt ×4 (all fastening).
  - Centrifugal pump assembly = pump casing → steel gear → finished shaft → electric motor assembly → bolt ×4 (all fastening).
  - Control board = copper-clad board → weld electronic component ×4 → weld copper wire ×2 → inspection. Copper-clad board is made in the chemical reactor (polyethylene + copper plate + sulfuric acid etch); electronic components are crafted at a crafting table. Control boards go into energy meters.
  - All-fastening recipes can also be made at the assembly bench; recipes with welding or inspection need the assembly line.

### Petrochemicals

- **Finding oil**: right-click with the prospector to see the nearest underground oil reservoir within 8 chunks and its remaining amount. Reservoirs are only in the Overworld; about half of all 4×4-chunk areas have one, holding 0.5–5 million mB.
- **Oil Pump** (3×3×5): build it in the reservoir's chunk; 8 kW (mechanical or LV) → 50 mB/s crude oil. After 90% is extracted output drops to 10%; it never runs dry.
- **Petrochemical Plant** (modular; the 3×3×3 fire-brick head is the atmospheric furnace and cracking furnace, each section is one tray, and each tray can open one side-draw outlet):
  - Distillation: with the atmospheric furnace above 350 °C, every 10 s 1000 mB crude → naphtha 300 + diesel 250 + fuel oil 200 + heavy oil 150 + refinery gas 100. **With fewer than 5 trays** it can only split light mixed oil and heavy oil. 2 oil pumps keep one plant fully fed.
  - Naphtha and light mixed oil go into the internal feed tank (4000 mB, output once full); once a batch is ready it is cracked: feed + steam from the input port → ethylene at 12 bar + propylene + fuel gas. Diesel, fuel oil and heavy oil are output.
  - Refinery gas and fuel gas go into the internal fuel gas tank; both furnaces burn their own gas first, then fuel oil and coal from the input ports.
  - **Cracking yield depends on the tube temperature** (the average furnace temperature over each batch): no cracking below 780 °C; recipes list the yield at 850 °C; ethylene peaks around 875 °C (about ×1.06); colder means less ethylene and more propylene; above 900 °C it over-cracks and both ethylene and propylene turn into fuel gas.
  - The cracking furnace holds 865 °C by itself. A basic controller can take over the fuel valve with `VALVE`; the opening sets the furnace temperature (16% ≈ 820 °C), and reading this facility's value gives the tube temperature.
  - **Polymerization**: with polymerization catalyst in an input port, cracked ethylene stays in the plant and every 1000 mB is polymerized into 8 polyethylene (90% of the catalyst recovered), output through an item output port or the internal storage. Without catalyst, ethylene is output as usual.
- **Chemical Reactor** (3×3×4, 2 module slots). Its relief valve is set to 20 bar: if feed pressure goes above that it vents the over-pressure fluid at 200 mB/s, takes no feed and reports "feed over pressure, relief valve venting".
  - Agitator + cooling coil, ethylene at ≥ 10 bar: ethylene + polymerization catalyst → 8 polyethylene pellets (90% of the catalyst recovered).
  - Heating jacket: vanadium-titanium slag + chlorine → titanium tetrachloride + vanadium pentoxide.
  - Agitator: titanium tetrachloride + aluminum powder → polymerization catalyst; diesel + sulfuric acid → flotation reagent; polyethylene + copper plate + sulfuric acid → copper-clad board.

### T3

- **Natural gas**: add a second fluid output port to the oil pump to collect associated natural gas (40% of the crude; if there is nowhere for it to go it is flared, and crude is not held up). Both boilers can burn it.
- Build the 3×3×6 **Direct Reduction Furnace** from fire bricks. Four iron concentrate give three sponge iron. Gas uses 500 mB at 30 kW and needs space for 250 mB of exhaust. Hydrogen uses 1,000 mB at 40 kW, beyond a single 32 kW LV circuit. Save nine sponge iron for 1,296 mB of steel in an arc furnace.
- **Chromium and nickel**: new deposits of chromite (deep), pentlandite (mid-deep), cassiterite, magnetite (mid-deep), hematite (shallow), chalcopyrite, bituminous coal (shallow) and cryolite (small rare veins). Crushed chromite goes into the electric arc furnace with coke to make high-carbon ferrochrome; nickel ore is floated (copper concentrate as a byproduct) and electrowon into high-purity nickel ingots in the electrolysis plant.
- **Stainless and alloy steel**: electric arc furnace: 6 steel ingots + 2 ferrochrome + 1 nickel ingot → molten stainless steel; 8 steel ingots + 1 ferrochrome → molten alloy steel. Both go through the casting and rolling line into ingots, plates, rods and pipes, and scrap can be remelted; the machining center can mill stainless and alloy steel gears.
- **Stainless steel pipe**: ≤ 800 °C, 100 bar, 1500 mB/s, resists acid and alkali corrosion.
- **Synthetic rubber**: the chemical reactor (heating jacket) cracks naphtha + low-pressure steam into butadiene; butadiene polymerizes into synthetic rubber in the chemical reactor (agitator + cooling).
- **HV grid**: HV ACSR cable (0.2 mΩ per block), HV energy port, HV circuit breaker; the HV substation is 3×3×5, HV ↔ MV, 20 MW, 98.5% efficient, and its module slots take breakers and meters like the ordinary substation.

### Materials & Metallurgy Additions

- **New minerals**: cassiterite (tin), magnetite and hematite (iron), chalcopyrite (copper), bituminous coal and cryolite, each with its own deposits (cryolite veins are small and rare). Cassiterite, magnetite, hematite and chalcopyrite crush into the matching crushed ore in the hand crusher and jaw crusher, then follow the same route as vanilla ore. Bituminous coal cokes 8 → 7 coke (ordinary coal gives 6) and also crafts into coal. Natural cryolite stands in for the cryolite made from fluorite.
- **T0 tin and bronze**: the brick furnace smelts crushed tin ore into tin ingots; 3 crushed copper ore + 1 crushed tin ore melt straight into 4 bronze ingots.
- **Pit drainage**　A regular pump preserves its water source in supply mode. To drain a pit, select drain mode, choose the intake face and arm the pump on site. Put it next to the fluid input of a formed tank with room for 1,000 mB. At full speed it takes 20 ticks and 4,000 J to remove an isolated source. Block incoming water first. Waterlogged blocks and infinite sources stay in place.
- **Seawater pump**: like the water pump (next to a water source, LV power) but only works in ocean and beach biomes, and pumps seawater. A chemical reactor (heating jacket) concentrates 2000 mB seawater into 500 mB brine for chlor-alkali electrolysis. A running seawater pump slowly builds up biofouling: after about three in-game days of pumping it is fully fouled and pumps half as much (shown in the GUI and as the PLC field `FOULING` in percent). Right-click it with a brush to scrape it clean (counts as maintenance), or right-click it with a prismarine intake screen to fit one, after which it no longer fouls (PLC field `SCREEN`); the screen drops when the pump is broken.
- **Seawater Intake** (environmental engineering): 3×3×3, with a back wall of 9 prismarine intake screens (4 bronze plates + 4 prismarine shards + 1 prismarine crystals → 4 screens; prismarine stands in for an anti-biofouling material) sitting in the sea. Each screen touching a water source gives 500 mB/s seawater at 3 J/mB (the seawater pump uses 4 J/mB), so 4500 mB/s and 13.5 kW with all 9 submerged. Ocean and beach biomes only; stops once the chunk's water pollution reaches moderate. The `wet_screens` data point counts submerged screens. Controller: 8 screens around 1 seawater pump and 1 redstone.
- **Heat treatment furnace** (3×3×3 refractory brick, electrically heated to 880 °C): heat treats HSS and carbon tool steel tools, jaw plates, drawing dies and all three rolls at 820–950 °C, changing their hardness grade and wear life. What you feed decides the treatment: water quench plus temper (20 s, hardness grade +2, life ×1.5, rolls go from 2000 to 3000 billets); brine quench without tempering (10 s, hardness grade +3, brittle, life ×1.25); or packing in 2 sand for a slow furnace anneal (30 s, hardness grade −1, life ×0.8, undoing an earlier treatment). The tooltip shows a part's treatment. Lathes, mills and other machine tools need quenched and tempered tools.
- **Forge press** (3×3×3, shaft): forges 1 ingot into 1 plate without a rolling line; 2 steel rods + 4 steel plates into a forged steel turbine rotor. The crafting-table rotor (4 iron ingots + 1 iron block) is an iron turbine rotor: steam turbines only, weaker and slower, so each stage's steam flow drops with the share of iron rotors, down to half with all iron; gas turbines take forged steel rotors only.
- **Drawing bench** (5×3×2, shaft): draws 1 ingot into 1 rod and 1 rod into 2 wires. The drawing die is replaced every 800 pieces (dies can be heat treated too).
- **Scrap recycling**: scrapped minecarts, cauldrons, hoppers, buckets, iron bars and machine casings shred into mixed scrap in the jaw crusher. A flotation plant with a magnetic separator sorts 4 mixed scrap into 2 iron scrap + 1 steel scrap + 1 nonferrous scrap; with the new **eddy current separator module**, 4 nonferrous scrap give copper and aluminum scrap, 50% zinc and brass scrap and 25% plastic (polyethylene). Every scrap remelts in the electric arc furnace.
- **Zinc recovery**: melting iron, steel or pig iron scrap in the arc furnace gives arc furnace dust 50% of the time (the zinc from galvanizing). A chemical reactor (heating jacket) turns 4 dust + 250 mB sulfuric acid into 2 zinc dust.
- **Plastic pyrolysis**: a chemical reactor (heating jacket) cracks 4 polyethylene into 400 mB naphtha + 300 mB fuel gas.
- **Byproducts back into use**:
  - Slag grinds into slag powder in the jaw crusher; the brick furnace (1100 °C or hotter) burns 2 slag powder + 1 limestone (or 2 ash) into 4 slag cement.
  - 1 cement + 4 sand + 4 gravel craft 8 light gray concrete powder with no dye; 8 light gray powder + 1 dye recolor it.
  - Jaw crusher: 1 steel slag → 3 bone meal (Thomas phosphate); 1 tailings → 1 sand + 50% gravel.
  - Brick furnace: 4 red mud + 1 clay ball → 2 bricks (block); 4 quartz sand → 6 glass.
  - Propylene polymerizes like ethylene into polypropylene pellets (8 per 1000 mB); the drawing bench draws 1 pellet into 4 string.
  - Copper smelter: 2 galena concentrate + 1 coke → 2 lead ingots + sulfur dioxide. Lead ingots are tagged `c:ingots/lead`; lead-sheathed cable: 6 lead + 3 copper → 16 LV cable; lead-acid battery: 4 lead + 4 steel plates + 1 control board → 1 battery module (nickel gives 2), so a battery bank can be built in T1.
  - Electrolysis plant: 4 gallium slag + 250 mB caustic soda → 1 gallium.
  - Hot-dip galvanizing in the chemical reactor: 2 steel plates + 36 mB molten zinc (or, heated, 8 steel plates + 1 zinc ingot) → galvanized steel plates; 4 galvanized plates + 4 smooth stone → 6 machine casings.
  - Pressure, level and flow sensors now use brass plates for the shell. Bronze plates make bronze bushings (4 plates → 4), which replace the iron block in a gearbox and can stand in for bearings in a motor assembly.
  - Steel vanilla goods: 6 steel rods + 1 stick → 24 rails, 5 steel plates → minecart, 3 steel plates → 2 buckets.

### T4 Electronics & Storage

- **Silicon**: electric arc furnace: 4 quartz sand + 2 coke → 2 metallurgical silicon; chemical reactor (heating jacket): metallurgical silicon + chlorine + hydrogen → trichlorosilane, the trichlorosilane is rectified to electronic grade in the petrochemical plant's distillation tower (5+ tower sections, at least 60 °C; 1000 → 900 mB), and electronic-grade trichlorosilane + hydrogen → electronic-grade polysilicon (Siemens process, some chlorine recovered). Unrefined trichlorosilane is not accepted for polysilicon; the facility reports "purity too low".
- **Crystal Puller**: 3×3×4, 30 kW LV; 4 electronic-grade polysilicon + 1 quartz crucible → 1 electronic-grade monocrystalline silicon boule, 60 s. If the input is not pure enough it reports "input purity too low".
- **Wafer Fab**: a modular clean room; each section has a HEPA filter slot, cleanliness = number of filter units, and each section runs a batch in parallel. Slicing needs cleanliness 2 (1 boule + 1 diamond wire saw → 8 wafers); integrated circuits need cleanliness 4 (wafer + electronic-grade copper + gold bonding wire + photoresist + sulfuric acid → 4 integrated circuits). Crucibles, wire saws and bonding wire carry no purity grade and do not lower "input purity".
- **Electronic-grade copper**: electrolyze high-purity copper ingots once more in the electrolysis plant.
- **Photoresist**: chemical reactor (agitator): naphtha + sulfuric acid.
- **Advanced control board**: assembly line: control board + 2 integrated circuits welded → inspection; used by PLCs and the factory controller.
- **Battery Bank**: modular, each section is a layer of battery modules (100 MJ, 250 kW), 1–16 sections. It charges whenever the energy input port has power and discharges whenever the output port has room, 95% each way; a basic controller reads the state of charge in %.

The wafer fab's cleanliness = the number of HEPA filter units; if a recipe's input purity is not met the facility reports "input purity too low".

- **Vanilla materials in the Core era** (each follows a real industrial practice):
  - Rock wool: arc furnace, 4 basalt + 1 limestone → 8 rock wool (molten basalt spun into fiber is real rock wool). 1 rock wool → 2 insulation. The HV substation, direct reduction furnace and heat recovery boiler controllers need it.
  - Quartz crucible: arc furnace, 4 Nether quartz → 1 fused quartz crucible. The crystal puller uses one per boule (Czochralski crucibles really are single-use).
  - Diamond wire saw: diamonds grind into 4 diamond dust in the jaw crusher; the electrolysis plant plates 4 steel wire + 1 diamond dust + 50 mB sulfuric acid into 4 wire saws (electroplated diamond wire). Wafer slicing uses 1 per batch.
  - Gold bonding wire: drawing bench, 1 gold ingot → 4. Integrated circuits use 1 per batch (chips are wire-bonded to their pins with gold).
  - Platinum-group metals: copper-zinc smelter, 2 sperrylite + 1 coke → platinum-group matte; a chemical reactor (heating jacket) refines it with chlorine into 2 platinum dust, with 25% rhodium dust and 10% iridium dust; the arc furnace melts them into ingots. Platinum ingots draw into platinum wire.
  - Pt-Rh thermocouple: 3 platinum wire + 1 rhodium dust + 1 alumina → 2 (a type B thermocouple, for temperatures above 1300 °C). The gas turbine, precision casting and cubic press controllers need it.
  - Industrial diamond: arc furnace, 4 coke → 2 graphite; 2 iron dust + 1 nickel dust → 3 Fe-Ni catalyst. **Cubic Press** (3×3×3, 2 item ports + 1 energy port, electrically heated to 1550 °C): graphite + catalyst → industrial diamond, 80% of the catalyst comes back, 30 s at 200 kW. 4 industrial diamonds + 1 steel plate → 4 drawing dies; industrial diamonds also grind into diamond dust.
  - Ammonia (Haber process): chemical reactor (heating jacket), 750 mB hydrogen + 300 mB compressed air (for its nitrogen) → 400 mB ammonia at 40 bar, with an iron ingot as catalyst, 98% returned. Ammonia is flammable.
  - Tungsten: ancient debris is wolframite. The jaw crusher breaks it into 1 netherite scrap (vanilla use unchanged) + 1 crushed wolframite; flotation gives tungsten concentrate; a chemical reactor digests it with caustic soda + ammonia into ammonium paratungstate; the brick kiln calcines that at 700 °C into tungsten oxide; the direct reduction furnace reduces it with 750 mB hydrogen into tungsten dust; the arc furnace melts that into ingots.
  - Cemented carbide: arc furnace, 4 tungsten dust + 1 graphite → 4 tungsten carbide dust; 4 tungsten carbide dust + 1 nickel dust → 2 carbide tools (machining center turning and milling, 3× the life of treated tools); 6 tungsten carbide dust + 1 nickel dust + 1 steel plate → 2 carbide drawing dies (drawing bench, 4× life). Real carbide usually uses a cobalt binder; the mod has no cobalt, so nickel stands in.
  - Arc contacts: 1 netherite ingot + 2 copper plates → 4 (real ones are tungsten-copper; netherite stands in for an arc-resistant refractory metal). The UHV breaker and UHV substation controller need them.
  - Thermoelectric leg: brick kiln (900 °C), 2 blaze powder + 1 copper plate → 4 legs (blaze powder as a SiGe-type high-temperature thermoelectric). Used in the high-range temperature sensor and the thermoelectric generator. The thermoelectric generator (4 legs + 4 aluminum plates + 1 copper wire) sits against a hot facility wall or a hot fluid port and turns 6% of the waste heat passing through it into DC LV power without drawing the facility's own heat: heat flow 10 W/K × temperature difference (cold side at 20 °C ambient, difference capped at 1200 K), about 590 W on a 1000 °C furnace wall. On an AC grid it needs an inverter.
  - White LED: wafer fab (cleanliness 2), 1 wafer + 1 gallium + 100 mB ammonia + 50 mB hydrogen → 16 GaN blue LED chips (GaN-on-silicon epitaxy); 1 chip + 1 glowstone dust (as the phosphor) + 1 copper wire → 4 white LEDs. Telemetry boards get a second recipe with a white LED that makes 2. Industrial LED lamps (3 white LEDs + 2 aluminum plates + 1 copper wire + 3 glass panes → 4 lamps) run on LV at 100 W each, give light level 15 while powered, work on AC or DC, and burn out on a higher voltage.

### T5 Manufacturing

- **Gas Turbine**: modular; each turbine stage burns at most 800 kW of fuel heat per second (natural gas, fuel gas, refinery gas, hydrogen, diesel, fuel oil), heat → power at 35%, with fuel matched to what the energy output port can take. 550 °C exhaust leaves through the fluid output port. Turbine blades last 400 hours; when worn, right-click the controller holding superalloy blades (4 per stage) to replace them.
- **Heat Recovery Boiler**: 3×3×4; 1000 mB hot exhaust + 120 mB water → 120 mB high-pressure steam at 40 bar, burning no fuel. Feed it to a steam turbine for combined cycle, about 50% overall efficiency.
- **Superalloy**: electric arc furnace: 6 nickel ingots + 2 ferrochrome + 1 aluminum ingot → molten superalloy.
- **Precision Casting Furnace**: 3×3×4; molten superalloy (≥ 1350 °C) poured into a ceramic shell mold → 2 superalloy turbine blades; without a mold it casts ingots. Ceramic shell molds are crafted from quartz sand, clay and alumina.
- **Superconductors**: electric arc furnace: titanium tetrachloride + aluminum powder → titanium sponge; titanium sponge + tin + copper → titanium-tin superconducting wire; superconducting cable has zero resistance (EHV tier).
- **Flow Battery**: modular; each section is a layer of flow stack (1 MW) and a 16 m³ electrolyte tank; capacity = vanadium electrolyte filled × 50 kJ/mB (at most 800 MJ per section), 90% each way. Vanadium electrolyte is made in the chemical reactor from vanadium pentoxide + sulfuric acid.
- **EHV grid**: EHV bundled conductor (0.05 mΩ per block), EHV energy port, EHV circuit breaker; the EHV substation is 5×3×5, EHV ↔ HV, 200 MW, 99% efficient.

### Reverse Engineering Lab

Build the 5×3×3 lab with a precision sectioning stage, a microscopy station and a composition spectrometer. Fit two roof filters or enclose it in a clean room to reach cleanliness 2. Connect an MV or higher energy port.

1. Put one Nether Star and one intact sample in the controller's **internal input**. Open **Lab**, select a project and preview the cost. Confirm to dismantle the sample once for 100 kJ. The lab does not take materials from external ports.
2. Click a red reading to jump to the first failure. Switch between the three instruments for clues. Left- and right-click parts to cycle in either direction. Select a probe, drag through the trace, use the arrow keys to step or press Space to play. **Clone** keeps an amber reference. Simulation, undo and imported designs are free.
3. Place the trial materials in internal storage. Select **Test kit** to see the cost and prediction. A base trial requires one kit. Economy and fast trials require three each. Each kit costs 100 kJ. **All trial materials are destroyed on success or failure.** A pass delivers one matching dossier in the internal output. Click the receipt number to replay the last trial.
4. Recipes stay visible. Leave the dossier in the listed machine or at the first assembly station. Collect finished goods from the production line. Copies cost 8 paper, 1 ink sac and 1 advanced control board. The original stays in place. Repeat the physical trial to replace a lost dossier.

| Project and sample | Challenge | Materials per kit |
| --- | --- | --- |
| Cell · Battery module | Trace pulse voltage drops and redistribute load | 1 battery module, 2 nickel plates, 2 graphite, 1 advanced control board |
| IGBT · Power valve | Eliminate switch overlap and keep enough active ticks | 1 power valve, 1 silicon wafer, 1 copper plate |
| Spindle · Milling machine | Avoid collisions within tolerance and time | 1 milling machine, 2 bearings, 2 alloy steel gears, 1 advanced control board |
| CPU II · Integrated circuit | Write orders back on time and in order | 1 silicon wafer, 2 integrated circuits, 2 gold bonding wires |
| CPU III · Reuse the II prototype | Handle bursts and blocked writes | 1 advanced control board, 3 silicon wafers, 4 integrated circuits, 2 superconducting wires |
| Wired · SPI Network Card | Deliver 64 KiB without loss in 12 steps despite output stalls at steps 5 and 10 | 1 advanced control board, 2 integrated circuits, 2 gold bonding wires |
| Radio · Reuse the wired prototype | Finish in 18 steps through two periods of fading | Wired kit plus 1 Ender Frequency Reference per kit. A trial takes 3 kits. |

Start with flow control. Watch the loss curve, then adjust the buffer and output until the last packet arrives on time. Use the wired dossier to build faster cards, ports, switches and fiber links. For radio, compare the same trace with diversity enabled. A radio tops out at 4 KiB per step. Trim excess capacity to stay within the parts limit. After a successful trial you can upgrade both microwave relays to high-speed bridges.

Fast production of battery modules, IGBT valves and spindles takes 20% less time per operation at 25% more power. Economy routes make four per batch and save one nickel plate, copper plate or alloy steel gear respectively. CPU II saves one gold bonding wire and CPU III saves one superconducting wire. Each route has a separate dossier.

Both architectures share each tier. **Existing worlds** can use the old high-speed processor dossier in internal input with **Load II** to restore a working prototype. The dossier stays intact. Making new tier III processors requires a stress trial with no extra star or sample. Existing parts and hardware still work. A paid, unfinished job becomes an open project. Completed jobs awaiting output deliver once when an internal slot is free. Keep a backup before upgrading.

All ten projects work without a PLC. A PLC can repeat virtual tests and log readings.

#### Project 10, the memory bus

Disassemble a RAM III chip and clone the prototype. Compare the near and far ends of the eye diagram. Tune drive and termination to widen the open interval, center your strobe and trim the far end. Keep at least one unit of margin on every one of the 16 steps. Increase burst length and bank count, then replay the first step where heat or routing cost exceeds the limit.

| Target | Materials per kit | Kits per physical trial |
|---|---|---:|
| 4 MHz, 1 MiB | 2 silicon wafers, 3 integrated circuits, 2 gold bonding wires | 1 |
| 8 MHz, 8 MiB | 3 wafers, 4 integrated circuits, 3 gold bonding wires, 1 ender frequency reference | 2 |
| 16 MHz, 64 MiB | 4 wafers, 5 integrated circuits, 4 gold bonding wires, 1 ender frequency reference, 1 superconducting wire | 3 |

Validate in order. Leave the dossier in a wafer fab at cleanliness 4 to upgrade the previous chip. A backplane and four 64 MiB chips give you 256 MiB. Mixed banks run at the slowest installed speed.

Try [clock-page.c](../mi-plc/examples/clock-page.c) on a spare RISC III with one 1 MiB chip. Step twice. Both passes and echo should reach 2. The test maps the last 4 KiB through a window at 0xA000 and writes the final word. Check cpu_hz and ram_hz for 16000000 and 4000000. At 20 TPS, selecting 16 MHz allows up to 800,000 cycles for a scan each tick. Write zero to MI_CPU_HZ to return to the default budget.

#### Expanding an existing plant

Start with whichever supply is tightest in your factory. **All four samples can still be made on the original lines.** These projects are independent and require no processor research. Press T in the lab, select **Plant** and click a trial on the tree. Green marks local passes. Borrowed dossiers work too. You can also use **Plant >** or keys 6 through 9. Opening a project consumes one Nether Star and one whole sample from the first column. Set aside the trial materials separately.

| Key and sample | Finding the bottleneck | Materials per kit |
| --- | --- | --- |
| 6 Superalloy turbine blade | Clone the original. Watch A stop filling and check B for spill in the first two steps. Keep A open longer, then adjust the late split. | 2 superalloy ingots, 2 ceramic shell moulds, 1 alumina |
| 7 Synthetic rubber | Click the peak temperature to find the first hot step. Reduce early feed, check the final two drain steps, then add boost cooling where needed. | 2 synthetic rubber, 1 polymerization catalyst, 1 stainless steel plate |
| 8 Ti-Sn superconducting wire | Compare the two heat peaks. Rebalance coolant before bypassing the largest pulse. Check delivered charge again. | 2 superconducting wires, 2 copper wires, 1 titanium sponge |
| 9 Arc furnace dust | Compare accumulated dirt with peak filter pressure. Try finer mesh, schedule a wash before the filter clogs, then recycle more liquor to save acid. | 4 arc furnace dust, 1 limestone, 1 zinc dust |

**Try the casting bench first.** In the original design A reaches 35 on step 7 and stays there. Set A heat to 2 to keep it open through step 9. Raise B heat to 1 and leave the other settings alone. On step 10 the lower fill should read 45 and spill should fall to 7. Check all four limits before spending a kit. A fast pour ends after eight steps, so try increasing flow when you switch to that test.

Pass the **standard physical trial** first. Economy and fast trials then open independently. Each costs three kits, with no extra star or sample. Keep the dossier for your chosen route in the machine. Times below are nominal recipe ticks at 20 ticks per second.

| Line and batch | Standard | Economy | Fast |
| --- | --- | --- | --- |
| Precision casting, 576 mB molten superalloy for 4 blades | 2 shells, 720 ticks, 22 kW | 1 shell, 800 ticks, 20 kW | 2 shells, 560 ticks, 30 kW |
| Reactor with agitator and cooling coil, 12 rubber | 1,000 mB butadiene, 720 ticks, 14 kW | 900 mB, 800 ticks, 12 kW | 1,000 mB, 560 ticks, 18 kW |
| Arc furnace, Ti-Sn wire | 2 copper for 8 wires, 1,080 ticks, 650 kW | 3 copper for 16 wires, 2,400 ticks, 600 kW | 2 copper for 8 wires, 840 ticks, 900 kW |
| Reactor with heating jacket, 8 dust for 4 zinc dust and 2 slag | 450 mB sulfuric acid, 360 ticks, 7 kW | 350 mB, 400 ticks, 6 kW | 500 mB, 280 ticks, 9 kW |

Each rubber batch takes one catalyst with an 80% chance of returning it during production. Allow four titanium sponge and two tin ingots per eight wires. Auto selection tries recipes with a matching dossier first. It can fall back to the ordinary recipe if supplies run short. Pin the desired recipe to prevent this. Existing machine and PLC recipe numbers stay the same.

**Using two dossiers together**

- **Powder coating** uses the shared-shell casting and fast recovery dossiers. Put both in a reactor with a heating jacket. Eight steel plates and one zinc dust give eight galvanized plates in 320 ticks. Skip smelting the dust into an ingot.
- **Superconducting cable** uses the rapid wire stabilization and lean polymerization dossiers. Feed both to the first assembly robot with five wires and eight insulation. Supply the second robot with two synthetic rubber. The test bench outputs eight cables. Both dossiers stay at the first station.

### Milestones (advancements)

The vanilla advancement screen has seven Modern Industry tabs, one per era. They only record how far you've come: no rewards, nothing locked.

<!-- milestones:start -->
- **T0**: Modern Industry: Before Power (Get a hand crusher, a brick furnace or coke oven bricks); Crank It (Crush iron ore by hand); Brick by Brick (Form a brick furnace); Dry Distillation (Form a coke oven); Better Than Coal (Get coke)
- **T1**: Iron and Steam (Make a blast furnace or boiler controller); Hot Metal (Form a blast furnace); Let There Be Power (Form a steam turbine); Full Steam Ahead (Form a small steam engine); Step Down (Form a substation); Froth (Form a flotation plant)
- **T2**: The Steel Age (Get a steel ingot); Blow Oxygen (Form a converter); Continuous (Form a continuous caster); Chips Fly (Form a machining center); Nonferrous (Form a copper-zinc plant); Crack It (Form a petrochemical plant); Solid Electricity (Get an aluminum ingot)
- **T3**: A Reason to Go to the Nether (Make rock wool from basalt); No Coke Needed (Form a direct reduction furnace); High Voltage (Form an HV substation)
- **T4**: Wafer Thin (Slice a silicon wafer); Grow a Crystal (Form a crystal puller); Chip Off the Old Block (Make an integrated circuit); Stored Away (Form a battery bank); Automate Everything (Make a programmable controller)
- **T5**: Pressure Makes Diamonds (Make an industrial diamond); Six Anvils (Form a cubic press); Combined Cycle (Form a gas turbine); Single Crystal Blades (Form a precision casting furnace); Failure Analysis (Form a reverse engineering lab); What Was It Made Of? (Write your first technical dossier)
- **T6**: Plant Manager (Make a factory controller); Control Room (Make a telemetry board)
<!-- milestones:end -->

## 4 Energy

- **Mechanical power**: electric motor, steam turbine, small steam engine or water wheel → shafts → shaft port. A shaft network shares one speed; if the load exceeds the source's maximum torque it stalls, and if power falls short it slows down. Gearboxes change speed (×2, ×4, ×1/2, ×1/4), with at most 2000 N·m output.
- **Steam-age power**: the **small steam engine** (3×2×3, attached structure) takes low or high pressure steam at its input port (high pressure first) and drives its shaft port at 120 rpm with up to 20 kW, using about 67 mB/s of low pressure steam at full load (15% efficiency); 80% of the exhaust condenses into 60 °C water at the output port. Its usual job is turning a DC generator or a jaw crusher before the turbine set is built. The **water wheel** is a single wooden wheel whose axle points along the face you click when placing it; each cell of flowing water around the rim that pushes along the wheel's turning direction makes 500 W (water pushing the other way cancels out; water flowing along the axle and source blocks don't count), up to 4 cells and 2 kW, at 60 rpm, and the flow decides which way it turns. Connect shafts to the axle ends. The **large water wheel** is 3 blocks across and samples the ring of 8 cells it sweeps, 750 W each, up to 6 kW; a solid block in that ring jams it. The **steam hammer** (3×3×4, attached structure) forges 1 ingot into 1 plate with 100 mB of low pressure steam, with no electricity or shaft power, and covers every plate the forge press makes.
- **Electricity**: boiler → steam turbine generator → MV cable → substation steps down → LV cable → facilities. An LV circuit carries at most 32 kW, MV 1 MW.
- **Circuit breaker**: one block in series with the cable. It trips open when the network's average power over about 1 second exceeds its setting; right-click with an empty hand to close it, and right-click with a wrench to cycle the setting (25% / 50% / 75% / 100% of circuit capacity).
- **Recovering from a trip**: a substation with a breaker module that trips on overload is closed again with a wrench or by a PLC writing `RECLOSE` (the `BREAKER_OPEN` data point reads its state); a steam turbine coasts down after an overspeed trip and resets by itself below 300 rpm; generator protection lockout clears by itself after 30 seconds. None of this needs a player on site; only worn or burnt blades, windings and coils are replaced by hand.
- **Overvoltage protector**: placed next to an energy port. A low-voltage port connected to MV cable then simply receives no power instead of being destroyed.
- **Grid-tie converter**: the only link between Modern Industry's grid and other mods' energy (FE). One side takes Modern Industry cable, the other sides connect to the other mod's cables or machines. Its screen sets the voltage (LV / MV / HV) and the direction (import: FE → Modern Industry grid; export: Modern Industry grid → FE). Its rated power is the circuit capacity of the selected voltage (LV 32 kW, MV 1 MW, HV 20 MW). By default 1 FE = 2.5 J (the same joule as Mekanism) with 5% loss per conversion (server config), so shuffling energy back and forth only loses it.

### AC and DC

Each grid (a stretch of cable separated by transformers, converters and open breakers) takes its type from its sources: AC, DC, or undetermined when it has none. Cable works for both.

![New AC/DC blocks](img/acdc_blocks.png)

- **Sources**: steam and gas turbines are grid-forming AC sources; battery banks, flow batteries and the DC generator are DC. Grid-following inverters and the AC side of the grid-tie converter only follow: they output nothing unless the AC grid has a grid-forming source (a generator, a grid-forming inverter or a substation output).
- **Loads**: motors, air blowers, water pumps, robotic arms and most facilities need AC. The electrolysis plant, aluminum smelter and copper-zinc plant (electrochemistry) and battery charging need DC. Resistive devices such as heat tracing work on both.
- **Wrong current**: coil or transformer devices and batteries on the wrong current are close to a short circuit. A working breaker trips; without one the device burns out. Electrochemical facilities on AC produce nothing and only heat up. The AC side of a rectifier on DC works normally. Screens and Jade show a red "Current type mismatch".
- **AC/DC short circuit**: when live AC and DC grids are joined by cable, a DC breaker at the junction trips; without one the cable block at the junction burns (dropping a copper scrap) and the grids separate.
- **DC circuit breakers**: LV to EHV, crafted from a breaker of the same tier and 4 copper plates. An ordinary breaker gives no protection on a DC grid (DC has no zero crossing to interrupt); a DC breaker works on both.
- **Conversion devices**:

| Device | Tech | Form | Purpose | Efficiency |
|---|---|---|---|---|
| Rectifier Cabinet | T2 | LV single block, input at the back, output at the front | AC → DC | 96% |
| Inverter Cabinet | T3 | LV single block | DC → AC (grid-following) | 96% |
| DC Generator | T1–T2 | single block, shaft at the back | mechanical → DC, 16 kW | 90% |
| Rectifier Station | T2 | 3×3×4 multiblock, MV and up | AC → DC, same tier on both sides | 97% |
| Inverter Station | T3 | 3×3×4 multiblock | DC → AC (grid-following) | 96% |
| Grid-Forming Inverter | T4 | 3×3×4 multiblock | DC → AC, can run an island on its own | 96% |
| DC-DC Converter | T4 | 3×3×4 multiblock | between DC voltage tiers | 96% |
| HVDC Converter Station | T5 | 5×3×5 multiblock, EHV | one at each end; wrench right-click switches rectifying / inverting | 98.5% |

- **DC transmission**: AC line loss is multiplied by a length factor 1 + L / 1000 (L is the number of line blocks in the grid); DC lines are not. Above about 2000 blocks of EHV line, HVDC converter stations pay off.
- **Grid-tie converter**: its screen switches the Modern Industry side between AC (grid-following) and DC.
- **Creative generator**: right-click with an empty hand to cycle universal, AC and DC; universal does not set the grid type.

![Current type mismatch](img/acdc_mismatch.png)

### Synchronization

Generators on an AC grid must share frequency and phase. AC grids joined by substations and closed breakers form one synchronous system with a common frequency and phase; a DC link separates them.

![Synchroscope, sync-check relay, generator protection](img/acdc_sync.png)

- **Rated frequency**: set the `miGridFrequency` game rule when creating the world, 50 (default) or 60 Hz.
- **Generator frequency**: rated frequency × speed / rated speed. Grid-forming sources on one grid lock to the one with the largest rated power.
- **Closing conditions**: phase within ±10°, frequency within ±0.2 Hz, voltage within ±5%. They apply whenever two live AC systems are joined, whether by closing a breaker or by placing a cable.
- **Synchroscope**: placed next to a breaker. It shows both frequencies, the frequency, voltage and phase differences (as a needle bar), and lights green with a redstone signal when closing is safe.
- **Sync-check relay** (T2): placed next to a breaker; refuses to close when the conditions are not met.
- **Generator protection** (T2): placed next to the generator's energy output port. On an unsynchronized closure the generator trips and stops for 30 seconds with −5% winding wear instead of the damage below.
- **Reverse power**: a grid-connected steam or gas turbine (locked to a larger source) that loses its steam or fuel is motored by the grid, drawing power to stay at synchronous speed; it reports "Reverse power" and its blades wear 5× faster. With generator protection it trips and locks out for 30 seconds.
- **Frequency**: system frequency follows the reference generator's speed, so it drops when generation falls short. **Under-frequency load shedding**: below 97% of rated (48.5 Hz at 50 Hz) a quarter of the consumers are cut, below 95% half; they come back when frequency recovers.
- **Unsynchronized closure** (no protection): the incoming side (smaller rated power) is damaged.

| Phase difference | Generator | Prime mover (blades) | Substation |
|---|---|---|---|
| within 10° (only frequency or voltage out) | −5% | none | none |
| 10–30° | −20% | −10% | none |
| 30–90° | destroyed | −50% | none |
| 90–180° | destroyed | destroyed | coils burnt |

- **Repair**: a destroyed generator winding produces nothing; right-click the controller with 8 copper coils to rewind it.
- **Manual synchronizing**: a PLC can write `SETPOINT_RPM` (rated ±5%) and `EXCITATION` (90–110%) on steam and gas turbines, and `FREQUENCY` (rated ±1 Hz) and `PHASE_OFFSET` (degrees) on a grid-forming inverter. A synchroscope on the data network reads `FREQ_A`, `FREQ_B`, `DF`, `DV`, `PHASE` (0.1°, −1800 to 1800), `ALLOW` and `BREAKER`, and takes `CLOSE` and `OPEN` writes. There is no built-in auto-synchronizer; write one in the PLC.
- **Phasor measurement unit (PMU)**: sits on an AC line and measures the absolute phase angle of its grid against a world-wide time reference (rated frequency, phase 0 at tick 0). Put one on each of two distant grids that are not connected (for example the two ends of an HVDC link), and a PLC subtracting their `PHASE` values gets the phase difference between them, to judge remotely whether a breaker may close or to shift a grid-forming inverter station. Reads `PHASE` (0.1°, −1800–1800, main reading), `FREQ`, `VOLT` (%), `MEASURING`. Recipe: an ender frequency reference (1 ender pearl + 2 Nether quartz + 1 integrated circuit; the ender pearl stands in for a high-stability frequency reference such as an oven-controlled crystal or atomic clock) + 2 machine casings + 1 comparator.

![Synchroscope screen](img/acdc_synchroscope.png)

## 5 Fluids

Pipes have temperature and pressure limits (copper 16 bar, steel 64 bar, fire-brick lined 6 bar); going over burns through or bursts the pipe. High-pressure steam (40 bar) needs steel pipe. Valves separate two pipe networks: the wrench changes the opening, redstone shuts them, and a basic controller can set any opening. A fluid tank holds 16 m³ per section and withstands 16 bar. The **safety valve** is a block of its own (steel plates + brass plate + casings + iron ingot): put it in place of any casing on the tank wall. Above 16 bar it lets gas in at 16 bar (40 bar steam keeps only 16/40 of its volume); once the tank is full, any further high-pressure feed is vented entirely; vented gas counts as air pollution and the tank keeps working. **Without a safety valve** an overpressure feed blocks: the tank takes nothing and reports "overpressure". If the feed goes above the burst pressure (4× the rating, 64 bar) the tank ruptures: everything inside is released, it explodes according to the gas it held (up to TNT strength), flammable gas catches fire, and whether nearby blocks break follows the mobGriefing rule. A tank that survives is locked as "tank ruptured" until you break one block and put it back to re-form it. Steam condenses and is lost along long pipes.

**High-pressure gas**: the Gas Compressor (MV, 100 kW rated) takes low-pressure gas from a pipe on its back (gases only) and compresses it to the outlet pressure (150 bar by default; 2–250 bar via its screen or `.pressure` on the data network), then sends it out of its front into a pipe or a fluid input port. Energy follows isothermal compression: about 100 J × ln(outlet / inlet pressure) per mB, roughly 500 J/mB at 150 bar. The High-Pressure Pipe (alloy steel plates) withstands 250 bar, 400 °C and carries 2000 mB/s; ordinary steel pipe (64 bar) cannot take the compressor outlet. The data network also reads `.intake`, `.outlet` (mB) and `.count` (total mB compressed).

## 6 Logistics

- **Conveyor**: each block carries one stack (up to 16 items). Three speed tiers: the basic conveyor moves 2.5 blocks/s, the Fast Conveyor 5 blocks/s (steel plates + electric motor) and the Express Conveyor 10 blocks/s (aluminium plates + electric motor + control board); none of them use power and they can be mixed. `.speed` on the data network reads the speed in blocks/s. It passes items forward into the next conveyor, a correctly facing logistics funnel or an MI facility's item input port; if the block ahead is air the items drop on the ground. An empty conveyor picks up dropped items that land on it.
- **Sorter**: right-click holding an item to set the filter; matching items go to its left, everything else straight on. Sneak-right-click with an empty hand to clear it.
- **Robotic Arm**: runs on LV power (500 J per move, about 1 kW) and moves one stack from behind it to the front. It can take straight from a chest (the lid opens), but can only place onto a conveyor, a logistics funnel or a facility's item input port. It can be filtered and is paused by a redstone signal.
- **Logistics Funnel**: attach it to a container (the face you click when placing it is the container behind it). Every 8 ticks it takes up to 16 items from behind and sends them out the front: onto a conveyor, into another container or onto the ground. Items that conveyors and robotic arms deliver into the funnel go into the container behind it.
- **Rule: goods going into a container must pass through a funnel; goods coming out can use a funnel or a robotic arm.** Conveyors and robotic arms cannot push straight into chests; facility output ports still push straight into adjacent containers.

## 7 Control

The basic controller (MVP) controls devices on the data network with a rule table; the T4 programmable controller and the T6 factory controller are covered in the second half of this section.

1. Connect the basic controller to the devices you want with **data cable** (a device touching the cable or the controller is enough): sensors, facility controllers, valves.
   Distant devices can be linked with a pair of **microwave relays**: the antenna faces the way you look when placing it, and the first relay facing back within 256 blocks along that direction is its peer; the data cables touching each end join one network. It needs line of sight: any opaque block in between blocks it, and it cannot link into an unloaded chunk. Right-click with an empty hand to see whether it is linked. Recipe: 4 aluminum plates + 1 ender frequency reference + 1 integrated circuit + 1 machine casing → 2 relays.
2. Right-click a device with a renamed **name tag** to give it a name. Without a name it uses its default: sensors use their type (temperature, pressure, level, inventory, power), facilities their structure name (for example small_boiler) and valves "valve".
3. Attach **sensors** to what they measure (the face you click when placing one is the measured object):

| Sensor | Reads |
|---|---|
| Temperature | A facility's furnace / bath temperature, or the temperature of the fluid in a fluid port (°C), up to 600 °C; above that it reads 600 |
| High-range temperature | The same, up to 1300 °C (blaze thermoelectric leg) |
| Pt-Rh temperature | The same, up to 1800 °C |
| Optical pyrometer | Facility furnace temperatures only, not fluid ports, up to 1300 °C in 10 °C steps (a spyglass, Overworld materials only) |
| Vibration | On a facility controller: vibration velocity (mm/s) from its most worn wear part, about 0.5 when new and 10.5 when worn out, 0 when not running; steps of 1, reads 0 below 2 |
| High-sensitivity vibration | The same in steps of 0.01 with no threshold of 2, so wear trends show earlier (echo shard) |
| Pressure | The pressure of the fluid in a fluid port (bar) |
| Level | The fluid amount in a fluid port or tank (mB) |
| Inventory | Total item count in a container |
| Power | Actual power through a cable / shaft network (W), or an energy port's buffered energy (J) |
| Flow | The pipe network's flow from the last solve (mB/s) |
| RPM | The shaft network's speed (rpm) |
| Counter | Items moved so far by a conveyor, robotic arm or funnel |
| Structure | 0 unformed, 1 stopped, 2 idle, 3 running, 4 blocked, 5 fault |

4. Write rules in a book and quill and right-click the basic controller with it to load them (the book is not used up). Right-click the controller with an empty hand to see the rule count, error lines, names it cannot find and the devices on the network.

```basic
# Boiler overheat protection
IF temperature > 300 THEN STOP small_boiler; SIGNAL 15 ELSE START small_boiler; SIGNAL 0
# Close the inlet valve when the tank is nearly full
IF level >= 15000 THEN VALVE inlet 0 ELSE VALVE inlet 100
# Chinese keywords work too
如果 液位 < 1000 并且 redstone = 0 则 启动 水泵站 否则 停止 水泵站
```

- Conditions: `name operator number`, operators `> < >= <= = !=`, several conditions joined with `AND` / `OR` (evaluated left to right). `redstone` is the redstone signal the controller itself receives.
- Actions: `START name`, `STOP name`, `VALVE name opening(0–100)`, `SIGNAL 0–15` (the controller's own redstone output); separate several actions with semicolons.
- The basic controller includes a RISC I, 16 KiB of ROM and 16 KiB of RAM. It scans every 10 ticks by default. A missing sensor skips the whole rule, including its ELSE branch. Independent rules still run.

### Programmable Logic (T4)

Fit a stopped PLC with a RISC III or CISC III chip, 64 KiB RAM and 64 KiB ROM. Copy [station.st](../mi-plc/examples/station.st) and click **Paste** in the ST editor. Compile, then step once. Look for the label `A-水泵`, length `4` and position `4` on the variables page.

Change `Tag('水泵')` to `Tag()` to use its default. Recompile and step again. You should see `A-01` and position `0`. Each character in a bounded ST string takes four bytes, plus four bytes for the length. Local copies use stack space.

<!-- @example station.st -->

To watch program output, place the **Dot Matrix Display** with its back against a powered PLC or factory controller. Start with a 64 KiB SRAM chip. Right-click to zoom in. Sneak and right-click with an empty hand to release the 28,800 bytes of shared display memory. Extra panels mirror the same frame.

The stock BIOS uses monochrome output for boot status and 20 scrolling log rows. To see registers, memory use and fault addresses, fit a blank ROM in slot B on either type of PLC. Choose BIOS, Diagnostics and Burn BIOS. Run [scroll.c](../mi-plc/examples/scroll.c) on the main chip. After Z, look for S through Z and a blank line. Stop the controller and remove B to return to the built-in console.

To try color, fit a spare PLC with RISC III and at least 1 MiB of SRAM. Open BIOS and burn [the color bar program](../mi-plc/examples/boot-gbr.c) to B. MAIN can stay empty. The first three bars are green, blue and red. Each pixel uses three bytes in that order. The 640 × 360 frame occupies 691,200 bytes in the same SRAM as the program. Stop and remove B to restore the stock monochrome BIOS.

To test the screen, choose C and step through this program twice. Watch for READY below the BIOS readout, then a horizontal line with one missing dot. Change `false` to `true` to fill the gap. The origin is at the top left. Both endpoints of the line are included.

```c
#include <miplcstd.h>
static int step;
void scan(void) {
  if (step == 0)
    mi_print("READY\n");
  if (step == 1) {
    mi_screen(MI_SCREEN_CLEAR);
    mi_hline(160,180,479,true);
    mi_pixel(320,180,false);
  }
  if (step < 2) step=step+1;
}
```

Install a CPU, program ROM and data RAM in the **programmable controller**. Enter a program on the screen or right-click with a book and quill. You can mix ladder diagrams, function blocks, sequential function charts and structured text. For C, select C and include `miplcstd.h`. Open **Headers** to browse server libraries or drag a local `.h` into the editor. Local headers travel with your editable source. For assembly, select RISC ASM or CISC ASM to match your CPU. Press Ctrl+S to build and install the program. **Export ROM** saves the installed binary in the game's `mi-plc` folder. Drop one `.mirm` file into the editor and select **Burn ROM** to replace the image and source, leaving the PLC stopped. Back up your source first.

To keep a counter through a power cut, fit a backplane in BP and insert FRAM in N1. Declare the counter with `VAR RETAIN`. FRAM saves every successful scan. EEPROM checks for changes every 20 powered ticks. The four N slots share an 8 KiB limit. A charged UPS keeps ordinary RAM alive during short outages. Above 85 °C the cycle budget halves. Above 105 °C the PLC stops. Cool it down and restart it manually.

```mixed
SCAN 4                                         # scan period 1–20 ticks
([start] | [running]) [/stop] [/fault.Q] -> (running) (pump.run)   # ladder: seal-in
[tank.level < 1000] -> {TON refill_delay PT := 5s}             # power flow into a timer
[refill_delay.Q] -> (S refill) (inlet_valve.open := 100)
temp_ctl := PID(PV := boiler, SP := 300, KP := 2, KI := 0.1)  # function block diagram
fuel_valve.open := temp_ctl.OUT
fault := ALARM(IN := boiler > 450, ACK := reset)
STEP feed INITIAL : inlet_valve.open := 100                  # sequential function chart
STEP heat : heater.run := 1
TRANS feed -> heat : tank.level >= 8000
TRANS heat -> feed : heat.T >= 30s
```

- **Ladder**: normally open `[a]`, normally closed `[/a]`, rising edge `[P a]`, falling edge `[N a]`, comparison contact `[x > 5]`; series is written in a row, parallel as `( … \| … )`; coils `(c)` `(/c)` `(S c)` `(R c)`, assignment `(x := expression)`, actions `(START name)` `(STOP name)` `(VALVE name opening)` `(SIGNAL n)` `(RECIPE name n)`, and function blocks `{type instance param := value}` driven by power flow.
- **Function blocks**: TON / TOF / TP timers, CTU / CTD / CTUD counters, R_TRIG / F_TRIG, SR / RS latches, PID (with integral clamping), ALARM (alarm latch and acknowledge), RAMP, AVG filter, CALL (calls extension instructions registered through `MiApi.plc()`, running across scan cycles).
- **Functions and operators**: + − × ÷ %, comparisons, AND / OR / XOR / NOT, MIN, MAX, LIMIT, ABS, SQRT, ROUND, SEL, MUX (recipe switching), IF, SCALE.
- **Sequential function chart**: `STEP name [INITIAL] : action; action`, `TRANS source -> target : condition`; `step.X` is whether it is active and `step.T` the seconds it has been active; non-stored actions reset when the step is left (`S` / `R` are stored).
- **Structured Text (ST)**: block statements may span several lines and mix with the three styles above: `IF cond THEN … ELSIF … ELSE … END_IF`, `CASE value OF 1: … 2..5, 8: … ELSE … END_CASE`, `FOR i := 1 TO 10 [BY 2] DO … END_FOR`, `WHILE cond DO … END_WHILE`, `REPEAT … UNTIL cond END_REPEAT`, and `EXIT` to leave the innermost loop. Statements inside a block are separated by `;` or line breaks and can be assignments, `S` / `R`, actions and function blocks, but not ladder rungs. Each loop pass uses CPU cycles. Exceeding the scan budget trips the **watchdog** and stops the PLC until you restart it or change the program.
- **Arrays**: use `name[index]` directly, no declaration needed; indices run 0–63 (rounded at run time) and arrays live only in PLC memory, e.g. `FOR i := 0 TO 7 DO output[i] := output[i] + 1; END_FOR`. An index out of range aborts that scan and stops the PLC with an "index out of range" fault.
- **Devices**: addressed by label on the data network: read sensors, facility readings and any data point (`blast_furnace.temperature`), write `.run`, `.open` (valves, -1 = automatic) and `.recipe` (recipe index, 0 = automatic); read another PLC's variables with `PLC_name.variable`.
- **Running**: your CPU and chassis determine the budget per scan; time literals `500ms` `5s` `2m`; variables are saved with the block. The screen shows status, cycles used and the variable table, and the "Diagram" button opens a full-screen ladder / function block / sequential function chart view where energized contacts, coils and active steps turn green live.
- **Debugging**: while the PLC is stopped its screen shows a "Single step" button that runs exactly one scan (devices are read and written as usual) and the scan count. Type `name=value` (`TRUE` / `FALSE` or a number) in the force field to force a variable, array element or device point (`pump.run=0`, `redstone=1`): while forced, the program reads and writes only the forced value, and the screen marks it "forced". `-name` releases one, "Release all forces" clears them. Forces are saved with the block and apply while running too.
- **Program Card** (paper + redstone + gold nugget, makes 2): right-click a PLC with an empty card to save its program, or sneak-right-click to save over a used card; right-click a PLC, factory controller or basic controller with a filled card to load it. The card is not used up. Handy for backups and for copying a program between identical setups.

### Factory Network (T6)

To compare two PLCs, pair both with the same Factory Controller and grant manual access. Back up both ROMs. On two test units use `n := n + 1;` and stop them. Open the room's probe view, watch `n` and pin a sample. Return to the room, select just one unit and confirm one step. Go back to the probe. Only the selected unit should have advanced. The probe refreshes every 10 ticks. One shot can cover up to 64 stations, with up to 16 in a step command. A step can drive real outputs.

To test wiring offline, download the [examples directory](../mi-plc/examples) and the CLI from the same release. Run `java -jar mi-plc-cli.jar cluster examples/rack.micluster` next to that directory. Look for 64 stations and 192 assertions. Change the relay's tick 4 expectation from 0 to 1. The new failure shows how the relay sees a latched signal one tick later. Restore the expectation before replacing a station with your program.

Devices joined by data cable form a data domain, and every variable is addressed as "label.field" (named with a name tag or in the screen). Core only provides data and instructions: splitting orders, sorting them and assigning devices are written in your own PLC programs, and there is no built-in production scheduling.

- **Sensors**: the original temperature, pressure, level, inventory and power, plus new **flow** (pipe network mB/s), **RPM** (shaft rpm), **counter** (items moved by a conveyor / robotic arm / funnel) and **structure** (0 unformed, 1 stopped, 2 idle, 3 running, 4 blocked, 5 fault).
- **Actuators**: conveyors, sorters, robotic arms, logistics funnels, water pumps, gearboxes, breakers and HVDC converter stations can be controlled by a PLC once on data cable: `.run` starts and stops, sorter `.divert` (0 by filter, 1 all straight, 2 all diverted), funnel / sorter / arm `.filter` (numeric item ID from `CALL("mi:item_id")`, 0 clears), gearbox `.ratio` (index 0–3 for ×2 / ×4 / ×1/2 / ×1/4), breaker reads `.closed` / `.tripped` / `.setting` / `.power` and takes `.close` / `.open` (pulse) and `.setting` (0–3), HVDC converter takes `.inverting` (0 rectifying / 1 inverting), water pump `.speed` (0–100 %), `.count` reads items moved; facilities gain `.quota` (stop after this many more batches, -1 unlimited) and `.batches`. Third-party devices join by implementing the `ControlPoint` interface.
- **Default controllers & protection setpoints**: every facility with a built-in control loop (process-machine thermostats, petrochemical plant tower and coil furnaces, fluid tank heating jackets, steam turbine governor, small steam engine throttle, gas turbine fuel throttle, copper-zinc smelter) exposes a setpoint `.sp` (plus `.tower_sp` / `.coil_sp` on the petrochemical plant), an actuator (`.heat` / `.open` / `.fuel`, `0–100` % manual override, `-1` hands control back to the default controller) and read-only `.auto` (1 automatic / 0 manual). Setting server config `controllers.defaultMode` to `NEW_OFF` starts newly formed facilities in manual mode (`0`). Physical protections cannot be disabled, while their trip setpoints are writable within safe bounds: `.relief` (bar, capped at vessel rating) on fluid tanks and relief-equipped machines, `.overspeed` (rpm, capped at 3300) on steam turbines. Default controller algorithms: thermostats compute `(sp - T) × heatCapacity` capped by max heating power; tank jackets run full heater power while below `.sp`; steam turbine governors slew toward `load/maxPower + 5 × (sp - rpm)/ratedRpm`; steam engines and gas turbines follow available output port headroom.
- **Factory Controller**: a large PLC (by default, four times the scan and call budgets for the same CPU) with a built-in **order book**: enter "item quantity [priority] [deadline minutes]" in its screen, and `-id` deletes an order.
- **Data interface instructions**: called as `result := CALL("mi:…", param := value)`: `order_count` / `order_read` (sorted by priority and deadline) / `order_deliver`, `recipe_query` / `recipe_input` (expanding them level by level gives the recipe tree), `inventory_count` / `inventory_reserve` / `inventory_commit` / `inventory_release` (stock and reservations, located through an inventory sensor or funnel), `device_status`, `dispatch` (send a recipe and batch count to a facility), `energy_status` (stored energy), `item_id`; queries count the slots they scan against the device call budget.
- **Telemetry Board**: a wall screen with one signal per line, `device.field [> high] [< low]`, and `SAMPLE 1s` to set the sample interval. It draws history curves, turns red when a limit is crossed and outputs a level-15 redstone signal; it only shows data and gives no advice.
- **PLC room**. Connect a Factory Controller and a PLC by data cable. Pair them at the PLC and grant manual access first. Back up the PLC source and ROM. Put a compatible program ROM in the controller's LIB slot. Stop the paired PLC, select it in the PLC room and flash it. Wait for the write receipt, check local bindings and single-step before starting it. The new image replaces the program and its source attachment. An interrupted transfer leaves the previous image in place. A completed write cannot be undone by cancelling the batch.
- **Network speed**. A basic path carries 1 KiB per tick. A high-speed wired path carries up to 8 KiB per tick and a high-speed radio bridge up to 4. One copper segment slows the whole path. Compare the same ROM on the same route and read the transfer time in the PLC room.
- **Keyboard and mouse**. Install an SPI Keyboard and Mouse Card in X0 or X1. The stock BIOS only displays output. Install [input firmware](../mi-plc/examples/boot-input.c) in B and connect from the display. Press **Ctrl+Alt+Z** to release input. The server and firmware receive input while connected. Never enter passwords.

- **Network Monitor** (handheld): right-click a data cable or any device on the network to list every device in the data domain with its main reading in chat; sneak-right-click a facility controller to list all the data points it exposes (handy for finding field names when writing PLC code). Read-only, up to 20 lines at a time. Recipe: iron ingots around a glass pane, a control board and a data cable.

```mixed
SCAN 4
ord := CALL("mi:order_read", INDEX := 0)               # the most urgent order
rec := CALL("mi:recipe_query", ITEM := ord.ITEM, RECIPE := 0)
stk := CALL("mi:inventory_count", DEVICE := "raw_bin", ITEM := "minecraft:raw_iron")
[P go] [stk.AVAILABLE >= 8] -> {CALL send CMD := "mi:dispatch" DEVICE := "crusher" RECIPE := 0 QTY := 4}
```

## 7.5 Mod Compatibility

With Create, Mekanism, Immersive Engineering or Applied Energistics 2 installed, Modern Industry loads the matching compatibility automatically. When creating a world, open the More tab and click "Modern Industry Compatibility…" to choose how each mod is balanced:

- **Source Native**: the mod keeps its own numbers; interoperability still works.
- **MI Balanced** (default): a built-in data pack adjusts the mod's recipes and numbers to Modern Industry's resource curve without changing the mod's files.
- **Custom**: starts from MI Balanced and copies it into the world's `datapacks/mi_custom_<mod>` for you to edit; delete that folder to restore.

You can also switch later with `/datapack enable|disable`. Any single compatibility can be turned off in `config/mi-common.toml`.

Materials are shared: Modern Industry's ingots, plates, dusts, granules, rods, wires and gears carry `c:` tags and its recipes accept those tags, so the same metal from another mod goes straight into Modern Industry's facilities and the other way round. Modern Industry's ore blocks are tagged by mineral (sphalerite, bauxite…) so other mods won't smelt them straight into ingots, but the jaw crusher does accept other mods' raw zinc, aluminum and nickel and their ores.

### Create

- **Power coupler**: the front takes a Create shaft, the back a Modern Industry shaft. Its screen switches direction. "Modern Industry → Create" follows the Modern Industry shaft speed (at most 256 rpm) and draws as much shaft power as the Create network actually uses. "Create → Modern Industry" takes a fixed stress share in the Create network (64 per rpm) and sends the matching power into the Modern Industry shaft network at Create's speed, nothing when Create is overstressed. By default 1 SU = 4 W (server config).
- **Interop recipes**: crushing wheels crush Modern Industry's ore blocks and minerals (same yield as the jaw crusher); the mechanical press presses Modern Industry's steel, stainless steel, aluminum, zinc, nickel, tin, bronze, alloy steel and superalloy ingots into plates.
- **MI Balanced**: the extra yield of crushing ore blocks drops from 75% to 50% (1.5 per ore, like Modern Industry's hand crusher); brass follows Modern Industry's ratio, 2 copper + 1 zinc = 3 brass.

### Mekanism

- **Chemicals**: Modern Industry's fluid ports are also Mekanism chemical handlers. Hydrogen, chlorine, sulfur dioxide, sulfuric acid, ethylene (ethene), brine and steam (Modern Industry's low-pressure steam) exchange 1 mB for 1 mB, so pressurized tubes can pull from and push into fluid ports directly.
- **Energy**: connect Mekanism universal cables through the grid-tie converter.
- **Materials**: tin, copper, fluorite, salt and so on are shared through common tags. Galena concentrate from sphalerite flotation smelts into Mekanism's lead ingot or enriches into lead dust.
- **MI Balanced**: ore processing at 2× / 3× / 4× / 5× becomes 1.5× / 2× / 2.5× / 3× per ore (raw ore and raw blocks scaled to match), so advanced processing still pays off without making Modern Industry's finite deposits pointless.

### Immersive Engineering

- **Energy**: connect IE connectors and capacitors through the grid-tie converter (capacitors take input on the top face by default).
- **Materials**: steel, aluminum, lead, silver, nickel, uranium, constantan and so on are shared through common tags. The crusher breaks Modern Industry ore blocks (1 + 50%) and can stand in for the jaw crusher on sphalerite, bauxite, pentlandite and chromite. The metal press makes plates, rods and gears of Modern Industry's own alloys (stainless steel, alloy steel, superalloy). Galena concentrate gives lead dust in the crusher and lead ingots in the arc furnace.
- **Fuels**: the diesel generator burns Modern Industry diesel and fuel oil; Modern Industry boilers and the gas turbine burn IE biodiesel (36 kJ/mB); Modern Industry coal tar counts as creosote, so it can treat wood.
- **Excavator**: IE mineral veins already deplete by default (server config excavator_yield), matching Modern Industry's finite deposits, so nothing is changed.
- **MI Balanced**: crusher and arc furnace ore processing gives 1.5 per ore (1 + 50%), raw ore 1:1 and raw blocks 1:9; unrelated byproducts (such as nickel dust from iron ore) stay.

### Applied Energistics 2

Read-only, with no balance tiers:

- **Reading the ME network**: an inventory sensor or logistics funnel placed against any block on an ME network (cable, drive, energy cell and so on) sees the whole network's items. So does the PLC's `inventory_count`, which charges the instruction budget by the number of item types. An unpowered network reads as nothing. Modern Industry never takes items out of the ME network.
- **Materials**: the jaw crusher turns certus quartz crystals or certus quartz dust into quartz sand (1:1); Modern Industry's metallurgical silicon and polysilicon stand in for AE2 silicon when inscribing silicon circuits.

## 7.6 Safety

The client config `config/mi-client.toml` only changes what you see on your own machine: `units.temperature` is `CELSIUS` (°C) or `KELVIN` (K) and `units.pressure` is `BAR` or `KPA`, used in screens, tooltips, JEI and Jade; `render.detail` is `FULL`, `REDUCED` (half the machine particles) or `MINIMAL` (fewest particles, shafts do not spin) for busy bases that drop frames; `render.waterTint` turns off water pollution tinting.

Running plants glow, smoke, spark and vent steam, and they are dangerous up close (creative mode is unaffected; the server config `hazards` turns this off and `hazardDamageMultiplier` scales the damage):

| Touching | Effect |
|---|---|
| A running furnace, boiler, arc furnace, gas turbine or petrochemical plant | Burns and sets you on fire (fire resistance protects) |
| A running substation, converter station or battery station | Electric shock: damage, knockback, slowness |
| A live HV / EHV conductor (bare wire) | Severe shock: more damage, slowness and weakness. LV and MV cables are insulated and safe; dead conductors are safe |
| Superconducting cable | Liquid-nitrogen cold, freezing |
| A running crusher, rolling stand, turbine and so on, or a spinning shaft | Caught in machinery: damage and knockback |
| Molten metal | Like lava: burns and sets you on fire |
| Acids (sulfuric acid, vanadium electrolyte and so on) / caustic soda | Chemical burns with poison / weakness (armor does not help) |
| Solvents (naphtha, photoresist) / crude oil, heavy oil, coal tar | Nausea / sticky slowness |

Breaker trips, burnt-out devices, AC/DC shorts and unsynchronized closures throw sparks and smoke. Running controllers have animated screens and blinking lamps, shafts turn at their actual speed, and motor and blower fans spin.

![Running plants at night](img/effects_night.png)

## 8 World Generation

- **Ore deposits**: sphalerite, bauxite (shallow), fluorite (deep, rare), rock salt (dry biomes only), limestone, chromite (deep) and pentlandite (mid-deep). Deposits gather into large bodies in rare chunks, suited to a concentrator mining at scale rather than scattered hand mining. Vanilla iron and copper ore remain as low-grade early sources.
- **Deepslate ores**: the part of a deposit that lies in deepslate uses a deepslate variant (for example Deepslate Magnetite Ore). It drops the same as the stone variant, one grade higher (lean counts as medium, medium as rich), and needs an iron pickaxe.
- **Mining tiers**: sphalerite, bauxite, fluorite, rock salt, bituminous coal, cryolite and Nether sulfur need a stone pickaxe; magnetite, hematite, cassiterite, chalcopyrite and every deepslate ore need iron; chromite, pentlandite and End sperrylite need diamond. Stainless and alloy steel need chromium and nickel, so they come after a diamond pickaxe.
- **Nether sulfur deposits**: native sulfur in netherrack around the lava sea, mined with a stone pickaxe. The copper-zinc plant's furnace burns it straight to sulfur dioxide, 1000 mB per piece with no coal, twice the yield of roasting sulfur concentrate.
- **End platinum-group deposits**: sparse, small deposits of sperrylite in the end stone of the outer End islands; diamond pickaxe. Platinum-group processing comes in a later version.
- **Existing worlds**: deepslate ores and the Nether and End deposits appear only in newly generated chunks; chunks already generated stay as they are.
- **Oil reservoirs**: see the petrochemicals section; find them with the prospector.

## 9 Known Limitations

- The chemical reactor can still be built on its own for titanium, catalysts, reagents, copper-clad boards and other chemicals; polymerization is now part of the petrochemical plant.
- Structured Text has no user-defined functions or string variables: reuse logic through function blocks and write device names straight into the program. The diagram view shows only the first line of an ST block.
- Ilmenite, rutile and zircon come from MI: Physics; titanium in Core comes only from vanadium-titanium slag.
- There are no item pipes (items move by conveyor, robotic arm and hopper), and AC grid frequency follows generator speed without simulating frequency swings under sudden load changes.
- No built-in production planning, scheduling or ready-made control programs: the factory controller only provides data and instructions.
