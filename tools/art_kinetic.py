"""会动的方块：静止部分的方块模型 + 动画部件的独立模型（由 KineticRenderer 按转速转动 / 往复）。

约定
- 部件模型和方块模型同一坐标系、同一朝向；按轴放置的部件（水车、轴头）轴线沿 Y，方块状态 axis 负责转到实际方向。
- 只用 22.5° 倍数的角度：整 90° 的部分直接换算坐标，余下的 ±22.5° / ±45° 用元素旋转。
- 贴图风格沿用 mi_style（拉丝钢、斜面高光、螺栓），木件用深色油浸木 + 铁箍。
"""
import math
import random

import mi_style as ms
from mi_style import (STEEL, STEEL_LT, STEEL_DK, GRAPHITE, GRAPHITE_DK, SAFETY, SHAFT_C, COPPER,
                      new, brushed, bevel, fill, bolt, circle, tint, c4, mix, model)

FACES = ("north", "south", "east", "west", "up", "down")
WOOD = (150, 104, 60)
WOOD_DK = (92, 62, 36)
WOOD_OIL = (78, 54, 36)


# ---------------------------------------------------------------- 几何
def box(frm, to, tex, over=None, faces=FACES, uv_full=False):
    e = {"from": [round(v, 4) for v in frm], "to": [round(v, 4) for v in to], "faces": {}}
    for f in faces:
        face = {"texture": "#" + (over or {}).get(f, tex)}
        if uv_full:
            face["uv"] = [0, 0, 16, 16]
        e["faces"][f] = face
    return e


def _quad(p, k, axis, c):
    """绕 axis 过 c 的直线右手转 k×90°（精确换算坐标）。"""
    x, y, z = p[0] - c[0], p[1] - c[1], p[2] - c[2]
    for _ in range(k % 4):
        if axis == "y":
            x, z = z, -x
        elif axis == "x":
            y, z = -z, y
        else:
            x, y = -y, x
    return (x + c[0], y + c[1], z + c[2])


def polar(frm, to, tex, theta, axis="y", center=(8, 8, 8), **kw):
    """把在 0° 位置画好的长方体绕 axis 转 theta 度（22.5° 的倍数）。"""
    t = ((theta + 45) % 360) - 45
    k = int(round(t / 90))
    r = t - 90 * k
    a = _quad(frm, k, axis, center)
    b = _quad(to, k, axis, center)
    lo = [min(a[i], b[i]) for i in range(3)]
    hi = [max(a[i], b[i]) for i in range(3)]
    e = box(lo, hi, tex, **kw)
    if abs(r) > 1e-6:
        assert abs(r) in (22.5, 45), r
        e["rotation"] = {"origin": list(center), "axis": axis, "angle": r}
    return e


def ring(n, frm, to, tex, axis="y", center=(8, 8, 8), offset=0.0, **kw):
    step = 360 / n
    return [polar(frm, to, tex, offset + i * step, axis, center, **kw) for i in range(n)]


# ---------------------------------------------------------------- 贴图
def t_plank(seed=1, base=WOOD):
    """竖纹木板：两块板拼缝 + 木纹 + 钉眼。"""
    img = new()
    rnd = random.Random(seed)
    px = img.load()
    for x in range(16):
        col = tint(base, rnd.randint(-8, 8))
        for y in range(16):
            g = int(6 * math.sin((y + x * 3.1 + seed) * 0.9)) + rnd.randint(-3, 3)
            px[x, y] = c4(tint(col, g))
    for x in (0, 8):
        for y in range(16):
            px[x, y] = c4(tint(base, -42))
    for x, y in ((3, 2), (12, 2), (3, 13), (12, 13)):
        px[x, y] = c4(GRAPHITE)
    return img


