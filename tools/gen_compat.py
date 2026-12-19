"""生成兼容配方与平衡包（主规格 7.7）。

- 互通配方（任何平衡档都有）：mi-neoforge/src/main/resources/data/mi/recipe/compat/<模组>/，带 mod_loaded 条件；
- MI 平衡包：mi-neoforge/src/main/resources/compat/<模组>_balanced/data/<模组>/recipe/...，按 id 覆盖对方的配方。
  只改数值，不改对方的文件；覆盖依据写在本文件的注释里，可追溯。

外部模组的原配方从 Gradle 缓存里的 jar 读（先用 -Pwith_compat 跑一次开发环境）。只读数据，不读代码。
用法：python tools/gen_compat.py
"""
import glob
import json
import os
import shutil
import sys
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import unify  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
NEO = os.path.join(ROOT, "mi-neoforge", "src", "main", "resources")
MI_RECIPES = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "data", "mi", "recipe")
GRADLE = os.path.expanduser("~/.gradle/caches")


def jar(pattern):
    hits = sorted(p for p in glob.glob(os.path.join(GRADLE, pattern)) if "sources" not in p and "-api" not in p)
    if not hits:
        sys.exit(f"找不到 {pattern}；先用 -Pwith_compat 跑一次开发环境")
    return zipfile.ZipFile(hits[-1])


def loaded(mod):
    return [{"type": "neoforge:mod_loaded", "modid": mod}]


class Out:
    """一个模组的输出：互通配方 + 平衡包。"""

    def __init__(self, mod):
        self.mod = mod
        self.interop = os.path.join(NEO, "data", "mi", "recipe", "compat", mod)
        self.balanced = os.path.join(NEO, "compat", f"{mod}_balanced", "data")
        for d in (self.interop, self.balanced):
            if os.path.isdir(d):
                shutil.rmtree(d)
        self.counts = [0, 0]

    def _with_loaded(self, data):
        conds = list(loaded(self.mod))
        for c in data.get("neoforge:conditions", []):
            if c not in conds:
                conds.append(c)
        return {"neoforge:conditions": conds, **{k: v for k, v in data.items() if k != "neoforge:conditions"}}

    def recipe(self, name, data):
        unify.write_json(os.path.join(self.interop, name + ".json"), self._with_loaded(data))
        self.counts[0] += 1

    def override(self, rid, data):
        ns, path = rid.split(":")
        # 带 mod_loaded 条件：自定义档会把包复制进存档，之后卸掉对方模组时也不会报解析错误
        unify.write_json(os.path.join(self.balanced, ns, "recipe", path + ".json"), self._with_loaded(data))
        self.counts[1] += 1

    def report(self):
        print(f"{self.mod}：互通配方 {self.counts[0]} 个，MI 平衡覆盖 {self.counts[1]} 个")


def mi_recipe(path):
    return json.load(open(os.path.join(MI_RECIPES, path + ".json"), encoding="utf-8"))


def mi_outputs_as_results(r):
    """现代工业工艺配方的物品产物 → Create 的 results 列表。"""
    out = []
    for o in r.get("item_outputs", []):
        res = dict(id=o["result"]["id"])
        if o["result"].get("count", 1) != 1:
            res["count"] = o["result"]["count"]
        if o.get("chance", 1) < 1:
            res["chance"] = o["chance"]
        out.append(res)
    return out


# 现代工业矿石方块 → 掉落的矿物；颚式破碎机处理的矿物
ORE_DROP_NAME = {"salt": "rock_salt", "sulfur": "native_sulfur"}
ORE_DROPS = {o: "mi:" + ORE_DROP_NAME.get(m, m) for o, m in unify.ORES.items()}
CRUSHABLE = ("sphalerite", "bauxite", "pentlandite", "chromite", "cassiterite", "magnetite", "hematite", "chalcopyrite")


