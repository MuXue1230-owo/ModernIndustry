"""可达性检查（难度曲线规格 8.1）：从原版可得物品 + MI 矿石掉落出发，逐轮扩展，看哪些产物做不出来。

读：全部合成配方、mi:process 工艺配方、结构定义（控制器、方块、端口、模块槽、热模型燃料）、模块能力、
矿床掉落、物品 / 方块标签。桶装与流体互相换算；淬火回火过的件（mi:heat_treatment = 1）单独算一个节点。

分维度跑四轮（规格 8.1）：
  1 只用主世界原版物品  2 加下界  3 加钻石  4 加末地和下界之星
第 4 轮必须 0 项不可达（死锁检查）；第 1–3 轮按时代检查该轮应可达的控制器，缺了也判失败（都进 CI，失败退出码 1）。
另外列出规格要求「必须不可达」的门槛（第 4 阶段才加门槛，所以现在只报告不判失败；加 --strict 判失败）。

用法（仓库根目录）：python tools/reachability_check.py [--round N] [--strict] [--seed mi:xxx ...]
"""
import argparse
import glob
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "mi-machines", "src", "main", "resources")
DATA = os.path.join(RES, "data")
JAVA = os.path.join(ROOT, "mi-machines", "src", "main", "java", "io", "github", "muxue1230", "mi", "machines")

# ---------------- 原版物品按维度分档 ----------------
# 配方里直接用到的原版物品（和标签）都要在这里归档；漏了就报错，免得新配方悄悄引入下界 / 末地材料。
OVERWORLD = """
anvil blast_furnace bone_meal ink_sac book brick bricks bucket calcite cauldron charcoal chest clay_ball clock coal cobblestone
compass copper_block copper_ingot crafting_table dropper flint furnace glass glass_bottle glass_pane gold_nugget gold_ingot
gravel grindstone heavy_weighted_pressure_plate hopper iron_bars iron_block iron_door iron_ingot iron_nugget iron_trapdoor
lapis_lazuli leather lever minecart mud_bricks packed_mud paper piston redstone redstone_block repeater sand shears smoker
smooth_stone stone_button stick sticky_piston wool raw_copper raw_iron raw_gold water_bucket slime_ball ender_pearl pointed_dripstone
gold_block copper_ore iron_ore
light_gray_concrete_powder white_dye orange_dye magenta_dye light_blue_dye yellow_dye lime_dye pink_dye gray_dye cyan_dye
purple_dye blue_dye brown_dye green_dye red_dye black_dye
logs_that_burn planks logs wool
spyglass sculk_sensor echo_shard prismarine_shard prismarine_crystals
""".split()
NETHER = "quartz comparator ender_eye blaze_rod blaze_powder glowstone_dust netherite_scrap ancient_debris basalt netherite_ingot".split()
DIAMOND = "diamond".split()
END = "nether_star dragon_breath chorus_fruit shulker_shell end_stone".split()
# 下界原版物品在主世界也能经 MI 做出来时，原版配方怎么接着往下走（只列 MI 配方用到的）
VANILLA_RECIPES = {
    "minecraft:comparator": [["minecraft:quartz"], ["minecraft:redstone"]],  # 石英 + 3 红石火把 + 3 石头
}
ROUNDS = {1: OVERWORLD, 2: OVERWORLD + NETHER, 3: OVERWORLD + NETHER + DIAMOND, 4: OVERWORLD + NETHER + DIAMOND + END}
ROUND_NAMES = {1: "只用主世界", 2: "加下界", 3: "加钻石", 4: "加末地和下界之星"}
FREE_FLUIDS = {"minecraft:water"}

