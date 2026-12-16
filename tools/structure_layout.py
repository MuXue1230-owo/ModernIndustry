"""把结构定义（data/mi/mi/structure/*.json）摆成一份示例方块布局，给 Ponder 搭建演示和帕秋莉 3D 页共用。

坐标：x = 行内字符序号，y = 层（0 是最底层），z = 行序号（0 是正面，控制器所在的一面，朝北）。
模块化结构按「头部 + 最少段数的中间段 + 尾部」沿 z 往后排。
端口位（{"port": …, "else": 外壳}）摆成外壳，另外记下位置；模块槽摆它允许的第一种模块。
"""
import json
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "mi-machines", "src", "main", "resources")
STRUCTURES = os.path.join(RES, "data", "mi", "mi", "structure")
ZH = json.load(open(os.path.join(RES, "assets", "mi", "lang", "zh_cn.json"), encoding="utf-8"))
EN = json.load(open(os.path.join(RES, "assets", "mi", "lang", "en_us.json"), encoding="utf-8"))

# 可搭建的设施（与 gen_manual.ORDER 同序）
FACILITIES = ["brick_furnace", "coke_oven", "blast_furnace", "hot_stove", "converter", "electric_arc_furnace",
              "jaw_crusher", "flotation_plant", "copper_zinc_plant", "acid_plant", "electrolysis_plant",
              "alumina_refinery", "aluminum_smelter", "caster", "rolling_stand", "flying_shear", "coiler",
              "machining_center", "assembly_station", "small_boiler", "large_boiler", "steam_turbine", "substation",
              "fluid_tank", "oil_pump", "petrochemical_plant", "chemical_reactor", "direct_reduction_furnace",
              "hv_substation", "crystal_puller", "wafer_fab", "battery_bank", "gas_turbine", "heat_recovery_boiler",
              "precision_casting", "flow_battery", "ehv_substation", "uhv_substation",
              "rectifier_station", "inverter_station", "grid_forming_inverter", "dcdc_converter", "hvdc_converter_station",
              "heat_treatment_furnace", "forge_press", "drawing_bench",
              "flue_gas_scrubber", "water_treatment_plant", "tailings_pond", "cubic_press", "seawater_intake", "reverse_engineering_lab",
              "steam_engine", "steam_hammer", "mining_rig"]

PORT_NAMES = {"item": ("Item", "物品"), "fluid": ("Fluid", "流体"), "energy": ("Energy", "能源"),
              "shaft": ("Shaft", "机械轴"), "link": ("Line link", "产线连接"), "data": ("Data", "数据"),
              "heat": ("Heat", "热量"), "maintenance": ("Maintenance", "维护")}


def load(name):
    return json.load(open(os.path.join(STRUCTURES, name + ".json"), encoding="utf-8"))


def names(name):
    """(英文名, 中文名)：控制器名去掉「控制器」。"""
    key = f"block.mi.{name}_controller"
    en = EN.get(key, name).removesuffix(" Controller")
    zh = ZH.get(key, name).removesuffix("控制器")
    return en, zh


def expand(layers):
    """层数组 → y → 行（z）→ 字符（x），按 repeat 展开（与 StructureDefinitionParser.grid 一致）。
    每层可以是 {"rows": [...], "repeat": n}，也可以直接是行数组。"""
    out = []
    for layer in layers:
        if isinstance(layer, dict):
            out += [layer["rows"]] * int(layer.get("repeat", 1))
        else:
            out.append(layer)
    return out


def size(d):
    """展开后的 (宽 x, 深 z, 高 y)：固定结构是整体，模块化结构是头部。"""
    layers = expand(d["layers"] if d["kind"] == "fixed" else d["head"])
    return len(layers[0][0]), len(layers[0]), len(layers)


def _parts(d):
    """返回 [(层列表, 段名或 None)]，每个层列表是 y → 行（z）→ 字符（x），repeat 已展开。"""
    if d["kind"] == "fixed":
        return [(expand(d["layers"]), None)]
    out = [(expand(d["head"]), None)]
    for seg in d["segments"]:
        for _ in range(max(1, seg.get("min", 1))):
            out.append((expand(seg["layers"]), seg.get("name", "section")))
    out.append((expand(d["tail"]), None))
    return out


def layout(name):
    """返回 dict：size (x, y, z)、blocks {(x,y,z): (方块, 属性)}、controller、ports [(x,y,z)]、slots [(x,y,z)]、
    segments [(z0, z1)]（重复段占的 z 范围）、info（结构 JSON）。"""
    d = load(name)
    keys = d.get("keys", {})
    slots = d.get("slots", {})
    blocks, ports, slot_pos, segs = {}, [], [], []
    controller = None
    z0 = 0
    height = width = 0
    for layers, seg in _parts(d):
        depth = len(layers[0])
        height = max(height, len(layers))
        for y, rows in enumerate(layers):
            for z, row in enumerate(rows):
                width = max(width, len(row))
                for x, c in enumerate(row):
                    pos = (x, y, z0 + z)
                    if c == ".":
                        continue
                    if c == "@":
                        blocks[pos] = (d["controller"], {"facing": "north"})
                        controller = pos
                        continue
                    k = keys.get(c)
                    if k is None:
                        continue
                    if isinstance(k, str):
                        if k.startswith("#"):
                            continue
                        blocks[pos] = (k, {})
                    elif "port" in k:
                        blocks[pos] = (k["else"], {})
                        ports.append(pos)
                    elif "slot" in k:
                        mods = slots.get(k["slot"], {}).get("modules", [])
                        if mods:
                            blocks[pos] = (mods[0], {})
                        slot_pos.append(pos)
                    elif "any_of" in k:
                        blocks[pos] = (k["any_of"][0], {})
        if seg:
            segs.append((z0, z0 + depth - 1))
        z0 += depth
    return {"size": (width, height, z0), "blocks": blocks, "controller": controller, "ports": ports,
            "slots": slot_pos, "segments": segs, "info": d}


def port_summary(d):
    """(英文, 中文)：例如 Item 2–3, Fluid 1–2。"""
    en, zh = [], []
    for t, spec in d.get("ports", {}).items():
        lo, hi = spec.get("min", 0), spec.get("max", spec.get("min", 0))
        rng = f"{lo}–{hi}" if hi != lo else f"{lo}"
        e, z = PORT_NAMES.get(t, (t, t))
        en.append(f"{e} {rng}")
        zh.append(f"{z} {rng}")
    return ", ".join(en), "、".join(zh)


def block_name(rid):
    """(英文, 中文) 方块名。"""
    ns, path = rid.split(":", 1)
    if ns == "minecraft":
        return path.replace("_", " ").title(), path
    for k in (f"block.mi.{path}", f"item.mi.{path}"):
        if k in ZH:
            return EN.get(k, path), ZH[k]
    return path, path
