Major modpack & ecosystem compatibility release for Minecraft 1.21.1 / NeoForge 21.1.268 (`mi-api` remains at `0.6.0`; direct upgrade from `0.3.x`).

### Viewers & Pack Tools
- **Native EMI plugin**: standalone EMI integration (all process categories, 3D multiblock structures, workstation links, exclusion areas, unified item hiding) with automatic JEI deduplication
- **KubeJS 2101**: typed `mi:process` `RecipeSchema` with field hints and codec validation
- **Data-driven output unification**: reloadable `unification.json` covering 10 overlapping ingots (zinc, brass, steel, lead, tin, bronze, aluminum, nickel, platinum, tungsten) across Create, Mekanism, IE, Create: Metallurgy, Oritech, All The Ores, and FTB Materials, plus 34 mutually-exclusive 1:1 conversion recipes and an Almost Unified example config

### Mod Interop & Protection
- **Refined Storage 2**: read-only `InventoryApi` provider for sensors and PLCs (parallel to AE2)
- **Mekanism**: switched to pure public `mekanism:chemical_handler` API with data-driven `mekanism_chemicals.json` and default-state fluid filtering
- **5 Petroleum & Gas Add-ons (C2)**: `fluid_tag` recipe support, 14 `c:` fluid tags, and bidirectional interop with Immersive Petroleum, Create: Diesel Generators, Create: TFMG, PneumaticCraft: Repressurized, and Create: Liquid Fuel
- **Non-Oil Tech & Metallurgy (C2)**: Create: Metallurgy (160 mB casting ↔ 90 mB rolling line arbitrage-free interop), Ender IO (SAG milling, basic alloys, quartz sand), Industrial Foregoing (one-way `c:plastics` & `c:biofuel`), and Oritech materials/chemicals, backed by 25 industrial `c:` tags
- **Multiblock Relocation Protection**: all 113 `#mi:multiblock_members` protected against pistons, Create contraptions, AE2 Spatial IO, Mekanism Cardboard Box, Carry On, and Building Gadgets 2
- **C3 Ecosystem Verification**: GameTest-verified across Powah, Flux Networks, Create C&A, Create: New Age, Mekanism Generators, Extreme Reactors 2, NuclearCraft: Neoteric, Pipez (preserves temperature/pressure/purity `DataComponent`s), LaserIO, Integrated Dynamics/Tunnels, XNet, Modular Routers, SFM, Functional Storage, and Sophisticated Storage

### Stability
- Adapter exception isolation (`LinkageError` / `RuntimeException`), `CreateCompat` block registration decoupled from config toggles, and 3 cross-mod arbitrage loops closed via linear programming checks

Full changelog: https://github.com/MuXue1230-owo/ModernIndustry/blob/main/CHANGELOG.md
