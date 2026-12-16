# Facility Introductions (handwritten)

One paragraph per facility: what it does in the production chain, when to build it, and what to watch out for. `tools/gen_manual.py` puts each paragraph at the top of its section in the facility reference, and it is also the first page of the facility's entry in the in-game manual. Headings must match manual-reference.en.md exactly.

## Brick Furnace

The first multiblock in the mod, and it runs on plain coal or charcoal. Crushed iron and copper ore from the hand crusher smelt into ingots here, and crushed copper with crushed tin goes straight to bronze. It tops out around 1150 °C, so it can't make steel; once the blast furnace is up it mostly bakes bricks and slag cement.

## Coke Oven

Turns coal into coke, with coal tar and coke oven gas on the side. The blast furnace only burns coke, so build this first, and add sections to speed it up. Keep the coal tar: carbon anodes and electrodes need it later.

## Blast Furnace

Iron concentrate, coke and limestone go in; molten pig iron and slag come out. Pair it with a hot blast stove that burns the furnace's own gas and blows hot air back in: the same charge runs half again as fast and uses one less coke. The refractory lining wears out over time, so keep spare bricks.

## Hot Blast Stove

The blast furnace's partner. It burns blast furnace gas and sends hot blast back into the furnace. It makes nothing on its own; it just makes the furnace faster and cheaper on coke. Spare gas can go to a boiler.

## Converter

Blows compressed air through molten pig iron to burn off the carbon, which gives you molten steel and your first steel ingot. Add a piece or two of scrap to get more steel per blow. Send the steel on to the casting and rolling line for ingots, plates, rods, wire and pipe.

## Electric Arc Furnace

Melts its charge with electricity. Three main jobs: remelting scrap, making stainless and alloy steel, and melting aluminum. It draws a lot of power, hundreds of kW for a heat of alloy steel, so check your grid before you start it.

## Jaw Crusher

The hand crusher, automated: give it a shaft and it crushes ore on its own, and it can also grind ingots and plates back down for recycling. Crushed ore is the start of flotation and smelting, so this is usually the first machine you put on power.

## Grinding & Flotation Plant

Grinds crushed ore with water and floats off the concentrate, leaving tailings. Pine oil or flotation reagent raises the yield; copper ore also gives sulfur concentrate, and bauxite gives a little gallium slag. Pipe the tailings and waste water to a tailings pond and a water treatment plant.

## Copper-Zinc Plant

Takes copper and zinc concentrate straight to high-purity copper and zinc. The head is a coal-fired smelter and every section adds an electrolytic cell. Smelting gives off sulfur dioxide; pipe it to a sulfuric acid plant instead of venting it.

## Sulfuric Acid Plant

Passes sulfur dioxide and compressed air over a vanadium catalyst bed to make sulfuric acid. Electrolysis, alumina and the chemical reactor all use acid, so it pays to build one next to the copper-zinc plant.

## Electrolysis Plant

Splits brine into caustic soda, chlorine and hydrogen, and refines crude copper anodes into high-purity copper. The chlor-alkali trio feeds the rest of the chemistry: caustic to the alumina refinery, hydrogen to direct reduction and ammonia.

## Alumina Refinery

Leaches alumina out of bauxite concentrate with caustic soda and steam, leaving red mud. It also makes cryolite from fluorite, alumina and sulfuric acid, which the aluminum potline needs as flux. Send the red mud to a tailings pond.

## Aluminum Reduction Potline

Alumina dissolves in molten cryolite, current runs through it, aluminum collects at the cathode and the carbon anode slowly burns away. Production stops if the pot drops below 920 °C, so give it a steady supply or storage. Send the cell fumes to a flue gas scrubber.

## Continuous Caster

The first machine of the casting and rolling line: it casts molten steel, aluminum and other metals into strand. Behind it, link 0–6 rolling stands, a flying shear and a coiler in order; if the order is wrong it won't start casting.

## Rolling Stand

Rolls the cast strand into plate, rod, wire and pipe. The rolls wear out, and heat-treated rolls last longer. A line takes up to 6 stands.

## Flying Shear

Cuts the moving strand to length on the rolling line, for ingots, plates and rods. It sits after the rolling stands and before the coiler.

