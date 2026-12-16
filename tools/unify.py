"""材料统一（主规格 7.7 深度兼容）：现代工业的材料物品挂上通用的 c: 标签，配方原料改用这些标签。

这样别的模组的同种材料（Create 的锌锭、沉浸工程的铝锭、Mekanism 的锇粉……）都能直接进现代工业的设施，
现代工业的材料也能进它们的机器。只装现代工业时标签里只有现代工业自己的物品，行为不变。

用法：
  python tools/unify.py          # 写 c: 标签（gen_mvp.py / gen_recipes.py 会 import 本文件转换原料）
"""
import glob
import json
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MATERIALS = os.path.join(ROOT, "mi-material", "src", "main", "resources", "data", "mi", "mi", "material")
DATA = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "data")

# 现代工业的形态 → c: 标签目录（粒 = 1/9 锭，对应 nuggets）
FORM_TAGS = {"dust": "dusts", "granule": "nuggets", "ingot": "ingots", "plate": "plates", "rod": "rods",
             "wire": "wires", "gear": "gears"}
# 矿石方块 → 矿物名
ORES = {"sphalerite_ore": "sphalerite", "bauxite_ore": "bauxite", "pentlandite_ore": "pentlandite", "chromite_ore": "chromite",
        "fluorite_ore": "fluorite", "rock_salt_ore": "salt", "cassiterite_ore": "cassiterite", "magnetite_ore": "magnetite",
        "hematite_ore": "hematite", "chalcopyrite_ore": "chalcopyrite", "bituminous_coal_ore": "bituminous_coal", "cryolite_ore": "cryolite"}
# 深板岩变体挂同一个矿物标签；下界自然硫、末地砷铂矿各自一个
ORES.update({"deepslate_" + b: m for b, m in list(ORES.items())})
ORES.update({"native_sulfur_ore": "sulfur", "sperrylite_ore": "sperrylite"})
# 惯用标签 c:ores_in_ground/<岩石>：按宿主岩石分
ORE_GROUND = {b: ("deepslate" if b.startswith("deepslate_") else "netherrack" if b == "native_sulfur_ore"
                  else "end_stone" if b == "sperrylite_ore" else "stone") for b in ORES}
# 注意：矿石方块按矿物名挂 c:ores/<矿物>，不挂 c:ores/zinc、c:ores/aluminum 这类金属名——
# 别的模组看到金属名的矿石会直接熔炼 / 粉碎成锭，绕过现代工业的冶炼工序。
# 矿石掉落物（闪锌矿、铝土矿……）不挂 c:raw_materials：别的模组会把「粗矿」直接放进熔炉炼成锭，
# 那样就绕过了现代工业的焙烧、拜耳法这些工序。反过来，现代工业的破碎机另加配方接收别的模组的粗矿（见 gen_mvp.py）。
RAW = {}
# 非金属材料（注意：mi:diamond_dust 是 1 钻石碎 4 份的研磨粉，不能挂 c:dusts/diamond，否则 Mekanism 1 粉→1 钻石会 4 倍刷钻石）
GEMS = {"mi:fluorite": "c:gems/fluorite", "mi:rock_salt": "c:dusts/salt", "mi:lead_ingot": "c:ingots/lead"}


def _materials():
    out = {}
    for path in sorted(glob.glob(os.path.join(MATERIALS, "*.json"))):
        name = os.path.splitext(os.path.basename(path))[0]
        data = json.load(open(path, encoding="utf-8"))
        existing = data.get("existing_items", {})
        out[name] = {f.split(":")[1]: existing.get(f, f"mi:{name}_{f.split(':')[1]}")
                     for f in data.get("forms", []) if f.split(":")[1] in FORM_TAGS}
    return out


_MAP = None


def tag_for(item):
    """现代工业的材料物品 → 对应的 c: 标签（不带 #）；不是统一范围内的物品返回 None。"""
    global _MAP
    if _MAP is None:
        _MAP = {}
        for mat, forms in _materials().items():
            for form, item_id in forms.items():
                _MAP[item_id] = f"c:{FORM_TAGS[form]}/{mat}"
        for item_id, metal in RAW.items():
            _MAP[item_id] = f"c:raw_materials/{metal}"
        _MAP.update(GEMS)
    return _MAP.get(item)


def ingredient(item):
    """配方原料：统一范围内的物品改成标签。"""
    if item.startswith("#"):
        return {"tag": item[1:]}
    t = tag_for(item)
    return {"tag": t} if t else {"item": item}


def write_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")


def main():
    tag_for("")
    tags = {}
    for item in list(_MAP):
        if item.startswith("minecraft:"):
            continue  # 原版物品原版 / NeoForge 已经挂好了
        tags.setdefault(_MAP[item], []).append(item)
    for block, metal in ORES.items():
        tags.setdefault(f"c:ores/{metal}", []).append(f"mi:{block}")
    count = 0
    umbrella = {}
    for tag, items in sorted(tags.items()):
        ns, path = tag.split(":")
        write_json(os.path.join(DATA, ns, "tags", "item", path + ".json"), {"values": sorted(set(items))})
        count += 1
        umbrella.setdefault(path.split("/")[0], []).append("#" + tag)
    for group, members in umbrella.items():
        write_json(os.path.join(DATA, "c", "tags", "item", group + ".json"), {"values": sorted(set(members))})
    # 方块标签：矿石
    by_metal = {}
    for block, metal in ORES.items():
        by_metal.setdefault(metal, []).append(f"mi:{block}")
    for metal, blocks in by_metal.items():
        write_json(os.path.join(DATA, "c", "tags", "block", "ores", metal + ".json"), {"values": blocks})
    by_ground = {}
    for block, ground in ORE_GROUND.items():
        by_ground.setdefault(ground, []).append(f"mi:{block}")
    for ground, blocks in by_ground.items():
        for kind in ("block", "item"):
            write_json(os.path.join(DATA, "c", "tags", kind, "ores_in_ground", ground + ".json"), {"values": blocks})
    ores_block = {"values": sorted({f"#c:ores/{m}" for m in ORES.values()})}
    write_json(os.path.join(DATA, "c", "tags", "block", "ores.json"), ores_block)
    print(f"已写 c: 物品标签 {count} 个、分组 {len(umbrella)} 个")


if __name__ == "__main__":
    main()
