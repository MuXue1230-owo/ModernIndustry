"""生成 MI Core 的客户端资源（占位贴图、方块状态、模型）。

用法（在仓库根目录）：  python tools/gen_assets.py
- 材料物品模型：读取 mi-material 的 data/*/mi/material/*.json，为每个自动生成的物品写一个继承形态模板的模型；
  形态模板贴图是灰度的，游戏里按材料颜色着色。新增材料后重新运行即可。
- 方块与工具贴图是程序生成的占位图，美术资源到位后直接覆盖同名 PNG。
需要 Pillow。
"""
import json
import os
import random
import zlib

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi")
MATERIAL_ASSETS = os.path.join(ROOT, "mi-material", "src", "main", "resources", "assets", "mi")
MATERIAL_DATA = os.path.join(ROOT, "mi-material", "src", "main", "resources", "data")
FORM_SUFFIX = {"dust": "_dust", "granule": "_granule", "ingot": "_ingot", "plate": "_plate", "rod": "_rod",
               "wire": "_wire", "pipe": "_pipe", "gear": "_gear", "scrap": "_scrap"}


def write_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def save(img, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)


def noise_tile(base, var, seed, border=None):
    rnd = random.Random(seed)
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            d = rnd.randint(-var, var)
            px[x, y] = tuple(max(0, min(255, c + d)) for c in base) + (255,)
    if border:
        dr = ImageDraw.Draw(img)
        dr.rectangle([0, 0, 15, 15], outline=border + (255,))
    return img


def bricks(seed):
    img = noise_tile((178, 96, 60), 10, seed)
    dr = ImageDraw.Draw(img)
    mortar = (205, 190, 170, 255)
    for y in (3, 7, 11, 15):
        dr.line([0, y, 15, y], fill=mortar)
    for i, y0 in enumerate((0, 4, 8, 12)):
        off = 0 if i % 2 == 0 else 4
        for x in range(off, 16, 8):
            dr.line([x, y0, x, y0 + 2], fill=mortar)
    return img


def frame(seed):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    dr = ImageDraw.Draw(img)
    steel = (120, 126, 134, 255)
    dr.rectangle([0, 0, 15, 15], outline=steel)
    dr.rectangle([1, 1, 14, 14], outline=(98, 104, 112, 255))
    dr.line([1, 1, 14, 14], fill=steel)
    dr.line([14, 1, 1, 14], fill=steel)
    return img


def glass():
    img = Image.new("RGBA", (16, 16), (170, 200, 215, 60))
    dr = ImageDraw.Draw(img)
    dr.rectangle([0, 0, 15, 15], outline=(110, 118, 126, 255))
    dr.line([3, 4, 6, 1], fill=(235, 245, 255, 160))
    dr.line([3, 8, 10, 1], fill=(235, 245, 255, 120))
    return img


def controller_front(seed):
    img = noise_tile((120, 126, 134), 6, seed, border=(80, 86, 94))
    dr = ImageDraw.Draw(img)
    dr.rectangle([3, 3, 12, 9], fill=(30, 40, 36, 255), outline=(60, 66, 70, 255))
    dr.line([4, 7, 6, 5], fill=(90, 220, 120, 255))
    dr.line([6, 5, 8, 7], fill=(90, 220, 120, 255))
    dr.line([8, 7, 11, 4], fill=(90, 220, 120, 255))
    for i, c in enumerate([(220, 60, 50), (230, 190, 60), (80, 200, 90)]):
        dr.point([4 + i * 3, 12], fill=c + (255,))
    return img


def gray_form(kind):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    dr = ImageDraw.Draw(img)
    hi, mid, lo = (255, 255, 255, 255), (200, 200, 200, 255), (130, 130, 130, 255)
    if kind == "ingot":
        dr.polygon([(2, 9), (5, 6), (14, 6), (11, 9)], fill=hi)
        dr.rectangle([2, 9, 11, 12], fill=mid)
        dr.polygon([(11, 9), (14, 6), (14, 9), (11, 12)], fill=lo)
    elif kind == "plate":
        dr.rectangle([2, 3, 13, 12], fill=mid, outline=lo)
        dr.line([3, 4, 12, 4], fill=hi)
    elif kind == "rod":
        dr.line([3, 13, 13, 3], fill=mid, width=2)
        dr.line([4, 13, 13, 4], fill=hi)
    elif kind == "wire":
        for i in range(4):
            dr.arc([2 + i, 2 + i, 13 - i, 13 - i], 0, 300, fill=hi if i % 2 else mid)
    elif kind == "pipe":
        dr.rectangle([2, 5, 13, 10], fill=mid, outline=lo)
        dr.ellipse([11, 5, 14, 10], fill=lo)
        dr.line([3, 6, 11, 6], fill=hi)
    elif kind == "gear":
        dr.ellipse([3, 3, 12, 12], fill=mid, outline=lo)
        for x, y in [(7, 1), (7, 13), (1, 7), (13, 7), (3, 3), (11, 3), (3, 11), (11, 11)]:
            dr.rectangle([x, y, x + 1, y + 1], fill=mid)
        dr.ellipse([6, 6, 9, 9], fill=(0, 0, 0, 0))
    elif kind == "dust":
        rnd = random.Random(7)
        for _ in range(60):
            x, y = rnd.randint(3, 12), rnd.randint(6, 13)
            dr.point([x, y], fill=rnd.choice([hi, mid, lo]))
    elif kind == "granule":
        for x, y in [(4, 9), (8, 6), (10, 10), (6, 12)]:
            dr.ellipse([x, y, x + 2, y + 2], fill=mid, outline=lo)
    elif kind == "scrap":
        dr.polygon([(2, 12), (6, 4), (9, 9), (13, 5), (12, 13)], fill=mid, outline=lo)
        dr.line([6, 5, 8, 9], fill=hi)
    return img


def wrench():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    dr = ImageDraw.Draw(img)
    steel, dark = (190, 196, 204, 255), (110, 116, 124, 255)
    dr.line([3, 13, 10, 6], fill=steel, width=2)
    dr.ellipse([9, 1, 15, 7], fill=steel, outline=dark)
    dr.rectangle([11, 2, 13, 4], fill=(0, 0, 0, 0))
    dr.line([2, 14, 4, 12], fill=(200, 60, 50, 255), width=2)
    return img


def blueprint():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    dr = ImageDraw.Draw(img)
    dr.rectangle([2, 2, 13, 13], fill=(40, 80, 170, 255), outline=(20, 40, 100, 255))
    for x in (5, 8, 11):
        dr.line([x, 3, x, 12], fill=(90, 140, 220, 255))
    dr.rectangle([4, 5, 10, 10], outline=(230, 240, 255, 255))
    dr.line([4, 5, 7, 3], fill=(230, 240, 255, 255))
    dr.line([10, 5, 12, 3], fill=(230, 240, 255, 255))
    return img


def port(seed, color):
    img = noise_tile((120, 126, 134), 6, seed, border=(80, 86, 94))
    dr = ImageDraw.Draw(img)
    dr.rectangle([4, 4, 11, 11], fill=(40, 44, 48, 255), outline=color + (255,))
    dr.rectangle([6, 6, 9, 9], fill=color + (255,))
    return img