## Coiler

The last machine on the rolling line; it coils finished wire and pipe. A line that only makes ingots and plates can leave it out.

## Machining Center

Turns plate and rod into gears, bearings, shafts and pump casings with lathe, mill, drill and grinder modules. Different parts need different module combinations. Tools wear, so check their life before a long run, and send used cutting fluid to water treatment.

## Assembly Station

Puts parts and electronics together into control boards, motors, pumps and other finished goods. Advanced recipes need a technical dossier, which is not used up.

## Small Coal Boiler

Your first steam: burns coal, charcoal or blast furnace gas and makes 10 bar low-pressure steam. Low-pressure steam drives the small steam engine, which is where hand cranking ends and automation starts. Copper pipe is fine for it.

## Large Coal Boiler

Makes 40 bar superheated high-pressure steam for the steam turbine generator. High-pressure steam needs steel pipe; copper pipe will burst. Use treated water from the water treatment plant if you can.

## Steam Turbine Generator

Turns boiler steam into electricity and is the main power source of most factories. More rotor stages mean more power. Forged steel rotors are stronger and spin faster than iron ones. It produces MV power, so you need a substation to step it down for ordinary facilities.

## Substation

Steps MV down to LV, or the other way, linking grids at two voltage levels. Most facilities run on LV, so there is nearly always a substation between your generators and your machines.

## Fluid Tank

Stores fluids, 16 m³ per section. A tank can't vent on its own: without a safety valve, a full tank blocks its inlet, and forcing more in past its burst pressure ruptures it. Put a safety valve on any tank that matters.

## Oil Pump

Build it over an oil reservoir and give it a shaft or LV power to pump crude. After 90% is extracted, output drops to 10%, but it never runs dry. Use the prospector to find a reservoir first.

## Basic Petrochemical Plant

Crude oil goes through the atmospheric still and the tray column, which separates naphtha, diesel, fuel oil and the other cuts; the head also cracks ethylene and propylene. Each tray can have one side draw, so open an outlet at the tray for the cut you want.

## Chemical Reactor

The general-purpose vessel of the chemical industry: ammonia, flotation reagent, tungsten chemistry, synthetic rubber and vanadium electrolyte all happen here. Many recipes need a heating jacket or cooling coil module. Its safety valve is set to 20 bar; if the feed pressure is higher it vents instead of charging.

## Direct Reduction Furnace

Reduces iron concentrate to sponge iron with hydrogen or natural gas, with no blast furnace and no coke; the sponge iron then goes to the arc furnace. It also reduces tungsten oxide to tungsten powder. This is the second steelmaking route, and far cleaner.

## HV Substation

Steps between MV and HV. Once the factory spreads out, send power long distances at HV for much lower losses and step it down where it's used.

## Crystal Puller

Melts polysilicon in a fused quartz crucible and slowly pulls a single-crystal silicon boule. The boule is sliced into wafers for the wafer fab. Each pull uses a new crucible.

## Wafer Fab

Builds integrated circuits, LED chips and high-speed processors on silicon wafers; the heart of the electronics industry. High-end chips need the matching technical dossier, which is not used up.

## Battery Storage Station

One layer of battery modules per section. It charges when power is available and discharges when it isn't, which protects facilities like the aluminum potline from outages and helps with peak demand. The controller reads state of charge in %.

## Gas Turbine

Burns natural gas, fuel gas, hydrogen or fuel oil for power; quick to start and powerful. Don't waste the hot exhaust: a heat recovery boiler behind it makes steam, and together they form a combined cycle. The turbine blades wear, so keep superalloy blades on hand.

## Heat Recovery Boiler

Takes the gas turbine's hot exhaust and makes superheated high-pressure steam without burning anything. Paired with a gas turbine as a combined cycle, the same fuel gives a lot more power.

## Precision Casting Furnace

Pours molten superalloy into ceramic shells to cast turbine blades, and can also cast superalloy ingots. Gas turbine blades can only come from here.

## Flow Battery Station

Large-scale storage: capacity depends on how much vanadium electrolyte you fill it with, up to 800 MJ per section. It is a little less efficient than battery modules but holds much more. Make vanadium electrolyte in the chemical reactor from vanadium pentoxide and sulfuric acid.