def t_timber(seed=2, band=True):
    """油浸木方：深色木纹，中间一道铁箍和铆钉。"""
    img = new()
    rnd = random.Random(seed)
    px = img.load()
    for y in range(16):
        row = rnd.randint(-5, 5)
        for x in range(16):
            px[x, y] = c4(tint(WOOD_OIL, row + int(4 * math.sin(x * 0.7 + y * 0.2)) + rnd.randint(-2, 2)))
    bevel(img, (0, 0, 15, 15), hi=14, lo=-22)
    if band:
        brushed(img, (6, 0, 9, 15), STEEL_DK, seed + 5)
        for y in range(16):
            px[6, y] = c4(tint(STEEL_DK, 18))
            px[9, y] = c4(tint(STEEL_DK, -24))
        for y in (2, 7, 12):
            bolt(img, 7, y)
    return img


def t_hub():
    """铸铁轮毂：深色铸件 + 一圈螺栓。"""
    img = new()
    brushed(img, (0, 0, 15, 15), GRAPHITE, 61, var=2)
    bevel(img, (0, 0, 15, 15), hi=20, lo=-26)
    for a in range(0, 360, 60):
        x = int(round(7 + 4.5 * math.cos(math.radians(a))))
        y = int(round(7 + 4.5 * math.sin(math.radians(a))))
        bolt(img, x, y)
    circle(img, 7.5, 7.5, 0, 2.2, STEEL)
    circle(img, 7.5, 7.5, 0, 1.1, GRAPHITE_DK)
    return img


def t_disc_face():
    """飞轮侧面：拉丝钢盘，螺栓圈，一道红色平衡标记（转起来能看出转速）。"""
    img = new()
    brushed(img, (0, 0, 15, 15), STEEL, 71, var=4)
    px = img.load()
    for y in range(16):
        for x in range(16):
            r = math.hypot(x - 7.5, y - 7.5)
            if 5.2 <= r < 6.2:
                px[x, y] = c4(tint(STEEL_DK, -6))
            elif r < 2.6:
                px[x, y] = c4(GRAPHITE)
    for a in range(0, 360, 45):
        x = int(round(7 + 3.9 * math.cos(math.radians(a))))
        y = int(round(7 + 3.9 * math.sin(math.radians(a))))
        px[x, y] = c4(tint(STEEL_LT, 30))
        px[x + 1, y + 1] = c4(GRAPHITE)
    fill(img, (7, 0, 8, 3), (200, 50, 40))
    return img


def t_disc_rim():
    img = new()
    brushed(img, (0, 0, 15, 15), STEEL_DK, 73, var=3)
    for x in range(16):
        img.load()[x, 0] = c4(tint(STEEL_DK, 26))
        img.load()[x, 15] = c4(tint(STEEL_DK, -30))
    return img


def t_cast(color=(84, 92, 100), seed=81):
    """铸铁机座 / 轴承座：粗糙铸件面 + 斜边。"""
    img = new()
    rnd = random.Random(seed)
    px = img.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = c4(tint(color, rnd.randint(-6, 6)))
    bevel(img, (0, 0, 15, 15), hi=18, lo=-28)
    return img


def t_bearing():
    img = t_cast((70, 78, 86), 83)
    circle(img, 7.5, 7.5, 0, 3.6, (150, 126, 80))  # 铜轴瓦
    circle(img, 7.5, 7.5, 0, 2.4, GRAPHITE_DK)
    bolt(img, 1, 1)
    bolt(img, 13, 1)
    return img


# ---------------------------------------------------------------- 水车
def water_wheel():
    """轴线沿 Y、圆心 (8, 8)：8 片从轮毂伸到外缘的桨叶 + 两侧八边形轮缘 + 铸铁轮毂 + 轴。"""
    e = [box((6, 0, 6), (10, 16, 10), "axle", over={"up": "axle_end", "down": "axle_end"})]
    hub = 3.6
    s8 = hub * math.tan(math.pi / 8)
    e += [polar((8 - s8, 2, 8 - hub), (8 + s8, 14, 8 + hub), "hub", t) for t in (0, 45, 90, 135)]
    # 桨叶：木板沿径向，从轮毂一直到轮外缘
    e += ring(8, (8 - 0.75, 1, 8 - 8.2), (8 + 0.75, 15, 8 - 2.6), "paddle", offset=0)
    # 轮缘：两侧各一圈八边形木框，套在桨叶外端
    r, t = 6.6, 1.4
    hl = r * math.tan(math.pi / 8) + 0.3
    for y0, y1 in ((1.5, 3.5), (12.5, 14.5)):
        e += ring(8, (8 - hl, y0, 8 - r - t / 2), (8 + hl, y1, 8 - r + t / 2), "rim", offset=22.5)
    return e


