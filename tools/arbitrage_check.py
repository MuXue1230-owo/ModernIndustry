"""兼容套利检测（主规格 7.7）：把原版、现代工业和外部模组的配方图合并，找「转一圈东西变多」的正收益循环。

做法：给每种物品 / 流体一个价值 v ≥ 1，要求每个配方「产出总价值 ≤ 投入总价值」。
如果找得到这样的价值，就不存在正收益循环；找不到（线性规划不可行）就说明能刷，
这时对每个配方加一个松弛量并最小化松弛总和，松弛大于 0 的配方就是循环里的嫌疑配方。

只看材料，不看能量（能量另由变流器的固定损耗保证不能刷）；不消耗的催化剂 / 工具不算投入；
产出的概率按期望值计；没有投入的配方（水泵、采集之类）跳过。

用法：
  python tools/arbitrage_check.py --matrix            # 四模组平衡包及各单模组原版数值
  python tools/arbitrage_check.py                     # 原版 + 现代工业
  python tools/arbitrage_check.py --mods create mekanism immersiveengineering ae2
  python tools/arbitrage_check.py --mods create --tier native   # 不叠加现代工业的平衡包
外部模组的 jar 从 Gradle 缓存里找（先用 -Pwith_compat 跑过一次开发环境）。只读 jar 里的配方和标签数据。
"""
import argparse
import glob
import json
import os
import re
import sys
import zipfile
from collections import defaultdict
from functools import cache
from pathlib import Path

import numpy as np
from scipy.optimize import linprog
from scipy.sparse import coo_matrix

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GRADLE = os.path.expanduser("~/.gradle/caches")
JARS = {
    "minecraft": "neoformruntime/artifacts/minecraft_1.21.1_client.jar",
    "create": "modules-2/files-2.1/com.simibubi.create/create-1.21.1/*/*/create-1.21.1-*.jar",
    "mekanism": "modules-2/files-2.1/mekanism/Mekanism/*/*/Mekanism-*.jar",
    "immersiveengineering": "modules-2/files-2.1/blusunrize.immersiveengineering/ImmersiveEngineering/*/*/ImmersiveEngineering-*.jar",
    "ae2": "modules-2/files-2.1/maven.modrinth/ae2/*/*/ae2-*.jar",
    "immersivepetroleum": "modules-2/files-2.1/maven.modrinth/immersivepetroleum/*/*/immersivepetroleum-*.jar",
    "createdieselgenerators": "modules-2/files-2.1/maven.modrinth/create-diesel-generators/*/*/create-diesel-generators-*.jar",
    "tfmg": "modules-2/files-2.1/maven.modrinth/create-tfmg/*/*/create-tfmg-*.jar",
    "pneumaticcraft": "modules-2/files-2.1/maven.modrinth/pneumaticcraft-repressurized/*/*/pneumaticcraft-repressurized-*.jar",
    "createmetallurgy": "modules-2/files-2.1/maven.modrinth/create-metallurgy/*/*/create-metallurgy-*.jar",
    "enderio": "modules-2/files-2.1/maven.modrinth/enderio/*/*/enderio-*.jar",
    "industrialforegoing": "modules-2/files-2.1/maven.modrinth/industrial-foregoing/*/*/industrial-foregoing-*.jar",
    "oritech": "modules-2/files-2.1/maven.modrinth/oritech/*/*/oritech-*.jar",
}
RECIPE = re.compile(r"^data/([^/]+)/recipes?/(.+)\.json$")
TAG = re.compile(r"^data/([^/]+)/tags/(items?|fluids?)/(.+)\.json$")
FLUID_UNIT = 1000.0  # 1000 mB 算 1 份


def entries(path):
    """只打开配方和标签。每个 jar 在遍历后立即关闭。"""
    if path.endswith(".jar"):
        with zipfile.ZipFile(path) as jar:
            for name in jar.namelist():
                if RECIPE.match(name) or TAG.match(name):
                    yield name, jar.read(name)
    else:
        root = Path(path)
        for file in (root / "data").rglob("*.json"):
            name = file.relative_to(root).as_posix()
            if RECIPE.match(name) or TAG.match(name):
                yield name, file.read_bytes()


@cache
def documents(path):
    """矩阵内只复用同一来源的原始文档。加载条件、覆盖顺序和标签集由每组独立处理。"""
    result = []
    for name, raw in entries(path):
        try:
            data = json.loads(raw)
        except ValueError:
            continue
        recipe = RECIPE.match(name)
        if recipe:
            key = f"{recipe[1]}:{recipe[2]}"
        else:
            tag = TAG.match(name)
            kind = "fluid" if tag[2].startswith("fluid") else "item"
            key = f"#{kind}:{tag[1]}:{tag[3]}"
        result.append((key, data))
    return result