def item_blob(seed, base, var, shape="lump"):
    rnd = random.Random(seed)
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    if shape == "ingot":
        # 和材料体系的锭同一个形状：取 mi-material 的灰度锭模板，按底色相乘（同游戏里物品染色的算法）
        tpl = Image.open(os.path.join(ROOT, "mi-material", "src", "main", "resources", "assets", "mi",
                                      "textures", "item", "material", "ingot.png")).convert("RGBA")
        tp = tpl.load()
        for y in range(16):
            for x in range(16):
                r, g, b, a = tp[x, y]
                if a:
                    d = rnd.randint(-var, var) // 3
                    px[x, y] = tuple(max(0, min(255, c * v // 255 + d)) for c, v in zip(base, (r, g, b))) + (a,)
        return img
    if shape == "rod":
        dr = ImageDraw.Draw(img)
        dr.line([3, 13, 12, 4], fill=base + (255,), width=3)
        dr.line([4, 13, 13, 4], fill=tuple(min(255, c + 40) for c in base) + (255,))
        return img
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 8.5
            r = 5.5 if shape == "lump" else 6.5
            if dx * dx / (r * r) + dy * dy / ((r - 1) * (r - 1)) <= 1 + rnd.uniform(-0.15, 0.1):
                if shape == "dust" and rnd.random() < 0.35:
                    continue
                d = rnd.randint(-var, var)
                px[x, y] = tuple(max(0, min(255, c + d)) for c in base) + (255,)
    return img


# 1.21.1 的方块战利品表：掉落自身
def self_drop(name):
    return {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"mi:{name}"}],
                                                  "conditions": [{"condition": "minecraft:survives_explosion"}]}]}


DATA = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "data")
CONTROLLERS = {"prototype_controller": (90, 220, 120), "blast_furnace_controller": (240, 120, 50),
               "hot_stove_controller": (240, 190, 80), "coke_oven_controller": (160, 110, 70),
               "jaw_crusher_controller": (200, 200, 90), "flotation_plant_controller": (90, 190, 200),
               "small_boiler_controller": (230, 90, 60), "large_boiler_controller": (250, 60, 40),
               "steam_turbine_controller": (120, 200, 250), "substation_controller": (250, 230, 80),
               "converter_controller": (250, 150, 60), "electric_arc_furnace_controller": (180, 120, 255),
               "caster_controller": (255, 120, 120), "rolling_stand_controller": (200, 200, 210),
               "flying_shear_controller": (240, 240, 120), "coiler_controller": (140, 230, 160),
               "fluid_tank_controller": (80, 180, 240)}
CONTROLLERS["copper_zinc_plant_controller"] = (230, 140, 80)
CONTROLLERS["acid_plant_controller"] = (230, 220, 90)
CONTROLLERS["electrolysis_plant_controller"] = (90, 220, 240)
CONTROLLERS["alumina_refinery_controller"] = (240, 240, 240)
CONTROLLERS["aluminum_smelter_controller"] = (200, 210, 230)
CONTROLLERS["machining_center_controller"] = (120, 170, 220)
CONTROLLERS["assembly_station_controller"] = (240, 200, 90)
CONTROLLERS["oil_pump_controller"] = (60, 50, 40)
CONTROLLERS["petrochemical_plant_controller"] = (230, 140, 60)
CONTROLLERS["chemical_reactor_controller"] = (130, 200, 130)
CONTROLLERS["brick_furnace_controller"] = (180, 90, 60)
CONTROLLERS["direct_reduction_furnace_controller"] = (200, 110, 90)
CONTROLLERS["hv_substation_controller"] = (90, 140, 240)
CONTROLLERS["crystal_puller_controller"] = (180, 190, 230)
CONTROLLERS["wafer_fab_controller"] = (120, 220, 230)
CONTROLLERS["battery_bank_controller"] = (110, 210, 110)
CONTROLLERS["gas_turbine_controller"] = (240, 160, 60)
CONTROLLERS["heat_recovery_boiler_controller"] = (220, 120, 90)
CONTROLLERS["precision_casting_controller"] = (230, 200, 150)
CONTROLLERS["flow_battery_controller"] = (70, 100, 210)
CONTROLLERS["ehv_substation_controller"] = (160, 100, 240)
CONTROLLERS["rectifier_station_controller"] = (220, 150, 50)
CONTROLLERS["inverter_station_controller"] = (70, 170, 120)
CONTROLLERS["grid_forming_inverter_controller"] = (40, 200, 160)
CONTROLLERS["dcdc_converter_controller"] = (230, 200, 70)
CONTROLLERS["hvdc_converter_station_controller"] = (60, 120, 230)
PORTS = {"item_input_port": (70, 130, 230), "item_output_port": (230, 140, 40),
         "fluid_input_port": (60, 200, 210), "fluid_output_port": (220, 70, 160),
         "lv_energy_port": (240, 220, 60), "shaft_port": (150, 110, 70),
         "creative_motor": (200, 60, 220), "creative_generator": (240, 80, 200),
         "lv_energy_output_port": (250, 240, 120), "mv_energy_port": (240, 160, 40),
         "mv_energy_output_port": (250, 200, 90), "shaft_output_port": (190, 140, 90),
         "electric_motor": (90, 170, 240), "air_blower": (170, 220, 240),
         "link_input_port": (120, 240, 120), "link_output_port": (240, 120, 240),
         "water_pump": (60, 120, 230), "hv_energy_port": (80, 130, 230), "hv_energy_output_port": (130, 170, 250),
         "ehv_energy_port": (150, 90, 230), "ehv_energy_output_port": (190, 140, 250)}
PORTS["seawater_pump"] = (40, 150, 170)
CONTROLLERS["heat_treatment_furnace_controller"] = (230, 120, 50)
CONTROLLERS["forge_press_controller"] = (170, 120, 90)
CONTROLLERS["drawing_bench_controller"] = (140, 170, 200)
CONTROLLERS["uhv_substation_controller"] = (230, 90, 140)
CONTROLLERS["flue_gas_scrubber_controller"] = (170, 170, 160)  # 环境工程
CONTROLLERS["water_treatment_plant_controller"] = (90, 160, 200)
CONTROLLERS["tailings_pond_controller"] = (150, 120, 90)
CONTROLLERS["cubic_press_controller"] = (120, 130, 150)  # 六面顶压机
CONTROLLERS["seawater_intake_controller"] = (70, 160, 170)  # 大型海水取水口
CONTROLLERS["reverse_engineering_lab_controller"] = (150, 110, 200)  # 逆向工程实验室
CONTROLLERS["steam_engine_controller"] = (160, 210, 100)  # 小型蒸汽机（T1 附属结构）
CONTROLLERS["steam_hammer_controller"] = (210, 120, 200)  # 蒸汽锤
PORTS["uhv_energy_port"] = (230, 90, 140)
PORTS["uhv_energy_output_port"] = (250, 150, 190)
PORTS["heat_port"] = (230, 100, 40)
# 流体管道：名字 → 贴图底色
PIPES = {"copper_fluid_pipe": (196, 112, 64), "steel_fluid_pipe": (130, 136, 146), "lined_fluid_pipe": (190, 90, 60),
         "insulated_steel_fluid_pipe": (196, 200, 204), "heat_traced_fluid_pipe": (200, 150, 120),
         "stainless_steel_fluid_pipe": (214, 218, 224), "high_pressure_pipe": (96, 100, 110)}
