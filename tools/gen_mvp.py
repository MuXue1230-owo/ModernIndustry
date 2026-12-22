"""生成 MVP 后半段设施的数据：结构定义、工艺配方、流体热物性。

用法（在仓库根目录）：  python tools/gen_mvp.py
有色冶金、加工装配、石化、控制等设施的结构与配方都在这里，改数值改这个脚本再重新生成。
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import unify  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "data", "mi")
written = []


def write(rel, data):
    path = os.path.join(DATA, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")
    written.append(rel)


def item(i):
    # 材料原料统一成 c: 标签（tools/unify.py）
    return unify.ingredient(i)


def recipe(process, name, items_in=(), fluids_in=(), items_out=(), fluids_out=(), duration=200, energy=None,
           conditions=None, priority=0, heat=0, purity=None, extra=None):
    """items_in: (id, n)；fluids_in: (id, mB[, min°C])；items_out: (id, n[, chance[, byproduct]])；
    fluids_out: (id, mB, °C[, byproduct[, bar]])；energy: (medium, W) 或其列表。"""
    r = {"type": "mi:process", "process": f"mi:{process}"}
    if priority:
        r["priority"] = priority
    if items_in:
        r["item_inputs"] = []
        for e in items_in:
            d = {"ingredient": e[0] if isinstance(e[0], dict) else item(e[0]), "count": e[1]}
            if len(e) > 2 and e[2] is False:
                d["consumed"] = False  # 不消耗：像模具一样留在设施里（技术资料）
            r["item_inputs"].append(d)
    if fluids_in:
        r["fluid_inputs"] = []
        for f in fluids_in:
            extra_f = f[-1] if isinstance(f[-1], dict) else {}  # 末尾的 dict：纯度范围等额外字段
            f = f[:-1] if extra_f else f
            d = {"fluid": f[0], "amount": f[1]}
            if len(f) > 2:
                d["min_temperature"] = f[2]
            d.update(extra_f)
            r["fluid_inputs"].append(d)
    if items_out:
        r["item_outputs"] = []
        for o in items_out:
            res = dict(o[0], count=o[1]) if isinstance(o[0], dict) else {"id": o[0], "count": o[1]}
            d = {"result": res, "byproduct": o[3] if len(o) > 3 else False}
            if len(o) > 2 and o[2] < 1:
                d["chance"] = o[2]
            r["item_outputs"].append(d)
    if fluids_out:
        r["fluid_outputs"] = []
        for o in fluids_out:
            extra_o = o[-1] if isinstance(o[-1], dict) else {}  # 末尾的 dict：产出纯度等额外字段
            o = o[:-1] if extra_o else o
            d = {"fluid": o[0], "amount": o[1], "temperature": o[2], "byproduct": o[3] if len(o) > 3 else False}
            if len(o) > 4:
                d["pressure_bar"] = o[4]
            d.update(extra_o)
            r["fluid_outputs"].append(d)
    if conditions:
        r["conditions"] = conditions
    r["duration"] = duration
    if energy:
        es = energy if isinstance(energy, list) else [energy]
        r["energy"] = [{"medium": f"mi:{m}", "power": w} for m, w in es]
        if len(r["energy"]) == 1:
            r["energy"] = r["energy"][0]
    if heat:
        r["heat"] = heat
    if purity:
        r["output_purity"] = purity
    if extra:
        r.update(extra)
    write(f"recipe/{process}/{name}.json", r)


# 设施自带少量存储（FacilityStorage）：用到它的逻辑，物品 / 流体口都不是成型必需的
STORAGE_LOGICS = {"mi:process_machine", "mi:research_lab", "mi:machining_center", "mi:assembly_station", "mi:copper_zinc_plant",
                  "mi:petrochemical_plant", "mi:oil_pump", "mi:line_station"}


# 交直流（主规格 4.6）：设施能源口的电流类型，合并进 parameters。没写的取用口是交流、产出口是交流构网电源。
# current_in / current_out：ac / dc / any；electrochemical：取用口接交流时只发热不产出；grid：forming / following / passive
DC_ELECTROCHEM = {"current_in": "dc", "electrochemical": True}
CURRENT = {"electrolysis_plant": DC_ELECTROCHEM, "aluminum_smelter": DC_ELECTROCHEM, "copper_zinc_plant": DC_ELECTROCHEM,
           "battery_bank": {"current_in": "dc", "current_out": "dc"}, "flow_battery": {"current_in": "dc", "current_out": "dc"},
           "hv_substation": {"grid": "passive"}, "ehv_substation": {"grid": "passive"}}
HAND_WRITTEN_CURRENT = {"substation": {"grid": "passive"}}


def structure(name, data):
    if name in CURRENT:
        data.setdefault("parameters", {}).update(CURRENT[name])
    if data.get("logic") in STORAGE_LOGICS:
        for t in ("item", "fluid"):
            c = data.get("ports", {}).get(t)
            if c:
                c["min"] = 0
                c.pop("min_roles", None)
    write(f"mi/structure/{name}.json", data)


def port(types, other="mi:machine_casing"):
    return {"port": types, "else": other}


# 观察窗：机壳位置也可以换成工业玻璃，看得见里面在转的机床、桨叶和转子（搭建预览取第一项：机壳）
WINDOW = {"any_of": ["mi:machine_casing", "mi:industrial_glass"]}


# ======================== 有色冶金 ========================

# 铜锌冶炼厂：一座模块化设施。头部是燃煤冶炼炉（耐火砖）+ 可选的制酸塔催化床槽，每段一个电解槽（1–8）。
# 中间品（阳极板、焙砂、二氧化硫、硫酸）在厂内流转，不进出端口；工段配方仍按 copper_smelter / acid_plant / electrolysis 写。
structure("copper_zinc_plant", {
    "kind": "modular", "controller": "mi:copper_zinc_plant_controller",
    "keys": {"R": "mi:refractory_bricks", "C": "mi:machine_casing", "G": "mi:industrial_glass",
             "Q": port(["item", "fluid"], "mi:refractory_bricks"), "P": port(["item", "fluid", "energy"]),
             "K": {"slot": "acid_tower"}},
    "slots": {"acid_tower": {"modules": ["mi:catalyst_bed"], "required": False}},
    "head": [["RRRRR", "RRRRR", "RRRRR"], ["QQ@QQ", "R...R", "RRRRR"], ["RRRRR", "R...R", "RRKRR"], ["CPCPC", "CCCCC", "CCCCC"]],
    "segments": [{"name": "cell", "layers": [["CCCCC"], ["G...G"], ["G...G"], ["CCCCC"]], "min": 1, "max": 8}],
    "tail": [["CCCCC"], ["CPPPC"], ["CPPPC"], ["CCCCC"]],
    "ports": {"item": {"min": 2, "max": 6}, "fluid": {"min": 1, "max": 6}, "energy": {"min": 1, "max": 2}},
    "logic": "mi:copper_zinc_plant",
    "parameters": {}})
recipe("copper_smelter", "copper", [("mi:copper_concentrate", 4), ("mi:quartz_sand", 1), ("minecraft:coal", 1)], [],
       [("mi:copper_anode", 2), ("mi:slag", 1, 1, True)], [("mi:sulfur_dioxide", 500, 300, True)], duration=200)
recipe("copper_smelter", "copper_charcoal", [("mi:copper_concentrate", 4), ("mi:quartz_sand", 1), ("minecraft:charcoal", 1)], [],
       [("mi:copper_anode", 2), ("mi:slag", 1, 1, True)], [("mi:sulfur_dioxide", 500, 300, True)], duration=200, priority=-1)
# 钠化焙烧（难度曲线规格 4.1 b）：钒钛渣 + 食盐 800–850 °C 焙烧成钒酸钠，水浸、沉淀、煅烧出 V₂O₅。
# 产率低于反应釜路线（4 渣 → 1），但 T1 就能做，制酸催化床不再依赖石化线
recipe("copper_smelter", "vanadium_salt_roasting", [("mi:vanadium_titanium_slag", 4), ("mi:rock_salt", 2), ("minecraft:coal", 1)],
       [("minecraft:water", 250)], [("mi:vanadium_pentoxide", 1), ("mi:slag", 2, 1, True)], duration=300, priority=-3,
       conditions={"min_temperature": 800, "max_temperature": 850})
recipe("copper_smelter", "zinc_roasting", [("mi:zinc_concentrate", 2), ("minecraft:coal", 1)], [],
       [("mi:zinc_calcine", 2)], [("mi:sulfur_dioxide", 500, 300, True)], duration=200, priority=-2)

# 制酸塔：3×3×5，中间一层是催化床模块槽（五氧化二钒）
structure("acid_plant", {
    "kind": "fixed", "controller": "mi:acid_plant_controller",
    "keys": {"C": "mi:machine_casing", "P": port(["fluid", "energy"]), "K": {"slot": "catalyst"}},
    "slots": {"catalyst": {"modules": ["mi:catalyst_bed"], "required": True}},
    "layers": [{"rows": ["CCC", "CCC", "CCC"]},
               {"rows": ["P@P", "C.C", "CPC"]},
               {"rows": ["CCC", "CKC", "CCC"]},
               {"rows": ["CCC", "C.C", "CCC"]},
               {"rows": ["CPC", "PCP", "CPC"]}],
    "ports": {"fluid": {"min": 3, "max": 4}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:acid_plant", "tick_interval": 10}})
recipe("acid_plant", "sulfuric_acid", [], [("mi:sulfur_dioxide", 500), ("mi:compressed_air", 250)], [],
       [("mi:sulfuric_acid", 250, 60)], duration=200, energy=("electric", 2000),
       conditions={"capabilities": {"mi:catalyst/vanadium_pentoxide": 1}})

# 电解车间：模块化 1–8 个电解槽，每槽并行一批；铜电解精炼、锌浸出电积、氯碱电解
structure("electrolysis_plant", {
    "kind": "modular", "controller": "mi:electrolysis_plant_controller",
    "keys": {"C": "mi:machine_casing", "G": "mi:industrial_glass", "P": port(["item", "fluid", "energy"])},
    "head": [["CCCCC", "CCCCC"], ["PP@PP", "CCCCC"], ["CPCPC", "CCCCC"]],
    "segments": [{"name": "cell", "layers": [["CCCCC"], ["G...G"], ["CCCCC"]], "min": 1, "max": 8}],
    "tail": [["CCCCC"], ["CPPPC"], ["CCCCC"]],
    "ports": {"item": {"min": 1, "max": 4}, "fluid": {"min": 1, "max": 6}, "energy": {"min": 1, "max": 2}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:electrolysis", "parallel_per_segment": True, "tick_interval": 10}})
recipe("electrolysis", "copper_refining", [("mi:copper_anode", 1)], [("mi:sulfuric_acid", 5)],
       [("minecraft:copper_ingot", 1)], [], duration=400, energy=("electric", 12000), purity="high")
recipe("electrolysis", "zinc_electrowinning", [("mi:zinc_calcine", 2)], [("mi:sulfuric_acid", 100)],
       [("mi:zinc_ingot", 1)], [], duration=400, energy=("electric", 16000), purity="high")
recipe("electrolysis", "chlor_alkali", [], [("mi:brine", 1000)], [],
       [("mi:caustic_soda", 250, 60), ("mi:chlorine", 250, 40, True), ("mi:hydrogen", 250, 40, True)],
       duration=400, energy=("electric", 20000), priority=-1)

# 氧化铝精炼厂：模块化 1–4 个溶出高压釜（钢结构框架耐压壳），蒸汽 ≥ 10 bar
structure("alumina_refinery", {
    "kind": "modular", "controller": "mi:alumina_refinery_controller",
    "keys": {"C": "mi:machine_casing", "S": "mi:steel_frame", "I": "mi:insulation", "P": port(["item", "fluid", "energy"])},
    "head": [["CCCCC", "CCCCC"], ["PP@PP", "CCCCC"], ["CPCPC", "CCCCC"]],
    "segments": [{"name": "digester", "layers": [["SSSSS"], ["I...I"], ["SSSSS"]], "min": 1, "max": 4}],
    "tail": [["CCCCC"], ["CPPPC"], ["CCCCC"]],
    "ports": {"item": {"min": 2, "max": 4}, "fluid": {"min": 3, "max": 4}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:alumina_refinery", "parallel_per_segment": True, "tick_interval": 10}})
recipe("alumina_refinery", "bayer", [("mi:bauxite_concentrate", 4)], [("mi:caustic_soda", 250), ("mi:low_pressure_steam", 1000)],
       [("mi:alumina", 2), ("mi:red_mud", 1, 1, True)], [("mi:caustic_soda", 200, 80, True)],
       duration=400, energy=("electric", 16000), conditions={"min_pressure": 10})
# 主世界石英：硅砂擦洗磁选成石英砂（见浮选），再在溶出高压釜里水热法长成石英晶体（现实的人造水晶）。
# 8 沙 → 1 石英，还要烧碱、蒸汽和 60 s，比下界挖石英贵，只是给不想去下界的玩家一条路。
recipe("alumina_refinery", "hydrothermal_quartz", [("mi:quartz_sand", 4)], [("mi:caustic_soda", 50), ("mi:low_pressure_steam", 1000)],
       [("minecraft:quartz", 1)], [("mi:caustic_soda", 40, 80, True)],
       duration=1200, energy=("electric", 16000), conditions={"min_pressure": 10}, priority=-2)
recipe("alumina_refinery", "cryolite", [("mi:fluorite", 2), ("mi:alumina", 1)], [("mi:sulfuric_acid", 250), ("mi:caustic_soda", 250)],
       [("mi:cryolite", 2)], [], duration=400, energy=("electric", 8000), priority=-1)

# 铝电解槽系列：模块化 2–16 槽，MV 每槽 60 kW；电加热预热到 960 °C，低于 920 °C 电解质凝固（冻槽）
structure("aluminum_smelter", {
    "kind": "modular", "controller": "mi:aluminum_smelter_controller",
    "keys": {"C": "mi:machine_casing", "R": "mi:refractory_bricks", "P": port(["item", "fluid", "energy"])},
    "head": [["CCCCC", "CCCCC"], ["PP@PP", "CCCCC"], ["CPCPC", "CCCCC"]],
    "segments": [{"name": "pot", "layers": [["RRRRR"], ["R...R"], ["CCCCC"]], "min": 2, "max": 16}],
    "tail": [["CCCCC"], ["CPPPC"], ["CCCCC"]],
    "ports": {"item": {"min": 1, "max": 2}, "fluid": {"min": 2, "max": 4}, "energy": {"min": 1, "max": 2}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:aluminum_smelter", "parallel_per_segment": True, "tick_interval": 10,
                   "thermal": {"heat_capacity": 40000, "loss": 30, "target": 960, "max_heating": 120000,
                               "electric": True, "overheat": 1050, "scale_with_segments": True}}})
recipe("aluminum_smelter", "hall_heroult", [("mi:alumina", 8), ("mi:carbon_anode", 1)], [("mi:molten_cryolite", 40)], [],
       [("mi:molten_aluminum", 576, 960), ("mi:flue_gas", 400, 150, True)],
       duration=3200, energy=("electric", 60000), conditions={"min_temperature": 920}, heat=4800000)

# 前后工序：破碎、浮选、焦炉阳极、电弧炉熔冰晶石
recipe("jaw_crusher", "raw_copper", [("minecraft:raw_copper", 1)], [], [("mi:crushed_copper_ore", 2), ("minecraft:gravel", 1, 0.1, True)],
       duration=40, energy=("mechanical", 2500))
recipe("jaw_crusher", "copper_ore", [("#c:ores/copper", 1)], [], [("mi:crushed_copper_ore", 4), ("minecraft:gravel", 1, 0.1, True)],
       duration=60, energy=("mechanical", 2500))
recipe("jaw_crusher", "sphalerite", [("mi:sphalerite", 1)], [], [("mi:crushed_zinc_ore", 2), ("minecraft:gravel", 1, 0.1, True)],
       duration=40, energy=("mechanical", 2500))
recipe("jaw_crusher", "bauxite", [("mi:bauxite", 1)], [], [("mi:crushed_bauxite", 2)], duration=40, energy=("mechanical", 2500))
# 浮选：每段一个分选模块槽（浮选或磁选），配方要求对应模块，并行批数 = 装了该模块的段数。
# 伴生副产物（设施规格 1.2）：黄铜矿 8% 硫精矿、闪锌矿 5% 方铅精矿、铝土矿 3% 镓渣、铁矿 5% 石英砂 + 2% 钒钛渣。
FLOT = {"mi:separation/flotation": 1}
MAG = {"mi:separation/magnetic": 1}
SEP_ENERGY = {"iron": 1500, "copper": 2500, "zinc": 2500}
BYPRODUCTS = {"iron": [("mi:quartz_sand", 1, 0.05, True), ("mi:vanadium_titanium_slag", 1, 0.02, True)],
              "copper": [("mi:sulfur_concentrate", 1, 0.08, True)],
              "zinc": [("mi:galena_concentrate", 1, 0.05, True)]}
WATER_BACK = [("minecraft:water", 200, 25, True)]
for ore in ("iron", "copper", "zinc"):
    e = [("mechanical", SEP_ENERGY[ore]), ("electric", 4000)]
    feeds = [(f"mi:crushed_{ore}_ore", "")] + ([("mi:iron_ore_slurry", "_slurry")] if ore == "iron" else [])
    for feed, suffix in feeds:
        prio = 10 if not suffix else 8
        recipe("flotation", f"{ore}{suffix}", [(feed, 1)], [("minecraft:water", 250), ("mi:flotation_reagent", 10)],
               [(f"mi:{ore}_concentrate", 1), (f"mi:{ore}_concentrate", 1, 0.25), ("mi:tailings", 1, 1, True)] + BYPRODUCTS[ore],
               WATER_BACK, duration=100, energy=e, priority=prio, conditions={"capabilities": FLOT})
        # T1 替代：松油（低效率，加成降到 10%）
        recipe("flotation", f"{ore}{suffix}_pine_oil", [(feed, 1)], [("minecraft:water", 250), ("mi:pine_oil", 40 if ore == "iron" else 20)],
               [(f"mi:{ore}_concentrate", 1), (f"mi:{ore}_concentrate", 1, 0.1), ("mi:tailings", 1, 1, True)] + BYPRODUCTS[ore][:1],
               WATER_BACK, duration=100, energy=e, priority=prio - 5, conditions={"capabilities": FLOT})
        if ore == "iron":
            # 磁选：只选铁矿，不耗药剂，电耗 ×1.5
            recipe("flotation", f"iron{suffix}_magnetic", [(feed, 1)], [("minecraft:water", 250)],
                   [("mi:iron_concentrate", 1), ("mi:iron_concentrate", 1, 0.25), ("mi:tailings", 1, 1, True)] + BYPRODUCTS["iron"],
                   WATER_BACK, duration=100, energy=[("mechanical", 1500), ("electric", 6000)], priority=prio + 1,
                   conditions={"capabilities": MAG})
# 缺药剂（或没有分选模块）时只磨不选，出未分选矿浆，之后可再送回来分选
recipe("flotation", "iron_grind_only", [("mi:crushed_iron_ore", 1)], [], [("mi:iron_ore_slurry", 1)],
       duration=100, energy=[("mechanical", 1500), ("electric", 4000)], priority=-10)
# 硅砂提纯：沙子擦洗脱泥 + 磁选除铁，得到石英砂（玻璃砂 / 水晶原料）
recipe("flotation", "silica_sand_scrubbing", [("minecraft:sand", 4)], [("minecraft:water", 250)],
       [("mi:quartz_sand", 2), ("mi:tailings", 1, 1, True)], WATER_BACK,
       duration=100, energy=[("mechanical", 1500), ("electric", 6000)], priority=-5, conditions={"capabilities": MAG})
recipe("flotation", "bauxite_washing", [("mi:crushed_bauxite", 1)], [("minecraft:water", 250)],
       [("mi:bauxite_concentrate", 1), ("mi:tailings", 1, 0.3, True), ("mi:gallium_slag", 1, 0.03, True)], WATER_BACK,
       duration=100, energy=[("mechanical", 2500), ("electric", 4000)])
# 硫精矿在铜锌冶炼炉里焙烧，产二氧化硫送去制酸
recipe("copper_smelter", "sulfur_roasting", [("mi:sulfur_concentrate", 2), ("minecraft:coal", 1)], [], [("mi:slag", 1, 1, True)],
       [("mi:sulfur_dioxide", 1000, 300)], duration=200, priority=-1)
# 下界自然硫直接烧成二氧化硫（硫磺燃烧，放热自持，不要煤、不出渣）：比硫精矿焙烧高产一倍
recipe("copper_smelter", "sulfur_burning", [("mi:native_sulfur", 1)], [], [], [("mi:sulfur_dioxide", 1000, 300)],
       duration=100, priority=-1)
recipe("coke_oven", "carbon_anode", [("mi:coke_dust", 4)], [("mi:coal_tar", 100)], [("mi:carbon_anode", 2)],
       duration=2400, conditions={"min_temperature": 1000}, priority=-1)
recipe("electric_arc_furnace", "cryolite", [("mi:cryolite", 4)], [], [], [("mi:molten_cryolite", 1000, 1000)],
       duration=200, energy=("electric", 60000))

# ======================== 流体热物性 ========================
GASES = {"blast_furnace_gas": {}, "hot_air": {}, "coke_oven_gas": {}, "compressed_air": {},
         "low_pressure_steam": {"boiling_point": 100}, "high_pressure_steam": {"boiling_point": 100},
         "sulfur_dioxide": {"hazardous": True}, "chlorine": {"hazardous": True, "corrosive": True},
         "hydrogen": {}, "flue_gas": {"hazardous": True},
         "refinery_gas": {"hazardous": True}, "ethylene": {"hazardous": True}, "propylene": {"hazardous": True},
         "fuel_gas": {"hazardous": True}, "treated_flue_gas": {}, "ammonia": {"hazardous": True, "corrosive": True}}
for g, extra in GASES.items():
    write(f"mi/fluid/{g}.json", dict({"specific_heat": 1000, "density": 5, "gaseous": True}, **extra))
LIQ = {"sulfuric_acid": {"density": 1830, "specific_heat": 1400, "corrosive": True},
       "caustic_soda": {"density": 1500, "specific_heat": 3500, "corrosive": True},
       "brine": {"density": 1200, "specific_heat": 3300},
       "molten_cryolite": {"density": 2100, "specific_heat": 1800, "freezing_point": 950},
       "crude_oil": {"density": 870, "specific_heat": 2000}, "naphtha": {"density": 720, "specific_heat": 2200},
       "diesel": {"density": 840, "specific_heat": 2000}, "fuel_oil": {"density": 920, "specific_heat": 1900},
       "heavy_oil": {"density": 980, "specific_heat": 1800}, "light_oil_mix": {"density": 780, "specific_heat": 2100},
       "titanium_tetrachloride": {"density": 1730, "specific_heat": 800, "hazardous": True, "corrosive": True}}
for l, props in LIQ.items():
    write(f"mi/fluid/{l}.json", props)



# ======================== 加工 ========================

# 机加工中心：5×5×4，4 个工位槽放车床 / 铣床 / 钻床 / 磨床；配方需要哪些工序，结构里就要有对应机床。
# 零件按工序顺序在机床之间流转（每台机床一个工位，同种多台并行，中转料架防卡死）；每台在加工的机床 6 kW。刀具每 500 件换一把。
OPS = {"turning": "mi:lathe", "milling": "mi:milling_machine", "drilling": "mi:drill_press", "grinding": "mi:grinder"}
structure("machining_center", {
    "kind": "fixed", "controller": "mi:machining_center_controller",
    "keys": {"C": "mi:machine_casing", "F": "mi:steel_frame", "P": port(["item", "fluid", "energy"]), "W": WINDOW,
             "1": {"slot": "station_1"}, "2": {"slot": "station_2"}, "3": {"slot": "station_3"}, "4": {"slot": "station_4"}},
    "slots": {f"station_{i}": {"modules": list(OPS.values()) + ["mi:five_axis_spindle"], "required": False} for i in range(1, 5)},
    "layers": [{"rows": ["CCCCC"] * 5},
               {"rows": ["PP@PP", "W1.2W", "W...W", "W3.4W", "CCPCC"]},
               {"rows": ["FWWWF", "W...W", "W...W", "W...W", "FWWWF"]},
               {"rows": ["CCCCC", "CWWWC", "CWWWC", "CWWWC", "CCCCC"]}],
    "ports": {"item": {"min": 2, "max": 4}, "fluid": {"min": 0, "max": 1}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:machining_center",
    "parameters": {"process": "mi:machining_center", "station_power": 6000,
                   "wear": [{"part": "tool", "life": 500, "per": "batch", "replace": {"item": "mi:hss_tool", "count": 1,
                       "alternatives": [{"item": "mi:carbon_tool_steel_tool", "life": 0.25, "treated": True},
                                        {"item": "mi:carbide_tool", "life": 3.0}]}}]}})


def machining(name, items_in, items_out, ops, scrap="mi:steel_scrap"):
    """ops: [(工序, 秒)]；切屑 20% 概率。"""
    caps = {f"mi:operation/{o}": 1 for o, _ in ops}
    out = list(items_out) + ([(scrap, 1, 0.2, True)] if scrap else [])
    recipe("machining_center", name, items_in, [], out, duration=20 * sum(t for _, t in ops),
           energy=("electric", 6000), conditions={"capabilities": caps},
           extra={"operations": [{"operation": f"mi:{o}", "duration": 20 * t} for o, t in ops]})


machining("steel_gear", [("mi:steel_plate", 1)], [("mi:steel_gear", 2)], [("milling", 8)])
machining("brass_gear", [("mi:brass_plate", 1)], [("mi:brass_gear", 2)], [("milling", 8)], scrap=None)
machining("machined_shaft", [("mi:steel_rod", 1)], [("mi:machined_shaft", 1)], [("turning", 6), ("grinding", 4)])
machining("steel_ball", [("mi:steel_rod", 1)], [("mi:steel_ball", 8)], [("turning", 2), ("grinding", 2)])
machining("bearing", [("mi:steel_pipe", 1), ("mi:steel_ball", 4)], [("mi:bearing", 2)], [("turning", 6), ("grinding", 6)])
machining("turbine_blade", [("mi:steel_plate", 1)], [("mi:turbine_blade", 2)], [("milling", 10), ("grinding", 6)])
machining("bolt", [("mi:steel_rod", 1)], [("mi:bolt", 8)], [("turning", 2), ("drilling", 2)])



# ======================== 装配 ========================

# 组合式装配线：每个工位是一座独立的 3×3×3 小结构，工具槽装一种工具模块（装配机器人 = 紧固、焊接单元 = 焊接、检测台 = 检测）。
# 工位之间连接口面对面相邻传递工件；没有入口连接口的是线头（取基件），带物品出料口的工位出成品。
# 每个工位每件只做一道工序（配方给时长，4 s），满线时每 4 s 出一件；在干活的工位 4 kW。
TOOLS = {"fastening": "mi:assembly_robot", "soldering": "mi:soldering_unit", "testing": "mi:test_bench"}
structure("assembly_station", {
    "kind": "fixed", "controller": "mi:assembly_station_controller",
    "keys": {"C": "mi:machine_casing", "L": {"port": "link", "else": "mi:machine_casing"},
             "P": port(["item", "energy"]), "T": {"slot": "tool"}},
    "slots": {"tool": {"modules": list(TOOLS.values()), "required": True}},
    "layers": [{"rows": ["CCC", "CCC", "CCC"]},
               {"rows": ["L@L", "CTC", "CPC"]},
               {"rows": ["CPC", "PCP", "CPC"]}],
    "ports": {"link": {"min": 0, "max": 2}, "item": {"min": 0, "max": 4}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:assembly_station",
    "parameters": {"power": 4000}})


def assembly(name, base, steps, result, keep=(), ticks=80, watts=4000, priority=0):
    """装配配方：基件 + 有序工序。steps: (零件或 None, 工序)；零件缺省工序为紧固。
    item_inputs = 基件 + 各道零件（手工装配台只做全是紧固的配方，每道 20 s）；装配线每道 4 s。
    keep：不消耗的输入（技术资料），放在线头工位里，配方做完留在原位；有它的配方手工装配台不做。"""
    steps = [(s, "fastening") if isinstance(s[0], str) else s for s in steps]
    parts = [p for p, _ in steps if p]
    ops = []
    for p, op in steps:
        o = {"operation": f"mi:{op}", "duration": ticks}
        if p:
            o["part"] = {"ingredient": item(p[0]), "count": p[1]}
        ops.append(o)
    recipe("assembly", name, [base] + parts + [(k[0], k[1], False) for k in keep], [], [result], duration=ticks, energy=("electric", watts),
           extra={"operations": ops}, priority=priority)


assembly("motor_assembly", ("mi:motor_housing", 1),
         [("mi:copper_coil", 2), ("mi:machined_shaft", 1), ("mi:bearing", 2), ("mi:bolt", 4)], ("mi:motor_assembly", 1))
assembly("pump_assembly", ("mi:pump_casing", 1),
         [("mi:steel_gear", 1), ("mi:machined_shaft", 1), ("mi:motor_assembly", 1), ("mi:bolt", 4)], ("mi:pump_assembly", 1))
# 控制板：覆铜板 → 焊元件 → 焊导线 → 上电检测（只能上装配线）
assembly("control_board", ("mi:circuit_board", 1),
         [(("mi:electronic_component", 4), "soldering"), (("mi:copper_wire", 2), "soldering"), (None, "testing")],
         ("mi:control_board", 1))


# ======================== 石化 ========================
# 基础石化装置：常压蒸馏塔 + 裂解炉合为一座模块化设施（中间油品、燃料气厂内流转）；反应釜（2 个模块槽，带安全阀）另建；外加抽油机。
COAL_FUELS = {"minecraft:coal": 4000000, "minecraft:charcoal": 4000000, "mi:coke": 5000000}
# 液体 / 气体燃料每 mB 的热值 J（设施规格：1000 mB 燃料油 = 40 MJ、焦炉煤气 = 2 MJ、高炉煤气 = 1 MJ；
# 炼厂气和裂解燃料气规格未给，取 4 MJ）。热模型会先从进料口取，再烧本设施自产还没送走的副产。
FLUID_FUELS = {"mi:fuel_oil": 40000, "mi:refinery_gas": 4000, "mi:fuel_gas": 4000,
               "mi:coke_oven_gas": 2000, "mi:blast_furnace_gas": 1000}

# 锅炉烧液体燃料：和焦炉煤气配方等热值换算（小锅炉每批 2 MJ，大锅炉每批 3 MJ）
for fuel, j in (("fuel_oil", 40000), ("refinery_gas", 4000), ("fuel_gas", 4000)):
    recipe("small_boiler", fuel, [], [(f"mi:{fuel}", 2_000_000 // j), ("minecraft:water", 800)], [],
           [("mi:low_pressure_steam", 800, 180, False, 10)], duration=133, conditions={"min_temperature": 170}, heat=213000)
    recipe("large_boiler", fuel, [], [(f"mi:{fuel}", 3_000_000 // j), ("minecraft:water", 800)], [],
           [("mi:high_pressure_steam", 800, 400, False, 40)], duration=20, conditions={"min_temperature": 390}, heat=192500)

# 抽油机：3×3×5，建在地下油藏上方，8 kW 机械或 LV，50 mB/s 原油
structure("oil_pump", {
    "kind": "fixed", "controller": "mi:oil_pump_controller",
    "keys": {"S": "mi:steel_frame", "C": "mi:machine_casing", "P": port(["fluid", "energy"])},
    "layers": [{"rows": ["CCC", "CCC", "CCC"]},
               {"rows": ["P@P", "C.C", "CPC"]},
               {"rows": ["S.S", "...", "S.S"]},
               {"rows": ["S.S", "...", "S.S"]},
               {"rows": ["SSS", "SCS", "SSS"]}],
    "ports": {"fluid": {"min": 1, "max": 2}, "energy": {"min": 1, "max": 2}},
    "logic": "mi:oil_pump",
    "parameters": {"rate": 50, "power": 8000}})

# 基础石化装置：头部是常压炉 + 裂解炉（耐火砖），每段一层塔板（可开 1 个侧线出口）；5 层以上才能完全分馏。
# 常压炉恒温 380 °C；裂解炉自动 865 °C，燃料阀可由控制器接管调炉温，收率随炉温变（CrackingYield）。
structure("petrochemical_plant", {
    "kind": "modular", "controller": "mi:petrochemical_plant_controller",
    "keys": {"S": "mi:steel_frame", "R": "mi:refractory_bricks", "I": "mi:insulation",
             "P": port(["item", "fluid"], "mi:refractory_bricks"), "Q": port(["fluid"], "mi:steel_frame")},
    "head": [["RRR", "RRR", "RRR"], ["P@P", "R.R", "RPR"], ["RPR", "R.R", "RRR"]],
    "segments": [{"name": "tray", "layers": [["SSS"], ["I.Q"], ["SSS"]], "min": 1, "max": 16}],
    "tail": [["SSS"], ["SSS"], ["SSS"]],
    "ports": {"item": {"min": 0, "max": 4}, "fluid": {"min": 2, "max": 20}},
    "logic": "mi:petrochemical_plant",
    "parameters": {
        "tower_heater": {"heat_capacity": 30000, "loss": 60, "target": 380, "max_heating": 250000, "fuels": COAL_FUELS,
                         "fluid_fuels": FLUID_FUELS},
        "coil_heater": {"heat_capacity": 40000, "loss": 80, "target": 865, "max_heating": 400000, "fuels": COAL_FUELS,
                        "fluid_fuels": FLUID_FUELS},
        "internal_fuels": ["mi:refinery_gas", "mi:fuel_gas"]}})
recipe("distillation", "crude_oil", [], [("mi:crude_oil", 1000)], [],
       [("mi:naphtha", 300, 60), ("mi:diesel", 250, 60), ("mi:fuel_oil", 200, 60), ("mi:heavy_oil", 150, 80),
        ("mi:refinery_gas", 100, 60, True)],
       duration=200, conditions={"min_temperature": 350, "capabilities": {"mi:segments": 5}}, priority=1)
recipe("distillation", "crude_oil_short", [], [("mi:crude_oil", 1000)], [],
       [("mi:light_oil_mix", 750, 60), ("mi:heavy_oil", 250, 80)], duration=200, conditions={"min_temperature": 350})
# 精馏（主规格 5.2）：三氯氢硅在 5 层以上的塔里提到电子级；只收还没到电子级的料，免得反复回炉
recipe("distillation", "trichlorosilane_rectification", [], [("mi:trichlorosilane", 1000, {"max_purity": "high"})], [],
       [("mi:trichlorosilane", 900, 40, False, {"purity": "electronic"})], duration=200,
       conditions={"min_temperature": 60, "capabilities": {"mi:segments": 5}})

# 裂解配方写的是 850 °C 时的收率；实际按本批平均炉温换算（780 °C 以下不裂解）
recipe("cracking", "naphtha", [], [("mi:naphtha", 1000), ("mi:low_pressure_steam", 500)], [],
       [("mi:ethylene", 500, 40, False, 12), ("mi:propylene", 200, 40, False, 12), ("mi:fuel_gas", 300, 60, True)],
       duration=400, conditions={"min_temperature": 780})
recipe("cracking", "light_oil_mix", [], [("mi:light_oil_mix", 1000), ("mi:low_pressure_steam", 500)], [],
       [("mi:ethylene", 300, 40, False, 12), ("mi:propylene", 150, 40, False, 12), ("mi:fuel_gas", 550, 60, True)],
       duration=400, conditions={"min_temperature": 780}, priority=-1)

# 反应釜：3×3×4，2 个模块槽（搅拌器 / 加热套 / 冷却盘管 / 催化床），装什么模块决定能做什么反应
REACTOR_MODULES = ["mi:agitator", "mi:heating_jacket", "mi:cooling_coil", "mi:catalyst_bed"]
structure("chemical_reactor", {
    "kind": "fixed", "controller": "mi:chemical_reactor_controller",
    "keys": {"C": "mi:machine_casing", "P": port(["item", "fluid", "energy"]), "W": WINDOW,
             "1": {"slot": "module_1"}, "2": {"slot": "module_2"}},
    "slots": {"module_1": {"modules": REACTOR_MODULES, "required": False},
              "module_2": {"modules": REACTOR_MODULES, "required": False}},
    "layers": [{"rows": ["CCC", "CCC", "CCC"]},
               {"rows": ["P@P", "W1W", "CPC"]},
               {"rows": ["CWC", "P2P", "CWC"]},
               {"rows": ["CPC", "PWP", "CPC"]}],
    "ports": {"item": {"min": 1, "max": 4}, "fluid": {"min": 1, "max": 6}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:chemical_reactor", "tick_interval": 10, "relief_pressure_bar": 20}})
STIR = {"mi:stirring": 1}
recipe("chemical_reactor", "polyethylene", [("mi:polymerization_catalyst", 1)], [("mi:ethylene", 1000)],
       [("mi:polyethylene", 8), ("mi:polymerization_catalyst", 1, 0.9, True)], duration=400, energy=("electric", 16000),
       conditions={"min_pressure": 10, "capabilities": {"mi:stirring": 1, "mi:cooling": 1}})
recipe("chemical_reactor", "titanium_tetrachloride", [("mi:vanadium_titanium_slag", 1)], [("mi:chlorine", 250)],
       [("mi:vanadium_pentoxide", 1)], [("mi:titanium_tetrachloride", 250, 80)], duration=200, energy=("electric", 8000),
       conditions={"capabilities": {"mi:operation/heating": 1}})
recipe("chemical_reactor", "polymerization_catalyst", [("mi:aluminum_dust", 1)], [("mi:titanium_tetrachloride", 100)],
       [("mi:polymerization_catalyst", 4)], duration=200, energy=("electric", 4000), conditions={"capabilities": STIR})
# 覆铜板：聚乙烯基板压铜板，硫酸蚀刻出线路
recipe("chemical_reactor", "circuit_board", [("mi:polyethylene", 2), ("mi:copper_plate", 1)], [("mi:sulfuric_acid", 50)],
       [("mi:circuit_board", 2)], duration=200, energy=("electric", 4000), conditions={"capabilities": STIR})
recipe("chemical_reactor", "flotation_reagent", [], [("mi:diesel", 100), ("mi:sulfuric_acid", 50)], [],
       [("mi:flotation_reagent", 200, 40)], duration=100, energy=("electric", 4000), conditions={"capabilities": STIR})


# ======================== T0：开局不用电 ========================
# 手摇破碎台（单方块）：duration = 摇柄次数；产量低于颚式破碎机（平均 1.5 对 2）
for name, inp, out, extra in [("raw_iron", "minecraft:raw_iron", "mi:crushed_iron_ore", True),
                              ("raw_copper", "minecraft:raw_copper", "mi:crushed_copper_ore", True),
                              ("sphalerite", "mi:sphalerite", "mi:crushed_zinc_ore", True),
                              ("bauxite", "mi:bauxite", "mi:crushed_bauxite", True),
                              ("cobblestone", "minecraft:cobblestone", "minecraft:gravel", False),
                              ("gravel", "minecraft:gravel", "minecraft:sand", False)]:
    outs = [(out, 1)] + ([(out, 1, 0.5, True)] if extra else [])
    recipe("hand_crusher", name, [(inp, 1)], [], outs, duration=8 if extra else 4)

# 砖砌熔炉：3×3×3 红砖，烧煤（木炭）到 1100 °C 以上，1 份破碎矿石 → 1 锭（每份 10 s）
structure("brick_furnace", {
    "kind": "fixed", "controller": "mi:brick_furnace_controller",
    "keys": {"B": "minecraft:bricks", "P": port(["item"], "minecraft:bricks")},
    "layers": [{"rows": ["BBB", "BBB", "BBB"]},
               {"rows": ["P@P", "B.B", "BPB"]},
               {"rows": ["BBB", "B.B", "BBB"]}],
    "ports": {"item": {"min": 2, "max": 3}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:brick_furnace", "tick_interval": 10,
                   "thermal": {"heat_capacity": 6000, "loss": 15, "target": 1150, "max_heating": 40000,
                               "fuels": {"minecraft:coal": 4000000, "minecraft:charcoal": 4000000, "mi:coke": 5000000}}}})
for ore, ingot in [("iron", "minecraft:iron_ingot"), ("copper", "minecraft:copper_ingot")]:
    recipe("brick_furnace", ore, [(f"mi:crushed_{ore}_ore", 1)], [], [(ingot, 1)], duration=200,
           conditions={"min_temperature": 1100})
# 生铁精炼成熟铁（难度曲线规格 4.2 a）：搅炼脱碳，生铁锭 → 原版铁锭，慢（20 s）；燃料由熔炉自己烧（热模型的 fuels）
recipe("brick_furnace", "pig_iron_fining", [("mi:pig_iron_ingot", 1)], [], [("minecraft:iron_ingot", 1), ("mi:slag", 1, 0.2, True)],
       duration=400, conditions={"min_temperature": 1100})


# ======================== 世界生成：矿床 ========================
# 矿床 = 稀有区块里集中生成的一大团矿脉（rarity_filter 选区块，count 次大矿团），鼓励建选矿厂而不是零散手挖。
def wg(rel, data):
    """rel 以 mi/ 开头（相对 data/）；write() 的根已经是 data/mi。"""
    write(rel[len("mi/"):], data)


def deposit(name, biomes="#minecraft:is_overworld"):
    """矿床：mi:deposit 特征每区块跑一次，矿体的位置、大小、品位在 OreDeposits.java 里按种子算（改数值改那边）。"""
    wg(f"mi/worldgen/configured_feature/{name}_deposit.json", {"type": "mi:deposit", "config": {"deposit": name}})
    wg(f"mi/worldgen/placed_feature/{name}_deposit.json", {"feature": f"mi:{name}_deposit", "placement": []})
    wg(f"mi/neoforge/biome_modifier/{name}_deposit.json",
       {"type": "neoforge:add_features", "biomes": biomes, "features": f"mi:{name}_deposit", "step": "underground_ores"})


for n in ("sphalerite", "bauxite", "fluorite", "limestone"):
    deposit(n)
deposit("rock_salt", biomes="#c:is_dry/overworld")


# ======================== 材料与冶金：海水、热处理、成形、废料 ========================
HEAT = {"mi:operation/heating": 1}
# 海水泵抽的海水在反应釜里加热蒸浓成盐水（4:1），供氯碱电解
recipe("chemical_reactor", "seawater_brine", [], [("mi:seawater", 2000)], [], [("mi:brine", 500, 60)],
       duration=200, energy=("electric", 8000), conditions={"capabilities": HEAT})
# 切削液：重油 + 水，搅拌乳化
recipe("chemical_reactor", "cutting_fluid", [], [("mi:heavy_oil", 100), ("minecraft:water", 900)], [],
       [("mi:cutting_fluid", 1000, 25)], duration=100, energy=("electric", 4000), conditions={"capabilities": STIR})
# 石化装置的聚合段（乙烯 + 催化剂，在厂内完成）
recipe("polymerization", "polyethylene", [("mi:polymerization_catalyst", 1)], [("mi:ethylene", 1000)],
       [("mi:polyethylene", 8), ("mi:polymerization_catalyst", 1, 0.9, True)], duration=400, conditions={})
# 塑料热解：聚乙烯在无氧加热下裂成石脑油和燃料气（废塑料回收）
recipe("chemical_reactor", "plastic_pyrolysis", [("mi:polyethylene", 4)], [], [],
       [("mi:naphtha", 400, 200), ("mi:fuel_gas", 300, 200, True)], duration=300, energy=("electric", 12000),
       conditions={"capabilities": HEAT})

# 热处理炉：3×3×3 耐火砖，电加热到 880 °C；淬火 + 回火让磨损件寿命 ×1.5（数据组件 mi:heat_treatment）
structure("heat_treatment_furnace", {
    "kind": "fixed", "controller": "mi:heat_treatment_furnace_controller",
    "keys": {"R": "mi:refractory_bricks", "C": "mi:machine_casing", "P": port(["item", "fluid", "energy"], "mi:refractory_bricks")},
    "layers": [{"rows": ["CCC", "CCC", "CCC"]},
               {"rows": ["P@P", "R.R", "RPR"]},
               {"rows": ["RRR", "RPR", "RRR"]}],
    "ports": {"item": {"min": 0, "max": 2}, "fluid": {"min": 0, "max": 2}, "energy": {"min": 1, "max": 2}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:heat_treatment", "tick_interval": 10,
                   "thermal": {"heat_capacity": 8000, "loss": 10, "target": 880, "max_heating": 30000,
                               "electric": True, "overheat": 1000}}})
TREATABLE = {"hss_tool": 1, "carbon_tool_steel_tool": 1, "jaw_plate": 2, "drawing_die": 1, "flat_roll": 1, "groove_roll": 1, "piercing_roll": 1}
ROLL_LIFE = 2000  # 轧辊原寿命 2000 块，热处理后按寿命倍数改 max_damage
# 主规格 2.6：退火、淬火、回火改变硬度等级（mi:heat_treatment 的取值见 MiDataComponents）。三种做法在同一台炉里，
# 靠投料区分，不会互相抢料：
#   淬火 + 回火（1）：清水淬火，炉内回火保温，400 tick，硬度 +2，寿命 ×1.5；
#   淬火未回火（3）：盐水急冷，不回火，200 tick，硬度 +3，偏脆，寿命 ×1.25；
#   退火（2）：埋在沙子里随炉慢冷，600 tick，硬度 −1，寿命 ×0.8，用来消除前一次热处理。
HEAT_TREATMENTS = {
    "": (1, 1.5, [("minecraft:water", 100)], [], 400),
    "_quench": (3, 1.25, [("mi:brine", 100)], [], 200),
    "_anneal": (2, 0.8, [], [("minecraft:sand", 2)], 600),
}
for name, n in TREATABLE.items():
    for suffix, (value, life, fluids, extra, duration) in HEAT_TREATMENTS.items():
        comps = {"mi:heat_treatment": value}
        if name.endswith("_roll"):
            comps["minecraft:max_damage"] = round(ROLL_LIFE * life)
        write(f"recipe/heat_treatment/{name}{suffix}.json", {
            "type": "mi:process", "process": "mi:heat_treatment",
            "item_inputs": [{"ingredient": {"item": f"mi:{name}"}, "count": n}]
                           + [{"ingredient": {"item": i}, "count": c} for i, c in extra],
            "fluid_inputs": [{"fluid": f, "amount": a * n} for f, a in fluids],
            "item_outputs": [{"result": {"id": f"mi:{name}", "count": n, "components": comps}, "byproduct": False}],
            "fluid_outputs": [{"fluid": "mi:low_pressure_steam", "amount": 50 * n, "temperature": 110, "byproduct": True}] if fluids else [],
            "conditions": {"min_temperature": 820, "max_temperature": 950},
            "duration": duration, "energy": {"medium": "mi:electric", "power": 2000}})

# 锻压机（3×3×3，机械轴）与拉拔机（5×3×2，机械轴，拉拔模会磨损）；配方在 gen_forms.py 里按材料生成
structure("forge_press", {
    "kind": "fixed", "controller": "mi:forge_press_controller",
    "keys": {"C": "mi:machine_casing", "F": "mi:steel_frame", "A": "minecraft:anvil", "P": port(["item", "shaft"])},
    "layers": [{"rows": ["CCC", "CAC", "CCC"]},
               {"rows": ["P@P", "F.F", "CPC"]},
               {"rows": ["CCC", "CCC", "CCC"]}],
    "ports": {"item": {"min": 0, "max": 2}, "shaft": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:forging", "tick_interval": 4, "rated_rpm": 60, "max_rpm": 240}})
# 小型蒸汽机（MVP 规格附属结构：3×2×3，20 kW 机械功率，供电力之前的破碎机；早期直流发电机也由它带动）：
# 活塞缸体一台，进汽口 1–2 个（第二个可设为出口排冷凝水），轴口 1 个，120 rpm；效率 15%，满负荷吃低压蒸汽约 67 mB/s
structure("steam_engine", {
    "kind": "fixed", "controller": "mi:steam_engine_controller",
    "keys": {"C": "mi:machine_casing", "X": "minecraft:piston", "P": port(["fluid", "shaft"])},
    "layers": [{"rows": ["CCC", "CCC"]},
               {"rows": ["P@P", "CXC"]},
               {"rows": ["CPC", "CCC"]}],
    "ports": {"fluid": {"min": 1, "max": 2}, "shaft": {"min": 1, "max": 1}},
    "logic": "mi:steam_engine",
    "parameters": {"rated_power": 20000, "efficiency": 0.15, "rated_rpm": 120, "condensate": 0.8}})
# 蒸汽锤（主规格 4.1 蒸汽的典型消费者）：3×3×4，砧座上方悬一台活塞锤头，直接吃低压蒸汽锻板（不用轴功），
# 比锻压机快，乏汽排到大气；配方在 gen_forms.py 里按材料生成
structure("steam_hammer", {
    "kind": "fixed", "controller": "mi:steam_hammer_controller",
    "keys": {"C": "mi:machine_casing", "A": "minecraft:anvil", "B": "minecraft:iron_bars", "X": "minecraft:piston",
             "P": port(["item", "fluid"])},
    "layers": [{"rows": ["CCC", "CAC", "CCC"]},
               {"rows": ["P@P", "B.B", "CPC"]},
               {"rows": ["BBB", "BXB", "BBB"]},
               {"rows": ["CCC", "CCC", "CCC"]}],
    "ports": {"item": {"min": 0, "max": 2}, "fluid": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:steam_hammer", "tick_interval": 4}})
# 组合式结构（多方块框架 3.3）：不扫方块，把已成型的成员沿 link 口连成产线；成员按顺序、各自 min–max 次
structure("hot_rolling", {
    "kind": "composite",
    "members": [{"structures": ["mi:caster"], "min": 1, "max": 1},
                {"structures": ["mi:rolling_stand"], "min": 0, "max": 6},
                {"structures": ["mi:flying_shear"], "min": 0, "max": 1},
                {"structures": ["mi:coiler"], "min": 0, "max": 1}],
    "on_member_lost": "pause"})
# 空间式结构（多方块框架 3.4）：洁净室控制器从正面泛洪，碰到洁净墙体就停；开着的门不算墙
structure("cleanroom", {
    "kind": "spatial", "controller": "mi:cleanroom_controller",
    "walls": "#mi:cleanroom_walls",
    "max_volume": 32768, "max_edge": 64, "cells_per_tick": 2048})
structure("drawing_bench", {
    "kind": "fixed", "controller": "mi:drawing_bench_controller",
    "keys": {"C": "mi:machine_casing", "F": "mi:steel_frame", "P": port(["item", "shaft"])},
    "layers": [{"rows": ["FFFFF", "CCCCC", "FFFFF"]},
               {"rows": ["P.@.P", ".....", "CCPCC"]}],
    "ports": {"item": {"min": 0, "max": 2}, "shaft": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:drawing", "tick_interval": 4, "rated_rpm": 60, "max_rpm": 240,
                   "wear": [{"part": "die", "life": 800, "per": "batch", "replace": {"item": "mi:drawing_die", "count": 1,
                       "alternatives": [{"item": "mi:carbide_drawing_die", "life": 4.0}]}}]}})
recipe("forging", "turbine_rotor", [("mi:steel_rod", 2), ("mi:steel_plate", 4)], [], [("mi:turbine_rotor", 1)],
       duration=200, energy=("mechanical", 8000), priority=5)

# 废料：报废的机器和铁器在颚式破碎机里撕碎成混合废料，浮选机组先磁选（铁 / 有色），再涡流分选有色金属
EDDY = {"mi:separation/eddy_current": 1}
for src, n in (("minecraft:minecart", 3), ("minecraft:cauldron", 4), ("minecraft:hopper", 3), ("minecraft:bucket", 1),
               ("mi:machine_casing", 2), ("minecraft:iron_bars", 1)):
    recipe("jaw_crusher", f"shred_{src.split(':')[1]}", [(src, 1 if n > 1 else 2)], [], [("mi:mixed_scrap", n)],
           duration=60, energy=("mechanical", 4000))
recipe("flotation", "mixed_scrap_magnetic", [("mi:mixed_scrap", 4)], [],
       [("mi:iron_scrap", 2), ("mi:steel_scrap", 1), ("mi:nonferrous_scrap", 1)], duration=100,
       energy=[("mechanical", 1500), ("electric", 6000)], conditions={"capabilities": MAG})
recipe("flotation", "nonferrous_scrap_eddy", [("mi:nonferrous_scrap", 4)], [],
       [("mi:copper_scrap", 1), ("mi:aluminum_scrap", 1), ("mi:zinc_scrap", 1, 0.5), ("mi:brass_scrap", 1, 0.5),
        ("mi:polyethylene", 1, 0.25, True)], duration=100, energy=[("mechanical", 1500), ("electric", 6000)],
       conditions={"capabilities": EDDY})
for m, t in (("iron", 1600), ("steel", 1600), ("pig_iron", 1250)):
    recipe("electric_arc_furnace", f"{m}_scrap", [(f"mi:{m}_scrap", 9)], [], [("mi:slag", 1, 1, True), ("mi:eaf_dust", 1, 0.5, True)],
           [(f"mi:molten_{m}", 1296, t)], duration=800, energy=("electric", 600000))
# 锌回收：电弧炉化废钢时锌（镀锌层）进烟尘，酸浸后得锌粉
recipe("chemical_reactor", "eaf_dust_zinc", [("mi:eaf_dust", 4)], [("mi:sulfuric_acid", 250)],
       [("mi:zinc_dust", 2), ("mi:slag", 1, 1, True)], duration=200, energy=("electric", 6000), conditions={"capabilities": HEAT})


# ======================== T3 补全（阶段 4a） ========================
# 天然气：抽油机伴生（gas_ratio），锅炉燃料 + 直接还原竖炉的还原剂
for fuel, j in (("natural_gas", 8000),):
    recipe("small_boiler", fuel, [], [(f"mi:{fuel}", 2_000_000 // j), ("minecraft:water", 800)], [],
           [("mi:low_pressure_steam", 800, 180, False, 10)], duration=133, conditions={"min_temperature": 170}, heat=213000)
    recipe("large_boiler", fuel, [], [(f"mi:{fuel}", 3_000_000 // j), ("minecraft:water", 800)], [],
           [("mi:high_pressure_steam", 800, 400, False, 40)], duration=20, conditions={"min_temperature": 390}, heat=192500)

# 直接还原竖炉：3×3×6 耐火砖竖炉，电加热；铁精矿 + 天然气（或氢气）→ 海绵铁，送电弧炉。不需要焦炭和高炉。
structure("direct_reduction_furnace", {
    "kind": "fixed", "controller": "mi:direct_reduction_furnace_controller",
    "keys": {"R": "mi:refractory_bricks", "S": "mi:steel_frame", "P": port(["item", "fluid", "energy"], "mi:refractory_bricks")},
    "layers": [{"rows": ["SSS", "SRS", "SSS"]},
               {"rows": ["P@P", "R.R", "RPR"]},
               {"rows": ["RRR", "R.R", "RRR"]},
               {"rows": ["RRR", "R.R", "RRR"]},
               {"rows": ["RPR", "R.R", "RRR"]},
               {"rows": ["RRR", "RPR", "RRR"]}],
    "ports": {"item": {"min": 2, "max": 3}, "fluid": {"min": 1, "max": 3}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:direct_reduction", "tick_interval": 10}})
recipe("direct_reduction", "natural_gas", [("mi:iron_concentrate", 4)], [("mi:natural_gas", 500)],
       [("mi:sponge_iron", 3)], [("mi:flue_gas", 250, 300, True)], duration=300, energy=("electric", 30000))
recipe("direct_reduction", "hydrogen", [("mi:iron_concentrate", 4)], [("mi:hydrogen", 1000)],
       [("mi:sponge_iron", 3)], [], duration=300, energy=("electric", 40000), priority=-1)
recipe("electric_arc_furnace", "sponge_iron", [("mi:sponge_iron", 9)], [], [("mi:slag", 1, 1, True)],
       [("mi:molten_steel", 1296, 1600)], duration=800, energy=("electric", 500000))

# 铬与镍：铬铁矿在电弧炉里用焦炭还原成高碳铬铁；镍黄铁矿浮选后电积成镍锭
recipe("jaw_crusher", "chromite", [("mi:chromite", 1)], [], [("mi:crushed_chromite", 2)], duration=40, energy=("mechanical", 3000))
recipe("jaw_crusher", "pentlandite", [("mi:pentlandite", 1)], [], [("mi:crushed_nickel_ore", 2), ("minecraft:gravel", 1, 0.1, True)],
       duration=40, energy=("mechanical", 2500))
# 兼容：别的模组的粗矿、矿石方块也能进颚式破碎机（标签为空时这些配方不生效）
for metal, crushed in (("zinc", "mi:crushed_zinc_ore"), ("aluminum", "mi:crushed_bauxite"), ("nickel", "mi:crushed_nickel_ore")):
    recipe("jaw_crusher", f"raw_{metal}", [(f"#c:raw_materials/{metal}", 1)], [], [(crushed, 2), ("minecraft:gravel", 1, 0.1, True)],
           duration=40, energy=("mechanical", 2500))
    recipe("jaw_crusher", f"{metal}_ore", [(f"#c:ores/{metal}", 1)], [], [(crushed, 4), ("minecraft:gravel", 1, 0.1, True)],
           duration=60, energy=("mechanical", 2500))
recipe("flotation", "nickel", [("mi:crushed_nickel_ore", 1)], [("minecraft:water", 250), ("mi:flotation_reagent", 10)],
       [("mi:nickel_concentrate", 1), ("mi:nickel_concentrate", 1, 0.25), ("mi:tailings", 1, 1, True),
        ("mi:copper_concentrate", 1, 0.1, True)], WATER_BACK, duration=100,
       energy=[("mechanical", 2500), ("electric", 4000)], priority=10, conditions={"capabilities": FLOT})
recipe("electrolysis", "nickel_electrowinning", [("mi:nickel_concentrate", 2)], [("mi:sulfuric_acid", 100)],
       [("mi:nickel_ingot", 1)], [], duration=400, energy=("electric", 18000), purity="high")
recipe("electric_arc_furnace", "ferrochrome", [("mi:crushed_chromite", 2), ("mi:coke", 1)], [],
       [("mi:ferrochrome", 1), ("mi:slag", 1, 1, True)], [], duration=400, energy=("electric", 400000))

# 不锈钢（18-8）：钢 + 铬铁 + 镍；合金钢（铬钼）：钢 + 少量铬铁。都出熔体，走连铸轧制线。
recipe("electric_arc_furnace", "stainless_steel", [("mi:steel_ingot", 6), ("mi:ferrochrome", 2), ("mi:nickel_ingot", 1)], [],
       [("mi:slag", 1, 1, True)], [("mi:molten_stainless_steel", 1296, 1550)], duration=800, energy=("electric", 600000))
recipe("electric_arc_furnace", "alloy_steel", [("mi:steel_ingot", 8), ("mi:ferrochrome", 1)], [],
       [("mi:slag", 1, 1, True)], [("mi:molten_alloy_steel", 1152, 1580)], duration=800, energy=("electric", 600000), priority=-1)
for m in ("stainless_steel", "alloy_steel"):
    recipe("electric_arc_furnace", f"{m}_scrap", [(f"mi:{m}_scrap", 9)], [], [("mi:slag", 1, 1, True)],
           [(f"mi:molten_{m}", 1296, 1550)], duration=800, energy=("electric", 600000), priority=-2)
machining("alloy_steel_gear", [("mi:alloy_steel_plate", 1)], [("mi:alloy_steel_gear", 2)], [("milling", 8), ("grinding", 4)],
          scrap="mi:alloy_steel_scrap")
machining("stainless_steel_gear", [("mi:stainless_steel_plate", 1)], [("mi:stainless_steel_gear", 2)], [("milling", 8)],
          scrap="mi:stainless_steel_scrap")

# 合成橡胶：石脑油蒸汽裂解得丁二烯，丁二烯在反应釜里聚合
recipe("chemical_reactor", "butadiene", [], [("mi:naphtha", 1000), ("mi:low_pressure_steam", 500)], [],
       [("mi:butadiene", 300, 40, False, 12), ("mi:fuel_gas", 400, 60, True)], duration=300, energy=("electric", 12000),
       conditions={"capabilities": {"mi:operation/heating": 1}})
recipe("chemical_reactor", "synthetic_rubber", [("mi:polymerization_catalyst", 1)], [("mi:butadiene", 500)],
       [("mi:synthetic_rubber", 6), ("mi:polymerization_catalyst", 1, 0.9, True)], duration=400, energy=("electric", 12000),
       conditions={"capabilities": {"mi:stirring": 1, "mi:cooling": 1}})

# 高压变电站：HV ↔ MV，20 MW，3×3×5（中间两层线圈，套保温层当绝缘油箱）
structure("hv_substation", {
    "kind": "fixed", "controller": "mi:hv_substation_controller",
    "keys": {"C": "mi:machine_casing", "K": "mi:copper_coil", "I": "mi:insulation", "P": {"port": "energy", "else": "mi:machine_casing"},
             "1": {"slot": "module_1"}, "2": {"slot": "module_2"}},
    "slots": {"module_1": {"modules": ["mi:substation_breaker", "mi:energy_meter"], "required": False},
              "module_2": {"modules": ["mi:substation_breaker", "mi:energy_meter"], "required": False}},
    "layers": [{"rows": ["CCC", "CCC", "CCC"]},
               {"rows": ["P@P", "PKP", "PPP"]},
               {"rows": ["PIP", "IKI", "PIP"]},
               {"rows": ["PIP", "IKI", "PIP"]},
               {"rows": ["1P2", "PCP", "CPC"]}],
    "ports": {"energy": {"min": 2, "max": 17}},
    "logic": "mi:substation",
    "parameters": {"capacity": 20000000, "efficiency": 0.985, "idle_loss": 20000, "high_tier": "hv", "low_tier": "mv"}})

for g in ("natural_gas", "butadiene"):
    write(f"mi/fluid/{g}.json", {"specific_heat": 2200, "density": 5, "gaseous": True, "hazardous": True})
deposit("chromite")
deposit("pentlandite")

# ======================== 材料与冶金：专属矿物 ========================
# 锡石（锡）、磁铁矿 / 赤铁矿（铁）、黄铜矿（铜）、烟煤（炼焦）、冰晶石（铝电解助熔剂，稀有矿脉）
for n in ("cassiterite", "magnetite", "hematite", "chalcopyrite", "bituminous_coal", "cryolite"):
    deposit(n)
# 难度曲线规格 4.6：下界硫矿床（下界岩里）、末地铂族矿床（外岛末地石里，主岛不生成）
deposit("native_sulfur", biomes="#minecraft:is_nether")
deposit("sperrylite", biomes=["minecraft:end_highlands", "minecraft:end_midlands", "minecraft:small_end_islands",
                              "minecraft:end_barrens"])
for name, crushed in (("cassiterite", "mi:crushed_tin_ore"), ("magnetite", "mi:crushed_iron_ore"),
                      ("hematite", "mi:crushed_iron_ore"), ("chalcopyrite", "mi:crushed_copper_ore")):
    recipe("hand_crusher", name, [(f"mi:{name}", 1)], [], [(crushed, 1), (crushed, 1, 0.5, True)], duration=8)
    recipe("jaw_crusher", name, [(f"mi:{name}", 1)], [], [(crushed, 2), ("minecraft:gravel", 1, 0.1, True)],
           duration=40, energy=("mechanical", 2500))
# T0 锡与青铜：砖砌熔炉炼锡，铜锡 3:1 直接熔成青铜
recipe("brick_furnace", "tin", [("mi:crushed_tin_ore", 1)], [], [("mi:tin_ingot", 1)], duration=200,
       conditions={"min_temperature": 1100})
recipe("brick_furnace", "bronze", [("mi:crushed_copper_ore", 3), ("mi:crushed_tin_ore", 1)], [], [("mi:bronze_ingot", 4)],
       duration=600, conditions={"min_temperature": 1100}, priority=5)
# 烟煤：结焦性好，炼焦出焦率高于普通煤
recipe("coke_oven", "coking_bituminous", [("mi:bituminous_coal", 8)], [], [("mi:coke", 7)],
       [("mi:coal_tar", 300, 80, True), ("mi:coke_oven_gas", 700, 80, True)], duration=1200,
       conditions={"min_temperature": 1000}, priority=11, heat=200000)


# ======================== T4 电子与储能（阶段 4b） ========================
# 硅：石英砂 + 焦炭 → 工业硅（电弧炉）→ 三氯氢硅（反应釜，氯 + 氢）→ 电子级多晶硅（反应釜，西门子法，氯气回收）
recipe("electric_arc_furnace", "metallurgical_silicon", [("mi:quartz_sand", 4), ("mi:coke", 2)], [],
       [("mi:metallurgical_silicon", 2)], [], duration=600, energy=("electric", 500000))
recipe("chemical_reactor", "trichlorosilane", [("mi:metallurgical_silicon", 1)], [("mi:chlorine", 250), ("mi:hydrogen", 250)], [],
       [("mi:trichlorosilane", 500, 60)], duration=200, energy=("electric", 8000),
       conditions={"capabilities": {"mi:operation/heating": 1}})
recipe("chemical_reactor", "polysilicon", [], [("mi:trichlorosilane", 1000, {"min_purity": "electronic"}), ("mi:hydrogen", 500)],
       [("mi:polysilicon", 2)], [("mi:chlorine", 250, 60, True)], duration=600, energy=("electric", 30000),
       conditions={"capabilities": {"mi:operation/heating": 1}}, purity="electronic")
recipe("chemical_reactor", "photoresist", [], [("mi:naphtha", 500), ("mi:sulfuric_acid", 50)], [],
       [("mi:photoresist", 250, 25)], duration=200, energy=("electric", 6000), conditions={"capabilities": {"mi:stirring": 1}})
# 电子级铜：高纯铜锭再电解一次
recipe("electrolysis", "electronic_copper", [("minecraft:copper_ingot", 1)], [("mi:sulfuric_acid", 10)],
       [("minecraft:copper_ingot", 1)], [], duration=600, energy=("electric", 16000), purity="electronic",
       conditions={"min_input_purity": "high"}, priority=-5)

# 单晶炉：3×3×4，玻璃观察窗；电子级多晶硅直拉成单晶硅棒
structure("crystal_puller", {
    "kind": "fixed", "controller": "mi:crystal_puller_controller",
    "keys": {"C": "mi:machine_casing", "G": "mi:industrial_glass", "I": "mi:insulation", "P": port(["item", "energy"])},
    "layers": [{"rows": ["CCC", "CCC", "CCC"]},
               {"rows": ["P@P", "I.I", "CPC"]},
               {"rows": ["GGG", "G.G", "GGG"]},
               {"rows": ["CCC", "CCC", "CCC"]}],
    "ports": {"item": {"min": 2, "max": 2}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:crystal_growth", "tick_interval": 10}})
# 半导体耗材本身按电子级标准生产，不拉低「输入纯度」（只看硅、铜这类会分等级的料）
unify.write_json("mi-machines/src/main/resources/data/mi/tags/item/purity_exempt.json",
                 {"values": ["mi:quartz_crucible", "mi:diamond_wire", "mi:gold_bonding_wire"]})
recipe("crystal_growth", "silicon_boule", [("mi:polysilicon", 4), ("mi:quartz_crucible", 1)], [], [("mi:silicon_boule", 1)], duration=1200,
       energy=("electric", 30000), purity="electronic", conditions={"min_input_purity": "electronic"})

# 晶圆线：模块化洁净厂房，每段一个洁净过滤单元槽（可空），洁净度 = 过滤单元台数；每段并行一批
structure("wafer_fab", {
    "kind": "modular", "controller": "mi:wafer_fab_controller",
    "keys": {"C": "mi:machine_casing", "G": "mi:industrial_glass", "P": port(["item", "fluid", "energy"]),
             "H": {"slot": "filter"}},
    "slots": {"filter": {"modules": ["mi:hepa_filter"], "required": False}},
    "head": [["CCCCC", "CCCCC"], ["PP@PP", "CCCCC"], ["CPCPC", "CCCCC"]],
    "segments": [{"name": "bay", "layers": [["CCCCC"], ["G...G"], ["CCHCC"]], "min": 1, "max": 8}],
    "tail": [["CCCCC"], ["CPPPC"], ["CCCCC"]],
    "ports": {"item": {"min": 2, "max": 4}, "fluid": {"min": 0, "max": 3}, "energy": {"min": 1, "max": 2}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:wafer_fab", "parallel_per_segment": True, "tick_interval": 10}})
recipe("wafer_fab", "wafer_slicing", [("mi:silicon_boule", 1), ("mi:diamond_wire", 1)], [], [("mi:silicon_wafer", 8)], duration=400,
       energy=("electric", 8000), purity="electronic", conditions={"cleanliness": 2, "min_input_purity": "electronic"})
recipe("wafer_fab", "integrated_circuit", [("mi:silicon_wafer", 1), ("minecraft:copper_ingot", 1), ("mi:gold_bonding_wire", 1)],
       [("mi:photoresist", 50), ("mi:sulfuric_acid", 50)], [("mi:integrated_circuit", 4)], duration=600,
       energy=("electric", 20000), conditions={"cleanliness": 4, "min_input_purity": "electronic"})
# 高级控制板：在控制板上补焊集成电路（基件不同于控制板，装配线按基件认配方）
assembly("advanced_control_board", ("mi:control_board", 1),
         [(("mi:integrated_circuit", 2), "soldering"), (None, "testing")],
         ("mi:advanced_control_board", 1))

# 储能站：模块化，每段一层电池模块（100 MJ、250 kW），1–16 段；MV 电能口进出
structure("battery_bank", {
    "kind": "modular", "controller": "mi:battery_bank_controller",
    "keys": {"C": "mi:machine_casing", "B": {"any_of": ["mi:battery_module", "mi:high_density_battery_module"]},
             "P": {"port": "energy", "else": "mi:machine_casing"}},
    "head": [["CCCCC", "CCCCC"], ["PP@PP", "CCCCC"], ["CCCCC", "CCCCC"]],
    "segments": [{"name": "rack", "layers": [["BBBBB"], ["BBBBB"], ["BBBBB"]], "min": 1, "max": 16}],
    "tail": [["CCCCC"], ["CPPPC"], ["CCCCC"]],
    "ports": {"energy": {"min": 2, "max": 7}},
    "logic": "mi:battery_bank",
    "parameters": {"capacity_per_segment": 100000000, "rate_per_segment": 250000}})

LIQ4 = {"trichlorosilane": {"density": 1340, "specific_heat": 960, "hazardous": True, "corrosive": True},
        "photoresist": {"density": 1050, "specific_heat": 2000, "hazardous": True},
        "cutting_fluid": {"density": 1000, "specific_heat": 3900},
        "seawater": {"density": 1025, "specific_heat": 3990}}
for l, props in LIQ4.items():
    write(f"mi/fluid/{l}.json", props)


# ======================== T5（阶段 4c） ========================
# 高温合金（镍基）：镍 + 铬铁 + 铝 → 电弧炉；精密铸造：钢水换成高温合金熔体浇陶瓷型壳出透平叶片
recipe("electric_arc_furnace", "superalloy", [("mi:nickel_ingot", 6), ("mi:ferrochrome", 2), ("mi:aluminum_ingot", 1)], [],
       [("mi:slag", 1, 1, True)], [("mi:molten_superalloy", 1296, 1450)], duration=800, energy=("electric", 600000))
recipe("electric_arc_furnace", "superalloy_scrap", [("mi:superalloy_scrap", 9)], [], [],
       [("mi:molten_superalloy", 1296, 1450)], duration=800, energy=("electric", 600000), priority=-2)
structure("precision_casting", {
    "kind": "fixed", "controller": "mi:precision_casting_controller",
    "keys": {"C": "mi:machine_casing", "R": "mi:refractory_bricks", "I": "mi:insulation", "P": port(["item", "fluid", "energy"])},
    "layers": [{"rows": ["CCC", "CCC", "CCC"]},
               {"rows": ["P@P", "R.R", "CPC"]},
               {"rows": ["CIC", "I.I", "CPC"]},
               {"rows": ["CCC", "CCC", "CCC"]}],
    "ports": {"item": {"min": 2, "max": 2}, "fluid": {"min": 1, "max": 1}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:precision_casting", "tick_interval": 10}})
recipe("precision_casting", "superalloy_turbine_blade", [("mi:ceramic_shell", 1)], [("mi:molten_superalloy", 288, 1350)],
       [("mi:superalloy_turbine_blade", 2)], [], duration=400, energy=("electric", 20000))
recipe("precision_casting", "superalloy_ingot", [], [("mi:molten_superalloy", 144, 1350)], [("mi:superalloy_ingot", 1)], [],
       duration=200, energy=("electric", 8000), priority=-1)

# 燃气轮机 + 余热锅炉 = 联合循环：燃机 35%，排气 550 °C 进余热锅炉产高压蒸汽再上汽轮机，合计约 50%
structure("gas_turbine", {
    "kind": "modular", "controller": "mi:gas_turbine_controller",
    "keys": {"C": "mi:machine_casing", "R": "mi:turbine_rotor", "K": "mi:copper_coil", "I": "mi:insulation",
             "P": {"port": ["fluid", "energy"], "else": "mi:machine_casing"}},
    "head": [["CCC"], ["P@P"], ["CPC"]],
    "segments": [{"name": "stage", "layers": [["CIC"], ["IRI"], ["CIC"]], "min": 1, "max": 6}],
    "tail": [["CCC", "CCC", "CCC"], ["KRK", "KRK", "PCP"], ["CKC", "CKC", "CPC"]],
    "ports": {"fluid": {"min": 1, "max": 3}, "energy": {"min": 1, "max": 2}},
    "logic": "mi:gas_turbine",
    "parameters": {"heat_per_segment": 800000, "efficiency": 0.35}})
structure("heat_recovery_boiler", {
    "kind": "fixed", "controller": "mi:heat_recovery_boiler_controller",
    "keys": {"C": "mi:machine_casing", "S": "mi:steel_frame", "I": "mi:insulation", "P": port(["fluid"])},
    "layers": [{"rows": ["SSS", "SSS", "SSS"]},
               {"rows": ["P@P", "I.I", "CPC"]},
               {"rows": ["CIC", "I.I", "CIC"]},
               {"rows": ["CPC", "CCC", "CCC"]}],
    "ports": {"fluid": {"min": 3, "max": 4}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:heat_recovery", "tick_interval": 10}})
recipe("heat_recovery", "exhaust", [], [("mi:hot_exhaust", 1000, 450), ("minecraft:water", 120)], [],
       [("mi:high_pressure_steam", 120, 400, False, 40)], duration=20)

# 超导：四氯化钛铝热还原成海绵钛；海绵钛 + 锡 + 电子级铜 → 钛锡超导线（电弧炉）；超导电缆零电阻
recipe("electric_arc_furnace", "titanium_sponge", [("mi:aluminum_dust", 2)], [("mi:titanium_tetrachloride", 500)],
       [("mi:titanium_sponge", 2), ("mi:slag", 1, 1, True)], [], duration=400, energy=("electric", 400000))
recipe("electric_arc_furnace", "superconducting_wire", [("mi:titanium_sponge", 2), ("mi:tin_ingot", 1), ("minecraft:copper_ingot", 1)], [],
       [("mi:superconducting_wire", 4)], [], duration=600, energy=("electric", 600000))

# 液流电池站：每段一层电堆，电解液罐每段 16 m³，每 mB 钒电解液 50 kJ（每段 800 MJ）；功率每段 1 MW
recipe("chemical_reactor", "vanadium_electrolyte", [("mi:vanadium_pentoxide", 1)], [("mi:sulfuric_acid", 500)], [],
       [("mi:vanadium_electrolyte", 500, 40)], duration=200, energy=("electric", 6000), conditions={"capabilities": {"mi:stirring": 1}})
structure("flow_battery", {
    "kind": "modular", "controller": "mi:flow_battery_controller",
    "keys": {"C": "mi:machine_casing", "B": "mi:cell_stack", "G": "mi:industrial_glass",
             "P": {"port": ["energy", "fluid"], "else": "mi:machine_casing"}},
    "head": [["CCCCC", "CCCCC"], ["PP@PP", "CCCCC"], ["CPCPC", "CCCCC"]],
    "segments": [{"name": "stack", "layers": [["CCCCC"], ["GBBBG"], ["CCCCC"]], "min": 1, "max": 16}],
    "tail": [["CCCCC"], ["CPPPC"], ["CCCCC"]],
    "ports": {"energy": {"min": 2, "max": 7}, "fluid": {"min": 1, "max": 2}},
    "logic": "mi:battery_bank",
    "parameters": {"rate_per_segment": 1000000, "electrolyte": "mi:vanadium_electrolyte", "joules_per_mb": 50000,
                   "tank_per_segment": 16000, "charge_efficiency": 0.9, "discharge_efficiency": 0.9}})

# 超高压变电站：EHV ↔ HV，200 MW
structure("ehv_substation", {
    "kind": "fixed", "controller": "mi:ehv_substation_controller",
    "keys": {"C": "mi:machine_casing", "K": "mi:copper_coil", "I": "mi:insulation", "S": "mi:steel_frame",
             "P": {"port": "energy", "else": "mi:machine_casing"}, "1": {"slot": "module_1"}, "2": {"slot": "module_2"}},
    "slots": {"module_1": {"modules": ["mi:substation_breaker", "mi:energy_meter"], "required": False},
              "module_2": {"modules": ["mi:substation_breaker", "mi:energy_meter"], "required": False}},
    "layers": [{"rows": ["SSSSS", "SSSSS", "SSSSS"]},
               {"rows": ["PP@PP", "PIKIP", "PPPPP"]},
               {"rows": ["CIIIC", "IKKKI", "CIIIC"]},
               {"rows": ["CIIIC", "IKKKI", "CIIIC"]},
               {"rows": ["C1P2C", "CCCCC", "CCPCC"]}],
    "ports": {"energy": {"min": 2, "max": 20}},
    "logic": "mi:substation",
    "parameters": {"capacity": 200000000, "efficiency": 0.99, "idle_loss": 100000, "high_tier": "ehv", "low_tier": "hv"}})

for g, props in {"hot_exhaust": {"specific_heat": 1100, "density": 5, "gaseous": True, "hazardous": True}}.items():
    write(f"mi/fluid/{g}.json", props)
write("mi/fluid/vanadium_electrolyte.json", {"density": 1350, "specific_heat": 3000, "corrosive": True})

# ======================== 交直流电网：电力电子变换站（主规格 4.6） ========================
# 进线口取电、出线口送电；整流 / 逆变只在同电压等级之间，DC-DC 跨等级；直流换流站扳手切换整流 / 逆变
_VALVE_KEYS = {"C": "mi:machine_casing", "V": {"any_of": ["mi:power_valve", "mi:igbt_valve"]}, "K": "mi:copper_coil", "S": "mi:steel_frame",
               "P": {"port": "energy", "else": "mi:machine_casing"}}
_STATION_3 = [{"rows": ["CCC", "CCC", "CCC"]},
              {"rows": ["P@P", "PVP", "PPP"]},
              {"rows": ["PVP", "VKV", "PVP"]},
              {"rows": ["CPC", "PCP", "CPC"]}]
for _name, _params in {
    "rectifier_station": {"capacity": 20000000, "efficiency": 0.97, "idle_loss": 5000, "same_tier": True,
                          "current_in": "ac", "current_out": "dc"},
    "inverter_station": {"capacity": 20000000, "efficiency": 0.96, "idle_loss": 5000, "same_tier": True,
                         "current_in": "dc", "current_out": "ac", "grid": "following"},
    "grid_forming_inverter": {"capacity": 20000000, "efficiency": 0.96, "idle_loss": 10000, "same_tier": True,
                              "current_in": "dc", "current_out": "ac", "grid": "forming"},
    "dcdc_converter": {"capacity": 20000000, "efficiency": 0.96, "idle_loss": 5000, "same_tier": False,
                       "current_in": "dc", "current_out": "dc"},
}.items():
    structure(_name, {"kind": "fixed", "controller": f"mi:{_name}_controller", "keys": _VALVE_KEYS,
                      "layers": _STATION_3, "ports": {"energy": {"min": 2, "max": 12}},
                      "logic": "mi:power_conversion", "parameters": _params})
structure("hvdc_converter_station", {
    "kind": "fixed", "controller": "mi:hvdc_converter_station_controller", "keys": _VALVE_KEYS,
    "layers": [{"rows": ["SSSSS", "SSSSS", "SSSSS"]},
               {"rows": ["PP@PP", "PVKVP", "PPPPP"]},
               {"rows": ["CVVVC", "VKKKV", "CVVVC"]},
               {"rows": ["CVVVC", "VKKKV", "CVVVC"]},
               {"rows": ["CCPCC", "CCCCC", "CCPCC"]}],
    "ports": {"energy": {"min": 2, "max": 16}},
    "logic": "mi:power_conversion",
    "parameters": {"capacity": 200000000, "efficiency": 0.985, "idle_loss": 100000, "same_tier": True, "reversible": True,
                   "current_in": "ac", "current_out": "dc"}})

# 特高压变电站：UHV ↔ EHV，1 GW（主规格能源补全）
structure("uhv_substation", {
    "kind": "fixed", "controller": "mi:uhv_substation_controller",
    "keys": {"C": "mi:machine_casing", "K": "mi:copper_coil", "I": "mi:insulation", "S": "mi:steel_frame",
             "P": {"port": "energy", "else": "mi:machine_casing"}, "1": {"slot": "module_1"}, "2": {"slot": "module_2"}},
    "slots": {"module_1": {"modules": ["mi:substation_breaker", "mi:energy_meter"], "required": False},
              "module_2": {"modules": ["mi:substation_breaker", "mi:energy_meter"], "required": False}},
    "layers": [{"rows": ["SSSSSSS", "SSSSSSS", "SSSSSSS"]},
               {"rows": ["PPP@PPP", "PIKKKIP", "PPPPPPP"]},
               {"rows": ["CIIIIIC", "IKKKKKI", "CIIIIIC"]},
               {"rows": ["CIIIIIC", "IKKKKKI", "CIIIIIC"]},
               {"rows": ["CIIIIIC", "IKKKKKI", "CIIIIIC"]},
               {"rows": ["CC1P2CC", "CCCCCCC", "CCCPCCC"]}],
    "ports": {"energy": {"min": 2, "max": 24}},
    "logic": "mi:substation",
    "parameters": {"capacity": 1000000000, "efficiency": 0.995, "idle_loss": 300000, "high_tier": "uhv", "low_tier": "ehv",
                   "grid": "passive"}})

# ======================== 环境工程（主规格 8.9） ========================
# 污染物表：流体按每 1000 mB、物品按每个计污染点（大气 air、水体 water、土壤 soil）。
# 烟囱把气体排进大气，排污口把液体排进水体（没贴着水就渗进土壤），设施拆除时洒出的也计入；
# 有毒废渣丢在地上自然消失时计入土壤。表里没有的流体按热物性兜底（有害气体大气 50、有害或腐蚀性液体水体 10）。
write("mi/pollutant/core.json", {
    "fluids": {
        "mi:flue_gas": {"air": 100}, "mi:sulfur_dioxide": {"air": 200}, "mi:chlorine": {"air": 300},
        "mi:hot_exhaust": {"air": 20}, "mi:treated_flue_gas": {"air": 10},
        "mi:blast_furnace_gas": {"air": 60}, "mi:coke_oven_gas": {"air": 60}, "mi:refinery_gas": {"air": 40},
        "mi:fuel_gas": {"air": 40}, "mi:natural_gas": {"air": 20}, "mi:ethylene": {"air": 30}, "mi:propylene": {"air": 30},
        "mi:butadiene": {"air": 30}, "mi:hydrogen": {},
        "mi:sulfuric_acid": {"water": 20}, "mi:caustic_soda": {"water": 20}, "mi:cutting_fluid": {"water": 8},
        "mi:crude_oil": {"water": 15}, "mi:naphtha": {"water": 12}, "mi:diesel": {"water": 12}, "mi:fuel_oil": {"water": 15},
        "mi:heavy_oil": {"water": 15}, "mi:light_oil_mix": {"water": 12}, "mi:coal_tar": {"water": 15},
        "mi:titanium_tetrachloride": {"water": 30}, "mi:trichlorosilane": {"water": 30}, "mi:photoresist": {"water": 20},
        "mi:vanadium_electrolyte": {"water": 25}, "mi:flotation_reagent": {"water": 10}, "mi:pine_oil": {"water": 5},
        "mi:brine": {"water": 3}},
    "items": {
        "mi:tailings": {"soil": 3}, "mi:red_mud": {"soil": 8}, "mi:slag": {"soil": 2}, "mi:steel_slag": {"soil": 2},
        "mi:eaf_dust": {"soil": 6}, "mi:sludge": {"soil": 5}, "mi:ash": {"soil": 1}}})

# 烟气洗涤塔：3×3×5 立塔，LV 电。石灰石浆液洗掉烟气里的硫和粉尘：烟气 → 净化烟气 + 石膏。
structure("flue_gas_scrubber", {
    "kind": "fixed", "controller": "mi:flue_gas_scrubber_controller",
    "keys": {"C": "mi:machine_casing", "G": "mi:industrial_glass", "P": port(["item", "fluid", "energy"])},
    "layers": [{"rows": ["CCC", "CCC", "CCC"]},
               {"rows": ["P@P", "C.C", "PPP"]},
               {"rows": ["CGC", "G.G", "CGC"]},
               {"rows": ["CGC", "G.G", "CGC"]},
               {"rows": ["CPC", "CCC", "CCC"]}],
    "ports": {"item": {"min": 2, "max": 3}, "fluid": {"min": 2, "max": 4}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:flue_gas_scrubbing", "tick_interval": 10}})
recipe("flue_gas_scrubbing", "flue_gas", [("mi:limestone", 1)], [("mi:flue_gas", 1000), ("minecraft:water", 200)],
       [("mi:gypsum", 1)], [("mi:treated_flue_gas", 1000, 60)], duration=100, energy=("electric", 4000))
recipe("flue_gas_scrubbing", "sulfur_dioxide", [("mi:limestone", 2)], [("mi:sulfur_dioxide", 1000), ("minecraft:water", 500)],
       [("mi:gypsum", 2)], [("mi:treated_flue_gas", 1000, 60)], duration=100, energy=("electric", 4000))
recipe("flue_gas_scrubbing", "hot_exhaust", [], [("mi:hot_exhaust", 2000), ("minecraft:water", 100)],
       [], [("mi:treated_flue_gas", 2000, 60)], duration=100, energy=("electric", 2000), priority=-1)

# 水处理厂：5×3×3 敞口池，LV 电。中和、絮凝：废液 → 清水 + 石膏 / 污泥。清水可以回用或从排污口排掉。
structure("water_treatment_plant", {
    "kind": "fixed", "controller": "mi:water_treatment_plant_controller",
    "keys": {"C": "mi:machine_casing", "S": "mi:steel_frame", "P": port(["item", "fluid", "energy"])},
    "layers": [{"rows": ["SSSSS", "SSSSS", "SSSSS"]},
               {"rows": ["PP@PP", "C...C", "CPCPC"]},
               {"rows": ["CCCCC", "C...C", "CCCCC"]}],
    "ports": {"item": {"min": 2, "max": 3}, "fluid": {"min": 2, "max": 4}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:water_treatment", "tick_interval": 10}})
recipe("water_treatment", "sulfuric_acid", [("mi:limestone", 1)], [("mi:sulfuric_acid", 500)],
       [("mi:gypsum", 1)], [("minecraft:water", 450, 25)], duration=100, energy=("electric", 2000))
recipe("water_treatment", "caustic_soda", [], [("mi:caustic_soda", 500), ("mi:sulfuric_acid", 100)],
       [("mi:sludge", 1)], [("minecraft:water", 550, 25)], duration=100, energy=("electric", 2000))
recipe("water_treatment", "cutting_fluid", [], [("mi:cutting_fluid", 1000)],
       [("mi:sludge", 1)], [("minecraft:water", 800, 25)], duration=100, energy=("electric", 2000))
for _oil in ("crude_oil", "fuel_oil", "heavy_oil"):
    recipe("water_treatment", _oil, [], [(f"mi:{_oil}", 1000)],
           [("mi:sludge", 2)], [("minecraft:water", 600, 25)], duration=200, energy=("electric", 3000), priority=-1)

# 尾矿库：5×5×2 夯土池，不用电。尾矿、赤泥、污泥倒进去沉淀堆存，回收澄清水。
# 库容 4096 件，满了停下等沉淀固结（每分钟腾出 12 件，约满负荷的一半）；要长期全速就多建几座或走回用路线。
structure("tailings_pond", {
    "kind": "fixed", "controller": "mi:tailings_pond_controller",
    "keys": {"M": "minecraft:packed_mud", "B": "minecraft:mud_bricks", "P": port(["item", "fluid"], "minecraft:mud_bricks")},
    "layers": [{"rows": ["MMMMM", "MMMMM", "MMMMM", "MMMMM", "MMMMM"]},
               {"rows": ["PB@BP", "B...B", "B...B", "B...B", "BBPBB"]}],
    "ports": {"item": {"min": 1, "max": 2}, "fluid": {"min": 1, "max": 2}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:tailings_storage", "tick_interval": 20,
                   "storage_capacity": 4096, "storage_release_per_minute": 12}})
for _waste, _water in (("tailings", 200), ("red_mud", 100), ("sludge", 100), ("eaf_dust", 50), ("ash", 50)):
    recipe("tailings_storage", _waste, [(f"mi:{_waste}", 4)], [], [], [("minecraft:water", _water, 25)], duration=200)

# ======================== 产出回流（难度曲线规格 4.3 / 阶段 3） ========================
# 原则：只新增配方产出原版物品，不删改原版配方；每条都比原版做法省料或给闲置材料找下游。
# 矿渣水泥：炉渣磨细成矿渣粉，和石灰石（或粉煤灰）在砖砌熔炉里烧。现实熟料要 1450 °C，
# 砖砌熔炉最高约 1150 °C，这里按熔炉能到的 1100 °C 起烧（与规格的 1450 °C 有偏差，见 balance.md）
recipe("jaw_crusher", "slag", [("mi:slag", 1)], [], [("mi:slag_powder", 1)], duration=40, energy=("mechanical", 2000))
recipe("brick_furnace", "cement", [("mi:slag_powder", 2), ("mi:limestone", 1)], [], [("mi:cement", 4)], duration=400,
       conditions={"min_temperature": 1100})
recipe("brick_furnace", "cement_fly_ash", [("mi:slag_powder", 2), ("mi:ash", 2)], [], [("mi:cement", 4)], duration=400,
       conditions={"min_temperature": 1100}, priority=-1)
# 托马斯磷肥：转炉钢渣含磷，磨细就是肥料（原版 1 骨头 → 3 骨粉）
recipe("jaw_crusher", "steel_slag", [("mi:steel_slag", 1)], [], [("minecraft:bone_meal", 3)], duration=40,
       energy=("mechanical", 2000))
# 赤泥烧结砖：4 赤泥 + 1 黏土球 → 2 砖块（原版 4 黏土球 → 4 红砖 → 1 砖块）
recipe("brick_furnace", "red_mud_bricks", [("mi:red_mud", 4), ("minecraft:clay_ball", 1)], [], [("minecraft:bricks", 2)],
       duration=200, conditions={"min_temperature": 1000})
# 尾矿制砂：原版沙、沙砾只能挖
recipe("jaw_crusher", "tailings", [("mi:tailings", 1)], [], [("minecraft:sand", 1), ("minecraft:gravel", 1, 0.5)],
       duration=20, energy=("mechanical", 2000))
# 平板玻璃：提纯石英砂 4 → 玻璃 6（原版 1 沙 → 1 玻璃）
recipe("brick_furnace", "glass", [("mi:quartz_sand", 4)], [], [("minecraft:glass", 6)], duration=200,
       conditions={"min_temperature": 1100})
# 聚丙烯：丙烯聚合（同聚乙烯），拉拔成丙纶线
recipe("polymerization", "polypropylene", [("mi:polymerization_catalyst", 1)], [("mi:propylene", 1000)],
       [("mi:polypropylene", 8), ("mi:polymerization_catalyst", 1, 0.9, True)], duration=400, conditions={})
recipe("chemical_reactor", "polypropylene", [("mi:polymerization_catalyst", 1)], [("mi:propylene", 1000)],
       [("mi:polypropylene", 8), ("mi:polymerization_catalyst", 1, 0.9, True)], duration=400, energy=("electric", 16000),
       conditions={"min_pressure": 10, "capabilities": {"mi:stirring": 1, "mi:cooling": 1}})
recipe("drawing", "polypropylene_string", [("mi:polypropylene", 1)], [], [("minecraft:string", 4)], duration=40,
       energy=("mechanical", 2000))
# 火法炼铅：方铅（PbS）焙烧还原，硫进烟气送制酸
recipe("copper_smelter", "lead_smelting", [("mi:galena_concentrate", 2), ("mi:coke", 1)], [],
       [("mi:lead_ingot", 2), ("mi:slag", 1, 1, True)], [("mi:sulfur_dioxide", 500, 300, True)], duration=200, priority=-2)
# 镓回收：镓渣碱浸后电解
recipe("electrolysis", "gallium", [("mi:gallium_slag", 4)], [("mi:caustic_soda", 250)], [("mi:gallium", 1)], [],
       duration=400, energy=("electric", 16000), purity="high")
# 热浸镀锌：钢板浸熔锌（36 mB / 2 板，即 1 锭锌镀 8 板）；反应釜加热时也可以直接投锌锭
recipe("chemical_reactor", "galvanizing", [("mi:steel_plate", 2)], [("mi:molten_zinc", 36, 420)],
       [("mi:galvanized_steel_plate", 2)], duration=100, energy=("electric", 4000))
recipe("chemical_reactor", "galvanizing_ingot", [("mi:steel_plate", 8), ("mi:zinc_ingot", 1)], [],
       [("mi:galvanized_steel_plate", 8)], duration=400, energy=("electric", 8000), conditions={"capabilities": HEAT},
       priority=-1)
# 青铜轴瓦（滑动轴承）可替代滚动轴承装电动机组件
assembly("motor_assembly_bronze_bushing", ("mi:motor_housing", 1),
         [("mi:copper_coil", 2), ("mi:machined_shaft", 1), ("mi:bronze_bushing", 2), ("mi:bolt", 4)], ("mi:motor_assembly", 1))

# ======================== 原版材料进 Core 时代（难度曲线规格 4.4 / 阶段 4） ========================
# 岩棉：玄武岩（加少量石灰石调酸度系数）1500 °C 熔融离心成纤维。T3 高温设施的控制器要岩棉保温层
recipe("electric_arc_furnace", "rock_wool", [("minecraft:basalt", 4), ("mi:limestone", 1)], [], [("mi:rock_wool", 8)],
       duration=400, energy=("electric", 400000))
# 熔融石英坩埚：直拉法必须用石英坩埚，每拉一根硅棒消耗一个
recipe("electric_arc_furnace", "quartz_crucible", [("minecraft:quartz", 4)], [], [("mi:quartz_crucible", 1)],
       duration=400, energy=("electric", 400000))
# 金刚石线锯：钢丝上电镀金刚石粉（镍镀层，硫酸盐镀液）。钻石或工业金刚石破碎成粉
recipe("jaw_crusher", "diamond", [("minecraft:diamond", 1)], [], [("mi:diamond_dust", 4)], duration=80,
       energy=("mechanical", 4000))
recipe("jaw_crusher", "industrial_diamond", [("mi:industrial_diamond", 1)], [], [("mi:diamond_dust", 2)], duration=80,
       energy=("mechanical", 4000))
recipe("electrolysis", "diamond_wire", [("mi:steel_wire", 4), ("mi:diamond_dust", 1)], [("mi:sulfuric_acid", 50)],
       [("mi:diamond_wire", 4)], [], duration=400, energy=("electric", 12000))
# 金键合线：拉拔机把金锭拉成细丝
recipe("drawing", "gold_bonding_wire", [("minecraft:gold_ingot", 1)], [], [("mi:gold_bonding_wire", 4)], duration=80,
       energy=("mechanical", 4000))
# 铂族金属：砷铂矿焙烧熔炼成冰铜（砷进烟气），冰铜加氯气溶解分离出铂、铑、铱，电弧炉熔成锭
recipe("copper_smelter", "sperrylite_smelting", [("mi:sperrylite", 2), ("mi:coke", 1)], [],
       [("mi:pgm_matte", 1), ("mi:slag", 1, 1, True)], [("mi:sulfur_dioxide", 250, 300, True)], duration=300, priority=-2)
recipe("chemical_reactor", "pgm_refining", [("mi:pgm_matte", 1)], [("mi:chlorine", 250)],
       [("mi:platinum_dust", 2), ("mi:rhodium_dust", 1, 0.25, True), ("mi:iridium_dust", 1, 0.1, True)], duration=400,
       energy=("electric", 12000), conditions={"capabilities": HEAT}, purity="high")
for _pgm in ("platinum", "rhodium", "iridium"):
    recipe("electric_arc_furnace", f"{_pgm}_ingot", [(f"mi:{_pgm}_dust", 4)], [], [(f"mi:{_pgm}_ingot", 4)],
           duration=400, energy=("electric", 400000))
# 石墨：焦炭在电弧炉里 2500 °C 以上石墨化（艾奇逊法）
recipe("electric_arc_furnace", "graphite", [("mi:coke", 4)], [], [("mi:graphite", 2)], duration=600,
       energy=("electric", 500000))
# 六面顶压机：六个顶锤同时加压到约 5.5 GPa，电加热到 1500 °C，石墨在铁镍触媒里转成金刚石（现实中国工业金刚石的标准设备）
structure("cubic_press", {
    "kind": "fixed", "controller": "mi:cubic_press_controller",
    "keys": {"C": "mi:machine_casing", "F": "mi:steel_frame", "P": port(["item", "energy"])},
    "layers": [{"rows": ["FCF", "CCC", "FCF"]},
               {"rows": ["P@P", "C.C", "CPC"]},
               {"rows": ["FCF", "CCC", "FCF"]}],
    "ports": {"item": {"min": 2, "max": 2}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:process_machine",
    "parameters": {"process": "mi:hpht_synthesis", "tick_interval": 10,
                   "thermal": {"heat_capacity": 4000, "loss": 20, "target": 1550, "max_heating": 60000,
                               "electric": True, "overheat": 1700}}})
recipe("hpht_synthesis", "industrial_diamond", [("mi:graphite", 1), ("mi:fe_ni_catalyst", 1)], [],
       [("mi:industrial_diamond", 1), ("mi:fe_ni_catalyst", 1, 0.8, True)], duration=600, energy=("electric", 200000),
       conditions={"min_temperature": 1500})

# 大型海水取水口（规格 4.4 海晶，环境工程）：3×3×3，背面 9 块海晶取水格栅泡在海里；
# 每块贴着水源的格栅 500 mB/s 海水，3 J/mB（比海水泵 4 J/mB 省电），只在海洋、海滩群系
structure("seawater_intake", {
    "kind": "fixed", "controller": "mi:seawater_intake_controller",
    "keys": {"C": "mi:machine_casing", "G": "mi:intake_screen", "P": port(["fluid", "energy"])},
    "layers": [{"rows": ["CCC", "CCC", "GGG"]},
               {"rows": ["P@P", "C C", "GGG"]},
               {"rows": ["CCC", "CCC", "GGG"]}],
    "ports": {"fluid": {"min": 1, "max": 2}, "energy": {"min": 1, "max": 2}},
    "logic": "mi:seawater_intake",
    "parameters": {"rate_per_screen": 500, "joules_per_mb": 3}})

# ======================== 虚构材料现实化（规格 4.4 第二张表） ========================
# 合成氨（哈伯法）：压缩空气里的氧和氢烧成水，剩下的氮和氢在铁触媒上合成氨
recipe("chemical_reactor", "ammonia", [("minecraft:iron_ingot", 1)], [("mi:hydrogen", 750), ("mi:compressed_air", 300)],
       [("minecraft:iron_ingot", 1, 0.98, True)], [("mi:ammonia", 400, 40)], duration=200, energy=("electric", 12000),
       conditions={"capabilities": HEAT})
# 远古残骸 = 黑钨矿 / 白钨矿：破碎时照常出 1 个下界合金碎片（原版用途不变），另出 1 份钨矿砂
recipe("jaw_crusher", "ancient_debris", [("minecraft:ancient_debris", 1)], [],
       [("minecraft:netherite_scrap", 1), ("mi:crushed_wolframite", 1)], duration=200, energy=("mechanical", 16000))
recipe("flotation", "wolframite", [("mi:crushed_wolframite", 1)], [("minecraft:water", 250), ("mi:flotation_reagent", 10)],
       [("mi:tungsten_concentrate", 1), ("mi:tailings", 1, 1, True)], WATER_BACK, duration=100,
       energy=[("mechanical", 2500), ("electric", 4000)], conditions={"capabilities": FLOT})
# 碱分解 → 离子交换转铵盐 → 结晶仲钨酸铵（APT）
recipe("chemical_reactor", "ammonium_paratungstate", [("mi:tungsten_concentrate", 1)], [("mi:caustic_soda", 250), ("mi:ammonia", 100)],
       [("mi:ammonium_paratungstate", 1)], [], duration=300, energy=("electric", 12000), conditions={"capabilities": HEAT})
recipe("brick_furnace", "tungsten_oxide", [("mi:ammonium_paratungstate", 1)], [], [("mi:tungsten_oxide", 1)], duration=200,
       conditions={"min_temperature": 700})
# 氢还原：WO3 + 3 H2 → W + 3 H2O
recipe("direct_reduction", "tungsten", [("mi:tungsten_oxide", 1)], [("mi:hydrogen", 750)], [("mi:tungsten_dust", 1)], [],
       duration=200, energy=("electric", 40000), priority=2)
# 碳化：钨粉 + 石墨 1500 °C → 碳化钨；碳化钨 + 镍粘结相烧结成硬质合金（WC-Ni）
recipe("electric_arc_furnace", "tungsten_carbide", [("mi:tungsten_dust", 4), ("mi:graphite", 1)], [],
       [("mi:tungsten_carbide_dust", 4)], duration=400, energy=("electric", 400000), priority=1)
recipe("electric_arc_furnace", "tungsten_ingot", [("mi:tungsten_dust", 4)], [], [("mi:tungsten_ingot", 4)],
       duration=400, energy=("electric", 500000), priority=-1)
recipe("electric_arc_furnace", "carbide_drawing_die", [("mi:tungsten_carbide_dust", 6), ("mi:nickel_dust", 1), ("mi:steel_plate", 1)],
       [], [("mi:carbide_drawing_die", 2)], duration=400, energy=("electric", 400000), priority=2)
recipe("electric_arc_furnace", "carbide_tool", [("mi:tungsten_carbide_dust", 4), ("mi:nickel_dust", 1)], [],
       [("mi:carbide_tool", 2)], duration=400, energy=("electric", 400000), priority=1)
# 烈焰粉 = 高温热电材料（类似硅锗）：压制后在砖窑 900 °C 烧结成热电腿（规格 4.4，T3）
recipe("brick_furnace", "thermoelectric_leg", [("minecraft:blaze_powder", 2), ("mi:copper_plate", 1)], [],
       [("mi:thermoelectric_leg", 4)], duration=200, conditions={"min_temperature": 900})
# 荧石 = 稀土荧光粉：硅衬底氮化镓外延出蓝光芯片，涂荧光粉成白光 LED（芯片在晶圆线做，要洁净度 2）
recipe("wafer_fab", "gan_led_chip", [("mi:silicon_wafer", 1), ("mi:gallium", 1)], [("mi:ammonia", 100), ("mi:hydrogen", 50)],
       [("mi:gan_led_chip", 16)], duration=400, energy=("electric", 8000), conditions={"cleanliness": 2})

# ======================== 逆向工程实验室与研究主题（难度曲线规格 4.5 / 阶段 5） ========================
# 研究的结果是实物「技术资料」，不是隐形解锁：配方照常可见，资料作为不消耗输入放在设施里。
# 实验室 5×3×3：三个必需的分析模块槽（切片、显微、成分分析），屋顶两个可空的洁净过滤单元槽；洁净度 ≥ 2。
structure("reverse_engineering_lab", {
    "kind": "fixed", "controller": "mi:reverse_engineering_lab_controller",
    "keys": {"C": "mi:machine_casing", "G": "mi:industrial_glass", "P": port(["item", "energy"]),
             "1": {"slot": "sectioning"}, "2": {"slot": "microscopy"}, "3": {"slot": "spectrometry"},
             "H": {"slot": "filter"}},
    "slots": {"sectioning": {"modules": ["mi:sectioning_stage"], "required": True},
              "microscopy": {"modules": ["mi:microscopy_station"], "required": True},
              "spectrometry": {"modules": ["mi:spectrometer"], "required": True},
              "filter": {"modules": ["mi:hepa_filter"], "required": False}},
    "layers": [{"rows": ["CCCCC", "CCCCC", "CCCCC"]},
               {"rows": ["PP@PP", "G...G", "C123C"]},
               {"rows": ["CCCCC", "CHCHC", "CCCCC"]}],
    "ports": {"item": {"min": 1, "max": 3}, "energy": {"min": 1, "max": 1}},
    "logic": "mi:research_lab", "parameters": {}})


def dossier(topic):
    """带主题的技术资料（物品堆叠 / 原料两种写法）。"""
    return ({"id": "mi:technical_dossier", "components": {"mi:research_topic": f"mi:{topic}"}},
            {"type": "neoforge:components", "items": "mi:technical_dossier", "components": {"mi:research_topic": f"mi:{topic}"}})


# 课题只列出每套试验料与可用配方。立项、模拟和破坏性验证由实验室处理，不能由普通工艺机代跑。
# 主课题 → (样品、领域、首项产物、每套试验料、省料时每四件少用的一份材料)
RESEARCH = {
    "high_density_cell": ("battery_module", "energy", "high_density_battery_module",
                          {"battery_module": 1, "nickel_plate": 2, "graphite": 2, "advanced_control_board": 1}, "nickel_plate"),
    "igbt_module": ("power_valve", "power", "igbt_valve",
                    {"power_valve": 1, "silicon_wafer": 1, "copper_plate": 1}, "copper_plate"),
    "five_axis_spindle": ("milling_machine", "machining", "five_axis_spindle",
                          {"milling_machine": 1, "bearing": 2, "alloy_steel_gear": 2, "advanced_control_board": 1}, "alloy_steel_gear"),
    "high_speed_processor": ("integrated_circuit", "automation", "high_speed_processor",
                             {"silicon_wafer": 1, "integrated_circuit": 2, "gold_bonding_wire": 2}, "gold_bonding_wire"),
    "high_speed_processor_3": ("integrated_circuit", "automation", "cisc_cpu_3",
                               {"advanced_control_board": 1, "silicon_wafer": 3, "integrated_circuit": 4,
                                "superconducting_wire": 2}, "superconducting_wire")}
# 两种架构共享同级验证，量产成本仍各自独立。
CHIPS = {
    "high_speed_processor": (1200, 30000, RESEARCH["high_speed_processor"][3]),
    "risc_cpu_2": (1000, 28000, {"silicon_wafer": 2, "polysilicon": 2, "integrated_circuit": 1, "gold_bonding_wire": 2}),
    "cisc_cpu_3": (1400, 48000, {"advanced_control_board": 1, "integrated_circuit": 4, "superconducting_wire": 2,
                                 "gold_bonding_wire": 2}),
    "risc_cpu_3": (1400, 44000, {"advanced_control_board": 1, "silicon_wafer": 3, "polysilicon": 4, "superconducting_wire": 2})}


def research_line(base, route, spec):
    sample, field, product, kit, saving = spec
    topic = base + route
    out, ing = dossier(topic)
    products = [product]
    if field == "automation":
        products.append("risc_cpu_3" if base.endswith("_3") else "risc_cpu_2")
    data = {"field": field, "icon": "mi:" + product, "unlocks": ["mi:" + p for p in products],
            "sample": "mi:" + sample, "trial": {"mi:" + k: v for k, v in kit.items()}}
    if route:
        data["requires"] = "mi:" + base
    elif base.endswith("_3"):
        data["requires"] = "mi:high_speed_processor"
    write(f"mi/research/{topic}.json", data)
    assembly(f"dossier_copy_{topic}", ("minecraft:paper", 8),
             [("minecraft:ink_sac", 1), (("mi:advanced_control_board", 1), "soldering"), (None, "testing")],
             (out, 1), keep=[(ing, 1)])

    def materials(parts):
        return [("mi:" + k, n * count - int(count == 4 and k == saving)) for k, n in parts.items()]

    count = 4 if route == "_eco" else 1
    for p in products:
        if p in CHIPS or p == "igbt_valve":
            ticks, watts, parts = CHIPS.get(p, (600, 20000, kit))
            if route == "_fast":
                ticks, watts = ticks * 4 // 5, watts * 5 // 4
            recipe("wafer_fab", p + route, materials(parts) + [(ing, 1, False)], [], [("mi:" + p, count)],
                   duration=ticks * count, energy=("electric", watts), conditions={"cleanliness": 4 if p in CHIPS else 2})
        else:
            first, a, b, board = materials(kit)
            assembly(p + route, first, [a, b, (board, "soldering"), (None, "testing")],
                     ("mi:" + p, count), keep=[(ing, 1)], ticks=64 if route == "_fast" else 80 * count,
                     watts=5000 if route == "_fast" else 4000)


for _topic, _spec in RESEARCH.items():
    for _route in (("", "_eco") if _spec[1] == "automation" else ("", "_eco", "_fast")):
        research_line(_topic, _route, _spec)


# 工业扩产在原有产线之外增加新工艺。低优先级保证按编号选配方的旧机器和 PLC 不会换方。
INDUSTRIAL = {
    "blade_casting": ("metallurgy", "superalloy_turbine_blade", "superalloy_turbine_blade",
                      {"superalloy_ingot": 2, "ceramic_shell": 2, "alumina": 1}),
    "rubber_reactor": ("chemistry", "synthetic_rubber", "synthetic_rubber",
                       {"synthetic_rubber": 2, "polymerization_catalyst": 1, "stainless_steel_plate": 1}),
    "wire_stabilization": ("power", "superconducting_wire", "superconducting_wire",
                           {"superconducting_wire": 2, "copper_wire": 2, "titanium_sponge": 1}),
    "dust_recovery": ("recycling", "eaf_dust", "zinc_dust",
                      {"eaf_dust": 4, "limestone": 1, "zinc_dust": 1}),
}
CABLE = ("wire_stabilization_fast", "rubber_reactor_eco")
COATING = ("blade_casting_eco", "dust_recovery_fast")
HEATING = {"capabilities": {"mi:operation/heating": 1}}


def industrial_line(base, route, spec):
    field, sample, product, kit = spec
    topic = base + route
    out, ing = dossier(topic)
    unlocks = ["mi:" + product]
    if topic in CABLE:
        unlocks.append("mi:superconducting_cable")
    if topic in COATING:
        unlocks.append("mi:galvanized_steel_plate")
    data = {"field": field, "icon": "mi:" + product, "unlocks": unlocks,
            "sample": "mi:" + sample, "trial": {"mi:" + k: v for k, v in kit.items()}}
    if route:
        data["requires"] = "mi:" + base
    write(f"mi/research/{topic}.json", data)
    assembly("dossier_copy_" + topic, ("minecraft:paper", 8),
             [("minecraft:ink_sac", 1), (("mi:advanced_control_board", 1), "soldering"), (None, "testing")],
             (out, 1), keep=[(ing, 1)], priority=-10)

    def batch(machine, inputs, fluids, products, ticks, watts, conditions=None):
        recipe(machine, topic, inputs + [(ing, 1, False)], fluids, products, duration=ticks,
               energy=("electric", watts), conditions=conditions, priority=-10)

    eco = route == "_eco"
    # 每组三个档位依次为标准、省料、提速。原版量产用量不变，省料节约辅料，提速需要更高峰值功率。
    i = ("", "_eco", "_fast").index(route)
    if base == "blade_casting":
        batch("precision_casting", [("mi:ceramic_shell", 1 if eco else 2)],
              [("mi:molten_superalloy", 576, 1350)], [("mi:superalloy_turbine_blade", 4)],
              (720, 800, 560)[i], (22000, 20000, 30000)[i])
    elif base == "rubber_reactor":
        batch("chemical_reactor", [("mi:polymerization_catalyst", 1)],
              [("mi:butadiene", 900 if eco else 1000, {"fluid_tag": "c:butadiene"})],
              [("mi:synthetic_rubber", 12), ("mi:polymerization_catalyst", 1, 0.8, True)],
              (720, 800, 560)[i], (14000, 12000, 18000)[i], {"capabilities": {"mi:stirring": 1, "mi:cooling": 1}})
    elif base == "wire_stabilization":
        batch("electric_arc_furnace", [("mi:titanium_sponge", 8 if eco else 4),
              ({"tag": "c:ingots/tin"}, 4 if eco else 2), ({"tag": "c:ingots/copper"}, 3 if eco else 2)], [],
              [("mi:superconducting_wire", 16 if eco else 8)], (1080, 2400, 840)[i], (650000, 600000, 900000)[i])
    elif base == "dust_recovery":
        batch("chemical_reactor", [("mi:eaf_dust", 8)], [("mi:sulfuric_acid", (450, 350, 500)[i])],
              [("mi:zinc_dust", 4), ("mi:slag", 2, 1, True)], (360, 400, 280)[i], (7000, 6000, 9000)[i], HEATING)
    else:
        raise ValueError(base)


for _topic, _spec in INDUSTRIAL.items():
    for _route in ("", "_eco", "_fast"):
        industrial_line(_topic, _route, _spec)

# 两份专精资料都留在机内，普通电缆与镀锌配方继续可用。
assembly("stabilized_cable", ("mi:superconducting_wire", 5),
         [("mi:insulation", 8), ("mi:synthetic_rubber", 2), (None, "testing")],
         ("mi:superconducting_cable", 8), keep=[(dossier(t)[1], 1) for t in CABLE], priority=-10)
recipe("chemical_reactor", "powder_coating",
       [({"tag": "c:plates/steel"}, 8), ("mi:zinc_dust", 1)] + [(dossier(t)[1], 1, False) for t in COATING],
       [], [("mi:galvanized_steel_plate", 8)], duration=320, energy=("electric", 10000), conditions=HEATING, priority=-10)


# 手写的结构定义（MVP 早期）：只补交直流参数
for _name, _extra in HAND_WRITTEN_CURRENT.items():
    _path = os.path.join(DATA, "mi", "structure", f"{_name}.json")
    with open(_path, encoding="utf-8") as _f:
        _d = json.load(_f)
    _d.setdefault("parameters", {}).update(_extra)
    with open(_path, "w", encoding="utf-8", newline="\n") as _f:
        json.dump(_d, _f, ensure_ascii=False, indent=2)
        _f.write("\n")

# 热网（主规格能源补全）：有热模型的设施，物品端口格也能放热口（0–2 个），缺的热先从热管取
for _fn in sorted(os.listdir(os.path.join(DATA, "mi", "structure"))):
    _path = os.path.join(DATA, "mi", "structure", _fn)
    with open(_path, encoding="utf-8") as _f:
        _d = json.load(_f)
    if "thermal" not in _d.get("parameters", {}):
        continue
    for _k, _v in _d["keys"].items():
        if isinstance(_v, dict) and "port" in _v:
            _types = _v["port"] if isinstance(_v["port"], list) else [_v["port"]]
            if "item" in _types and "heat" not in _types:
                _v["port"] = _types + ["heat"]
    _d.setdefault("ports", {}).setdefault("heat", {"min": 0, "max": 2})
    with open(_path, "w", encoding="utf-8", newline="\n") as _f:
        json.dump(_d, _f, ensure_ascii=False, indent=2)
        _f.write("\n")

if __name__ == "__main__":
    print(f"wrote {len(written)} files")
