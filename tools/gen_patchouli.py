"""把手册（docs/manual.md 玩法正文 + docs/manual-reference.md 设施参考）生成帕秋莉手册（Patchouli 可选前置）。

用法（仓库根目录，先跑 gen_manual.py 更新参考表）：
    PYTHONIOENCODING=utf-8 python tools/gen_patchouli.py
输出到 mi-neoforge/src/main/resources：
    data/mi/patchouli_books/manual/book.json
    assets/mi/patchouli_books/manual/<语言>/categories|entries/...
手册改 docs/manual.md（中文）与 docs/manual.en.md（英文），不要直接改生成的 json。
"""
import json
import math
import os
import re
import shutil
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import structure_layout as SL  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "mi-neoforge", "src", "main", "resources")
BOOK = os.path.join(OUT, "assets", "mi", "patchouli_books", "manual")
LANG_DIR = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi", "lang")

# 每种语言的文字；ascii 是一个西文字符相对汉字的显示宽度（英文按词换行会浪费一些，取得宽一点）
TEXT = {
    "zh_cn": {"manual": "manual.md", "reference": "manual-reference.md", "ascii": 0.5,
              "cats": ["入门", "科技路线", "能源与流体", "物流", "控制与信息网络", "世界生成"], "ref": "设施参考",
              "ref_desc": "数值由结构与配方数据生成。", "recipes": "配方", "input": "输入", "ctrl": "控制器",
              "paren": "（{}）", "sep": "，", "colon": "：", "semi": "；",
              "ports": "端口位画成了外壳，按需换成端口", "segs": "中间段画了 {} 段，可加到 {} 段", "end": "。"},
    "en_us": {"manual": "manual.en.md", "reference": "manual-reference.en.md", "ascii": 0.45,
              "cats": ["Getting Started", "Tech Path", "Energy and Fluids", "Logistics", "Control & Networks", "World Generation"],
              "ref": "Facility Reference", "ref_desc": "Numbers are generated from the structure and recipe data.",
              "recipes": "Recipes", "input": "Input", "ctrl": " Controller", "paren": " ({})", "sep": ", ", "colon": ": ", "semi": "; ",
              "ports": "Port cells are drawn as casing; swap in ports as needed", "segs": "{} middle section drawn, up to {} allowed",
              "end": "."},
}
T = TEXT["zh_cn"]
# 标题一行放不下（约 24 个西文字符）时用的短名
SHORT = {"Grinding & Flotation Plant": "Flotation Plant", "Aluminum Reduction Potline": "Aluminum Potline",
         "Basic Petrochemical Plant": "Petrochemical Plant", "Precision Casting Furnace": "Precision Casting",
         "Hand Crusher (single block)": "Hand Crusher"}

# 页面大小（按游戏内截图校准）：每行约 12 个汉字，正文页 16 行（留 1 行余量），带标题的首页 12 行，物品展示页 7 行
LINE_UNITS = 12.0
PAGE_LINES = 16
FIRST_LINES = 12
SPOT_LINES = 7

# 玩法正文：## 章节 → 分类；### 小节 → 单独的条目
CATEGORIES = [
    # (id, 图标, 章节号前缀)；名字见 TEXT[...]["cats"]
    ("basics", "mi:wrench", ["1", "2", "7.6"]),
    ("tech", "mi:blast_furnace_controller", ["3"]),
    ("energy", "mi:lv_cable", ["4", "5"]),
    ("logistics", "mi:conveyor", ["6"]),
    ("control", "mi:programmable_controller", ["7"]),
    ("world", "mi:sphalerite_ore", ["7.5", "8", "9"]),
]
REF_CATEGORY = ("facilities", "mi:wrench")


def width(text):
    """估算显示宽度（汉字 = 1）。"""
    plain = re.sub(r"\$\([^)]*\)", "", text)
    return sum(1.0 if ord(c) > 0x2e80 else T["ascii"] for c in plain)


def lines(block):
    """一个块（段落或列表项）占几行。$(br) 计为换行。"""
    n = 0
    for part in re.split(r"\$\(br2?\)", block):
        n += max(1, math.ceil(width(part) / LINE_UNITS))
    return n + block.count("$(br2)")


