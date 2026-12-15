"""控制器正面：每台控制器一张手绘图。

外框（钢壳或耐火砖）是共用的，中间 12×9 的屏幕每台单独手画，画的是这座设施自己的工艺示意，
底下一排指示灯 + 强调色铭牌。运行动画只换调色板（火焰闪、气泡冒、电弧跳、指示灯闪），
不改画面构图。高炉沿用 art_hand 里的观察孔样张。

网格写法同 art_hand：每个字符一种颜色；屏幕里的 '.' 是屏幕底色，不是透明。
"""
from PIL import Image

import art_hand

# ---------------------------------------------------------------- 外框
STEEL_PAL = {
    "H": (118, 124, 132), "M": (88, 94, 102), "D": (58, 62, 70), "K": (30, 32, 36), "b": (156, 162, 170),
}
STEEL = """
HHHHHHHHHHHHHHHM
HKKKKKKKKKKKKKKD
HK############KD
HK############KD
HK############KD
HK############KD
HK############KD
HK############KD
HK############KD
HK############KD
HK############KD
HKKKKKKKKKKKKKKD
HbMMMMMMMMMMMMbD
HMK1K2K3KaAAAKMD
HbMMMMMMMMMMMMbD
MDDDDDDDDDDDDDDD
"""

# 耐火砖框，砖缝和高炉样张一致
BRICK = """
BBBBbmBBBBBbmBBB
mKKKKKKKKKKKKKKm
BK############Kb
bK############KB
mK############Km
BK############Kb
bK############KB
mK############Km
BK############Kb
bK############KB
mK############Km
mKKKKKKKKKKKKKKm
BBbmBBBBBbmBBBbm
bmt1t2t3taAAAtmB
BBBBbmBBBBBbmBBB
mmmmmmmmmmmmmmmm
"""
REFRACTORY = {"B": (214, 190, 146), "b": (184, 158, 116), "m": (140, 118, 86), "K": (40, 30, 26), "t": (30, 34, 38)}
COKE_BRICK = {"B": (140, 76, 56), "b": (112, 60, 46), "m": (62, 48, 44), "K": (28, 22, 20), "t": (30, 34, 38)}

# 指示灯：亮 / 暗
LAMP = {"1": ((70, 220, 100), (30, 70, 40)), "2": ((245, 190, 50), (80, 64, 24)), "3": ((230, 64, 50), (76, 30, 26))}

# ---------------------------------------------------------------- 屏幕调色板
SCREEN = {
    ".": (16, 30, 32),
    "w": (232, 238, 242), "l": (168, 176, 186), "m": (110, 118, 128), "d": (66, 72, 80), "k": (8, 10, 12),
    "x": (210, 218, 230),                       # 银白（铝、钢带）
    "f": (240, 120, 40), "F": (255, 214, 96), "h": (160, 48, 24),   # 火、熔体
    "c": (206, 116, 66), "C": (240, 170, 110),  # 铜
    "u": (60, 136, 220), "U": (150, 212, 252),  # 水、气泡
    "s": (196, 210, 222),                       # 蒸汽
    "e": (246, 226, 70), "E": (255, 250, 196),  # 电
    "g": (80, 200, 110), "G": (150, 236, 160),  # 绿液、电量
    "y": (226, 214, 80), "Y": (250, 244, 150),  # 酸、硫
    "p": (150, 96, 220), "P": (214, 178, 255),  # 电弧、钒液
    "n": (196, 164, 110), "o": (120, 90, 52),   # 矿石、油
    "v": (172, 64, 46),                         # 赤泥、黏土砖
    "r": (226, 70, 58),
}

# 运行动画：4 帧，每帧把这些字符换成另一种颜色（字符 → 4 帧各用哪个字符的颜色）
CYCLE = {
    "f": "fFfh", "F": "FfFF", "h": "hfhh",
    "U": "UuUu", "u": "uuUu",
    "e": "eEeE", "E": "EeEe",
    "p": "pPwp", "P": "Pwpp",
    "s": "sl.s",
    "G": "GgGg", "g": "gGgg",
}

