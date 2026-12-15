"""传感器正面和断路器面板：逐像素手画。

传感器：统一的石墨外壳 + 屏幕边框 + 底下一条传感器色标（色标颜色就是这种传感器的识别色），
屏幕里 10×7 的图标每种单独画。断路器：面板只露出中间 10×10（模型外壳 3–13），
顶上一条电压等级色带，中间一道手柄槽（上 I 合闸绿点、下 O 跳闸红点），底下交流 ~ 或直流 ⎓ 符号。
"""
from art_hand import draw

FRAME_PAL = {"L": (88, 94, 102), "G": (58, 62, 68), "g": (38, 41, 46), "b": (150, 156, 164),
             "k": (26, 28, 32), ".": None, "o": (90, 220, 120)}

# '#' 是 10×7 的屏幕（x 3–12，y 3–9），T/t 是传感器色标的亮/暗
FRAME = """
LLLLLLLLLLLLLLLg
LbGGGGGGGGGGGGbg
LGkkkkkkkkkkkkGg
LGk##########kGg
LGk##########kGg
LGk##########kGg
LGk##########kGg
LGk##########kGg
LGk##########kGg
LGk##########kGg
LGkkkkkkkkkkkkGg
LGGTTTTTTTTTTGGg
LGGttttttttttGGg
LGGGGGGGGGGGoGGg
LbGGGGGGGGGGGGbg
gggggggggggggggg
"""
SCREEN = (16, 30, 30)

# 每种传感器：(10×7 图标, 图标调色板)；'.' 是屏幕底色
ICONS = {
    # 温度：玻璃温度计，红色水银柱，两边刻度
    "temperature": ("""
....ww....
.s..wr..s.
....wr....
.s..wr..s.
...wrrw...
...rRRr...
....rr....
""", {"w": (200, 210, 214), "r": (210, 60, 40), "R": (250, 130, 90), "s": (90, 120, 120)}),
    # 压力：圆表盘，红指针
    "pressure": ("""
...wwww...
..w....w..
.ws..r.sw.
.w..r...w.
.ws.o..sw.
..w....w..
...wwww...
""", {"w": (200, 210, 220), "s": (110, 130, 140), "r": (230, 60, 50), "o": (240, 240, 240)}),
    # 液位：容器里的液面，左边一道刻度
    "level": ("""
.w......w.
.w.s....w.
.w......w.
.wbbbbbbw.
.wBBBBBBw.
.wBBBBBBw.
.wwwwwwww.
""", {"w": (170, 186, 196), "s": (110, 130, 140), "b": (120, 200, 250), "B": (50, 130, 220)}),
    # 物品：三个箱子码成一堆
    "inventory": ("""
...aaaa...
...aAAa...
...aaaa...
.aaaa.aaaa
.aAAa.aAAa
.aaaa.aaaa
..........
""", {"a": (200, 150, 60), "A": (246, 204, 120)}),
    # 电力：闪电
    "power": ("""
......Y...
.....yy...
....yy....
...yyyyy..
.....yy...
....yy....
...y......
""", {"y": (240, 210, 60), "Y": (255, 246, 170)}),
    # 流量：一段管子里一串向右的箭头
    "flow": ("""
..........
pppppppppp
.B..B..B..
..B..B..B.
.B..B..B..
pppppppppp
..........
""", {"p": (110, 130, 150), "B": (90, 180, 250)}),
    # 转速：轴头外面一圈带箭头的旋转线
    "rpm": ("""
...oooo...
..o....o..
.o..ss..o.
.o.sSSs.o.
.o..ss.ooo
..o.....o.
...ooo....
""", {"o": (240, 150, 50), "s": (150, 156, 166), "S": (220, 224, 230)}),
    # 计数：两位数码管读数，底下一道刻度
    "counter": ("""
..........
.g.g..ggg.
.g.g....g.
.ggg..ggg.
...g..g...
...g..ggg.
.ssssssss.
""", {"g": (120, 230, 130), "s": (60, 110, 80)}),
    # 结构：一面多方块墙，旁边一个绿勾
    "structure": ("""
..........
hhhhhh....
hHhhHh...G
hhhhhh..G.
hHhhHhG.G.
hhhhhh.G..
..........
""", {"h": (150, 160, 176), "H": (210, 218, 230), "G": (100, 230, 120)}),
    # 高温：温度计 + 火苗
    "high_temperature": ("""
.ww...f...
.wr..fF...
.wr..fFf..
.wr.fFYFf.
.wr.fFYFf.
wrrw.fff..
wrrw......
""", {"w": (200, 210, 214), "r": (210, 60, 40), "f": (220, 90, 30), "F": (250, 160, 50), "Y": (255, 236, 150)}),
    # 超高温：温度计 + 白热的星芒
    "ultra_high_temperature": ("""
.ww...u...
.wr.u.U.u.
.wr..UWU..
.wr.uUWUu.
.wr..UWU..
wrrwu.U.u.
wrrw..u...
""", {"w": (200, 210, 214), "r": (210, 60, 40), "u": (140, 170, 240), "U": (200, 220, 255), "W": (255, 255, 255)}),
    # 光学高温计：镜头隔空看一个发光的热点
    "pyrometer": ("""
..........
.ll....oo.
lLLl..oOOo
lLLl==oYOo
lLLl..oOOo
.ll....oo.
..........
""", {"l": (90, 150, 210), "L": (170, 210, 240), "=": (90, 70, 50), "o": (200, 80, 30), "O": (250, 150, 60),
      "Y": (255, 230, 150)}),
    # 振动：一条起伏的波形，底下时间轴
    "vibration": ("""
..........
...v......
..v.v...v.
.v...v.v.v
v.....v...
..........
ssssssssss
""", {"v": (40, 190, 210), "s": (40, 90, 100)}),
    # 精密振动：更密的波形 + 网格点 + 峰值标记
    "precise_vibration": ("""
.s.s.s.s.s
..V...V..m
.V.V.V.V.V
V...V...V.
..........
.s.s.s.s.s
..........
""", {"V": (90, 240, 240), "s": (40, 100, 110), "m": (250, 120, 90)}),
}


