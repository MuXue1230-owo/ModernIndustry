"""生成 Ponder 演示场景用的结构文件（assets/mi/ponder/*.nbt，原版结构模板格式，gzip NBT）。

场景脚本在 mi-neoforge 的 compat/ponder/MiPonderScenes.java；这里只摆方块。
坐标：x 向东、y 向上、z 向南；第 0 层是底板。改了就重新运行：python tools/gen_ponder.py
"""
import gzip
import io
import json
import os
import struct

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi", "ponder")
STRUCTURES = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "data", "mi", "mi", "structure")
DATA_VERSION = 3955  # 1.21.1

# ---------------------------------------------------------------- 最小 NBT 编码器
TAG_END, TAG_INT, TAG_STRING, TAG_LIST, TAG_COMPOUND = 0, 3, 8, 9, 10


def _str(b, s):
    data = s.encode("utf-8")
    b.write(struct.pack(">H", len(data)))
    b.write(data)


def _tag_type(v):
    if isinstance(v, bool) or isinstance(v, int):
        return TAG_INT
    if isinstance(v, str):
        return TAG_STRING
    if isinstance(v, list):
        return TAG_LIST
    if isinstance(v, dict):
        return TAG_COMPOUND
    raise TypeError(v)


def _payload(b, v):
    t = _tag_type(v)
    if t == TAG_INT:
        b.write(struct.pack(">i", int(v)))
    elif t == TAG_STRING:
        _str(b, v)
    elif t == TAG_LIST:
        et = _tag_type(v[0]) if v else TAG_END
        b.write(struct.pack(">bi", et, len(v)))
        for x in v:
            _payload(b, x)
    else:
        for k, x in v.items():
            b.write(struct.pack(">b", _tag_type(x)))
            _str(b, k)
            _payload(b, x)
        b.write(struct.pack(">b", TAG_END))


def write_nbt(path, root):
    b = io.BytesIO()
    b.write(struct.pack(">b", TAG_COMPOUND))
    _str(b, "")
    _payload(b, root)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with gzip.open(path, "wb") as f:
        f.write(b.getvalue())


# ---------------------------------------------------------------- 场景
class Scene:
    def __init__(self, sx, sy, sz, floor="minecraft:snow_block"):
        self.size = (sx, sy, sz)
        self.blocks = {}
        for x in range(sx):
            for z in range(sz):
                self.set(x, 0, z, floor)

    def set(self, x, y, z, name, **props):
        self.blocks[(x, y, z)] = (name, {k: str(v).lower() for k, v in props.items()})

    def save(self, name):
        palette, index, blocks = [], {}, []
        for pos, (block, props) in sorted(self.blocks.items(), key=lambda kv: (kv[0][1], kv[0][2], kv[0][0])):
            key = (block, tuple(sorted(props.items())))
            if key not in index:
                index[key] = len(palette)
                entry = {"Name": block}
                if props:
                    entry["Properties"] = dict(props)
                palette.append(entry)
            blocks.append({"pos": list(pos), "state": index[key]})
        write_nbt(os.path.join(OUT, name + ".nbt"), {
            "DataVersion": DATA_VERSION, "size": list(self.size), "palette": palette, "blocks": blocks, "entities": []})


def transport():
    """机械臂从西边箱子取件放上朝东的传送带，传送带经漏斗送进东边箱子。"""
    s = Scene(8, 2, 5)
    s.set(1, 1, 2, "minecraft:chest", facing="south")
    s.set(2, 1, 2, "mi:robotic_arm", facing="east")
    for x in range(3, 5):
        s.set(x, 1, 2, "mi:conveyor", facing="east")
    s.set(5, 1, 2, "mi:item_funnel", facing="east")
    s.set(6, 1, 2, "minecraft:chest", facing="south")
    s.set(2, 1, 3, "mi:lv_cable")
    s.set(2, 1, 4, "mi:creative_generator")
    return s


