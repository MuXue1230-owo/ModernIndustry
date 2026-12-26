# Facility Reference

Look up a controller to find its dimensions, required ports and recipes. Each recipe lists the inputs and outputs per batch. For your first build, see the [player manual](manual.en.md).

## Brick Furnace

The first multiblock in the mod, and it runs on plain coal or charcoal. Crushed iron and copper ore from the hand crusher smelt into ingots here, and crushed copper with crushed tin goes straight to bronze. It tops out around 1150 °C, so it can't make steel; once the blast furnace is up it mostly bakes bricks and slag cement.

- Structure: 3×3×3 (W×D×H); controller: Brick Furnace Controller
- Ports: Item 0–3, Heat 0–2
- Thermal: target 1150 °C, max heating 40 kW, fuel: Coal, Charcoal, Coke

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Crushed Copper Ore ×3 + Crushed Tin Ore ×1 | Bronze Ingot ×4 | 30 s | — | ≥1100 °C |
| Slag Powder ×2 + Limestone ×1 | Slag Cement ×4 | 20 s | — | ≥1100 °C |
| Slag Powder ×2 + Ash ×2 | Slag Cement ×4 | 20 s | — | ≥1100 °C |
| Crushed Copper Ore ×1 | Copper Ingot ×1 | 10 s | — | ≥1100 °C |
| Quartz Sand ×4 | Glass ×6 | 10 s | — | ≥1100 °C |
| Crushed Iron Ore ×1 | Iron Ingot ×1 | 10 s | — | ≥1100 °C |
| Pig Iron Ingot ×1 | Iron Ingot ×1 + Slag ×1 (20%) | 20 s | — | ≥1100 °C |
| Red Mud ×4 + Clay Ball ×1 | Bricks ×2 | 10 s | — | ≥1000 °C |
| Blaze Powder ×2 + Copper Plate ×1 | Thermoelectric Leg ×4 | 10 s | — | ≥900 °C |
| Crushed Tin Ore ×1 | Tin Ingot ×1 | 10 s | — | ≥1100 °C |
| Ammonium Paratungstate ×1 | Tungsten Oxide ×1 | 10 s | — | ≥700 °C |

## Coke Oven

Turns coal into coke, with coal tar and coke oven gas on the side. The blast furnace only burns coke, so build this first, and add sections to speed it up. Keep the coal tar: carbon anodes and electrodes need it later.

- Structure: Modular: head + chamber 1–12 + tail, cross-section 3×5; controller: Coke Oven Controller
- Ports: Item 0–6, Fluid 0–4, Heat 0–2
- Thermal: target 1050 °C, max heating 200 kW, fuel: Coal

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Coke Dust ×4 + Coal Tar 100 mB | Prebaked Carbon Anode ×2 | 120 s | — | ≥1000 °C |
| Coke Dust ×4 + Coal Tar 100 mB | Carbon Electrode ×2 | 120 s | — | ≥1000 °C |
| Coal ×8 | Coke ×6 + Coal Tar 250 mB + Coke Oven Gas 600 mB | 60 s | — | ≥1000 °C |
| Bituminous Coal ×8 | Coke ×7 + Coal Tar 300 mB + Coke Oven Gas 700 mB | 60 s | — | ≥1000 °C |
| Logs (burnable) ×8 | Charcoal ×4 + Pine Oil 400 mB + Coke Oven Gas 200 mB | 30 s | — | ≥400 °C |

## Blast Furnace

Iron concentrate, coke and limestone go in; molten pig iron and slag come out. Pair it with a hot blast stove that burns the furnace's own gas and blows hot air back in: the same charge runs half again as fast and uses one less coke. The refractory lining wears out over time, so keep spare bricks.

- Structure: 5×5×11 (W×D×H); controller: Blast Furnace Controller
- Ports: Item 0–4, Fluid 0–4, Heat 0–2, Maintenance 0–1
- Thermal: target 1500 °C, max heating 2000 kW, fuel: Coke
- Wear part: Refractory Bricks ×32, lasts 100 hours of running

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Iron Concentrate ×8 + Coal Coke ×3 + Limestone ×2 + Hot Blast 1600 mB (≥800 °C) | Slag ×2 + Molten Pig Iron 1152 mB + Blast Furnace Gas 2000 mB | 6.7 s | — | ≥1200 °C |
| Iron Concentrate ×8 + Coal Coke ×4 + Limestone ×2 | Slag ×2 + Molten Pig Iron 1152 mB + Blast Furnace Gas 2000 mB | 10 s | — | ≥1200 °C |
| Raw Iron ×8 + Coal Coke ×4 + Limestone ×2 | Slag ×2 + Molten Pig Iron 2304 mB + Blast Furnace Gas 2000 mB | 10 s | — | ≥1200 °C |

## Hot Blast Stove

The blast furnace's partner. It burns blast furnace gas and sends hot blast back into the furnace. It makes nothing on its own; it just makes the furnace faster and cheaper on coke. Spare gas can go to a boiler.

- Structure: 3×3×7 (W×D×H); controller: Hot Blast Stove Controller
- Ports: Fluid 0–4

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Blast Furnace Gas 1000 mB | Hot Blast 1000 mB | 4 s | — | — |

## Converter

Blows compressed air through molten pig iron to burn off the carbon, which gives you molten steel and your first steel ingot. Add a piece or two of scrap to get more steel per blow. Send the steel on to the casting and rolling line for ingots, plates, rods, wire and pipe.

- Structure: 5×5×6 (W×D×H); controller: Converter Controller
- Ports: Item 0–3, Fluid 0–5

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Molten Pig Iron 1296 mB (≥1200 °C) + Compressed Air 4000 mB | Steel Slag ×1 + Molten Steel 1296 mB | 20 s | — | — |
| Steel Scrap ×1 + Molten Pig Iron 1296 mB (≥1200 °C) + Compressed Air 4000 mB | Steel Slag ×1 + Molten Steel 1440 mB | 20 s | — | — |
| Steel Scrap ×2 + Molten Pig Iron 1296 mB (≥1200 °C) + Compressed Air 4000 mB | Steel Slag ×1 + Molten Steel 1584 mB | 20 s | — | — |
| Molten Pig Iron 1152 mB (≥1200 °C) + Compressed Air 4500 mB | Iron Ingot ×8 + Steel Slag ×1 | 20 s | — | — |

## Electric Arc Furnace

Melts its charge with electricity. Three main jobs: remelting scrap, making stainless and alloy steel, and melting aluminum. It draws a lot of power, hundreds of kW for a heat of alloy steel, so check your grid before you start it.

- Structure: 5×5×5 (W×D×H); controller: Electric Arc Furnace Controller
- Ports: Item 0–4, Fluid 0–2, Energy 1–1, Maintenance 0–1
- Wear part: Carbon Electrode ×3, lasts 60 batches

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Steel Ingot ×8 + High-Carbon Ferrochrome ×1 | Slag ×1 + Molten Alloy Steel 1152 mB | 40 s | 600 kW electric | — |
| Alloy Steel Scrap ×9 | Slag ×1 + Molten Alloy Steel 1296 mB | 40 s | 600 kW electric | — |
| Aluminum Scrap ×9 | Molten Aluminum 1296 mB | 12 s | 100 kW electric | — |
| Brass Scrap ×9 | Slag ×1 + Molten Brass 1296 mB | 40 s | 600 kW electric | — |
| Bronze Scrap ×9 | Slag ×1 + Molten Bronze 1296 mB | 40 s | 600 kW electric | — |
| Tungsten Carbide Powder ×4 + Steel Rod ×2 | Carbide Cutter Pick ×4 | 20 s | 400 kW electric | — |
| Tungsten Carbide Powder ×6 + Nickel Dust ×1 + Steel Plate ×1 | Carbide Drawing Die ×2 | 20 s | 400 kW electric | — |
| Tungsten Carbide Powder ×4 + Nickel Dust ×1 | Cemented Carbide Tool ×2 | 20 s | 400 kW electric | — |
| Copper Scrap ×9 | Molten Copper 1296 mB | 20 s | 200 kW electric | — |
| Cryolite ×4 | Molten Cryolite 1000 mB | 10 s | 60 kW electric | — |
| Crushed Chromite ×2 + Coal Coke ×1 | High-Carbon Ferrochrome ×1 + Slag ×1 | 20 s | 400 kW electric | — |
| Coal Coke ×4 | Graphite ×2 | 30 s | 500 kW electric | — |
| Iridium Dust ×4 | Iridium Ingot ×4 | 20 s | 400 kW electric | — |
| Iron Scrap ×9 | Slag ×1 + Arc Furnace Dust ×1 (50%) + Molten Iron 1296 mB | 40 s | 600 kW electric | — |
| Quartz Sand ×4 + Coal Coke ×2 | Metallurgical Silicon ×2 | 30 s | 500 kW electric | — |
| Pig Iron Scrap ×9 | Slag ×1 + Arc Furnace Dust ×1 (50%) + Molten Pig Iron 1296 mB | 40 s | 600 kW electric | — |
| Platinum Dust ×4 | Platinum Ingot ×4 | 20 s | 400 kW electric | — |
| Nether Quartz ×4 | Fused Quartz Crucible ×1 | 20 s | 400 kW electric | — |
| Rhodium Dust ×4 | Rhodium Ingot ×4 | 20 s | 400 kW electric | — |
| Basalt ×4 + Limestone ×1 | Rock Wool ×8 | 20 s | 400 kW electric | — |
| Sponge Iron (DRI) ×9 | Slag ×1 + Molten Steel 1296 mB | 40 s | 500 kW electric | — |
| Steel Ingot ×6 + High-Carbon Ferrochrome ×2 + Nickel Ingot ×1 | Slag ×1 + Molten Stainless Steel 1296 mB | 40 s | 600 kW electric | — |
| Stainless Steel Scrap ×9 | Slag ×1 + Molten Stainless Steel 1296 mB | 40 s | 600 kW electric | — |
| Steel Scrap ×9 | Slag ×1 + Arc Furnace Dust ×1 (50%) + Molten Steel 1296 mB | 40 s | 600 kW electric | — |
| Nickel Ingot ×6 + High-Carbon Ferrochrome ×2 + Aluminum Ingot ×1 | Slag ×1 + Molten Superalloy 1296 mB | 40 s | 600 kW electric | — |
| Superalloy Scrap ×9 | Molten Superalloy 1296 mB | 40 s | 600 kW electric | — |
| Titanium Sponge ×2 + Tin Ingot ×1 + Copper Ingot ×1 | Ti-Sn Superconducting Wire ×4 | 30 s | 600 kW electric | — |
| Tin Scrap ×9 | Slag ×1 + Molten Tin 1296 mB | 40 s | 600 kW electric | — |
| Aluminum Dust ×2 + Titanium Tetrachloride 500 mB | Titanium Sponge ×2 + Slag ×1 | 20 s | 400 kW electric | — |
| Tungsten Dust ×4 + Graphite ×1 | Tungsten Carbide Powder ×4 | 20 s | 400 kW electric | — |
| Tungsten Dust ×4 | Tungsten Ingot ×4 | 20 s | 500 kW electric | — |
| Titanium Sponge ×4 + Tin Ingot ×2 + Copper Ingot ×2 + Technical Dossier (Zoned wire stabilization) (not consumed) ×1 | Ti-Sn Superconducting Wire ×8 | 54 s | 650 kW electric | — |
| Titanium Sponge ×8 + Tin Ingot ×4 + Copper Ingot ×3 + Technical Dossier (Copper-saving stabilization) (not consumed) ×1 | Ti-Sn Superconducting Wire ×16 | 120 s | 600 kW electric | — |
| Titanium Sponge ×4 + Tin Ingot ×2 + Copper Ingot ×2 + Technical Dossier (Rapid wire stabilization) (not consumed) ×1 | Ti-Sn Superconducting Wire ×8 | 42 s | 900 kW electric | — |
| Worn Cutter Pick ×4 | Slag ×1 + Molten Steel 288 mB | 20 s | 600 kW electric | — |
| Worn Drawing Die ×4 | Slag ×1 + Molten Steel 288 mB | 20 s | 600 kW electric | — |
| Worn Jaw Plate ×2 | Slag ×1 + Molten Steel 576 mB | 20 s | 600 kW electric | — |
| Worn Machining Tool ×4 | Slag ×1 + Molten Steel 288 mB | 20 s | 600 kW electric | — |
| Worn Mill Roll ×2 | Slag ×1 + Molten Steel 576 mB | 20 s | 600 kW electric | — |
| Worn Turbine Blade ×4 | Slag ×1 + Molten Steel 576 mB | 20 s | 600 kW electric | — |
| Zinc Scrap ×9 | Slag ×1 + Molten Zinc 1296 mB | 40 s | 600 kW electric | — |

