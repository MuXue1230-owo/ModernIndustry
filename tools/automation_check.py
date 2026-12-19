"""可自动化检查：全部生产链、采矿（M3 取消采矿豁免）与易损件检修（M2 取消检修豁免）能不能全自动跑。

在可达性检查（reachability_check.py）第 4 轮的基础上，把「只能玩家手动做」的路去掉再推一遍：
  - 手摇破碎机、手工装配台不算（要玩家摇、要玩家点）；
  - 桶装流体和流体互换不算（装桶倒桶是手动的）；
  - 工艺配方只算在「这个配方要的端口都能装」的设施里做：有物品进出要物品端口，有流体进出要流体端口，
    用电要电端口，用机械能要轴端口，用热要热端口或燃料能从端口进；
  - 工作台配方算（原版合成器能自动合成），熔炉配方算（漏斗）；
  - 检修全自动化（M2 取消检修豁免）：每座带耗损件的设施都必须可装维护口（maintenance），
    维护口本身及所有耗损件替换物都必须有全自动产线；
  - 采矿全自动化（M3 取消采矿豁免）：校验固定式采掘机组（mining_rig）可全自动制造且配齐端口，
    且 mi:mining_targets 覆盖 #c:ores（含全部 MI 矿石与原版矿石）及 mi:limestone。
海晶取水格栅装上后海水泵不再附着，不需要人去清。
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import reachability_check as rc  # noqa: E402

MANUAL_HOSTS = {"mi:hand_crusher", "mi:hand_assembly_bench"}
# 流水线工艺：原料从哪座设施进、产物从哪座出
LINE_IN, LINE_OUT = "caster", ("coiler", "flying_shear")
# 逻辑里机械能不够时改用电的设施（OilPumpLogic / MiningRigLogic：轴或电都行）
ELECTRIC_FOR_MECHANICAL = {"oil_pump", "mining_rig"}


def port_types(name):
    """设施能装哪些端口（ports 里 max > 0 的类型）。"""
    s = rc.STRUCTURES[name]
    return {t for t, r in s.get("ports", {}).items() if r.get("max", 0) > 0}


def fuel_ports(name):
    th = rc.STRUCTURES[name].get("parameters", {}).get("thermal") or {}
    out = set()
    if th.get("fuels"):
        out.add("item")
    if th.get("fluid_fuels"):
        out.add("fluid")
    return out, bool(th)


def needed_ports(d):
    """配方要的端口：每项是可选端口的集合（任一能装即可）。"""
    need = []
    if d.get("item_inputs") or d.get("item_outputs"):
        need.append({"item"})
    if d.get("fluid_inputs") or d.get("fluid_outputs"):
        need.append({"fluid"})
    e = d.get("energy")
    for x in (e if isinstance(e, list) else ([e] if e else [])):
        need.append({"mi:electric": {"energy"}, "mi:mechanical": {"shaft"}, "mi:heat": {"heat", "fuel"}}.get(x["medium"], set()))
    return need


def ports_ok(name, d):
    return not missing_ports(name, d)


def missing_ports(name, d):
    have = port_types(name)
    out = []
    for opts in needed_ports(d):
        o = opts - {"fuel"}
        if "shaft" in o and name in ELECTRIC_FOR_MECHANICAL:
            o = o | {"energy"}
        if "fuel" in opts and fuel_ports(name)[1] and not fuel_ports(name)[0]:
            continue  # 热模型自带（电加热）
        if o and not o & have and not ("fuel" in opts and fuel_ports(name)[0] & have):
            out.append("/".join(sorted(o)))
    # 端口个数：流体端口一个罐只装一种流体，每种进料、每种出料（副产物也不会倒掉）各占一个；
    # 物品进料口和出料口是两种方块，各占一个（一个口 9 格，能放多种物品）
    lim = rc.STRUCTURES[name].get("ports", {})
    fluids = len({f["fluid"] for f in d.get("fluid_inputs", [])}) + len({f["fluid"] for f in d.get("fluid_outputs", [])})
    uses_heat = any(x["medium"] == "mi:heat" for x in (d.get("energy") if isinstance(d.get("energy"), list) else [d.get("energy") or {"medium": ""}]))
    fuels = fuel_ports(name)[0]
    if uses_heat and fuels == {"fluid"} and "heat" not in have:
        fluids += 1
    items = (1 if d.get("item_inputs") or (uses_heat and "item" in fuels and "heat" not in have) else 0) + (1 if d.get("item_outputs") else 0)
    if fluids > lim.get("fluid", {}).get("max", 0) and "fluid" in have:
        out.append(f"fluid（要 {fluids} 个，最多 {lim['fluid']['max']} 个）")
    if items > lim.get("item", {}).get("max", 0) and "item" in have:
        out.append(f"item（要 {items} 个，最多 {lim['item']['max']} 个）")
    return out


def hosts(proc):
    hs = [n for n, s in rc.STRUCTURES.items() if s.get("parameters", {}).get("process") == proc]
    return hs + rc.PROCESS_HOSTS.get(proc, []) + rc.EXTRA_HOSTS.get(proc, [])


class AutoWorld(rc.World):
    def __init__(self):
        super().__init__(4)
        self.buckets = False

    def auto_process_ok(self, proc, d):
        """配方能不能在某座端口齐全的设施里自动跑（不看原料够不够）。"""
        if proc == "mi:hand_crusher":
            return False
        if proc == "mi:assembly":
            ops = {o["operation"] for o in d.get("operations", [])}
            return ports_ok("assembly_station", d) and self.built("assembly_station") and all(
                self.ok(rc.ASSEMBLY_TOOLS[o]) for o in ops)
        if proc == "mi:rolling_line":
            ins = {"fluid"} if d.get("fluid_inputs") else {"item"} if d.get("item_inputs") else set()
            return (not ins or ins & port_types(LINE_IN)) and all(
                self.built(rc.LINE_OPS[o["operation"]]) for o in d.get("operations", [])) and any(
                "item" in port_types(h) for h in LINE_OUT)
        return any(self.built(h) and ports_ok(h, d) for h in hosts(proc))

    def process_ok(self, proc, d):
        return super().process_ok(proc, d) and self.auto_process_ok(proc, d)


# 硬编码耗损件的设施及其备件（结构 JSON parameters.wear 之外由逻辑类管理的易损件）
CODE_WEAR_FACILITIES = {
    "steam_turbine": ["mi:turbine_blade", "mi:copper_coil"],
    "gas_turbine": ["mi:superalloy_turbine_blade", "mi:copper_coil"],
    "rolling_stand": ["mi:flat_roll", "mi:groove_roll", "mi:piercing_roll"],
    "substation": ["mi:copper_coil"],
    "hv_substation": ["mi:copper_coil"],
    "ehv_substation": ["mi:copper_coil"],
    "uhv_substation": ["mi:copper_coil"],
}


def check_maintenance(auto):
    """M2：去掉检修豁免——校验维护口可自动造、全部耗损设施都能装维护口、全部备件有自动产线。"""
    errors = []
    if not auto.ok("mi:maintenance_port"):
        errors.append("维护口 mi:maintenance_port 无法全自动生产")
    wear_hosts = dict(CODE_WEAR_FACILITIES)
    for name, s in sorted(rc.STRUCTURES.items()):
        wear = s.get("parameters", {}).get("wear", [])
        if not wear:
            continue
        items = list(wear_hosts.get(name, []))
        for w in wear:
            rep = w.get("replace", {})
            if rep.get("item"):
                items.append(rc.norm(rep["item"]))
            for alt in rep.get("alternatives", []):
                if alt.get("item"):
                    items.append(rc.norm(alt["item"]))
        wear_hosts[name] = items

    for name, spares in sorted(wear_hosts.items()):
        if "maintenance" not in port_types(name):
            errors.append(f"带耗损件设施 {name} 未开放 maintenance 端口")
        for sp in sorted(set(spares)):
            if not auto.ok(sp):
                errors.append(f"设施 {name} 的易损备件 {sp} 无法全自动生产")
    return errors, len(wear_hosts)


def check_mining(auto):
    """M3：取消采矿豁免——校验固定式采掘机组、钻杆模块、截齿可全自动生产，且 mining_targets 标签覆盖 #c:ores 与 mi:limestone。"""
    errors = []
    if "mining_rig" not in rc.STRUCTURES:
        return ["缺少固定式采掘机组结构定义 mining_rig.json"]
    if not auto.built("mining_rig"):
        errors.append("固定式采掘机组 mining_rig 无法全自动建造")
    pts = port_types("mining_rig")
    if "item" not in pts or not ({"energy", "shaft"} & pts) or "maintenance" not in pts:
        errors.append(f"固定式采掘机组端口不完整：{sorted(pts)}")
    for req in ("mi:mining_rig_controller", "mi:mining_drill_module", "mi:cutter_pick"):
        if not auto.ok(req):
            errors.append(f"采掘机组构件 {req} 无法全自动生产")
    raw_targets = rc.BLOCK_TAGS.get("mi:mining_targets", [])
    if "#c:ores" not in raw_targets:
        errors.append("标签 mi:mining_targets 缺少 #c:ores")
    if "mi:limestone" not in raw_targets:
        errors.append("标签 mi:mining_targets 缺少 mi:limestone")
    expanded = rc.expand("mi:mining_targets", rc.BLOCK_TAGS)
    if len(expanded) < 15:
        errors.append(f"标签 mi:mining_targets 展开覆盖矿石过少（仅 {len(expanded)} 项）")
    return errors