# 手册第 3 节的科技时代 → 控制器（第 N 轮必须全部可达）
ERAS = {
    1: ["hand_crusher", "brick_furnace_controller", "coke_oven_controller", "blast_furnace_controller", "hot_stove_controller",
        "small_boiler_controller", "steam_turbine_controller", "substation_controller", "jaw_crusher_controller",
        "flotation_plant_controller", "converter_controller", "electric_arc_furnace_controller", "caster_controller",
        "rolling_stand_controller", "flying_shear_controller", "coiler_controller", "copper_zinc_plant_controller",
        "acid_plant_controller", "electrolysis_plant_controller", "alumina_refinery_controller", "aluminum_smelter_controller",
        "machining_center_controller", "hand_assembly_bench", "assembly_station_controller", "oil_pump_controller",
        "petrochemical_plant_controller", "chemical_reactor_controller", "seawater_intake_controller",
        "steam_engine_controller", "steam_hammer_controller", "mining_rig_controller", "water_wheel", "large_water_wheel"],
    2: ["direct_reduction_furnace_controller", "hv_substation_controller"],
    3: ["crystal_puller_controller", "wafer_fab_controller", "battery_bank_controller"],
    4: ["gas_turbine_controller", "heat_recovery_boiler_controller", "precision_casting_controller", "flow_battery_controller",
        "ehv_substation_controller", "cubic_press_controller", "reverse_engineering_lab_controller"],
}
# 规格 8.1 的反向检查：第 N 轮里这些必须不可达（岩棉、金刚石线锯、铂铑热电偶这三道门槛，CI 用 --strict 检查）
GATES = {1: ["mi:hv_substation_controller"], 2: ["mi:silicon_wafer"], 3: ["mi:precision_casting_controller"]}

# 没有结构 JSON 的工艺：由哪座设施（或方块）做
PROCESS_HOSTS = {
    "mi:copper_smelter": ["copper_zinc_plant"], "mi:distillation": ["petrochemical_plant"],
    "mi:cracking": ["petrochemical_plant"], "mi:polymerization": ["petrochemical_plant"], "mi:oil_pump": ["oil_pump"],
    "mi:seawater_intake": ["seawater_intake"],
}
EXTRA_HOSTS = {"mi:acid_plant": ["copper_zinc_plant"], "mi:electrolysis": ["copper_zinc_plant"]}
LINE_OPS = {"mi:casting": "caster", "mi:groove_rolling": "rolling_stand", "mi:flat_rolling": "rolling_stand",
            "mi:piercing": "rolling_stand", "mi:shearing": "flying_shear", "mi:coiling": "coiler"}
ASSEMBLY_TOOLS = {"mi:fastening": "mi:assembly_robot", "mi:soldering": "mi:soldering_unit", "mi:testing": "mi:test_bench"}
PORT_ITEMS = {"item": ["mi:item_input_port", "mi:item_output_port"], "fluid": ["mi:fluid_input_port", "mi:fluid_output_port"],
              "energy": ["mi:lv_energy_port", "mi:mv_energy_port", "mi:hv_energy_port"], "shaft": ["mi:shaft_port", "mi:shaft_output_port"],
              "heat": ["mi:heat_port"], "link": ["mi:link_input_port", "mi:link_output_port"],
              "maintenance": ["mi:maintenance_port"]}
# 不走配方的流体来源：方块 / 设施直接产
FLUID_SOURCES = {"mi:compressed_air": ("item", "mi:air_blower", "ELECTRIC"), "mi:seawater": ("item", "mi:seawater_pump", "ELECTRIC"),
                 "mi:hot_exhaust": ("structure", "gas_turbine", None)}


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def norm(x):
    return x if ":" in x else "mi:" + x


# ---------------- 读数据 ----------------
def read_tags(kind):
    tags = {}
    for path in glob.glob(os.path.join(ROOT, "mi-*", "src", "main", "resources", "data", "*", "tags", kind, "**", "*.json"), recursive=True):
        rel = os.path.relpath(path, os.path.join(os.path.dirname(path).split(os.sep + "tags" + os.sep)[0], "tags", kind))
        ns = path.split(os.sep + "data" + os.sep)[1].split(os.sep)[0]
        name = f"{ns}:{rel[:-5].replace(os.sep, '/')}"
        vals = []
        for v in load(path).get("values", []):
            vals.append(v["id"] if isinstance(v, dict) else v)
        tags.setdefault(name, []).extend(vals)
    return tags


ITEM_TAGS = read_tags("item")
BLOCK_TAGS = read_tags("block")


def expand(tag, tags, seen=None):
    seen = seen or set()
    if tag in seen:
        return set()
    seen.add(tag)
    out = set()
    for v in tags.get(tag, []):
        if v.startswith("#"):
            out |= expand(v[1:], tags, seen)
        else:
            out.add(v)
    return out


def vanilla_ok(item, allowed):
    """原版物品 / 标签是否在本轮可得。未归档的原版物品返回 None。"""
    name = item.split(":", 1)[1]
    if name in allowed:
        return True
    for r in ROUNDS[4]:
        if r == name:
            return False
    return None


