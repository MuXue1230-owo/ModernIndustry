"""《现代工业》方块外观：现代工业风格的贴图与独立模型（由 gen_assets.py 在最后调用，覆盖旧的占位资源）。

约定
- 贴图 16×16，拉丝钢面板 + 斜面高光 + 螺栓；颜色只用于区分功能：
  物品橙、流体蓝、LV 黄、MV 红、轴传动铜棕、结构连接绿 / 品红、控制青。
- 有朝向的模型正面一律朝北（-z），方块状态按 dispenser 的规则旋转。
- 端口、控制器保持满方块本体（不影响相邻方块的面剔除），接头和屏框向外凸出 1~3 像素。
- 非满方块（管道、电缆、电机、传感器……）在 Java 里都带 noOcclusion。
"""
import json
import math
import os
import random

from PIL import Image

# ---------------------------------------------------------------- 调色板
STEEL = (146, 153, 161)
STEEL_LT = (176, 183, 190)
STEEL_DK = (98, 105, 114)
GRAPHITE = (58, 63, 70)
GRAPHITE_DK = (36, 40, 45)
SAFETY = (236, 184, 40)
ITEM_C = (232, 128, 44)
FLUID_C = (52, 136, 222)
LV_C = (240, 200, 50)
MV_C = (214, 70, 56)
HV_C = (70, 130, 230)
EHV_C = (150, 90, 230)
UHV_C = (230, 90, 140)
HEAT_C = (226, 110, 40)
SC_C = (90, 200, 230)
SHAFT_C = (176, 120, 70)
LINK_IN = (90, 200, 110)
LINK_OUT = (200, 90, 200)
CTRL_C = (60, 200, 210)
COPPER = (196, 116, 66)
WHITE = (240, 242, 245)


def c4(c, a=255):
    return tuple(max(0, min(255, int(v))) for v in c[:3]) + (a,)


def tint(c, d):
    return tuple(max(0, min(255, v + d)) for v in c[:3])


def mix(a, b, t):
    return tuple(round(a[i] * (1 - t) + b[i] * t) for i in range(3))


def new(c=(0, 0, 0), a=0):
    return Image.new("RGBA", (16, 16), c4(c, a))


def brushed(img, box, base, seed, var=3):
    rnd = random.Random(seed)
    px = img.load()
    x0, y0, x1, y1 = box
    for y in range(y0, y1 + 1):
        row = rnd.randint(-var, var)
        for x in range(x0, x1 + 1):
            px[x, y] = c4(tint(base, row + rnd.randint(-1, 1)))


def fill(img, box, color):
    px = img.load()
    x0, y0, x1, y1 = box
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            px[x, y] = c4(color) if len(color) == 3 else color


def bevel(img, box, hi=22, lo=-30):
    px = img.load()
    x0, y0, x1, y1 = box
    for x in range(x0, x1 + 1):
        px[x, y0] = c4(tint(px[x, y0], hi))
        px[x, y1] = c4(tint(px[x, y1], lo))
    for y in range(y0 + 1, y1):
        px[x0, y] = c4(tint(px[x0, y], hi))
        px[x1, y] = c4(tint(px[x1, y], lo))


