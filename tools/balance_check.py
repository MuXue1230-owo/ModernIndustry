"""平衡核对：从生成好的配方 / 结构数据算出设施规格第 8 节的关键数字，和规格对照。

用法（仓库根目录）：  python tools/balance_check.py
任何一项偏离规格超过 2% 时退出码为 1。核对通过后把玩家配比表写到 docs/balance.md。改了配方数值后重跑。
"""
import json
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "data", "mi")
INGOT_MB = 144


def recipe(path):
    with open(os.path.join(DATA, "recipe", path + ".json"), encoding="utf-8") as f:
        return json.load(f)


def structure(name):
    with open(os.path.join(DATA, "mi", "structure", name + ".json"), encoding="utf-8") as f:
        return json.load(f)


def secs(r):
    return r["duration"] / 20


def power(r):
    e = r.get("energy")
    if not e:
        return 0
    return sum(x["power"] for x in (e if isinstance(e, list) else [e]))


def item_in(r, item):
    return sum(i["count"] for i in r.get("item_inputs", []) if i["ingredient"].get("item") == item)


def item_out(r, item):
    """期望产量（含概率）。"""
    return sum(o["result"]["count"] * o.get("chance", 1) for o in r.get("item_outputs", []) if o["result"]["id"] == item)


def fluid_in(r, fluid):
    return sum(i["amount"] for i in r.get("fluid_inputs", []) if i["fluid"] == fluid)


def fluid_out(r, fluid):
    return sum(o["amount"] for o in r.get("fluid_outputs", []) if o["fluid"] == fluid)


rows = []
failed = []


def check(group, name, value, expected, unit="", spec=""):
    ok = abs(value - expected) <= abs(expected) * 0.02 + 1e-9
    rows.append((group, name, value, expected, unit, ok, spec))
    if not ok:
        failed.append(f"{group} / {name}: {value:.4g} {unit}，规格 {expected:.4g}")


# ---------- 8.1 原矿得锭与每锭能耗 ----------
jaw_cu = recipe("jaw_crusher/raw_copper")
flot_cu = recipe("flotation/copper")
smelt_cu = recipe("copper_smelter/copper")
elec_cu = recipe("electrolysis/copper_refining")
crushed = item_out(jaw_cu, "mi:crushed_copper_ore")
conc = crushed * item_out(flot_cu, "mi:copper_concentrate") / item_in(flot_cu, "mi:crushed_copper_ore")
anodes = conc / item_in(smelt_cu, "mi:copper_concentrate") * item_out(smelt_cu, "mi:copper_anode")
check("8.1 得率", "铜：1 原矿得锭", anodes * item_out(elec_cu, "minecraft:copper_ingot"), 1.25, "锭", "熔炼 + 电解 1.25")
check("8.1 能耗", "铜：每锭电解电耗", power(elec_cu) * secs(elec_cu) / item_out(elec_cu, "minecraft:copper_ingot") / 1e6, 0.24, "MJ")

jaw_zn = recipe("jaw_crusher/sphalerite")
flot_zn = recipe("flotation/zinc")
roast = recipe("copper_smelter/zinc_roasting")
elec_zn = recipe("electrolysis/zinc_electrowinning")
zc = item_out(jaw_zn, "mi:crushed_zinc_ore") * item_out(flot_zn, "mi:zinc_concentrate") / item_in(flot_zn, "mi:crushed_zinc_ore")
calcine = zc / item_in(roast, "mi:zinc_concentrate") * item_out(roast, "mi:zinc_calcine")
check("8.1 得率", "锌：1 原矿得锭", calcine / item_in(elec_zn, "mi:zinc_calcine") * item_out(elec_zn, "mi:zinc_ingot"), 1.25, "锭")
check("8.1 能耗", "锌：每锭电积电耗", power(elec_zn) * secs(elec_zn) / item_out(elec_zn, "mi:zinc_ingot") / 1e6, 0.32, "MJ")

pot = recipe("aluminum_smelter/hall_heroult")
pot_ingots = fluid_out(pot, "mi:molten_aluminum") / INGOT_MB
check("8.1 能耗", "铝：每锭电解电耗", power(pot) * secs(pot) / pot_ingots / 1e6, 2.4, "MJ")