UNCLASSIFIED = set()


def ingredient_options(ing):
    """原料 → 可选节点列表（任一可得即可）。"""
    if isinstance(ing, list):
        out = []
        for i in ing:
            out += ingredient_options(i)
        return out
    if ing.get("type") == "neoforge:compound":
        return ingredient_options(ing.get("children", ing.get("ingredients", [])))
    if ing.get("type") == "neoforge:components":
        topic = ing.get("components", {}).get("mi:research_topic")
        if topic and ing.get("items") == "mi:technical_dossier":
            return ["study:" + topic, "mi:technical_dossier@" + topic]
        items = ing["items"]
        ids = expand(items[1:], ITEM_TAGS) if isinstance(items, str) and items.startswith("#") else (
            [items] if isinstance(items, str) else items)
        suffix = "@ht" if ing.get("components", {}).get("mi:heat_treatment") == 1 else ""
        return [i + suffix for i in ids]
    if "item" in ing:
        return [ing["item"]]
    if "tag" in ing:
        t = ing["tag"]
        if t.startswith("minecraft:"):
            return ["#" + t]
        members = [m for m in expand(t, ITEM_TAGS) if m.startswith(("mi:", "minecraft:"))] + common_tag_guess(t)
        return members or ["#" + t]
    return []


FORMS = {"ingots": "{m}_ingot", "plates": "{m}_plate", "rods": "{m}_rod", "nuggets": "{m}_nugget", "dusts": "{m}_dust",
         "gems": "{m}", "wires": "{m}_wire", "gears": "{m}_gear", "storage_blocks": "{m}_block", "raw_materials": "raw_{m}",
         "ores": "{m}_ore"}


def common_tag_guess(tag):
    """c:ingots/iron 这类公共标签由 NeoForge / 原版提供，仓库里没有文件：按命名规律猜成员。"""
    if not tag.startswith("c:") or "/" not in tag:
        return []
    form, mat = tag[2:].split("/", 1)
    if form not in FORMS:
        return []
    name = FORMS[form].format(m=mat)
    vanilla = ["minecraft:" + name] if name in ROUNDS[4] else []
    return vanilla + ["mi:" + name]


class Recipe:
    def __init__(self, rid, inputs, outputs, needs):
        self.id, self.inputs, self.outputs, self.needs = rid, inputs, outputs, needs


def read_recipes():
    recipes = []
    for path in glob.glob(os.path.join(DATA, "mi", "recipe", "**", "*.json"), recursive=True):
        d = load(path)
        if "neoforge:conditions" in d:
            continue  # 兼容配方（要装别的模组才加载）
        rid = "mi:" + os.path.relpath(path, os.path.join(DATA, "mi", "recipe"))[:-5].replace(os.sep, "/")
        t = d.get("type")
        # ServiceAssembly extends ShapedRecipe. Base assembly works without MI-P.
        # Conditional alternate patterns are excluded by the mod-loaded check above.
        if t in ("minecraft:crafting_shaped", "mi:service_assembly"):
            used = set("".join(d["pattern"])) - {" "}
            inputs = [ingredient_options(d["key"][k]) for k in sorted(used)]
            recipes.append(Recipe(rid, inputs, [d["result"]["id"]], []))
        elif t == "minecraft:crafting_shapeless":
            recipes.append(Recipe(rid, [ingredient_options(i) for i in d["ingredients"]], [d["result"]["id"]], []))
        elif t in ("minecraft:smelting", "minecraft:blasting"):
            recipes.append(Recipe(rid, [ingredient_options(d["ingredient"])], [d["result"]["id"]], [("furnace",)]))
        elif t == "mi:process":
            inputs = [ingredient_options(i["ingredient"]) for i in d.get("item_inputs", [])]
            inputs += [["fluid:" + f["fluid"]] for f in d.get("fluid_inputs", [])]
            outs = []
            for o in d.get("item_outputs", []):
                r = o["result"]
                components = r.get("components", {})
                suffix = "@ht" if components.get("mi:heat_treatment") == 1 else ""
                if "mi:research_topic" in components:
                    suffix = "@" + components["mi:research_topic"]
                outs.append(r["id"] + suffix)
            outs += ["fluid:" + f["fluid"] for f in d.get("fluid_outputs", [])]
            needs = [("process", d["process"], d)]
            recipes.append(Recipe(rid, inputs, outs, needs))
    # 一次性的手动验证给出原件。只有生产线复印的副本计入可自动生产的物品。
    for path in sorted(glob.glob(os.path.join(DATA, "mi", "mi", "research", "*.json"))):
        d = load(path)
        if "trial" not in d:
            continue
        topic = "mi:" + os.path.splitext(os.path.basename(path))[0]
        inputs = [[i] for i in d["trial"]]
        inputs += [["study:" + d["requires"]]] if "requires" in d else [["minecraft:nether_star"], [d["sample"]]]
        recipes.append(Recipe("mi:study/" + topic[3:], inputs, ["study:" + topic], [("lab",)]))
    for out, inputs in VANILLA_RECIPES.items():
        recipes.append(Recipe("vanilla:" + out.split(":")[1], inputs, [out], []))
    recipes += alloy_charge_recipes()
    return recipes