# 线路方块：名字 → (贴图底色, 是否传动轴)
LINES = {"lv_cable": ((200, 110, 60), False), "mv_cable": ((150, 70, 40), False), "hv_cable": ((70, 130, 230), False), "ehv_cable": ((150, 90, 230), False), "superconducting_cable": ((90, 200, 230), False), "shaft": ((150, 154, 160), True)}
LINES["uhv_cable"] = ((230, 90, 140), False)
LINES["heat_pipe"] = ((200, 110, 50), False)
ITEMS = {"coke": ((70, 72, 78), 14, "lump"), "coke_dust": ((60, 62, 66), 12, "dust"),
         "iron_concentrate": ((120, 70, 60), 16, "dust"), "slag": ((150, 140, 120), 18, "lump"),
         "carbon_electrode": ((50, 50, 54), 8, "rod"),
         "crushed_iron_ore": ((140, 110, 95), 20, "lump"), "iron_ore_slurry": ((110, 90, 80), 12, "dust"),
         "tailings": ((170, 160, 140), 14, "dust"), "quartz_sand": ((225, 215, 195), 12, "dust"),
         "ash": ((95, 92, 88), 12, "dust"), "steel_slag": ((110, 105, 100), 16, "lump"),
         "flat_roll": ((170, 175, 185), 8, "rod"), "groove_roll": ((150, 160, 175), 10, "rod"),
         "piercing_roll": ((130, 135, 150), 12, "rod")}
ITEMS["crushed_copper_ore"] = ((190, 120, 90), 20, "lump")
ITEMS["copper_concentrate"] = ((200, 110, 70), 16, "dust")
ITEMS["copper_anode"] = ((180, 90, 50), 10, "lump")
ITEMS["sphalerite"] = ((110, 100, 70), 20, "lump")
ITEMS["crushed_zinc_ore"] = ((140, 130, 100), 20, "lump")
ITEMS["zinc_concentrate"] = ((160, 160, 140), 14, "dust")
ITEMS["zinc_calcine"] = ((200, 195, 170), 12, "dust")
ITEMS["bauxite"] = ((180, 90, 60), 20, "lump")
ITEMS["crushed_bauxite"] = ((190, 110, 80), 18, "lump")
ITEMS["bauxite_concentrate"] = ((200, 130, 100), 14, "dust")
ITEMS["alumina"] = ((240, 240, 240), 8, "dust")
ITEMS["red_mud"] = ((150, 50, 40), 14, "dust")
ITEMS["fluorite"] = ((150, 110, 200), 20, "lump")
ITEMS["cryolite"] = ((230, 225, 215), 10, "lump")
ITEMS["carbon_anode"] = ((40, 40, 44), 6, "lump")
ITEMS["rock_salt"] = ((230, 210, 210), 14, "lump")
ITEMS["vanadium_titanium_slag"] = ((70, 60, 80), 16, "lump")
ITEMS["sulfur_concentrate"] = ((220, 200, 60), 12, "dust")
ITEMS["galena_concentrate"] = ((110, 110, 125), 12, "dust")
ITEMS["gallium_slag"] = ((150, 160, 170), 16, "lump")
ITEMS["vanadium_pentoxide"] = ((220, 150, 40), 12, "dust")
# 矿石：名字 → (斑点颜色, 掉落物)
ORES = {"sphalerite_ore": ((90, 80, 60), "mi:sphalerite"), "bauxite_ore": ((190, 100, 60), "mi:bauxite"),
        "fluorite_ore": ((150, 90, 200), "mi:fluorite"), "rock_salt_ore": ((235, 225, 225), "mi:rock_salt"),
        "chromite_ore": ((40, 36, 40), "mi:chromite"), "pentlandite_ore": ((196, 176, 96), "mi:pentlandite"),
        "cassiterite_ore": ((70, 50, 40), "mi:cassiterite"), "magnetite_ore": ((30, 30, 34), "mi:magnetite"),
        "hematite_ore": ((150, 50, 40), "mi:hematite"), "chalcopyrite_ore": ((200, 170, 60), "mi:chalcopyrite"),
        "bituminous_coal_ore": ((24, 22, 22), "mi:bituminous_coal"), "cryolite_ore": ((225, 232, 240), "mi:cryolite")}
# 难度曲线规格 4.6：深板岩变体（贴图用本体的矿簇叠在深板岩上）、下界硫矿床、末地铂族矿床。
# 追加在末尾，保持前面矿石的贴图种子不变。
for _n in list(ORES):
    ORES["deepslate_" + _n] = ORES[_n]
ORES["native_sulfur_ore"] = ((236, 214, 60), "mi:native_sulfur")
ORES["sperrylite_ore"] = ((196, 200, 210), "mi:sperrylite")
# 挖掘等级（规格 4.6，按莫氏硬度核对）：硫、闪锌矿、铝土矿、萤石、岩盐、烟煤、冰晶石 ≤ 4 用石镐；
# 磁铁矿、赤铁矿、锡石 5.5–7 和规格点名的黄铜矿用铁镐；规格点名的铬铁矿、镍黄铁矿（深部矿）和末地砷铂矿用钻石镐；
# 深板岩变体至少铁镐，铬铁矿、镍黄铁矿的深板岩变体仍是钻石镐。
ORE_TIER_IRON = {"magnetite_ore", "hematite_ore", "cassiterite_ore", "chalcopyrite_ore"}
ORE_TIER_DIAMOND = {"chromite_ore", "pentlandite_ore", "sperrylite_ore"}


def ore_tier(n):
    base = n[len("deepslate_"):] if n.startswith("deepslate_") else n
    if base in ORE_TIER_DIAMOND:
        return "diamond"
    if base in ORE_TIER_IRON or n.startswith("deepslate_"):
        return "iron"
    return "stone"

# 后加的单方块：名字 → (底色, "facing" | "small" | "cube")
SIMPLE_BLOCKS = {"basic_controller": ((70, 90, 110), "cube"), "programmable_controller": ((50, 70, 120), "cube"), "data_cable": ((80, 160, 220), "small"),
                 "temperature_sensor": ((220, 90, 60), "facing"), "pressure_sensor": ((90, 160, 220), "facing"),
                 "level_sensor": ((60, 200, 200), "facing"), "inventory_sensor": ((200, 160, 60), "facing"),
                 "power_sensor": ((230, 220, 70), "facing"), "flow_sensor": ((80, 170, 240), "facing"),
                 "rpm_sensor": ((240, 150, 50), "facing"), "counter_sensor": ((120, 220, 130), "facing"),
                 "structure_sensor": ((170, 180, 200), "facing"), "lv_breaker": ((200, 110, 60), "small"),
                 "mv_breaker": ((150, 70, 40), "small"), "hv_breaker": ((70, 130, 230), "small"), "ehv_breaker": ((150, 90, 230), "small"), "overvoltage_protector": ((230, 200, 60), "cube"),
                 "conveyor": ((60, 60, 66), "belt"), "sorter": ((90, 80, 120), "hfacing"), "robotic_arm": ((220, 150, 40), "hfacing"),
                 "item_funnel": ((190, 150, 70), "facing"), "factory_controller": ((40, 56, 90), "cube"),
                 "telemetry_board": ((70, 76, 86), "hfacing"),
                 "hand_assembly_bench": ((150, 110, 70), "cube"), "hand_crusher": ((120, 120, 120), "cube"),
                 "grid_tie_converter": ((60, 150, 120), "cube"), "power_coupler": ((200, 150, 60), "facing"),
                 "lv_dc_breaker": ((60, 110, 200), "small"), "mv_dc_breaker": ((60, 110, 200), "small"),
                 "hv_dc_breaker": ((60, 110, 200), "small"), "ehv_dc_breaker": ((60, 110, 200), "small"),
                 "rectifier_cabinet": ((220, 150, 50), "hfacing"), "inverter_cabinet": ((70, 170, 120), "hfacing"),
                 "dc_generator": ((210, 120, 60), "hfacing"), "power_valve": ((150, 150, 160), "cube"),
                 "synchroscope": ((230, 230, 220), "cube"), "sync_check_relay": ((60, 200, 120), "cube"),
                 "generator_protection": ((200, 60, 50), "cube")}
