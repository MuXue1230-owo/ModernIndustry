"""第三批动画：多方块的运动件（蒸汽锤锤头、蒸汽机飞轮）、带动画的模块（车、铣、钻、磨床，搅拌器）和汽轮机转子级。

多方块的部件由控制器的渲染器画：坐标以控制器为原点、正面朝北，+z 是结构里面（控制器后面）。
模块没有朝向：方块模型是机床本体，刀具 / 卡盘 / 砂轮 / 桨叶是部件，结构运行时转。
"""
import math

import mi_style as ms
from mi_style import STEEL, STEEL_LT, STEEL_DK, GRAPHITE, GRAPHITE_DK, new, brushed, bevel, fill, circle, c4, tint, bolt
from art_kinetic import box, polar, ring, t_cast, t_hub, t_disc_face, t_disc_rim
from art_machines_anim import emit

MB = "mi:block/"
PAINT = (92, 124, 146)     # 机床漆：蓝灰
ACCENT = (120, 170, 220)


# ---------------------------------------------------------------- 贴图
def t_paint(seed, color=PAINT, stripe=True):
    img = new()
    brushed(img, (0, 0, 15, 15), color, seed, var=2)
    bevel(img, (0, 0, 15, 15), hi=18, lo=-28)
    if stripe:
        fill(img, (1, 2, 14, 2), tint(ACCENT, -10))
    return img


def t_ways():
    """导轨 / 工作台面：磨光钢，两道 T 形槽。"""
    img = new()
    brushed(img, (0, 0, 15, 15), STEEL_LT, 201, var=2)
    for y in (4, 11):
        fill(img, (0, y, 15, y), GRAPHITE)
    bevel(img, (0, 0, 15, 15), hi=20, lo=-22)
    return img


def t_chuck_face():
    """三爪卡盘端面：钢盘 + 三道爪槽 + 一道黄色标记。"""
    img = new()
    brushed(img, (0, 0, 15, 15), STEEL, 202, var=3)
    circle(img, 7.5, 7.5, 6.2, 7.6, STEEL_DK)
    px = img.load()
    for a in (90, 210, 330):
        for r in range(2, 7):
            x = int(round(7.5 + r * math.cos(math.radians(a))))
            y = int(round(7.5 - r * math.sin(math.radians(a))))
            px[x, y] = c4(GRAPHITE_DK)
    circle(img, 7.5, 7.5, 0, 1.4, GRAPHITE)
    fill(img, (12, 7, 14, 8), ms.SAFETY)
    return img


def t_stock():
    """工件：黄铜色棒料。"""
    img = new()
    brushed(img, (0, 0, 15, 15), (206, 168, 92), 203, var=4)
    bevel(img, (0, 0, 15, 15), hi=24, lo=-24)
    return img


def t_tool():
    """刀具 / 钻头：深色高速钢，一道亮刃。"""
    img = new()
    brushed(img, (0, 0, 15, 15), GRAPHITE, 204, var=2)
    for i in range(16):
        img.load()[i, (i * 2) % 16] = c4(STEEL_LT)
    return img


def t_wheel_face():
    """砂轮端面：灰褐色磨料颗粒 + 中间法兰 + 一道深色标记。"""
    import random
    rnd = random.Random(205)
    img = new()
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = c4(tint((150, 136, 116), rnd.randint(-14, 14)))
    circle(img, 7.5, 7.5, 0, 3.0, STEEL)
    circle(img, 7.5, 7.5, 0, 1.2, GRAPHITE_DK)
    fill(img, (7, 0, 8, 4), (96, 80, 66))
    return img


def t_wheel_rim():
    import random
    rnd = random.Random(206)
    img = new()
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = c4(tint((140, 126, 108), rnd.randint(-16, 16)))
    return img