MATERIAL_DATA = os.path.join(ROOT, "mi-material", "src", "main", "resources", "data", "mi", "mi")


def material_item(material, form):
    """材料某形态的物品 id：existing_items 映射优先（铜锭 = 原版铜锭）。"""
    name = material.split(":")[1]
    p = os.path.join(MATERIAL_DATA, "material", name + ".json")
    if os.path.exists(p):
        existing = load(p).get("existing_items", {})
        if "mi:" + form in existing:
            return existing["mi:" + form]
    return f"mi:{name}_{form}"


def charge_counts(components, n):
    """一炉 n 件里每种成分取几件能落在区间内（找第一组）。"""
    def rec(i, left):
        if i == len(components) - 1:
            c = components[i]
            return [[left]] if c["min"] - 1e-9 <= left / n <= c["max"] + 1e-9 else []
        out = []
        for k in range(left + 1):
            c = components[i]
            if c["min"] - 1e-9 <= k / n <= c["max"] + 1e-9:
                out += [[k] + rest for rest in rec(i + 1, left - k)]
        return out
    found = rec(0, n)
    return found[0] if found else None


def alloy_charge_recipes():
    """按配比投料（规格 2.5）：结构参数 alloy_charge 的熔炉，每种合金按一组合格配比当作一条配方。"""
    out = []
    alloys = {os.path.basename(p)[:-5]: load(p) for p in glob.glob(os.path.join(MATERIAL_DATA, "alloy", "*.json"))}
    for name, s in sorted(read_structures().items()):
        params = s.get("parameters", {})
        ch = params.get("alloy_charge")
        if not ch:
            continue
        n = ch.get("items", 9)
        for aname, a in sorted(alloys.items()):
            counts = charge_counts(a["components"], n)
            if not counts:
                continue
            res = a["result"].split(":")[1]
            item_inputs = [{"ingredient": {"item": material_item(c["material"], "ingot")}, "count": k}
                           for c, k in zip(a["components"], counts) if k > 0]
            d = {"type": "mi:process", "process": params["process"], "item_inputs": item_inputs,
                 "duration": ch.get("duration", 400), "energy": ch.get("energy")}
            if ch.get("output", "molten") == "ingot":
                d["item_outputs"] = [{"result": {"id": material_item(a["result"], "ingot"), "count": n}}]
                outs = [material_item(a["result"], "ingot")]
            else:
                d["fluid_outputs"] = [{"fluid": f"mi:molten_{res}", "amount": 144 * n}]
                outs = ["fluid:mi:molten_" + res]
            if not d["energy"]:
                del d["energy"]
            inputs = [ingredient_options(i["ingredient"]) for i in item_inputs]
            out.append(Recipe(f"mi:alloy_charge/{name}/{aname}", inputs, outs, [("process", params["process"], d)]))
    return out