# ============================== 机械动力 ==============================
def create():
    out = Out("create")
    z = jar("modules-2/files-2.1/com.simibubi.create/create-1.21.1/*/*/create-1.21.1-*.jar")

    # 互通 1：现代工业矿石方块（精准采集得到的）用粉碎轮粉碎 → 矿物 1 个 + 50% 再 1 个（= 现代工业 T0 手摇破碎的 1.5）
    for ore, mineral in unify.ORES.items():
        drop = ORE_DROPS[ore]
        out.recipe(f"crushing/{ore}", {"type": "create:crushing", "ingredients": [{"item": f"mi:{ore}"}], "processing_time": 250,
                                       "results": [{"id": drop}, {"id": drop, "chance": 0.5},
                                                   {"id": "create:experience_nugget", "chance": 0.75}]})
    # 互通 2：粉碎轮可以代替颚式破碎机处理矿物（产量同颚式破碎机）
    for name in CRUSHABLE:
        r = mi_recipe(f"jaw_crusher/{name}")
        out.recipe(f"crushing/{name}", {"type": "create:crushing", "ingredients": [r["item_inputs"][0]["ingredient"]],
                                        "processing_time": 200, "results": mi_outputs_as_results(r)})
    # 互通 3：辊压机把现代工业的金属锭压成现代工业的板（Create 自己没有这些板；1 锭 = 1 板，同现代工业手工 / 轧机）
    create_sheets = {"iron", "gold", "copper", "brass"}
    for mat, forms in unify._materials().items():
        if mat in create_sheets or "plate" not in forms or "ingot" not in forms:
            continue
        out.recipe(f"pressing/{mat}_plate", {"type": "create:pressing", "ingredients": [{"tag": f"c:ingots/{mat}"}],
                                             "results": [{"id": forms["plate"]}]})

    # MI 平衡 1：矿石方块粉碎的额外产量 75% → 50%（每块矿 1.75 → 1.5，对齐现代工业 T0 手摇破碎；粗矿粉碎本来就是 1:1 不动）
    for name in z.namelist():
        if not name.startswith("data/create/recipe/crushing/") or not name.endswith(".json"):
            continue
        data = json.loads(z.read(name))
        crushed = [r for r in data.get("results", []) if "crushed_raw_" in r.get("id", "")]
        extra = [r for r in crushed if r.get("chance") == 0.75]
        if not extra:
            continue
        for r in extra:
            r["chance"] = 0.5
        out.override("create:" + name[len("data/create/recipe/"):-5], data)
    # MI 平衡 2：黄铜按现代工业电弧炉的配比 铜:锌 = 2:1（6 铜 + 3 锌 = 9 黄铜），Create 原版是 1:1 出 2
    brass = json.loads(z.read("data/create/recipe/mixing/brass_ingot.json"))
    brass["ingredients"] = [{"tag": "c:ingots/copper"}, {"tag": "c:ingots/copper"}, {"tag": "c:ingots/zinc"}]
    brass["results"] = [{"id": "create:brass_ingot", "count": 3}]
    out.override("create:mixing/brass_ingot", brass)
    out.report()


# ============================== 通用机械 ==============================
# MI 平衡：Mekanism 的 2× / 3× / 4× / 5× 矿石处理压到 1.5× / 2× / 2.5× / 3×（每块矿石；粗矿按原比例的 2/3 左右），
# 让高级矿处理仍然值得，但不至于让现代工业有限矿床的产出曲线失去意义。
# 表：(配方目录, 来源) → (投入数量, 产出数量)；slurry 是流体量 mB（200 mB 结晶 1 个）
MEK_TIERS = {
    ("dust", "from_ore"): (2, 3), ("dust", "from_raw_ore"): (1, 1), ("dust", "from_raw_block"): (1, 9),
    ("clump", "from_ore"): (1, 2), ("clump", "from_raw_ore"): (3, 4), ("clump", "from_raw_block"): (1, 12),
    ("shard", "from_ore"): (2, 5), ("shard", "from_raw_ore"): (3, 5), ("shard", "from_raw_block"): (1, 15),
    ("slurry/dirty", "from_ore"): (1, 600), ("slurry/dirty", "from_raw_ore"): (3, 1200), ("slurry/dirty", "from_raw_block"): (1, 3600),
}


