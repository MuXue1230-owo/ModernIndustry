"""兼容方块的手绘贴图：并网变流器、动力耦合器（gen_assets.py 末尾调用，覆盖占位纯色贴图）。

16×16 像素画，用 mi_style 的机器面板（外框、凹槽、四角螺栓）打底，和其他现代工业机器一致。
"""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from mi_style import (COPPER, GRAPHITE, GRAPHITE_DK, SAFETY, SHAFT_C, STEEL, STEEL_DK, circle, fill, groove, panel,  # noqa: E402
                      plot, tint)

SCREEN = (18, 34, 30)
WAVE = (90, 230, 140)
DC = (240, 200, 60)
BRASS = (200, 154, 68)


def grid_tie_side():
    """侧面：显示窗里上面一条交流正弦（现代工业电网），下面直流符号（外部 FE）；上沿绿色色条，下方铜接线端子和指示灯。"""
    img = panel(seed=61)
    fill(img, (3, 3, 12, 3), tint((60, 150, 120), -10))
    fill(img, (4, 5, 11, 10), SCREEN)
    plot(img, [(4, 7), (5, 6), (6, 5), (7, 5), (8, 6), (9, 7), (10, 7), (11, 6)], WAVE)
    plot(img, [(x, 9) for x in range(5, 11)], DC)
    plot(img, [(x, 10) for x in range(5, 11, 2)], DC)
    groove(img, (4, 5, 11, 10), depth=-20)
    fill(img, (4, 12, 5, 12), COPPER)
    fill(img, (7, 12, 8, 12), COPPER)
    plot(img, [(10, 12)], WAVE)
    plot(img, [(11, 12)], SAFETY)
    return img


def grid_tie_top():
    """顶面：散热格栅。"""
    img = panel(seed=62)
    for y in (4, 6, 8, 10):
        fill(img, (4, y, 11, y), GRAPHITE_DK)
        fill(img, (4, y + 1, 11, y + 1), tint(STEEL, 18))
    return img


def grid_tie_bottom():
    return panel(seed=63)


def coupler_front():
    """正面（接 Create 传动轴）：黄铜轴承圈，中间方形轴孔。"""
    img = panel(seed=64)
    circle(img, 7.5, 7.5, 0, 4.9, GRAPHITE)
    circle(img, 7.5, 7.5, 2.9, 4.5, BRASS)
    circle(img, 7.5, 7.5, 3.9, 4.5, tint(BRASS, -45))
    plot(img, [(5, 4), (4, 5), (6, 4), (4, 6)], tint(BRASS, 45))
    fill(img, (6, 6, 9, 9), GRAPHITE_DK)
    return img


def coupler_back():
    """背面（现代工业传动轴 / 电网一侧）：铜边方形接口。"""
    img = panel(seed=65)
    fill(img, (4, 4, 11, 11), COPPER)
    fill(img, (5, 5, 10, 10), GRAPHITE)
    fill(img, (6, 6, 9, 9), GRAPHITE_DK)
    groove(img, (4, 4, 11, 11), depth=-24)
    return img


def coupler_side():
    """侧面：黄铜齿轮 + 上沿铜色色条（和现代工业传动件同色）。"""
    img = panel(seed=66)
    fill(img, (3, 3, 12, 3), tint(SHAFT_C, -10))
    px = img.load()
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5
            r = math.hypot(dx, dy)
            tooth = math.cos(math.atan2(dy, dx) * 4 * 2 + math.pi / 2) > 0.2
            if r <= 3.0 or (tooth and r <= 4.4):
                c = BRASS
                if dx + dy < -2.5:
                    c = tint(BRASS, 40)
                elif dx + dy > 2.5:
                    c = tint(BRASS, -45)
                px[x, y] = c + (255,)
    circle(img, 7.5, 7.5, 0, 1.5, GRAPHITE_DK)
    return img


WOOD = (142, 100, 58)
WOOD_DK = (96, 64, 34)


def water_wheel_side():
    """侧面：木制轮辐 + 外圈 8 片桨叶，铁箍轮缘，中间铁轴毂。"""
    from PIL import Image
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    for y in range(16):
        for x in range(16):
            dx, dy = x - 7.5, y - 7.5
            r = math.hypot(dx, dy)
            a = math.atan2(dy, dx)
            spoke = abs(math.sin(a * 4)) < 0.28
            paddle = r >= 5.6 and abs(math.sin(a * 4 + math.pi / 4)) < 0.45
            if r >= 6.9 and not paddle:
                c = tint(WOOD_DK, -18)  # 桨叶之间的空当：深色
            elif paddle:
                c = tint(WOOD, 18 if dx + dy < 0 else -10)
            elif 4.9 <= r < 5.8:
                c = STEEL_DK  # 铁箍
            elif spoke:
                c = WOOD
            else:
                c = tint(WOOD_DK, -30)
            px[x, y] = c + (255,)
    circle(img, 7.5, 7.5, 0, 1.9, STEEL)
    circle(img, 7.5, 7.5, 0, 0.9, GRAPHITE_DK)
    return img


def water_wheel_end():
    """顶面 / 底面：木板拼成的轮宽，中间一道铁轴。"""
    from PIL import Image
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    for y in range(16):
        for x in range(16):
            c = tint(WOOD, ((x * 7 + y * 3) % 5) * 3 - 6)
            if x % 4 == 0:
                c = WOOD_DK
            px[x, y] = c + (255,)
    fill(img, (0, 7, 15, 8), STEEL_DK)
    fill(img, (0, 7, 15, 7), STEEL)
    return img


def paint(tex, assets, write_json):
    def save(img, name):
        img.save(os.path.join(tex, name + ".png"))

    save(grid_tie_side(), "grid_tie_converter")
    save(grid_tie_top(), "grid_tie_converter_top")
    save(grid_tie_bottom(), "grid_tie_converter_bottom")
    write_json(os.path.join(assets, "models", "block", "grid_tie_converter.json"), {
        "parent": "minecraft:block/cube_bottom_top",
        "textures": {"side": "mi:block/grid_tie_converter", "top": "mi:block/grid_tie_converter_top",
                     "bottom": "mi:block/grid_tie_converter_bottom"}})

    save(water_wheel_side(), "water_wheel")
    save(water_wheel_end(), "water_wheel_top")
    write_json(os.path.join(assets, "models", "block", "water_wheel.json"), {
        "parent": "minecraft:block/cube_column",
        "textures": {"side": "mi:block/water_wheel", "end": "mi:block/water_wheel_top", "particle": "mi:block/water_wheel"}})

    save(coupler_side(), "power_coupler")
    save(coupler_front(), "power_coupler_front")
    save(coupler_back(), "power_coupler_back")
    # 同 orientable_vertical：up 是正面，方块状态按 facing 转；down 是背面（现代工业一侧）
    side = "mi:block/power_coupler"
    write_json(os.path.join(assets, "models", "block", "power_coupler.json"), {
        "parent": "minecraft:block/cube",
        "textures": {"up": "mi:block/power_coupler_front", "down": "mi:block/power_coupler_back",
                     "north": side, "south": side, "east": side, "west": side, "particle": side}})