## Jaw Crusher

The hand crusher, automated: give it a shaft and it crushes ore on its own, and it can also grind ingots and plates back down for recycling. Crushed ore is the start of flotation and smelting, so this is usually the first machine you put on power.

- Structure: 3×3×4 (W×D×H); controller: Jaw Crusher Controller
- Ports: Item 0–2, Shaft 1–1, Maintenance 0–1
- Wear part: Wear-Resistant Jaw Plate ×2, lasts 5000 batches

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Alloy Steel Ingot ×1 | Alloy Steel Dust ×1 | 2 s | 4 kW mechanical | — |
| Alloy Steel Plate ×1 | Alloy Steel Scrap ×1 | 2 s | 4 kW mechanical | — |
| Aluminum Ingot ×1 | Aluminum Dust ×1 | 2 s | 4 kW mechanical | — |
| Aluminum Ore ×1 | Crushed Bauxite ×4 + Gravel ×1 (10%) | 3 s | 2.5 kW mechanical | — |
| Aluminum Plate ×1 | Aluminum Scrap ×1 | 2 s | 4 kW mechanical | — |
| Ancient Debris ×1 | Netherite Scrap ×1 + Crushed Wolframite ×1 | 10 s | 16 kW mechanical | — |
| Bauxite ×1 | Crushed Bauxite ×2 | 2 s | 2.5 kW mechanical | — |
| Brass Ingot ×1 | Brass Dust ×1 | 2 s | 4 kW mechanical | — |
| Brass Plate ×1 | Brass Scrap ×1 | 2 s | 4 kW mechanical | — |
| Bronze Ingot ×1 | Bronze Dust ×1 | 2 s | 4 kW mechanical | — |
| Bronze Plate ×1 | Bronze Scrap ×1 | 2 s | 4 kW mechanical | — |
| Cassiterite ×1 | Crushed Tin Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Chalcopyrite ×1 | Crushed Copper Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Chromite ×1 | Crushed Chromite ×2 | 2 s | 3 kW mechanical | — |
| Coal Coke ×1 | Coke Dust ×2 | 2 s | 4 kW mechanical | — |
| Copper Ingot ×1 | Copper Dust ×1 | 2 s | 4 kW mechanical | — |
| Copper Ore ×1 | Crushed Copper Ore ×4 + Gravel ×1 (10%) | 3 s | 2.5 kW mechanical | — |
| Copper Plate ×1 | Copper Scrap ×1 | 2 s | 4 kW mechanical | — |
| Diamond ×1 | Diamond Dust ×4 | 4 s | 4 kW mechanical | — |
| Hematite ×1 | Crushed Iron Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Industrial Diamond ×1 | Diamond Dust ×2 | 4 s | 4 kW mechanical | — |
| Iridium Ingot ×1 | Iridium Dust ×1 | 2 s | 4 kW mechanical | — |
| Iron Ingot ×1 | Iron Dust ×1 | 2 s | 4 kW mechanical | — |
| Iron Ore ×1 | Crushed Iron Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Iron Plate ×1 | Iron Scrap ×1 | 2 s | 4 kW mechanical | — |
| Magnetite ×1 | Crushed Iron Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Nickel Ingot ×1 | Nickel Dust ×1 | 2 s | 4 kW mechanical | — |
| Nickel Ore ×1 | Crushed Nickel Ore ×4 + Gravel ×1 (10%) | 3 s | 2.5 kW mechanical | — |
| Nickel Plate ×1 | Nickel Scrap ×1 | 2 s | 4 kW mechanical | — |
| Pentlandite ×1 | Crushed Nickel Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Pig Iron Ingot ×1 | Pig Iron Scrap ×1 | 2 s | 4 kW mechanical | — |
| Platinum Ingot ×1 | Platinum Dust ×1 | 2 s | 4 kW mechanical | — |
| Raw Aluminum ×1 | Crushed Bauxite ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Raw Copper ×1 | Crushed Copper Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Raw Iron ×1 | Crushed Iron Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Raw Nickel ×1 | Crushed Nickel Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Raw Zinc ×1 | Crushed Zinc Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Rhodium Ingot ×1 | Rhodium Dust ×1 | 2 s | 4 kW mechanical | — |
| Bucket ×2 | Mixed Scrap ×1 | 3 s | 4 kW mechanical | — |
| Cauldron ×1 | Mixed Scrap ×4 | 3 s | 4 kW mechanical | — |
| Hopper ×1 | Mixed Scrap ×3 | 3 s | 4 kW mechanical | — |
| Iron Bars ×2 | Mixed Scrap ×1 | 3 s | 4 kW mechanical | — |
| Machine Casing ×1 | Mixed Scrap ×2 | 3 s | 4 kW mechanical | — |
| Minecart ×1 | Mixed Scrap ×3 | 3 s | 4 kW mechanical | — |
| Slag ×1 | Slag Powder ×1 | 2 s | 2 kW mechanical | — |
| Sphalerite ×1 | Crushed Zinc Ore ×2 + Gravel ×1 (10%) | 2 s | 2.5 kW mechanical | — |
| Stainless Steel Ingot ×1 | Stainless Steel Dust ×1 | 2 s | 4 kW mechanical | — |
| Stainless Steel Plate ×1 | Stainless Steel Scrap ×1 | 2 s | 4 kW mechanical | — |
| Steel Ingot ×1 | Steel Dust ×1 | 2 s | 4 kW mechanical | — |
| Steel Plate ×1 | Steel Scrap ×1 | 2 s | 4 kW mechanical | — |
| Steel Slag ×1 | Bone Meal ×3 | 2 s | 2 kW mechanical | — |
| Superalloy Ingot ×1 | Superalloy Dust ×1 | 2 s | 4 kW mechanical | — |
| Superalloy Plate ×1 | Superalloy Scrap ×1 | 2 s | 4 kW mechanical | — |
| Tailings ×1 | Sand ×1 + Gravel ×1 (50%) | 1 s | 2 kW mechanical | — |
| Tin Ingot ×1 | Tin Dust ×1 | 2 s | 4 kW mechanical | — |
| Tin Plate ×1 | Tin Scrap ×1 | 2 s | 4 kW mechanical | — |
| Tungsten Ingot ×1 | Tungsten Dust ×1 | 2 s | 4 kW mechanical | — |
| Zinc Ingot ×1 | Zinc Dust ×1 | 2 s | 4 kW mechanical | — |
| Zinc Ore ×1 | Crushed Zinc Ore ×4 + Gravel ×1 (10%) | 3 s | 2.5 kW mechanical | — |
| Zinc Plate ×1 | Zinc Scrap ×1 | 2 s | 4 kW mechanical | — |

## Grinding & Flotation Plant

Grinds crushed ore with water and floats off the concentrate, leaving tailings. Pine oil or flotation reagent raises the yield; copper ore also gives sulfur concentrate, and bauxite gives a little gallium slag. Pipe the tailings and waste water to a tailings pond and a water treatment plant.

