"""从结构与配方数据生成手册的参考部分（docs/manual-reference.md）：每座设施的尺寸、端口、模块槽和全部配方。

用法（仓库根目录）：  PYTHONIOENCODING=utf-8 python tools/gen_manual.py
手册正文在 docs/manual.md（手写），这份参考表随数据重新生成，数值以它为准。
"""
import json
import os
import sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import structure_layout as SL  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "mi-machines", "src", "main", "resources")
DATA = os.path.join(RES, "data", "mi")

ORDER = ["brick_furnace", "coke_oven", "blast_furnace", "hot_stove", "converter", "electric_arc_furnace",
         "jaw_crusher", "flotation_plant", "copper_zinc_plant", "acid_plant", "electrolysis_plant", "alumina_refinery",
         "aluminum_smelter", "caster", "rolling_stand", "flying_shear", "coiler", "machining_center", "assembly_station",
         "small_boiler", "large_boiler", "steam_turbine", "substation", "fluid_tank",
         "oil_pump", "petrochemical_plant", "chemical_reactor", "direct_reduction_furnace", "hv_substation",
         "crystal_puller", "wafer_fab", "battery_bank",
         "gas_turbine", "heat_recovery_boiler", "precision_casting", "flow_battery", "ehv_substation", "uhv_substation",
              "rectifier_station", "inverter_station", "grid_forming_inverter", "dcdc_converter", "hvdc_converter_station",
              "heat_treatment_furnace", "forge_press", "drawing_bench",
              "flue_gas_scrubber", "water_treatment_plant", "tailings_pond", "cubic_press", "seawater_intake", "reverse_engineering_lab",
              "steam_engine", "steam_hammer", "mining_rig"]


def load_lang(code):
    lang = json.load(open(os.path.join(RES, "assets", "mi", "lang", code + ".json"), encoding="utf-8"))
    p = os.path.join(ROOT, "mi-material", "src", "main", "resources", "assets", "mi", "lang", code + ".json")
    mat = json.load(open(p, encoding="utf-8")) if os.path.exists(p) else {}
    return lang, mat


VANILLA_ZH = {"coal": "煤炭", "charcoal": "木炭", "raw_iron": "粗铁", "raw_copper": "粗铜", "iron_ingot": "铁锭",
              "copper_ingot": "铜锭", "gravel": "沙砾", "sand": "沙子", "cobblestone": "圆石", "water": "水",
              "lava": "熔岩", "iron_ore": "铁矿石", "copper_ore": "铜矿石", "limestone": "石灰岩",
              "paper": "纸", "nether_star": "下界之星", "ink_sac": "墨囊", "quartz": "下界石英", "string": "线",
              "netherite_scrap": "下界合金碎片", "minecart": "矿车", "iron_bars": "铁栏杆", "hopper": "漏斗",
              "gold_ingot": "金锭", "glass": "玻璃", "diamond": "钻石", "clay_ball": "黏土球", "cauldron": "炼药锅",
              "bucket": "桶", "bricks": "砖块", "bone_meal": "骨粉", "blaze_powder": "烈焰粉", "basalt": "玄武岩",
              "ancient_debris": "远古残骸"}
VANILLA_EN = {"quartz": "Nether Quartz", "clay_ball": "Clay Ball", "bricks": "Bricks"}
# 物品标签（任一符合的物品都行）：读成玩家认得的名字，不把 #c:ingots/copper 这种原始 ID 漏进手册
TAG_FORM = {"ingots": "ingot", "plates": "plate", "rods": "rod", "wires": "wire", "dusts": "dust", "gears": "gear"}
TAG_NAMES = {"minecraft:logs_that_burn": ("可燃原木", "Logs (burnable)"), "c:dusts/diamond": ("钻石粉", "Diamond Dust"),
             "c:gems/fluorite": ("萤石", "Fluorite"), "c:coal_coke": ("焦炭", "Coal Coke"),
             "c:dusts/salt": ("盐", "Salt"), "c:ingots/lead": ("铅锭", "Lead Ingot"),
             "minecraft:logs": ("原木", "Logs"), "minecraft:planks": ("木板", "Planks"),
             "minecraft:wool": ("羊毛", "Wool")}