## EHV Substation

Steps between HV and EHV. EHV lines carry large amounts of power over long distances, which suits connecting remote power plants to the main factory.

## UHV Substation

The top level of the grid, stepping EHV up to UHV. It needs arc contacts and UHV breakers, so it is a late-game facility.

## Rectifier Station

Converts AC to DC at the same voltage level. DC machines, batteries and DC transmission draw from it.

## Inverter Station

Converts DC to AC and feeds an existing AC grid. It is grid-following only: a generator or grid-forming inverter must already be running on that grid, or it outputs nothing.

## Grid-Forming Inverter

Converts DC to AC like the inverter station, but it can establish a grid on its own without a generator. An island grid powered only by batteries or flow batteries needs one.

## DC-DC Converter

Converts between DC grids at different voltage levels.

## HVDC Converter Station

Put one at each end of a DC link, one rectifying and one inverting; switch with the wrench. AC losses grow with line length, and past roughly 2000 blocks DC is the better deal.

## Heat Treatment Furnace

Heat-treats tools, jaw plates, drawing dies and rolls at 820–950 °C. Water quench and temper is the usual choice; brine quench is harder but brittle; burying the part in sand and cooling slowly anneals it and removes the previous treatment. Lathes, mills and similar machines need quenched and tempered tools.

## Forge Press

Driven by a shaft, it forges ingots straight into plates without a whole rolling line, and forges steel rod and plate into forged steel rotors. Early on, when you just need plates, it is much cheaper than a rolling line.

## Drawing Bench

Draws ingots into rods and rods into wire. Drawing dies wear, and carbide dies last far longer than plain ones. All the copper wire for cables comes from here.

## Flue Gas Scrubber

Washes sulfur dioxide and dust out of flue gas with limestone and water, giving gypsum. Cell fumes and hot exhaust can both be piped in and released clean, so pollution doesn't spread.

## Water Treatment Plant

Cleans waste water, oily water and spent cutting fluid back into water, with sludge for the tailings pond. Clean water goes back to the boilers and flotation, so your water use can run in a loop.

## Tailings Pond

Stores tailings, red mud, ash, arc furnace dust and other waste, slowly releasing a little water. Without one, that waste fills your chests or piles up on the ground.

## Cubic Press

Six anvils press graphite with an iron-nickel catalyst at high temperature to make industrial diamond, and the catalyst often survives. Diamond goes into drawing dies, wire saws and tools.

## Seawater Intake

A full wall of seaglass intake screens on the back sits in the sea; with all 9 screens wet it draws 4500 mB of seawater per second. It only works in ocean or beach biomes, and stops when the chunk's water becomes moderately polluted.

## Reverse Engineering Lab

Takes a Nether Star and a real object and, through sectioning, microscopy and spectrometry, produces the matching technical dossier. Every dossier that high-end recipes need starts here. Each run uses a lot of power.

## Small Steam Engine

The earliest engine: takes low- or high-pressure steam and outputs mechanical power at its shaft port, just right for a jaw crusher or a DC generator. It isn't very efficient, and most of the exhaust steam condenses to water you can send back to the boiler.

## Steam Hammer

Hammers ingots into plates with low-pressure steam; no shaft and no electricity needed. Before you have a grid, it is the easiest way to make plates.

## Stationary Mining Rig

A modular multiblock miner positioned beside an ore deposit. Configure its box via PLC (`.x0`/`.x1`/`.z0`/`.z1` up to ±16 blocks, `.ymin`/`.ymax` down to bedrock) and mode (`.mode = 0` selective mining of `#c:ores` and limestone; `.mode = 1` full excavation routing waste rock to the byproduct output port). Installing 1–4 drill segments sets the break rate (1–4 blocks/tick). Draws electric or mechanical energy by block hardness, wears cutter picks replaced through a maintenance port, and halts with a flooded alert on fluid sources until drained.

## Hand Crusher (single block)

Your first machine: put ore on it and right-click the crank until it produces crushed ore. Crushed ore smelts into more ingots than raw ore, so it is worth cranking even by hand. Automate it later with the jaw crusher.