def large_water_wheel():
    """大水车：直径 3 格，16 片桨叶、16 段轮缘、8 根轮辐，轮宽 14 像素。"""
    r = 22.0
    e = [box((6, 0, 6), (10, 16, 10), "axle", over={"up": "axle_end", "down": "axle_end"})]
    hub = 6.0
    e += [box((8 - hub, 1.5, 8 - hub / 2.4), (8 + hub, 14.5, 8 + hub / 2.4), "hub"),
          box((8 - hub / 2.4, 1.5, 8 - hub), (8 + hub / 2.4, 14.5, 8 + hub), "hub"),
          polar((8 - hub / 2.4, 1.4, 8 - hub), (8 + hub / 2.4, 14.6, 8 + hub), "hub", 45),
          polar((8 - hub / 2.4, 1.4, 8 - hub), (8 + hub / 2.4, 14.6, 8 + hub), "hub", -45)]
    hl = r * math.tan(math.pi / 16) + 0.35
    for y0, y1 in ((2, 4.5), (11.5, 14)):
        for i in range(4):
            e.append(polar((7, y0, 8 - r + 0.5), (9, y1, 8 + r - 0.5), "spoke", i * 45))
        # 斜撑：轮辐中段的横木，让大轮看着结实
        e += ring(8, (8 - 5.2, y0 + 0.3, 8 - 12.6), (8 + 5.2, y1 - 0.3, 8 - 11.2), "spoke", offset=22.5)
        e += ring(16, (8 - hl, y0 - 0.3, 8 - r - 1.0), (8 + hl, y1 + 0.3, 8 - r + 1.0), "rim")
    e += ring(16, (8 - 0.8, 0.6, 8 - 24.0), (8 + 0.8, 15.4, 8 - 16.5), "paddle")  # 模型坐标不能超出 -16..32
    return e


# ---------------------------------------------------------------- 飞轮
def flywheel_frame():
    """静止部分（轴沿 X）：铸铁底座 + 两侧轴承座。"""
    return [box((0, 0, 1), (16, 2, 15), "base", over={"up": "base_top"}),
            box((0, 2, 4), (3, 9, 12), "pedestal"), box((13, 2, 4), (16, 9, 12), "pedestal"),
            box((-0.01, 6, 5), (3.01, 13, 11), "pedestal", over={"east": "bearing", "west": "bearing"}),
            box((12.99, 6, 5), (16.01, 13, 11), "pedestal", over={"east": "bearing", "west": "bearing"}),
            box((0, 12.5, 4.5), (3, 13.5, 11.5), "cap"), box((13, 12.5, 4.5), (16, 13.5, 11.5), "cap"),
            box((3, 2, 2), (13, 3, 14), "base", over={"up": "base_top"})]


def flywheel_rotor():
    """转动部分（轴沿 X、圆心 (8, 9, 8)）：厚轮缘 + 薄辐板（带减重孔的钢盘）+ 轮毂 + 轴。"""
    c = (8, 9, 8)
    e = [box((-0.5, 7.5, 6.5), (16.5, 10.5, 9.5), "axle", over={"east": "axle_end", "west": "axle_end"})]
    r, t = 6.0, 1.8
    hl = (r + t / 2) * math.tan(math.pi / 8) + 0.05
    e += ring(8, (4, c[1] - r - t / 2, 8 - hl), (12, c[1] - r + t / 2, 8 + hl), "rim", axis="x", center=c, offset=22.5)
    a = 5.4
    s8 = a * math.tan(math.pi / 8)
    for th in (0, 45, 90, 135):
        e.append(polar((6.5, c[1] - a, 8 - s8), (9.5, c[1] + a, 8 + s8), "web", th, axis="x", center=c,
                       over={"east": "disc", "west": "disc"}))
    e.append(box((4.5, 6.5, 5.5), (11.5, 11.5, 10.5), "hub", over={"east": "hub_face", "west": "hub_face"}))
    return e