def t_ram():
    """锤头：深色锻钢，两侧黄黑警示条。"""
    img = new()
    brushed(img, (0, 0, 15, 15), (70, 76, 84), 207, var=3)
    ms.hazard(img, (0, 11, 15, 13))
    bevel(img, (0, 0, 15, 15), hi=20, lo=-34)
    return img


def t_blade():
    img = new()
    brushed(img, (0, 0, 15, 15), (180, 186, 194), 208, var=3)
    bevel(img, (0, 0, 15, 15), hi=24, lo=-30)
    return img


def t_turbine_blade(iron=False):
    """动叶：锻钢亮钢；铁转子偏锈色。"""
    img = new()
    brushed(img, (0, 0, 15, 15), (150, 128, 112) if iron else (184, 192, 204), 230 + iron, var=3)
    bevel(img, (0, 0, 15, 15), hi=26, lo=-34)
    return img


def t_stator():
    """静叶和隔板：深色铸钢。"""
    img = new()
    brushed(img, (0, 0, 15, 15), (78, 84, 92), 232, var=3)
    bevel(img, (0, 0, 15, 15), hi=16, lo=-26)
    return img


# ---------------------------------------------------------------- 多方块
def hammer_ram():
    """锤头画在最低位（压在铁砧上）；锤杆往上伸进活塞方块里，提起 8 像素时也看不到杆头。"""
    return [box((4, 0.2, 20), (12, 5, 28), "ram", over={"up": "steel", "down": "steel"}),
            box((5.5, 5, 21.5), (10.5, 7, 26.5), "steel"),
            box((7, 7, 23), (9, 24, 25), "rod", uv_full=True)]


def engine_flywheel():
    """蒸汽机飞轮：轴沿 z，圆心 (8, 8)；在 z 0–8 之间画，Java 侧整体往后挪 29 像素贴到结构背面外。"""
    c = (8, 8, 4)
    r, t = 20.0, 3.0
    e = [box((6.5, 6.5, 0), (9.5, 9.5, 8.4), "axle", over={"south": "axle_end"})]
    hub = 3.6
    s8 = hub * math.tan(math.pi / 8)
    for th in (0, 45, 90, 135):
        e.append(polar((8 - s8, 8 - hub, 1.5), (8 + s8, 8 + hub, 7.5), "hub", th, axis="z", center=c,
                       over={"north": "hub_face", "south": "hub_face"}))
    # 8 根轮辐（4 根穿过轮毂的长条）
    for th in (0, 45, 90, 135):
        e.append(polar((7.1, 8 - r + 0.5, 3.6), (8.9, 8 + r - 0.5, 5.4), "spoke", th, axis="z", center=c))
    # 16 段厚轮缘
    hl = (r + t / 2) * math.tan(math.pi / 16) + 0.1
    e += ring(16, (8 - hl, 8 - r - t / 2, 2.4), (8 + hl, 8 - r + t / 2, 6.6), "rim", axis="z", center=c,
              over={"north": "rim_side", "south": "rim_side"})
    return e


# ---------------------------------------------------------------- 模块
def lathe_static():
    return [box((0, 0, 3), (16, 3, 13), "frame"),
            box((1, 3, 5), (15, 4, 11), "ways"),
            box((0, 4, 3), (5, 14, 13), "body", over={"up": "frame"}),
            box((1, 9, 2.4), (4, 12.5, 3), "panel", uv_full=True),
            box((12, 4, 5.5), (15, 11, 10.5), "body", over={"up": "frame"}),
            box((10.4, 8.2, 7.2), (12, 9.8, 8.8), "steel"),
            box((6, 4, 9.6), (10.5, 7, 13), "body"),
            box((7.2, 7, 9.6), (9.2, 8.6, 12), "steel"),
            box((7.8, 8.6, 9.3), (8.6, 9.2, 11.5), "tool", uv_full=True)]