SIMPLE_BLOCKS["chunk_loader"] = ((90, 200, 170), "cube")
SIMPLE_BLOCKS["water_wheel"] = ((150, 110, 70), "cube")  # 水车、大水车：art_kinetic 画成木轮部件
SIMPLE_BLOCKS["large_water_wheel"] = ((150, 110, 70), "cube")
SIMPLE_BLOCKS["legacy_placeholder"] = ((200, 60, 200), "cube")  # 遗留占位方块：不掉自己，拆时掉旧数据里的物品
SIMPLE_BLOCKS["auto_builder"] = ((230, 180, 50), "cube")
SIMPLE_BLOCKS["cleanroom_controller"] = ((225, 230, 236), "hfacing")
for _n, _c in {"uhv_breaker": (230, 90, 140), "uhv_dc_breaker": (60, 110, 200), "flywheel": (120, 130, 150),
               "lv_supercapacitor": (60, 160, 200), "mv_supercapacitor": (40, 120, 200),
               "electric_heater": (220, 80, 40), "combustion_heater": (90, 60, 50)}.items():
    SIMPLE_BLOCKS[_n] = (_c, "small" if _n.endswith("breaker") else "cube")
# 传送带三档（快速、极速）：占位资源，mi_style 会覆盖成和普通传送带同款的模型
SIMPLE_BLOCKS["fast_conveyor"] = ((90, 80, 40), "belt")
SIMPLE_BLOCKS["express_conveyor"] = ((40, 70, 100), "belt")
SIMPLE_BLOCKS["gas_compressor"] = ((90, 150, 190), "hfacing")  # 气体压缩机
SIMPLE_BLOCKS["chimney"] = ((120, 110, 104), "cube")  # 烟囱（环境工程）
SIMPLE_BLOCKS["outfall"] = ((70, 110, 130), "cube")  # 排污口
SIMPLE_BLOCKS["environment_monitor"] = ((80, 170, 110), "cube")  # 环境监测仪
# 规格 4.4 阶段 4b：高量程 / 铂铑 / 光学测温，振动传感器（只追加在末尾，前面方块的纹理随机种子不变）
for _n, _c in {"high_temperature_sensor": (240, 140, 40), "ultra_high_temperature_sensor": (230, 230, 240), "pyrometer_sensor": (200, 120, 60),
               "vibration_sensor": (20, 90, 110), "precise_vibration_sensor": (40, 160, 170)}.items():
    SIMPLE_BLOCKS[_n] = (_c, "facing")
SIMPLE_BLOCKS["industrial_led_lamp"] = ((240, 240, 228), "cube")  # 工业 LED 灯
SIMPLE_BLOCKS["thermoelectric_generator"] = ((170, 90, 50), "cube")  # 温差发电模块
SIMPLE_BLOCKS["phasor_measurement_unit"] = ((50, 120, 150), "cube")  # 同步相量测量装置
SIMPLE_BLOCKS["microwave_relay"] = ((200, 205, 210), "facing")  # 微波中继
# 只在装了某个外部模组时才注册的兼容方块：战利品表加加载条件，挖掘标签写成可选
COMPAT_BLOCKS = {"power_coupler": "create"}
BLOCK_COLORS = {"sectioning_stage": (170, 190, 210), "microscopy_station": (230, 230, 210), "spectrometer": (150, 110, 200), "five_axis_spindle": (90, 150, 210), "high_density_battery_module": (120, 220, 150), "igbt_valve": (120, 125, 140), "safety_valve": (190, 60, 50), "intake_screen": (90, 170, 160), "iron_turbine_rotor": (110, 104, 100), "catalyst_bed": (200, 140, 50), "flotation_cell": (80, 170, 200), "magnetic_separator": (170, 60, 60), "eddy_current_separator": (200, 140, 60),
                "substation_breaker": (200, 110, 60), "energy_meter": (230, 220, 70),
                "assembly_robot": (230, 170, 60), "soldering_unit": (230, 120, 50), "test_bench": (80, 200, 160)}