def apply(w):
    """w：mi_style.Writer。返回写出的部件模型名（Java 侧 KineticRenderer 用同名模型）。"""
    shaft = "mi:block/shaft"
    flange = "mi:block/pipe_flange"
    # 水车：方块模型只留粒子贴图，整只轮子是部件
    wood = {"paddle": w.tex("water_wheel_paddle", t_plank(3)), "spoke": w.tex("water_wheel_spoke", t_timber(4, band=False)),
            "rim": w.tex("water_wheel_rim", t_timber(5, band=False)), "hub": w.tex("water_wheel_hub", t_hub()),
            "axle": shaft, "axle_end": flange}
    for name, geo in {"water_wheel": water_wheel(), "large_water_wheel": large_water_wheel()}.items():
        tm = dict(wood, particle="mi:block/water_wheel_paddle")
        w.json(f"models/block/{name}_rotor.json", model(tm, geo))
        w.json(f"models/block/{name}.json", {"textures": {"particle": "mi:block/water_wheel_paddle"}})
        w.json(f"blockstates/{name}.json", {"variants": {f"axis={a}": {"model": f"mi:block/{name}"} for a in "xyz"}})
    w.json("models/item/water_wheel.json", {"parent": "mi:block/water_wheel_rotor",
                                            "display": {"gui": {"rotation": [30, 225, 0], "scale": [0.6, 0.6, 0.6]}}})
    w.json("models/item/large_water_wheel.json", {"parent": "mi:block/large_water_wheel_rotor",
                                                  "display": {"gui": {"rotation": [30, 225, 0], "scale": [0.26, 0.26, 0.26]},
                                                              "ground": {"scale": [0.12, 0.12, 0.12]},
                                                              "fixed": {"scale": [0.3, 0.3, 0.3]},
                                                              "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.15, 0.15, 0.15]},
                                                              "firstperson_righthand": {"rotation": [0, 45, 0], "scale": [0.2, 0.2, 0.2]}}})

    # 飞轮：机座静止，钢盘转（存的能越多越快）
    fw = {"base": w.tex("flywheel_base", t_cast()), "base_top": w.tex("flywheel_base_top", ms.plain_steel(GRAPHITE, 84)),
          "pedestal": w.tex("flywheel_pedestal", t_cast((70, 78, 86), 85)), "bearing": w.tex("flywheel_bearing", t_bearing()),
          "cap": w.tex("flywheel_cap", ms.plain_steel(STEEL_DK, 86)),
          "disc": w.tex("flywheel_disc", t_disc_face()), "rim": w.tex("flywheel_rim", t_disc_rim()),
          "web": w.tex("flywheel_web", ms.plain_steel(STEEL, 88)),
          "hub": w.tex("flywheel_hub_side", ms.plain_steel(STEEL_DK, 87)), "hub_face": w.tex("flywheel_hub", t_hub()),
          "axle": shaft, "axle_end": flange}
    w.json("models/block/flywheel.json", model(dict(fw, particle="mi:block/flywheel_rim"), flywheel_frame()))
    w.json("models/block/flywheel_rotor.json", model(dict(fw, particle="mi:block/flywheel_rim"), flywheel_rotor()))
    w.json("models/block/flywheel_full.json", model(dict(fw, particle="mi:block/flywheel_rim"), flywheel_frame() + flywheel_rotor()))
    w.json("blockstates/flywheel.json", {"variants": {
        "axis=x": {"model": "mi:block/flywheel"}, "axis=z": {"model": "mi:block/flywheel", "y": 90}}})
    w.json("models/item/flywheel.json", {"parent": "mi:block/flywheel_full"})