def mekanism():
    out = Out("mekanism")
    z = jar("modules-2/files-2.1/mekanism/Mekanism/*/*/Mekanism-*.jar")
    prefix = "data/mekanism/recipe/processing/"
    for name in z.namelist():
        if not name.startswith(prefix) or not name.endswith(".json"):
            continue
        rel = name[len(prefix):-5]          # iron/dust/from_ore
        metal, _, rest = rel.partition("/")
        step, _, source = rest.rpartition("/")
        if (step, source) not in MEK_TIERS:
            continue
        data = json.loads(z.read(name))
        n_in, n_out = MEK_TIERS[(step, source)]
        inp = data.get("item_input") or data.get("input")
        if not isinstance(inp, dict) or "count" not in inp or not isinstance(data.get("output"), dict):
            continue
        inp["count"] = n_in
        key = "amount" if "amount" in data["output"] else "count"
        data["output"][key] = n_out
        out.override("mekanism:processing/" + rel, data)
    # MI 平衡：Create 的鬼火把火把免费变成灵魂火把，Mekanism 再把 4 个灵魂火把锯回 4 个火把 + 1 灵魂土 → 灵魂土可以无中生有。
    # 去掉锯出的灵魂土（套利检测发现的跨模组循环，和现代工业无关，但两个都装时会出现）
    torch = json.loads(z.read("data/mekanism/recipe/sawing/soul_torch.json"))
    torch.pop("secondary_output", None)
    torch.pop("secondary_chance", None)
    out.override("mekanism:sawing/soul_torch", torch)
    # 互通：现代工业浮选闪锌矿的副产物方铅精矿 → Mekanism 的铅（富集 1 份铅粉，熔炉烧 1 锭）
    out.recipe("galena_to_lead_dust", {"type": "mekanism:enriching", "input": {"count": 1, "item": "mi:galena_concentrate"},
                                       "output": {"count": 1, "id": "mekanism:dust_lead"}})
    out.recipe("galena_to_lead_ingot", {"type": "minecraft:smelting", "category": "misc", "cookingtime": 200, "experience": 0.3,
                                        "ingredient": {"item": "mi:galena_concentrate"}, "result": {"id": "mekanism:ingot_lead"}})
    out.report()


# ============================== 沉浸工程 ==============================
IE_MOLDS = {"plate": "mold_plate", "rod": "mold_rod", "gear": "mold_gear", "wire": "mold_wire"}
# 燃料热值（J/mB）：现代工业柴油 40 kJ/mB（燃气轮机表）；生物柴油按实际热值约 0.9 倍取 36 kJ/mB。
# 沉浸工程柴油发电机按 burnTime 计，生物柴油 250 → 现代工业柴油 250 × 40/36 ≈ 278，燃料油同柴油。
IE_FUEL_BURN = {"diesel": 278, "fuel_oil": 278}
BIODIESEL_J = 36000


def _ie_out(item, count=1):
    return {"id": item, "count": count} if count != 1 else {"id": item}