def lathe_spindle():
    c = (8, 9, 8)
    a = 3.2
    s8 = a * math.tan(math.pi / 8)
    e = [polar((5, c[1] - a, c[2] - s8), (7, c[1] + a, c[2] + s8), "steel", th, axis="x", center=c,
               over={"east": "chuck", "west": "chuck"}) for th in (0, 45, 90, 135)]
    # 三个卡爪（120° 不是 22.5° 的倍数，画成 4 个均布的爪，转起来看不出差别）
    e += ring(4, (7, c[1] + 1.1, c[2] - 0.5), (7.8, c[1] + 2.8, c[2] + 0.5), "tool", axis="x", center=c)
    e.append(box((7, c[1] - 1.1, c[2] - 1.1), (10.6, c[1] + 1.1, c[2] + 1.1), "stock", uv_full=True))
    return e


def mill_static():
    return [box((1, 0, 1), (15, 2, 15), "frame"),
            box((4, 2, 10), (12, 16, 15), "body"),
            box((4, 2, 2), (12, 5, 10), "body"),
            box((4, 11, 3.5), (12, 16, 10), "body"),
            box((6.5, 10.5, 5.5), (9.5, 11, 8.5), "steel"),
            box((12, 12, 5), (12.6, 15, 8), "panel", uv_full=True)]


def mill_cutter():
    c = (8, 8, 7)
    return [box((7.2, 9, 6.2), (8.8, 10.5, 7.8), "tool", uv_full=True),
            polar((7.2, 9.2, 6.2), (8.8, 10.3, 7.8), "tool", 45, axis="y", center=c, uv_full=True),
            box((7.5, 10.5, 6.5), (8.5, 10.6, 7.5), "steel")]


def mill_table():
    # 画在 x 0–12；Java 侧往 +x 来回推 0–4 像素
    return [box((0, 5, 2.5), (12, 6.5, 9.5), "ways"),
            box((4, 6.5, 4.6), (8, 7.5, 8.8), "steel"),
            box((5, 7.5, 6), (7, 9, 8), "stock", uv_full=True)]


def drill_static():
    return [box((2, 0, 2), (14, 1.5, 14), "frame"),
            box((6.5, 1.5, 11), (9.5, 15, 14), "steel"),
            box((4, 6, 3), (12, 7, 11), "ways"),
            box((6.5, 6, 11), (9.5, 7, 12), "frame"),
            box((4, 11, 3), (12, 15.5, 14), "body"),
            box((5.5, 12, 14), (10.5, 15, 16), "motor"),
            box((7, 9.5, 6), (9, 11, 8), "steel"),
            box((12, 11.8, 6.6), (14.6, 12.4, 7.2), "steel"),
            box((6, 7, 5), (10, 8, 9), "frame")]


def drill_spindle():
    c = (8, 8, 7)
    return [box((7.2, 8.6, 6.2), (8.8, 9.5, 7.8), "steel"),
            polar((7.2, 8.6, 6.2), (8.8, 9.5, 7.8), "steel", 45, axis="y", center=c),
            box((7.6, 8, 6.6), (8.4, 8.6, 7.4), "tool", uv_full=True),
            polar((7.65, 8.05, 6.65), (8.35, 8.55, 7.35), "tool", 45, axis="y", center=c, uv_full=True)]


def grinder_static():
    return [box((4, 0, 4), (12, 1.5, 12), "frame"),
            box((6.5, 1.5, 6.5), (9.5, 5, 9.5), "frame"),
            box((4.5, 5, 5), (11.5, 12, 11), "body", over={"east": "end", "west": "end"}),
            box((5.5, 4.5, 5.5), (10.5, 12.5, 10.5), "body", over={"east": "end", "west": "end"}),
            # 砂轮罩（上半圈）
            box((0.4, 8.5, 3.4), (4, 13.6, 12.6), "guard"),
            box((12, 8.5, 3.4), (15.6, 13.6, 12.6), "guard"),
            # 托架
            box((0.8, 6.6, 1.2), (3.6, 7.2, 3.6), "steel"), box((12.4, 6.6, 1.2), (15.2, 7.2, 3.6), "steel")]


