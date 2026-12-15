"""手绘像素图：每张图是一张 16×16 字符网格 + 调色板，逐像素手工定稿（不换色批量生成）。

网格里每个字符是一种颜色，'.' 透明。改图就改网格本身；脚本只负责把网格写成 PNG。
"""
from PIL import Image


def draw(grid, pal, size=16):
    rows = [r for r in grid.strip("\n").split("\n")]
    rows = [r.strip() for r in rows]
    assert len(rows) == size, f"行数 {len(rows)} ≠ {size}"
    img = Image.new("RGBA", (size, len(rows)), (0, 0, 0, 0))
    px = img.load()
    for y, r in enumerate(rows):
        assert len(r) == size, f"第 {y} 行长 {len(r)}：{r}"
        for x, ch in enumerate(r):
            if ch == ".":
                continue
            c = pal[ch]
            px[x, y] = tuple(c) + ((255,) if len(c) == 3 else ())
    return img


def frames(grids, pal):
    """动画贴图：多张网格竖着拼（游戏按 .mcmeta 逐帧播放）。"""
    imgs = [draw(g, pal) for g in grids]
    out = Image.new("RGBA", (16, 16 * len(imgs)))
    for i, im in enumerate(imgs):
        out.paste(im, (0, 16 * i))
    return out


# ================================================================ 控制器正面（第 2 批的样张）
# 高炉控制器：耐火砖框、圆形观察孔（发光随帧变）、侧边温度条
BF_PAL = {
    "k": (40, 30, 26), "B": (214, 190, 146), "b": (184, 158, 116), "m": (140, 118, 86),
    "S": (150, 156, 164), "s": (104, 110, 118), "L": (200, 206, 212), "d": (52, 56, 62),
    "o": (70, 20, 12), "r": (150, 40, 18), "R": (226, 90, 30), "Y": (255, 190, 70), "W": (255, 236, 170),
    "g": (60, 200, 90), "a": (236, 184, 40), "G": (26, 60, 34), "A": (80, 60, 20),
    "w": (232, 236, 240), "n": (210, 60, 40), "t": (30, 34, 38),
}


def _bf(glow):
    # glow: 观察孔里的四种亮度，按帧换
    o, r, R, Y = glow
    return f"""
BBBBbmBBBBBbmBBB
bmmmmmmmmmmmmmmm
BBbmkkkkkkkkmBBB
BbmkSLLLLLLSkmBb
mmmkLd{o}{r}{r}{o}dskmmm
BBmkLd{r}{R}{Y}{r}dskmBB
BbmkLd{r}{Y}{R}{r}dskmBb
mmmkLd{o}{r}{r}{o}dskmmm
BBmksssssssskmBB
BbmkkkkkkkkkkmBb
mmmmmmmmmmmmmmmm
BBkttttttttttkBB
bmktwwwwwwwwtkbm
mmktwnnnnnwwtkmm
BBkttttttttttkBB
bmmmmmmmmmmmmmmm
"""


BF_FRONT = _bf(("o", "o", "r", "r"))
BF_ACTIVE = [_bf(g) for g in (("o", "r", "R", "Y"), ("r", "R", "Y", "W"), ("r", "R", "Y", "Y"), ("o", "r", "R", "Y"))]