ITEMS["hss_tool"] = ((180, 190, 200), 6, "rod")
ITEMS["machined_shaft"] = ((170, 175, 185), 6, "rod")
ITEMS["steel_ball"] = ((200, 205, 215), 6, "lump")
ITEMS["bearing"] = ((150, 155, 165), 8, "lump")
ITEMS["turbine_blade"] = ((190, 200, 215), 8, "rod")
ITEMS["bolt"] = ((120, 125, 135), 6, "rod")
ITEMS["motor_housing"] = ((130, 135, 145), 8, "lump")
ITEMS["pump_casing"] = ((110, 120, 140), 8, "lump")
ITEMS["motor_assembly"] = ((200, 120, 60), 10, "lump")
ITEMS["pump_assembly"] = ((70, 130, 200), 10, "lump")
ITEMS["circuit_board"] = ((60, 130, 70), 8, "lump")
ITEMS["electronic_component"] = ((60, 60, 70), 6, "lump")
ITEMS["control_board"] = ((40, 150, 90), 10, "lump")
ITEMS["prospector"] = ((200, 180, 60), 6, "rod")
ITEMS["polyethylene"] = ((235, 240, 245), 6, "dust")
ITEMS["polymerization_catalyst"] = ((160, 90, 160), 10, "dust")
ITEMS["synthetic_rubber"] = ((40, 40, 42), 6, "lump")
ITEMS["chromite"] = ((50, 46, 50), 20, "lump")
ITEMS["crushed_chromite"] = ((70, 64, 66), 18, "lump")
ITEMS["ferrochrome"] = ((150, 150, 160), 12, "lump")
ITEMS["pentlandite"] = ((180, 160, 90), 20, "lump")
ITEMS["crushed_nickel_ore"] = ((170, 160, 110), 18, "lump")
ITEMS["nickel_concentrate"] = ((190, 180, 130), 14, "dust")
ITEMS["sponge_iron"] = ((110, 100, 96), 20, "lump")
ITEMS["metallurgical_silicon"] = ((120, 124, 132), 14, "lump")
ITEMS["polysilicon"] = ((150, 156, 170), 10, "lump")
ITEMS["silicon_boule"] = ((90, 96, 110), 8, "rod")
ITEMS["silicon_wafer"] = ((110, 120, 150), 6, "lump")
ITEMS["integrated_circuit"] = ((40, 42, 46), 6, "lump")
ITEMS["advanced_control_board"] = ((30, 110, 140), 10, "lump")
ITEMS["ceramic_shell"] = ((230, 220, 200), 10, "lump")
ITEMS["superalloy_turbine_blade"] = ((180, 170, 150), 8, "rod")
ITEMS["titanium_sponge"] = ((170, 170, 178), 22, "lump")
ITEMS["superconducting_wire"] = ((120, 160, 220), 6, "rod")
# 材料与冶金：专属矿物（排在最后，免得前面物品的随机纹理种子变化）
ITEMS["cassiterite"] = ((80, 58, 46), 20, "lump")
ITEMS["magnetite"] = ((40, 40, 46), 18, "lump")
ITEMS["hematite"] = ((140, 52, 44), 20, "lump")
ITEMS["chalcopyrite"] = ((196, 166, 70), 22, "lump")
ITEMS["bituminous_coal"] = ((30, 28, 28), 14, "lump")
ITEMS["crushed_tin_ore"] = ((150, 140, 130), 18, "lump")
ITEMS["drawing_die"] = ((150, 155, 165), 8, "gear")
ITEMS["mixed_scrap"] = ((120, 110, 100), 24, "lump")
ITEMS["nonferrous_scrap"] = ((180, 140, 100), 22, "lump")
ITEMS["eaf_dust"] = ((110, 90, 80), 12, "dust")
ITEMS["network_monitor"] = ((60, 140, 200), 8, "rod")  # 手持网络监视器
ITEMS["program_card"] = ((60, 120, 70), 10, "plate")  # PLC 程序卡
ITEMS["gypsum"] = ((226, 222, 210), 14, "dust")  # 石膏
ITEMS["sludge"] = ((90, 80, 60), 16, "lump")  # 污泥
ITEMS["soil_conditioner"] = ((150, 120, 70), 12, "dust")  # 土壤改良剂
ITEMS["carbon_tool_steel_tool"] = ((120, 120, 128), 6, "rod")  # 放最后：贴图按序号取随机种子，插在中间会改掉后面所有贴图
ITEMS["native_sulfur"] = ((236, 214, 60), 22, "lump")  # 下界自然硫（规格 4.6）；同上，只往后加
ITEMS["sperrylite"] = ((190, 194, 204), 24, "lump")  # 末地砷铂矿
ITEMS["slag_powder"] = ((150, 150, 140), 12, "dust")  # 产出回流（规格 4.3）；同上，只往后加
ITEMS["cement"] = ((175, 175, 170), 14, "dust")
ITEMS["polypropylene"] = ((240, 236, 225), 6, "dust")
ITEMS["lead_ingot"] = ((95, 98, 115), 8, "ingot")
ITEMS["gallium"] = ((200, 205, 215), 10, "lump")
ITEMS["galvanized_steel_plate"] = ((190, 198, 205), 10, "plate")
ITEMS["bronze_bushing"] = ((184, 120, 60), 8, "gear")
ITEMS["rock_wool"] = ((140, 125, 105), 22, "dust")  # 原版材料进时代（规格 4.4）；同上，只往后加
ITEMS["quartz_crucible"] = ((235, 235, 240), 6, "gear")
ITEMS["diamond_dust"] = ((150, 230, 225), 14, "dust")
ITEMS["diamond_wire"] = ((170, 200, 205), 8, "rod")
ITEMS["gold_bonding_wire"] = ((240, 200, 60), 6, "rod")
ITEMS["pgm_matte"] = ((120, 120, 125), 18, "lump")
ITEMS["pt_rh_thermocouple"] = ((215, 215, 220), 6, "rod")
ITEMS["graphite"] = ((55, 55, 60), 10, "lump")
ITEMS["fe_ni_catalyst"] = ((150, 145, 130), 14, "dust")
ITEMS["industrial_diamond"] = ((210, 225, 230), 12, "lump")
ITEMS["crushed_wolframite"] = ((70, 60, 55), 16, "dust")  # 虚构材料现实化（规格 4.4）；同上，只往后加
ITEMS["tungsten_concentrate"] = ((60, 58, 62), 14, "dust")
ITEMS["ammonium_paratungstate"] = ((240, 240, 235), 10, "dust")
ITEMS["tungsten_oxide"] = ((215, 210, 90), 12, "dust")
ITEMS["tungsten_carbide_dust"] = ((80, 82, 88), 18, "dust")
ITEMS["carbide_tool"] = ((95, 98, 105), 8, "rod")
ITEMS["carbide_drawing_die"] = ((90, 92, 98), 6, "gear")
ITEMS["arc_contact"] = ((150, 110, 90), 8, "plate")
ITEMS["gan_led_chip"] = ((90, 120, 220), 6, "plate")
ITEMS["white_led"] = ((245, 245, 220), 8, "lump")
ITEMS["thermoelectric_leg"] = ((230, 150, 40), 10, "lump")
ITEMS["frequency_reference"] = ((60, 160, 140), 8, "plate")
ITEMS["quartz_lens"] = ((236, 228, 220), 6, "lump")
ITEMS["technical_dossier"] = ((60, 90, 150), 6, "plate")
ITEMS["high_speed_processor"] = ((40, 120, 90), 10, "plate")
ITEMS["deposit_survey_note"] = ((200, 180, 130), 8, "plate")
ITEMS["off_spec_alloy"] = ((150, 125, 95), 10, "ingot")  # 不合格合金锭（规格 2.5）；只往后加
LIQUIDS = ["coal_tar", "pine_oil", "flotation_reagent"]
LIQUIDS += ["crude_oil", "naphtha", "diesel", "fuel_oil", "heavy_oil", "light_oil_mix", "titanium_tetrachloride"]
LIQUIDS += ["sulfuric_acid", "brine", "caustic_soda", "molten_cryolite"]
LIQUIDS += ["trichlorosilane", "photoresist", "vanadium_electrolyte"]
LIQUIDS += ["cutting_fluid", "seawater"]  # 气体（蒸汽、煤气）没有方块和桶