def inline(t):
    t = t.replace("\\|", "|")
    t = re.sub(r"\*\*(.+?)\*\*", r"$(l)\1$()", t)
    t = re.sub(r"`([^`]+)`", r"$(2)\1$()", t)
    t = re.sub(r"!\[[^]]*\]\([^)]*\)", "", t)
    t = re.sub(r"\[([^]]+)\]\([^)]*\)", r"\1", t)
    return t.strip()


def blocks(md):
    """markdown 片段 → Patchouli 文本块列表（每块是一个段落、列表项或代码行组）。"""
    out = []
    para = []
    code = None
    header = None

    def flush():
        if para:
            out.append(inline(" ".join(para)))
            para.clear()

    for raw in md.split("\n"):
        line = raw.rstrip()
        if code is not None:
            if line.startswith("```"):
                out.append("$(2)" + "$(br)".join(code) + "$()")
                code = None
            else:
                code.append(re.sub(r"\s{2,}", "  ", line.replace("$", "＄")).strip())
            continue
        if line.startswith("```"):
            flush()
            code = []
            continue
        if not line.strip():
            flush()
            continue
        if line.startswith("|"):
            flush()
            cells = [c.strip() for c in line.strip("|").split("|")]
            if all(re.fullmatch(r":?-+:?", c) for c in cells):
                continue
            if header is None:
                header = cells
                continue
            first, rest = cells[0], [c for c in cells[1:] if c and c != "—"]
            if len(header) == 5 and header[0] == T["input"]:
                text = f"{first} → {cells[1]}" + T["paren"].format(T["sep"].join(x for x in cells[2:] if x != '—'))
            else:
                text = f"$(l){first}$(){T['colon']}" + T["semi"].join(rest)
            out.append("$(li)" + inline(text))
            continue
        header = None
        m = re.match(r"^(\s*)[-*] (.*)", line)
        if m:
            flush()
            out.append(("$(li2)" if len(m.group(1)) >= 2 else "$(li)") + inline(m.group(2)))
            continue
        m = re.match(r"^\d+\. (.*)", line)
        if m:
            flush()
            out.append("$(li)" + inline(m.group(1)))
            continue
        para.append(line.strip())
    flush()
    return [b for b in out if re.sub(r"\$\([^)]*\)", "", b).strip()]


def split_long(block, budget):
    """单块超过一页时按句号、分号、逗号切开。"""
    if lines(block) <= budget:
        return [block]
    prefix = ""
    m = re.match(r"^(\$\(li2?\))", block)
    if m:
        prefix, block = m.group(1), block[len(m.group(1)):]
    pieces, cur = [], ""
    for seg in re.split(r"(?<=[。；，])|(?<=[.;,] )", block):
        if cur and lines(cur + seg) > budget:
            pieces.append(cur)
            cur = seg
        else:
            cur += seg
    if cur:
        pieces.append(cur)
    return [prefix + pieces[0]] + pieces[1:]


def fit(block, room):
    """把块切成「能放进 room 行的头」和「剩下的尾」；切不出像样的头时返回 (None, block)。"""
    if room < 2:
        return None, block
    prefix = ""
    m = re.match(r"^(\$\(li2?\))", block)
    if m:
        prefix, block = m.group(1), block[len(m.group(1)):]
    head = ""
    segs = re.split(r"(?<=[。；，、）])|(?<=[.;,)] )", block)
    k = 0
    while k < len(segs) and lines(prefix + head + segs[k]) <= room:
        head += segs[k]
        k += 1
    if not head or width(head) < 8 or k == len(segs):
        return None, prefix + block
    return prefix + head, "".join(segs[k:])


