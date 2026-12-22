"""控制面覆盖率检查（玩家自控无人工厂规格 §5.1 / M1）：
1. 每个内置控制回路（扫描全部结构 JSON 的 thermal/heater 参数 + 登记回路表）都实现了 ControlWritable，
   暴露可写的设定值 / 执行量以及只读 .auto。
2. 每个含 useItem / useItemOn 的方块与逻辑类都必须在清册里登记：
   - networked：手动配置项必须对应 ControlPoint / ControlWritable 数据点，且源码实际处理对应字段名；
   - wear_m2：易损件更换（待 M2 维护口改造）；
   - non_config：非配置交互（命名牌、装燃料、手工加工、书/程序卡写入、拆装一次性升级件等）。
   任何新增的未登记 useItem / useItemOn 都会让 CI 失败，防止出现新的「必须亲手点」的配置项。
"""
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
STRUCTURES = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "data", "mi", "mi", "structure")
SCAN_DIRS = [
    os.path.join(ROOT, "mi-machines", "src", "main", "java"),
    os.path.join(ROOT, "mi-logistics", "src", "main", "java"),
    os.path.join(ROOT, "mi-multiblock", "src", "main", "java"),
]

# 结构 JSON 的 logic 字段 → 对应 Java 类（相对仓库根）
LOGIC_CLASS_BY_TYPE = {
    "mi:research_lab": "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/ResearchLabLogic.java",
    "mi:process_machine": "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/ProcessMachineLogic.java",
    "mi:petrochemical_plant": "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/PetrochemicalPlantLogic.java",
    "mi:fluid_tank": "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/FluidTankLogic.java",
    "mi:steam_turbine": "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/SteamTurbineLogic.java",
    "mi:steam_engine": "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/SteamEngineLogic.java",
    "mi:gas_turbine": "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/GasTurbineLogic.java",
    "mi:copper_zinc_plant": "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/CopperZincPlantLogic.java",
}

# 内置控制回路登记表：logic → (必需可写字段集合, 必需只读数据点集合, 是否支持 defaultControllerOff)
CONTROL_LOOPS = {
    "mi:research_lab": (["LAB_TEST"], ["lab_run", "lab_pass", "lab_step", "lab_probe", "lab_value", "lab_metric"], False),
    "mi:process_machine": (["SP", "HEAT", "RELIEF"], ["sp", "heat", "auto", "relief"], True),
    "mi:petrochemical_plant": (["COIL_SP", "TOWER_SP", "TOWER_HEAT", "OPEN"], ["coil_sp", "tower_sp", "tower_heat", "auto", "tower_auto"], True),
    "mi:fluid_tank": (["SP", "HEAT", "RELIEF"], ["sp", "heat", "auto", "relief"], True),
    "mi:steam_turbine": (["SP", "OPEN", "OVERSPEED"], ["sp", "auto", "overspeed"], True),
    "mi:steam_engine": (["OPEN"], ["open", "auto"], True),
    "mi:gas_turbine": (["FUEL", "SP"], ["fuel", "sp", "auto"], True),
    "mi:copper_zinc_plant": (["SP", "HEAT"], ["sp", "heat", "auto"], True),
}