def read_modules():
    """模块方块 → 能力 id（从 MiBlocks.java 读）。"""
    src = open(os.path.join(JAVA, "MiBlocks.java"), encoding="utf-8").read()
    caps = {"STIRRING": "mi:stirring", "COOLING": "mi:cooling", "FLOTATION": "mi:separation/flotation",
            "MAGNETIC": "mi:separation/magnetic", "EDDY_CURRENT": "mi:separation/eddy_current", "CLEANLINESS": "mi:cleanliness",
            "BREAKER": "mi:breaker", "METER": "mi:meter",
            "SECTIONING": "mi:analysis/sectioning", "MICROSCOPY": "mi:analysis/microscopy", "SPECTROMETRY": "mi:analysis/spectrometry"}
    out = {}
    # module("x", Map.of(...)) 和带动画的 animated("x", Map.of(...), rpm)
    for name, body in re.findall(r'(?:module|animated)\("([a-z_0-9]+)",\s*Map\.of\(([^;]+?)\)(?:,\s*[0-9.f]+)?\);', src):
        m = re.search(r'catalyst\([^"]*"([a-z_0-9]+)"\)', body)
        if m:
            out.setdefault("mi:catalyst/" + m.group(1), []).append("mi:" + name)
            continue
        for sym, cid in caps.items():
            if re.search(r'\b' + sym + r'\b', body):
                out.setdefault(cid, []).append("mi:" + name)
    # operation("x", "op") 和带动画的 animated("x", op("op"), rpm)
    for name, op in re.findall(r'(?:operation|animated)\("([a-z_0-9]+)",\s*(?:op\()?"([a-z_0-9]+)"\)', src):
        out.setdefault("mi:operation/" + op, []).append("mi:" + name)
    return out


MODULES = read_modules()


def read_structures():
    out = {}
    for path in glob.glob(os.path.join(DATA, "mi", "mi", "structure", "*.json")):
        out[os.path.basename(path)[:-5]] = load(path)
    return out


STRUCTURES = read_structures()


def ore_tiers():
    """方块 → 挖掘等级（stone / iron / diamond），读原版 needs_*_tool 标签；高等级优先。"""
    tier = {}
    for t in ("stone", "iron", "diamond"):
        p = os.path.join(DATA, "minecraft", "tags", "block", f"needs_{t}_tool.json")
        if os.path.exists(p):
            for v in load(p)["values"]:
                if isinstance(v, str) and v.startswith("mi:"):
                    tier[v[3:]] = t
    return tier


def ore_drops(rnd=4):
    """第 rnd 轮能挖到的矿物：下界矿床从第 2 轮、要钻石镐的矿从第 3 轮、末地矿床第 4 轮才算（规格 4.6）。"""
    src = open(os.path.join(JAVA, "world", "OreDeposits.java"), encoding="utf-8").read()
    tiers = ore_tiers()
    blocks = set()
    for stmt in src.split(";"):
        if "new Type(" not in stmt:
            continue
        if ("Host.NETHER" in stmt and rnd < 2) or ("Host.END" in stmt and rnd < 4):
            continue
        for b in re.findall(r'MiBlocks\.([A-Z_0-9]+)', stmt):
            b = b.lower()
            if tiers.get(b) == "diamond" and rnd < 3:
                continue
            blocks.add(b)
    items = set()
    for b in blocks:
        p = os.path.join(DATA, "mi", "loot_table", "blocks", b + ".json")
        if not os.path.exists(p):
            continue
        items |= set(re.findall(r'"name":\s*"([a-z_0-9]+:[a-z_0-9/]+)"', open(p, encoding="utf-8").read()))
    return items