- Structure: Modular: head + cell 1–8 + tail, cross-section 5×4; controller: Grinding & Flotation Plant Controller
- Ports: Item 0–4, Fluid 0–3, Shaft 1–1, Energy 1–1
- 1 module slot(s): Eddy Current Separator Module, Flotation Cell Module, Magnetic Separator Module

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Crushed Bauxite ×1 + Water 250 mB | Bauxite Concentrate ×1 + Tailings ×1 (30%) + Gallium Slag ×1 (3%) + Water 200 mB | 5 s | 2.5 kW mechanical + 4 kW electric | — |
| Crushed Copper Ore ×1 + Water 250 mB + Flotation Reagent 10 mB | Copper Concentrate ×1 + Copper Concentrate ×1 (25%) + Tailings ×1 + Sulfur Concentrate ×1 (8%) + Water 200 mB | 5 s | 2.5 kW mechanical + 4 kW electric | flotation cell |
| Crushed Copper Ore ×1 + Water 250 mB + Pine Oil 20 mB | Copper Concentrate ×1 + Copper Concentrate ×1 (10%) + Tailings ×1 + Sulfur Concentrate ×1 (8%) + Water 200 mB | 5 s | 2.5 kW mechanical + 4 kW electric | flotation cell |
| Crushed Iron Ore ×1 + Water 250 mB + Flotation Reagent 10 mB | Iron Concentrate ×1 + Iron Concentrate ×1 (25%) + Tailings ×1 + Quartz Sand ×1 (5%) + Vanadium-Titanium Slag ×1 (2%) + Water 200 mB | 5 s | 1.5 kW mechanical + 4 kW electric | flotation cell |
| Crushed Iron Ore ×1 | Unsorted Iron Ore Slurry ×1 | 5 s | 1.5 kW mechanical + 4 kW electric | — |
| Crushed Iron Ore ×1 + Water 250 mB | Iron Concentrate ×1 + Iron Concentrate ×1 (25%) + Tailings ×1 + Quartz Sand ×1 (5%) + Vanadium-Titanium Slag ×1 (2%) + Water 200 mB | 5 s | 1.5 kW mechanical + 6 kW electric | magnetic separator |
| Crushed Iron Ore ×1 + Water 250 mB + Pine Oil 40 mB | Iron Concentrate ×1 + Iron Concentrate ×1 (10%) + Tailings ×1 + Quartz Sand ×1 (5%) + Water 200 mB | 5 s | 1.5 kW mechanical + 4 kW electric | flotation cell |
| Unsorted Iron Ore Slurry ×1 + Water 250 mB + Flotation Reagent 10 mB | Iron Concentrate ×1 + Iron Concentrate ×1 (25%) + Tailings ×1 + Quartz Sand ×1 (5%) + Vanadium-Titanium Slag ×1 (2%) + Water 200 mB | 5 s | 1.5 kW mechanical + 4 kW electric | flotation cell |
| Unsorted Iron Ore Slurry ×1 + Water 250 mB | Iron Concentrate ×1 + Iron Concentrate ×1 (25%) + Tailings ×1 + Quartz Sand ×1 (5%) + Vanadium-Titanium Slag ×1 (2%) + Water 200 mB | 5 s | 1.5 kW mechanical + 6 kW electric | magnetic separator |
| Unsorted Iron Ore Slurry ×1 + Water 250 mB + Pine Oil 40 mB | Iron Concentrate ×1 + Iron Concentrate ×1 (10%) + Tailings ×1 + Quartz Sand ×1 (5%) + Water 200 mB | 5 s | 1.5 kW mechanical + 4 kW electric | flotation cell |
| Mixed Scrap ×4 | Iron Scrap ×2 + Steel Scrap ×1 + Nonferrous Scrap ×1 | 5 s | 1.5 kW mechanical + 6 kW electric | magnetic separator |
| Crushed Nickel Ore ×1 + Water 250 mB + Flotation Reagent 10 mB | Nickel Concentrate ×1 + Nickel Concentrate ×1 (25%) + Tailings ×1 + Copper Concentrate ×1 (10%) + Water 200 mB | 5 s | 2.5 kW mechanical + 4 kW electric | flotation cell |
| Nonferrous Scrap ×4 | Copper Scrap ×1 + Aluminum Scrap ×1 + Zinc Scrap ×1 (50%) + Brass Scrap ×1 (50%) + Polyethylene Pellets ×1 (25%) | 5 s | 1.5 kW mechanical + 6 kW electric | eddy current separator |
| Sand ×4 + Water 250 mB | Quartz Sand ×2 + Tailings ×1 + Water 200 mB | 5 s | 1.5 kW mechanical + 6 kW electric | magnetic separator |
| Crushed Wolframite ×1 + Water 250 mB + Flotation Reagent 10 mB | Tungsten Concentrate ×1 + Tailings ×1 + Water 200 mB | 5 s | 2.5 kW mechanical + 4 kW electric | flotation cell |
| Crushed Zinc Ore ×1 + Water 250 mB + Flotation Reagent 10 mB | Zinc Concentrate ×1 + Zinc Concentrate ×1 (25%) + Tailings ×1 + Galena Concentrate ×1 (5%) + Water 200 mB | 5 s | 2.5 kW mechanical + 4 kW electric | flotation cell |
| Crushed Zinc Ore ×1 + Water 250 mB + Pine Oil 20 mB | Zinc Concentrate ×1 + Zinc Concentrate ×1 (10%) + Tailings ×1 + Galena Concentrate ×1 (5%) + Water 200 mB | 5 s | 2.5 kW mechanical + 4 kW electric | flotation cell |

## Copper-Zinc Plant

Takes copper and zinc concentrate straight to high-purity copper and zinc. The head is a coal-fired smelter and every section adds an electrolytic cell. Smelting gives off sulfur dioxide; pipe it to a sulfuric acid plant instead of venting it.

- Structure: Modular: head + cell 1–8 + tail, cross-section 5×4; controller: Copper-Zinc Plant Controller
- Ports: Item 0–6, Fluid 0–6, Energy 1–2
- 1 module slot(s): Vanadium Pentoxide Catalyst Bed

## Sulfuric Acid Plant

Passes sulfur dioxide and compressed air over a vanadium catalyst bed to make sulfuric acid. Electrolysis, alumina and the chemical reactor all use acid, so it pays to build one next to the copper-zinc plant.

- Structure: 3×3×5 (W×D×H); controller: Sulfuric Acid Plant Controller
- Ports: Fluid 0–4, Energy 1–1
- 1 module slot(s): Vanadium Pentoxide Catalyst Bed

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Sulfur Dioxide 500 mB + Compressed Air 250 mB | Sulfuric Acid 250 mB | 10 s | 2 kW electric | catalyst bed |

## Electrolysis Plant

Splits brine into caustic soda, chlorine and hydrogen, and refines crude copper anodes into high-purity copper. The chlor-alkali trio feeds the rest of the chemistry: caustic to the alumina refinery, hydrogen to direct reduction and ammonia.

- Structure: Modular: head + cell 1–8 + tail, cross-section 5×3; controller: Electrolysis Plant Controller
- Ports: Item 0–4, Fluid 0–6, Energy 1–2

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Brine 1000 mB | Caustic Soda Solution 250 mB + Chlorine 250 mB + Hydrogen 250 mB | 20 s | 20 kW electric | — |
| Blister Copper Anode ×1 + Sulfuric Acid 5 mB | Copper Ingot ×1 | 20 s | 12 kW electric | — |
| Steel Wire ×4 + Diamond Dust ×1 + Sulfuric Acid 50 mB | Diamond Wire Saw ×4 | 20 s | 12 kW electric | — |
| Copper Ingot ×1 + Sulfuric Acid 10 mB | Copper Ingot ×1 | 30 s | 16 kW electric | — |
| Gallium Slag ×4 + Caustic Soda Solution 250 mB | Gallium ×1 | 20 s | 16 kW electric | — |
| Nickel Concentrate ×2 + Sulfuric Acid 100 mB | Nickel Ingot ×1 | 20 s | 18 kW electric | — |
| Zinc Calcine ×2 + Sulfuric Acid 100 mB | Zinc Ingot ×1 | 20 s | 16 kW electric | — |

## Alumina Refinery

Leaches alumina out of bauxite concentrate with caustic soda and steam, leaving red mud. It also makes cryolite from fluorite, alumina and sulfuric acid, which the aluminum potline needs as flux. Send the red mud to a tailings pond.

- Structure: Modular: head + digester 1–4 + tail, cross-section 5×3; controller: Alumina Refinery Controller
- Ports: Item 0–4, Fluid 0–4, Energy 1–1

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Bauxite Concentrate ×4 + Caustic Soda Solution 250 mB + Low-Pressure Steam 1000 mB | Alumina ×2 + Red Mud ×1 + Caustic Soda Solution 200 mB | 20 s | 16 kW electric | ≥10 bar |
| Fluorite ×2 + Alumina ×1 + Sulfuric Acid 250 mB + Caustic Soda Solution 250 mB | Cryolite ×2 | 20 s | 8 kW electric | — |
| Quartz Sand ×4 + Caustic Soda Solution 50 mB + Low-Pressure Steam 1000 mB | Nether Quartz ×1 + Caustic Soda Solution 40 mB | 60 s | 16 kW electric | ≥10 bar |

## Aluminum Reduction Potline

Alumina dissolves in molten cryolite, current runs through it, aluminum collects at the cathode and the carbon anode slowly burns away. Production stops if the pot drops below 920 °C, so give it a steady supply or storage. Send the cell fumes to a flue gas scrubber.

- Structure: Modular: head + pot 2–16 + tail, cross-section 5×3; controller: Aluminum Reduction Potline Controller
- Ports: Item 0–2, Fluid 0–4, Energy 1–2, Heat 0–2
- Thermal: target 960 °C, max heating 120 kW, electric heating

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Alumina ×8 + Prebaked Carbon Anode ×1 + Molten Cryolite 40 mB | Molten Aluminum 576 mB + Electrolysis Flue Gas 400 mB | 160 s | 60 kW electric | ≥920 °C |

## Continuous Caster

The first machine of the casting and rolling line: it casts molten steel, aluminum and other metals into strand. Behind it, link 0–6 rolling stands, a flying shear and a coiler in order; if the order is wrong it won't start casting.

- Structure: 3×3×4 (W×D×H); controller: Continuous Caster Controller
- Ports: Line link 1–1, Fluid 0–3, Energy 1–1

## Rolling Stand

Rolls the cast strand into plate, rod, wire and pipe. The rolls wear out, and heat-treated rolls last longer. A line takes up to 6 stands.

- Structure: 3×3×4 (W×D×H); controller: Rolling Stand Controller
- Ports: Line link 2–2, Energy 0–1, Shaft 0–1, Maintenance 0–1

## Flying Shear

Cuts the moving strand to length on the rolling line, for ingots, plates and rods. It sits after the rolling stands and before the coiler.

- Structure: 3×3×4 (W×D×H); controller: Flying Shear Controller
- Ports: Line link 1–1, Item 0–2

## Coiler

The last machine on the rolling line; it coils finished wire and pipe. A line that only makes ingots and plates can leave it out.

- Structure: 3×3×4 (W×D×H); controller: Coiler Controller
- Ports: Line link 1–1, Item 0–2

## Machining Center

Turns plate and rod into gears, bearings, shafts and pump casings with lathe, mill, drill and grinder modules. Different parts need different module combinations. Tools wear, so check their life before a long run, and send used cutting fluid to water treatment.

- Structure: 5×5×4 (W×D×H); controller: Machining Center Controller
- Ports: Item 0–4, Fluid 0–1, Energy 1–1, Maintenance 0–1
- 4 module slot(s): Drill Press, Five-Axis Spindle, Grinder, Lathe, Milling Machine
- Wear part: High-Speed Steel Tool ×1, lasts 500 batches

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Alloy Steel Plate ×1 | Alloy Steel Gear ×2 + Alloy Steel Scrap ×1 (20%) | 12 s | 6 kW electric | milling machine, grinder |
| Aluminum Plate ×2 | Aluminum Gear ×1 + Aluminum Scrap ×1 (20%) | 3 s | 6 kW electric | milling machine |
| Steel Pipe ×1 + Steel Ball ×4 | Bearing ×2 + Steel Scrap ×1 (20%) | 12 s | 6 kW electric | lathe, grinder |
| Steel Rod ×1 | Bolt ×8 + Steel Scrap ×1 (20%) | 4 s | 6 kW electric | lathe, drill press |
| Brass Plate ×1 | Brass Gear ×2 | 8 s | 6 kW electric | milling machine |
| Bronze Plate ×2 | Bronze Gear ×1 + Bronze Scrap ×1 (20%) | 3 s | 6 kW electric | milling machine |
| Copper Plate ×2 | Copper Gear ×1 + Copper Scrap ×1 (20%) | 3 s | 6 kW electric | milling machine |
| Iron Plate ×2 | Iron Gear ×1 + Iron Scrap ×1 (20%) | 3 s | 6 kW electric | milling machine |
| Steel Rod ×1 | Machined Shaft ×1 + Steel Scrap ×1 (20%) | 10 s | 6 kW electric | lathe, grinder |
| Stainless Steel Plate ×1 | Stainless Steel Gear ×2 + Stainless Steel Scrap ×1 (20%) | 8 s | 6 kW electric | milling machine |
| Steel Rod ×1 | Steel Ball ×8 + Steel Scrap ×1 (20%) | 4 s | 6 kW electric | lathe, grinder |
| Steel Plate ×1 | Steel Gear ×2 + Steel Scrap ×1 (20%) | 8 s | 6 kW electric | milling machine |
| Tin Plate ×2 | Tin Gear ×1 + Tin Scrap ×1 (20%) | 3 s | 6 kW electric | milling machine |
| Steel Plate ×1 | Turbine Blade ×2 + Steel Scrap ×1 (20%) | 16 s | 6 kW electric | milling machine, grinder |
| Zinc Plate ×2 | Zinc Gear ×1 + Zinc Scrap ×1 (20%) | 3 s | 6 kW electric | milling machine |