def find_jar(mod):
    hits = sorted(p for p in glob.glob(os.path.join(GRADLE, JARS[mod])) if "sources" not in p and "-api" not in p)
    if not hits:
        sys.exit(f"找不到 {mod} 的 jar；先用 -Pwith_compat / -Pwith_oil_compat 跑一次开发环境让 Gradle 下载")
    return hits[-1]


def load(sources, loaded):
    """读入配方（后来的来源按 id 覆盖前面的，同数据包规则）和标签。"""
    recipes, tags = {}, defaultdict(set)
    for src in sources:
        for key, data in documents(src):
            if not key.startswith("#"):
                if conditions_ok(data, loaded):
                    recipes[key] = data
                else:
                    recipes.pop(key, None)
                continue
            kind = key[1:key.index(":")]
            if data.get("replace"):
                tags[key] = set()
            for v in data.get("values", []):
                if isinstance(v, dict):
                    v = v.get("id", "")
                tags[key].add(f"#{kind}:{v[1:]}" if v.startswith("#") else f"{kind}:{v}")
    return recipes, tags


def _cond_ok(c, loaded):
    t = c.get("type", "")
    if t == "neoforge:mod_loaded":
        return c.get("modid") in loaded
    if t == "neoforge:not":
        return not _cond_ok(c.get("value", {}), loaded)
    if t == "neoforge:or":
        return any(_cond_ok(v, loaded) for v in c.get("values", []))
    if t == "neoforge:and":
        return all(_cond_ok(v, loaded) for v in c.get("values", []))
    if t == "neoforge:false":
        return False
    return True


def conditions_ok(data, loaded):
    for c in data.get("neoforge:conditions", []) if isinstance(data, dict) else []:
        if not _cond_ok(c, loaded):
            return False
    return True


def stack(obj, default_count=1.0):
    """把一个原料 / 产物的 JSON 变成 [(节点, 数量)]。"""
    if isinstance(obj, list):
        # 原料列表是「任选其一」：取第一个
        return stack(obj[0], default_count) if obj else []
    if isinstance(obj, str):
        return [(f"item:{obj}", default_count)]
    if not isinstance(obj, dict):
        return []
    chance = float(obj.get("chance", 1.0))
    if "ingredient" in obj and isinstance(obj["ingredient"], (dict, list)):
        n = obj.get("count", obj.get("amount", default_count))
        return [(k, v / default_count * n * chance) for k, v in stack(obj["ingredient"], default_count)]
    if "basePredicate" in obj:  # 沉浸工程的带数量原料
        return [(k, v * obj.get("count", 1)) for k, v in stack(obj["basePredicate"], 1)]
    if "result" in obj and isinstance(obj["result"], dict):
        return [(k, v * chance) for k, v in stack(obj["result"], default_count)]
    if "output" in obj and isinstance(obj["output"], dict):  # 沉浸工程的概率副产 {chance, output}
        return [(k, v * chance) for k, v in stack(obj["output"], default_count)]
    if "item" in obj and isinstance(obj["item"], dict):  # Ender IO SAG / Create: Metallurgy 铸造 {chance?, item: {id, count}}
        return [(k, v * chance) for k, v in stack(obj["item"], default_count)]
    if "fluid_tag" in obj:
        return [(f"#fluid:{obj['fluid_tag']}", obj.get("amount", 1000) / FLUID_UNIT * chance)]
    if "fluid" in obj or ("tag" in obj and "amount" in obj and "count" not in obj):
        amount = obj.get("amount", 1000) / FLUID_UNIT
        if "fluid" in obj:
            return [(f"fluid:{obj['fluid']}", amount * chance)]
        return [(f"#fluid:{obj['tag']}", amount * chance)]
    if "chemical" in obj:  # Mekanism 化学品
        return [(f"fluid:{obj['chemical']}", obj.get("amount", 1000) / FLUID_UNIT * chance)]
    if "id" in obj and "amount" in obj and "count" not in obj:  # 只有 amount 的产物是流体 / 化学品
        return [(f"fluid:{obj['id']}", obj["amount"] / FLUID_UNIT * chance)]
    count = obj.get("count", obj.get("amount", default_count))
    for key in ("item", "id"):
        if key in obj and isinstance(obj[key], str):
            return [(f"item:{obj[key]}", count * chance)]
    if "tag" in obj:
        return [(f"#item:{obj['tag']}", count * chance)]
    return []


IN_KEYS = ("ingredients", "ingredient", "item_inputs", "fluid_inputs", "input", "inputs", "itemInput", "fluidInput",
           "chemicalInput", "item_input", "fluid_input", "chemical_input", "main_input", "extra_input",
           "left_chemical_input", "right_chemical_input", "base", "addition", "template", "input0", "input1")