# ---------------- 推演 ----------------
class World:
    def __init__(self, rnd, seeds=()):
        self.allowed = set(ROUNDS[rnd])
        self.have = set(ore_drops(rnd)) | {"fluid:" + f for f in FREE_FLUIDS} | set(seeds)
        self.why = {}
        self.buckets = True  # 桶 ↔ 流体互换（玩家手动装桶倒桶）；可自动化检查里关掉

    def ok(self, node):
        if node in self.have:
            return True
        if node.startswith("#minecraft:") or node.startswith("minecraft:"):
            v = vanilla_ok(node.lstrip("#"), self.allowed)
            if v is None:
                UNCLASSIFIED.add(node)
                return False
            return v
        if node.startswith("#"):
            return False
        return False

    def any_ok(self, opts):
        return any(self.ok(o) for o in opts)

    # 能量与设施
    def electric(self):
        return self.built("steam_turbine") and self.ok("fluid:mi:low_pressure_steam")

    def mechanical(self):
        # 电动机；电力之前：水车（贴着流水）、小型蒸汽机（吃低压蒸汽）
        return (self.electric() or self.ok("mi:electric_motor") and self.electric() or self.ok("mi:water_wheel")
                or self.built("steam_engine") and self.ok("fluid:mi:low_pressure_steam"))

    def matcher_ok(self, m, slots):
        if isinstance(m, str):
            if m in ("air", "*"):
                return True
            if m.startswith("#"):
                return any(self.ok(b) for b in expand(m[1:], BLOCK_TAGS))
            return self.ok(m)
        if "any_of" in m:
            return any(self.matcher_ok(x, slots) for x in m["any_of"])
        if "port" in m:
            return ("else" not in m) or self.matcher_ok(m["else"], slots) or any(
                self.any_ok(PORT_ITEMS.get(p, [])) for p in m["port"])
        if "slot" in m:
            s = slots.get(m["slot"], {})
            return not s.get("required") or any(self.ok(x) for x in s.get("modules", []))
        if "block" in m:
            return self.ok(m["block"])
        if "tag" in m:
            return any(self.ok(b) for b in expand(m["tag"], BLOCK_TAGS))
        return True

    def built(self, name, need=None):
        s = STRUCTURES[name]
        if not self.ok(s["controller"]):
            return False
        slots = s.get("slots", {})
        for k, m in s.get("keys", {}).items():
            if not self.matcher_ok(m, slots):
                return False
        for ptype, r in s.get("ports", {}).items():
            if r.get("min", 0) > 0 and not self.any_ok(PORT_ITEMS.get(ptype, [])):
                return False
        th = s.get("parameters", {}).get("thermal")
        if th:
            if th.get("electric"):
                pass  # 电在下面查
            elif th.get("fuels") or th.get("fluid_fuels"):
                if not (any(self.ok(f) for f in th.get("fuels", {})) or any(self.ok("fluid:" + f) for f in th.get("fluid_fuels", {}))):
                    return False
        ports = s.get("ports", {})
        if name not in ("steam_turbine", "steam_engine"):
            if (ports.get("energy", {}).get("min", 0) > 0 or (th or {}).get("electric")) and not self.electric():
                return False
            if ports.get("shaft", {}).get("min", 0) > 0 and not self.mechanical():
                return False
        return True

    def caps_ok(self, d):
        c = d.get("conditions", {})
        for cap in c.get("capabilities", {}):
            if cap == "mi:segments":
                continue
            if not any(self.ok(m) for m in MODULES.get(cap, [])):
                return False
        if c.get("cleanliness") and not any(self.ok(m) for m in MODULES.get("mi:cleanliness", [])):
            return False
        return True

    def lab_ready(self):
        return (self.electric() and self.built("reverse_engineering_lab")
                and self.ok("mi:hepa_filter") and STRUCTURES["reverse_engineering_lab"]["logic"] == "mi:research_lab")

    def process_ok(self, proc, d):
        e = d.get("energy")
        es = e if isinstance(e, list) else ([e] if e else [])
        for x in es:
            if x["medium"] == "mi:electric" and not self.electric():
                return False
            if x["medium"] == "mi:mechanical" and not self.mechanical():
                return False
        if not self.caps_ok(d):
            return False
        if proc == "mi:hand_crusher":
            return self.ok("mi:hand_crusher")
        if proc == "mi:assembly":
            ops = {o["operation"] for o in d.get("operations", [])}
            if ops <= {"mi:fastening"} and self.ok("mi:hand_assembly_bench"):
                return True
            return self.built("assembly_station") and all(self.ok(ASSEMBLY_TOOLS[o]) for o in ops)
        if proc == "mi:rolling_line":
            return all(self.built(LINE_OPS[o["operation"]]) for o in d.get("operations", []))
        if proc == "mi:machining_center":
            if not self.built("machining_center"):
                return False
            ops = {o["operation"] for o in d.get("operations", [])}
            return all(any(self.ok(m) for m in MODULES.get("mi:operation/" + o.split(":")[1], [])) for o in ops)
        hosts = [n for n, s in STRUCTURES.items() if s.get("parameters", {}).get("process") == proc]
        hosts += PROCESS_HOSTS.get(proc, []) + EXTRA_HOSTS.get(proc, [])
        return any(self.built(h) for h in hosts)

    def run(self, recipes):
        changed = True
        while changed:
            changed = False
            for f, (kind, x, power) in FLUID_SOURCES.items():
                node = "fluid:" + f
                if node in self.have:
                    continue
                ok = self.ok(x) if kind == "item" else self.built(x)
                if ok and (power is None or self.electric()):
                    self.have.add(node)
                    changed = True
            # 桶 ↔ 流体
            for node in list(self.have):
                if not self.buckets and (node.startswith("fluid:") or node.endswith("_bucket")):
                    pass
                elif node.startswith("fluid:"):
                    fid = node[6:]
                    b = fid + "_bucket" if fid != "minecraft:water" else "minecraft:water_bucket"
                    if self.ok("minecraft:bucket") and b not in self.have:
                        self.have.add(b)
                        changed = True
                elif node.endswith("_bucket") and "fluid:" + node[:-7] not in self.have:
                    self.have.add("fluid:" + node[:-7])
                    changed = True
                if node.endswith("@ht") and node[:-3] not in self.have:
                    self.have.add(node[:-3])
                    changed = True
            for r in recipes:
                if all(o in self.have for o in r.outputs):
                    continue
                if not all(self.any_ok(opts) for opts in r.inputs):
                    continue
                ok = True
                for n in r.needs:
                    if n[0] == "furnace":
                        ok = self.ok("minecraft:furnace")
                    elif n[0] == "lab":
                        ok = self.lab_ready()
                    elif n[0] == "process":
                        ok = self.process_ok(n[1], n[2])
                    if not ok:
                        break
                if not ok:
                    continue
                for o in r.outputs:
                    if o not in self.have:
                        self.have.add(o)
                        self.why[o] = r.id
                        changed = True
        return self

    def first_missing(self, target, recipes):
        """为什么做不出：列第一个能做它的配方缺的东西。"""
        reasons = []
        for r in recipes:
            if target not in r.outputs:
                continue
            miss = [" / ".join(o) for o in r.inputs if not self.any_ok(o)]
            for n in r.needs:
                if n[0] == "process" and not self.process_ok(n[1], n[2]):
                    miss.append(f"设施（{n[1]}）")
                if n[0] == "lab" and not self.lab_ready():
                    miss.append("洁净逆向工程实验室")
                if n[0] == "furnace" and not self.ok("minecraft:furnace"):
                    miss.append("熔炉")
            reasons.append(f"{r.id}: 缺 {', '.join(miss) or '?'}")
        return reasons[:2] or ["没有配方产出它"]


