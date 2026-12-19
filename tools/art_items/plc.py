"""PLC 插件。板件左上受光，压暗底边。存储器以焊盘、封装和端子数量区分。"""
from .ramps import PCB_GREEN, PCB_TEAL, GOLD, STEEL, CHIP, BLUE, COPPER, DARK_STEEL


def palette(board):
    return {**board, "G": GOLD["4"], "g": GOLD["2"], "o": GOLD["1"],
            "K": CHIP["0"], "k": CHIP["2"], "h": CHIP["4"],
            "S": STEEL["4"], "s": STEEL["2"], "z": STEEL["1"],
            "C": COPPER["3"], "c": COPPER["1"], "b": BLUE["2"], "B": BLUE["4"],
            "e": PCB_GREEN["4"], "v": PCB_GREEN["2"], "l": PCB_TEAL["4"]}


ITEMS = {}

ITEMS["rom_5"] = ("""
................
....0.0..0.0....
...0G0G00G0G0...
..044433333320..
.0G4KKKKKKKK2g0.
..03KSSSSssK20..
.0G3KsbbbbzK2g0.
..03KsbBBbzK20..
..03KsbBlbzK10..
.0g2KzbbbbzK1o0.
..02KzzzzzzK10..
.0g2KKKKKKKK1o0.
..022111111110..
...0g0g00g0g0...
....0.0..0.0....
................
""", palette(COPPER))

ITEMS["ram_32"] = ("""
................
................
................
................
.00000000000000.
0433333333s33220
03hhhh2hhhh2ss10
02KkkK2KkkK2GG10
02KkkK2KkkK2gg10
02KKKK2KKKK22210
01ggggggg1gggg10
.0ooooooo0oooo0.
................
................
................
................
""", palette(PCB_GREEN))

ITEMS["ram_128"] = ("""
................
................
................
.00000000000000.
04343G3333G33220
03hhh2hhh2hhh2s0
03KkK2KkK2KkK2z0
02KkK2KkK2KkK2s0
02KKK2KKK2KKK2z0
02Bbb2Bbb2Bbb210
01GGGGGG1GGGGG10
01gggggg1ggggg10
.0000000.000000.
................
................
................
""", palette(PCB_TEAL))

ITEMS["plc_backplane"] = ("""
................
.00000000000000.
04S333333GG33320
03z0hhhhhhhh0g20
03g0KKKKKKKK0g20
03g2gggggggg2g10
02g0hhhhhhhh0g10
02g0KKKKKKKK0g10
02g2gggggggg2g10
0Sg0hhhhhhhh0g10
02g0KKKKKKKK0g10
02ggg22ggggg2210
0z2sKKK2sKKK2G10
.01111111111110.
..0ggg0gggg0gg0.
................
""", palette(PCB_GREEN))

ITEMS["plc_ups"] = ("""
................
...000....000...
...0S0....0C0...
..00s000000c00..
.04433333333320.
.03KzK2222KeK10.
.02KKK22GGKKK10.
.02z222GG222210.
.02z22Ggggg2210.
.02z22oooG22210.
.02z2222g222210.
.02z222o2222210.
.01S1111111s110.
..000000000000..
...00......00...
................
""", palette(DARK_STEEL))

# EEPROM 的陶瓷封装有一块琥珀色写入窗口，刻痕由一到四。
ITEMS["eeprom_1"] = ("""
................
................
....0..0..0.....
....S..S..S.....
...000000000....
..04333333320...
..03KhhhhKK20...
..03KkGGgKK20...
..02KkgooKK20...
..02KKKKKKK10...
..02G22222110...
...000000000....
....s..s..s.....
....z..z..z.....
................
................
""", palette(STEEL))

ITEMS["eeprom_2"] = ("""
................
................
...0..0..0..0...
...S..S..S..S...
..000000000000..
.04333333333320.
.03KKhhhhhhKK20.
.03KkGGGGggKK20.
.02KkgggoooKK10.
.02KKKKKKKKKK10.
.02G2G222222110.
..000000000000..
...s..s..s..s...
...z..z..z..z...
................
................
""", palette(STEEL))

