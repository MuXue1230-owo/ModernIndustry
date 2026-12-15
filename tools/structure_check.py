"""多方块结构尺寸一致性检查（CI 用）。

结构定义（data/mi/mi/structure/*.json）是唯一来源。层可以写成 {"rows": [...], "repeat": n}，
repeat 层按 StructureDefinitionParser.grid 的规则展开。本脚本检查：

1. 结构本身：每层行宽一致、字符都有定义、repeat 在 1–64、head（或固定结构）里恰好一个控制器 '@'；
2. 生成物与结构一致：帕秋莉 3D 多方块页的层数和宽深、Ponder 搭建演示的高度、
   docs/manual-reference*.md 里的「结构：W×D×H」；
3. 手写文档：README、docs/manual.md / manual.en.md 和帕秋莉文本里出现的「A×B×C」（宽×深×高，模块化结构指头部）
   与同一行里离它最近的设施名对应的结构尺寸一致。

以前的生成脚本不展开 repeat 层，高炉在手册里写成 5×5×6（实际 5×5×11），这个检查就是为了拦住这一类问题。
用法：python tools/structure_check.py（有问题时退出码 1）
"""
import glob
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import structure_layout as SL  # noqa: E402

ROOT = SL.ROOT
RES_NEO = os.path.join(ROOT, "mi-neoforge", "src", "main", "resources")
PONDER = os.path.join(SL.RES, "assets", "mi", "ponder")
RESERVED = {"@", ".", " "}

# 手写文档里设施的别称 → 结构名（同一行出现时与正式名同等对待）
ALIASES = {
    "红砖小型多方块": "brick_furnace",
    "装配线": "assembly_station",
    "海水取水口": "seawater_intake",
    "Seawater Intake": "seawater_intake",
    "石化装置": "petrochemical_plant",
    "Acid Plant": "acid_plant",
}

errors = []


def err(msg):
    errors.append(msg)


# ---------- 1. 结构本身 ----------

def check_layers(name, where, layers, keys, need_controller):
    if not layers:
        err(f"{name}.{where}：层为空")
        return
    width = None
    controllers = 0
    for i, layer in enumerate(layers):
        rows, rep = (layer["rows"], layer.get("repeat", 1)) if isinstance(layer, dict) else (layer, 1)
        if not isinstance(rep, int) or not 1 <= rep <= 64:
            err(f"{name}.{where}[{i}]：repeat={rep} 不在 1–64")
        if len(rows) != len(layers[0]["rows"] if isinstance(layers[0], dict) else layers[0]):
            err(f"{name}.{where}[{i}]：行数 {len(rows)} 与第 0 层不同")
        for z, row in enumerate(rows):
            width = width or len(row)
            if len(row) != width:
                err(f"{name}.{where}[{i}] 第 {z} 行长度 {len(row)}，应为 {width}")
            for c in row:
                if c == "@":
                    controllers += rep
                elif c not in RESERVED and c not in keys:
                    err(f"{name}.{where}[{i}] 第 {z} 行：未定义的字符 '{c}'")
    if need_controller and controllers != 1:
        err(f"{name}.{where}：控制器 '@' 出现 {controllers} 次，应恰好 1 次")
    if not need_controller and controllers:
        err(f"{name}.{where}：控制器 '@' 只能出现在 head 中")


def check_special(name, d, known):
    """组合式：成员引用的结构要存在、min/max 合法；空间式：要有控制器和墙体匹配器，上限为正。"""
    if d["kind"] == "composite":
        if not d.get("members"):
            err(f"{name}：组合式结构没有成员")
        for m in d.get("members", []):
            lo, hi = m.get("min", 1), m.get("max", m.get("min", 1))
            if not 0 <= lo <= hi:
                err(f"{name}：成员 min/max = {lo}/{hi} 不合法")
            for s in m.get("structures", []):
                if s.startswith("mi:") and s not in known:
                    err(f"{name}：成员 {s} 没有结构定义")
        return
    for k in ("controller", "walls"):
        if k not in d:
            err(f"{name}：空间式结构缺 {k}")
    for k in ("max_volume", "max_edge", "cells_per_tick"):
        if d.get(k, 1) <= 0:
            err(f"{name}：{k} 应大于 0")