def products(recipes):
    out = set()
    for r in recipes:
        for o in r.outputs:
            if o.startswith(("mi:", "fluid:mi:")):
                out.add(o)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--round", type=int, default=0, help="只跑这一轮（1–4）")
    ap.add_argument("--strict", action="store_true", help="门槛检查也判失败（CI 用）")
    ap.add_argument("--seed", nargs="*", default=[], help="假设这些物品已有（排查死锁用）")
    args = ap.parse_args()
    recipes = read_recipes()
    targets = products(recipes)
    failed = False
    for rnd in ([args.round] if args.round else [1, 2, 3, 4]):
        w = World(rnd, args.seed).run(recipes)
        print(f"== 第 {rnd} 轮（{ROUND_NAMES[rnd]}）：可达 {len(w.have & targets)} / {len(targets)} 项 MI 产物")
        if rnd == 4:
            miss = sorted(targets - w.have)
            print(f"   不可达 {len(miss)} 项" + ("" if miss else "，通过"))
            for t in miss:
                print(f"   ✗ {t}  ←  {'; '.join(w.first_missing(t, recipes))}")
            failed |= bool(miss)
        else:
            eras = [c for e in range(1, rnd + 1) for c in ERAS[e]]
            miss = [c for c in eras if "mi:" + c not in w.have]
            print(f"   本轮应可达的控制器缺 {len(miss)} 个" + ("" if miss else "，通过"))
            for c in miss:
                print(f"   ✗ mi:{c}  ←  {'; '.join(w.first_missing('mi:' + c, recipes))}")
            leaked = [g for g in GATES.get(rnd, []) if g in w.have]
            for g in leaked:
                print(f"   门槛没生效：{g} 本轮可达")
            failed |= bool(miss) or (args.strict and bool(leaked))
    if UNCLASSIFIED:
        print("\n未归档的原版物品（在脚本 OVERWORLD / NETHER / DIAMOND / END 里归档）：" + " ".join(sorted(UNCLASSIFIED)))
        failed = True
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
