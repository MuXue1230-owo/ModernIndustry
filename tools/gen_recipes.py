"""生成工作台合成配方（data/mi/recipe/crafting）。

科技顺序（玩家从原版材料起步，不需要创造模式）：
  T0 原版：焦炉砖、耐火砖、铁质机壳、端口、扳手 → 焦炉、高炉、热风炉
  T1 铁 + 铜：铜线圈、汽轮机转子、颚板 → 锅炉、汽轮机、变电站、电动机、颚式破碎机
  T2 钢：钢锭（连铸机 → 飞剪，不过机架即出锭）→ 钢框架、轧辊 → 轧机、浮选、大锅炉
金属板可以手工合成（2 锭 → 2 板，与规格「手工 1 锭 → 1 板」同比），轧制线的优势在于 1 锭 → 2 薄板 / 4 线材。
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import unify  # noqa: E402
import shutil

OUT = "mi-machines/src/main/resources/data/mi/recipe/crafting"
MAT = "mi-material/src/main/resources/data/mi/mi/material"


def ing(x):
    # 材料原料统一成 c: 标签（tools/unify.py），别的模组的同种材料也能用；写好的自定义原料（dict）原样用
    if isinstance(x, dict):
        return x
    return unify.ingredient(x if x.startswith("#") or ":" in x else "mi:" + x)


def res(x):
    return x if ":" in x else "mi:" + x


recipes = {}


def shaped(name, pattern, key, result=None, count=1):
    recipes[name] = {"type": "minecraft:crafting_shaped", "category": "misc", "pattern": pattern,
                     "key": {k: ing(v) for k, v in key.items()},
                     "result": {"id": res(result or name), "count": count}}


def shapeless(name, items, result=None, count=1):
    recipes[name] = {"type": "minecraft:crafting_shapeless", "category": "misc",
                     "ingredients": [ing(i) for i in items], "result": {"id": res(result or name), "count": count}}


# ---------- T0：原版材料 ----------
shapeless("coal_from_bituminous", ["mi:bituminous_coal"], result="minecraft:coal")
shaped("coke_oven_bricks", ["BSB", "SBS", "BSB"], {"B": "minecraft:brick", "S": "minecraft:sand"}, count=4)
shaped("refractory_bricks", ["BCB", "CFC", "BCB"], {"B": "minecraft:brick", "C": "minecraft:clay_ball", "F": "minecraft:flint"}, count=4)
shaped("machine_casing", ["ISI", "S S", "ISI"], {"I": "minecraft:iron_ingot", "S": "minecraft:smooth_stone"}, count=4)
shaped("industrial_glass", [" G ", "GIG", " G "], {"G": "minecraft:glass", "I": "minecraft:iron_ingot"}, count=4)
shapeless("insulation", ["#minecraft:wool", "minecraft:clay_ball"], count=4)
shapeless("limestone", ["minecraft:cobblestone", "minecraft:bone_meal"], count=2)
shapeless("limestone_from_calcite", ["minecraft:calcite"], result="limestone")
shaped("wrench", ["I I", " I ", " I "], {"I": "minecraft:iron_ingot"})
shaped("carbon_electrode", ["K", "K", "K"], {"K": "coke"})

# 端口：机壳 + 介质件 + 漏斗（进料）/ 投掷器（出料）
for port, medium in (("item", "minecraft:chest"), ("fluid", "minecraft:bucket"), ("lv_energy", "lv_cable"),
                     ("mv_energy", "mv_cable"), ("hv_energy", "hv_cable"), ("ehv_energy", "ehv_cable"), ("uhv_energy", "uhv_cable"), ("shaft", "shaft"), ("link", "minecraft:piston")):
    in_name = f"{port}_input_port" if port in ("item", "fluid", "link") else f"{port}_port"
    out_name = f"{port}_output_port"
    shapeless(in_name, ["machine_casing", medium, "minecraft:hopper"])
    shapeless(out_name, ["machine_casing", medium, "minecraft:dropper"])

# ---------- T1：铁 + 铜 ----------
shaped("copper_coil", ["CCC", "CIC", "CCC"], {"C": "minecraft:copper_ingot", "I": "minecraft:iron_ingot"}, count=2)
# 铁转子：工作台拼的低档转子（锻钢转子在锻压机里做，见 gen_mvp），只能装汽轮机，通流量打折
shaped("iron_turbine_rotor", ["I I", " B ", "I I"], {"I": "minecraft:iron_ingot", "B": "minecraft:iron_block"})
shaped("jaw_plate", ["IFI", "IFI"], {"I": "minecraft:iron_ingot", "F": "minecraft:flint"}, count=2)
shaped("lv_cable", ["NNN", "CCC", "NNN"], {"N": "insulation", "C": "minecraft:copper_ingot"}, count=12)
shaped("mv_cable", ["NNN", "CCC", "NNN"], {"N": "insulation", "C": "minecraft:copper_block"}, count=12)
shaped("shaft", ["I", "I", "I"], {"I": "minecraft:iron_ingot"}, count=4)
shaped("electric_motor", ["ICI", "CRC", "ISI"], {"I": "minecraft:iron_ingot", "C": "copper_coil", "R": "minecraft:redstone", "S": "shaft"})
shaped("air_blower", ["IBI", "BMB", "IBI"], {"I": "minecraft:iron_ingot", "B": "minecraft:iron_bars", "M": "electric_motor"})

# ---------- T2：钢 ----------
shaped("steel_frame", ["SBS", "B B", "SBS"], {"S": "mi:steel_ingot", "B": "minecraft:iron_bars"}, count=4)
shaped("flat_roll", ["SBS"], {"S": "mi:steel_ingot", "B": "minecraft:iron_block"})
shaped("groove_roll", ["SFS"], {"S": "mi:steel_ingot", "F": "minecraft:flint"})
shaped("piercing_roll", ["SPS"], {"S": "mi:steel_ingot", "P": "minecraft:pointed_dripstone"})

# ---------- 管道、水泵、齿轮箱 ----------
shaped("copper_fluid_pipe", ["PPP"], {"P": "mi:copper_plate"}, count=4)
shapeless("copper_fluid_pipe_from_pipe", ["mi:copper_pipe"], result="copper_fluid_pipe", count=2)
shaped("steel_fluid_pipe", ["PPP"], {"P": "mi:steel_plate"}, count=4)
shapeless("steel_fluid_pipe_from_pipe", ["mi:steel_pipe"], result="steel_fluid_pipe", count=2)
shapeless("lined_fluid_pipe", ["steel_fluid_pipe", "refractory_bricks"])
shapeless("insulated_steel_fluid_pipe", ["steel_fluid_pipe", "insulation"])
shapeless("heat_traced_fluid_pipe", ["insulated_steel_fluid_pipe", "lv_cable"])
shaped("auto_builder", ["SPS", "AWA", "SMS"], {"S": "mi:steel_plate", "P": "minecraft:piston", "A": "minecraft:sticky_piston", "W": "mi:wrench", "M": "mi:control_board"})
shaped("engineering_blueprint", ["PPP", "PWP", "PPP"], {"P": "minecraft:paper", "W": "minecraft:lapis_lazuli"})
shaped("clean_wall", ["QSQ", "S S", "QSQ"], {"Q": "minecraft:quartz", "S": "mi:steel_plate"}, count=8)
shaped("clean_glass", ["GSG", "S S", "GSG"], {"G": "minecraft:glass", "S": "mi:steel_plate"}, count=8)
shaped("cleanroom_controller", ["WCW", "FBF", "WMW"], {"W": "clean_wall", "C": "mi:control_board", "F": "mi:hepa_filter", "B": "machine_casing", "M": "mi:electric_motor"})
shaped("chunk_loader", ["GEG", "ECE", "GMG"], {"G": "mi:steel_plate", "E": "minecraft:ender_eye", "C": "mi:control_board", "M": "copper_coil"})
shaped("seawater_pump", ["SBS", "SMS", "SPS"], {"S": "mi:bronze_plate", "B": "minecraft:bucket", "M": "electric_motor", "P": "copper_fluid_pipe"})
shaped("water_pump", ["IBI", "IMI", "IPI"], {"I": "minecraft:iron_ingot", "B": "minecraft:bucket", "M": "electric_motor", "P": "copper_fluid_pipe"})
shaped("valve", ["PIP"], {"P": "steel_fluid_pipe", "I": "minecraft:iron_ingot"}, count=2)
# 水车：贴着流动的水出轴功（不用燃料，功率小）
shaped("water_wheel", ["IPI", "PSP", "IPI"], {"I": "minecraft:iron_ingot", "P": "#minecraft:planks", "S": "shaft"})
shaped("large_water_wheel", ["LWL", "WSW", "LWL"], {"L": "#minecraft:logs", "W": "water_wheel", "S": "shaft"})
shaped("gearbox", ["ISI", "SBS", "ISI"], {"I": "minecraft:iron_ingot", "S": "shaft", "B": "minecraft:iron_block"})
shaped("prototype_controller", ["CRC", "RMR", "CRC"], {"C": "machine_casing", "R": "minecraft:redstone", "M": "minecraft:iron_block"})

# ---------- 控制器：外壳 ×7 + 关键件 + 红石 ----------
CONTROLLERS = {
    "coke_oven_controller": ("coke_oven_bricks", "minecraft:furnace"),
    "blast_furnace_controller": ("refractory_bricks", "minecraft:blast_furnace"),
    "hot_stove_controller": ("refractory_bricks", "minecraft:furnace"),
    "converter_controller": ("refractory_bricks", "minecraft:cauldron"),
    "jaw_crusher_controller": ("machine_casing", "jaw_plate"),
    "small_boiler_controller": ("machine_casing", "minecraft:furnace"),
    "large_boiler_controller": ("steel_frame", "small_boiler_controller"),
    "steam_turbine_controller": ("machine_casing", "iron_turbine_rotor"),
    "substation_controller": ("machine_casing", "copper_coil"),
    "electric_arc_furnace_controller": ("machine_casing", "carbon_electrode"),
    "caster_controller": ("machine_casing", "minecraft:cauldron"),
    "flying_shear_controller": ("machine_casing", "minecraft:shears"),
    "rolling_stand_controller": ("steel_frame", "minecraft:piston"),
    "coiler_controller": ("steel_frame", "minecraft:sticky_piston"),
    "flotation_plant_controller": ("machine_casing", "industrial_glass"),  # 难度曲线规格 4.1 d：浮选回到 T1
    "fluid_tank_controller": ("machine_casing", "minecraft:bucket"),
    # T1 附属结构：小型蒸汽机（带破碎机、直流发电机）、蒸汽锤（蒸汽锻板）
    "steam_engine_controller": ("machine_casing", "minecraft:piston"),
    "steam_hammer_controller": ("machine_casing", "minecraft:anvil"),
}
for c, (frame, key) in CONTROLLERS.items():
    shaped(c, ["FKF", "FRF", "FFF"], {"F": frame, "K": key, "R": "minecraft:redstone"})


# ---------- 有色冶金 ----------
CONTROLLERS2 = {
    "copper_zinc_plant_controller": ("refractory_bricks", "minecraft:smoker"),
    "acid_plant_controller": ("machine_casing", "minecraft:glass_bottle"),
    "electrolysis_plant_controller": ("machine_casing", "copper_coil"),
    "alumina_refinery_controller": ("steel_frame", "minecraft:cauldron"),
    "aluminum_smelter_controller": ("refractory_bricks", "copper_coil"),
}
for c, (frame, key) in CONTROLLERS2.items():
    shaped(c, ["FKF", "FRF", "FFF"], {"F": frame, "K": key, "R": "minecraft:redstone"})
shaped("catalyst_bed", ["VVV", "VCV", "VVV"], {"V": "vanadium_pentoxide", "C": "machine_casing"})
shapeless("brine_bucket", ["minecraft:water_bucket", "rock_salt", "rock_salt", "rock_salt", "rock_salt"])


# ---------- 基础控制与保护 ----------
shaped("programmable_controller", ["CIC", "BQB", "CRC"], {"C": "machine_casing", "I": "mi:integrated_circuit", "B": "mi:control_board", "Q": "basic_controller", "R": "minecraft:redstone"})
shaped("factory_controller", ["IPI", "PSP", "IDI"], {"I": "mi:integrated_circuit", "P": "programmable_controller",
                                                    "S": "mi:superconducting_wire", "D": "data_cable"})
shaped("dot_matrix_display", ["GGG", "RIR", " D "], {"G": "minecraft:glass_pane", "I": "mi:integrated_circuit",
                                                     "R": "minecraft:redstone", "D": "data_cable"})
shaped("telemetry_board", ["GGG", "IRI", " D "], {"G": "minecraft:glass_pane", "I": "mi:integrated_circuit",
                                                  "R": "minecraft:redstone", "D": "data_cable"})
shaped("basic_controller", ["CRC", "RQR", "CRC"], {"C": "machine_casing", "R": "minecraft:redstone", "Q": "minecraft:comparator"})
shaped("data_cable", ["WRW"], {"W": "mi:copper_wire", "R": "minecraft:redstone"}, count=8)
for n, k in [("temperature_sensor", "minecraft:copper_ingot"), ("pressure_sensor", "minecraft:piston"),
             ("level_sensor", "minecraft:bucket"), ("inventory_sensor", "minecraft:hopper"), ("power_sensor", "copper_coil"),
             ("flow_sensor", "minecraft:water_bucket"), ("rpm_sensor", "minecraft:clock"),
             ("counter_sensor", "minecraft:comparator"), ("structure_sensor", "machine_casing")]:
    # 难度曲线规格 4.3：压力、液位、流量这类流体仪表的壳体用黄铜（现实里阀门、仪表的标准材料），给黄铜找下游
    shell = "mi:brass_plate" if n in ("pressure_sensor", "level_sensor", "flow_sensor") else "machine_casing"
    shaped(n, [" K ", "CQC"], {"K": k, "C": shell, "Q": "minecraft:comparator"})
# 规格 4.4：普通温度传感器量程到 600 °C；烈焰热电腿做高量程（1300 °C），铂铑热电偶做超高温（1800 °C），
# 望远镜做光学高温计（主世界就能做，只看设施炉温）；幽匿感测体做振动传感器，回响碎片做高灵敏版
for n, k in [("high_temperature_sensor", "mi:thermoelectric_leg"), ("ultra_high_temperature_sensor", "mi:pt_rh_thermocouple"),
             ("pyrometer_sensor", "minecraft:spyglass"), ("vibration_sensor", "minecraft:sculk_sensor")]:
    shaped(n, [" K ", "CQC"], {"K": k, "C": "machine_casing", "Q": "minecraft:comparator"})
# 工业 LED 灯：铝板散热器 + 白光 LED + 玻璃罩
shaped("industrial_led_lamp", ["AWA", "LLL", "GGG"], {"A": "#c:plates/aluminum", "W": "mi:copper_wire", "L": "white_led",
                                                     "G": "minecraft:glass_pane"}, count=4)
# 温差发电模块：烈焰热电腿夹在铝板散热片之间，铜线引出
shaped("thermoelectric_generator", ["ALA", "LWL", "ALA"], {"A": "#c:plates/aluminum", "L": "mi:thermoelectric_leg", "W": "mi:copper_wire"})
# 末影珍珠当高稳频率基准（恒温晶振 / 原子钟的作用）：PMU 与微波中继
shaped("frequency_reference", ["QEQ", " I "], {"Q": "minecraft:quartz", "E": "minecraft:ender_pearl", "I": "mi:integrated_circuit"})
shaped("phasor_measurement_unit", [" F ", "CQC"], {"F": "mi:frequency_reference", "C": "machine_casing", "Q": "minecraft:comparator"})
shaped("microwave_relay", ["AFA", "AIA", " M "], {"A": "#c:plates/aluminum", "F": "mi:frequency_reference", "I": "mi:integrated_circuit", "M": "machine_casing"}, count=2)
# 海晶取水格栅：青铜框 + 海晶碎片格栅 + 海晶砂粒（防附着涂层）；大型海水取水口控制器
shaped("intake_screen", ["BPB", "PCP", "BPB"], {"B": "mi:bronze_plate", "P": "minecraft:prismarine_shard", "C": "minecraft:prismarine_crystals"}, count=4)
shaped("seawater_intake_controller", ["SKS", "SRS", "SSS"], {"S": "intake_screen", "K": "seawater_pump", "R": "minecraft:redstone"})
shaped("precise_vibration_sensor", [" E ", "IVI"], {"E": "minecraft:echo_shard", "V": "vibration_sensor", "I": "mi:integrated_circuit"})
shaped("lv_breaker", ["CLC"], {"C": "lv_cable", "L": "minecraft:lever"})
shaped("mv_breaker", ["CLC"], {"C": "mv_cable", "L": "minecraft:lever"})
shaped("overvoltage_protector", ["RCR"], {"R": "minecraft:redstone", "C": "copper_coil"})
shaped("grid_tie_converter", ["CWC", "LRM", "CWC"], {"C": "machine_casing", "W": "copper_coil", "L": "lv_cable", "M": "mv_cable", "R": "minecraft:redstone_block"})
# 机械动力兼容：动力耦合器（只在装了 Create 时存在）
shaped("power_coupler", ["CSC", "GBG", "CAC"], {"C": "machine_casing", "S": "shaft", "G": "gearbox", "B": "minecraft:iron_block", "A": "create:shaft"})
recipes["power_coupler"] = {"neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": "create"}], **recipes["power_coupler"]}


# ---------- 物流 ----------
shaped("conveyor", ["LLL", "IRI"], {"L": "minecraft:leather", "I": "minecraft:iron_ingot", "R": "minecraft:redstone"}, count=8)
shaped("sorter", ["C", "Q"], {"C": "conveyor", "Q": "minecraft:comparator"})
# 传送带三档：普通 2.5 格/秒、快速 5 格/秒、极速 10 格/秒
shaped("fast_conveyor", ["CCC", "SMS"], {"C": "conveyor", "S": "mi:steel_plate", "M": "electric_motor"}, count=3)
shaped("express_conveyor", ["FFF", "AMA", " B "], {"F": "fast_conveyor", "A": "mi:aluminum_plate", "M": "electric_motor", "B": "mi:control_board"}, count=3)
shaped("item_funnel", ["I I", "IHI", " P "], {"I": "minecraft:iron_ingot", "H": "minecraft:hopper", "P": "minecraft:copper_ingot"}, count=2)
shaped("robotic_arm", [" I ", " P ", "CMC"], {"I": "minecraft:iron_ingot", "P": "minecraft:piston", "C": "machine_casing", "M": "electric_motor"})


# ---------- 机加工 ----------
shaped("machining_center_controller", ["FKF", "FRF", "FFF"], {"F": "steel_frame", "K": "minecraft:grindstone", "R": "minecraft:redstone"})
shaped("hss_tool", [" V", "S "], {"V": "vanadium_pentoxide", "S": "mi:steel_ingot"})
# 碳素工具钢刀具（难度曲线规格 4.1 a）：高速钢之前的做法，淬火后能车普通钢，但红硬性差、寿命只有 1/4
shaped("carbon_tool_steel_tool", [" S", "R "], {"S": "mi:steel_ingot", "R": "mi:steel_rod"})
# 手工钢齿轮（规格 4.1 c）：没有铣床时靠锉削，4 板出 1 个；机加工中心 1 板出 2 个
shaped("steel_gear_by_hand", [" P ", "PIP", " P "], {"P": "#c:plates/steel", "I": "minecraft:iron_ingot"}, result="steel_gear")
# 机床的刀具：#mi:cutting_tools 里任一把，必须热处理过（淬火 + 回火）
TOOL = {"type": "neoforge:compound", "children": [
    {"type": "neoforge:components", "items": "#mi:cutting_tools", "components": {"mi:heat_treatment": 1}},
    {"item": "mi:carbide_tool"}]}  # 硬质合金刀具不用热处理
shaped("lathe", ["TST", "CMC"], {"T": TOOL, "S": "mi:steel_rod", "C": "machine_casing", "M": "electric_motor"})
shaped("milling_machine", ["TGT", "CMC"], {"T": TOOL, "G": "mi:steel_gear", "C": "machine_casing", "M": "electric_motor"})
shaped("drill_press", ["TPT", "CMC"], {"T": TOOL, "P": "minecraft:piston", "C": "machine_casing", "M": "electric_motor"})
shaped("grinder", ["TGT", "CMC"], {"T": TOOL, "G": "minecraft:grindstone", "C": "machine_casing", "M": "electric_motor"})


# ---------- 装配 ----------
shaped("hand_assembly_bench", ["III", "PCP", "P P"], {"I": "minecraft:iron_ingot", "C": "minecraft:crafting_table", "P": "#minecraft:planks"})
shaped("assembly_station_controller", ["FKF", "FRF", "FFF"], {"F": "steel_frame", "K": "robotic_arm", "R": "minecraft:redstone"})
shaped("assembly_robot", ["CKC", "CBC", "CCC"], {"C": "machine_casing", "K": "robotic_arm", "B": "mi:bolt"})
shaped("soldering_unit", ["CWC", "WRW", "CTC"], {"C": "machine_casing", "W": "mi:copper_wire", "R": "minecraft:redstone", "T": "minecraft:iron_ingot"})
shaped("test_bench", ["CGC", "RQR", "CCC"], {"C": "machine_casing", "G": "minecraft:glass_pane", "R": "minecraft:redstone", "Q": "minecraft:comparator"})
shaped("electronic_component", ["QWQ", "RRR"], {"Q": "mi:quartz_sand", "W": "mi:copper_wire", "R": "minecraft:redstone"}, count=8)
shaped("motor_housing", ["PPP", "P P", "PPP"], {"P": "mi:steel_plate"}, count=2)
shaped("pump_casing", ["P P", "P P", "PPP"], {"P": "mi:steel_plate"}, count=2)


# ---------- 石化 ----------
shaped("network_monitor", ["IGI", "ICI", "IDI"], {"I": "minecraft:iron_ingot", "G": "minecraft:glass_pane", "C": "mi:control_board", "D": "data_cable"})
shapeless("program_card", ["minecraft:paper", "minecraft:redstone", "minecraft:gold_nugget"], count=2)
shaped("prospector", [" G ", "ICI", " R "], {"G": "minecraft:glass_pane", "I": "minecraft:iron_ingot", "C": "minecraft:compass", "R": "minecraft:redstone"})

# ---------- 环境工程（主规格 8.9） ----------
shaped("chimney", ["B B", "BPB", "BBB"], {"B": "minecraft:bricks", "P": "copper_fluid_pipe"})
shaped("outfall", ["I I", "IPI", "III"], {"I": "minecraft:iron_ingot", "P": "copper_fluid_pipe"})
shaped("environment_monitor", ["IGI", "IRI", "ICI"], {"I": "minecraft:iron_ingot", "G": "minecraft:glass_pane", "R": "minecraft:redstone",
                                                      "C": "minecraft:copper_ingot"})
shapeless("soil_conditioner", ["mi:gypsum", "minecraft:bone_meal", "mi:limestone"], count=4)
ENV_CONTROLLERS = {"flue_gas_scrubber_controller": ("machine_casing", "minecraft:cauldron"),
                   "water_treatment_plant_controller": ("steel_frame", "minecraft:hopper"),
                   "tailings_pond_controller": ("minecraft:mud_bricks", "minecraft:bucket")}
for c, (frame, key) in ENV_CONTROLLERS.items():
    shaped(c, ["FKF", "FRF", "FFF"], {"F": frame, "K": key, "R": "minecraft:redstone"})
CONTROLLERS3 = {"oil_pump_controller": ("steel_frame", "pump_assembly"),
                "petrochemical_plant_controller": ("refractory_bricks", "pump_assembly"),
                "chemical_reactor_controller": ("machine_casing", "motor_assembly")}
for c, (frame, key) in CONTROLLERS3.items():
    shaped(c, ["FKF", "FRF", "FFF"], {"F": frame, "K": key, "R": "minecraft:redstone"})
shaped("agitator", ["CMC", " S ", " B "], {"C": "machine_casing", "M": "motor_assembly", "S": "machined_shaft", "B": "turbine_blade"})
shaped("flotation_cell", ["CGC", "PMP", "CCC"], {"C": "machine_casing", "G": "industrial_glass", "P": "mi:copper_pipe", "M": "electric_motor"})
shaped("eddy_current_separator", ["CWC", "WAW", "CMC"], {"C": "machine_casing", "W": "copper_coil", "A": "mi:aluminum_plate", "M": "electric_motor"})
shaped("heat_treatment_furnace_controller", ["RTR", "RFR", "RBR"], {"R": "refractory_bricks", "T": "mi:temperature_sensor", "F": "minecraft:blast_furnace", "B": "minecraft:bucket"})
shaped("forge_press_controller", ["CPC", "CAC", "CGC"], {"C": "machine_casing", "P": "minecraft:piston", "A": "minecraft:anvil", "G": "mi:steel_gear"})
shaped("drawing_bench_controller", ["CDC", "CGC", "CCC"], {"C": "machine_casing", "D": "drawing_die", "G": "mi:steel_gear"})
shaped("drawing_die", [" T ", "TST", " T "], {"T": "hss_tool", "S": "mi:steel_plate"})
shaped("magnetic_separator", ["CWC", "WIW", "CMC"], {"C": "machine_casing", "W": "copper_coil", "I": "minecraft:iron_block", "M": "electric_motor"})
shaped("substation_breaker", ["CBC", "BRB", "CBC"], {"C": "machine_casing", "B": "mv_breaker", "R": "minecraft:redstone_block"})
shaped("energy_meter", ["CGC", "WRW", "CWC"], {"C": "machine_casing", "G": "minecraft:glass_pane", "W": "mi:copper_wire", "R": "mi:control_board"})
shaped("heating_jacket", ["CWC", "W W", "CWC"], {"C": "machine_casing", "W": "mi:copper_wire"})
shaped("cooling_coil", ["CPC", "P P", "CPC"], {"C": "machine_casing", "P": "mi:copper_pipe"})


# ---------- T0 ----------
shaped("hand_crusher", [" S ", "CFC", "CCC"], {"S": "minecraft:stick", "C": "minecraft:cobblestone", "F": "minecraft:flint"})
shaped("brick_furnace_controller", ["BFB", "B B", "BBB"], {"B": "minecraft:bricks", "F": "minecraft:furnace"})

# ---------- T3：高压电网、不锈钢、直接还原 ----------
# HV 钢芯铝绞线：铝线包钢芯，合成橡胶护套
shaped("hv_cable", ["RRR", "ASA", "RRR"], {"R": "synthetic_rubber", "A": "mi:aluminum_wire", "S": "mi:steel_rod"}, count=8)
shaped("hv_breaker", ["CLC"], {"C": "hv_cable", "L": "minecraft:lever"})
shaped("hv_substation_controller", ["FKF", "WRW", "FFF"], {"W": "rock_wool", "F": "machine_casing", "K": "substation_controller", "R": "mi:control_board"})
shaped("direct_reduction_furnace_controller", ["FKF", "WRW", "FFF"], {"W": "rock_wool", "F": "refractory_bricks", "K": "pump_assembly", "R": "minecraft:redstone"})
shaped("stainless_steel_fluid_pipe", ["PPP"], {"P": "mi:stainless_steel_plate"}, count=4)
shapeless("stainless_steel_fluid_pipe_from_pipe", ["mi:stainless_steel_pipe"], result="stainless_steel_fluid_pipe", count=2)
# 高压气体：合金钢高压管（250 bar）与气体压缩机
shaped("high_pressure_pipe", ["PPP", "   ", "PPP"], {"P": "mi:alloy_steel_plate"}, count=4)
shaped("gas_compressor", ["SPS", "MCM", "SBS"], {"S": "mi:steel_plate", "P": "high_pressure_pipe", "M": "electric_motor", "C": "mi:control_board", "B": "mv_cable"})

# ---------- T4：电子与储能 ----------
shaped("crystal_puller_controller", ["FKF", "FRF", "FFF"], {"F": "machine_casing", "K": "industrial_glass", "R": "mi:control_board"})
shaped("wafer_fab_controller", ["FKF", "FRF", "FFF"], {"F": "machine_casing", "K": "robotic_arm", "R": "mi:control_board"})
shaped("battery_bank_controller", ["FKF", "FRF", "FFF"], {"F": "machine_casing", "K": "battery_module", "R": "mi:control_board"})
shaped("hepa_filter", ["CPC", "PMP", "CPC"], {"C": "machine_casing", "P": "mi:polyethylene", "M": "electric_motor"})
shaped("battery_module", ["NSN", "SCS", "NSN"], {"N": "mi:nickel_plate", "S": "mi:steel_plate", "C": "mi:control_board"}, count=2)

# ---------- T5 ----------
shaped("gas_turbine_controller", ["FKF", "TRT", "FFF"], {"T": "pt_rh_thermocouple", "F": "machine_casing", "K": "superalloy_turbine_blade", "R": "mi:advanced_control_board"})
shaped("heat_recovery_boiler_controller", ["FKF", "WRW", "FFF"], {"W": "rock_wool", "F": "steel_frame", "K": "large_boiler_controller", "R": "mi:control_board"})
shaped("precision_casting_controller", ["FKF", "TRT", "FFF"], {"T": "pt_rh_thermocouple", "F": "refractory_bricks", "K": "caster_controller", "R": "mi:control_board"})
shaped("flow_battery_controller", ["FKF", "FRF", "FFF"], {"F": "machine_casing", "K": "cell_stack", "R": "mi:advanced_control_board"})
shaped("ehv_substation_controller", ["FKF", "FRF", "FFF"], {"F": "steel_frame", "K": "hv_substation_controller", "R": "mi:advanced_control_board"})
shaped("cell_stack", ["GSG", "SCS", "GSG"], {"G": "mi:carbon_electrode", "S": "mi:stainless_steel_plate", "C": "mi:control_board"}, count=2)
shapeless("ceramic_shell", ["mi:quartz_sand", "mi:quartz_sand", "minecraft:clay_ball", "mi:alumina"], count=2)
shaped("ehv_cable", ["RRR", "AAA", "RRR"], {"R": "synthetic_rubber", "A": "mi:aluminum_wire"}, count=8)
shaped("superconducting_cable", ["NNN", "WWW", "NNN"], {"N": "insulation", "W": "superconducting_wire"}, count=4)
shaped("ehv_breaker", ["CLC"], {"C": "ehv_cable", "L": "minecraft:lever"})
# 能源补全：特高压、储能、热网
shaped("uhv_cable", ["RRR", "EEE", "RRR"], {"R": "synthetic_rubber", "E": "ehv_cable"}, count=4)
shaped("uhv_breaker", ["CAC", " L "], {"C": "uhv_cable", "A": "arc_contact", "L": "minecraft:lever"})
shaped("uhv_substation_controller", ["FKF", "ARA", "FFF"], {"F": "steel_frame", "K": "ehv_substation_controller", "R": "mi:advanced_control_board", "A": "arc_contact"})
shaped("flywheel", ["SPS", "PHP", "SPS"], {"S": "mi:steel_plate", "P": "minecraft:heavy_weighted_pressure_plate", "H": "shaft"})
shaped("lv_supercapacitor", ["CAC", "AQA", "CAC"], {"C": "lv_cable", "A": "mi:aluminum_plate", "Q": "minecraft:quartz"})
shaped("mv_supercapacitor", ["CSC", "SBS", "CSC"], {"C": "mv_cable", "S": "lv_supercapacitor", "B": "mi:control_board"})
shaped("heat_pipe", ["III", "SSS", "III"], {"I": "insulation", "S": "mi:steel_plate"}, count=8)
shapeless("heat_port", ["machine_casing", "heat_pipe", "minecraft:hopper"])
shaped("electric_heater", ["SCS", "CMC", "SCS"], {"S": "mi:steel_plate", "C": "copper_coil", "M": "mv_cable"})
shaped("combustion_heater", ["BBB", "BFB", "BHB"], {"B": "refractory_bricks", "F": "minecraft:furnace", "H": "heat_pipe"})
# 交直流变换（主规格 4.6）：LV 变换柜、功率阀组、变换站控制器
shaped("rectifier_cabinet", ["LQL", "PBP", "LRL"], {"L": "lv_cable", "Q": "minecraft:quartz", "P": "mi:copper_plate", "B": "machine_casing", "R": "minecraft:redstone"})
shaped("inverter_cabinet", ["LKL", "PBP", "LRL"], {"L": "lv_cable", "K": "mi:control_board", "P": "mi:copper_plate", "B": "machine_casing", "R": "minecraft:redstone"})
shaped("dc_generator", ["PKP", "SBL", "PKP"], {"P": "mi:copper_plate", "K": "copper_coil", "S": "shaft", "B": "machine_casing", "L": "lv_cable"})
shaped("power_valve", ["QPQ", "PRP", "QPQ"], {"Q": "minecraft:quartz", "P": "mi:copper_plate", "R": "minecraft:redstone"}, count=2)
shaped("rectifier_station_controller", ["FVF", "FRF", "FFF"], {"F": "machine_casing", "V": "power_valve", "R": "mi:control_board"})
shaped("inverter_station_controller", ["FVF", "FRF", "FFF"], {"F": "machine_casing", "V": "power_valve", "R": "mi:integrated_circuit"})
shaped("grid_forming_inverter_controller", ["FVF", "FRF", "FFF"], {"F": "machine_casing", "V": "inverter_station_controller", "R": "mi:advanced_control_board"})
shaped("dcdc_converter_controller", ["FVF", "FRF", "FVF"], {"F": "machine_casing", "V": "power_valve", "R": "mi:advanced_control_board"})
shaped("hvdc_converter_station_controller", ["FVF", "FRF", "FVF"], {"F": "steel_frame", "V": "rectifier_station_controller", "R": "mi:advanced_control_board"})
# 同期并网（主规格 4.6）：同步表、同期继电器、发电机保护
shaped("synchroscope", ["IGI", "WCW", "IRI"], {"I": "minecraft:iron_ingot", "G": "minecraft:glass_pane", "W": "mi:copper_wire", "C": "minecraft:clock", "R": "minecraft:redstone"})
shaped("sync_check_relay", ["IRI", "WCW", "IRI"], {"I": "minecraft:iron_ingot", "R": "minecraft:redstone", "W": "mi:copper_wire", "C": "minecraft:comparator"})
shaped("generator_protection", ["IRI", "BKB", "IRI"], {"I": "minecraft:iron_ingot", "R": "minecraft:redstone", "B": "lv_breaker", "K": "mi:control_board"})
# 直流断路器（主规格 4.6）：同等级交流断路器 + 4 铜板（灭弧室），造价更高
for _t in ("lv", "mv", "hv", "ehv", "uhv"):
    shaped(f"{_t}_dc_breaker", [" P ", "PBP", " P "], {"P": "mi:copper_plate", "B": f"{_t}_breaker"})

# ---------- 手工金属板：2 锭 → 2 板 ----------
for f in sorted(os.listdir(MAT)):
    m = json.load(open(os.path.join(MAT, f), encoding="utf-8"))
    name = f[:-5]
    forms = m.get("forms", [])
    if "mi:ingot" not in forms or "mi:plate" not in forms:
        continue
    ingot = m.get("existing_items", {}).get("mi:ingot", f"mi:{name}_ingot")
    shaped(f"{name}_plate_by_hand", ["I", "I"], {"I": ingot}, result=f"mi:{name}_plate", count=2)

# ---------- 产出回流（难度曲线规格 4.3） ----------
# 混凝土：水泥 + 4 沙 + 4 沙砾 → 8 浅灰色混凝土粉（原版要 1 染料）；再 8 份 + 1 染料染成任意颜色
shapeless("concrete_powder_from_cement", ["mi:cement"] + ["minecraft:sand"] * 4 + ["minecraft:gravel"] * 4,
          result="minecraft:light_gray_concrete_powder", count=8)
for _dye in ("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "cyan", "purple", "blue",
             "brown", "green", "red", "black"):
    shapeless(f"{_dye}_concrete_powder_from_light_gray", ["minecraft:light_gray_concrete_powder"] * 8 + [f"minecraft:{_dye}_dye"],
              result=f"minecraft:{_dye}_concrete_powder", count=8)
# 钢制原版器具：每条都比铁省（原版 6 铁 + 1 木棍 → 16 铁轨；5 铁 → 矿车；3 铁 → 1 桶）
shaped("rail_from_steel", ["R R", "RSR", "R R"], {"R": "mi:steel_rod", "S": "minecraft:stick"}, result="minecraft:rail", count=24)
shaped("minecart_from_steel", ["P P", "PPP"], {"P": "mi:steel_plate"}, result="minecraft:minecart")
shaped("bucket_from_steel", ["P P", " P "], {"P": "mi:steel_plate"}, result="minecraft:bucket", count=2)
# 青铜轴瓦（滑动轴承）：T0 青铜就能做，替代齿轮箱里的铁块轴承座，也能装电动机组件（见 gen_mvp）
shaped("bronze_bushing", [" P ", "P P", " P "], {"P": "mi:bronze_plate"}, count=4)
shaped("gearbox_bronze_bushing", ["ISI", "SBS", "ISI"], {"I": "minecraft:iron_ingot", "S": "shaft", "B": "bronze_bushing"},
       result="gearbox")
# 镀锌钢板做机器外壳：耐腐蚀，一份料出 6 块（铁做只出 4 块）；流体储罐等设施的外壳都是它
shaped("machine_casing_galvanized", ["GSG", "S S", "GSG"], {"G": "galvanized_steel_plate", "S": "minecraft:smooth_stone"},
       result="machine_casing", count=6)
# 铅酸电池：比镍电池早一代，一份料只出 1 个模块（镍电池出 2 个）；有了它储能站在 T1 就能建（用户 12-12 定）
shaped("battery_module_lead_acid", ["LSL", "SCS", "LSL"], {"L": "lead_ingot", "S": "mi:steel_plate", "C": "mi:control_board"},
       result="battery_module")
# 铅护套电缆：铅皮防水，一份铜出 16 根（绝缘皮做只出 12 根）
shaped("lv_cable_lead_sheathed", ["LLL", "CCC", "LLL"], {"L": "lead_ingot", "C": "minecraft:copper_ingot"},
       result="lv_cable", count=16)

# ---------- 原版材料进 Core 时代（难度曲线规格 4.4） ----------
# 门槛（规格 4.4 加粗项）：高压变电站、直接还原竖炉、余热锅炉要岩棉保温层（玄武岩只在下界）；
# 燃气轮机、精密铸造炉要铂铑热电偶（铂族金属来自末地）。只改新建设施的配方，已成型的不受影响。
# 储罐安全阀：弹簧式，钢阀体 + 黄铜阀芯
shaped("safety_valve", ["SBS", "CRC"], {"S": "mi:steel_plate", "B": "mi:brass_plate", "C": "machine_casing", "R": "minecraft:iron_ingot"})
shapeless("insulation_from_rock_wool", ["rock_wool"], result="insulation", count=2)
# B 型热电偶：铂丝 + 铑（铂铑合金一极），氧化铝陶瓷管绝缘
shaped("pt_rh_thermocouple", [" W ", "WRW", " A "], {"W": "mi:platinum_wire", "R": "mi:rhodium_dust", "A": "mi:alumina"}, count=2)
shapeless("fe_ni_catalyst", ["mi:iron_dust", "mi:iron_dust", "mi:nickel_dust"], count=3)
shaped("cubic_press_controller", ["FKF", "TRT", "FFF"], {"F": "mi:alloy_steel_plate", "K": "pump_assembly",
                                                      "T": "pt_rh_thermocouple", "R": "mi:advanced_control_board"})
# 工业金刚石在 T5 替代钻石：金刚石拉拔模，一份料出 4 个
# 下界合金 = 钨骨架浸渗贵金属：特高压断路器的灭弧触头
shapeless("arc_contact", ["minecraft:netherite_ingot", "mi:copper_plate", "mi:copper_plate"], count=4)
# 白光 LED：蓝光芯片涂荧石粉（荧光粉），封装引线
shapeless("white_led", ["gan_led_chip", "minecraft:glowstone_dust", "mi:copper_wire"], count=4)
shaped("telemetry_board_led", ["GGG", "ILI", " D "], {"G": "minecraft:glass_pane", "I": "mi:integrated_circuit",
                                                      "L": "white_led", "D": "data_cable"}, result="telemetry_board", count=2)
shaped("drawing_die_industrial_diamond", [" D ", "DSD", " D "], {"D": "industrial_diamond", "S": "mi:steel_plate"},
       result="drawing_die", count=4)

# 逆向工程实验室（难度曲线规格 4.5）：下界石英透镜、三台分析模块、控制器
shaped("quartz_lens", [" Q ", "QGQ", " Q "], {"Q": "minecraft:quartz", "G": "minecraft:glass_pane"}, count=2)
shaped("sectioning_stage", ["WSW", "SMS", "SCS"], {"W": "diamond_wire", "S": "mi:steel_plate", "M": "electric_motor",
                                                    "C": "machine_casing"})
shaped("microscopy_station", ["LQL", "QAQ", "SCS"], {"L": "white_led", "Q": "quartz_lens", "A": "mi:advanced_control_board",
                                                     "S": "mi:steel_plate", "C": "machine_casing"})
shaped("spectrometer", ["WAW", "SKS", "SCS"], {"W": "mi:platinum_wire", "A": "mi:advanced_control_board",
                                               "K": "industrial_glass", "S": "mi:stainless_steel_plate", "C": "machine_casing"})
shaped("reverse_engineering_lab_controller", ["AKA", "ARA", "AAA"], {"A": "mi:stainless_steel_plate",
                                                                      "K": "mi:advanced_control_board", "R": "robotic_arm"})

# 旧配方保留形状、标签和产量。ServiceAssembly 只在 MI-P 提供选材模型时附加零件状态。
for name in ("copper_coil", "lv_cable", "lv_cable_lead_sheathed", "mv_cable", "hv_cable", "ehv_cable",
             "uhv_cable", "heat_pipe", "shaft", "gearbox", "gearbox_bronze_bushing", "electric_motor",
             "electric_heater", "combustion_heater"):
    assert recipes[name]["type"] == "minecraft:crafting_shaped", name
    recipes[name]["type"] = "mi:service_assembly"


def service_variant(result, parts, pattern, key, count):
    group = "mi:service/" + parts
    recipes[result + "_from_" + parts] = {
        "neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": "mi_physics"}],
        "type": "mi:service_assembly", "category": "misc", "group": group, "pattern": pattern,
        "key": {**{k: ing(v) for k, v in key.items()}, "P": {"tag": group}},
        "result": {"id": res(result), "count": count}}


service_variant("lv_cable", "conductors", ["NNN", "PPP", "NNN"], {"N": "insulation"}, 6)
service_variant("heat_pipe", "pipes", ["NNN", "PPP", "NNN"], {"N": "insulation"}, 8)
service_variant("shaft", "rods", ["P", "P", "P"], {}, 2)
service_variant("gearbox", "gears", ["IPI", "PBP", "IPI"],
                {"I": "minecraft:iron_ingot", "B": "minecraft:iron_block"}, 1)

if os.path.isdir(OUT):
    shutil.rmtree(OUT)
os.makedirs(OUT)
for n, r in recipes.items():
    with open(os.path.join(OUT, n + ".json"), "w", encoding="utf-8", newline="\n") as fp:
        fp.write(json.dumps(r, ensure_ascii=False, indent=2) + "\n")

# 机床刀具标签：高速钢、碳素工具钢、硬质合金三档（拉拔模仍只认高速钢）
unify.write_json("mi-machines/src/main/resources/data/mi/tags/item/cutting_tools.json",
                 {"values": ["mi:hss_tool", "mi:carbon_tool_steel_tool", "mi:carbide_tool"]})

print(f"已生成合成配方 {len(recipes)} 个")