## Assembly Station

Puts parts and electronics together into control boards, motors, pumps and other finished goods. Advanced recipes need a technical dossier, which is not used up.

- Structure: 3×3×3 (W×D×H); controller: Assembly Station Controller
- Ports: Line link 0–2, Item 0–4, Energy 1–1
- 1 module slot(s): Assembly Robot, Soldering Unit, Test Bench

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Control Board ×1 + Integrated Circuit ×2 | Advanced Control Board ×1 | 4 s | 4 kW electric | — |
| Circuit Board ×1 + Electronic Component ×4 + Copper Wire ×2 | Control Board ×1 | 4 s | 4 kW electric | — |
| Control Board ×1 + Integrated Circuit ×1 | CPU I (Generic Processor) ×1 | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Twin-cavity casting) (not consumed) ×1 | Technical Dossier ×1 (Twin-cavity casting) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Shared-shell casting) (not consumed) ×1 | Technical Dossier ×1 (Shared-shell casting) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Rapid blade casting) (not consumed) ×1 | Technical Dossier ×1 (Rapid blade casting) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Recirculating leach) (not consumed) ×1 | Technical Dossier ×1 (Recirculating leach) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Low-acid leach) (not consumed) ×1 | Technical Dossier ×1 (Low-acid leach) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Fast recovery) (not consumed) ×1 | Technical Dossier ×1 (Fast recovery) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Five-Axis Machining) (not consumed) ×1 | Technical Dossier ×1 (Five-Axis Machining) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Five-axis spindle · Economy) (not consumed) ×1 | Technical Dossier ×1 (Five-axis spindle · Economy) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Five-axis spindle · High throughput) (not consumed) ×1 | Technical Dossier ×1 (Five-axis spindle · High throughput) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (High-Density Energy Cell) (not consumed) ×1 | Technical Dossier ×1 (High-Density Energy Cell) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Energy cell · Economy) (not consumed) ×1 | Technical Dossier ×1 (Energy cell · Economy) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Energy cell · High throughput) (not consumed) ×1 | Technical Dossier ×1 (Energy cell · High throughput) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Processor II) (not consumed) ×1 | Technical Dossier ×1 (Processor II) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Processor III) (not consumed) ×1 | Technical Dossier ×1 (Processor III) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Processor III · Economy) (not consumed) ×1 | Technical Dossier ×1 (Processor III · Economy) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Processor II · Economy) (not consumed) ×1 | Technical Dossier ×1 (Processor II · Economy) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (High-Power IGBT Module) (not consumed) ×1 | Technical Dossier ×1 (High-Power IGBT Module) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (High-power IGBT · Economy) (not consumed) ×1 | Technical Dossier ×1 (High-power IGBT · Economy) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (High-power IGBT · High throughput) (not consumed) ×1 | Technical Dossier ×1 (High-power IGBT · High throughput) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (4 MHz Memory Bus) (not consumed) ×1 | Technical Dossier ×1 (4 MHz Memory Bus) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (16 MHz Memory Bus) (not consumed) ×1 | Technical Dossier ×1 (16 MHz Memory Bus) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (8 MHz Memory Bus) (not consumed) ×1 | Technical Dossier ×1 (8 MHz Memory Bus) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (High-Speed Wired Network) (not consumed) ×1 | Technical Dossier ×1 (High-Speed Wired Network) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (High-Speed Radio Bridge) (not consumed) ×1 | Technical Dossier ×1 (High-Speed Radio Bridge) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Staged polymerization) (not consumed) ×1 | Technical Dossier ×1 (Staged polymerization) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Lean polymerization) (not consumed) ×1 | Technical Dossier ×1 (Lean polymerization) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Rapid polymerization) (not consumed) ×1 | Technical Dossier ×1 (Rapid polymerization) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Zoned wire stabilization) (not consumed) ×1 | Technical Dossier ×1 (Zoned wire stabilization) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Copper-saving stabilization) (not consumed) ×1 | Technical Dossier ×1 (Copper-saving stabilization) | 4 s | 4 kW electric | — |
| Paper ×8 + Ink Sac ×1 + Advanced Control Board ×1 + Technical Dossier (Rapid wire stabilization) (not consumed) ×1 | Technical Dossier ×1 (Rapid wire stabilization) | 4 s | 4 kW electric | — |
| SPI Network Card ×1 + Gold Bonding Wire ×4 + Advanced Control Board ×1 + Technical Dossier (High-Speed Wired Network) (not consumed) ×1 | High-Speed SPI Network Card ×1 | 8 s | 4.8 kW electric | — |
| Copper Network Port ×1 + High-Speed SPI Network Card ×1 + Technical Dossier (High-Speed Wired Network) (not consumed) ×1 | High-Speed Port ×1 | 5 s | 4.8 kW electric | — |
| Copper Switch ×1 + Gold Bonding Wire ×4 + Advanced Control Board ×2 + Integrated Circuit ×4 + Technical Dossier (High-Speed Wired Network) (not consumed) ×1 | High-Speed Switch ×1 | 9 s | 4.8 kW electric | — |
| Microwave Relay ×1 + High-Speed SPI Network Card ×1 + Ender Frequency Reference ×2 + Gold Bonding Wire ×4 + Technical Dossier (High-Speed Radio Bridge) (not consumed) ×1 | High-Speed Radio Bridge ×1 | 10 s | 4.8 kW electric | — |
| Milling Machine ×1 + Bearing ×2 + Alloy Steel Gear ×2 + Advanced Control Board ×1 + Technical Dossier (Five-Axis Machining) (not consumed) ×1 | Five-Axis Spindle ×1 | 4 s | 4 kW electric | — |
| Milling Machine ×4 + Bearing ×8 + Alloy Steel Gear ×7 + Advanced Control Board ×4 + Technical Dossier (Five-axis spindle · Economy) (not consumed) ×1 | Five-Axis Spindle ×4 | 16 s | 4 kW electric | — |
| Milling Machine ×1 + Bearing ×2 + Alloy Steel Gear ×2 + Advanced Control Board ×1 + Technical Dossier (Five-axis spindle · High throughput) (not consumed) ×1 | Five-Axis Spindle ×1 | 3.2 s | 5 kW electric | — |
| Battery Module ×1 + Nickel Plate ×2 + Graphite ×2 + Advanced Control Board ×1 + Technical Dossier (High-Density Energy Cell) (not consumed) ×1 | High-Density Battery Module ×1 | 4 s | 4 kW electric | — |
| Battery Module ×4 + Nickel Plate ×7 + Graphite ×8 + Advanced Control Board ×4 + Technical Dossier (Energy cell · Economy) (not consumed) ×1 | High-Density Battery Module ×4 | 16 s | 4 kW electric | — |
| Battery Module ×1 + Nickel Plate ×2 + Graphite ×2 + Advanced Control Board ×1 + Technical Dossier (Energy cell · High throughput) (not consumed) ×1 | High-Density Battery Module ×1 | 3.2 s | 5 kW electric | — |
| Motor Housing ×1 + Copper Coil ×2 + Machined Shaft ×1 + Bearing ×2 + Bolt ×4 | Motor Assembly ×1 | 4 s | 4 kW electric | — |
| Motor Housing ×1 + Copper Coil ×2 + Machined Shaft ×1 + Bronze Bushing ×2 + Bolt ×4 | Motor Assembly ×1 | 4 s | 4 kW electric | — |
| Copper Trunk ×8 + Glass ×4 + Nether Quartz ×2 + Technical Dossier (High-Speed Wired Network) (not consumed) ×1 | Optical Trunk ×8 | 5 s | 4.8 kW electric | — |
| Advanced Control Board ×1 + Circuit Board ×2 + Gold Bonding Wire ×4 | PLC Expansion Backplane ×1 | 7 s | 4.8 kW electric | — |
| Battery Module ×1 + Control Board ×1 + Electronic Component ×4 | PLC Backup Supply ×1 | 10 s | 7.2 kW electric | — |
| Pump Casing ×1 + Steel Gear ×1 + Machined Shaft ×1 + Motor Assembly ×1 + Bolt ×4 | Centrifugal Pump Assembly ×1 | 4 s | 4 kW electric | — |
| Circuit Board ×1 + Electronic Component ×3 | RAM I (Data Memory) ×1 | 3 s | 3 kW electric | — |
| Circuit Board ×1 + Electronic Component ×2 | ROM I (Program Memory) ×1 | 3 s | 3 kW electric | — |
| Ti-Sn Superconducting Wire ×5 + Insulation ×8 + Synthetic Rubber ×2 + Technical Dossier (Rapid wire stabilization) (not consumed) ×1 + Technical Dossier (Lean polymerization) (not consumed) ×1 | Superconducting Cable ×8 | 4 s | 4 kW electric | — |

## Small Coal Boiler

Your first steam: burns coal, charcoal or blast furnace gas and makes 10 bar low-pressure steam. Low-pressure steam drives the small steam engine, which is where hand cranking ends and automation starts. Copper pipe is fine for it.

- Structure: 3×3×5 (W×D×H); controller: Small Coal Boiler Controller
- Ports: Item 0–2, Fluid 0–4, Heat 0–2
- Thermal: target 185 °C, max heating 300 kW, fuel: Coal, Charcoal, Coke

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Blast Furnace Gas 1000 mB + Water 400 mB | Low-Pressure Steam 400 mB @10 bar | 3.35 s | — | ≥170 °C |
| Charcoal ×1 + Water 1600 mB | Ash ×1 (50%) + Low-Pressure Steam 1600 mB @10 bar | 13 s | — | ≥170 °C |
| Coal ×1 + Water 1600 mB | Ash ×1 (50%) + Low-Pressure Steam 1600 mB @10 bar | 13 s | — | ≥170 °C |
| Coal Coke ×1 + Water 2000 mB | Ash ×1 (25%) + Low-Pressure Steam 2000 mB @10 bar | 16.65 s | — | ≥170 °C |
| Coke Oven Gas 1000 mB + Water 800 mB | Low-Pressure Steam 800 mB @10 bar | 6.65 s | — | ≥170 °C |
| Fuel Gas 500 mB + Water 800 mB | Low-Pressure Steam 800 mB @10 bar | 6.65 s | — | ≥170 °C |
| Fuel Oil 50 mB + Water 800 mB | Low-Pressure Steam 800 mB @10 bar | 6.65 s | — | ≥170 °C |
| Natural Gas 250 mB + Water 800 mB | Low-Pressure Steam 800 mB @10 bar | 6.65 s | — | ≥170 °C |
| Refinery Gas 500 mB + Water 800 mB | Low-Pressure Steam 800 mB @10 bar | 6.65 s | — | ≥170 °C |

## Large Coal Boiler

Makes 40 bar superheated high-pressure steam for the steam turbine generator. High-pressure steam needs steel pipe; copper pipe will burst. Use treated water from the water treatment plant if you can.

