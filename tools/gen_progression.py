"""进度、战利品（难度曲线规格 4.7 / 阶段 5）：原版进度当手册里程碑，原版宝箱只新增不覆盖。

- 进度：7 个时代根节点（T0–T6），触发器只用「物品进入物品栏」和 mi:structure_formed（结构成型），不给奖励、不锁内容。
  写 data/mi/advancement/<时代>/<节点>.json、语言 advancements.mi.<时代>.<节点>.title / .description，
  以及手册 manual.md / manual.en.md 里 milestones 标记之间的里程碑列表（一处数据两种显示）。
- 战利品：NeoForge 全局战利品修饰器 neoforge:add_table，只往原版宝箱里追加一张 MI 的小表。
"""
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import add_lang  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "mi-machines", "src", "main", "resources")
DATA = os.path.join(RES, "data")
STRUCTURES = os.path.join(DATA, "mi", "mi", "structure")


def write(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")


def has(kind, x):
    """物品（mi:xxx / #标签 / minecraft:xxx）或结构 id 存在。"""
    if kind == "structure":
        return os.path.exists(os.path.join(STRUCTURES, x.split(":")[1] + ".json"))
    if x.startswith("#") or x.startswith("minecraft:"):
        return True
    name = x.split(":")[1]
    for mod in os.listdir(ROOT):
        if os.path.exists(os.path.join(ROOT, mod, "src", "main", "resources", "assets", "mi", "models", "item", name + ".json")):
            return True
    return False


# 时代 → (根节点, [节点])。节点：(id, 图标, 触发, 目标, 英文标题, 中文标题, 英文说明, 中文说明[, 框])
# 触发：item = 物品进入物品栏（物品 id 或 #标签）；structure = 结构成型
ERAS = {
    "t0": ("root", "mi:hand_crusher", "minecraft:textures/block/bricks.png", [
        ("root", "mi:hand_crusher", "item", ["mi:hand_crusher", "mi:brick_furnace_controller", "mi:coke_oven_bricks"],
         "Industrial Continuum: Before Power", "Industrial Continuum：通电之前",
         "Get a hand crusher, a brick furnace or coke oven bricks", "做出手摇破碎台、砖炉或焦炉砖"),
        ("hand_crush", "mi:crushed_iron_ore", "item", ["mi:crushed_iron_ore"],
         "Crank It", "摇起来", "Crush iron ore by hand", "第一次手摇破碎铁矿石"),
        ("brick_furnace", "mi:brick_furnace_controller", "structure", "mi:brick_furnace",
         "Brick by Brick", "一砖一瓦", "Form a brick furnace", "搭成第一座砖炉"),
        ("coke_oven", "mi:coke_oven_controller", "structure", "mi:coke_oven",
         "Dry Distillation", "干馏", "Form a coke oven", "搭成焦炉"),
        ("coke", "mi:coke", "item", ["mi:coke"], "Better Than Coal", "比煤更好", "Get coke", "炼出焦炭"),
    ]),
    "t1": ("root", "mi:blast_furnace_controller", "minecraft:textures/block/smooth_stone.png", [
        ("root", "mi:blast_furnace_controller", "item", ["mi:blast_furnace_controller", "mi:small_boiler_controller"],
         "Iron and Steam", "钢铁与蒸汽", "Make a blast furnace or boiler controller", "做出高炉或锅炉控制器"),
        ("blast_furnace", "mi:blast_furnace_controller", "structure", "mi:blast_furnace",
         "Hot Metal", "铁水", "Form a blast furnace", "第一座高炉成型", "goal"),
        ("steam_turbine", "mi:steam_turbine_controller", "structure", "mi:steam_turbine",
         "Let There Be Power", "通电了", "Form a steam turbine", "汽轮发电机组成型", "goal"),
        ("steam_engine", "mi:steam_engine_controller", "structure", "mi:steam_engine",
         "Full Steam Ahead", "蒸汽动力", "Form a small steam engine", "小型蒸汽机成型"),
        ("substation", "mi:substation_controller", "structure", "mi:substation",
         "Step Down", "降压", "Form a substation", "变电站成型"),
        ("flotation", "mi:flotation_plant_controller", "structure", "mi:flotation_plant",
         "Froth", "泡沫", "Form a flotation plant", "浮选厂成型"),
    ]),
    "t2": ("root", "mi:converter_controller", "minecraft:textures/block/iron_block.png", [
        ("root", "mi:converter_controller", "item", ["#c:ingots/steel"],
         "The Steel Age", "钢铁时代", "Get a steel ingot", "炼出第一块钢锭"),
        ("converter", "mi:converter_controller", "structure", "mi:converter",
         "Blow Oxygen", "吹氧", "Form a converter", "转炉成型"),
        ("caster", "mi:caster_controller", "structure", "mi:caster",
         "Continuous", "连铸", "Form a continuous caster", "连铸机成型"),
        ("machining_center", "mi:machining_center_controller", "structure", "mi:machining_center",
         "Chips Fly", "铁屑纷飞", "Form a machining center", "机加工中心成型"),
        ("copper_zinc", "mi:copper_zinc_plant_controller", "structure", "mi:copper_zinc_plant",
         "Nonferrous", "有色", "Form a copper-zinc plant", "铜锌冶炼厂成型"),
        ("petrochemical", "mi:petrochemical_plant_controller", "structure", "mi:petrochemical_plant",
         "Crack It", "裂解", "Form a petrochemical plant", "石化装置成型"),
        ("aluminum", "mi:aluminum_smelter_controller", "item", ["#c:ingots/aluminum"],
         "Solid Electricity", "固态的电", "Get an aluminum ingot", "电解出铝锭"),
    ]),
    "t3": ("root", "mi:rock_wool", "minecraft:textures/block/nether_bricks.png", [
        ("root", "mi:rock_wool", "item", ["mi:rock_wool"],
         "A Reason to Go to the Nether", "进入下界的理由", "Make rock wool from basalt", "用玄武岩做出岩棉"),
        ("direct_reduction", "mi:direct_reduction_furnace_controller", "structure", "mi:direct_reduction_furnace",
         "No Coke Needed", "不用焦炭", "Form a direct reduction furnace", "直接还原竖炉成型"),
        ("hv_substation", "mi:hv_substation_controller", "structure", "mi:hv_substation",
         "High Voltage", "高压", "Form an HV substation", "高压变电站成型", "goal"),
    ]),
    "t4": ("root", "mi:silicon_wafer", "minecraft:textures/block/quartz_block_side.png", [
        ("root", "mi:silicon_wafer", "item", ["mi:silicon_wafer"],
         "Wafer Thin", "薄如晶圆", "Slice a silicon wafer", "切出第一片硅晶圆"),
        ("crystal_puller", "mi:crystal_puller_controller", "structure", "mi:crystal_puller",
         "Grow a Crystal", "长一根晶体", "Form a crystal puller", "单晶炉成型"),
        ("integrated_circuit", "mi:integrated_circuit", "item", ["mi:integrated_circuit"],
         "Chip Off the Old Block", "芯片", "Make an integrated circuit", "做出集成电路", "goal"),
        ("battery_bank", "mi:battery_bank_controller", "structure", "mi:battery_bank",
         "Stored Away", "存起来", "Form a battery bank", "储能站成型"),
        ("programmable_controller", "mi:programmable_controller", "item", ["mi:programmable_controller"],
         "Automate Everything", "全都自动化", "Make a programmable controller", "做出可编程控制器"),
    ]),
    "t5": ("root", "mi:industrial_diamond", "minecraft:textures/block/diamond_block.png", [
        ("root", "mi:industrial_diamond", "item", ["mi:industrial_diamond"],
         "Pressure Makes Diamonds", "压力造钻石", "Make an industrial diamond", "压出工业金刚石"),
        ("cubic_press", "mi:cubic_press_controller", "structure", "mi:cubic_press",
         "Six Anvils", "六面顶", "Form a cubic press", "六面顶压机成型"),
        ("gas_turbine", "mi:gas_turbine_controller", "structure", "mi:gas_turbine",
         "Combined Cycle", "联合循环", "Form a gas turbine", "燃气轮机成型", "goal"),
        ("precision_casting", "mi:precision_casting_controller", "structure", "mi:precision_casting",
         "Single Crystal Blades", "精铸叶片", "Form a precision casting furnace", "精密铸造炉成型"),
        ("reverse_engineering_lab", "mi:reverse_engineering_lab_controller", "structure", "mi:reverse_engineering_lab",
         "Failure Analysis", "失效分析", "Form a reverse engineering lab", "逆向工程实验室成型"),
        ("technical_dossier", "mi:technical_dossier", "item", ["mi:technical_dossier"],
         "What Was It Made Of?", "它是怎么做的？", "Write your first technical dossier", "写出第一份技术资料", "challenge"),
    ]),
    "t6": ("root", "mi:factory_controller", "minecraft:textures/block/polished_blackstone.png", [
        ("root", "mi:factory_controller", "item", ["mi:factory_controller"],
         "Plant Manager", "厂长", "Make a factory controller", "做出工厂中控"),
        ("telemetry_board", "mi:telemetry_board", "item", ["mi:telemetry_board"],
         "Control Room", "中控室", "Make a telemetry board", "做出遥测看板"),
    ]),
}
ERA_NAMES = {"t0": ("T0", "T0"), "t1": ("T1", "T1"), "t2": ("T2", "T2"), "t3": ("T3", "T3"), "t4": ("T4", "T4"),
             "t5": ("T5", "T5"), "t6": ("T6", "T6")}


def criterion(kind, target):
    if kind == "structure":
        return {"trigger": "mi:structure_formed", "conditions": {"structure": target}}
    return {"trigger": "minecraft:inventory_changed", "conditions": {"items": [{"items": target}]}}


def main():
    adv_dir = os.path.join(DATA, "mi", "advancement")
    if os.path.isdir(adv_dir):
        for dp, _, fs in os.walk(adv_dir):
            for f in fs:
                os.remove(os.path.join(dp, f))
    lang = {}
    errors = []
    md = {"zh": [], "en": []}
    count = 0
    for era, (_, _, background, nodes) in ERAS.items():
        names = []
        for node in nodes:
            nid, icon, kind, target, t_en, t_zh, d_en, d_zh = node[:8]
            frame = node[8] if len(node) > 8 else "task"
            if not has("item", icon):
                errors.append(f"{era}/{nid}: 图标 {icon} 不存在")
            targets = target if isinstance(target, list) else [target]
            for x in targets:
                if not has(kind if kind == "structure" else "item", x):
                    errors.append(f"{era}/{nid}: {kind} {x} 不存在")
            key = f"advancements.mi.{era}.{nid}"
            display = {"icon": {"id": icon}, "title": {"translate": key + ".title"},
                       "description": {"translate": key + ".description"}, "frame": frame,
                       "show_toast": True, "announce_to_chat": False, "hidden": False}
            adv = {}
            if nid == "root":
                display["background"] = background
            else:
                adv["parent"] = f"mi:{era}/root"
            adv["display"] = display
            crit = {f"c{i}": criterion(kind, x) for i, x in enumerate(targets)}
            adv["criteria"] = crit
            adv["requirements"] = [list(crit)]
            write(os.path.join(adv_dir, era, nid + ".json"), adv)
            lang[key + ".title"] = [t_en, t_zh]
            lang[key + ".description"] = [d_en, d_zh]
            names.append((t_en, t_zh, d_en, d_zh))
            count += 1
        md["en"].append(f"- **{ERA_NAMES[era][0]}**: " + "; ".join(f"{t} ({d.rstrip('.')})" for t, _, d, _ in names))
        md["zh"].append(f"- **{ERA_NAMES[era][1]}**：" + "；".join(f"{t}（{d}）" for _, t, _, d in names))
    if errors:
        print("\n".join(errors))
        sys.exit(1)
    add_lang.add(lang)

    for code, fn in (("zh", "manual.md"), ("en", "manual.en.md")):
        p = os.path.join(ROOT, "docs", fn)
        s = open(p, encoding="utf-8").read()
        block = "<!-- milestones:start -->\n" + "\n".join(md[code]) + "\n<!-- milestones:end -->"
        s2 = re.sub(r"<!-- milestones:start -->.*?<!-- milestones:end -->", lambda _: block, s, flags=re.S)
        if s2 == s and block not in s:
            print(f"{fn} 里没有 milestones 标记")
            sys.exit(1)
        with open(p, "w", encoding="utf-8", newline="\n") as f:
            f.write(s2)

    # ---------------- 战利品：只往原版宝箱追加 ----------------
    def chest(entries, empty):
        pool = [{"type": "minecraft:item", "name": n, "weight": w, **({"functions": [{"function": "minecraft:set_count",
                 "count": {"type": "minecraft:uniform", "min": c[0], "max": c[1]}}]} if c else {})} for n, w, c in entries]
        pool.append({"type": "minecraft:empty", "weight": empty})
        return {"type": "minecraft:chest", "pools": [{"rolls": 1, "entries": pool}]}

    extras = {
        # 废弃矿井：旧矿工留下的松油（浮选起泡剂）、备用颚板、矿床勘探笔记
        "mineshaft_extra": ("minecraft:chests/abandoned_mineshaft",
                            chest([("mi:pine_oil_bucket", 2, None), ("mi:jaw_plate", 2, None), ("mi:deposit_survey_note", 4, (1, 2))], 12)),
        # 下界要塞：少量岩棉样品（玄武岩三角洲的石头纤维）
        "fortress_extra": ("minecraft:chests/nether_bridge",
                           chest([("mi:rock_wool", 1, (1, 3))], 3)),
    }
    for name, (table, loot) in extras.items():
        write(os.path.join(DATA, "mi", "loot_table", "chests", name + ".json"), loot)
        write(os.path.join(DATA, "mi", "loot_modifiers", name + ".json"),
              {"type": "neoforge:add_table",
               "conditions": [{"condition": "neoforge:loot_table_id", "loot_table_id": table}],
               "table": f"mi:chests/{name}"})
    write(os.path.join(DATA, "neoforge", "loot_modifiers", "global_loot_modifiers.json"),
          {"replace": False, "entries": [f"mi:{n}" for n in extras]})
    print(f"已生成进度 {count} 个（{len(ERAS)} 个时代），宝箱追加表 {len(extras)} 张")


if __name__ == "__main__":
    main()