def fluid_tank():
    """一段的流体储罐，控制器朝北（Ponder 默认镜头看西北两面）：按结构 JSON 摆放，头部在 z 最小处。"""
    d = json.load(open(os.path.join(STRUCTURES, "fluid_tank.json"), encoding="utf-8"))
    parts = [SL.expand(d["head"])] + [SL.expand(seg["layers"]) for seg in d["segments"]] + [SL.expand(d["tail"])]
    depth = len(parts)
    height = len(parts[0])
    width = len(parts[0][0][0])
    s = Scene(width + 2, height + 1, depth + 2)
    # 头部：控制器两侧一进一出（低处出料口），控制器上方是高处出料口
    ports = {(0, 1): "mi:fluid_input_port", (2, 1): "mi:fluid_output_port", (1, 2): "mi:fluid_output_port"}
    keys = {"C": "mi:machine_casing", "G": "mi:industrial_glass", "H": "mi:heating_jacket", "P": "mi:machine_casing"}
    for i, layers in enumerate(parts):
        z = 1 + i
        for y, rows in enumerate(layers):
            for x, c in enumerate(rows[0]):
                wx, wy = x + 1, y + 1
                if c == "@":
                    s.set(wx, wy, z, "mi:fluid_tank_controller", facing="north")
                elif c == "P" and i == 0 and (x, y) in ports:
                    s.set(wx, wy, z, ports[(x, y)], facing="north")
                elif c in keys:
                    s.set(wx, wy, z, keys[c])
    return s


def pipes():
    """水泵贴着水源抽水，钢管送到储罐的进料口；中间一段换成保温钢管与电伴热钢管。"""
    s = Scene(9, 3, 5)
    s.set(0, 1, 2, "minecraft:water", level=0)
    s.set(1, 1, 2, "mi:water_pump")
    names = ["mi:steel_fluid_pipe", "mi:steel_fluid_pipe", "mi:insulated_steel_fluid_pipe",
             "mi:heat_traced_fluid_pipe", "mi:steel_fluid_pipe"]
    for i, n in enumerate(names):
        s.set(2 + i, 1, 2, n, east=True, west=True, north=False, south=False, up=False, down=False, corrosion=0)
    s.set(7, 1, 2, "mi:fluid_input_port", facing="west")
    s.set(8, 1, 2, "mi:machine_casing")
    s.set(5, 1, 3, "mi:lv_cable")
    s.set(5, 1, 4, "mi:creative_generator")
    return s


SCENES = {"transport": transport, "fluid_tank": fluid_tank, "pipes": pipes}


# ---------------------------------------------------------------- 每座设施的搭建演示（场景脚本是通用的 MiPonderScenes.build）
import structure_layout as SL  # noqa: E402

BUILD_TEXTS = {}  # 场景 id → [(英文, 中文)]，顺序与 MiPonderScenes.build 里 say 的顺序一致


import ponder_lines as PL  # noqa: E402


