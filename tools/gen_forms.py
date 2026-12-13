"""材料形态的配方补齐：让每种自动生成的材料物品都有获取途径，并在 JEI 里能查到。

- 连铸轧制线（mi:rolling_line）：熔融金属 → 锭 / 板 / 棒 / 线 / 管。线上的实际判定在
  LineStationLogic.rule（连铸 → 机架若干道 → 飞剪 / 卷取机），这里按同一张表写成配方，供 JEI 显示。
- 破碎（手摇破碎台、颚式破碎机）：锭 → 粉；板（没有板就用锭）→ 废料（拆解回收，主规格 2.7）。
- 合成台：锭 ⇄ 9 粒。
- 机加工中心：2 板 → 齿轮（铣削），20% 出切屑。
- 锻压机：锭 → 板；拉拔机：锭 → 棒、棒 → 2 线。
- 电弧炉：废料 ×9 → 熔融金属 1296 mB（没有重熔配方的才补）。

已有同名配方文件不覆盖。用法：python tools/gen_forms.py
"""
import json
import os

ROOT = os.path.join(os.path.dirname(__file__), "..")
MAT = os.path.join(ROOT, "mi-material", "src", "main", "resources", "data", "mi", "mi", "material")
REC = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "data", "mi", "recipe")
FLUIDS = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi", "blockstates")

# 连铸轧制线的产品：形态 → (每坯件数, 工序)。与 LineStationLogic.rule 保持一致。
LINE = {
    "ingot": (1, ["casting", "shearing"]),
    "plate": (2, ["casting", "flat_rolling", "flat_rolling", "shearing"]),
    "rod": (2, ["casting", "groove_rolling", "groove_rolling", "groove_rolling", "shearing"]),
    "wire": (4, ["casting", "groove_rolling", "groove_rolling", "groove_rolling", "groove_rolling", "coiling"]),
    "pipe": (1, ["casting", "piercing", "piercing", "shearing"]),
}
MELT_C = {"tin": 300, "zinc": 480, "brass": 950, "bronze": 1000, "iron": 1600, "pig_iron": 1250}


def materials():
    out = {}
    for f in sorted(os.listdir(MAT)):
        d = json.load(open(os.path.join(MAT, f), encoding="utf-8"))
        out[f[:-5]] = d
    return out


def item_of(name, d, form):
    return d.get("existing_items", {}).get(f"mi:{form}") or f"mi:{name}_{form}"


written = 0


def write(rel, data):
    global written
    p = os.path.join(REC, rel)
    if os.path.exists(p):
        return
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")
    written += 1


def out(item, count=1, byproduct=False, chance=None):
    o = {"result": {"id": item, "count": count}, "byproduct": byproduct}
    if chance is not None:
        o["chance"] = chance
    return o