def main():
    blocks = ["machine_casing", "refractory_bricks", "steel_frame", "insulation", "industrial_glass",
              "coke_oven_bricks", "limestone", "jaw_plate", "turbine_rotor", "copper_coil"] + ["agitator", "heating_jacket", "cooling_coil"] + ["lathe", "milling_machine", "drill_press", "grinder"] + ["catalyst_bed", "flotation_cell", "magnetic_separator", "substation_breaker", "energy_meter"] + ["eddy_current_separator"] + ["assembly_robot", "soldering_unit", "test_bench"] + ["hepa_filter", "battery_module", "cell_stack"] + ["clean_wall", "clean_glass"] + ["safety_valve"] + ["iron_turbine_rotor"] + ["intake_screen"] + ["sectioning_stage", "microscopy_station", "spectrometer", "five_axis_spindle", "high_density_battery_module", "igbt_valve"]
    tex = os.path.join(ASSETS, "textures", "block")
    save(noise_tile((120, 126, 134), 8, 1, border=(86, 92, 100)), os.path.join(tex, "machine_casing.png"))
    save(bricks(2), os.path.join(tex, "refractory_bricks.png"))
    save(frame(3), os.path.join(tex, "steel_frame.png"))
    save(noise_tile((222, 210, 170), 14, 4), os.path.join(tex, "insulation.png"))
    save(glass(), os.path.join(tex, "industrial_glass.png"))
    save(noise_tile((228, 232, 236), 3, 70, border=(176, 184, 192)), os.path.join(tex, "clean_wall.png"))
    cg = glass()
    ImageDraw.Draw(cg).rectangle([0, 0, 15, 15], outline=(220, 226, 232, 255))
    save(cg, os.path.join(tex, "clean_glass.png"))
    cob = bricks(6)
    cob = Image.blend(cob, Image.new("RGBA", (16, 16), (90, 60, 45, 255)), 0.45)
    save(cob, os.path.join(tex, "coke_oven_bricks.png"))
    save(noise_tile((196, 188, 160), 12, 7), os.path.join(tex, "limestone.png"))
    save(noise_tile((92, 96, 104), 10, 8, border=(60, 62, 68)), os.path.join(tex, "jaw_plate.png"))
    save(frame(9), os.path.join(tex, "turbine_rotor.png"))
    save(noise_tile((196, 112, 64), 16, 10, border=(120, 70, 40)), os.path.join(tex, "copper_coil.png"))
    save(controller_front(5), os.path.join(tex, "prototype_controller_front.png"))
    save(wrench(), os.path.join(ASSETS, "textures", "item", "wrench.png"))
    save(blueprint(), os.path.join(ASSETS, "textures", "item", "engineering_blueprint.png"))

    # 后加的方块：配了颜色就用，没配就按名字取一个稳定的颜色
    for i, b in enumerate(blocks):
        if not os.path.exists(os.path.join(tex, f"{b}.png")):
            rgb = BLOCK_COLORS.get(b, tuple(60 + (zlib.crc32(b.encode()) >> k) % 150 for k in (0, 8, 16)))
            save(noise_tile(rgb, 12, 60 + i, border=tuple(max(0, c - 50) for c in rgb)), os.path.join(tex, f"{b}.png"))

    for b in blocks:
        model = {"parent": "minecraft:block/cube_all", "textures": {"all": f"mi:block/{b}"}}
        if b in ("industrial_glass", "steel_frame", "clean_glass"):
            model["render_type"] = "minecraft:cutout"
        write_json(os.path.join(ASSETS, "models", "block", f"{b}.json"), model)
        write_json(os.path.join(ASSETS, "blockstates", f"{b}.json"), {"variants": {"": {"model": f"mi:block/{b}"}}})
        write_json(os.path.join(ASSETS, "models", "item", f"{b}.json"), {"parent": f"mi:block/{b}"})

    for i, (c, color) in enumerate(CONTROLLERS.items()):
        img = controller_front(5)
        dr = ImageDraw.Draw(img)
        dr.line([4, 7, 6, 5], fill=color + (255,))
        dr.line([6, 5, 8, 7], fill=color + (255,))
        dr.line([8, 7, 11, 4], fill=color + (255,))
        save(img, os.path.join(tex, f"{c}_front.png"))
        side = "mi:block/coke_oven_bricks" if c == "coke_oven_controller" else \
            "mi:block/refractory_bricks" if c in ("blast_furnace_controller", "hot_stove_controller", "converter_controller", "electric_arc_furnace_controller") else "mi:block/machine_casing"
        write_json(os.path.join(ASSETS, "models", "block", f"{c}.json"), {
            "parent": "minecraft:block/orientable",
            "textures": {"top": side, "front": f"mi:block/{c}_front", "side": side}})
        write_json(os.path.join(ASSETS, "blockstates", f"{c}.json"), {"variants": {
            f"facing={f}": ({"model": f"mi:block/{c}", "y": y} if y else {"model": f"mi:block/{c}"})
            for f, y in [("north", 0), ("east", 90), ("south", 180), ("west", 270)]}})
        write_json(os.path.join(ASSETS, "models", "item", f"{c}.json"), {"parent": f"mi:block/{c}"})
    for i, (pname, color) in enumerate(PORTS.items()):
        save(port(20 + i, color), os.path.join(tex, f"{pname}.png"))
        write_json(os.path.join(ASSETS, "models", "block", f"{pname}.json"),
                   {"parent": "minecraft:block/cube_all", "textures": {"all": f"mi:block/{pname}"}})
        write_json(os.path.join(ASSETS, "blockstates", f"{pname}.json"), {"variants": {"": {"model": f"mi:block/{pname}"}}})
        write_json(os.path.join(ASSETS, "models", "item", f"{pname}.json"), {"parent": f"mi:block/{pname}"})
    for i, (iname, (base, var, shape)) in enumerate(ITEMS.items()):
        save(item_blob(30 + i, base, var, shape), os.path.join(ASSETS, "textures", "item", f"{iname}.png"))
        write_json(os.path.join(ASSETS, "models", "item", f"{iname}.json"),
                   {"parent": "minecraft:item/generated", "textures": {"layer0": f"mi:item/{iname}"}})

    for i, (ln, (base, is_shaft)) in enumerate(LINES.items()):
        save(noise_tile(base, 10, 40 + i, border=tuple(max(0, c - 40) for c in base)), os.path.join(tex, f"{ln}.png"))
        lo, hi = (6, 10) if is_shaft else (5, 11)
        frm, to = ([lo, 0, lo], [hi, 16, hi]) if is_shaft else ([lo, lo, lo], [hi, hi, hi])
        faces = {f: {"texture": "#all"} for f in ("north", "south", "east", "west", "up", "down")}
        write_json(os.path.join(ASSETS, "models", "block", f"{ln}.json"), {
            "parent": "minecraft:block/block", "textures": {"all": f"mi:block/{ln}", "particle": f"mi:block/{ln}"},
            "elements": [{"from": frm, "to": to, "faces": faces}]})
        rot = {"x": {"x": 90, "y": 90}, "y": {}, "z": {"x": 90}} if is_shaft else {"x": {}, "y": {}, "z": {}}
        write_json(os.path.join(ASSETS, "blockstates", f"{ln}.json"), {"variants": {
            f"axis={a}": dict({"model": f"mi:block/{ln}"}, **r) for a, r in rot.items()}})
        write_json(os.path.join(ASSETS, "models", "item", f"{ln}.json"), {"parent": f"mi:block/{ln}"})

    for i, (pn, base) in enumerate(PIPES.items()):
        save(noise_tile(base, 10, 60 + i, border=tuple(max(0, c - 40) for c in base)), os.path.join(tex, f"{pn}.png"))
        faces = {f: {"texture": "#all"} for f in ("north", "south", "east", "west", "up", "down")}
        write_json(os.path.join(ASSETS, "models", "block", f"{pn}.json"), {
            "parent": "minecraft:block/block", "textures": {"all": f"mi:block/{pn}", "particle": f"mi:block/{pn}"},
            "elements": [{"from": [4, 4, 4], "to": [12, 12, 12], "faces": faces}]})
        write_json(os.path.join(ASSETS, "blockstates", f"{pn}.json"), {"variants": {"": {"model": f"mi:block/{pn}"}}})
        write_json(os.path.join(ASSETS, "models", "item", f"{pn}.json"), {"parent": f"mi:block/{pn}"})

    # 齿轮箱：正面（输出）用控制器面板风格，六个朝向
    img = controller_front(70)
    ImageDraw.Draw(img).ellipse([4, 4, 11, 11], outline=(200, 200, 90, 255))
    save(img, os.path.join(tex, "gearbox_front.png"))
    write_json(os.path.join(ASSETS, "models", "block", "gearbox.json"), {
        "parent": "minecraft:block/orientable_vertical",
        "textures": {"front": "mi:block/gearbox_front", "side": "mi:block/machine_casing"}})
    write_json(os.path.join(ASSETS, "blockstates", "gearbox.json"), {"variants": {
        f"facing={f}": dict({"model": "mi:block/gearbox"}, **r) for f, r in {
            "up": {}, "down": {"x": 180}, "north": {"x": 90}, "south": {"x": 90, "y": 180},
            "east": {"x": 90, "y": 90}, "west": {"x": 90, "y": 270}}.items()}})
    write_json(os.path.join(ASSETS, "models", "item", "gearbox.json"), {"parent": "mi:block/gearbox"})

    # 阀门：正面（输出）画手轮，六个朝向
    img = controller_front(40)
    d = ImageDraw.Draw(img)
    d.ellipse([3, 3, 12, 12], outline=(220, 60, 60, 255))
    d.line([7, 3, 7, 12], fill=(220, 60, 60, 255))
    d.line([3, 7, 12, 7], fill=(220, 60, 60, 255))
    save(img, os.path.join(tex, "valve_front.png"))
    write_json(os.path.join(ASSETS, "models", "block", "valve.json"), {
        "parent": "minecraft:block/orientable_vertical",
        "textures": {"front": "mi:block/valve_front", "side": "mi:block/steel_fluid_pipe"}})
    write_json(os.path.join(ASSETS, "blockstates", "valve.json"), {"variants": {
        f"facing={f}": dict({"model": "mi:block/valve"}, **r) for f, r in {
            "up": {}, "down": {"x": 180}, "north": {"x": 90}, "south": {"x": 90, "y": 180},
            "east": {"x": 90, "y": 90}, "west": {"x": 90, "y": 270}}.items()}})
    write_json(os.path.join(ASSETS, "models", "item", "valve.json"), {"parent": "mi:block/valve"})

    # 后加的单方块：六向朝向（正面单独贴图）、细小方块（线缆类）、普通方块
    for i, (n, (rgb, kind)) in enumerate(SIMPLE_BLOCKS.items()):
        border = tuple(max(0, c - 50) for c in rgb)
        save(noise_tile(rgb, 10, 80 + i, border=border), os.path.join(tex, f"{n}.png"))
        if kind == "facing":
            img = controller_front(80 + i)
            ImageDraw.Draw(img).rectangle([5, 5, 10, 10], outline=rgb + (255,))
            save(img, os.path.join(tex, f"{n}_front.png"))
            write_json(os.path.join(ASSETS, "models", "block", f"{n}.json"), {
                "parent": "minecraft:block/orientable_vertical",
                "textures": {"front": f"mi:block/{n}_front", "side": f"mi:block/{n}"}})
            write_json(os.path.join(ASSETS, "blockstates", f"{n}.json"), {"variants": {
                f"facing={f}": dict({"model": f"mi:block/{n}"}, **r) for f, r in {
                    "up": {}, "down": {"x": 180}, "north": {"x": 90}, "south": {"x": 90, "y": 180},
                    "east": {"x": 90, "y": 90}, "west": {"x": 90, "y": 270}}.items()}})
        elif kind in ("belt", "hfacing"):
            img = controller_front(80 + i)
            ImageDraw.Draw(img).line([(8, 3), (8, 12)], fill=(240, 240, 240, 255))
            ImageDraw.Draw(img).line([(5, 6), (8, 3), (11, 6)], fill=(240, 240, 240, 255))
            save(img, os.path.join(tex, f"{n}_front.png"))
            if kind == "belt":
                side = {"texture": "#side"}
                model = {"parent": "minecraft:block/block", "textures": {"top": f"mi:block/{n}_front", "side": f"mi:block/{n}",
                                                                          "particle": f"mi:block/{n}"},
                         "elements": [{"from": [0, 0, 0], "to": [16, 4, 16], "faces": {
                             "up": {"texture": "#top"}, "down": side, "north": side, "south": side, "east": side, "west": side}}]}
            else:
                model = {"parent": "minecraft:block/cube", "textures": {"up": f"mi:block/{n}_front", "down": f"mi:block/{n}",
                         "north": f"mi:block/{n}", "south": f"mi:block/{n}", "east": f"mi:block/{n}", "west": f"mi:block/{n}",
                         "particle": f"mi:block/{n}"}}
            write_json(os.path.join(ASSETS, "models", "block", f"{n}.json"), model)
            # 贴图箭头朝上（-z 方向，即北），按朝向旋转
            write_json(os.path.join(ASSETS, "blockstates", f"{n}.json"), {"variants": {
                f"facing={f}": dict({"model": f"mi:block/{n}"}, **({"y": y} if y else {}))
                for f, y in {"north": 0, "east": 90, "south": 180, "west": 270}.items()}})
        elif kind == "small":
            faces = {f: {"texture": "#all"} for f in ("north", "south", "east", "west", "up", "down")}
            write_json(os.path.join(ASSETS, "models", "block", f"{n}.json"), {
                "parent": "minecraft:block/block", "textures": {"all": f"mi:block/{n}", "particle": f"mi:block/{n}"},
                "elements": [{"from": [5, 5, 5], "to": [11, 11, 11], "faces": faces}]})
            write_json(os.path.join(ASSETS, "blockstates", f"{n}.json"), {"variants": {"": {"model": f"mi:block/{n}"}}})
        else:
            write_json(os.path.join(ASSETS, "models", "block", f"{n}.json"),
                       {"parent": "minecraft:block/cube_all", "textures": {"all": f"mi:block/{n}"}})
            write_json(os.path.join(ASSETS, "blockstates", f"{n}.json"), {"variants": {"": {"model": f"mi:block/{n}"}}})
        write_json(os.path.join(ASSETS, "models", "item", f"{n}.json"), {"parent": f"mi:block/{n}"})

    # 可放置的液体：方块状态 + 只有粒子贴图的模型（渲染由流体本身负责）；桶用 NeoForge 的流体容器模型
    liquids = list(LIQUIDS)
    for ns in os.listdir(MATERIAL_DATA):
        mdir = os.path.join(MATERIAL_DATA, ns, "mi", "material")
        if os.path.isdir(mdir):
            for fn in sorted(os.listdir(mdir)):
                with open(os.path.join(mdir, fn), encoding="utf-8") as f:
                    if "mi:molten" in json.load(f).get("forms", []):
                        liquids.append("molten_" + fn[:-5])
    for lq in liquids:
        write_json(os.path.join(ASSETS, "models", "block", f"{lq}.json"), {"textures": {"particle": "minecraft:block/water_still"}})
        write_json(os.path.join(ASSETS, "blockstates", f"{lq}.json"), {"variants": {"": {"model": f"mi:block/{lq}"}}})
        write_json(os.path.join(ASSETS, "models", "item", f"{lq}_bucket.json"),
                   {"parent": "neoforge:item/bucket", "loader": "neoforge:fluid_container", "fluid": f"mi:{lq}"})

    # 矿石：石头底 + 彩色斑点；掉落矿物（时运加成，精准采集掉矿石本身）
    for i, (n, (spot, drop)) in enumerate(ORES.items()):
        rnd = random.Random(500 + i)
        img = noise_tile((125, 125, 125), 14, 500 + i)
        px = img.load()
        for _ in range(7):
            x, y = rnd.randint(1, 13), rnd.randint(1, 13)
            for dx, dy in ((0, 0), (1, 0), (0, 1), (1, 1)):
                if rnd.random() < 0.85:
                    px[x + dx, y + dy] = tuple(max(0, min(255, c + rnd.randint(-20, 20))) for c in spot) + (255,)
        # 深板岩变体没有自己的贴图，用本体的（mi_style 再把底换成深板岩）
        texname = n[len("deepslate_"):] if n.startswith("deepslate_") else n
        if texname == n:
            save(img, os.path.join(tex, f"{n}.png"))
        write_json(os.path.join(ASSETS, "models", "block", f"{n}.json"),
                   {"parent": "minecraft:block/cube_all", "textures": {"all": f"mi:block/{texname}"}})
        write_json(os.path.join(ASSETS, "blockstates", f"{n}.json"),
                   {"variants": {f"grade={g}": {"model": f"mi:block/{n}"} for g in (1, 2, 3)}})
        write_json(os.path.join(ASSETS, "models", "item", f"{n}.json"), {"parent": f"mi:block/{n}"})
        silk = {"condition": "minecraft:match_tool", "predicate": {"predicates": {"minecraft:enchantments": [
            {"enchantments": "minecraft:silk_touch", "levels": {"min": 1}}]}}}
        # 品位决定掉落：贫矿平均 0.7、中品位 1、富矿 1.5 份矿物，再叠加时运；精准采集保留品位
        counts = {1: {"type": "minecraft:binomial", "n": 2, "p": 0.35}, 2: 1, 3: {"type": "minecraft:uniform", "min": 1, "max": 2}}
        children = [{"type": "minecraft:item", "name": f"mi:{n}", "conditions": [silk], "functions": [
            {"function": "minecraft:copy_state", "block": f"mi:{n}", "properties": ["grade"]}]}]
        for g, c in counts.items():
            children.append({"type": "minecraft:item", "name": drop, "conditions": [
                {"condition": "minecraft:block_state_property", "block": f"mi:{n}", "properties": {"grade": str(g)}}],
                "functions": [{"function": "minecraft:set_count", "count": c},
                              {"function": "minecraft:apply_bonus", "enchantment": "minecraft:fortune", "formula": "minecraft:ore_drops"},
                              {"function": "minecraft:explosion_decay"}]})
        write_json(os.path.join(DATA, "mi", "loot_table", "blocks", f"{n}.json"), {"type": "minecraft:block", "pools": [{
            "rolls": 1, "bonus_rolls": 0, "entries": [{"type": "minecraft:alternatives", "children": children}]}]})
    for tier in ("stone", "iron", "diamond"):
        write_json(os.path.join(DATA, "minecraft", "tags", "block", f"needs_{tier}_tool.json"),
                   {"values": [f"mi:{n}" for n in ORES if ore_tier(n) == tier]})
    # c:ores 等通用标签由 tools/unify.py 写

    # 战利品表与挖掘工具标签
    drops = blocks + list(CONTROLLERS) + list(PORTS) + list(LINES) + list(PIPES) + ["gearbox", "valve", "dot_matrix_display"] + list(SIMPLE_BLOCKS)
    drops = [d for d in drops if d != "legacy_placeholder"]
    for b in drops:
        loot = self_drop(b)
        if b in COMPAT_BLOCKS:
            loot = {"neoforge:conditions": [{"type": "neoforge:mod_loaded", "modid": COMPAT_BLOCKS[b]}], **loot}
        write_json(os.path.join(DATA, "mi", "loot_table", "blocks", f"{b}.json"), loot)
    write_json(os.path.join(DATA, "minecraft", "tags", "block", "mineable", "pickaxe.json"),
               {"values": [{"id": f"mi:{b}", "required": False} if b in COMPAT_BLOCKS else f"mi:{b}"
                           for b in drops + list(ORES) if b not in ("hand_assembly_bench",)]})
    write_json(os.path.join(DATA, "minecraft", "tags", "block", "mineable", "axe.json"), {"values": ["mi:hand_assembly_bench"]})
    # 洁净室的墙：泛洪碰到这些方块就停（门开着算漏）
    write_json(os.path.join(DATA, "mi", "tags", "block", "cleanroom_walls.json"), {"values": [
        "mi:clean_wall", "mi:clean_glass", "mi:hepa_filter", "mi:cleanroom_controller", "minecraft:iron_door", "minecraft:iron_trapdoor"]})
    write_json(os.path.join(ASSETS, "models", "item", "wrench.json"),
               {"parent": "minecraft:item/handheld", "textures": {"layer0": "mi:item/wrench"}})
    write_json(os.path.join(ASSETS, "models", "item", "engineering_blueprint.json"),
               {"parent": "minecraft:item/generated", "textures": {"layer0": "mi:item/engineering_blueprint"}})

    # 材料形态模板与物品模型
    import art_forms  # noqa: E402
    for form in FORM_SUFFIX:
        save(art_forms.form(form) or gray_form(form),  # 手画模板（tools/art_forms.py）
             os.path.join(MATERIAL_ASSETS, "textures", "item", "material", f"{form}.png"))
        write_json(os.path.join(MATERIAL_ASSETS, "models", "item", "material", f"{form}.json"),
                   {"parent": "minecraft:item/generated", "textures": {"layer0": f"mi:item/material/{form}"}})
    count = 0
    for ns in os.listdir(MATERIAL_DATA):
        mdir = os.path.join(MATERIAL_DATA, ns, "mi", "material")
        if not os.path.isdir(mdir):
            continue
        for fn in sorted(os.listdir(mdir)):
            if not fn.endswith(".json"):
                continue
            name = fn[:-5]
            with open(os.path.join(mdir, fn), encoding="utf-8") as f:
                data = json.load(f)
            existing = data.get("existing_items", {})
            for form_id in data["forms"]:
                form = form_id.split(":")[1]
                if form not in FORM_SUFFIX or form_id in existing:
                    continue
                write_json(os.path.join(ROOT, "mi-material", "src", "main", "resources", "assets", ns, "models", "item",
                                        f"{name}{FORM_SUFFIX[form]}.json"), {"parent": f"mi:item/material/{form}"})
                count += 1
    # 现代工业风格外观：覆盖上面的占位贴图和模型，再删掉没有模型引用的旧贴图
    import art_compat  # noqa: E402
    import mi_style
    styled = mi_style.apply(ASSETS, CONTROLLERS, {n: spot for n, (spot, _) in ORES.items()})
    art_compat.paint(tex, ASSETS, write_json)  # 兼容方块的手绘贴图
    import art_acdc  # noqa: E402
    art_acdc.paint(tex, ASSETS, write_json)  # 交直流电网新增方块
    import art_kinetic  # noqa: E402
    art_kinetic.apply(mi_style.Writer(ASSETS))  # 会动的方块：静止模型 + 动画部件模型
    import art_machines_anim  # noqa: E402
    art_machines_anim.apply(mi_style.Writer(ASSETS))  # 单方块机器的动画部件
    import art_multiblock_anim  # noqa: E402
    art_multiblock_anim.apply(mi_style.Writer(ASSETS))  # 多方块运动件、机床和搅拌器模块
    import art_items  # noqa: E402
    from art_items.plc import FACTORY_BLOCKS
    from art_hand import draw
    for name, (grid, pal) in FACTORY_BLOCKS.items():
        save(draw(grid, pal), os.path.join(ASSETS, "textures", "block", name + ".png"))
    print(f"手绘物品贴图 {art_items.apply(ROOT)} 张")  # 覆盖 item_blob 生成的占位色块
    for stale in ("electric_motor_running", "air_blower_running"):  # 改由渲染器转动，不再用动画贴图换模型
        p = os.path.join(ASSETS, "models", "block", stale + ".json")
        if os.path.exists(p):
            os.remove(p)
    used = set()
    mdir = os.path.join(ASSETS, "models")
    for sub in ("block", "item"):
        for fn in os.listdir(os.path.join(mdir, sub)):
            with open(os.path.join(mdir, sub, fn), encoding="utf-8") as f:
                for v in json.load(f).get("textures", {}).values():
                    if v.startswith("mi:block/"):
                        used.add(v[len("mi:block/"):])
    removed = 0
    for fn in os.listdir(tex):
        if fn.endswith(".png") and fn[:-4] not in used and "_ctm_" not in fn:  # 连接纹理由客户端代码引用
            os.remove(os.path.join(tex, fn))
            removed += 1
    print(f"现代风格外观：{styled} 个方块，删除旧贴图 {removed} 张")
    print(f"已生成方块 {len(blocks) + len(CONTROLLERS) + len(PORTS)} 个、液体 {len(liquids)} 种、材料物品模型 {count} 个")


if __name__ == "__main__":
    main()