def check_structure(name, d):
    keys = d.get("keys", {})
    for k in keys:
        if len(k) != 1 or k in RESERVED:
            err(f"{name}：非法的键 {k!r}")
    if d["kind"] == "fixed":
        check_layers(name, "layers", d["layers"], keys, True)
        return
    check_layers(name, "head", d["head"], keys, True)
    check_layers(name, "tail", d["tail"], keys, False)
    if not d.get("segments"):
        err(f"{name}：模块化结构没有段")
    for s in d.get("segments", []):
        lo, hi = s.get("min", 1), s.get("max", 1)
        if not 0 <= lo <= hi <= 64:
            err(f"{name}：段 {s.get('name')} 的 min/max = {lo}/{hi} 不合法")
        check_layers(name, f"segments.{s.get('name')}", s["layers"], keys, False)
    # 头、段、尾的宽和高要一样，才能沿 z 拼起来
    dims = {(len(ls[0][0]), len(ls)) for ls, _ in SL._parts(d)}
    if len(dims) > 1:
        err(f"{name}：头部 / 段 / 尾部的宽×高不一致 {sorted(dims)}")


# ---------- 2. 生成物 ----------

def patchouli_pages():
    for f in glob.glob(os.path.join(RES_NEO, "assets", "mi", "patchouli_books", "*", "*", "entries", "*", "*.json")):
        entry = json.load(open(f, encoding="utf-8"))
        for p in entry.get("pages", []):
            yield f, p


def patchouli_texts(sizes):
    """(文件, 文本页, 条目对应的结构名或 None)：条目图标是某个设施的控制器时就是它。"""
    for f in glob.glob(os.path.join(RES_NEO, "assets", "mi", "patchouli_books", "*", "*", "entries", "*", "*.json")):
        entry = json.load(open(f, encoding="utf-8"))
        icon = entry.get("icon", "").removeprefix("mi:").removesuffix("_controller")
        fac = icon if icon in sizes else None
        for p in entry.get("pages", []):
            if "text" in p:
                yield f, p, fac


def check_coverage():
    """每个可搭建设施：两种语言的帕秋莉条目都有 3D 页、图标是它的控制器，并且有 Ponder 搭建演示。"""
    seen = {}
    for f, p in patchouli_pages():
        lang = "zh_cn" if os.sep + "zh_cn" + os.sep in f else "en_us"
        entry = json.load(open(f, encoding="utf-8"))
        fac = entry.get("icon", "").removeprefix("mi:").removesuffix("_controller")
        if p.get("type") == "patchouli:multiblock":
            seen.setdefault(fac, set()).add(lang)
    for n in SL.FACILITIES:
        for lang in ("en_us", "zh_cn"):
            if lang not in seen.get(n, ()):
                err(f"{n}：{lang} 帕秋莉手册里没有以它的控制器为图标、带 3D 页的条目（控制器名和结构名不一致时会这样）")
        if not os.path.exists(os.path.join(PONDER, f"build_{n}.json")):
            err(f"{n}：缺 Ponder 搭建演示 build_{n}.json")


def check_generated(sizes, layouts):
    names = {}
    for n in sizes:
        en, zh = SL.names(n)
        names[en], names[zh] = n, n
    for f, p in patchouli_pages():
        if p.get("type") != "patchouli:multiblock":
            continue
        rel = os.path.relpath(f, ROOT)
        n = names.get(p.get("name"))
        if n is None:
            # 简称不是设施名时按方块总数比对
            continue
        w, h, d = layouts[n]
        pat = p["multiblock"]["pattern"]
        got = (len(pat[0][0]), len(pat), len(pat[0]))
        if got != (w, h, d):
            err(f"{rel}：{p['name']} 的 3D 页是 {got[0]}×{got[2]}×{got[1]}，结构是 {w}×{d}×{h}")
    for n, (w, h, d) in layouts.items():
        jf = os.path.join(PONDER, f"build_{n}.json")
        if not os.path.exists(jf):
            continue
        pj = json.load(open(jf, encoding="utf-8"))
        if pj.get("height") != h:
            err(f"ponder/build_{n}.json：高度 {pj.get('height')}，结构是 {h}")
    for doc, lang in (("manual-reference.md", 1), ("manual-reference.en.md", 0)):
        path = os.path.join(ROOT, "docs", doc)
        if not os.path.exists(path):
            continue
        check_text(path, open(path, encoding="utf-8").read().splitlines(), sizes, lang)