def main():
    mats = materials()
    for name, d in mats.items():
        forms = {f.split(":")[1] for f in d["forms"]}
        molten = f"mi:molten_{name}"
        has_molten = os.path.exists(os.path.join(FLUIDS, f"molten_{name}.json"))
        ingot = item_of(name, d, "ingot") if "ingot" in forms else None
        ingot_ing = {"tag": f"c:ingots/{name}"}

        if has_molten:
            for form, (count, ops) in LINE.items():
                if form not in forms:
                    continue
                write(f"rolling_line/{name}_{form}.json", {
                    "type": "mi:process", "process": "mi:rolling_line",
                    "fluid_inputs": [{"fluid": molten, "amount": 144}, {"fluid": "minecraft:water", "amount": 50}],
                    "item_outputs": [out(item_of(name, d, form), count)],
                    "duration": 20 * len(ops),
                    "energy": {"medium": "mi:mechanical", "power": 20000},
                    "operations": [{"operation": f"mi:{o}", "duration": 20} for o in ops]})
            if "scrap" in forms:
                write(f"electric_arc_furnace/{name}_scrap.json", {
                    "type": "mi:process", "process": "mi:electric_arc_furnace",
                    "item_inputs": [{"ingredient": {"item": f"mi:{name}_scrap"}, "count": 9}],
                    "item_outputs": [out("mi:slag", 1, True)],
                    "fluid_outputs": [{"fluid": molten, "amount": 1296, "temperature": MELT_C.get(name, 1600), "byproduct": False}],
                    "duration": 800, "energy": {"medium": "mi:electric", "power": 600000}})

        if ingot and "dust" in forms:
            for proc, dur, extra in (("hand_crusher", 16, {}), ("jaw_crusher", 40, {"energy": {"medium": "mi:mechanical", "power": 4000}})):
                write(f"{proc}/{name}_dust.json", dict({
                    "type": "mi:process", "process": f"mi:{proc}",
                    "item_inputs": [{"ingredient": ingot_ing, "count": 1}],
                    "item_outputs": [out(f"mi:{name}_dust")], "duration": dur}, **extra))
        if "scrap" in forms:
            src = {"tag": f"c:plates/{name}"} if "plate" in forms else ingot_ing
            write(f"jaw_crusher/{name}_scrap.json", {
                "type": "mi:process", "process": "mi:jaw_crusher",
                "item_inputs": [{"ingredient": src, "count": 1}],
                "item_outputs": [out(f"mi:{name}_scrap")], "duration": 40,
                "energy": {"medium": "mi:mechanical", "power": 4000}})
        if ingot and "granule" in forms and not item_of(name, d, "granule").startswith("minecraft:"):
            gran = item_of(name, d, "granule")
            write(f"crafting/{name}_granule.json", {
                "type": "minecraft:crafting_shapeless", "category": "misc",
                "ingredients": [ingot_ing], "result": {"id": gran, "count": 9}})
            write(f"crafting/{name}_ingot_from_granule.json", {
                "type": "minecraft:crafting_shaped", "category": "misc",
                "pattern": ["GGG", "GGG", "GGG"], "key": {"G": {"item": gran}}, "result": {"id": ingot, "count": 1}})
        # 锻压：1 锭 → 1 板（不用轧制线，慢）；拉拔：1 锭 → 1 棒，1 棒 → 2 线（拉拔模会磨损）
        if ingot and "plate" in forms:
            write(f"forging/{name}_plate.json", {
                "type": "mi:process", "process": "mi:forging",
                "item_inputs": [{"ingredient": ingot_ing, "count": 1}],
                "item_outputs": [out(item_of(name, d, "plate"))], "duration": 100,
                "energy": {"medium": "mi:mechanical", "power": 6000}})
            # 蒸汽锤：同样 1 锭 → 1 板，直接吃低压蒸汽（100 mB ≈ 锻压机 30 kJ 轴功 ÷ 蒸汽机 300 J/mB），比锻压机快
            write(f"steam_hammer/{name}_plate.json", {
                "type": "mi:process", "process": "mi:steam_hammer",
                "item_inputs": [{"ingredient": ingot_ing, "count": 1}],
                "fluid_inputs": [{"fluid": "mi:low_pressure_steam", "amount": 100}],
                "item_outputs": [out(item_of(name, d, "plate"))], "duration": 60})
        if ingot and "rod" in forms:
            write(f"drawing/{name}_rod.json", {
                "type": "mi:process", "process": "mi:drawing",
                "item_inputs": [{"ingredient": ingot_ing, "count": 1}],
                "item_outputs": [out(item_of(name, d, "rod"))], "duration": 80,
                "energy": {"medium": "mi:mechanical", "power": 4000}})
        if "rod" in forms and "wire" in forms:
            write(f"drawing/{name}_wire.json", {
                "type": "mi:process", "process": "mi:drawing",
                "item_inputs": [{"ingredient": {"tag": f"c:rods/{name}"}, "count": 1}],
                "item_outputs": [out(item_of(name, d, "wire"), 2)], "duration": 60,
                "energy": {"medium": "mi:mechanical", "power": 4000}})
        if "gear" in forms and "plate" in forms:
            write(f"machining_center/{name}_gear.json", {
                "type": "mi:process", "process": "mi:machining_center",
                "item_inputs": [{"ingredient": {"tag": f"c:plates/{name}"}, "count": 2}],
                "item_outputs": [out(f"mi:{name}_gear")] + ([out(f"mi:{name}_scrap", 1, True, 0.2)] if "scrap" in forms else []),
                "conditions": {"capabilities": {"mi:operation/milling": 1}},
                "duration": 60, "energy": {"medium": "mi:electric", "power": 6000},
                "operations": [{"operation": "mi:milling", "duration": 60}]})
    # 其他没有来源的物品
    for proc, dur, extra in (("hand_crusher", 16, {}), ("jaw_crusher", 40, {"energy": {"medium": "mi:mechanical", "power": 4000}})):
        write(f"{proc}/coke_dust.json", dict({
            "type": "mi:process", "process": f"mi:{proc}",
            "item_inputs": [{"ingredient": {"item": "mi:coke"}, "count": 1}],
            "item_outputs": [out("mi:coke_dust", 2)], "duration": dur}, **extra))
    # 抽油机：产量由油藏决定（OilPumpLogic，50 mB/s），这条只供 JEI 显示
    write("oil_pump/crude_oil.json", {
        "type": "mi:process", "process": "mi:oil_pump",
        "fluid_outputs": [{"fluid": "mi:crude_oil", "amount": 50, "temperature": 25, "byproduct": False},
                          {"fluid": "mi:natural_gas", "amount": 20, "temperature": 25, "byproduct": True}],
        "duration": 20, "energy": {"medium": "mi:mechanical", "power": 8000}})
    # 大型海水取水口：每块泡水的格栅 500 mB/s（SeawaterIntakeLogic），这条按 9 块全泡水只供 JEI 显示
    write("seawater_intake/seawater.json", {
        "type": "mi:process", "process": "mi:seawater_intake",
        "fluid_outputs": [{"fluid": "mi:seawater", "amount": 4500, "temperature": 25, "byproduct": False}],
        "duration": 20, "energy": {"medium": "mi:electric", "power": 13500}})
    print(f"写出 {written} 个配方")


if __name__ == "__main__":
    main()