- Structure: 5×5×9 (W×D×H); controller: Large Coal Boiler Controller
- Ports: Item 0–3, Fluid 0–6, Heat 0–2
- Thermal: target 410 °C, max heating 3000 kW, fuel: Coal, Charcoal, Coke

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Blast Furnace Gas 3000 mB + Water 800 mB | High-Pressure Superheated Steam 800 mB @40 bar | 1 s | — | ≥390 °C |
| Charcoal ×1 + Water 1067 mB | Ash ×1 (50%) + High-Pressure Superheated Steam 1067 mB @40 bar | 1.3 s | — | ≥390 °C |
| Coal ×1 + Water 1067 mB | Ash ×1 (50%) + High-Pressure Superheated Steam 1067 mB @40 bar | 1.3 s | — | ≥390 °C |
| Coal Coke ×1 + Water 1333 mB | Ash ×1 (25%) + High-Pressure Superheated Steam 1333 mB @40 bar | 1.65 s | — | ≥390 °C |
| Coke Oven Gas 1500 mB + Water 800 mB | High-Pressure Superheated Steam 800 mB @40 bar | 1 s | — | ≥390 °C |
| Fuel Gas 750 mB + Water 800 mB | High-Pressure Superheated Steam 800 mB @40 bar | 1 s | — | ≥390 °C |
| Fuel Oil 75 mB + Water 800 mB | High-Pressure Superheated Steam 800 mB @40 bar | 1 s | — | ≥390 °C |
| Natural Gas 375 mB + Water 800 mB | High-Pressure Superheated Steam 800 mB @40 bar | 1 s | — | ≥390 °C |
| Refinery Gas 750 mB + Water 800 mB | High-Pressure Superheated Steam 800 mB @40 bar | 1 s | — | ≥390 °C |

## Steam Turbine Generator

Turns boiler steam into electricity and is the main power source of most factories. More rotor stages mean more power. Forged steel rotors are stronger and spin faster than iron ones. It produces MV power, so you need a substation to step it down for ordinary facilities.

- Structure: Modular: head + stage 1–8 + tail, cross-section 3×3; controller: Steam Turbine Generator Controller
- Ports: Fluid 2–3, Energy 0–1, Shaft 0–1, Maintenance 0–1

## Substation

Steps MV down to LV, or the other way, linking grids at two voltage levels. Most facilities run on LV, so there is nearly always a substation between your generators and your machines.

- Structure: 3×3×4 (W×D×H); controller: Substation Controller
- Ports: Energy 2–17, Maintenance 0–1
- 2 module slot(s): Energy Meter Module, Substation Breaker Module

## Fluid Tank

Stores fluids, 16 m³ per section. A tank can't vent on its own: without a safety valve, a full tank blocks its inlet, and forcing more in past its burst pressure ruptures it. Put a safety valve on any tank that matters.

- Structure: Modular: head + section 1–16 + tail, cross-section 3×4; controller: Fluid Tank Controller
- Ports: Fluid 2–6, Energy 0–1
- 1 module slot(s): Heating Jacket

## Oil Pump

Build it over an oil reservoir and give it a shaft or LV power to pump crude. After 90% is extracted, output drops to 10%, but it never runs dry. Use the prospector to find a reservoir first.

- Structure: 3×3×5 (W×D×H); controller: Oil Pump Controller
- Ports: Fluid 0–2, Energy 1–2

## Basic Petrochemical Plant

Crude oil goes through the atmospheric still and the tray column, which separates naphtha, diesel, fuel oil and the other cuts; the head also cracks ethylene and propylene. Each tray can have one side draw, so open an outlet at the tray for the cut you want.

- Structure: Modular: head + tray 1–16 + tail, cross-section 3×3; controller: Basic Petrochemical Plant Controller
- Ports: Item 0–4, Fluid 0–20

## Chemical Reactor

The general-purpose vessel of the chemical industry: ammonia, flotation reagent, tungsten chemistry, synthetic rubber and vanadium electrolyte all happen here. Many recipes need a heating jacket or cooling coil module. Its safety valve is set to 20 bar; if the feed pressure is higher it vents instead of charging.

- Structure: 3×3×4 (W×D×H); controller: Chemical Reactor Controller
- Ports: Item 0–4, Fluid 0–6, Energy 1–1
- 2 module slot(s): Agitator, Vanadium Pentoxide Catalyst Bed, Cooling Coil, Heating Jacket

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Iron Ingot ×1 + Hydrogen 750 mB + Compressed Air 300 mB | Iron Ingot ×1 (98%) + Ammonia 400 mB | 10 s | 12 kW electric | heating jacket |
| Tungsten Concentrate ×1 + Caustic Soda Solution 250 mB + Ammonia 100 mB | Ammonium Paratungstate ×1 | 15 s | 12 kW electric | heating jacket |
| Naphtha 1000 mB + Low-Pressure Steam 500 mB | Butadiene 300 mB @12 bar + Fuel Gas 400 mB | 15 s | 12 kW electric | heating jacket |
| Polyethylene Pellets ×2 + Copper Plate ×1 + Sulfuric Acid 50 mB | Circuit Board ×2 | 10 s | 4 kW electric | agitator |
| Heavy Oil 100 mB + Water 900 mB | Cutting Fluid 1000 mB | 5 s | 4 kW electric | agitator |
| Arc Furnace Dust ×8 + Technical Dossier (Recirculating leach) (not consumed) ×1 + Sulfuric Acid 450 mB | Zinc Dust ×4 + Slag ×2 | 18 s | 7 kW electric | heating jacket |
| Arc Furnace Dust ×8 + Technical Dossier (Low-acid leach) (not consumed) ×1 + Sulfuric Acid 350 mB | Zinc Dust ×4 + Slag ×2 | 20 s | 6 kW electric | heating jacket |
| Arc Furnace Dust ×8 + Technical Dossier (Fast recovery) (not consumed) ×1 + Sulfuric Acid 500 mB | Zinc Dust ×4 + Slag ×2 | 14 s | 9 kW electric | heating jacket |
| Arc Furnace Dust ×4 + Sulfuric Acid 250 mB | Zinc Dust ×2 + Slag ×1 | 10 s | 6 kW electric | heating jacket |
| Diesel 100 mB + Sulfuric Acid 50 mB | Flotation Reagent 200 mB | 5 s | 4 kW electric | agitator |
| Steel Plate ×2 + Molten Zinc 36 mB (≥420 °C) | Galvanized Steel Plate ×2 | 5 s | 4 kW electric | — |
| Steel Plate ×8 + Zinc Ingot ×1 | Galvanized Steel Plate ×8 | 20 s | 8 kW electric | heating jacket |
| Platinum-Group Matte ×1 + Chlorine 250 mB | Platinum Dust ×2 + Rhodium Dust ×1 (25%) + Iridium Dust ×1 (10%) | 20 s | 12 kW electric | heating jacket |
| Naphtha 500 mB + Sulfuric Acid 50 mB | Photoresist 250 mB | 10 s | 6 kW electric | agitator |
| Polyethylene Pellets ×4 | Naphtha 400 mB + Fuel Gas 300 mB | 15 s | 12 kW electric | heating jacket |
| Polymerization Catalyst ×1 + Ethylene 1000 mB | Polyethylene Pellets ×8 + Polymerization Catalyst ×1 (90%) | 20 s | 16 kW electric | ≥10 bar, agitator, cooling coil |
| Aluminum Dust ×1 + Titanium Tetrachloride 100 mB | Polymerization Catalyst ×4 | 10 s | 4 kW electric | agitator |
| Polymerization Catalyst ×1 + Propylene 1000 mB | Polypropylene Pellets ×8 + Polymerization Catalyst ×1 (90%) | 20 s | 16 kW electric | ≥10 bar, agitator, cooling coil |
| Trichlorosilane 1000 mB + Hydrogen 500 mB | Polysilicon ×2 + Chlorine 250 mB | 30 s | 30 kW electric | heating jacket |
| Steel Plate ×8 + Zinc Dust ×1 + Technical Dossier (Shared-shell casting) (not consumed) ×1 + Technical Dossier (Fast recovery) (not consumed) ×1 | Galvanized Steel Plate ×8 | 16 s | 10 kW electric | heating jacket |
| Polymerization Catalyst ×1 + Technical Dossier (Staged polymerization) (not consumed) ×1 + Butadiene 1000 mB | Synthetic Rubber ×12 + Polymerization Catalyst ×1 (80%) | 36 s | 14 kW electric | agitator, cooling coil |
| Polymerization Catalyst ×1 + Technical Dossier (Lean polymerization) (not consumed) ×1 + Butadiene 900 mB | Synthetic Rubber ×12 + Polymerization Catalyst ×1 (80%) | 40 s | 12 kW electric | agitator, cooling coil |
| Polymerization Catalyst ×1 + Technical Dossier (Rapid polymerization) (not consumed) ×1 + Butadiene 1000 mB | Synthetic Rubber ×12 + Polymerization Catalyst ×1 (80%) | 28 s | 18 kW electric | agitator, cooling coil |
| Seawater 2000 mB | Brine 500 mB | 10 s | 8 kW electric | heating jacket |
| Polymerization Catalyst ×1 + Butadiene 500 mB | Synthetic Rubber ×6 + Polymerization Catalyst ×1 (90%) | 20 s | 12 kW electric | agitator, cooling coil |
| Vanadium-Titanium Slag ×1 + Chlorine 250 mB | Vanadium Pentoxide ×1 + Titanium Tetrachloride 250 mB | 10 s | 8 kW electric | heating jacket |
| Metallurgical Silicon ×1 + Chlorine 250 mB + Hydrogen 250 mB | Trichlorosilane 500 mB | 10 s | 8 kW electric | heating jacket |
| Vanadium Pentoxide ×1 + Sulfuric Acid 500 mB | Vanadium Electrolyte 500 mB | 10 s | 6 kW electric | agitator |

## Direct Reduction Furnace

Reduces iron concentrate to sponge iron with hydrogen or natural gas, with no blast furnace and no coke; the sponge iron then goes to the arc furnace. It also reduces tungsten oxide to tungsten powder. This is the second steelmaking route, and far cleaner.

- Structure: 3×3×6 (W×D×H); controller: Direct Reduction Furnace Controller
- Ports: Item 0–3, Fluid 0–3, Energy 1–1

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Iron Concentrate ×4 + Hydrogen 1000 mB | Sponge Iron (DRI) ×3 | 15 s | 40 kW electric | — |
| Iron Concentrate ×4 + Natural Gas 500 mB | Sponge Iron (DRI) ×3 + Electrolysis Flue Gas 250 mB | 15 s | 30 kW electric | — |
| Tungsten Oxide ×1 + Hydrogen 750 mB | Tungsten Dust ×1 | 10 s | 40 kW electric | — |

## HV Substation

Steps between MV and HV. Once the factory spreads out, send power long distances at HV for much lower losses and step it down where it's used.

- Structure: 3×3×5 (W×D×H); controller: HV Substation Controller
- Ports: Energy 2–17, Maintenance 0–1
- 2 module slot(s): Energy Meter Module, Substation Breaker Module

## Crystal Puller