OUT_KEYS = ("result", "results", "item_outputs", "fluid_outputs", "output", "outputs", "itemOutput", "fluidOutput",
            "item_output", "chemical_output", "fluid_output", "main_output", "secondary_output",
            "mainOutput", "secondaryOutput", "secondary", "slag", "secondaries", "byproducts")
# 种植/开采/刷石/生物熔炼类：可再生来源而非材料转换，不算循环
SKIP_TYPES = (
    "immersiveengineering:cloche",
    "immersiveengineering:fertilizer",
    "industrialforegoing:laser_drill_ore",
    "industrialforegoing:laser_drill_fluid",
    "industrialforegoing:fluid_extractor",
    "industrialforegoing:stonework_generate",
    "createmetallurgy:entity_melting",
    "minecraft:crafting_special",
    "minecraft:crafting_decorated_pot",
    "minecraft:smithing_trim",
)


def parse(rid, data):
    """配方 → (投入 {节点: 数量}, 产出 {节点: 数量})；看不懂就返回 None。"""
    t = data.get("type", "")
    if any(t.startswith(s) for s in SKIP_TYPES):
        return None
    ins, outs = defaultdict(float), defaultdict(float)
    if "pattern" in data and "key" in data:
        counts = defaultdict(int)
        for row in data["pattern"]:
            for ch in row:
                if ch != " ":
                    counts[ch] += 1
        for ch, n in counts.items():
            for k, v in stack(data["key"].get(ch)):
                ins[k] += v * n
    for key in IN_KEYS:
        if key in data:
            val = data[key]
            for item in (val if isinstance(val, list) and key != "ingredient" else [val]):
                for k, v in stack(item):
                    ins[k] += v
    for key in OUT_KEYS:
        if key in data:
            val = data[key]
            scale = float(data.get("secondary_chance", 1)) if key == "secondary_output" else 1.0  # Mekanism 锯木机
            for item in (val if isinstance(val, list) else [val]):
                for k, v in stack(item):
                    outs[k] += v * scale
    # Create: Metallurgy 铸造模具不消耗（催化剂），去掉模具输入以校验真实金属守恒
    if t == "createmetallurgy:casting_in_table":
        for k in [x for x in ins if x.startswith("item:createmetallurgy:graphite_") and x.endswith("_mold")]:
            ins.pop(k, None)
    # 不消耗的东西：Create 的手持物品、催化剂之类
    if t.endswith("sequenced_assembly"):
        outs = defaultdict(float)
        res = data.get("results", [])
        total = sum(float(r.get("chance", 1)) for r in res) or 1
        main_out = res[0] if res else None
        if main_out:  # 只算主产物（其余是废品）按权重比例
            for k, v in stack({**main_out, "chance": 1}):
                outs[k] += v * float(main_out.get("chance", 1)) / total
        loops = data.get("loops", 1)
        for step in data.get("sequence", []):
            for extra in step.get("ingredients", [])[1:]:
                for k, v in stack(extra):
                    ins[k] += v * loops
    if data.get("keepHeldItem"):
        for k in list(ins):
            ins.pop(k)
    if not ins or not outs:
        return None
    # 同一节点既进又出（例如带回容器）只算净量
    for k in set(ins) & set(outs):
        d = min(ins[k], outs[k])
        ins[k] -= d
        outs[k] -= d
    ins = {k: v for k, v in ins.items() if v > 1e-9}
    outs = {k: v for k, v in outs.items() if v > 1e-9}
    if not ins or not outs:
        return None
    return ins, outs


def expand_tags(tags):
    """标签展开成物品集合（递归）。"""
    done = {}

    def members(t, seen=()):
        if t in done:
            return done[t]
        out = set()
        for v in tags.get(t, ()):
            if v.startswith("#"):
                if v not in seen:
                    out |= members(v, seen + (t,))
            else:
                out.add(v)
        done[t] = out
        return out

    return {t: members(t) for t in tags}


def load_mekanism_equiv():
    path = os.path.join(ROOT, "mi-neoforge/src/main/resources/data/mi/compat/mekanism_chemicals.json")
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as f:
            raw = json.load(f)
        return [(k, v) for k, v in raw.items() if not k.startswith("_") and isinstance(v, str) and v]
    return [("mekanism:hydrogen", "mi:hydrogen"), ("mekanism:chlorine", "mi:chlorine"),
            ("mekanism:sulfur_dioxide", "mi:sulfur_dioxide"), ("mekanism:sulfuric_acid", "mi:sulfuric_acid"),
            ("mekanism:ethene", "mi:ethylene"), ("mekanism:brine", "mi:brine"), ("mekanism:steam", "mi:low_pressure_steam")]