def _tint(c, d):
    return tuple(max(0, min(255, v + d)) for v in c)


def sensor_face(kind, color):
    """手画的传感器正面；没画的返回 None。"""
    if kind not in ICONS:
        return None
    icon, ipal = ICONS[kind]
    irows = [r.strip() for r in icon.strip("\n").split("\n")]
    assert len(irows) == 7 and all(len(r) == 10 for r in irows), f"{kind} 图标不是 10×7"
    rows = [r.strip() for r in FRAME.strip("\n").split("\n")]
    out, pal = [], {k: v for k, v in FRAME_PAL.items() if v}
    pal.update({"T": color, "t": _tint(color, -50), "_": SCREEN})
    # 图标字符可能和外壳字符重名：先把图标换成单字符占位
    sub = {}
    for k in ipal:
        sub[k] = chr(0x4e00 + len(sub))
        pal[sub[k]] = ipal[k]
    for y, r in enumerate(rows):
        line = ""
        for x, ch in enumerate(r):
            if ch == "#":
                ic = irows[y - 3][x - 3]
                line += "_" if ic == "." else sub[ic]
            else:
                line += ch
        out.append(line)
    return draw("\n".join(out), pal)


# 断路器面板：只露出中间 10×10；k 手柄槽，i 合闸绿点，o 跳闸红点，S 符号
BREAKER = """
GGGGGGGGGGGGGGGG
GGGGGGGGGGGGGGGG
GGGGGGGGGGGGGGGG
GGGLLLLLLLLLLgGG
GGGTTTTTTTTTTgGG
GGGLttttttttggGG
GGGLGGGkkGGigGGG
GGGLGwGkkGGGgGGG
GGGLGGGkkGGGgGGG
GGGLGwGkkGGGgGGG
GGGLGGGkkGGogGGG
GGGLGGGGGGGGgGGG
GGGL#########gGG
GGGggggggggggGGG
GGGGGGGGGGGGGGGG
GGGGGGGGGGGGGGGG
"""
AC_SYMBOL = ".SS..SS.."  # 交流 ~（一行画不出正弦，用两段起伏）
AC_SYMBOL2 = "S..SS..S."
DC_SYMBOL = "SSSSSSSS."  # 直流：上面实线
DC_SYMBOL2 = "S.S.S.S.."  # 下面虚线


def breaker_face(tier_color, dc):
    rows = [r.strip() for r in BREAKER.strip("\n").split("\n")]
    body = (58, 70, 96) if dc else (70, 76, 84)
    pal = {"G": body, "L": _tint(body, 24), "g": _tint(body, -24), "T": tier_color, "t": _tint(tier_color, -50),
           "k": (20, 22, 26), "w": _tint(body, 50), "i": (90, 220, 110), "o": (230, 70, 50),
           "S": (236, 240, 244), "_": _tint(body, -8)}
    sym = (DC_SYMBOL, DC_SYMBOL2) if dc else (AC_SYMBOL, AC_SYMBOL2)
    out = list(rows)
    # 符号两行：第 11 行上半、第 12 行（# 处）下半
    out[11] = out[11][:4] + sym[0].replace(".", "_") + out[11][13:]
    out[12] = out[12].replace("#########", sym[1].replace(".", "_"))
    return draw("\n".join(out), pal)