def groove(img, box, depth=-38):
    bevel(img, box, hi=depth, lo=-depth // 2)


def bolt(img, x, y):
    px = img.load()
    px[x, y] = c4(tint(STEEL_LT, 30))
    px[x + 1, y] = c4(STEEL)
    px[x, y + 1] = c4(STEEL)
    px[x + 1, y + 1] = c4(GRAPHITE)


def bolts(img, inset=1):
    for x, y in ((inset, inset), (14 - inset, inset), (inset, 14 - inset), (14 - inset, 14 - inset)):
        bolt(img, x, y)


def hazard(img, box, phase=0):
    px = img.load()
    x0, y0, x1, y1 = box
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            px[x, y] = c4(SAFETY if ((x + y + phase) // 2) % 2 == 0 else GRAPHITE_DK)


def circle(img, cx, cy, r0, r1, color):
    px = img.load()
    for y in range(16):
        for x in range(16):
            if r0 <= math.hypot(x - cx, y - cy) < r1:
                px[x, y] = c4(color) if len(color) == 3 else color


def plot(img, pts, color):
    px = img.load()
    for x, y in pts:
        if 0 <= x < 16 and 0 <= y < 16:
            px[x, y] = c4(color)


# ---------------------------------------------------------------- 基础贴图
def panel(base=STEEL, frame=STEEL_DK, seed=1, with_bolts=True):
    """标准机器面板：外框 + 凹槽 + 内板 + 四角螺栓。"""
    img = new()
    brushed(img, (0, 0, 15, 15), frame, seed)
    bevel(img, (0, 0, 15, 15))
    brushed(img, (3, 3, 12, 12), base, seed + 1)
    groove(img, (2, 2, 13, 13))
    bevel(img, (3, 3, 12, 12), hi=14, lo=-14)
    if with_bolts:
        bolts(img)
    return img


def plain_steel(base=STEEL_DK, seed=3):
    img = new()
    brushed(img, (0, 0, 15, 15), base, seed)
    bevel(img, (0, 0, 15, 15))
    return img


def bricks(base, joint, seed, w=7, h=3):
    img = new(joint, 255)
    px = img.load()
    rnd = random.Random(seed)
    for row in range(16 // (h + 1)):
        y0 = row * (h + 1)
        off = 0 if row % 2 == 0 else (w + 1) // 2
        for bx in range(-1, 3):
            x0 = bx * (w + 1) + off
            tone = rnd.randint(-8, 8)
            for y in range(y0, y0 + h):
                for x in range(x0, x0 + w):
                    if 0 <= x < 16:
                        d = tone + (10 if y == y0 else -10 if y == y0 + h - 1 else 0) + rnd.randint(-2, 2)
                        px[x, y] = c4(tint(base, d))
    return img


def stone(seed, base=(122, 122, 124), var=10):
    img = new()
    rnd = random.Random(seed)
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = c4(tint(base, rnd.randint(-var, var)))
    # 几道浅色裂纹，免得像纯噪声
    for _ in range(3):
        x, y = rnd.randint(0, 15), rnd.randint(0, 15)
        for _ in range(4):
            px[x % 16, y % 16] = c4(tint(base, 18))
            x += rnd.choice((-1, 0, 1))
            y += 1
    return img


ORE_BLOBS = [
    [(1, 0), (2, 0), (0, 1), (1, 1), (2, 1), (3, 1), (1, 2), (2, 2)],
    [(0, 0), (1, 0), (0, 1), (1, 1), (2, 1), (1, 2)],
    [(1, 0), (0, 1), (1, 1), (2, 1), (2, 2), (3, 2)],
    [(0, 0), (1, 0), (2, 0), (1, 1), (2, 1)],
]
# 矿簇位置固定：富矿包含中品位的全部矿簇，中品位包含贫矿的
ORE_SPOTS = [(2, 2), (9, 1), (5, 7), (11, 8), (1, 11), (8, 12), (12, 4), (4, 4)]


def ore_overlay(seed, spot, grade):
    """类原版矿石：透明底的矿簇层，叠在原版石头贴图上（模型里两层）。
    每个矿簇：左上亮、中间本色、右下暗，和原版铁矿、铜矿一样的画法。"""
    img = new()
    px = img.load()
    rnd = random.Random(seed)
    order = ORE_SPOTS[:]
    rnd.shuffle(order)
    for k, (ox, oy) in enumerate(order[:{1: 3, 2: 5, 3: 8}[grade]]):
        blob = set(ORE_BLOBS[(k + seed) % len(ORE_BLOBS)])
        for bx, by in blob:
            x, y = ox + bx, oy + by
            if not (0 <= x < 16 and 0 <= y < 16):
                continue
            lit = (bx, by - 1) not in blob or (bx - 1, by) not in blob
            shadow = (bx, by + 1) not in blob or (bx + 1, by) not in blob
            d = 34 if lit and not shadow else -40 if shadow and not lit else 0
            px[x, y] = c4(tint(spot, d + rnd.randint(-6, 6)))
    return img


# ---------------------------------------------------------------- 结构方块

def ctm_tiles(interior, outer, inner):
    """成型后的连接纹理（客户端按四个象限拼）：all 四边框、none 无框、h 上下框（左右相连）、v 左右框、corner 只有四角。
    interior 是无框的内部图案，outer/inner 是两像素宽边框的外圈与内圈颜色。"""
    def band(img, edges):
        px = img.load()
        for y in range(16):
            for x in range(16):
                d = 99
                if "t" in edges: d = min(d, y)
                if "b" in edges: d = min(d, 15 - y)
                if "l" in edges: d = min(d, x)
                if "r" in edges: d = min(d, 15 - x)
                if d == 0:
                    px[x, y] = c4(outer)
                elif d == 1:
                    px[x, y] = c4(inner)
        return img

    def corners(img):
        px = img.load()
        for cx, cy in ((0, 0), (14, 0), (0, 14), (14, 14)):
            for y in range(cy, cy + 2):
                for x in range(cx, cx + 2):
                    px[x, y] = c4(outer if (x in (0, 15) or y in (0, 15)) else inner)
        return img

    return {"all": band(interior.copy(), "tblr"), "none": interior.copy(), "h": band(interior.copy(), "tb"),
            "v": band(interior.copy(), "lr"), "corner": corners(interior.copy())}

def t_casing():
    return panel()


def t_insulation():
    """铝箔包覆保温层：银色、横向波纹、两道扎带。"""
    img = new()
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = c4(tint((196, 200, 204), 14 if (x + y // 2) % 4 == 0 else -6 if (x + y // 2) % 4 == 2 else 0))
    for y in (4, 11):
        fill(img, (0, y, 15, y), (120, 126, 134))
    return img


def t_limestone():
    return bricks((206, 198, 170), (160, 152, 128), 7, w=15, h=7)


def t_jaw_plate():
    """锰钢颚板：横向齿。"""
    img = plain_steel((86, 90, 96), 8)
    for y in range(2, 16, 4):
        fill(img, (1, y, 14, y), (140, 146, 152))
        fill(img, (1, y + 1, 14, y + 1), (54, 58, 64))
    return img


def t_turbine_rotor(iron=False):
    """转子级：深色轮毂 + 一圈斜置叶片（铁转子叶片稀、偏锈色）。"""
    img = plain_steel(GRAPHITE, 9)
    blade = (150, 128, 112) if iron else (180, 188, 200)
    for i in range(1, 15, 4 if iron else 2):
        plot(img, [(i, 1), (i, 2), (i + 1, 3), (i + 1, 4)], blade)
        plot(img, [(i, 11), (i, 12), (i + 1, 13), (i + 1, 14)], blade)
    fill(img, (0, 6, 15, 9), STEEL)
    fill(img, (0, 7, 15, 7), STEEL_LT)
    return img


def t_copper_coil():
    img = new()
    px = img.load()
    for y in range(16):
        for x in range(16):
            d = 26 if y % 2 == 0 else -14
            px[x, y] = c4(tint(COPPER, d + (6 if x % 5 == 0 else 0)))
    for x in (0, 15):
        for y in range(16):
            px[x, y] = c4(STEEL_DK)
    return img


def t_beam():
    img = new()
    brushed(img, (0, 0, 15, 15), (84, 90, 98), 5)
    px = img.load()
    for i in range(16):
        px[i, 0] = c4((120, 126, 134))
        px[i, 15] = c4((52, 56, 62))
        px[0, i] = c4((120, 126, 134))
        px[15, i] = c4((52, 56, 62))
    return img


def t_glass():
    img = new((196, 222, 232), 46)
    px = img.load()
    for i in range(16):
        for p in ((i, 0), (i, 15), (0, i), (15, i)):
            px[p] = c4((96, 104, 114))
    for i in range(5):
        px[3 + i, 7 - i] = c4((240, 250, 255), 120)
        px[6 + i, 8 - i] = c4((240, 250, 255), 80)
    for p in ((1, 1), (14, 1), (1, 14), (14, 14)):
        px[p] = c4((70, 76, 84))
    return img


# ---------------------------------------------------------------- 模块
def module_side(accent, icon, seed=40):
    """模块侧面：面板 + 上沿色条 + 中间一个功能窗口。"""
    img = panel(seed=seed)
    fill(img, (3, 3, 12, 3), tint(accent, -10))
    fill(img, (4, 5, 11, 11), GRAPHITE_DK)
    icon(img)
    groove(img, (4, 5, 11, 11), depth=-20)
    return img


def module_top(accent, seed=50):
    img = panel(seed=seed)
    circle(img, 7.5, 7.5, 3.5, 4.6, GRAPHITE_DK)
    circle(img, 7.5, 7.5, 0, 1.6, tint(accent, -20))
    return img


def ic_agitator(img):
    plot(img, [(7, y) for y in range(5, 12)] + [(8, y) for y in range(5, 12)], STEEL_LT)
    plot(img, [(5, 10), (6, 9), (9, 9), (10, 10), (5, 7), (10, 7)], STEEL)


def ic_heat(img):
    for x in range(5, 11, 2):
        plot(img, [(x, y) for y in range(6, 11)], (240, 110, 40))
        plot(img, [(x, 6)], (255, 220, 120))


def ic_cool(img):
    for y in range(6, 11, 2):
        plot(img, [(x, y) for x in range(5, 11)], (90, 180, 240))
    plot(img, [(5, 7), (10, 9)], (90, 180, 240))


def ic_lathe(img):
    fill(img, (5, 7, 7, 9), STEEL_LT)
    fill(img, (8, 8, 10, 8), STEEL)
    plot(img, [(11, 8)], SAFETY)


def ic_mill(img):
    circle(img, 7.5, 8, 0, 2.6, STEEL)
    plot(img, [(7, 6), (5, 8), (9, 9), (7, 10)], STEEL_LT)


def ic_drill(img):
    plot(img, [(7, y) for y in range(5, 11)] + [(8, y) for y in range(5, 10)], STEEL_LT)
    plot(img, [(7, 11)], SAFETY)


def ic_grind(img):
    circle(img, 7.5, 8, 0, 3.0, (160, 140, 110))
    circle(img, 7.5, 8, 0, 1.0, STEEL_DK)


def ic_catalyst(img):
    rnd = random.Random(3)
    for y in range(5, 12):
        for x in range(4, 12):
            if (x + y) % 2 == 0:
                plot(img, [(x, y)], tint((200, 140, 50), rnd.randint(-30, 20)))


def ic_flot(img):
    for y in range(5, 12):
        plot(img, [(x, y) for x in range(4, 12)], (60, 110, 130) if y > 7 else (210, 220, 200))
    plot(img, [(5, 7), (8, 6), (10, 7)], (240, 240, 230))


def ic_magnet(img):
    fill(img, (5, 6, 6, 10), (200, 60, 60))
    fill(img, (9, 6, 10, 10), (200, 60, 60))
    fill(img, (5, 6, 10, 7), (200, 60, 60))
    plot(img, [(5, 10), (6, 10), (9, 10), (10, 10)], STEEL_LT)


def ic_breaker(img):
    for x in (5, 8, 11):
        fill(img, (x - 1, 6, x, 10), (40, 44, 48))
        fill(img, (x - 1, 6, x, 7), (230, 230, 230))
    plot(img, [(4, 11), (7, 11), (10, 11)], (80, 220, 100))


def ic_meter(img):
    fill(img, (4, 6, 11, 9), (18, 34, 30))
    for x in (5, 7, 9):
        plot(img, [(x, 7), (x, 8)], (90, 230, 140))
    plot(img, [(6, 11), (9, 11)], (240, 190, 50))


def ic_robot(img):
    fill(img, (5, 10, 10, 10), STEEL)
    plot(img, [(7, 9), (7, 8), (8, 7), (9, 6), (10, 6)], STEEL_LT)
    plot(img, [(10, 7), (11, 6)], SAFETY)


def ic_solder(img):
    plot(img, [(5, 6), (6, 7), (7, 8), (8, 9)], STEEL_LT)
    plot(img, [(9, 10)], (250, 200, 80))
    plot(img, [(10, 9), (10, 10), (9, 9)], (240, 120, 40))


def ic_test(img):
    fill(img, (5, 6, 10, 9), (18, 34, 30))
    plot(img, [(5, 8), (6, 8), (7, 7), (8, 9), (9, 7), (10, 8)], (90, 230, 140))
    plot(img, [(6, 11), (9, 11)], (80, 220, 100))


def ic_filter(img):
    for y in range(5, 12):
        plot(img, [(x, y) for x in range(4, 12) if (x + y) % 2 == 0], (220, 226, 232))
        plot(img, [(x, y) for x in range(4, 12) if (x + y) % 2 == 1], (150, 170, 190))


def ic_battery(img):
    fill(img, (4, 6, 11, 11), (40, 60, 44))
    fill(img, (6, 5, 9, 5), STEEL_LT)
    for x in (5, 7, 9):
        fill(img, (x, 8, x + 1, 10), (90, 220, 110))


MODULES = {
    "hepa_filter": ((200, 214, 230), ic_filter), "battery_module": ((90, 200, 100), ic_battery),
    "cell_stack": ((70, 100, 210), ic_battery),
    "assembly_robot": ((230, 170, 60), ic_robot), "soldering_unit": ((230, 120, 50), ic_solder),
    "test_bench": ((80, 200, 160), ic_test),
    "agitator": ((90, 160, 200), ic_agitator), "heating_jacket": ((230, 100, 40), ic_heat),
    "cooling_coil": ((70, 160, 230), ic_cool), "lathe": ((120, 170, 220), ic_lathe),
    "milling_machine": ((120, 170, 220), ic_mill), "drill_press": ((120, 170, 220), ic_drill),
    "grinder": ((120, 170, 220), ic_grind), "catalyst_bed": ((200, 140, 50), ic_catalyst),
    "flotation_cell": ((80, 170, 200), ic_flot), "magnetic_separator": ((200, 60, 60), ic_magnet),
    "eddy_current_separator": ((210, 150, 60), ic_magnet),
    "substation_breaker": ((200, 110, 60), ic_breaker), "energy_meter": ((230, 220, 70), ic_meter),
    "sectioning_stage": ((170, 190, 210), ic_grind), "microscopy_station": ((230, 230, 210), ic_test),
    "spectrometer": ((150, 110, 200), ic_meter), "five_axis_spindle": ((90, 150, 210), ic_mill),
    "high_density_battery_module": ((120, 220, 150), ic_battery), "igbt_valve": ((120, 125, 140), ic_breaker),
}


# ---------------------------------------------------------------- 控制器、端口、设备
def t_controller_front(accent):
    img = new()
    brushed(img, (0, 0, 15, 15), GRAPHITE, 7, var=2)
    bevel(img, (0, 0, 15, 15), hi=18, lo=-18)
    fill(img, (3, 5, 12, 12), (16, 30, 30))
    fill(img, (3, 5, 12, 5), tint(accent, -40))
    for i, y in enumerate([10, 9, 9, 8, 10, 11, 9, 8, 7, 8]):
        plot(img, [(3 + i, y)], accent)
    for x in range(3, 13, 2):
        plot(img, [(x, 12)], (40, 70, 70))
    for i, col in enumerate([(80, 220, 100), (240, 190, 50), (220, 60, 50)]):
        plot(img, [(4 + i * 3, 2)], col)
        plot(img, [(4 + i * 3, 3)], tint(col, -80))
    plot(img, [(12, 2), (13, 2)], SAFETY)
    return img


def t_port_body(color, output):
    img = panel(seed=60)
    px = img.load()
    for i in range(4):
        for x, y in ((i, 0), (0, i), (15 - i, 0), (15, i), (i, 15), (0, 15 - i), (15 - i, 15), (15, 15 - i)):
            px[x, y] = c4(tint(color, 10 if y == 0 or x == 0 else -25))
    # 进口两道竖条，出口一道横条：远看也能分清方向
    if output:
        fill(img, (5, 7, 10, 8), tint(color, -10))
    else:
        fill(img, (6, 5, 6, 10), tint(color, -10))
        fill(img, (9, 5, 9, 10), tint(color, -10))
    return img


def t_port_face(color):
    """端口正面（接头后面那一面）：深色底板 + 同色外圈。"""
    img = new()
    brushed(img, (0, 0, 15, 15), GRAPHITE, 61, var=2)
    for i in range(16):
        for p in ((i, 0), (i, 15), (0, i), (15, i)):
            img.putpixel(p, c4(tint(color, -20)))
    bevel(img, (1, 1, 14, 14), hi=14, lo=-14)
    bolts(img, 1)
    return img


def t_hatch(color, output):
    img = new()
    brushed(img, (0, 0, 15, 15), color, 11, var=2)
    bevel(img, (0, 0, 15, 15), hi=30, lo=-40)
    for y in range(3, 13):
        fill(img, (3, y, 12, y), GRAPHITE_DK if y % 2 else (78, 84, 92))
    groove(img, (2, 2, 13, 13))
    arrow = [(7, 5), (8, 5), (6, 6), (9, 6), (7, 7), (8, 7)] if output else [(7, 10), (8, 10), (6, 9), (9, 9), (7, 8), (8, 8)]
    plot(img, arrow, WHITE)
    return img


def t_flange(color, output):
    img = new()
    brushed(img, (0, 0, 15, 15), color, 12, var=2)
    circle(img, 7.5, 7.5, 0, 3.2, (22, 30, 44))
    circle(img, 7.5, 7.5, 3.2, 4.3, tint(color, -45))
    for a in range(0, 360, 60):
        plot(img, [(round(7.5 + 5.4 * math.cos(math.radians(a))), round(7.5 + 5.4 * math.sin(math.radians(a))))], (210, 216, 222))
    if output:
        circle(img, 7.5, 7.5, 0, 1.2, WHITE)
    bevel(img, (0, 0, 15, 15), hi=25, lo=-35)
    return img


def t_terminal(color):
    img = new()
    brushed(img, (0, 0, 15, 15), (54, 58, 62), 13, var=1)
    for y in range(1, 16, 4):
        fill(img, (0, y, 15, y), (84, 88, 92))
    fill(img, (0, 0, 15, 2), color)
    plot(img, [(7, 1)], (250, 250, 250))
    return img


def t_plain(color, seed=14, var=2):
    img = new()
    brushed(img, (0, 0, 15, 15), color, seed, var=var)
    bevel(img, (0, 0, 15, 15))
    return img


def t_shaft(key=1):
    """传动轴：拉丝钢，侧面只取 6..9 列（轴粗 4 像素），一条沿轴向的键槽；key = 键槽在这 4 列里的位置。"""
    img = new()
    brushed(img, (0, 0, 15, 15), STEEL_LT, 10, var=2)
    px = img.load()
    for y in range(16):
        for x in range(16):
            r, g, b, a = px[x, y]
            d = (-10, 6, 6, -14)[(x - 6) % 4] if 6 <= x <= 9 else 0
            px[x, y] = (max(0, min(255, r + d)), max(0, min(255, g + d)), max(0, min(255, b + d)), a)
    if key is not None:
        kx = 6 + key % 4
        for y in range(16):
            px[kx, y] = c4(tint(STEEL_DK, -30))
    return img


def t_shaft_collar():
    """联轴器 / 轴承卡箍：深色钢圈，两颗螺栓头。"""
    img = plain_steel(STEEL_DK, 14)
    px = img.load()
    for x in (6, 9):
        for y in (7, 8):
            px[x, y] = c4(tint(STEEL_LT, 20))
    return img


def t_motor_body(color):
    img = new()
    brushed(img, (0, 0, 15, 15), color, 16)
    for x in range(0, 16, 3):
        fill(img, (x, 0, x, 15), tint(color, -34))
    bevel(img, (0, 0, 15, 15))
    return img


def t_fan(rot=0):
    img = plain_steel(GRAPHITE, 17)
    circle(img, 7.5, 7.5, 1.5, 6.5, GRAPHITE_DK)
    px = img.load()
    for a in range(rot, 360 + rot, 90):
        for r in range(2, 7):
            x = round(7.5 + r * math.cos(math.radians(a + r * 12)))
            y = round(7.5 + r * math.sin(math.radians(a + r * 12)))
            px[x, y] = c4(STEEL)
    circle(img, 7.5, 7.5, 0, 1.6, SAFETY)
    return img


def t_creative(color):
    img = new()
    brushed(img, (0, 0, 15, 15), (40, 20, 50), 18)
    circle(img, 7.5, 7.5, 0, 5.5, tint(color, -60))
    circle(img, 7.5, 7.5, 0, 3.5, color)
    circle(img, 7.5, 7.5, 0, 1.5, (255, 230, 255))
    return img


def t_cable(jacket, band):
    img = new()
    brushed(img, (0, 0, 15, 15), jacket, 19, var=1)
    fill(img, (0, 0, 15, 0), tint(jacket, 30))
    fill(img, (0, 15, 15, 15), tint(jacket, -14))
    fill(img, (0, 6, 15, 8), band)
    return img


def t_pipe(base, band):
    img = new()
    brushed(img, (0, 0, 15, 15), base, 21, var=2)
    for x in range(16):
        img.putpixel((x, 0), c4(tint(base, 30)))
        img.putpixel((x, 1), c4(tint(base, 16)))
        img.putpixel((x, 14), c4(tint(base, -30)))
        img.putpixel((x, 15), c4(tint(base, -44)))
    fill(img, (0, 6, 15, 9), band)
    return img


BELT_FRAMES = 4


def t_belt(step=2, base_c=(44, 46, 50), stripe=(84, 88, 94), period=8):
    """动画贴图：竖排若干帧，每帧人字纹往北（运动方向）移 step 像素，每 tick 一帧。
    普通带 step=2（每 8 tick 走一格），快速带 step=4（4 tick），极速带 step=8、纹距 16（2 tick），和传送带速度一致。"""
    base = new()
    brushed(base, (0, 0, 15, 15), base_c, 24, var=1)
    frames = max(1, period // step)
    img = Image.new("RGBA", (16, 16 * frames))
    for f in range(frames):
        frame = base.copy()
        px = frame.load()
        for y in range(16):
            for x in range(16):
                if (y + step * f - abs(x - 7.5) // 1) % period == 0:
                    px[x, y] = c4(stripe)  # 人字纹，尖朝北 = 运动方向
        img.paste(frame, (0, 16 * f))
    return img


def t_rail():
    img = plain_steel(STEEL_DK, 25)
    hazard(img, (0, 0, 15, 2))
    return img


def t_sensor_face(color, kind):
    import art_sensors
    hand = art_sensors.sensor_face(kind, color)  # 手画（tools/art_sensors.py）
    if hand:
        return hand
    img = new()
    brushed(img, (0, 0, 15, 15), GRAPHITE, 26, var=1)
    bevel(img, (0, 0, 15, 15), hi=18, lo=-18)
    fill(img, (3, 3, 12, 9), (16, 30, 30))
    if kind == "temperature":
        fill(img, (7, 4, 8, 8), (220, 70, 50))
    elif kind == "pressure":
        circle(img, 7.5, 6, 0, 2.8, (200, 210, 220))
        plot(img, [(7, 6), (8, 5), (9, 4)], (220, 60, 50))
    elif kind == "level":
        fill(img, (5, 6, 10, 8), (60, 150, 230))
    elif kind == "inventory":
        for x in (5, 8):
            fill(img, (x, 5, x + 1, 8), (220, 160, 60))
    elif kind == "power":
        plot(img, [(8, 4), (7, 5), (7, 6), (8, 6), (8, 7), (7, 8)], (240, 210, 60))
    elif kind == "flow":
        plot(img, [(4, 6), (5, 5), (6, 6), (7, 7), (8, 6), (9, 5), (10, 6)], (80, 170, 240))
        plot(img, [(9, 7), (10, 7), (11, 6)], (200, 220, 240))
    elif kind == "rpm":
        circle(img, 7.5, 6, 0, 2.6, (210, 210, 220))
        plot(img, [(7, 6), (8, 6)], (240, 150, 50))
    elif kind == "counter":
        for x, h in ((4, 2), (6, 3), (8, 4), (10, 5)):
            fill(img, (x, 8 - h, x, 8), (120, 220, 130))
    elif kind in ("high_temperature", "ultra_high_temperature"):
        fill(img, (6, 4, 7, 8), (220, 70, 50))
        fill(img, (8, 4, 9, 8), (240, 170, 60) if kind == "high_temperature" else (230, 230, 240))
    elif kind == "pyrometer":
        circle(img, 7.5, 6, 0, 2.6, (150, 200, 230))
        plot(img, [(7, 6), (8, 6)], (240, 120, 50))
    elif kind in ("vibration", "precise_vibration"):
        wave = (60, 220, 230) if kind == "precise_vibration" else (40, 170, 190)
        plot(img, [(3, 6), (4, 4), (5, 8), (6, 5), (7, 7), (8, 4), (9, 8), (10, 5), (11, 7), (12, 6)], wave)
    elif kind == "structure":
        for y in (4, 6, 8):
            fill(img, (5, y, 10, y), (180, 190, 200))
        plot(img, [(5, 5), (10, 5), (5, 7), (10, 7)], (180, 190, 200))
    fill(img, (3, 11, 12, 12), tint(color, -10))
    return img


def t_wood_top():
    img = new()
    rnd = random.Random(27)
    for y in range(16):
        tone = rnd.randint(-8, 8)
        fill(img, (0, y, 15, y), tint((150, 110, 70), tone))
    fill(img, (3, 3, 12, 12), (60, 110, 80))  # 工作垫
    bevel(img, (3, 3, 12, 12), hi=14, lo=-14)
    bevel(img, (0, 0, 15, 15))
    return img


def t_plc_rack():
    """PLC 机架：电源、CPU、四块 I/O 模块竖排，每块一排指示灯。"""
    img = panel((50, 62, 96), GRAPHITE, 29)
    fill(img, (2, 3, 13, 13), (34, 38, 46))
    mods = [(200, 200, 205), (60, 90, 150), (90, 96, 104), (90, 96, 104), (90, 96, 104), (90, 96, 104)]
    for i, col in enumerate(mods):
        x = 2 + i * 2
        fill(img, (x, 3, x, 13), col)
        if i >= 2:
            plot(img, [(x, 4 + (i % 3))], (90, 230, 140))
            plot(img, [(x, 8)], (240, 190, 50) if i % 2 else (90, 230, 140))
    plot(img, [(4, 4)], (90, 230, 140))
    plot(img, [(4, 6)], (240, 190, 50))
    return img


def t_factory_console():
    """工厂中控：上半屏幕（订单条），下半一排模块与指示灯。"""
    img = panel((40, 56, 90), GRAPHITE, 41)
    fill(img, (2, 2, 13, 8), (14, 26, 30))
    for i, (w_, col) in enumerate([(8, (90, 230, 140)), (5, (240, 190, 50)), (10, (90, 170, 240))]):
        fill(img, (3, 3 + i * 2, 3 + w_, 3 + i * 2), col)
    for i in range(6):
        x = 2 + i * 2
        fill(img, (x, 10, x, 13), (90, 96, 104) if i else (200, 200, 205))
        plot(img, [(x, 11)], (90, 230, 140) if i % 2 else (240, 190, 50))
    return img


def t_telemetry_screen():
    """遥测看板：深色屏幕上两条曲线、一盏报警灯。"""
    img = panel((70, 76, 86), GRAPHITE, 42)
    fill(img, (1, 2, 14, 13), (14, 24, 28))
    plot(img, [(2, 9), (3, 8), (4, 8), (5, 7), (6, 8), (7, 6), (8, 5), (9, 6), (10, 4), (11, 5), (12, 4), (13, 3)], (90, 230, 140))
    plot(img, [(2, 11), (4, 11), (5, 10), (7, 11), (8, 10), (10, 10), (11, 9), (13, 10)], (90, 170, 240))
    for x in range(2, 14, 2):
        plot(img, [(x, 7)], (60, 80, 80))
    plot(img, [(13, 12)], (230, 60, 50))
    return img


def telemetry_board():
    """贴墙的屏幕：屏幕朝北（正面），背后贴墙的薄机箱。"""
    return [el((1, 1, 11), (15, 15, 14), "body", over={"north": "screen"}),
            el((3, 3, 14), (13, 13, 16), "body")]


def dot_matrix_display(w):
    """16 格宽的台式屏，玻璃净宽 14 格，中心在 y=9。复用控制器机壳和原版方块材质。"""
    name = "dot_matrix_display"
    textures = {"shell": "mi:block/machine_casing", "trim": "mi:block/telemetry_board_body",
                "stand": "mi:block/programmable_controller_top", "glass": "minecraft:block/black_concrete",
                "port": "mi:block/data_cable_data", "switch": "minecraft:block/oxidized_copper"}
    parts = [
        el((2, 0, 3), (14, 1, 13), "trim"),
        el((5, 1, 5), (11, 3, 11), "stand"),
        el((0, 3, 1), (16, 15, 5), "shell"),
        el((1, 4, 5), (15, 14, 11), "stand"),
        el((3, 5, 11), (13, 13, 14), "trim"),
        el((6, 7, 14), (10, 11, 16), "port"),
        el((0.5, 4.5, 0.5), (15.5, 13.5, 1), "trim"),
        el((1, 5, 0.25), (15, 13, 0.5), "glass"),
        el((1, 3.5, 0.5), (2.5, 4.25, 1), "switch"),
        el((3.25, 3.5, 0.5), (4, 4.25, 1), "trim"),
        el((4.5, 3.5, 0.5), (5.25, 4.25, 1), "trim"),
    ]
    for x in (10, 11.5, 13):
        parts.append(el((x, 3.5, 0.875), (x + 1, 4, 1), "trim"))
    w.block(name, textures, parts, states={"variants": rot4("mi:block/" + name)})


def t_plc():
    img = panel((80, 90, 100), GRAPHITE, 28)
    fill(img, (4, 4, 11, 7), (16, 30, 30))
    plot(img, [(5, 5), (6, 5), (8, 6), (9, 5)], (90, 230, 140))
    for i, col in enumerate([(80, 220, 100), (240, 190, 50), (220, 60, 50), CTRL_C]):
        plot(img, [(4 + i * 2, 10)], col)
    fill(img, (4, 12, 11, 12), (120, 126, 134))
    return img


def t_data():
    img = new()
    brushed(img, (0, 0, 15, 15), (40, 60, 74), 29, var=1)
    fill(img, (0, 6, 15, 8), CTRL_C)
    plot(img, [(3, 7), (8, 7), (13, 7)], WHITE)
    return img


def t_porcelain():
    img = new()
    for y in range(16):
        fill(img, (0, y, 15, y), tint((120, 84, 64), 24 if y % 4 == 0 else -6 if y % 4 == 2 else 0))
    return img


def t_valve_wheel():
    img = new()
    brushed(img, (0, 0, 15, 15), (200, 50, 46), 30, var=2)
    bevel(img, (0, 0, 15, 15), hi=30, lo=-40)
    return img


def t_gear_hatch():
    img = panel(seed=31)
    circle(img, 7.5, 7.5, 0, 4.6, GRAPHITE_DK)
    px = img.load()
    for y in range(16):
        for x in range(16):
            a = math.atan2(y - 7.5, x - 7.5)
            r = math.hypot(x - 7.5, y - 7.5)
            if r < 4.2 and (r < 2.8 or int((a + math.pi) / (math.pi / 4)) % 2 == 0):
                px[x, y] = c4(tint(SAFETY, -40))
    circle(img, 7.5, 7.5, 0, 1.0, GRAPHITE_DK)
    return img


def t_robot():
    img = new()
    brushed(img, (0, 0, 15, 15), (232, 140, 40), 32, var=2)
    bevel(img, (0, 0, 15, 15))
    fill(img, (0, 7, 15, 8), GRAPHITE)
    return img


def t_hopper():
    img = plain_steel(STEEL_DK, 33)
    for y in range(4, 16, 4):
        fill(img, (1, y, 14, y), GRAPHITE)
    hazard(img, (0, 0, 15, 1))
    return img


# ---------------------------------------------------------------- 模型
FACES = ("north", "south", "east", "west", "up", "down")


def el(frm, to, tex, faces=FACES, uv_full=False, over=None, cull=True, rot=None):
    """一个长方体。tex 是贴图变量名（不带 #）；over 按面覆盖贴图变量；uv_full 让每个面都用整张贴图。"""
    out = {"from": list(frm), "to": list(to), "faces": {}}
    bound = {"north": frm[2] == 0, "south": to[2] == 16, "west": frm[0] == 0, "east": to[0] == 16,
             "down": frm[1] == 0, "up": to[1] == 16}
    for f in faces:
        face = {"texture": "#" + (over or {}).get(f, tex)}
        if uv_full:
            face["uv"] = [0, 0, 16, 16]
        if cull and bound[f]:
            face["cullface"] = f
        out["faces"][f] = face
    if rot:
        out["rotation"] = rot
    return out


def model(textures, elements, render_type=None, ao=True):
    m = {"parent": "minecraft:block/block", "textures": dict(textures), "elements": elements}
    m["textures"].setdefault("particle", next(iter(textures.values())))
    if render_type:
        m["render_type"] = render_type
    if not ao:
        m["ambientocclusion"] = False
    return m


def cube(**tex):
    """满方块：all / side / top / bottom / front 贴图变量。"""
    side = "side" if "side" in tex else "all"
    over = {}
    if "top" in tex:
        over["up"] = "top"
    if "bottom" in tex:
        over["down"] = "bottom"
    elif "top" in tex:
        over["down"] = "top"
    if "front" in tex:
        over["north"] = "front"
    return [el((0, 0, 0), (16, 16, 16), side, over=over)]


def beam_frame():
    e, s = [], 2
    for a in (0, 16 - s):
        for b in (0, 16 - s):
            # 贴着方块边界的面带 cullface：靠着不透明方块时被剔除；相邻钢框架之间由 FrameCasingBlock.skipRendering 剔除
            e.append(el((a, 0, b), (a + s, 16, b + s), "beam"))
            e.append(el((0, a, b), (16, a + s, b + s), "beam"))
            e.append(el((a, b, 0), (a + s, b + s, 16), "beam"))
    return e


def controller():
    return [el((0, 0, 0), (16, 16, 16), "side", over={"north": "front", "up": "top", "down": "top"}),
            el((0, 13, -1), (16, 16, 0), "front", cull=False), el((0, 0, -1), (16, 4, 0), "front", cull=False),
            el((0, 4, -1), (3, 13, 0), "front", cull=False), el((13, 4, -1), (16, 13, 0), "front", cull=False)]


def port_item():
    return [el((0, 0, 0), (16, 16, 16), "body", over={"north": "face"}),
            el((3, 3, -1), (13, 13, 0), "conn", uv_full=True, cull=False)]


def port_fluid():
    return [el((0, 0, 0), (16, 16, 16), "body", over={"north": "face"}),
            el((4, 2, -2), (12, 14, 0), "conn", uv_full=True, cull=False),
            el((2, 4, -2), (14, 12, 0), "conn", uv_full=True, cull=False)]


def port_energy():
    return [el((0, 0, 0), (16, 16, 16), "body", over={"north": "face"}),
            el((3, 4, -1), (6, 12, 0), "conn", uv_full=True, cull=False),
            el((10, 4, -1), (13, 12, 0), "conn", uv_full=True, cull=False),
            el((3.5, 4.5, -3), (5.5, 11.5, -1), "conn", uv_full=True, cull=False),
            el((10.5, 4.5, -3), (12.5, 11.5, -1), "conn", uv_full=True, cull=False)]


def port_shaft():
    return [el((0, 0, 0), (16, 16, 16), "body", over={"north": "face"}),
            el((4, 4, -1), (12, 12, 0), "flange", uv_full=True, cull=False),
            el((6, 6, -3), (10, 10, -1), "conn", uv_full=True, cull=False)]


def port_link():
    return [el((0, 0, 0), (16, 16, 16), "body", over={"north": "face"}),
            el((4, 4, -2), (12, 12, 0), "conn", uv_full=True, cull=False)]


def motor():
    return [el((1, 0, 2), (15, 2, 14), "base"),
            el((3, 3, 4), (13, 13, 12), "body", over={"east": "end", "west": "end"}),
            el((3, 4, 3), (13, 12, 13), "body", over={"east": "end", "west": "end"}),
            el((4, 2, 5), (12, 3, 11), "base"),
            el((0, 7, 7), (3, 9, 9), "shaft", uv_full=True), el((13, 7, 7), (16, 9, 9), "shaft", uv_full=True),
            el((6, 13, 6), (10, 15, 10), "box", uv_full=True)]


def blower():
    return [el((1, 0, 1), (15, 2, 15), "base"),
            el((2, 2, 2), (14, 12, 14), "body", over={"up": "fan", "north": "fan"}),
            el((5, 12, 5), (11, 15, 11), "motor", uv_full=True)]


def pump():
    return [el((1, 0, 1), (15, 2, 15), "base"),
            el((3, 2, 3), (13, 11, 13), "body", over={"north": "fan"}),
            el((6, 4, 0), (10, 8, 3), "pipe", uv_full=True), el((6, 11, 6), (10, 16, 10), "pipe", uv_full=True),
            el((5, 11, 9), (11, 15, 15), "motor", uv_full=True)]


def creative():
    return [el((0, 0, 0), (16, 2, 16), "frame"), el((0, 14, 0), (16, 16, 16), "frame"),
            el((0, 2, 0), (2, 14, 2), "frame"), el((14, 2, 0), (16, 14, 2), "frame"),
            el((0, 2, 14), (2, 14, 16), "frame"), el((14, 2, 14), (16, 14, 16), "frame"),
            el((3, 3, 3), (13, 13, 13), "core", uv_full=True)]


def pipe_core(r=3):
    a, b = 8 - r, 8 + r
    return [el((a, a, a), (b, b, b), "pipe", uv_full=True)]


def pipe_arm(r=3, flange=True):
    a, b = 8 - r, 8 + r
    e = [el((a, a, 0), (b, b, a), "pipe", faces=("east", "west", "up", "down"), cull=False)]
    if flange:
        e.append(el((a - 1, a - 1, 0), (b + 1, b + 1, 1), "flange", cull=False))
    return e


def shaft_rod():
    return [el((6, 0, 6), (10, 16, 10), "shaft", over={"up": "end", "down": "end"}, cull=False)]


def shaft_collar():
    # 每格一个居中的轴承卡箍（静止），相邻两格拼起来间距均匀；轴身由渲染器转动
    return [el((5, 7, 5), (11, 9, 11), "collar", cull=False)]


def shaft_model():
    return shaft_rod() + shaft_collar()


def sensor():
    return [el((2, 2, 0), (14, 14, 2), "base"),
            el((4, 4, 2), (12, 12, 8), "body", over={"south": "face"}),
            el((7, 12, 4), (9, 15, 6), "base", uv_full=True)]


def funnel():
    """物流漏斗：FACING 指北时底板贴北面的容器，喇叭口朝南。"""
    return [el((1, 1, 0), (15, 15, 3), "frame"),
            el((3, 3, 3), (13, 13, 7), "body"),
            el((2, 2, 7), (14, 14, 9), "frame", over={"south": "mouth"})]


def t_funnel_mouth():
    img = new()
    brushed(img, (0, 0, 15, 15), (190, 150, 70), 41)
    bevel(img, (0, 0, 15, 15))
    fill(img, (3, 3, 12, 12), (28, 26, 24))
    fill(img, (5, 5, 10, 10), (14, 13, 12))
    return img


def gearbox():
    return [el((2, 2, 2), (14, 14, 14), "body", over={"north": "hatch"}),
            el((6, 6, 0), (10, 10, 2), "shaft", uv_full=True), el((6, 6, 14), (10, 10, 16), "shaft", uv_full=True),
            el((1, 0, 1), (15, 2, 15), "base")]


def valve():
    return [el((5, 5, 0), (11, 11, 16), "pipe", uv_full=True),
            el((4, 4, 4), (12, 12, 12), "body"),
            el((7, 12, 7), (9, 14, 9), "body", uv_full=True),
            el((3, 14, 3), (13, 15, 13), "wheel", uv_full=True)]


def conveyor():
    return [el((2, 1, 0), (14, 4, 16), "belt", over={"east": "rail", "west": "rail", "down": "rail"}),
            el((0, 0, 0), (2, 6, 16), "rail", uv_full=True), el((14, 0, 0), (16, 6, 16), "rail", uv_full=True)]


def sorter():
    return conveyor() + [el((2, 6, 6), (14, 11, 10), "gate", over={"north": "gate_face", "south": "gate_face"}),
                         el((2, 4, 7), (3, 6, 9), "gate", uv_full=True), el((13, 4, 7), (14, 6, 9), "gate", uv_full=True)]


def robotic_arm():
    return [el((3, 0, 3), (13, 3, 13), "base"), el((5, 3, 5), (11, 6, 11), "arm"),
            el((7, 6, 7), (9, 14, 9), "arm", uv_full=True), el((7, 12, 1), (9, 14, 7), "arm", uv_full=True),
            el((6, 10, 0), (10, 12, 2), "base", uv_full=True)]


def bench():
    legs = [el((x, 0, z), (x + 2, 12, z + 2), "leg", uv_full=True) for x in (1, 13) for z in (1, 13)]
    return legs + [el((0, 12, 0), (16, 15, 16), "side", over={"up": "top"}),
                   el((2, 4, 2), (14, 5, 14), "leg", uv_full=True)]


def hand_crusher():
    return [el((1, 0, 1), (15, 10, 15), "side", over={"up": "top"}),
            el((3, 10, 3), (13, 14, 13), "hopper"),
            el((15, 5, 7), (16, 7, 9), "crank", uv_full=True), el((15.5, 7, 7.5), (16, 13, 8.5), "crank", uv_full=True)]


def plc():
    return [el((1, 0, 1), (15, 15, 15), "panel", over={"up": "top", "down": "top"}),
            el((0, 15, 0), (16, 16, 16), "top")]


def data_cable():
    return [el((5, 5, 5), (11, 11, 11), "data", uv_full=True)]


def arrester():
    e = [el((3, 0, 3), (13, 3, 13), "base"), el((6, 3, 6), (10, 15, 10), "porcelain", uv_full=True)]
    for y in (5, 8, 11):
        e.append(el((4.5, y, 4.5), (11.5, y + 1, 11.5), "porcelain", uv_full=True))
    e.append(el((5, 15, 5), (11, 16, 11), "cap", uv_full=True))
    return e


def mirror_z(elements):
    """前后翻转（物品模型用：让传感器的屏幕朝向观察者）。"""
    out = []
    for e in elements:
        e = json.loads(json.dumps(e))
        z1, z2 = e["from"][2], e["to"][2]
        e["from"][2], e["to"][2] = 16 - z2, 16 - z1
        f = e["faces"]
        f["north"], f["south"] = f.get("south"), f.get("north")
        e["faces"] = {k: v for k, v in f.items() if v}
        for v in e["faces"].values():
            if v.get("cullface") in ("north", "south"):
                v["cullface"] = "south" if v["cullface"] == "north" else "north"
        out.append(e)
    return out


def breaker_body():
    return [el((3, 3, 3), (13, 13, 13), "body", over={"north": "face", "south": "face"})]


def breaker_lever(up):
    return [el((7, 9 if up else 5, 1), (9, 11 if up else 7, 3), "lever", uv_full=True)]


# ---------------------------------------------------------------- 方块状态
def rot6(m):
    return {f"facing={f}": dict({"model": m}, **r) for f, r in {
        "north": {}, "east": {"y": 90}, "south": {"y": 180}, "west": {"y": 270}, "up": {"x": 270}, "down": {"x": 90}}.items()}


def running_frames(front, n=8):
    """控制器运行动画：亮色像素（曲线、指示灯）随一道扫描光从左到右明暗起伏，红黄绿指示灯轮流闪。"""
    import colorsys, math
    frames = []
    src = front.convert("RGBA")
    for k in range(n):
        img = src.copy()
        px = img.load()
        for y in range(16):
            for x in range(16):
                r, g, b, a = px[x, y]
                h, l, sat = colorsys.rgb_to_hls(r / 255, g / 255, b / 255)
                if sat < 0.35 or l < 0.25:
                    continue
                phase = math.cos(2 * math.pi * (x / 16 - k / n))
                f = 0.7 + 0.5 * max(0.0, phase)
                if y <= 3:
                    # 指示灯：每盏错开相位闪烁
                    f = 1.25 if (x + k) % 3 == 0 else 0.55
                px[x, y] = (min(255, int(r * f)), min(255, int(g * f)), min(255, int(b * f)), a)
        frames.append(img)
    return frames


def rot4(m, prop="facing"):
    return {f"{prop}={f}": dict({"model": m}, **({"y": y} if y else {})) for f, y in
            {"north": 0, "east": 90, "south": 180, "west": 270}.items()}


def multipart_arms(core, arm):
    parts = [{"apply": {"model": core}}]
    for f, r in {"north": {}, "east": {"y": 90}, "south": {"y": 180}, "west": {"y": 270},
                 "up": {"x": 270}, "down": {"x": 90}}.items():
        parts.append({"when": {f: "true"}, "apply": dict({"model": arm}, **r)})
    return parts


# ---------------------------------------------------------------- 写出
class Writer:
    def __init__(self, assets):
        self.assets = assets
        self.count = 0

    def json(self, rel, data):
        p = os.path.join(self.assets, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "w", encoding="utf-8") as f:
            json.dump(data, f, indent=2, ensure_ascii=False)
            f.write("\n")

    def tex(self, name, img):
        p = os.path.join(self.assets, "textures", "block", name + ".png")
        os.makedirs(os.path.dirname(p), exist_ok=True)
        img.save(p)
        return "mi:block/" + name

    def anim(self, name, frames, frametime):
        """竖排帧的动画贴图（原版 .mcmeta 动画）。"""
        strip = Image.new("RGBA", (16, 16 * len(frames)))
        for i, f in enumerate(frames):
            strip.paste(f, (0, 16 * i))
        ref = self.tex(name, strip)
        with open(os.path.join(self.assets, "textures", "block", name + ".png.mcmeta"), "w", encoding="utf-8") as f:
            json.dump({"animation": {"frametime": frametime, "interpolate": False}}, f)
        return ref

    def block(self, name, textures, elements, states=None, item=None, render_type=None):
        """textures：变量名 → 贴图名或 PIL 图（图会按 name_变量名 存盘）。"""
        tmap = {}
        for k, v in textures.items():
            tmap[k] = self.tex(f"{name}_{k}" if k not in ("all",) else name, v) if isinstance(v, Image.Image) else v
        self.json(f"models/block/{name}.json", model(tmap, elements, render_type))
        self.json(f"blockstates/{name}.json", states or {"variants": {"": {"model": f"mi:block/{name}"}}})
        self.json(f"models/item/{name}.json", {"parent": item or f"mi:block/{name}"})
        self.count += 1
        return tmap

    def part(self, name, tmap, elements, render_type=None):
        self.json(f"models/block/{name}.json", model(tmap, elements, render_type))


def apply(assets, controllers, ores):
    """生成全部方块的外观；controllers：控制器名 → 强调色，ores：矿石名 → 斑点颜色。"""
    import art_controllers
    art_controllers.check(controllers)
    w = Writer(assets)
    casing = w.tex("machine_casing", t_casing())
    refractory = w.tex("refractory_bricks", bricks((204, 178, 138), (118, 104, 90), 3))
    coke = w.tex("coke_oven_bricks", bricks((132, 70, 52), (60, 48, 44), 4))
    for name, tex in {"machine_casing": casing, "refractory_bricks": refractory, "coke_oven_bricks": coke,
                      "insulation": t_insulation(), "limestone": t_limestone(), "jaw_plate": t_jaw_plate(),
                      "turbine_rotor": t_turbine_rotor(), "iron_turbine_rotor": t_turbine_rotor(iron=True),
                      "copper_coil": t_copper_coil()}.items():
        w.block(name, {"all": tex}, cube(all=1))
    # 成型后外壳的连接纹理：整座结构外表面合成一块，只在外轮廓留边框
    casing_inner = new()
    brushed(casing_inner, (0, 0, 15, 15), STEEL, 2)
    ctm = {"machine_casing": ctm_tiles(casing_inner, tint(STEEL_DK, -24), STEEL_DK),
           "refractory_bricks": ctm_tiles(Image.open(os.path.join(w.assets, "textures", "block", "refractory_bricks.png")).convert("RGBA"),
                                          (92, 80, 68), (150, 128, 102)),
           "coke_oven_bricks": ctm_tiles(Image.open(os.path.join(w.assets, "textures", "block", "coke_oven_bricks.png")).convert("RGBA"),
                                         (42, 32, 30), (88, 50, 40))}
    for name, tiles in ctm.items():
        for k, img in tiles.items():
            w.tex(f"{name}_ctm_{k}", img)
    w.block("steel_frame", {"beam": w.tex("steel_frame", t_beam())}, beam_frame(), render_type="minecraft:cutout")
    w.block("industrial_glass", {"all": t_glass()}, cube(all=1), render_type="minecraft:translucent")

    for name, (accent, icon) in MODULES.items():
        w.block(name, {"side": w.tex(name, module_side(accent, icon)), "top": w.tex(name + "_top", module_top(accent))},
                cube(side=1, top=1))

    bricks_side = {"blast_furnace_controller": refractory, "hot_stove_controller": refractory,
                   "converter_controller": refractory, "electric_arc_furnace_controller": refractory,
                   "coke_oven_controller": coke, "brick_furnace_controller": refractory}
    for name, accent in controllers.items():
        side = bricks_side.get(name, casing)
        # 手绘正面（art_controllers）；没画的才退回通用模板
        hand = art_controllers.get(name, accent)
        if hand:
            front, frames, frametime = hand
        else:
            front = t_controller_front(accent)
            frames, frametime = running_frames(front), 2
        tm = {"front": w.tex(name + "_front", front), "side": side, "top": side}
        w.json(f"models/block/{name}.json", model(tm, controller()))
        # 运行中：正面屏幕和指示灯动起来（动画贴图）
        tma = dict(tm, front=w.anim(name + "_front_active", frames, frametime))
        w.json(f"models/block/{name}_active.json", model(tma, controller()))
        variants = {}
        for active in (False, True):
            for k, v in rot4(f"mi:block/{name}" + ("_active" if active else "")).items():
                variants[f"active={'true' if active else 'false'},{k}"] = v
        w.json(f"blockstates/{name}.json", {"variants": variants})
        w.json(f"models/item/{name}.json", {"parent": f"mi:block/{name}"})

    ports = {
        "item_input_port": (ITEM_C, False, port_item, "hatch"), "item_output_port": (ITEM_C, True, port_item, "hatch"),
        "fluid_input_port": (FLUID_C, False, port_fluid, "flange"), "fluid_output_port": (FLUID_C, True, port_fluid, "flange"),
        "lv_energy_port": (LV_C, False, port_energy, "term"), "lv_energy_output_port": (LV_C, True, port_energy, "term"),
        "mv_energy_port": (MV_C, False, port_energy, "term"), "mv_energy_output_port": (MV_C, True, port_energy, "term"),
        "hv_energy_port": (HV_C, False, port_energy, "term"), "hv_energy_output_port": (HV_C, True, port_energy, "term"),
        "ehv_energy_port": (EHV_C, False, port_energy, "term"), "ehv_energy_output_port": (EHV_C, True, port_energy, "term"),
        "uhv_energy_port": (UHV_C, False, port_energy, "term"), "uhv_energy_output_port": (UHV_C, True, port_energy, "term"),
        "heat_port": (HEAT_C, False, port_fluid, "flange"),
        "shaft_port": (SHAFT_C, False, port_shaft, "shaft"), "shaft_output_port": (SHAFT_C, True, port_shaft, "shaft"),
        "link_input_port": (LINK_IN, False, port_link, "link"), "link_output_port": (LINK_OUT, True, port_link, "link"),
    }
    shaft_tex = w.tex("shaft", t_shaft())
    for name, (color, out, shape, conn) in ports.items():
        tm = {"body": w.tex(name, t_port_body(color, out)), "face": w.tex(name + "_face", t_port_face(color))}
        if conn == "hatch":
            tm["conn"] = w.tex(name + "_conn", t_hatch(color, out))
        elif conn == "flange":
            tm["conn"] = w.tex(name + "_conn", t_flange(color, out))
        elif conn == "term":
            tm["conn"] = w.tex(name + "_conn", t_terminal(color))
        elif conn == "shaft":
            tm["conn"] = shaft_tex
            tm["flange"] = w.tex(name + "_conn", t_plain(color))
        else:
            tm["conn"] = w.tex(name + "_conn", t_hatch(color, out))
        w.json(f"models/block/{name}.json", model(tm, shape()))
        w.json(f"blockstates/{name}.json", {"variants": rot6(f"mi:block/{name}")})
        w.json(f"models/item/{name}.json", {"parent": f"mi:block/{name}"})

    base = w.tex("machine_base", plain_steel(GRAPHITE, 34))
    # 运行中（powered=true）：风扇转动（动画贴图）
    fan_spin = w.anim("fan_spin", [t_fan(r) for r in (0, 22, 45, 67)], 1)
    tm = w.block("electric_motor", {"base": base, "body": t_motor_body((60, 110, 150)), "end": t_fan(), "shaft": shaft_tex,
                                    "box": t_plain((70, 76, 84))}, motor())
    w.part("electric_motor_running", dict(tm, end=fan_spin), motor())
    w.json("blockstates/electric_motor.json", {"variants": {"powered=false": {"model": "mi:block/electric_motor"},
                                                            "powered=true": {"model": "mi:block/electric_motor_running"}}})
    tm = w.block("air_blower", {"base": base, "body": t_motor_body((150, 170, 180)), "fan": t_fan(),
                                "motor": t_motor_body((60, 110, 150))}, blower())
    w.part("air_blower_running", dict(tm, fan=fan_spin), blower())
    w.json("blockstates/air_blower.json", {"variants": {"powered=false": {"model": "mi:block/air_blower"},
                                                        "powered=true": {"model": "mi:block/air_blower_running"}}})
    w.block("water_pump", {"base": base, "body": t_motor_body((50, 110, 190)), "fan": t_flange(FLUID_C, False),
                           "pipe": t_pipe(STEEL, FLUID_C), "motor": t_motor_body((60, 110, 150))}, pump())
    w.block("seawater_pump", {"base": base, "body": t_motor_body((40, 150, 170)), "fan": t_flange(FLUID_C, False),
                              "pipe": t_pipe(STEEL, FLUID_C), "motor": t_motor_body((60, 110, 150))}, pump())
    for name, color in {"creative_motor": (200, 90, 230), "creative_generator": (240, 90, 190)}.items():
        w.block(name, {"frame": t_plain((70, 50, 80)), "core": t_creative(color)}, creative())

    # 管道：六向连接（multipart），物品模型是一段直管
    flange = w.tex("pipe_flange", plain_steel(STEEL_DK, 22))
    for name, (base_c, band) in {"copper_fluid_pipe": (COPPER, (240, 180, 120)), "steel_fluid_pipe": (STEEL, FLUID_C),
                                 "lined_fluid_pipe": ((120, 84, 64), (232, 128, 44)),
                                 "insulated_steel_fluid_pipe": ((196, 200, 204), (120, 126, 134)),
                                 "heat_traced_fluid_pipe": ((196, 200, 204), (226, 92, 40)),
                                 "stainless_steel_fluid_pipe": ((214, 218, 224), (90, 170, 160)),
                                 "high_pressure_pipe": ((96, 100, 110), (230, 200, 60))}.items():
        tm = {"pipe": w.tex(name, t_pipe(base_c, band)), "flange": flange}
        w.part(name, tm, pipe_core())
        w.part(name + "_arm", tm, pipe_arm())
        w.part(name + "_inventory", tm, [el((5, 5, 0), (11, 11, 16), "pipe", uv_full=True),
                                         el((4, 4, 0), (12, 12, 1), "flange"), el((4, 4, 15), (12, 12, 16), "flange")])
        w.json(f"blockstates/{name}.json", {"multipart": multipart_arms(f"mi:block/{name}", f"mi:block/{name}_arm")})
        w.json(f"models/item/{name}.json", {"parent": f"mi:block/{name}_inventory"})

    # 电缆：LV 细（4 像素）黄带，MV 粗（6 像素）红带；传动轴按轴向旋转
    cables = {"lv_cable": (2, w.tex("lv_cable", t_cable((40, 42, 46), LV_C))),
              "mv_cable": (3, w.tex("mv_cable", t_cable((40, 42, 46), MV_C))),
              "hv_cable": (3, w.tex("hv_cable", t_cable((150, 156, 164), HV_C))),
              "ehv_cable": (4, w.tex("ehv_cable", t_cable((150, 156, 164), EHV_C))),
              "uhv_cable": (5, w.tex("uhv_cable", t_cable((170, 176, 184), UHV_C))),
              "heat_pipe": (4, w.tex("heat_pipe", t_pipe((196, 200, 204), HEAT_C))),
              "superconducting_cable": (4, w.tex("superconducting_cable", t_cable((200, 226, 240), SC_C)))}
    for name, (r, t) in cables.items():
        tm = {"pipe": t}
        w.part(name, tm, pipe_core(r))
        w.part(name + "_arm", tm, pipe_arm(r, flange=False))
        w.part(name + "_inventory", tm, [el((8 - r, 8 - r, 0), (8 + r, 8 + r, 16), "pipe", uv_full=True)])
        w.json(f"blockstates/{name}.json", {"multipart": multipart_arms(f"mi:block/{name}", f"mi:block/{name}_arm")})
        w.json(f"models/item/{name}.json", {"parent": f"mi:block/{name}_inventory"})
    collar = w.tex("shaft_collar", t_shaft_collar())
    shaft_tm = {"shaft": shaft_tex, "end": flange, "collar": collar}
    w.json("models/block/shaft.json", model(shaft_tm, shaft_collar()))
    w.json("models/block/shaft_rod.json", model(shaft_tm, shaft_rod()))
    w.json("models/block/shaft_full.json", model(shaft_tm, shaft_model()))
    w.json("blockstates/shaft.json", {"variants": {
        f"axis={a}": dict({"model": "mi:block/shaft"}, **r)
        for a, r in {"x": {"x": 90, "y": 90}, "y": {}, "z": {"x": 90}}.items()}})
    w.json("models/item/shaft.json", {"parent": "mi:block/shaft_full"})

    # 断路器：外壳 + 手柄（合闸朝上、跳闸朝下）+ 电缆接线
    # 直流断路器（主规格 4.6）：蓝灰外壳、蓝色手柄，面板下方一条白色「直流」符号（实线 + 虚线）
    breakers = {f"{t}_breaker": (f"{t}_cable", False) for t in ("lv", "mv", "hv", "ehv", "uhv")}
    breakers.update({f"{t}_dc_breaker": (f"{t}_cable", True) for t in ("lv", "mv", "hv", "ehv", "uhv")})
    for name, (tier, dc) in breakers.items():
        color = {"lv_cable": LV_C, "mv_cable": MV_C, "hv_cable": HV_C, "ehv_cable": EHV_C, "uhv_cable": UHV_C}[tier]
        import art_sensors
        face = art_sensors.breaker_face(color, dc)  # 手画面板（tools/art_sensors.py）
        tm = {"body": w.tex(name, t_plain((96, 110, 140) if dc else (110, 116, 124))), "face": w.tex(name + "_face", face),
              "lever": w.tex(name + "_lever", t_plain((60, 120, 220) if dc else (210, 60, 50)))}
        w.part(name, tm, breaker_body())
        w.part(name + "_on", tm, breaker_lever(True))
        w.part(name + "_off", tm, breaker_lever(False))
        parts = [{"apply": {"model": f"mi:block/{name}"}},
                 {"when": {"open": "false"}, "apply": {"model": f"mi:block/{name}_on"}},
                 {"when": {"open": "true"}, "apply": {"model": f"mi:block/{name}_off"}}]
        parts += multipart_arms(f"mi:block/{tier}", f"mi:block/{tier}_arm")[1:]
        w.json(f"blockstates/{name}.json", {"multipart": parts})
        w.json(f"models/item/{name}.json", {"parent": f"mi:block/{name}"})

    sensor_colors = {"temperature": (220, 90, 60), "pressure": (90, 160, 220), "level": (60, 200, 200),
                     "inventory": (200, 160, 60), "power": (230, 220, 70), "flow": (80, 170, 240),
                     "rpm": (240, 150, 50), "counter": (120, 220, 130), "structure": (170, 180, 200),
                     "high_temperature": (240, 140, 40), "ultra_high_temperature": (230, 230, 240), "pyrometer": (200, 120, 60),
                     "vibration": (20, 90, 110), "precise_vibration": (40, 160, 170)}
    for kind, color in sensor_colors.items():
        name = kind + "_sensor"
        tm = w.block(name, {"base": base, "body": t_plain((92, 98, 106)), "face": t_sensor_face(color, kind)}, sensor(),
                     states={"variants": rot6(f"mi:block/{name}")}, item=f"mi:block/{name}_inventory")
        w.part(name + "_inventory", tm, mirror_z(sensor()))

    w.block("gearbox", {"body": t_plain(STEEL_DK), "hatch": t_gear_hatch(), "shaft": shaft_tex, "base": base},
            gearbox(), states={"variants": rot6("mi:block/gearbox")})
    w.block("valve", {"pipe": w.tex("steel_fluid_pipe", t_pipe(STEEL, FLUID_C)), "body": t_plain(STEEL_DK),
                      "wheel": t_valve_wheel()}, valve(), states={"variants": rot6("mi:block/valve")})
    belt, rail = t_belt(), t_rail()
    w.block("conveyor", {"belt": belt, "rail": rail}, conveyor(), states={"variants": rot4("mi:block/conveyor")})
    # 快速 / 极速传送带：同一模型，带面配色和纹路速度不同
    w.block("fast_conveyor", {"belt": t_belt(4, (58, 52, 30), (200, 160, 40)), "rail": rail}, conveyor(),
            states={"variants": rot4("mi:block/fast_conveyor")})
    w.block("express_conveyor", {"belt": t_belt(8, (30, 44, 58), (80, 170, 230), period=16), "rail": rail}, conveyor(),
            states={"variants": rot4("mi:block/express_conveyor")})
    for n in ("conveyor_belt", "sorter_belt", "fast_conveyor_belt", "express_conveyor_belt"):
        w.json(f"textures/block/{n}.png.mcmeta", {"animation": {"frametime": 1}})
    gate_face = panel((80, 90, 120), GRAPHITE, 36)
    w.block("sorter", {"belt": belt, "rail": rail, "gate": t_plain((80, 90, 120)), "gate_face": gate_face}, sorter(),
            states={"variants": rot4("mi:block/sorter")})
    # 机械臂：方块模型只有底座，转台以上（立柱、横臂、夹爪）由方块实体渲染器转动；物品栏图标用完整模型
    arm_tm = w.block("robotic_arm", {"base": base, "arm": t_robot()}, robotic_arm()[:2],
                     states={"variants": rot4("mi:block/robotic_arm")}, item="mi:block/robotic_arm_full")
    w.part("robotic_arm_head", arm_tm, robotic_arm()[2:])
    w.part("robotic_arm_full", arm_tm, robotic_arm())
    funnel_tm = w.block("item_funnel", {"frame": t_plain((190, 150, 70)), "body": t_plain(STEEL_DK), "mouth": t_funnel_mouth()},
                        funnel(), states={"variants": rot6("mi:block/item_funnel")}, item="mi:block/item_funnel_inventory")
    w.part("item_funnel_inventory", funnel_tm, mirror_z(funnel()))
    w.block("hand_assembly_bench", {"top": t_wood_top(), "side": t_plain((150, 110, 70), var=4), "leg": t_plain(STEEL_DK)},
            bench())
    w.block("hand_crusher", {"side": panel((130, 130, 126), STEEL_DK, 37), "top": t_hopper(), "hopper": t_hopper(),
                             "crank": t_valve_wheel()}, hand_crusher())
    w.block("basic_controller", {"panel": t_plc(), "top": plain_steel(GRAPHITE, 38)}, plc())
    w.block("programmable_controller", {"panel": t_plc_rack(), "top": plain_steel(GRAPHITE, 39)}, plc())
    w.block("factory_controller", {"panel": t_factory_console(), "top": plain_steel(GRAPHITE, 43)}, plc())
    w.block("telemetry_board", {"screen": t_telemetry_screen(), "body": t_plain(GRAPHITE)}, telemetry_board(),
            states={"variants": rot4("mi:block/telemetry_board")})
    dot_matrix_display(w)
    w.block("data_cable", {"data": t_data()}, data_cable())
    w.block("overvoltage_protector", {"base": base, "porcelain": t_porcelain(), "cap": t_plain(MV_C)}, arrester())

    # 矿石：原版石头 + 矿簇覆盖层（同原版草方块侧面的两层画法），资源包换石头贴图时矿石跟着变
    ore_colors = {"sphalerite_ore": (176, 128, 56), "bauxite_ore": (184, 96, 58), "fluorite_ore": (150, 96, 206),
                  "rock_salt_ore": (236, 222, 222), "chromite_ore": (40, 36, 40), "pentlandite_ore": (196, 176, 96),
                  "cassiterite_ore": (70, 50, 40), "magnetite_ore": (30, 30, 34), "hematite_ore": (150, 50, 40),
                  "chalcopyrite_ore": (200, 170, 60), "bituminous_coal_ore": (24, 22, 22), "cryolite_ore": (225, 232, 240)}
    # 深板岩变体复用本体的矿簇贴图、底换深板岩；下界、末地矿石底换下界岩、末地石
    import art_ores
    art_ores.check(ores)
    hosts = {"native_sulfur_ore": "minecraft:block/netherrack", "sperrylite_ore": "minecraft:block/end_stone"}
    for i, (name, spot) in enumerate(ores.items()):
        color = ore_colors.get(name, spot)
        base = name[len("deepslate_"):] if name.startswith("deepslate_") else None
        host = "minecraft:block/deepslate" if base else hosts.get(name, "minecraft:block/stone")
        for g in (1, 2, 3):
            if base:
                overlay = "mi:block/" + (f"{base}_{g}" if g != 2 else base)
            else:
                img = art_ores.overlay(name, g)  # 手画的矿簇（tools/art_ores.py）
                overlay = w.tex(f"{name}_{g}" if g != 2 else name, img if img else ore_overlay(500 + i, color, g))
            tm = {"particle": host, "stone": host, "ore": overlay}
            w.part(f"{name}_{g}", tm, [el((0, 0, 0), (16, 16, 16), "stone"), el((0, 0, 0), (16, 16, 16), "ore")],
                   render_type="minecraft:cutout")
        w.json(f"blockstates/{name}.json", {"variants": {f"grade={g}": {"model": f"mi:block/{name}_{g}"} for g in (1, 2, 3)}})
        w.json(f"models/item/{name}.json", {"parent": f"mi:block/{name}_2"})
    return w.count