def paginate(bs, first):
    pages, cur, used = [], [], 0
    budget = first
    queue = []
    queue = list(bs)
    while queue:
        piece = queue.pop(0)
        need = lines(piece) + (1 if cur and not piece.startswith("$(li") else 0)
        if cur and used + need > budget:
            head, tail = fit(piece, budget - used - (need - lines(piece)))
            if head:
                cur.append(head)
                queue.insert(0, tail)
            else:
                queue.insert(0, piece)
            pages.append(cur)
            cur, used, budget = [], 0, PAGE_LINES
            continue
        if not cur and lines(piece) > budget:
            head, tail = fit(piece, budget)
            if head:
                piece = head
                queue.insert(0, tail)
        cur.append(piece)
        used += lines(piece) if len(cur) == 1 else need
    if cur:
        pages.append(cur)
    texts = []
    for p in pages:
        t = ""
        for b in p:
            if t:
                # $(li) 自带换行，不再加 $(br)
                t += "" if b.startswith("$(li") else "$(br2)"
            t += b
        texts.append(re.sub(r"^\$\(br2?\)", "", t))
    return texts


def text_pages(bs, first=FIRST_LINES):
    return [{"type": "patchouli:text", "text": t} for t in paginate(bs, first)]


def escape_percent(data):
    """book.json 开了 i18n，正文会过一遍 String.format：% 要写成 %%。"""
    if isinstance(data, dict):
        return {k: escape_percent(v) if k in ("text", "pages", "name", "description") else v for k, v in data.items()}
    if isinstance(data, list):
        return [escape_percent(x) for x in data]
    if isinstance(data, str):
        return data.replace("%", "%%")
    return data


def write(path, data):
    if "patchouli_books" in path and not path.endswith("book.json"):
        data = escape_percent(data)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")


def sections(md, level):
    """按标题切：返回 [(标题, 正文)]，正文不含更深一级之外的同级标题。"""
    mark = "#" * level + " "
    out = []
    cur_title, cur = None, []
    for line in md.split("\n"):
        if line.startswith(mark):
            if cur_title is not None:
                out.append((cur_title, "\n".join(cur)))
            cur_title, cur = line[len(mark):].strip(), []
        elif cur_title is not None:
            cur.append(line)
    if cur_title is not None:
        out.append((cur_title, "\n".join(cur)))
    return out


def multiblock_page(name, title):
    """帕秋莉 3D 多方块页：示例布局（端口位画成外壳），可以投影到世界里对照着搭。"""
    lay = SL.layout(name)
    w, h, d = lay["size"]
    letters = iter("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz123456789")
    mapping, char = {}, {}
    for pos, (block, props) in lay["blocks"].items():
        # 帕秋莉从东南方看过来：控制器转到南面（行序倒过来），正面才对着读者
        props = {k: ("south" if k == "facing" and v == "north" else v) for k, v in props.items()}
        state = block + ("[" + ",".join(f"{k}={v}" for k, v in props.items()) + "]" if props else "")
        if pos == lay["controller"]:
            char[pos] = "0"
            mapping["0"] = state
            continue
        if state not in mapping.values():
            mapping[next(letters)] = state
        char[pos] = next(k for k, v in mapping.items() if v == state)
    pattern = []
    for y in reversed(range(h)):
        pattern.append(["".join(char.get((w - 1 - x, y, z), " ") for x in range(w)) for z in reversed(range(d))])
    extra = []
    if lay["ports"]:
        extra.append(T["ports"])
    if lay["segments"]:
        seg = lay["info"]["segments"][0]
        extra.append(T["segs"].format(max(1, seg.get('min', 1)), seg.get('max', 1)))
    return {"type": "patchouli:multiblock", "name": title, "enable_visualize": True,
            "multiblock": {"mapping": mapping, "pattern": pattern},
            "text": T["semi"].join(extra) + (T["end"] if extra else "")}


def slug(i, title):
    return f"{i:02d}"


def main():
    if os.path.exists(BOOK):
        shutil.rmtree(BOOK)
    write(os.path.join(OUT, "data", "mi", "patchouli_books", "manual", "book.json"), {
        "name": "mi.manual.name",
        "landing_text": "mi.manual.landing",
        "subtitle": "mi.manual.subtitle",
        "version": 1,
        "i18n": True,
        "use_resource_pack": True,
        "show_progress": False,
        "model": "patchouli:book_blue",
        "book_texture": "patchouli:textures/gui/book_blue.png",
        "filler_texture": "patchouli:textures/gui/page_filler.png",
        "creative_tab": "mi:main",
    })
    for code in TEXT:
        n = book(code)
    print(f"已生成帕秋莉手册（中英）：{len(CATEGORIES) + 1} 个分类、{n} 个条目")