Melts polysilicon in a fused quartz crucible and slowly pulls a single-crystal silicon boule. The boule is sliced into wafers for the wafer fab. Each pull uses a new crucible.

- Structure: 3×3×4 (W×D×H); controller: Crystal Puller Controller
- Ports: Item 0–2, Energy 1–1

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Polysilicon ×4 + Fused Quartz Crucible ×1 | Monocrystalline Silicon Boule ×1 | 60 s | 30 kW electric | — |

## Wafer Fab

Builds integrated circuits, LED chips and high-speed processors on silicon wafers; the heart of the electronics industry. High-end chips need the matching technical dossier, which is not used up.

- Structure: Modular: head + bay 1–8 + tail, cross-section 5×3; controller: Wafer Fab Controller
- Ports: Item 0–4, Fluid 0–3, Energy 1–2
- 1 module slot(s): HEPA Filter Unit

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Advanced Control Board ×1 + Integrated Circuit ×4 + Ti-Sn Superconducting Wire ×2 + Gold Bonding Wire ×2 + Technical Dossier (Processor III) (not consumed) ×1 | CISC CPU III ×1 | 70 s | 48 kW electric | — |
| Advanced Control Board ×4 + Integrated Circuit ×16 + Ti-Sn Superconducting Wire ×7 + Gold Bonding Wire ×8 + Technical Dossier (Processor III · Economy) (not consumed) ×1 | CISC CPU III ×4 | 280 s | 48 kW electric | — |
| Silicon Wafer ×1 + Integrated Circuit ×1 + Gold Bonding Wire ×1 + Electronic Component ×2 | 1 KiB EEPROM ×1 | 12 s | 12 kW electric | — |
| Silicon Wafer ×1 + Integrated Circuit ×2 + Gold Bonding Wire ×2 + Electronic Component ×2 | 2 KiB EEPROM ×1 | 20 s | 18 kW electric | — |
| Silicon Wafer ×2 + Integrated Circuit ×3 + Gold Bonding Wire ×3 + Electronic Component ×2 | 4 KiB EEPROM ×1 | 28 s | 24 kW electric | — |
| Silicon Wafer ×2 + Integrated Circuit ×4 + Gold Bonding Wire ×4 + Electronic Component ×2 | 8 KiB EEPROM ×1 | 36 s | 30 kW electric | — |
| Silicon Wafer ×2 + Advanced Control Board ×1 + Ti-Sn Superconducting Wire ×1 + Gold Bonding Wire ×2 | 1 KiB FRAM ×1 | 26 s | 24 kW electric | — |
| Silicon Wafer ×3 + Advanced Control Board ×1 + Ti-Sn Superconducting Wire ×2 + Gold Bonding Wire ×3 | 2 KiB FRAM ×1 | 43 s | 34 kW electric | — |
| Silicon Wafer ×4 + Advanced Control Board ×2 + Ti-Sn Superconducting Wire ×3 + Gold Bonding Wire ×4 | 4 KiB FRAM ×1 | 60 s | 44 kW electric | — |
| Silicon Wafer ×5 + Advanced Control Board ×2 + Ti-Sn Superconducting Wire ×4 + Gold Bonding Wire ×5 | 8 KiB FRAM ×1 | 77 s | 54 kW electric | — |
| Silicon Wafer ×1 + Gallium ×1 + Ammonia 100 mB + Hydrogen 50 mB | GaN LED Chip ×16 | 20 s | 8 kW electric | — |
| Silicon Wafer ×1 + Integrated Circuit ×2 + Gold Bonding Wire ×2 + Technical Dossier (Processor II) (not consumed) ×1 | High-Speed Processor ×1 | 60 s | 30 kW electric | — |
| Silicon Wafer ×4 + Integrated Circuit ×8 + Gold Bonding Wire ×7 + Technical Dossier (Processor II · Economy) (not consumed) ×1 | High-Speed Processor ×4 | 240 s | 30 kW electric | — |
| Power Valve ×1 + Silicon Wafer ×1 + Copper Plate ×1 + Technical Dossier (High-Power IGBT Module) (not consumed) ×1 | High-Power IGBT Valve ×1 | 30 s | 20 kW electric | — |
| Power Valve ×4 + Silicon Wafer ×4 + Copper Plate ×3 + Technical Dossier (High-power IGBT · Economy) (not consumed) ×1 | High-Power IGBT Valve ×4 | 120 s | 20 kW electric | — |
| Power Valve ×1 + Silicon Wafer ×1 + Copper Plate ×1 + Technical Dossier (High-power IGBT · High throughput) (not consumed) ×1 | High-Power IGBT Valve ×1 | 24 s | 25 kW electric | — |
| Silicon Wafer ×1 + Copper Ingot ×1 + Gold Bonding Wire ×1 + Photoresist 50 mB + Sulfuric Acid 50 mB | Integrated Circuit ×4 | 30 s | 20 kW electric | — |
| Silicon Wafer ×2 + Integrated Circuit ×3 + Gold Bonding Wire ×2 | 128 KiB SRAM ×1 | 36 s | 32 kW electric | — |
| RAM III (Data Memory) ×1 + Silicon Wafer ×3 + Gold Bonding Wire ×3 + Ti-Sn Superconducting Wire ×1 + Technical Dossier (4 MHz Memory Bus) (not consumed) ×1 | 1 MiB High-Speed SRAM ×1 | 48 s | 40 kW electric | — |
| Silicon Wafer ×1 + Integrated Circuit ×2 + Gold Bonding Wire ×1 | RAM II (Data Memory) ×1 | 25 s | 24 kW electric | — |
| Advanced Control Board ×1 + Silicon Wafer ×2 + Integrated Circuit ×3 + Ti-Sn Superconducting Wire ×1 | RAM III (Data Memory) ×1 | 45 s | 40 kW electric | — |
| Silicon Wafer ×1 + Integrated Circuit ×1 + Gold Bonding Wire ×1 | 32 KiB SRAM ×1 | 15 s | 18 kW electric | — |
| 8 MiB High-Speed SRAM ×1 + Silicon Wafer ×5 + Gold Bonding Wire ×7 + Ti-Sn Superconducting Wire ×3 + Technical Dossier (16 MHz Memory Bus) (not consumed) ×1 | 64 MiB High-Speed SRAM ×1 | 84 s | 48 kW electric | — |
| 1 MiB High-Speed SRAM ×1 + Silicon Wafer ×4 + Gold Bonding Wire ×5 + Ti-Sn Superconducting Wire ×2 + Technical Dossier (8 MHz Memory Bus) (not consumed) ×1 | 8 MiB High-Speed SRAM ×1 | 66 s | 44 kW electric | — |
| Silicon Wafer ×2 + Polysilicon ×2 + Integrated Circuit ×1 + Gold Bonding Wire ×2 + Technical Dossier (Processor II) (not consumed) ×1 | RISC CPU II ×1 | 50 s | 28 kW electric | — |
| Silicon Wafer ×8 + Polysilicon ×8 + Integrated Circuit ×4 + Gold Bonding Wire ×7 + Technical Dossier (Processor II · Economy) (not consumed) ×1 | RISC CPU II ×4 | 200 s | 28 kW electric | — |
| Advanced Control Board ×1 + Silicon Wafer ×3 + Polysilicon ×4 + Ti-Sn Superconducting Wire ×2 + Technical Dossier (Processor III) (not consumed) ×1 | RISC CPU III ×1 | 70 s | 44 kW electric | — |
| Advanced Control Board ×4 + Silicon Wafer ×12 + Polysilicon ×16 + Ti-Sn Superconducting Wire ×7 + Technical Dossier (Processor III · Economy) (not consumed) ×1 | RISC CPU III ×4 | 280 s | 44 kW electric | — |
| Silicon Wafer ×1 + Integrated Circuit ×1 + Circuit Board ×1 | ROM II (Program Memory) ×1 | 20 s | 20 kW electric | — |
| Advanced Control Board ×1 + Silicon Wafer ×2 + Ti-Sn Superconducting Wire ×1 | ROM III (Program Memory) ×1 | 40 s | 36 kW electric | — |
| ROM III (Program Memory) ×1 + Advanced Control Board ×1 + Ti-Sn Superconducting Wire ×2 | ROM IV (Program Memory) ×1 | 60 s | 52 kW electric | — |
| Silicon Wafer ×4 + Advanced Control Board ×2 + Integrated Circuit ×8 + Ti-Sn Superconducting Wire ×4 | ROM V (Program Memory) ×1 | 80 s | 68 kW electric | — |
| Monocrystalline Silicon Boule ×1 + Diamond Wire Saw ×1 | Silicon Wafer ×8 | 20 s | 8 kW electric | — |

## Battery Storage Station

One layer of battery modules per section. It charges when power is available and discharges when it isn't, which protects facilities like the aluminum potline from outages and helps with peak demand. The controller reads state of charge in %.

- Structure: Modular: head + rack 1–16 + tail, cross-section 5×3; controller: Battery Storage Station Controller
- Ports: Energy 2–7

## Gas Turbine

Burns natural gas, fuel gas, hydrogen or fuel oil for power; quick to start and powerful. Don't waste the hot exhaust: a heat recovery boiler behind it makes steam, and together they form a combined cycle. The turbine blades wear, so keep superalloy blades on hand.

- Structure: Modular: head + stage 1–6 + tail, cross-section 3×3; controller: Gas Turbine Controller
- Ports: Fluid 1–3, Energy 1–2, Maintenance 0–1

## Heat Recovery Boiler

Takes the gas turbine's hot exhaust and makes superheated high-pressure steam without burning anything. Paired with a gas turbine as a combined cycle, the same fuel gives a lot more power.

- Structure: 3×3×4 (W×D×H); controller: Heat Recovery Boiler Controller
- Ports: Fluid 0–4

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Hot Exhaust Gas 1000 mB (≥450 °C) + Water 120 mB | High-Pressure Superheated Steam 120 mB @40 bar | 1 s | — | — |

## Precision Casting Furnace

Pours molten superalloy into ceramic shells to cast turbine blades, and can also cast superalloy ingots. Gas turbine blades can only come from here.

- Structure: 3×3×4 (W×D×H); controller: Precision Casting Furnace Controller
- Ports: Item 0–2, Fluid 0–1, Energy 1–1

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Ceramic Shell Mould ×2 + Technical Dossier (Twin-cavity casting) (not consumed) ×1 + Molten Superalloy 576 mB (≥1350 °C) | Superalloy Turbine Blade ×4 | 36 s | 22 kW electric | — |
| Ceramic Shell Mould ×1 + Technical Dossier (Shared-shell casting) (not consumed) ×1 + Molten Superalloy 576 mB (≥1350 °C) | Superalloy Turbine Blade ×4 | 40 s | 20 kW electric | — |
| Ceramic Shell Mould ×2 + Technical Dossier (Rapid blade casting) (not consumed) ×1 + Molten Superalloy 576 mB (≥1350 °C) | Superalloy Turbine Blade ×4 | 28 s | 30 kW electric | — |
| Molten Superalloy 144 mB (≥1350 °C) | Superalloy Ingot ×1 | 10 s | 8 kW electric | — |
| Ceramic Shell Mould ×1 + Molten Superalloy 288 mB (≥1350 °C) | Superalloy Turbine Blade ×2 | 20 s | 20 kW electric | — |