# ---------------------------------------------------------------- 每台的屏幕画面（12 宽 × 9 高）
P = {}
P["prototype_controller"] = """
.....QQ.....
...QQQQQQ...
.QQQQQQQQQQ.
.AAQQQQQQaa.
.AAAAQQaaaa.
.AAAAAaaaaa.
.AAAAAaaaaa.
...AAAaaa...
.....Aa.....
"""
P["hot_stove_controller"] = """
....llll....
...l....l...
..l.hfhf.l..
..l.fhfh.l..
..l.hfhf.lFF
..l.fhfh.l..
..l.hfhf.l..
..l......l..
..llllllll..
"""
P["coke_oven_controller"] = """
..s..s..s..s
.mm.mm.mm.mm
.mf.mf.mf.mf
.mm.mm.mm.mm
.mf.mf.mf.mf
.mm.mm.mm.mm
.mf.mf.mf.mf
.mm.mm.mm.mm
dddddddddddd
"""
P["jaw_crusher_controller"] = """
....nnnn....
.m..nnnn..l.
.mm......ll.
..mm....ll..
..mmm..lll..
...mm..ll...
....m..l....
.....nn.....
....n.n.n...
"""
P["flotation_plant_controller"] = """
...CwwCwC...
.lwwCwwCwwl.
.luuUuuuUul.
.luUuuUuuul.
.luuuUuuUul.
.lUuuuuUuul.
.luuUuuuuul.
.llllllllll.
...l....l...
"""
P["small_boiler_controller"] = """
.....s.s....
..llllllll..
.l..uuuu..l.
.luuuuuuuul.
.luuuuuuuul.
..llllllll..
...m.mm.m...
..fFffFffF..
..hhhhhhhh..
"""
P["large_boiler_controller"] = """
...llllll.s.
..lUUuuuul..
...llllll...
...l.l.l.l..
...lflFlfl..
...lFlflFl..
...lflFlfl..
..mmmmmmmm..
...hfhhfh...
"""
P["steam_turbine_controller"] = """
.........A..
.......A.A..
.....A.A.A..
ss.A.A.A.A..
mmmmmmmmmmmm
ss.A.A.A.A..
.....A.A.A..
.......A.A..
.........A..
"""
P["substation_controller"] = """
............
............
..ccc..eee..
.c...ce...e.
cc...ce...ee
.c...ce...e.
..ccc..eee..
............
............
"""
P["converter_controller"] = """
.....w......
...m.w.m....
..mFFwFFm...
.mFfFFFfFm..
.mffFfFffm..
.mhfffffhm..
..mhhhhhm...
...mmmmm....
.dd.....dd..
"""
P["electric_arc_furnace_controller"] = """
..d..d..d...
..d..d..d...
.mdmmdmmdmm.
.md..d..d.m.
.mP..P..P.m.
.mfFffFffFm.
.mhffffffhm.
..mmmmmmmm..
............
"""
P["caster_controller"] = """
..mmmmm.....
..mFFFm.....
...mmm......
....F.......
..mmFmm.....
...cFc......
..l.F.l.....
....hF..l...
.....hFFFFFF
"""
P["rolling_stand_controller"] = """
...llllll...
..lmmmmmml..
...llllll...
fffff.......
fffffffFFFFF
...llllll...
..lmmmmmml..
...llllll...
............
"""
P["flying_shear_controller"] = """
....lll.....
...lmmml....
...lmmml....
....lwl.....
xxxxxywyxxxx
....lwl.....
...lmmml....
...lmmml....
....lll.....
"""
P["coiler_controller"] = """
............
...xxxxx....
..x.....x...
.x..xxx..x..
.x.x.m.x.x..
.x..xxx..x..
..x.....x...
...xxxxxxxxx
............
"""
P["fluid_tank_controller"] = """
...llllll...
..l......l..
..l......l.g
..luuuuuul..
..lUuuuuul.g
..luuUuuul..
..luuuuUul.g
...llllll...
...m....m...
"""
P["copper_zinc_plant_controller"] = """
............
............
.CCCC..xxxx.
ccccccllllll
ccccccllllll
hhhhhhmmmmmm
............
............
.hfFfFfFfFh.
"""
P["acid_plant_controller"] = """
....llll....
.....ll.....
.....ll.....
....l..l....
...l.yy.l...
..lyyYyyyl..
.lyyyyyYyyl.
.llllllllll.
............
"""
P["electrolysis_plant_controller"] = """
...eeeeee...
...c....m...
.l.c....m.l.
.luCuUuumul.
.luCuuUumul.
.luCUuuumul.
.luCuuuUmul.
.llllllllll.
............
"""
P["alumina_refinery_controller"] = """
..llllllll..
..luuuuuul..
..luwuuwul..
..luuwuuulvv
..lwuuwuwl..
..lwwwwwwl..
...lwwwwl...
....llll....
............
"""
P["aluminum_smelter_controller"] = """
..eeeeeeee..
..dd.dd.dd..
.ldd.dd.ddl.
.lffffffffl.
.lfFffFfffl.
.lxxxxxxxxl.
.lxxxxxxxxl.
.dddddddddd.
............
"""
P["machining_center_controller"] = """
...mmmmm....
...mlllm....
....lll.....
.....l......
.....w......
...xxyxx....
.mmmmmmmmmm.
.dddddddddd.
..m......m..
"""
P["assembly_station_controller"] = """
............
......m.....
.....lml....
....l...lll.
....l.....m.
...l.....w.w
...l......a.
..mmm.......
.dddddddddd.
"""
P["oil_pump_controller"] = """
............
.nn.........
.nnllllllll.
.n....m...dd
.l...m.m..dd
.l..m...m...
.l.m.....m..
dddddddddddd
.o..........
"""
P["petrochemical_plant_controller"] = """
....ll....f.
...l..l...l.
...lmml...l.
...l..lyy.l.
...lmml...l.
...l..loo.l.
...lmml...l.
...l..l...l.
..mmmmmmmmm.
"""
P["chemical_reactor_controller"] = """
.....mmm....
......l.....
...lllllll..
..l...l...l.
..lGGGlGGGl.
..lgGglgGgl.
..lgwwlwwgl.
...lllllll..
...m.....m..
"""
P["brick_furnace_controller"] = """
..vvv.vvv...
............
...mmmmmm...
..m......m..
.m........m.
.m..fFFf..m.
.m.fFffFf.m.
.m.hhhhhh.m.
.mmmmmmmmmm.
"""
P["direct_reduction_furnace_controller"] = """
...llllll...
...lnmnml...
...lmnmnl...
UU.lnmnml.UU
...lmnmnl...
...lnmnml...
....lmml....
.....xx.....
....xxxx....
"""
P["hv_substation_controller"] = """
..w..w..w...
..w..w..w...
.mmmmmmmm...
.mllllllml.l
.mlleellml.l
.mlleellml.l
.mllllllml.l
.mmmmmmmm...
.d......d...
"""
P["crystal_puller_controller"] = """
.....l......
.....l......
....xxx.....
....xxx.....
....xxx.....
.....x......
.lffffffffl.
.lfFffffFfl.
..llllllll..
"""
P["wafer_fab_controller"] = """
...x.x.x.x..
..dddddddd..
xxdAAAAAAdxx
..dAwwwwAd..
xxdAwAAwAdxx
..dAwwwwAd..
xxdAAAAAAdxx
..dddddddd..
...x.x.x.x..
"""
P["battery_bank_controller"] = """
.mm..mm..mm.
llllllllllll
l..ll..ll..l
lggll..ll..l
lggllggll..l
lggllggll..l
lggllggllggl
lggllggllggl
llllllllllll
"""
P["gas_turbine_controller"] = """
l..........l
l.l......l.l
l.l.l..l.l.l
l.l.lfFl.l.l
mmmmmFFmmmmm
l.l.lfFl.l.l
l.l.l..l.l.l
l.l......l.l
l..........l
"""
P["heat_recovery_boiler_controller"] = """
........s.s.
....lllllll.
....l.l.l.l.
fffflhlhlmld
fFfflhlhlmld
fFfflhlhlmld
fffflhlhlmld
....lllllll.
............
"""
P["precision_casting_controller"] = """
.mmm........
.mFFFm......
..mmmmF.....
......F.....
.....wFw....
...wwwFwww..
...wFwFwFw..
...wwwFwww..
...wwwwwww..
"""
P["flow_battery_controller"] = """
lll......lll
lpl..mm..lyl
lplppmmyylyl
lpl..ee..lyl
lpl..mm..lyl
lplppmmyylyl
lll..mm..lll
.....ee.....
............
"""
P["ehv_substation_controller"] = """
.....ll.....
..PllllllP..
..P..ll..P..
....l..l....
..PllllllP..
..P.l..l.P..
...l.ll.l...
..l.l..l.l..
..l......l..
"""
P["rectifier_station_controller"] = """
..A.......A.
.A.A.....A.A
A...A...A...
.....A.A....
......A.....
............
eeeeeeeeeeee
............
ee.ee.ee.ee.
"""
P["inverter_station_controller"] = """
eeeeeeeeeeee
............
ee.ee.ee.ee.
............
..A.......A.
.A.A.....A.A
A...A...A...
.....A.A....
......A.....
"""
P["grid_forming_inverter_controller"] = """
...d...d...d
...d...d...d
..A....dA..d
.A.A...A.A.d
A..dA.Ad..Ad
...d.A.d...d
...d.A.d...d
...d...d...d
eeeeeeeeeeee
"""
P["dcdc_converter_controller"] = """
............
.......eeeee
.......e....
.......e....
.......e....
eeeeeeee....
............
ee.ee.ee.ee.
............
"""
P["hvdc_converter_station_controller"] = """
.....e......
....AAA.....
.....A......
....lll.....
....AAA.....
.....A......
....lll.....
....AAA.....
.....e......
"""
P["heat_treatment_furnace_controller"] = """
.mmmmmm.....
.m....m.....
.mfFFfm.....
.mmmmmm..w..
.........w..
.......wwww.
.......luul.
.......luul.
.......llll.
"""
P["forge_press_controller"] = """
.mmmmmmmmmm.
.m..llll..m.
.m..llll..m.
.m...ll...m.
.m..dddd..m.
.m..fFFf..m.
.m.dddddd.m.
.m.dddddd.m.
mmmmmmmmmmmm
"""
P["drawing_bench_controller"] = """
............
............
.....mm.....
xxxxxmm..dd.
xxxxxmmxxddx
.....mm..dd.
.....mm.....
dddddddddddd
.d........d.
"""
P["uhv_substation_controller"] = """
.....ll.....
eAAAAllAAAAe
e.A..ll..A.e
.....ll.....
eAAAAllAAAAe
e.A.l..l.A.e
....l..l....
...l.ll.l...
..l.l..l.l..
"""
P["flue_gas_scrubber_controller"] = """
....wwww....
....w..w....
....llll....
...l.U..l...
...lU.U.l...
...l.U..l...
mmmml....l..
mm.ml....l..
...lllllll..
"""
P["water_treatment_plant_controller"] = """
.....u......
....uuu.....
...uuUuu....
..uuuuUuu...
..uuuuuUu...
..uuuuuuu...
...uuuuu....
............
.lllllllll..
"""
P["tailings_pond_controller"] = """
............
............
.l........l.
..luuuuuul..
..lnnnnnnl..
...lnnnnl...
....llll....
............
dddddddddddd
"""
P["cubic_press_controller"] = """
.....ll.....
.....ll.....
....mmmm....
..m......m..
llm..ww..mll
llm..ww..mll
..m......m..
....mmmm....
.....ll.....
"""
P["seawater_intake_controller"] = """
.U...U...U..
UuU.UuU.UuU.
uuuuulluuuuu
uuuuulluuuuu
uuuuulluuuuu
uuuuulluuuuu
uuuul..luuuu
uuuulmmluuuu
nnnnnnnnnnnn
"""
P["reverse_engineering_lab_controller"] = """
............
..llll......
.l....l.....
l..cc..l....
l.cCCc.l....
l..cc..l....
.l....l.....
..lllllm....
.......mm...
"""
P["steam_engine_controller"] = """
............
.......lll..
.s.s..l...l.
llll.l.....l
lddmmmmmw..l
llll.l.....l
......l...l.
.......lll..
dddddddddddd
"""
P["steam_hammer_controller"] = """
..mmmmmmm...
..m.lll.m.s.
..m.lll.m...
..m..l..m...
..m..l..m...
..m.ddd.m...
..m.fFf.m...
..mdddddm...
.mmmmmmmmm..
"""