def grinder_wheels():
    c = (8, 8.5, 8)
    a = 4.0
    s8 = a * math.tan(math.pi / 8)
    e = [box((0.6, c[1] - 0.5, c[2] - 0.5), (15.4, c[1] + 0.5, c[2] + 0.5), "steel", uv_full=True)]
    for x0, x1 in ((1, 3.4), (12.6, 15)):
        for th in (0, 45, 90, 135):
            e.append(polar((x0, c[1] - a, c[2] - s8), (x1, c[1] + a, c[2] + s8), "wheel", th, axis="x", center=c,
                           over={"east": "wheel_face", "west": "wheel_face"}))
    return e


def agitator_static():
    e = [box((1, 12, 1), (15, 13, 15), "frame"),
         box((4, 13, 4), (12, 14, 12), "steel"),
         box((5, 14, 5), (11, 16, 11), "motor"),
         box((6, 0, 6), (10, 1.5, 10), "frame"),
         box((6.8, 1.5, 6.8), (9.2, 2.2, 9.2), "steel")]
    for x, z in ((1, 1), (14, 1), (1, 14), (14, 14)):
        e.append(box((x, 0, z), (x + 1, 12, z + 1), "frame"))
    e += [box((1, 0, 1), (15, 0.6, 2), "frame"), box((1, 0, 14), (15, 0.6, 15), "frame"),
          box((1, 0, 2), (2, 0.6, 14), "frame"), box((14, 0, 2), (15, 0.6, 14), "frame")]
    return e


def agitator_impeller():
    c = (8, 8, 8)
    e = [box((7.3, 2.2, 7.3), (8.7, 12, 8.7), "steel", uv_full=True)]
    e += ring(4, (7.3, 3, 8.6), (8.7, 5.4, 13.2), "blade", axis="y", center=c)
    e += ring(4, (7.4, 7.4, 8.6), (8.6, 9.2, 11.8), "blade", axis="y", center=c, offset=45)
    return e


# ---------------------------------------------------------------- 汽轮机转子级（轴沿 x，圆心 (8, 8)）
def rotor_static():
    """静叶：两端各半排，固定在机壳上（相邻两级拼成一整排），内外各一道环，中间留出动叶的位置。"""
    c = (8, 8, 8)
    e = []
    hl = 3.4 * math.tan(math.pi / 8) + 0.05
    for x0, x1 in ((0.1, 1.3), (14.7, 15.9)):
        e += ring(8, (x0, 8 - 0.5, 8 + 3.4), (x1, 8 + 0.5, 8 + 7.9), "stator", axis="x", center=c, offset=0)
        e += ring(8, (x0, 8 - hl, 8 + 2.4), (x1, 8 + hl, 8 + 3.4), "stator", axis="x", center=c, offset=0)
        # 外圈护环：静叶外端连成一圈（贴着机壳）
        ho = 7.9 * math.tan(math.pi / 16) + 0.05
        e += ring(16, (x0, 8 - ho, 8 + 7.2), (x1, 8 + ho, 8 + 7.9), "stator", axis="x", center=c, offset=0)
    return e


def rotor_rotor(blades):
    """转轴 + 轮盘 + 一圈薄动叶。"""
    c = (8, 8, 8)
    e = [box((0, 6.9, 6.9), (16, 9.1, 9.1), "shaft", uv_full=True)]
    s8 = 2.6 * math.tan(math.pi / 8)
    for th in (0, 45, 90, 135):
        e.append(polar((5.8, 8 - s8, 8 - 2.6), (10.2, 8 + s8, 8 + 2.6), "hub", th, axis="x", center=c,
                       over={"east": "hub_face", "west": "hub_face"}))
    e += ring(blades, (6.8, 8 - 0.6, 8 + 2.2), (9.2, 8 + 0.6, 8 + 7.6), "blade", axis="x", center=c, offset=0)
    return e