## Flow Battery Station

Large-scale storage: capacity depends on how much vanadium electrolyte you fill it with, up to 800 MJ per section. It is a little less efficient than battery modules but holds much more. Make vanadium electrolyte in the chemical reactor from vanadium pentoxide and sulfuric acid.

- Structure: Modular: head + stack 1–16 + tail, cross-section 5×3; controller: Flow Battery Station Controller
- Ports: Energy 2–7, Fluid 1–2

## EHV Substation

Steps between HV and EHV. EHV lines carry large amounts of power over long distances, which suits connecting remote power plants to the main factory.

- Structure: 5×3×5 (W×D×H); controller: EHV Substation Controller
- Ports: Energy 2–20, Maintenance 0–1
- 2 module slot(s): Energy Meter Module, Substation Breaker Module

## UHV Substation

The top level of the grid, stepping EHV up to UHV. It needs arc contacts and UHV breakers, so it is a late-game facility.

- Structure: 7×3×6 (W×D×H); controller: UHV Substation Controller
- Ports: Energy 2–24, Maintenance 0–1
- 2 module slot(s): Energy Meter Module, Substation Breaker Module

## Rectifier Station

Converts AC to DC at the same voltage level. DC machines, batteries and DC transmission draw from it.

- Structure: 3×3×4 (W×D×H); controller: Rectifier Station Controller
- Ports: Energy 2–12

## Inverter Station

Converts DC to AC and feeds an existing AC grid. It is grid-following only: a generator or grid-forming inverter must already be running on that grid, or it outputs nothing.

- Structure: 3×3×4 (W×D×H); controller: Inverter Station Controller
- Ports: Energy 2–12

## Grid-Forming Inverter

Converts DC to AC like the inverter station, but it can establish a grid on its own without a generator. An island grid powered only by batteries or flow batteries needs one.

- Structure: 3×3×4 (W×D×H); controller: Grid-Forming Inverter Controller
- Ports: Energy 2–12

## DC-DC Converter

Converts between DC grids at different voltage levels.

- Structure: 3×3×4 (W×D×H); controller: DC-DC Converter Controller
- Ports: Energy 2–12

## HVDC Converter Station

Put one at each end of a DC link, one rectifying and one inverting; switch with the wrench. AC losses grow with line length, and past roughly 2000 blocks DC is the better deal.

- Structure: 5×3×5 (W×D×H); controller: HVDC Converter Station Controller
- Ports: Energy 2–16

## Heat Treatment Furnace

Heat-treats tools, jaw plates, drawing dies and rolls at 820–950 °C. Water quench and temper is the usual choice; brine quench is harder but brittle; burying the part in sand and cooling slowly anneals it and removes the previous treatment. Lathes, mills and similar machines need quenched and tempered tools.

- Structure: 3×3×3 (W×D×H); controller: Heat Treatment Furnace Controller
- Ports: Item 0–2, Fluid 0–2, Energy 1–2, Heat 0–2
- Thermal: target 880 °C, max heating 30 kW, electric heating

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Carbon Tool Steel Tool ×1 + Water 100 mB | Carbon Tool Steel Tool ×1 (quenched and tempered) + Low-Pressure Steam 50 mB | 20 s | 2 kW electric | ≥820 °C |
| Carbon Tool Steel Tool ×1 + Sand ×2 | Carbon Tool Steel Tool ×1 (annealed) | 30 s | 2 kW electric | ≥820 °C |
| Carbon Tool Steel Tool ×1 + Brine 100 mB | Carbon Tool Steel Tool ×1 (quenched, untempered) + Low-Pressure Steam 50 mB | 10 s | 2 kW electric | ≥820 °C |
| Drawing Die ×1 + Water 100 mB | Drawing Die ×1 (quenched and tempered) + Low-Pressure Steam 50 mB | 20 s | 2 kW electric | ≥820 °C |
| Drawing Die ×1 + Sand ×2 | Drawing Die ×1 (annealed) | 30 s | 2 kW electric | ≥820 °C |
| Drawing Die ×1 + Brine 100 mB | Drawing Die ×1 (quenched, untempered) + Low-Pressure Steam 50 mB | 10 s | 2 kW electric | ≥820 °C |
| Flat Roll ×1 + Water 100 mB | Flat Roll ×1 (quenched and tempered) + Low-Pressure Steam 50 mB | 20 s | 2 kW electric | ≥820 °C |
| Flat Roll ×1 + Sand ×2 | Flat Roll ×1 (annealed) | 30 s | 2 kW electric | ≥820 °C |
| Flat Roll ×1 + Brine 100 mB | Flat Roll ×1 (quenched, untempered) + Low-Pressure Steam 50 mB | 10 s | 2 kW electric | ≥820 °C |
| Groove Roll ×1 + Water 100 mB | Groove Roll ×1 (quenched and tempered) + Low-Pressure Steam 50 mB | 20 s | 2 kW electric | ≥820 °C |
| Groove Roll ×1 + Sand ×2 | Groove Roll ×1 (annealed) | 30 s | 2 kW electric | ≥820 °C |
| Groove Roll ×1 + Brine 100 mB | Groove Roll ×1 (quenched, untempered) + Low-Pressure Steam 50 mB | 10 s | 2 kW electric | ≥820 °C |
| High-Speed Steel Tool ×1 + Water 100 mB | High-Speed Steel Tool ×1 (quenched and tempered) + Low-Pressure Steam 50 mB | 20 s | 2 kW electric | ≥820 °C |
| High-Speed Steel Tool ×1 + Sand ×2 | High-Speed Steel Tool ×1 (annealed) | 30 s | 2 kW electric | ≥820 °C |
| High-Speed Steel Tool ×1 + Brine 100 mB | High-Speed Steel Tool ×1 (quenched, untempered) + Low-Pressure Steam 50 mB | 10 s | 2 kW electric | ≥820 °C |
| Wear-Resistant Jaw Plate ×2 + Water 200 mB | Wear-Resistant Jaw Plate ×2 (quenched and tempered) + Low-Pressure Steam 100 mB | 20 s | 2 kW electric | ≥820 °C |
| Wear-Resistant Jaw Plate ×2 + Sand ×2 | Wear-Resistant Jaw Plate ×2 (annealed) | 30 s | 2 kW electric | ≥820 °C |
| Wear-Resistant Jaw Plate ×2 + Brine 200 mB | Wear-Resistant Jaw Plate ×2 (quenched, untempered) + Low-Pressure Steam 100 mB | 10 s | 2 kW electric | ≥820 °C |
| Piercing Roll ×1 + Water 100 mB | Piercing Roll ×1 (quenched and tempered) + Low-Pressure Steam 50 mB | 20 s | 2 kW electric | ≥820 °C |
| Piercing Roll ×1 + Sand ×2 | Piercing Roll ×1 (annealed) | 30 s | 2 kW electric | ≥820 °C |
| Piercing Roll ×1 + Brine 100 mB | Piercing Roll ×1 (quenched, untempered) + Low-Pressure Steam 50 mB | 10 s | 2 kW electric | ≥820 °C |

## Forge Press

Driven by a shaft, it forges ingots straight into plates without a whole rolling line, and forges steel rod and plate into forged steel rotors. Early on, when you just need plates, it is much cheaper than a rolling line.

- Structure: 3×3×3 (W×D×H); controller: Forge Press Controller
- Ports: Item 0–2, Shaft 1–1

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Alloy Steel Ingot ×1 | Alloy Steel Plate ×1 | 5 s | 6 kW mechanical | — |
| Aluminum Ingot ×1 | Aluminum Plate ×1 | 5 s | 6 kW mechanical | — |
| Brass Ingot ×1 | Brass Plate ×1 | 5 s | 6 kW mechanical | — |
| Bronze Ingot ×1 | Bronze Plate ×1 | 5 s | 6 kW mechanical | — |
| Copper Ingot ×1 | Copper Plate ×1 | 5 s | 6 kW mechanical | — |
| Iron Ingot ×1 | Iron Plate ×1 | 5 s | 6 kW mechanical | — |
| Nickel Ingot ×1 | Nickel Plate ×1 | 5 s | 6 kW mechanical | — |
| Stainless Steel Ingot ×1 | Stainless Steel Plate ×1 | 5 s | 6 kW mechanical | — |
| Steel Ingot ×1 | Steel Plate ×1 | 5 s | 6 kW mechanical | — |
| Superalloy Ingot ×1 | Superalloy Plate ×1 | 5 s | 6 kW mechanical | — |
| Tin Ingot ×1 | Tin Plate ×1 | 5 s | 6 kW mechanical | — |
| Steel Rod ×2 + Steel Plate ×4 | Forged Steel Turbine Rotor ×1 | 10 s | 8 kW mechanical | — |
| Zinc Ingot ×1 | Zinc Plate ×1 | 5 s | 6 kW mechanical | — |

## Drawing Bench

Draws ingots into rods and rods into wire. Drawing dies wear, and carbide dies last far longer than plain ones. All the copper wire for cables comes from here.

- Structure: 5×3×2 (W×D×H); controller: Drawing Bench Controller
- Ports: Item 0–2, Shaft 1–1, Maintenance 0–1
- Wear part: Drawing Die ×1, lasts 800 batches

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Alloy Steel Ingot ×1 | Alloy Steel Rod ×1 | 4 s | 4 kW mechanical | — |
| Aluminum Ingot ×1 | Aluminum Rod ×1 | 4 s | 4 kW mechanical | — |
| Aluminum Rod ×1 | Aluminum Wire ×2 | 3 s | 4 kW mechanical | — |
| Brass Ingot ×1 | Brass Rod ×1 | 4 s | 4 kW mechanical | — |
| Brass Rod ×1 | Brass Wire ×2 | 3 s | 4 kW mechanical | — |
| Bronze Ingot ×1 | Bronze Rod ×1 | 4 s | 4 kW mechanical | — |
| Bronze Rod ×1 | Bronze Wire ×2 | 3 s | 4 kW mechanical | — |
| Copper Ingot ×1 | Copper Rod ×1 | 4 s | 4 kW mechanical | — |
| Copper Rod ×1 | Copper Wire ×2 | 3 s | 4 kW mechanical | — |
| Gold Ingot ×1 | Gold Bonding Wire ×4 | 4 s | 4 kW mechanical | — |
| Iron Ingot ×1 | Iron Rod ×1 | 4 s | 4 kW mechanical | — |
| Iron Rod ×1 | Iron Wire ×2 | 3 s | 4 kW mechanical | — |
| Platinum Ingot ×1 | Platinum Rod ×1 | 4 s | 4 kW mechanical | — |
| Platinum Rod ×1 | Platinum Wire ×2 | 3 s | 4 kW mechanical | — |
| Polypropylene Pellets ×1 | String ×4 | 2 s | 2 kW mechanical | — |
| Stainless Steel Ingot ×1 | Stainless Steel Rod ×1 | 4 s | 4 kW mechanical | — |
| Steel Ingot ×1 | Steel Rod ×1 | 4 s | 4 kW mechanical | — |
| Steel Rod ×1 | Steel Wire ×2 | 3 s | 4 kW mechanical | — |
| Superalloy Ingot ×1 | Superalloy Rod ×1 | 4 s | 4 kW mechanical | — |
| Tin Ingot ×1 | Tin Rod ×1 | 4 s | 4 kW mechanical | — |
| Tin Rod ×1 | Tin Wire ×2 | 3 s | 4 kW mechanical | — |
| Tungsten Ingot ×1 | Tungsten Rod ×1 | 4 s | 4 kW mechanical | — |
| Tungsten Rod ×1 | Tungsten Wire ×2 | 3 s | 4 kW mechanical | — |
| Zinc Ingot ×1 | Zinc Rod ×1 | 4 s | 4 kW mechanical | — |
| Zinc Rod ×1 | Zinc Wire ×2 | 3 s | 4 kW mechanical | — |