TAG_KIND = {"raw_materials": ("粗{}", "Raw {}"), "ores": ("{}矿石", "{} Ore")}
CAPS = {"mi:segments": ("≥{} 段", "≥{} sections"), "mi:stirring": ("搅拌器", "agitator"), "mi:cooling": ("冷却盘管", "cooling coil"),
        "mi:operation/heating": ("加热套", "heating jacket"), "mi:operation/turning": ("车床", "lathe"),
        "mi:operation/milling": ("铣床", "milling machine"), "mi:operation/drilling": ("钻床", "drill press"),
        "mi:operation/grinding": ("磨床", "grinder"), "mi:catalyst/vanadium_pentoxide": ("催化床", "catalyst bed"),
        "mi:separation/flotation": ("浮选槽", "flotation cell"), "mi:separation/magnetic": ("磁选机", "magnetic separator"),
        "mi:separation/eddy_current": ("涡流分选机", "eddy current separator"),
        "mi:analysis/sectioning": ("切片台", "sectioning stage"), "mi:analysis/microscopy": ("显微镜工作站", "microscopy station"),
        "mi:analysis/spectrometry": ("光谱仪", "spectrometer")}
T = {
    "zh": {"ports": {"item": "物品", "fluid": "流体", "energy": "能源", "shaft": "机械轴", "link": "产线连接", "data": "数据", "heat": "热", "maintenance": "维护"},
           "sep": "，", "list": "、", "paren": "（{}）", "not_consumed": "（不消耗）", "elec": "电", "mech": "机械", "fixed": "{}×{}×{}（宽×深×高）",
           "seg": "{} {}–{} 段", "segname": "段", "modular": "模块化：头部 + {} + 尾部，截面 {}×{}",
           "title": "# 设施参考",
           "intro": "先查控制器名称，再按尺寸和端口要求搭建。配方表列出每批的输入、产出、耗时和工作条件。初次搭建请看[玩家手册](manual.md)。",
           "struct": "- 结构：{}；控制器：{}", "portline": "- 端口：", "slots": "- 模块槽 {} 个：",
           "heat_e": "电加热", "heat_f": "燃料：", "thermal": "- 热工：目标 {} °C，最大加热 {:g} kW，{}",
           "life_b": "{} 批", "life_h": "运行 {} 小时", "wear": "- 耗损件：{} ×{}，寿命 {}",
           "head": "| 输入 | 产出 | 时长 | 能耗 | 条件 |", "hand": "## 手摇破碎台（单方块）",
           "hand_head": "| 输入 | 产出 | 摇柄次数 | 能耗 | 条件 |", "file": "manual-reference.md", "intro_file": "facilities.md"},
    "en": {"ports": {"item": "Item", "fluid": "Fluid", "energy": "Energy", "shaft": "Shaft", "link": "Line link", "data": "Data", "heat": "Heat", "maintenance": "Maintenance"},
           "sep": ", ", "list": ", ", "paren": " ({})", "not_consumed": " (not consumed)", "elec": "electric", "mech": "mechanical", "fixed": "{}×{}×{} (W×D×H)",
           "seg": "{} {}–{}", "segname": "section", "modular": "Modular: head + {} + tail, cross-section {}×{}",
           "title": "# Facility Reference",
           "intro": "Look up a controller to find its dimensions, required ports and recipes. Each recipe lists the inputs and outputs per batch. For your first build, see the [player manual](manual.en.md).",
           "struct": "- Structure: {}; controller: {}", "portline": "- Ports: ", "slots": "- {} module slot(s): ",
           "heat_e": "electric heating", "heat_f": "fuel: ", "thermal": "- Thermal: target {} °C, max heating {:g} kW, {}",
           "life_b": "{} batches", "life_h": "{} hours of running", "wear": "- Wear part: {} ×{}, lasts {}",
           "head": "| Input | Output | Time | Energy | Conditions |", "hand": "## Hand Crusher (single block)",
           "hand_head": "| Input | Output | Cranks | Energy | Conditions |", "file": "manual-reference.en.md", "intro_file": "facilities.en.md"},
}