# ---------- 8.2 产线配比 ----------
bayer = recipe("alumina_refinery/bayer")
refinery_segments = 4
alumina_rate = item_out(bayer, "mi:alumina") / secs(bayer) * refinery_segments
check("8.2 铝", "4 段氧化铝厂产量", alumina_rate, 0.4, "氧化铝/s")
pots = 8
check("8.2 铝", "8 槽铝产量", pot_ingots / secs(pot) * pots, 0.2, "锭/s")
check("8.2 铝", "8 槽电功率", power(pot) * pots / 1000, 480, "kW")
check("8.2 铝", "8 槽氧化铝消耗 = 1 座氧化铝厂", item_in(pot, "mi:alumina") / secs(pot) * pots, alumina_rate, "氧化铝/s")

pump = structure("oil_pump")["parameters"]
dist = recipe("distillation/crude_oil")
crack = recipe("cracking/naphtha")
poly = recipe("chemical_reactor/polyethylene")
crude_rate = 2 * pump["rate"]
check("8.2 化工", "2 抽油机 = 1 蒸馏塔进料", crude_rate, fluid_in(dist, "mi:crude_oil") / secs(dist), "mB/s")
naphtha_rate = crude_rate * fluid_out(dist, "mi:naphtha") / fluid_in(dist, "mi:crude_oil")
check("8.2 化工", "石脑油", naphtha_rate, 30, "mB/s")
ethylene_rate = naphtha_rate * fluid_out(crack, "mi:ethylene") / fluid_in(crack, "mi:naphtha")
check("8.2 化工", "乙烯", ethylene_rate, 15, "mB/s")
check("8.2 化工", "聚乙烯", ethylene_rate * item_out(poly, "mi:polyethylene") / fluid_in(poly, "mi:ethylene"), 0.12, "粒/s")
check("8.2 化工", "1 座裂解炉处理能力 ≥ 石脑油产量", max(naphtha_rate, fluid_in(crack, "mi:naphtha") / secs(crack)),
      fluid_in(crack, "mi:naphtha") / secs(crack), "mB/s")

# ---------- 工业优越性：对比原版熔炉（每 10 s 1 件）----------
VANILLA = 0.1
brick = recipe("brick_furnace/iron")
hand = recipe("hand_crusher/raw_iron")
hand_yield = item_out(hand, "mi:crushed_iron_ore") * item_out(brick, "minecraft:iron_ingot") / item_in(brick, "mi:crushed_iron_ore")
rows.append(("优越性", "T0 手摇破碎 + 砖砌熔炉：1 粗铁得锭（原版熔炉 1）", hand_yield, 1, "锭", hand_yield > 1, ""))
if hand_yield <= 1:
    failed.append("T0 路线得率不高于原版熔炉")
# 难度曲线规格 4.2：高炉吃粗铁要明显胜过 T0；生铁能精炼回原版铁锭
bf = recipe("blast_furnace/raw_iron")
bf_yield = fluid_out(bf, "mi:molten_pig_iron") / INGOT_MB / item_in(bf, "minecraft:raw_iron")
check("优越性", "T1 高炉：1 粗铁得生铁（锭当量）", bf_yield, 2, "锭")
if bf_yield <= hand_yield:
    failed.append("T1 高炉得率不高于 T0")
fining = recipe("brick_furnace/pig_iron_fining")
check("铁锭来源", "砖砌熔炉精炼：1 生铁锭 → 铁锭", item_out(fining, "minecraft:iron_ingot"), 1, "锭")
wrought = recipe("converter/wrought_iron")
check("铁锭来源", "转炉熟铁：每 144 mB 铁水 → 铁锭",
      item_out(wrought, "minecraft:iron_ingot") * INGOT_MB / fluid_in(wrought, "mi:molten_pig_iron"), 1, "锭")
check("铁锭来源", "转炉熟铁比砖炉精炼快",
      (item_out(wrought, "minecraft:iron_ingot") / secs(wrought)) / (item_out(fining, "minecraft:iron_ingot") / secs(fining)), 8, "倍")
gear = recipe("machining_center/steel_gear")
rows.append(("优越性", "机加工：1 板 → 齿轮", item_out(gear, "mi:steel_gear"), 2, "个", item_out(gear, "mi:steel_gear") >= 2, "规格 2"))
# 手工钢齿轮（规格 4.1 c）：4 板 → 1 个，机加工中心省料 8 倍
hand_gear = json.load(open(os.path.join(DATA, "recipe", "crafting", "steel_gear_by_hand.json"), encoding="utf-8"))
hand_plates = sum(row.count("P") for row in hand_gear["pattern"]) / hand_gear["result"]["count"]
check("优越性", "机加工比手工齿轮省料", hand_plates * item_out(gear, "mi:steel_gear") / sum(
    i["count"] for i in gear.get("item_inputs", [])), 8, "倍")