ITEMS["eeprom_4"] = ("""
................
...0..0..0..0...
...S..S..S..S...
..000000000000..
.04433333333320.
.03KhhhhKhhhK20.
.03KkGGgKkGgK20.
.03KkgggKkggK20.
.02KkoooKkooK10.
.02KKKKKKKKKK10.
.02G2G2G2222210.
.02222211111110.
..000000000000..
...s..s..s..s...
...z..z..z..z...
................
""", palette(STEEL))

ITEMS["eeprom_8"] = ("""
................
..0..0..0..0.0..
..S..S..S..S.S..
.00000000000000.
0443333333333320
03KhhhhhKhhhhK20
03KkGGgKKkGGgK20
03KkgggKKkgggK20
02KkoooKKkoooK10
02KKKKKKKKKKKK10
02G2G2G2G2222210
0222222111111110
.00000000000000.
..s..s..s..s.s..
..z..z..z..z.z..
................
""", palette(STEEL))

# FRAM 用带磁芯的绿色小板和下沿金手指。
ITEMS["fram_1"] = ("""
................
................
................
....00000000....
...0433333320...
...03hhhhKK20...
...03KkCCKK20...
...03KCkkCK10...
...02KkccKK10...
...02KKKKKK10...
...02G2222110...
....0gg0gg00....
.....oo.oo......
................
................
................
""", palette(PCB_TEAL))

ITEMS["fram_2"] = ("""
................
................
...0000000000...
..043333333320..
..03s2hhhhhK20..
..03z2KkCCKK20..
..03G2KCkkCK20..
..02g2KkccKK10..
..0222KKKKKK10..
..02G2G2222210..
..022211111110..
...0ggg0gggg0...
....ooo.oooo....
................
................
................
""", palette(PCB_TEAL))

ITEMS["fram_4"] = ("""
................
................
..000000000000..
.04333333333320.
.03hhhhKhhhhK20.
.03KkCCKKkCCK20.
.03KCkkCKCkkC20.
.02KkccKKkccK10.
.02KKKKKKKKKK10.
.02G2G2G2222S10.
.02222211111110.
..0gggg0ggggg0..
...oooo.ooooo...
................
................
................
""", palette(PCB_TEAL))

ITEMS["fram_8"] = ("""
................
.00000000000000.
0433333333333320
03Shhhhh2hhhhh20
03zKkCCK2KkCCK20
03sKCkkC2KCkkC20
03zKkccK2KkccK20
02sKKKKK2KKKKK10
02z2G222G2222210
02G2G2G2G22ss210
0222222111111110
.01111111111110.
..0gggg0ggggg0..
...oooo.ooooo...
................
................
""", palette(PCB_TEAL))

ITEMS["factory_blueprint"] = ("""
................
...00000000000..
..0444444444430.
..0433333333200.
.0322222222220..
.0324S4422S220..
.03242242SS220..
.032442S222210..
.03222SS24S410..
.032S422242410..
.022422S244410..
00000000000000..
043333333333320.
032222222222210.
.0000000000000..
................
""", palette(BLUE))

# 施工机沿用机壳的铁边。顶面铺图纸，侧面的黄铜丝杠和横梁框出施工口。
FACTORY_BLOCKS = {
    "factory_builder_top": ("""
1111111111111111
1443333333333320
1431111111111320
132zbBBBBBBBz220
132zBbbBbbBbz220
132zBbbbbBBbz220
132zBBBbBbbbz220
132zbbBbBBBGz220
132zBbbbbbGgz220
132zBBbBbGgbz220
132zbbbBGgbbz220
132zBBBggbbbz220
1320000000000120
1322222222222220
1221111111111110
0000000000000000
""", palette(STEEL)),
    "factory_builder_side": ("""
1111111111111111
1433333333333320
13s2222222222s10
1221111111111220
1200000000000020
12kGgkkkkkkGgk20
12kCcKkkkkKCck20
12kGgksSSskGgk20
12ssssszzsssss20
12zzzzzzzzzzzz20
12kCcKkkkkKCck20
12kGgkkkkkkGgk20
1200000000000020
1322222222222220
12s1111ll1111s10
0000000000000000
""", palette(STEEL)),
}
