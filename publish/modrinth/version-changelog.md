**Fixes the 0.2.0 startup crash** (`NoClassDefFoundError` while loading mods, issue #4). Please replace 0.2.0 with this version.

- Steam-age power: small steam engine, water wheel, 3×3 large water wheel and steam hammer, usable before the turbine set
- Moving machines: water wheels, flywheel, motors, blower, pumps, gearbox, gas compressor, DC generator, hand crusher, the steam hammer ram, the steam engine flywheel and the machine tool and agitator modules are now real models with animated parts that follow the actual speed
- Viewing windows: steam turbine stages, the machining center and the chemical reactor accept industrial glass in place of casing, so the spinning turbine rotors, machine tools and paddles are visible
- Alloys by charge ratio: the arc furnace judges brass and bronze by the actual composition; other ratios give off-spec alloy ingots
- Fluid purity: trichlorosilane must be rectified to electronic grade before it makes polysilicon
- Heat treatment: water quench and temper, brine quench, or anneal in sand; each changes the hardness grade and part life
- Buckets and other fluid containers keep temperature, pressure and purity
- Environmental engineering: water discolours in polluted chunks, tailings ponds have a capacity, screens for chimneys, outfalls and environment monitors
- PLC single step and forced variables
- Client config (`config/mi-client.toml`): °C or K, bar or kPa, render detail, water tint
- Lead and off-spec alloy ingots use the same ingot icon as other metals
- mi-api 0.6.0: public room framework (issue #3 P2), composite and spatial structure JSON

Existing worlds upgrade in place: trichlorosilane already in tanks needs one pass through the distillation tower, tailings ponds start counting from empty, and arc furnace charges outside the brass and bronze ranges now give off-spec alloy.

Full changelog: https://github.com/Nexa-MC/ModernIndustry/blob/main/CHANGELOG.md