# ---------- 产出回流原版（难度曲线规格 4.3）：每条和原版做法比 ----------
def crafting(name):
    return json.load(open(os.path.join(DATA, "recipe", "crafting", name + ".json"), encoding="utf-8"))


def better(name, mi, vanilla, unit):
    ok = mi > vanilla
    rows.append(("回流原版", f"{name}（原版 {vanilla:.3g}）", mi, vanilla, unit, ok, ""))
    if not ok:
        failed.append(f"回流原版 / {name}：{mi:.3g} 不比原版 {vanilla:.3g} 省")


slag_bm = recipe("jaw_crusher/steel_slag")
check("回流原版", "1 钢渣 → 骨粉（同 1 骨头，新来源）", item_out(slag_bm, "minecraft:bone_meal") / item_in(slag_bm, "mi:steel_slag"), 3, "骨粉")
red = recipe("brick_furnace/red_mud_bricks")
better("每个黏土球 → 砖块", item_out(red, "minecraft:bricks") / item_in(red, "minecraft:clay_ball"), 0.25, "块")
gl = recipe("brick_furnace/glass")
better("每份石英砂 → 玻璃，对比每份沙", item_out(gl, "minecraft:glass") / item_in(gl, "mi:quartz_sand"), 1, "块")
concrete = crafting("concrete_powder_from_cement")
dyes = sum(1 for i in concrete["ingredients"] if "dye" in json.dumps(i))
rows.append(("回流原版", "水泥混凝土粉：8 份要的染料（原版 1）", dyes, 0, "个", dyes == 0, ""))
rail = crafting("rail_from_steel")
better("每根钢棒 / 铁锭 → 铁轨", rail["result"]["count"] / sum(r.count("R") for r in rail["pattern"]), 16 / 6, "根")
bucket = crafting("bucket_from_steel")
better("每块钢板 / 铁锭 → 桶", bucket["result"]["count"] / sum(r.count("P") for r in bucket["pattern"]), 1 / 3, "个")
tail = recipe("jaw_crusher/tailings")
check("回流原版", "1 尾矿 → 沙（原版无来源）", item_out(tail, "minecraft:sand"), 1, "份")
cement = recipe("brick_furnace/cement")
check("回流原版", "2 矿渣粉 + 1 石灰石 → 水泥", item_out(cement, "mi:cement"), 4, "份")

# 报告仅供命令行和 CI。失败时保留上次核对过的配比表。
for group, name, value, expected, unit, ok, _ in rows:
    print(f"{group} {name} {value:.4g} {unit} (基准 {expected:.4g}) {'✓' if ok else '✗'}")
if failed:
    print("\n偏离规格：\n  " + "\n  ".join(failed))
    sys.exit(1)
print(f"\n全部 {len(rows)} 项符合规格")

lines = ["# 产线配比与材料利用率", "",
         "按默认配方和每秒 20 刻计算。下表是连续生产时的平均值，实际机器按批次进出料。"
         "搭建尺寸和每批耗时见[设施参考](manual-reference.md)。", "",
         "## 两条可以直接照着搭的产线", "",
         f"- **铝**　{refinery_segments} 段氧化铝厂可供 {pots} 槽电解铝。仅电解槽就要预留 "
         f"{power(pot) * pots / 1000:g} kW，满负荷每分钟约产 {pot_ingots / secs(pot) * pots * 60:g} 锭铝。",
         f"- **塑料**　2 台抽油机供 1 座蒸馏塔，塔的石脑油出口接 1 座裂解炉，乙烯送入化学反应器。"
         f"原油管路至少要能输送 {crude_rate:g} mB/s。记得给蒸馏塔的其他产物留出储存空间。", "",
         "## 每单位原料的产出和能耗", "",
         "| 产线 | 投入或工序 | 平均值 |", "|---|---|---:|"]
for group, name, value, _, unit, *_ in rows:
    group = group.split(" ", 1)[-1].replace("优越性", "加工").replace("回流原版", "建材与副产物")
    lines.append(f"| {group} | {name} | {value:.4g} {unit} |")
with open(os.path.join(ROOT, "docs", "balance.md"), "w", encoding="utf-8", newline="\n") as f:
    f.write("\n".join(lines) + "\n")