# 适配器里的等价互换（双向 1:1）：Mekanism 化学品 ↔ 现代工业流体（直接读取 data/mi/compat/mekanism_chemicals.json）
EQUIV = {"mekanism": load_mekanism_equiv()}


def check(recipes, tags, mods=()):
    rows = []
    for mod in mods:
        for a, b in EQUIV.get(mod, []):
            rows.append((f"互换 {a} → {b}", {f"fluid:{a}": 1.0}, {f"fluid:{b}": 1.0}))
            rows.append((f"互换 {b} → {a}", {f"fluid:{b}": 1.0}, {f"fluid:{a}": 1.0}))
    for rid, data in recipes.items():
        if not isinstance(data, dict):
            continue
        r = parse(rid, data)
        if r:
            rows.append((rid, *r))
    # 标签：任一成员都能当标签用（成员 → 标签 1:1），标签本身不能变回成员
    expanded = expand_tags(tags)
    used_tags = {k for _, ins, outs in rows for k in list(ins) + list(outs) if k.startswith("#")}
    for t in used_tags:
        for m in expanded.get(t, ()):
            rows.append((f"tag {t}", {m: 1.0}, {t: 1.0}))
    nodes = sorted({k for _, ins, outs in rows for k in list(ins) + list(outs)})
    index = {k: i for i, k in enumerate(nodes)}
    n, m = len(nodes), len(rows)
    # 变量：v（n 个，≥1）+ 松弛 s（m 个，≥0）。约束：产出 - 投入 - s ≤ 0
    # 每条配方只占少数非零列。COO 转 CSC 时自动合并同一物品的多项系数。
    if not m:
        return [], 0
    row, col, values = [], [], []
    for j, (_, ins, outs) in enumerate(rows):
        for direction, amounts in ((1, outs), (-1, ins)):
            for key, amount in amounts.items():
                row.append(j)
                col.append(index[key])
                values.append(direction * amount)
        row.append(j)
        col.append(n + j)
        values.append(-1.0)
    A = coo_matrix((values, (row, col)), shape=(m, n + m)).tocsc()
    c = np.concatenate([np.zeros(n), np.ones(m)])
    bounds = [(1, 1e6)] * n + [(0, None)] * m
    res = linprog(c, A_ub=A, b_ub=np.zeros(m), bounds=bounds, method="highs")
    if res.status != 0:
        print("线性规划没解出来：", res.message)
        return 2, len(rows)
    # 对偶变量 = 每个配方要跑多少次才能凑出刷物品的循环：大于 0 的就是循环本身
    runs = -res.ineqlin.marginals
    bad = [(rows[j][0], runs[j], rows[j][1], rows[j][2]) for j in range(m) if runs[j] > 1e-9]
    return bad, len(rows)


def run(mods, tier):
    loaded = {"minecraft", "neoforge", "c", "mi", *mods}
    sources = [find_jar("minecraft"), *(find_jar(mod) for mod in mods)]
    sources += sorted(glob.glob(os.path.join(ROOT, "mi-*", "src", "main", "resources")))
    if tier == "balanced":
        sources += [os.path.join(ROOT, "mi-neoforge/src/main/resources/compat", f"{mod}_balanced") for mod in mods]
    recipes, tags = load(sources, loaded)
    bad, count = check(recipes, tags, mods)
    label = " + ".join(["原版", "现代工业", *mods])
    if bad == 2:
        return 2
    print(f"{label}（{tier}）：{len(recipes)} 个配方，参与检测 {count} 条转换")
    if not bad:
        print("没有发现正收益循环")
        return 0
    print(f"发现正收益循环，涉及 {len(bad)} 个配方（左边是一轮循环里各配方的相对运行次数）：")
    fmt = lambda d: " + ".join(f"{v:g} {k.split(':', 1)[1]}" for k, v in d.items())
    for rid, s, ins, outs in sorted(bad, key=lambda x: -x[1])[:60]:
        print(f"  {s:8.3f}  {rid}: {fmt(ins)} → {fmt(outs)}")
    return 1


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--matrix", action="store_true", help="运行 CI 的五组兼容配方检测")
    ap.add_argument("--mods", nargs="*", choices=[k for k in JARS if k != "minecraft"])
    ap.add_argument("--tier", choices=["balanced", "native"],
                    help="balanced：叠加现代工业的平衡包（默认）；native：外部模组原始数值")
    args = ap.parse_args()
    if not args.matrix:
        return run(args.mods or [], args.tier or "balanced")
    if args.mods is not None or args.tier is not None:
        ap.error("--matrix 与 --mods、--tier 不能同时使用")
    mods = ["create", "mekanism", "immersiveengineering", "ae2"]
    status = run(mods, "balanced")
    for mod in mods:
        status = max(status, run([mod], "native"))
    return status


if __name__ == "__main__":
    sys.exit(main())