# 全仓库 useItem / useItemOn 清册：相对路径 → (类别, 说明或必需数据点列表)
# 类别：
#   "networked"  -> (category, required_interface, required_fields)
#   "wear_m2"    -> (category, note)   # M2 接维护口后改为 maintenance_port
#   "non_config" -> (category, note)
USE_ITEM_REGISTRY = {
    # 手动配置项（全部必须有对应数据点）
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/transport/FunnelBlock.java":
        ("networked", "ControlPoint", ["FILTER", "RUN"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/transport/ConveyorBlock.java":
        ("networked", "ControlPoint", ["FILTER", "DIVERT", "RUN"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/transport/RoboticArmBlock.java":
        ("networked", "ControlPoint", ["FILTER", "RUN"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/power/GearboxBlock.java":
        ("networked", "ControlPoint", ["RATIO", "EFFICIENCY", "MAX_TORQUE", "PART_TEMP", "PART_LIFE"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/power/ServiceBlock.java":
        ("non_config", "更换耗材需消耗实体零件，品质由零件决定"),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/power/BreakerBlock.java":
        ("networked", "ControlPoint", ["CLOSE", "OPEN", "SETTING", "CLOSED", "TRIPPED"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/PowerConversionLogic.java":
        ("networked", "ControlWritable", ["INVERTING", "FREQUENCY", "PHASE_OFFSET"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/SubstationLogic.java":
        ("networked", "ControlWritable", ["RECLOSE"]),
    "mi-logistics/src/main/java/io/github/muxue1230/mi/logistics/pipe/ValveBlock.java":
        ("networked", "DataLabeled", ["setOpening"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/power/WaterPumpBlock.java":
        ("networked", "ControlPoint", ["SPEED"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/power/GasCompressorBlock.java":
        ("networked", "ControlPoint", ["PRESSURE"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/power/SynchroscopeBlock.java":
        ("networked", "ControlPoint", ["CLOSE", "OPEN"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/power/PmuBlock.java":
        ("networked", "ControlPoint", ["PHASE"]),

    # 易损件更换（已通过 M2 维护口全自动化，校验实现 MaintenanceTarget）
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/ProcessMachineLogic.java":
        ("networked", "MaintenanceTarget", ["requestMaintenance"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/MachiningCenterLogic.java":
        ("networked", "MaintenanceTarget", ["requestMaintenance"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/SteamTurbineLogic.java":
        ("networked", "MaintenanceTarget", ["requestMaintenance"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/GasTurbineLogic.java":
        ("networked", "MaintenanceTarget", ["requestMaintenance"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/line/LineStationLogic.java":
        ("networked", "MaintenanceTarget", ["requestMaintenance", "ROLL"]),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/logic/MiningRigLogic.java":
        ("networked", "MaintenanceTarget", ["requestMaintenance", "X0", "MODE"]),

    # 非配置交互（命名牌、装料、书/程序卡、早期手动设施、通用转发）
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/transport/HandCrusherBlock.java":
        ("non_config", "T0 手动破碎台"),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/transport/AssemblyBenchBlock.java":
        ("non_config", "手工装配台"),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/power/HeaterBlock.java":
        ("non_config", "燃煤加热器装填燃料（热满停烧属物理保护）"),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/env/VentBlock.java":
        ("non_config", "仅命名牌设标签"),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/env/EnvironmentMonitorBlock.java":
        ("non_config", "仅命名牌设标签"),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/control/SensorBlock.java":
        ("non_config", "仅命名牌设标签"),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/control/BasicControllerBlock.java":
        ("non_config", "书与笔 / 程序卡写入程序"),
    "mi-machines/src/main/java/io/github/muxue1230/mi/machines/control/plc/PlcBlock.java":
        ("non_config", "命名牌、书/程序卡写入、安装硬件部件"),
    "mi-multiblock/src/main/java/io/github/muxue1230/mi/multiblock/block/ControllerBlock.java":
        ("non_config", "多方块控制器统一转发到 ControllerBlockEntity.useItem"),
    "mi-multiblock/src/main/java/io/github/muxue1230/mi/multiblock/block/ControllerBlockEntity.java":
        ("non_config", "多方块控制器命名牌设标签并委托给 StructureLogic.useItem"),
}

USE_ITEM_PATTERN = re.compile(r"\b(?:boolean\s+useItem|ItemInteractionResult\s+useItemOn)\s*\(")


def read_text(rel_path):
    full = os.path.join(ROOT, rel_path.replace("/", os.sep))
    with open(full, encoding="utf-8") as f:
        return f.read()


def check_control_loops():
    errors = []
    # 1. 扫描结构 JSON 中带 thermal / tower_heater / coil_heater / heater_target 的设施
    thermal_logics = set()
    for fn in sorted(os.listdir(STRUCTURES)):
        if not fn.endswith(".json"):
            continue
        with open(os.path.join(STRUCTURES, fn), encoding="utf-8") as f:
            data = json.load(f)
        params = data.get("parameters", {})
        if any(k in params for k in ("thermal", "tower_heater", "coil_heater", "heater_target")):
            logic = data.get("logic", "")
            thermal_logics.add((fn, logic))
            if logic not in CONTROL_LOOPS:
                errors.append(f"结构 {fn} 含热工参数但 logic={logic} 未登记在 CONTROL_LOOPS")

    # 2. 校验每条登记回路的源码实现
    for logic, (write_fields, read_points, need_default_off) in CONTROL_LOOPS.items():
        rel = LOGIC_CLASS_BY_TYPE.get(logic)
        if not rel or not os.path.exists(os.path.join(ROOT, rel.replace("/", os.sep))):
            errors.append(f"回路 {logic} 缺少对应源码文件 {rel}")
            continue
        src = read_text(rel)
        if "ControlWritable" not in src or "boolean writeControl(" not in src:
            errors.append(f"{rel}（{logic}）未实现 ControlWritable.writeControl")
        for field in write_fields:
            if f'"{field}"' not in src:
                errors.append(f"{rel}（{logic}）缺少可写字段 \"{field}\"")
        for pt in read_points:
            if f'"{pt}"' not in src:
                errors.append(f"{rel}（{logic}）缺少数据点 \"{pt}\"")
        if need_default_off and "defaultControllerOff" not in src:
            errors.append(f"{rel}（{logic}）未响应 MiServerConfig.defaultControllerOff()（NEW_OFF 配置）")

    return errors, len(thermal_logics)


def check_use_items():
    errors = []
    found = set()
    for base in SCAN_DIRS:
        for dp, _, fs in os.walk(base):
            for fn in fs:
                if not fn.endswith(".java"):
                    continue
                full = os.path.join(dp, fn)
                with open(full, encoding="utf-8") as f:
                    src = f.read()
                if USE_ITEM_PATTERN.search(src):
                    rel = os.path.relpath(full, ROOT).replace(os.sep, "/")
                    found.add(rel)

    for rel in sorted(found):
        if rel not in USE_ITEM_REGISTRY:
            errors.append(f"新增未登记的 useItem/useItemOn：{rel}（请接入数据点或登记到 tools/control_surface_check.py）")
            continue
        entry = USE_ITEM_REGISTRY[rel]
        if entry[0] == "networked":
            _, iface, fields = entry
            src = read_text(rel)
            if iface not in src:
                errors.append(f"{rel} 登记为 networked 但源码未实现/引用 {iface}")
            for field in fields:
                if field not in src:
                    errors.append(f"{rel} 缺少对应的控制点处理 {field}")

    for rel in sorted(USE_ITEM_REGISTRY):
        if rel not in found:
            errors.append(f"USE_ITEM_REGISTRY 中登记了不存在或已无 useItem 的文件：{rel}")

    return errors, len(found)


def main():
    loop_errors, thermal_count = check_control_loops()
    use_errors, use_count = check_use_items()
    errors = loop_errors + use_errors
    if errors:
        print("控制面检查失败：")
        for e in errors:
            print("  -", e)
        sys.exit(1)
    print(f"控制面检查通过：{len(CONTROL_LOOPS)} 类默认控制回路（覆盖 {thermal_count} 座含热工参数结构），{use_count} 处 useItem/useItemOn 全部在册。")


if __name__ == "__main__":
    main()