def immersiveengineering():
    out = Out("immersiveengineering")
    z = jar("modules-2/files-2.1/blusunrize.immersiveengineering/ImmersiveEngineering/*/*/ImmersiveEngineering-*.jar")
    names = set(z.namelist())

    # 互通 1：破碎机粉碎现代工业矿石方块 → 矿物 1 + 50%（同 Create，对齐现代工业 T0 手摇破碎）
    drops = ORE_DROPS
    for ore in unify.ORES:
        out.recipe(f"crusher/{ore}", {"type": "immersiveengineering:crusher", "energy": 6000, "input": {"item": f"mi:{ore}"},
                                      "result": _ie_out(drops[ore]),
                                      "secondaries": [{"chance": 0.5, "output": {"item": drops[ore]}}]})
    # 互通 2：破碎机代替颚式破碎机处理矿物（产量同颚式破碎机）
    for name in CRUSHABLE:
        r = mi_recipe(f"jaw_crusher/{name}")
        main = [o for o in r["item_outputs"] if o.get("chance", 1) >= 1]
        sec = [o for o in r["item_outputs"] if o.get("chance", 1) < 1]
        out.recipe(f"crusher/{name}", {"type": "immersiveengineering:crusher", "energy": 4000,
                                       "input": r["item_inputs"][0]["ingredient"],
                                       "result": _ie_out(main[0]["result"]["id"], main[0]["result"].get("count", 1)),
                                       "secondaries": [{"chance": o["chance"], "output": {"item": o["result"]["id"]}} for o in sec]})
    # 互通 3：金属压模机给沉浸工程没有的现代工业材料压板 / 棒 / 齿轮 / 线（1 锭 = 1 板 / 2 棒 / 1/4 齿轮 / 2 线，同沉浸工程）
    per = {"plate": (1, 1), "rod": (1, 2), "gear": (4, 1), "wire": (1, 2)}
    for mat, forms in unify._materials().items():
        if "ingot" not in forms:
            continue
        for form, mold in IE_MOLDS.items():
            if form not in forms or f"data/immersiveengineering/recipe/metalpress/{form}_{mat}.json" in names:
                continue
            n_in, n_out = per[form]
            inp = {"tag": f"c:ingots/{mat}"} if n_in == 1 else {"basePredicate": {"tag": f"c:ingots/{mat}"}, "count": n_in}
            out.recipe(f"metalpress/{form}_{mat}", {"type": "immersiveengineering:metal_press", "energy": 2400, "input": inp,
                                                    "mold": f"immersiveengineering:{mold}", "result": _ie_out(forms[form], n_out)})
    # 互通 4：方铅精矿 → 铅（破碎机 1 铅粉，电弧炉 1 铅锭）
    out.recipe("crusher/galena_concentrate", {"type": "immersiveengineering:crusher", "energy": 3200,
                                              "input": {"item": "mi:galena_concentrate"}, "result": {"tag": "c:dusts/lead"}})
    out.recipe("arcfurnace/galena_concentrate", {"type": "immersiveengineering:arc_furnace", "additives": [], "energy": 25600,
                                                 "input": {"item": "mi:galena_concentrate"}, "results": [{"tag": "c:ingots/lead"}],
                                                 "slag": {"tag": "c:slag"}, "time": 100})
    # 互通 5：柴油发电机烧现代工业柴油 / 燃料油（流体标签 c:diesel / c:fuel_oil 在 mi-neoforge 的 data/c 里）
    for fuel, burn in IE_FUEL_BURN.items():
        out.recipe(f"generator_fuel/{fuel}", {"type": "immersiveengineering:generator_fuel", "burnTime": burn, "fluidTag": f"c:{fuel}"})
    # 互通 6：现代工业锅炉烧沉浸工程的生物柴油（等热值换算，同燃料油配方）
    for boiler, joules in (("small_boiler", 2_000_000), ("large_boiler", 3_000_000)):
        r = mi_recipe(f"{boiler}/fuel_oil")
        r["fluid_inputs"][0] = {"fluid": "immersiveengineering:biodiesel", "amount": joules // BIODIESEL_J}
        out.recipe(f"{boiler}_biodiesel", r)

    # MI 平衡：矿石处理压到每块矿 1.5（同 Mekanism 平衡档的粉），粗矿 1:1，粗矿块 1:9
    for kind, unit in (("crusher", "dusts"), ("arcfurnace", "ingots")):
        for name in sorted(names):
            pre = f"data/immersiveengineering/recipe/{kind}/"
            if not name.startswith(pre):
                continue
            base = name[len(pre):-5]
            if not base.startswith(("ore_", "raw_ore_", "raw_block_")):
                continue
            data = json.loads(z.read(name))
            key = "result" if kind == "crusher" else "results"
            res = data[key] if kind == "crusher" else data[key][0]
            tag = res.get("basePredicate", res).get("tag")
            if not tag or not tag.startswith(f"c:{unit}/"):
                continue
            # 去掉同种产物的概率副产，其余（比如铁矿顺带的镍粉）保留
            secs = [x for x in data.get("secondaries", []) if x.get("output", {}).get("tag") != tag]
            if base.startswith("ore_"):
                new_res, secs = {"tag": tag}, secs + [{"chance": 0.5, "output": {"tag": tag}}]
            elif base.startswith("raw_ore_"):
                new_res = {"tag": tag}
            else:
                new_res = {"basePredicate": {"tag": tag}, "count": 9}
            if kind == "crusher":
                data[key] = new_res
            else:
                data[key][0] = new_res
            if secs:
                data["secondaries"] = secs
            else:
                data.pop("secondaries", None)
            out.override(f"immersiveengineering:{kind}/{base}", data)
    out.report()


# ============================== 应用能源 2（C1：只有材料互通，没有平衡包） ==============================
def ae2():
    out = Out("ae2")
    # 赛特斯石英就是石英：颚式破碎机把赛特斯石英水晶 / 粉碎成现代工业的石英砂（1:1，同石英砂在浮选里的折算）。
    # 现代工业的工业硅、多晶硅进 c:silicon（mi-neoforge/data/c/tags/item/silicon.json），可以压 AE2 的硅电路板。
    base = mi_recipe("jaw_crusher/sphalerite")
    for form, tag in (("gem", "c:gems/certus_quartz"), ("dust", "c:dusts/certus_quartz")):
        r = json.loads(json.dumps(base))
        r["item_inputs"] = [{"ingredient": {"tag": tag}, "count": 1}]
        r["item_outputs"] = [{"result": {"id": "mi:quartz_sand", "count": 1}, "byproduct": False}]
        out.recipe(f"jaw_crusher/certus_quartz_{form}", r)
    out.report()


if __name__ == "__main__":
    create()
    mekanism()
    immersiveengineering()
    ae2()