def generate(code):
    LANG, MAT_LANG = load_lang({"zh": "zh_cn", "en": "en_us"}[code])
    t = T[code]
    # 每座设施开头的手写简介（tools/manual/facilities*.md），标题和本文件的二级标题一一对应
    intros = {}
    with open(os.path.join(ROOT, "tools", "manual", t["intro_file"]), encoding="utf-8") as f:
        for part in f.read().split("\n## ")[1:]:
            head, _, body = part.partition("\n")
            intros[head.strip()] = " ".join(body.split())

    def intro(title):
        if title not in intros:
            raise SystemExit(f"{t['intro_file']} 缺少「{title}」的简介")
        return [intros.pop(title), ""]

    def name(rid):
        ns, path = rid.split(":", 1) if ":" in rid else ("mi", rid)
        if ns == "minecraft":
            return VANILLA_ZH.get(path, rid) if code == "zh" else VANILLA_EN.get(path, path.replace("_", " ").title())
        for k in (f"item.mi.{path}", f"block.mi.{path}", f"fluid_type.mi.{path}"):
            if k in LANG:
                return LANG[k]
        for k in (f"item.mi.{path}", f"fluid_type.mi.{path}"):
            if k in MAT_LANG:
                return MAT_LANG[k]
        for mat_first in (True, False):
            if "_" not in path:
                break
            if mat_first:
                mat, form = path.rsplit("_", 1)
            else:
                form, mat = path.split("_", 1)
            m = LANG.get(f"mi.material.mi.{mat}")
            f = LANG.get(f"mi.form.mi.{form}")
            if m and f:
                return f.replace("%s", m)
        return rid

    def tag(tid):
        zh = code == "zh"
        if tid in TAG_NAMES:
            return TAG_NAMES[tid][0 if zh else 1]
        ns, path = tid.split(":", 1)
        kind, _, mat = path.partition("/")
        if ns == "c" and kind in TAG_FORM:
            m, f = LANG.get(f"mi.material.mi.{mat}"), LANG.get(f"mi.form.mi.{TAG_FORM[kind]}")
            if m and f:
                return f.replace("%s", m)
        if ns == "c" and kind in TAG_KIND and LANG.get(f"mi.material.mi.{mat}"):
            return TAG_KIND[kind][0 if zh else 1].format(LANG[f"mi.material.mi.{mat}"])
        raise SystemExit(f"手册：标签 #{tid} 没有可读的名字，请在 gen_manual.py 的 TAG_NAMES 里补上")

    def ing(i):
        g = i["ingredient"]
        if "tag" in g:
            s = tag(g["tag"])
        elif g.get("type") == "neoforge:components":
            s = name(g["items"])
            topic = g.get("components", {}).get("mi:research_topic")
            if topic:
                s += t["paren"].format(LANG.get("research." + topic.replace(":", "."), topic))
        else:
            s = name(g["item"])
        if i.get("consumed") is False:
            s += t["not_consumed"]
        return s

    def fmt_recipe(r):
        ins = [f"{ing(i)} ×{i['count']}" for i in r.get("item_inputs", [])]
        ins += [f"{name(f['fluid'])} {f['amount']} mB" + (t["paren"].format(f"≥{f['min_temperature']} °C") if "min_temperature" in f else "")
                for f in r.get("fluid_inputs", [])]
        outs = []
        for o in r.get("item_outputs", []):
            s = f"{name(o['result']['id'])} ×{o['result']['count']}"
            topic = o["result"].get("components", {}).get("mi:research_topic")
            if topic:
                s += t["paren"].format(LANG.get("research." + topic.replace(":", "."), topic))
            treat = o["result"].get("components", {}).get("mi:heat_treatment")
            if treat:
                s += t["paren"].format(LANG.get(f"mi.heat_treatment.{treat}", str(treat)))
            if o.get("chance", 1) < 1:
                s += t["paren"].format(f"{int(o['chance'] * 100)}%")
            outs.append(s)
        for o in r.get("fluid_outputs", []):
            s = f"{name(o['fluid'])} {o['amount']} mB"
            if "pressure_bar" in o:
                s += f" @{o['pressure_bar']} bar"
            outs.append(s)
        cond = []
        c = r.get("conditions", {})
        if "min_temperature" in c:
            cond.append(f"≥{c['min_temperature']} °C")
        if "min_pressure" in c:
            cond.append(f"≥{c['min_pressure']} bar")
        for k, v in c.get("capabilities", {}).items():
            pair = CAPS.get(k)
            cond.append((pair[0] if code == "zh" else pair[1]).format(v) if pair else k)
        e = r.get("energy")
        es = e if isinstance(e, list) else ([e] if e else [])
        energy = " + ".join(f"{x['power'] / 1000:g} kW {t['elec'] if x['medium'] == 'mi:electric' else t['mech']}" for x in es)
        return " + ".join(ins) or "—", " + ".join(outs) or "—", f"{r['duration'] / 20:g} s", energy or "—", t["sep"].join(cond) or "—"

    def size(s):
        w, dz, h = SL.size(s)  # repeat 层要展开，否则高炉这类结构会少算高度
        if s["kind"] == "fixed":
            return t["fixed"].format(w, dz, h)
        segs = t["list"].join(t["seg"].format(g.get('name', t["segname"]), g.get('min', 1), g.get('max', 1)) for g in s["segments"])
        return t["modular"].format(segs, w, h)

    out = [t["title"], "", t["intro"], ""]
    recipes_by_process = {}
    rdir = os.path.join(DATA, "recipe")
    for proc in sorted(os.listdir(rdir)):
        if proc == "crafting":
            continue
        for fn in sorted(os.listdir(os.path.join(rdir, proc))):
            r = json.load(open(os.path.join(rdir, proc, fn), encoding="utf-8"))
            recipes_by_process.setdefault(r["process"], []).append(r)

    for sid in ORDER:
        s = json.load(open(os.path.join(DATA, "mi", "structure", sid + ".json"), encoding="utf-8"))
        title = LANG.get(f"mi.structure.mi.{sid}", sid)
        out += [f"## {title}", ""] + intro(title) + [t["struct"].format(size(s), name(s['controller']))]
        ports = s.get("ports", {})
        if ports:
            out.append(t["portline"] + t["sep"].join(f"{t['ports'].get(k, k)} {v.get('min', 0)}–{v.get('max', '?')}" for k, v in ports.items()))
        slots = s.get("slots", {})
        if slots:
            mods = sorted({m for v in slots.values() for m in v["modules"]})
            out.append(t["slots"].format(len(slots)) + t["list"].join(name(m) for m in mods))
        par = s.get("parameters", {})
        th = par.get("thermal")
        if th:
            heat = t["heat_e"] if th.get("electric") else t["heat_f"] + t["list"].join(name(k) for k in th.get("fuels", {}))
            out.append(t["thermal"].format(th['target'], th['max_heating'] / 1000, heat))
        for w in par.get("wear", []):
            life = t["life_b"].format(w['life']) if "life" in w else t["life_h"].format(w.get('life_hours'))
            out.append(t["wear"].format(name(w['replace']['item']), w['replace']['count'], life))
        proc = par.get("process") or {"mi:assembly_station": "mi:assembly"}.get(s.get("logic"))
        rs = recipes_by_process.get(proc, [])
        if rs:
            out += ["", t["head"], "|---|---|---|---|---|"]
            for r in rs:
                out.append("| " + " | ".join(fmt_recipe(r)) + " |")
        out.append("")

    out += [t["hand"], ""] + intro(t["hand"][3:]) + [t["hand_head"], "|---|---|---|---|---|"]
    for r in recipes_by_process.get("mi:hand_crusher", []):
        a, b, _, _, _ = fmt_recipe(r)
        out.append(f"| {a} | {b} | {r['duration']} | — | — |")
    out.append("")
    if intros:
        raise SystemExit(f"{t['intro_file']} 里有多余的简介：{'、'.join(intros)}")
    with open(os.path.join(ROOT, "docs", t["file"]), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out))
    print(f"wrote docs/{t['file']} ({len(out)} lines)")


if __name__ == "__main__":
    generate("zh")
    generate("en")