def build_scene(name):
    assert name in PL.LINES, f"Ponder 设施 {name} 缺一句手写说明（tools/ponder_lines.py）"
    lay = SL.layout(name)
    w, h, d = lay["size"]
    plate = max(w, d) + 2
    ox, oz = (plate - w) // 2, 1
    s = Scene(plate, h + 1, max(plate, d + 2))
    for (x, y, z), (block, props) in lay["blocks"].items():
        s.set(x + ox, y + 1, z + oz, block, **props)
    sid = "build_" + name
    s.save(sid)
    en, zh = SL.names(name)
    info = lay["info"]
    texts = [(f"Build the {en} layer by layer, starting from the bottom", f"从最底层开始，逐层搭建{zh}"),
             PL.LINES[name],  # 这台设施干什么（手写，tools/ponder_lines.py）
             ("The controller sits in the middle of the front face, facing outwards", "控制器放在正面中间，朝外")]
    anchors = ["center", "center", "controller"]
    if lay["ports"]:
        pe, pz = SL.port_summary(info)
        texts.append((f"Casing in the green frames may be swapped for ports: {pe}", f"绿框里的外壳可以换成端口：{pz}"))
        anchors.append("ports")
    if lay["slots"]:
        mods = []
        for spec in info.get("slots", {}).values():
            for m in spec.get("modules", []):
                if m not in mods:
                    mods.append(m)
        me = ", ".join(SL.block_name(m)[0] for m in mods)
        mz = "、".join(SL.block_name(m)[1] for m in mods)
        texts.append((f"Blue frames are module slots: {me}", f"蓝框是模块槽，放{mz}"))
        anchors.append("slots")
    if lay["segments"]:
        seg = info["segments"][0]
        texts.append((f"The framed middle section repeats {seg.get('min', 1)}–{seg.get('max', 1)} times; more sections, more capacity",
                      f"框出的中间段可以重复 {seg.get('min', 1)}–{seg.get('max', 1)} 段，段数越多产能越大"))
        anchors.append("segment")
    texts.append(("Once every block is in place it forms by itself; right-click the controller to see what is missing",
                  "摆齐后自动成型；没成型时右键控制器，看哪一格不对"))
    anchors.append("controller")
    BUILD_TEXTS[sid] = (f"Building the {en}", f"搭建{zh}", texts)
    off = lambda p: [p[0] + ox, p[1] + 1, p[2] + oz]  # noqa: E731
    meta = {"title": f"Building the {en}", "plate": plate, "height": h, "controller": off(lay["controller"]),
            "ports": [off(p) for p in lay["ports"]], "slots": [off(p) for p in lay["slots"]],
            "segment": [[ox, 1, a + oz, ox + w - 1, h, b + oz] for a, b in lay["segments"][:1]],
            "texts": [{"en": t[0], "at": a} for t, a in zip(texts, anchors)]}
    with open(os.path.join(OUT, sid + ".json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(meta, f, ensure_ascii=False, indent=1)

SCENE_JAVA = os.path.join(ROOT, "mi-neoforge", "src", "main", "java", "io", "github", "muxue1230", "mi", "neoforge",
                          "compat", "ponder", "MiPonderScenes.java")
ZH_LANG = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi", "lang", "zh_cn.json")
# 场景标题的中文（英文写在 scene.title 里）
ZH_TITLES = {"transport": "机械臂与传送带", "fluid_tank": "搭建多方块：流体储罐", "pipes": "水泵与管道"}


EN_LANG = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi", "lang", "en_us.json")


def _write_lang(path, entries):
    lang = json.load(open(path, encoding="utf-8"))
    lang = {k: v for k, v in lang.items() if not k.startswith("mi.ponder.")}
    lang.update(entries)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(lang, f, ensure_ascii=False, indent=2)
        f.write("\n")


def lang():
    """扫描场景脚本里的 scene.title("id", "英文") / say(..., "英文", "中文")，
    按顺序写 mi.ponder.<场景>.header / text_N 到 en_us 与 zh_cn（Ponder 运行时只读语言文件）。"""
    import re
    src = open(SCENE_JAVA, encoding="utf-8").read()
    q = r'"((?:[^"\\]|\\.)*)"'
    tokens = re.finditer(r'scene\.title\(' + q + r',\s*' + q + r'\)|say\(scene,\s*\d+,\s*' + q + r',\s*' + q + r'\)', src, re.S)
    en, zh, scene, n = {}, {}, None, 0
    for m in tokens:
        if m.group(1):
            scene, n = m.group(1), 0
            en[f"mi.ponder.{scene}.header"] = m.group(2)
            zh[f"mi.ponder.{scene}.header"] = ZH_TITLES[scene]
        else:
            n += 1
            en[f"mi.ponder.{scene}.text_{n}"] = m.group(3)
            zh[f"mi.ponder.{scene}.text_{n}"] = m.group(4)
    for sid, (title_en, title_zh, texts) in BUILD_TEXTS.items():
        en[f"mi.ponder.{sid}.header"] = title_en
        zh[f"mi.ponder.{sid}.header"] = title_zh
        for i, (te, tz) in enumerate(texts, 1):
            en[f"mi.ponder.{sid}.text_{i}"] = te
            zh[f"mi.ponder.{sid}.text_{i}"] = tz
    _write_lang(EN_LANG, en)
    _write_lang(ZH_LANG, zh)
    return len(zh)

if __name__ == "__main__":
    for name, fn in SCENES.items():
        fn().save(name)
    for name in SL.FACILITIES:
        build_scene(name)
    print(f"已生成 Ponder 场景 {len(SCENES)} 个 + 设施搭建 {len(SL.FACILITIES)} 个 → {os.path.relpath(OUT, ROOT)}；文字 {lang()} 条（中英）")