def book(code):
    global T
    T = TEXT[code]
    lang_dir = os.path.join(BOOK, code)
    manual = open(os.path.join(ROOT, "docs", T["manual"]), encoding="utf-8").read()
    reference = open(os.path.join(ROOT, "docs", T["reference"]), encoding="utf-8").read()
    lang = json.load(open(os.path.join(LANG_DIR, code + ".json"), encoding="utf-8"))
    chapters = sections(manual, 2)
    entries = 0
    for sort, ((cid, icon, nums), cname) in enumerate(zip(CATEGORIES, T["cats"])):
        write(os.path.join(lang_dir, "categories", f"{cid}.json"),
              {"name": cname, "description": "", "icon": icon, "sortnum": sort})
        n = 0
        for title, body in chapters:
            num = title.split(" ", 1)[0]
            if num not in nums:
                continue
            name = title.split(" ", 1)[1] if " " in title else title
            subs = sections(body, 3)
            lead = body.split("\n### ", 1)[0]
            parts = [(name, lead)] + subs
            for etitle, ebody in parts:
                bs = blocks(ebody)
                if not bs:
                    continue
                write(os.path.join(lang_dir, "entries", cid, f"{n:02d}.json"), {
                    "name": etitle, "icon": icon, "category": f"mi:{cid}", "sortnum": n,
                    "pages": text_pages(bs)})
                n += 1
                entries += 1
    # 设施参考：每座设施一条，首页是控制器物品展示 + 结构概要
    rid, ricon = REF_CATEGORY
    write(os.path.join(lang_dir, "categories", f"{rid}.json"),
          {"name": T["ref"], "description": T["ref_desc"], "icon": ricon, "sortnum": len(CATEGORIES)})
    by_name = {v: k for k, v in lang.items() if k.startswith("block.mi.")}
    for n, (title, body) in enumerate(sections(reference, 2)):
        bs = blocks(body)
        if not bs:
            continue
        ctrl = by_name.get(title + T["ctrl"]) or by_name.get(re.sub(r"（.*）| \(.*\)", "", title))
        item = "mi:" + ctrl[len("block.mi."):] if ctrl else "mi:wrench"
        summary = [b for b in bs if not b.startswith("$(li)") or "→" not in b]
        recipes = [b for b in bs if b not in summary]
        pages = []
        # 首块是手写简介：展示页只放得下的整句，剩下的句子接到下一页，不在句中断开
        spot_text = None
        if summary and not summary[0].startswith("$(li"):
            sents = re.split(r"(?<=[。！？])|(?<=[.!?] )", summary[0])
            head = ""
            while sents and lines(head + sents[0]) <= SPOT_LINES:
                head += sents.pop(0)
            if head:
                rest = ([ "".join(sents).strip()] if "".join(sents).strip() else []) + summary[1:]
                spot_text = [head.strip()] + (paginate(rest, PAGE_LINES) if rest else [])
        if spot_text is None:
            spot_text = paginate(summary, SPOT_LINES) or [""]
        short = SHORT.get(title, title)
        pages.append({"type": "patchouli:spotlight", "item": item, "title": short, "link_recipe": False, "text": spot_text[0]})
        rest = spot_text[1:]
        pages += [{"type": "patchouli:text", "text": t} for t in rest]
        fac = next((f for f in SL.FACILITIES if lang.get(f"mi.structure.mi.{f}") == title), None)
        if fac:
            pages.append(multiblock_page(fac, short))
        if recipes:
            pages += text_pages([f"$(l){T['recipes']}$()"] + recipes, PAGE_LINES)
        write(os.path.join(lang_dir, "entries", rid, f"{n:02d}.json"), {
            "name": short, "icon": item, "category": f"mi:{rid}", "sortnum": n, "pages": pages})
        entries += 1
    return entries


if __name__ == "__main__":
    main()