# 用耐火砖框的控制器
BRICK_FRAMED = {"hot_stove_controller": REFRACTORY, "converter_controller": REFRACTORY,
                "electric_arc_furnace_controller": REFRACTORY, "brick_furnace_controller": REFRACTORY,
                "coke_oven_controller": COKE_BRICK}

FRAMES = 4
FRAMETIME = 4


def _rows(text, w, h):
    rows = [r.strip() for r in text.strip("\n").split("\n")]
    assert len(rows) == h, f"行数 {len(rows)} ≠ {h}"
    for y, r in enumerate(rows):
        assert len(r) == w, f"第 {y} 行长 {len(r)}：{r}"
    return rows


def _shade(c, d):
    return tuple(max(0, min(255, v + d)) for v in c)


def _render(name, accent, frame):
    """frame=None 是静止图；0..3 是运行动画的帧。"""
    pic = _rows(P[name], 12, 9)
    brick = BRICK_FRAMED.get(name)
    rows = _rows(BRICK if brick else STEEL, 16, 16)
    fpal = dict(brick or STEEL_PAL)
    fpal["A"] = accent
    fpal["a"] = _shade(accent, -60)
    on = frame is not None
    # 静止：黄灯（待机）亮；运行：绿灯常亮，黄灯隔帧闪，红灯灭
    fpal["1"] = LAMP["1"][0 if on else 1]
    fpal["2"] = LAMP["2"][0 if (not on or frame % 2 == 0) else 1]
    fpal["3"] = LAMP["3"][1]
    spal = dict(SCREEN, A=accent, a=_shade(accent, -60), Q=_shade(accent, 60))
    if on:
        spal = {ch: (spal[CYCLE[ch][frame]] if ch in CYCLE else c) for ch, c in spal.items()}
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    for y, r in enumerate(rows):
        for x, ch in enumerate(r):
            c = spal[pic[y - 2][x - 2]] if ch == "#" else fpal[ch]
            px[x, y] = tuple(c) + (255,)
    return img


def get(name, accent):
    """手绘正面：返回 (静止图, 运行帧列表, 每帧 tick)；没画的返回 None。"""
    if name == "blast_furnace_controller":
        return (art_hand.draw(art_hand.BF_FRONT, art_hand.BF_PAL),
                [art_hand.draw(g, art_hand.BF_PAL) for g in art_hand.BF_ACTIVE], FRAMETIME)
    if name not in P:
        return None
    return _render(name, accent, None), [_render(name, accent, k) for k in range(FRAMES)], FRAMETIME


def check(names):
    """每台控制器都要有画；网格尺寸、字符都要对得上。"""
    missing = [n for n in names if n not in P and n != "blast_furnace_controller"]
    assert not missing, f"没画的控制器：{missing}"
    for n, g in P.items():
        try:
            for r in _rows(g, 12, 9):
                for ch in r:
                    assert ch in SCREEN or ch in "AaQ", f"未知字符 {ch!r}"
        except AssertionError as e:
            raise AssertionError(f"{n}: {e}")