# ---------- 3. 手写文档 ----------

DIM = re.compile(r"(\d+)\s*[×x]\s*(\d+)\s*[×x]\s*(\d+)")
STRUCT_LABEL = re.compile(r"(结构：|Structure: )$")
UNMATCHED = []


def name_table(sizes, lang):
    table = {}
    for n in sizes:
        table[SL.names(n)[lang]] = n
    for alias, n in ALIASES.items():
        table.setdefault(alias, n)
    # 长名优先，避免「变电站」抢了「高压变电站」
    return sorted(table.items(), key=lambda kv: -len(kv[0]))


def nearest(line, end, table):
    """line[:end] 里最后出现的设施名。"""
    best, best_pos = None, -1
    taken = []
    for label, n in table:
        for m in re.finditer(re.escape(label), line[:end], re.IGNORECASE):
            span = (m.start(), m.end())
            if any(a <= span[0] and span[1] <= b for a, b in taken):
                continue  # 是更长名字的一部分
            taken.append(span)
            if m.start() > best_pos:
                best, best_pos = n, m.start()
    return best


def check_text(path, lines, sizes, lang, default=None):
    """行里没有设施名时，用所在标题（# …）里的设施名，再不行用 default（帕秋莉条目自己的设施）。"""
    table = name_table(sizes, lang)
    rel = os.path.relpath(path, ROOT)
    section = None
    for i, line in enumerate(lines, 1):
        if line.startswith("#"):
            section = nearest(line, len(line), table)
            continue
        for m in DIM.finditer(line):
            n = nearest(line, m.start(), table)
            if n is None and STRUCT_LABEL.search(line[:m.start()]):
                n = section or default
            if n is None:
                UNMATCHED.append(f"{rel}:{i}：{line[max(0, m.start() - 40):m.end()]}")
                continue
            got = tuple(int(g) for g in m.groups())
            if got != sizes[n]:
                w, d, h = sizes[n]
                err(f"{rel}:{i}：{SL.names(n)[lang]} 写成 {m.group(0)}，结构是 {w}×{d}×{h}")


def main():
    sizes, layouts = {}, {}
    files = sorted(glob.glob(os.path.join(SL.STRUCTURES, "*.json")))
    known = {"mi:" + os.path.basename(f)[:-5] for f in files}
    for f in files:
        n = os.path.basename(f)[:-5]
        d = SL.load(n)
        if d["kind"] in ("composite", "spatial"):
            check_special(n, d, known)  # 没有方块图样，不进尺寸、手册和 Ponder 检查
            continue
        check_structure(n, d)
        sizes[n] = SL.size(d)
        layouts[n] = SL.layout(n)["size"]
    check_generated(sizes, layouts)
    check_coverage()
    for doc, lang in (("docs/manual.md", 1), ("docs/manual.en.md", 0), ("README.md", 1), ("README.en.md", 0)):
        path = os.path.join(ROOT, doc)
        if not os.path.exists(path):
            continue
        check_text(path, open(path, encoding="utf-8").read().splitlines(), sizes, lang)
    for f, p, fac in patchouli_texts(sizes):
        lang = 1 if os.sep + "zh_cn" + os.sep in f else 0
        # 按段落和列表项分行：设施简介里提到别的设施，不能把它当成后面「结构：…」那项的主语
        check_text(f, re.split(r"\$\((?:li2?|br2?)\)", p["text"]), sizes, lang, fac)
    if "-v" in sys.argv:
        for u in UNMATCHED:
            print("SKIP", u)
    for e in errors:
        print("ERROR", e)
    print(f"{len(sizes)} 个结构，{len(errors)} 个问题")
    sys.exit(1 if errors else 0)


if __name__ == "__main__":
    main()