## Flue Gas Scrubber

Washes sulfur dioxide and dust out of flue gas with limestone and water, giving gypsum. Cell fumes and hot exhaust can both be piped in and released clean, so pollution doesn't spread.

- Structure: 3×3×5 (W×D×H); controller: Flue Gas Scrubber Controller
- Ports: Item 0–3, Fluid 0–4, Energy 1–1

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Limestone ×1 + Electrolysis Flue Gas 1000 mB + Water 200 mB | Gypsum ×1 + Treated Flue Gas 1000 mB | 5 s | 4 kW electric | — |
| Hot Exhaust Gas 2000 mB + Water 100 mB | Treated Flue Gas 2000 mB | 5 s | 2 kW electric | — |
| Limestone ×2 + Sulfur Dioxide 1000 mB + Water 500 mB | Gypsum ×2 + Treated Flue Gas 1000 mB | 5 s | 4 kW electric | — |

## Water Treatment Plant

Cleans waste water, oily water and spent cutting fluid back into water, with sludge for the tailings pond. Clean water goes back to the boilers and flotation, so your water use can run in a loop.

- Structure: 5×3×3 (W×D×H); controller: Water Treatment Plant Controller
- Ports: Item 0–3, Fluid 0–4, Energy 1–1

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Caustic Soda Solution 500 mB + Sulfuric Acid 100 mB | Sludge ×1 + Water 550 mB | 5 s | 2 kW electric | — |
| Crude Oil 1000 mB | Sludge ×2 + Water 600 mB | 10 s | 3 kW electric | — |
| Cutting Fluid 1000 mB | Sludge ×1 + Water 800 mB | 5 s | 2 kW electric | — |
| Fuel Oil 1000 mB | Sludge ×2 + Water 600 mB | 10 s | 3 kW electric | — |
| Heavy Oil 1000 mB | Sludge ×2 + Water 600 mB | 10 s | 3 kW electric | — |
| Limestone ×1 + Sulfuric Acid 500 mB | Gypsum ×1 + Water 450 mB | 5 s | 2 kW electric | — |

## Tailings Pond

Stores tailings, red mud, ash, arc furnace dust and other waste, slowly releasing a little water. Without one, that waste fills your chests or piles up on the ground.

- Structure: 5×5×2 (W×D×H); controller: Tailings Pond Controller
- Ports: Item 0–2, Fluid 0–2

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Ash ×4 | Water 50 mB | 10 s | — | — |
| Arc Furnace Dust ×4 | Water 50 mB | 10 s | — | — |
| Red Mud ×4 | Water 100 mB | 10 s | — | — |
| Sludge ×4 | Water 100 mB | 10 s | — | — |
| Tailings ×4 | Water 200 mB | 10 s | — | — |

## Cubic Press

Six anvils press graphite with an iron-nickel catalyst at high temperature to make industrial diamond, and the catalyst often survives. Diamond goes into drawing dies, wire saws and tools.

- Structure: 3×3×3 (W×D×H); controller: Cubic Press Controller
- Ports: Item 0–2, Energy 1–1, Heat 0–2
- Thermal: target 1550 °C, max heating 60 kW, electric heating

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Graphite ×1 + Fe-Ni Catalyst ×1 | Industrial Diamond ×1 + Fe-Ni Catalyst ×1 (80%) | 30 s | 200 kW electric | ≥1500 °C |

## Seawater Intake

A full wall of seaglass intake screens on the back sits in the sea; with all 9 screens wet it draws 4500 mB of seawater per second. It only works in ocean or beach biomes, and stops when the chunk's water becomes moderately polluted.

- Structure: 3×3×3 (W×D×H); controller: Seawater Intake Controller
- Ports: Fluid 1–2, Energy 1–2

## Reverse Engineering Lab

At cleanliness 2, open an intact sample with a Nether Star. Tune the prototype and simulate for free. A physical trial consumes all kits. Passing earns a reusable production dossier.

- Structure: 5×3×3 (W×D×H); controller: Reverse Engineering Lab Controller
- Ports: Item 0–3, Energy 1–1
- 4 module slot(s): HEPA Filter Unit, Microscopy Station, Precision Sectioning Stage, Composition Spectrometer

## Small Steam Engine

The earliest engine: takes low- or high-pressure steam and outputs mechanical power at its shaft port, just right for a jaw crusher or a DC generator. It isn't very efficient, and most of the exhaust steam condenses to water you can send back to the boiler.

- Structure: 3×2×3 (W×D×H); controller: Small Steam Engine Controller
- Ports: Fluid 1–2, Shaft 1–1

## Steam Hammer

Hammers ingots into plates with low-pressure steam; no shaft and no electricity needed. Before you have a grid, it is the easiest way to make plates.

- Structure: 3×3×4 (W×D×H); controller: Steam Hammer Controller
- Ports: Item 0–2, Fluid 0–1

| Input | Output | Time | Energy | Conditions |
|---|---|---|---|---|
| Alloy Steel Ingot ×1 + Low-Pressure Steam 100 mB | Alloy Steel Plate ×1 | 3 s | — | — |
| Aluminum Ingot ×1 + Low-Pressure Steam 100 mB | Aluminum Plate ×1 | 3 s | — | — |
| Brass Ingot ×1 + Low-Pressure Steam 100 mB | Brass Plate ×1 | 3 s | — | — |
| Bronze Ingot ×1 + Low-Pressure Steam 100 mB | Bronze Plate ×1 | 3 s | — | — |
| Copper Ingot ×1 + Low-Pressure Steam 100 mB | Copper Plate ×1 | 3 s | — | — |
| Iron Ingot ×1 + Low-Pressure Steam 100 mB | Iron Plate ×1 | 3 s | — | — |
| Nickel Ingot ×1 + Low-Pressure Steam 100 mB | Nickel Plate ×1 | 3 s | — | — |
| Stainless Steel Ingot ×1 + Low-Pressure Steam 100 mB | Stainless Steel Plate ×1 | 3 s | — | — |
| Steel Ingot ×1 + Low-Pressure Steam 100 mB | Steel Plate ×1 | 3 s | — | — |
| Superalloy Ingot ×1 + Low-Pressure Steam 100 mB | Superalloy Plate ×1 | 3 s | — | — |
| Tin Ingot ×1 + Low-Pressure Steam 100 mB | Tin Plate ×1 | 3 s | — | — |
| Zinc Ingot ×1 + Low-Pressure Steam 100 mB | Zinc Plate ×1 | 3 s | — | — |

## Stationary Mining Rig

A modular multiblock miner positioned beside an ore deposit. Configure its box via PLC (`.x0`/`.x1`/`.z0`/`.z1` up to ±16 blocks, `.ymin`/`.ymax` down to bedrock) and mode (`.mode = 0` selective mining of `#c:ores` and limestone; `.mode = 1` full excavation routing waste rock to the byproduct output port). Installing 1–4 drill segments sets the break rate (1–4 blocks/tick). Draws electric or mechanical energy by block hardness, wears cutter picks replaced through a maintenance port, and halts with a flooded alert on fluid sources until drained.

- Structure: Modular: head + drill 1–4 + tail, cross-section 3×3; controller: Stationary Mining Rig Controller
- Ports: Item 1–3, Energy 0–1, Shaft 0–1, Maintenance 0–1, Data 0–1
- Wear part: Cutter Pick ×4, lasts 1000 batches

## Hand Crusher (single block)

Your first machine: put ore on it and right-click the crank until it produces crushed ore. Crushed ore smelts into more ingots than raw ore, so it is worth cranking even by hand. Automate it later with the jaw crusher.

| Input | Output | Cranks | Energy | Conditions |
|---|---|---|---|---|
| Alloy Steel Ingot ×1 | Alloy Steel Dust ×1 | 16 | — | — |
| Aluminum Ingot ×1 | Aluminum Dust ×1 | 16 | — | — |
| Bauxite ×1 | Crushed Bauxite ×1 + Crushed Bauxite ×1 (50%) | 8 | — | — |
| Brass Ingot ×1 | Brass Dust ×1 | 16 | — | — |
| Bronze Ingot ×1 | Bronze Dust ×1 | 16 | — | — |
| Cassiterite ×1 | Crushed Tin Ore ×1 + Crushed Tin Ore ×1 (50%) | 8 | — | — |
| Chalcopyrite ×1 | Crushed Copper Ore ×1 + Crushed Copper Ore ×1 (50%) | 8 | — | — |
| Cobblestone ×1 | Gravel ×1 | 4 | — | — |
| Coal Coke ×1 | Coke Dust ×2 | 16 | — | — |
| Copper Ingot ×1 | Copper Dust ×1 | 16 | — | — |
| Gravel ×1 | Sand ×1 | 4 | — | — |
| Hematite ×1 | Crushed Iron Ore ×1 + Crushed Iron Ore ×1 (50%) | 8 | — | — |
| Iridium Ingot ×1 | Iridium Dust ×1 | 16 | — | — |
| Iron Ingot ×1 | Iron Dust ×1 | 16 | — | — |
| Magnetite ×1 | Crushed Iron Ore ×1 + Crushed Iron Ore ×1 (50%) | 8 | — | — |
| Nickel Ingot ×1 | Nickel Dust ×1 | 16 | — | — |
| Platinum Ingot ×1 | Platinum Dust ×1 | 16 | — | — |
| Raw Copper ×1 | Crushed Copper Ore ×1 + Crushed Copper Ore ×1 (50%) | 8 | — | — |
| Raw Iron ×1 | Crushed Iron Ore ×1 + Crushed Iron Ore ×1 (50%) | 8 | — | — |
| Rhodium Ingot ×1 | Rhodium Dust ×1 | 16 | — | — |
| Sphalerite ×1 | Crushed Zinc Ore ×1 + Crushed Zinc Ore ×1 (50%) | 8 | — | — |
| Stainless Steel Ingot ×1 | Stainless Steel Dust ×1 | 16 | — | — |
| Steel Ingot ×1 | Steel Dust ×1 | 16 | — | — |
| Superalloy Ingot ×1 | Superalloy Dust ×1 | 16 | — | — |
| Tin Ingot ×1 | Tin Dust ×1 | 16 | — | — |
| Tungsten Ingot ×1 | Tungsten Dust ×1 | 16 | — | — |
| Zinc Ingot ×1 | Zinc Dust ×1 | 16 | — | — |