def main():
    recipes = rc.read_recipes()
    targets = rc.products(recipes)
    full = rc.World(4).run(recipes)
    auto = AutoWorld().run(recipes)
    gap = sorted((targets & full.have) - auto.have)
    maint_errors, maint_hosts = check_maintenance(auto)
    mining_errors = check_mining(auto)
    studies = sum(t.startswith("study:") for t in auto.have)
    print(f"   研发原件 {studies} 项需手动验证，仅将产线复印的资料计入自动化产物")
    print(f"== 可自动化：第 4 轮能做的 {len(targets & full.have)} 项 MI 产物里，自动化做得出 {len(targets & auto.have)} 项")
    print(f"   做不出 {len(gap)} 项" + ("" if gap else "，通过"))
    for t in gap:
        print(f"   ✗ {t}  ←  {'; '.join(why(auto, t, recipes))}")
    print(f"== 自动检修（维护口）：核查 {maint_hosts} 座带耗损件设施及全部备件产线，缺口 {len(maint_errors)} 项" + ("" if maint_errors else "，通过"))
    for e in maint_errors:
        print(f"   ✗ {e}")
    print(f"== 自动采矿（固定式采掘机组）：核查结构、备件与 mining_targets 标签，缺口 {len(mining_errors)} 项" + ("" if mining_errors else "，通过"))
    for e in mining_errors:
        print(f"   ✗ {e}")
    manual, hand = [], 0
    for r in recipes:
        for n in r.needs:
            if n[0] == "process" and full.process_ok(n[1], n[2]) and not auto.auto_process_ok(n[1], n[2]):
                if n[1] == "mi:hand_crusher" and all(any(o in r2.outputs and r2 is not r and all(
                        m[0] != "process" or auto.auto_process_ok(m[1], m[2]) for m in r2.needs) for r2 in recipes) for o in r.outputs):
                    hand += 1
                    continue
                hs = hosts(n[1])
                miss = "; ".join(f"{h} 缺 {', '.join(missing_ports(h, n[2]))} 端口" for h in hs if missing_ports(h, n[2]))
                manual.append(f"   · {r.id}（{n[1]}）" + (f"：{miss}" if miss else ""))
    print(f"\n== 只能手动跑的工艺配方 {len(manual)} 条（产物另有自动路线就不算缺口）")
    print("\n".join(manual))
    if hand:
        print(f"   （另有 {hand} 条手摇破碎配方，产物都能在颚式破碎机里做，不列）")
    sys.exit(1 if (gap or maint_errors or mining_errors) else 0)


def why(w, target, recipes):
    out = []
    for r in recipes:
        if target not in r.outputs:
            continue
        miss = [" / ".join(o) for o in r.inputs if not w.any_ok(o)]
        for n in r.needs:
            if n[0] == "process" and not w.process_ok(n[1], n[2]):
                hs = [h for h in hosts(n[1]) if missing_ports(h, n[2])]
                miss.append(f"设施（{n[1]}" + (f"，{'、'.join(h + ' 缺 ' + ','.join(missing_ports(h, n[2])) + ' 端口' for h in hs)}" if hs else "")
                            + ("，只有手动设施" if n[1] in ("mi:hand_crusher",) else "") + "）")
        out.append(f"{r.id}: 缺 {', '.join(miss) or '?'}")
    return out[:2] or ["没有配方产出它"]


if __name__ == "__main__":
    main()
