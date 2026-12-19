![Modern Industry](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/publish/modrinth/banner.png)

# Modern Industry

**Modern Industry** is a foundation industry mod built around multiblock plants, real processes and production chains that have to be planned. Ores need to be crushed and floated before they go into a blast furnace; steam pressure, temperature and purity matter; power grids have voltage tiers, line losses, AC and DC, and generators that must be synchronized before you close the breaker.

![Blocks](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/docs/img/blocks.png)

## What's inside

**Multiblock plants.** Fixed, modular (1 to 16 segments) and combined structures that form in any facing, break when a member is removed and recover when repaired. Right-click any block of a structure with the wrench to form it or see what is missing, and Jade shows the plant status on any of its blocks. Item and fluid ports are optional: every plant has a small internal store you can fill by hand. Every plant shows its status and the reason it stopped. JEI and EMI show a rotatable 3D build preview with a layer view and material list; the in-game manual can project the outline into the world.

**Metallurgy.** Jaw crusher, grinding and flotation, coke oven, blast furnace with hot-blast stove, converter, electric arc furnace, direct-reduction shaft furnace and a continuous casting and rolling line (ingots, plates, rods, wire, pipe). Copper-zinc smelter with acid plant and electrolysis, alumina refinery and aluminum pot lines, chromium and nickel, stainless and alloy steel, superalloy and investment casting. Heat treatment, forge press and drawing bench; scrap shredding with magnetic and eddy-current separation; tungsten and carbide tools from ancient debris (wolframite), platinum-group metals from sperrylite. Furnace linings, rolls, electrodes and turbine blades wear out and are repaired by hand.

![Ironworks](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/publish/modrinth/gallery/13_ironworks.png)

**Power.** Coal boilers, steam turbines with governors and overspeed trips, gas turbines with heat-recovery boilers (combined cycle), lead-acid, flow-battery, flywheel and supercapacitor storage, thermoelectric generators, superconducting cable. LV, MV, HV, EHV and UHV grids (up to a 1 GW substation) with I²R line losses, breakers, overvoltage protection, generator reverse power and under-frequency load shedding.

**AC/DC grids and synchronization.** Grids are AC or DC depending on their sources, and wiring the wrong kind has consequences. Rectifiers, inverters, DC generators, grid-forming inverters and HVDC converter stations. Before two live AC systems are joined, phase, frequency and voltage must match: use a synchroscope, a sync-check relay and generator protection, or pay for an unsynchronized closure. Phasor measurement units compare the phase of distant grids. Rated frequency (50 or 60 Hz) is a world game rule.

![Synchroscope](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/docs/img/acdc_synchroscope.png)

**Chemistry and electronics.** Oil wells and reservoirs, a petrochemical plant (distillation, cracking and polymerization), Haber-process ammonia, reactors with agitators, heating jackets, cooling coils and relief valves. Silicon refining, crystal pullers, cleanroom wafer lines, integrated circuits and GaN white LEDs.

**Machining and assembly.** A machining center with lathe, mill, drill and grinder modules, and modular assembly lines with robots, welders and inspection stations.

**Control and logistics.** Sensors for temperature, pressure, level, flow, speed and inventory; a rule-based controller; a programmable controller with ladder logic, function blocks (timers, counters, PID, alarms), sequential function charts and Structured Text with arrays, plus program cards and a handheld network monitor; a factory controller with an order book; telemetry boards. Belts in three speeds, sorters, robot arms, logistics hoppers, pipes, pumps, gas compressors and high-pressure pipe.

![PLC](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/docs/img/plc_diagram.png)

**Environmental engineering.** Air, water and soil pollution per chunk that spreads and decays and affects crops, animals and pumps. Stacks and outfalls, flue gas scrubber, water treatment plant, tailings pond, seawater intake, environmental monitor and soil conditioner. Pressure vessels need safety valves, or they block and eventually burst.

![Environmental engineering](https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/main/publish/modrinth/gallery/14_environment.png)

**Building and progression.** Engineering blueprints project a structure into the world and mark wrong blocks; an auto builder fills it in from a chest. Clean rooms, an industrial chunk loader, a reverse engineering lab with research topics, seven advancement tabs (T0 to T6), loot and villager trades. Everything except maintenance and mining can run fully automatically.

**World generation.** Large ore deposits that span chunks, in three grades, with deepslate variants, Nether sulfur and End platinum-group deposits, and underground oil reservoirs found with a surveyor.

## Optional compatibility

- **Create, Mekanism, Immersive Engineering**: deep integration (shared materials and recipes, power coupler for Create stress, public-API chemical interfaces with fluid-state filtering for Mekanism, and world-creation balance presets: **original**, **Modern Industry balance** (default), or **custom**).
- **Applied Energistics 2 & Refined Storage 2**: read-only inventory for sensors and PLCs.
- **Petroleum, Metallurgy & Tech Add-ons**: bidirectional oil, gas and fuel interop with **Immersive Petroleum**, **Create: Diesel Generators**, **Create: TFMG**, **PneumaticCraft: Repressurized** and **Create: Liquid Fuel**; metallurgy, crushing, plastics and biofuel interop with **Create: Metallurgy**, **Ender IO**, **Industrial Foregoing** and **Oritech**.
- **Modpack Tools & Unification**: **KubeJS** (`mi:process` typed schema), **Almost Unified** support, and data-driven ingot unification across **Create**, **Mekanism**, **Immersive Engineering**, **Create: Metallurgy**, **Oritech**, **All The Ores** and **FTB Materials**.
- **Power, Logistics & Protection**: the grid-tie converter bridges Modern Industry grids with FE mods (**Powah**, **Flux Networks**, **Create C&A**, **Create: New Age**, **Mekanism Generators**, **Extreme Reactors**, **NuclearCraft**); **Pipez**, **LaserIO**, **Integrated Dynamics/Tunnels**, **XNet**, **Modular Routers**, **SFM**, **Functional Storage** and **Sophisticated Storage** are tested; multiblock members are protected against **Carry On** and **Building Gadgets 2**.
- **Viewers & Guides**: **JEI**, **EMI** (native plugin), **Jade**, **Ponder** and **Patchouli** (in-game manual in English and Chinese) are supported.

None of these are required.

## For addon authors

The `mi-api` artifact (0.6.0) exposes ports, fluid state, inventory and reservation, PLC extension instructions, current types, vessel strength and registration of your own multiblock controllers. See the repository README.

## Requirements

Minecraft 1.21.1, NeoForge 21.1.268 or newer. Install on both client and server.

## License

LGPL-3.0-only.

## Links

- Source and issues: https://github.com/MuXue1230-owo/ModernIndustry
- Player manual: https://github.com/MuXue1230-owo/ModernIndustry/blob/main/docs/manual.en.md
- Mod compatibility matrix: https://github.com/MuXue1230-owo/ModernIndustry/blob/main/docs/compat.md