def apply(w):
    shaft = MB + "shaft"
    steel = w.tex("machine_tool_steel", ms.plain_steel(STEEL, 210))
    frame = w.tex("machine_tool_bed", t_cast((70, 78, 88), 211))
    ways = w.tex("machine_tool_ways", t_ways())
    tool = w.tex("machine_tool_cutter", t_tool())
    stock = w.tex("machine_tool_stock", t_stock())
    panel = MB + "gas_compressor_front"
    motor = MB + "electric_motor_body"
    common = {"frame": frame, "ways": ways, "steel": steel, "tool": tool, "stock": stock, "panel": panel, "motor": motor}

    # 蒸汽锤锤头、蒸汽机飞轮：只有部件模型（控制器方块模型不变）
    hm = {"ram": w.tex("steam_hammer_ram", t_ram()), "steel": steel, "rod": shaft, "particle": steel}
    w.json("models/block/steam_hammer_ram.json", ms.model(hm, hammer_ram()))
    fw = {"axle": shaft, "axle_end": MB + "pipe_flange", "hub": MB + "flywheel_hub_side", "hub_face": MB + "flywheel_hub",
          "spoke": MB + "flywheel_web", "rim": MB + "flywheel_rim", "rim_side": MB + "flywheel_rim", "particle": MB + "flywheel_rim"}
    w.json("models/block/steam_engine_flywheel.json", ms.model(fw, engine_flywheel()))

    tm = dict(common, body=w.tex("lathe_body", t_paint(220)), chuck=w.tex("lathe_chuck", t_chuck_face()))
    emit(w, "lathe", tm, lathe_static(), {"spindle": lathe_spindle()})
    tm = dict(common, body=w.tex("milling_machine_body", t_paint(221)))
    emit(w, "milling_machine", tm, mill_static(), {"cutter": mill_cutter(), "table": mill_table()})
    tm = dict(common, body=w.tex("drill_press_body", t_paint(222)))
    emit(w, "drill_press", tm, drill_static(), {"spindle": drill_spindle()})
    tm = dict(common, body=w.tex("grinder_body", t_paint(223, stripe=False)), end=MB + "electric_motor_end_bell",
              guard=w.tex("grinder_guard", t_paint(224, (200, 120, 40), stripe=False)),
              wheel=w.tex("grinder_wheel_rim", t_wheel_rim()), wheel_face=w.tex("grinder_wheel", t_wheel_face()))
    emit(w, "grinder", tm, grinder_static(), {"wheels": grinder_wheels()})
    tm = dict(common, blade=w.tex("agitator_blade", t_blade()))
    emit(w, "agitator", tm, agitator_static(), {"impeller": agitator_impeller()})
    for name in ("lathe", "milling_machine", "drill_press", "grinder", "agitator"):
        w.json(f"blockstates/{name}.json", {"variants": {"": {"model": MB + name}}})

    # 汽轮机 / 燃气轮机转子级：静叶是方块模型，转轴和动叶是部件；锻钢 16 片动叶，铁转子 8 片
    stator = w.tex("turbine_stator", t_stator())
    for name, iron in (("turbine_rotor", False), ("iron_turbine_rotor", True)):
        tm = {"stator": stator, "shaft": shaft, "hub": MB + "flywheel_hub_side", "hub_face": MB + "flywheel_hub",
              "blade": w.tex(name.replace("rotor", "blade"), t_turbine_blade(iron)), "frame": stator}
        emit(w, name, tm, rotor_static(), {"rotor": rotor_rotor(8 if iron else 16)})
        w.json(f"blockstates/{name}.json", {"variants": {"horizontal_axis=x": {"model": MB + name},
                                                         "horizontal_axis=z": {"model": MB + name, "y": 90}}})
