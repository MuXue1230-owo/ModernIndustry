"""生成七本帕秋莉手册（可选前置）。

在仓库根目录运行 python tools/gen_patchouli.py。入门路线和设施参考分别取自
docs/manual*.md、docs/manual-reference*.md，专用章节取自 mi-neoforge/src/guide。
七本书依次对应：
  primer       《工业基础入门》        绿皮，开局赠送，书 + 木棍补做
  manual       《高级工程师指南》      蓝皮，书 + 燧石（保留 mi:manual 标识与设施书签）
  plc_design   《PLC基础入门》         红皮，书 + 红石粉（保留 mi:plc_design 标识）
  plc_advanced 《PLC高阶控制指南》     紫皮，书 + 红石粉 + 红石中继器
  plc_c        《PLC编程：MI-C语言精通》    青皮，书 + 红石粉 + 铜锭
  plc_cisc     《PLC编程：MI-CISC语言精通》 棕皮，书 + 红石粉 + 铁锭
  plc_risc     《PLC编程：MI-RISC语言精通》 灰皮，书 + 红石粉 + 金锭
"""
import argparse
import csv
import json
import math
import os
import re
from pathlib import Path
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import structure_layout as SL  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "mi-neoforge", "src", "main", "resources")
BOOKS = Path(OUT, "assets", "mi", "patchouli_books")
SOURCE = Path(ROOT, "mi-neoforge", "src", "guide")
COVERS = {
    "primer": "green",
    "manual": "blue",
    "plc_design": "red",
    "plc_advanced": "purple",
    "plc_c": "cyan",
    "plc_cisc": "brown",
    "plc_risc": "gray",
}
WRITTEN = set()
CHECK = False
STALE = []
EXAMPLES = Path(ROOT, "mi-plc", "examples")
with (EXAMPLES / "drain.csv").open(encoding="utf8", newline="") as f:
    TRACES = {r["file"]: r for r in csv.DictReader(f)}
LANG_DIR = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi", "lang")

# 每种语言的文字；ascii 是一个西文字符相对汉字的显示宽度（英文按词换行会浪费一些，取得宽一点）
TEXT = {
    "zh_cn": {"manual": "manual.md", "reference": "manual-reference.md", "ascii": 0.5,
              "cats": ["入门", "搭建与维护", "科技路线", "能源与流体", "物流", "控制与信息网络", "世界生成"], "ref": "设施试车",
              "ref_desc": "在对页查看结构并投影。翻页做一批试验，再按端口和配方表排查。", "trial": "首次试车",
              "recipes": "配方", "input": "输入", "ctrl": "控制器",
              "paren": "（{}）", "sep": "，", "colon": "：", "semi": "；",
              "ports": "端口位画成了外壳，按需换成端口", "segs": "中间段画了 {} 段，可加到 {} 段", "end": "。"},
    "en_us": {"manual": "manual.en.md", "reference": "manual-reference.en.md", "ascii": 0.45,
              "cats": ["Getting Started", "Building & Service", "Tech Path", "Energy and Fluids", "Logistics", "Control & Networks", "World Generation"],
              "ref": "Facility Trials", "trial": "First run",
              "ref_desc": "Project a layout, then turn the page for a trial run. Check ports and recipes as you go.",
              "recipes": "Recipes", "input": "Input", "ctrl": " Controller", "paren": " ({})", "sep": ", ", "colon": ": ", "semi": "; ",
              "ports": "Swap the shown casing for ports where needed", "segs": "{} middle section drawn, up to {} allowed",
              "end": "."},
}
T = TEXT["zh_cn"]
# 标题一行放不下（约 24 个西文字符）时用的短名
SHORT = {"新手路线（开局到第一块钢）": "从开局到第一块钢", "沉浸工程（Immersive Engineering）": "沉浸工程",
         "Getting Started (from day one to your first steel)": "Your First Steel",
         "Step 4: Blast Furnace and Hot Blast Stove": "4. Blast & Hot Air",
         "Materials & Metallurgy Additions": "More Metallurgy",
         "Grinding & Flotation Plant": "Flotation Plant", "Aluminum Reduction Potline": "Aluminum Potline",
         "Basic Petrochemical Plant": "Petrochemical Plant", "Precision Casting Furnace": "Precision Casting",
         "Hand Crusher (single block)": "Hand Crusher", "Programmable Logic (T4)": "Your First PLC (T4)"}

# 页面大小（按游戏内截图校准）：每行约 12 个汉字，正文页 16 行（留 1 行余量），带标题的首页 12 行，物品展示页 7 行
LINE_UNITS = 12.0
PAGE_LINES = 16
FIRST_LINES = 12
SPOT_LINES = 7

# 玩法正文：## 章节 → 分类；### 小节 → 单独的条目
CATEGORIES = [
    # (id, 图标, 章节号前缀)；名字见 TEXT[...]["cats"]
    ("basics", "minecraft:book", ["2"]),
    ("building", "mi:wrench", ["1", "7.6"]),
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
        indent = 1.1 if part.startswith("$(li") else 0
        n += max(1, math.ceil(width(part) / (LINE_UNITS - indent)))
    return n + block.count("$(br2)")


def inline(t):
    t = t.replace("\\|", "|")
    t = re.sub(r"\*\*(.+?)\*\*", r"$(l)\1$()", t)
    t = re.sub(r"`([^`]+)`", r"$(2)\1$()", t)
    t = re.sub(r"!\[[^]]*\]\([^)]*\)", "", t)
    t = re.sub(r"\[([^]]+)\]\([^)]*\)", r"\1", t)
    return t.strip()


def blocks(md):
    """markdown 正文 → Patchouli 段落或列表项。"""
    out = []
    para = []
    header = None

    def flush():
        if para:
            out.append(inline(" ".join(para)))
            para.clear()

    for raw in md.split("\n"):
        line = raw.rstrip()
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
    queue = list(bs)
    while queue:
        piece = queue.pop(0)
        need = lines(piece) + (1 if cur and not piece.startswith("$(li") else 0)
        if cur and used + need > budget:
            head, tail = fit(piece, budget - used - (need - lines(piece)))
            # Keep short recipes and the final paragraph intact where possible.
            if lines(piece) <= PAGE_LINES and (piece.startswith("$(li") or not queue and lines(tail) < 4):
                head = None
            if head:
                cur.append(head)
                queue.insert(0, tail)
            else:
                queue.insert(0, piece)
                # Keep a short heading with its first paragraph when the paragraph moves.
                if len(cur) > 1 and re.fullmatch(r"\$\(l\)[^$]+\$\(\)", cur[-1]):
                    queue.insert(0, cur.pop())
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


def guide_pages(md):
    """Pass code verbatim to the custom component. Only prose goes through Patchouli markup."""
    pages, prose = [], []
    code = None

    def flush():
        pages.extend(text_pages(blocks("\n".join(prose)), PAGE_LINES if pages else FIRST_LINES))
        prose.clear()

    def listing(language, source, name=None):
        if not language or not source.strip():
            raise ValueError("Code examples must have a language and content")
        trace = TRACES.get(name)
        waves = ""
        if trace:
            waves = trace["FLOODED"] + trace["RUN"]
            if not re.fullmatch("[01]{16}", waves) or len(trace["RUN"]) != 8:
                raise ValueError(f"Expected two eight-scan traces: {name}")
            if trace["cpu"] != "auto":
                language = trace["cpu"] + "_asm"
        pages.append({"type": "mi:plc_code", "language": language, "source": source, "trace": waves})

    for line in md.splitlines():
        if code is not None:
            if line.rstrip() == "```":
                listing(language, "\n".join(code))
                code = None
            else:
                code.append(line)
        elif line.startswith("```"):
            flush()
            language = line[3:].strip()
            code = []
        elif line == "@page":
            flush()
        elif line.startswith(("@example ", "<!-- @example ")):
            # Markdown readers follow the link. In the book the same file is a copyable listing.
            flush()
            name = line.removeprefix("<!-- ").removesuffix(" -->").removeprefix("@example ")
            if not re.fullmatch(r"[\w-]+\.[a-z]+", name):
                raise ValueError(f"Invalid example name: {name}")
            source = (EXAMPLES / name).read_text(encoding="utf8")
            language = re.search(r"^#@language (\w+)$", source, re.M)
            if not language or not source.startswith("#!MI-PLC "):
                raise ValueError(f"Expected complete MI-PLC file: {name}")
            listing(language[1], source, name)
        else:
            prose.append(line)
    if code is not None:
        raise ValueError("Unterminated code example")
    flush()
    return pages


def escape_percent(data):
    """book.json 开了 i18n，正文会过一遍 String.format：% 要写成 %%。"""
    if isinstance(data, dict):
        return {k: escape_percent(v) if k in ("text", "pages", "name", "description") else v for k, v in data.items()}
    if isinstance(data, list):
        return [escape_percent(x) for x in data]
    if isinstance(data, str):
        # Deep teal stays legible on cream paper at both GUI scales.
        return data.replace("%", "%%").replace("$(2)", "$(#155A63)")
    return data


def write(path, data):
    path = Path(path)
    if path in WRITTEN:
        raise ValueError(f"Duplicate page {path}")
    WRITTEN.add(path)
    if "patchouli_books" in path.parts and path.name != "book.json":
        data = escape_percent(data)
    content = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    if path.is_file() and path.read_text(encoding="utf8") == content:
        return
    if CHECK:
        STALE.append(path)
    else:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf8", newline="\n")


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


def main():
    global T
    WRITTEN.clear()
    for book, color in COVERS.items():
        write(Path(OUT, "data", "mi", "patchouli_books", book, "book.json"), {
            "name": f"mi.{book}.name",
            "landing_text": f"mi.{book}.landing",
            "subtitle": f"mi.{book}.subtitle",
            "version": 0,
            "i18n": True,
            "use_resource_pack": True,
            "show_progress": False,
            "model": f"patchouli:book_{color}",
            "book_texture": f"patchouli:textures/gui/book_{color}.png",
            "filler_texture": "patchouli:textures/gui/page_filler.png",
            "creative_tab": "mi:main",
        })
    for code, T in TEXT.items():
        lang = json.loads(Path(LANG_DIR, code + ".json").read_text(encoding="utf8"))
        primer(code)
        facilities(code, lang)
        processors(code, lang)
        assembly_tables(code)
        for book in COVERS:
            chapters(code, book)
            write(BOOKS / book / code / "templates/plc_code.json", {"components": [{
                "type": "patchouli:custom", "x": 0, "y": 0,
                "class": "io.github.muxue1230.mi.neoforge.compat.patchouli.PlcCodeComponent"
            }]})
    for book in COVERS:
        root = BOOKS / book
        names = None
        for code in TEXT:
            folder = root / code
            pages = {p.relative_to(folder) for p in WRITTEN if p.is_relative_to(folder)}
            if names is not None and pages != names:
                raise ValueError(f"{book}/{code} translations differ: {pages ^ names}")
            names = pages
            # Only remove retired generated pages from this book, never other resource packs.
            for section in ("categories", "entries", "templates"):
                for path in (folder / section).rglob("*.json"):
                    if path not in WRITTEN:
                        if CHECK:
                            STALE.append(path)
                        else:
                            path.unlink()
        print(f"mi:{book} — {sum(p.parts[0] == 'entries' for p in names)} entries per language")


def primer(code):
    lang_dir = BOOKS / "primer" / code
    manual = Path(ROOT, "docs", T["manual"]).read_text(encoding="utf8")
    zh = code == "zh_cn"
    write(lang_dir / "entries/basics/books.json", {
        "name": "七本手册" if zh else "Seven Guides", "icon": "minecraft:book",
        "category": "mi:basics", "sortnum": -1,
        "pages": [
            {"type": "patchouli:crafting", "recipe": "mi:primer", "recipe2": "mi:manual",
             "title": "工业入门与工程" if zh else "Foundations & Engineering",
             "text": ("绿皮开局赠送（书+木棍可补做），蓝皮查 55 座设施投影、电网、研发与维护（书+燧石）。"
                      if zh else "Green is gifted on first join (book + stick). Blue covers all 55 3D layouts, grids, R&D and maintenance (book + flint).")},
            {"type": "patchouli:crafting", "recipe": "mi:plc_design", "recipe2": "mi:plc_advanced",
             "title": "PLC 入门与高阶" if zh else "PLC Basics & Advanced",
             "text": ("红皮教基础规则、LD/FBD/SFC/ST（书+红石）；紫皮教中控机房、SPI、BIOS、分页与调频（书+红石+中继器）。"
                      if zh else "Red teaches basic rules and LD/FBD/SFC/ST (book + redstone). Purple covers PLC rooms, SPI, BIOS, paging and clocks (book + redstone + repeater).")},
            {"type": "patchouli:crafting", "recipe": "mi:plc_c", "recipe2": "mi:plc_cisc",
             "title": "MI-C 与 MI-CISC" if zh else "MI-C & MI-CISC",
             "text": ("青皮精讲 MI-C 语言与裸机系统编程（书+红石+铜锭）；棕皮精讲 MI-CISC 汇编与 204 条指令表（书+红石+铁锭）。"
                      if zh else "Cyan is the complete MI-C textbook (book + redstone + copper ingot). Brown covers MI-CISC assembly and all 204 opcodes (book + redstone + iron ingot).")},
            {"type": "patchouli:crafting", "recipe": "mi:plc_risc",
             "title": "MI-RISC 语言精通" if zh else "Mastering MI-RISC",
             "text": ("灰皮精讲 MI-RISC 三档精简架构、条件执行、混编与全部 53 条指令表（书+红石+金锭）。首次进入世界会自动解锁全部七本手册配方。"
                      if zh else "Gray covers MI-RISC tiers, predication, C interop and all 53 opcodes (book + redstone + gold ingot). All seven recipes unlock automatically on first join.")}
        ]})
    chapters = sections(manual, 2)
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
                pages = guide_pages(ebody)
                if not pages:
                    continue
                write(os.path.join(lang_dir, "entries", cid, f"{n:02d}.json"), {
                    "name": SHORT.get(etitle, etitle), "icon": icon, "category": f"mi:{cid}", "sortnum": n,
                    "pages": pages})
                n += 1


def lessons(code, name):
    source = (SOURCE / code / (name + ".md")).read_text(encoding="utf8")
    entries = sections(source, 2)
    by_id = {key: blocks(body) for key, body in entries}
    if len(entries) != len(by_id) or not all(by_id.values()):
        raise ValueError(f"Duplicate or empty tutorial in {code}/{name}")
    return by_id


def facilities(code, lang):
    trials = lessons(code, "commissioning")
    lang_dir = BOOKS / "manual" / code
    reference = Path(ROOT, "docs", T["reference"]).read_text(encoding="utf8")
    # Preserve mi:manual/mi:facilities/* entry IDs for existing copies and bookmarks.
    rid, ricon = REF_CATEGORY
    write(os.path.join(lang_dir, "categories", f"{rid}.json"),
          {"name": T["ref"], "description": T["ref_desc"], "icon": ricon, "sortnum": 0})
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
        fac = next((f for f in SL.FACILITIES if lang.get(f"mi.structure.mi.{f}") == title), None)
        if fac:
            pages.append(multiblock_page(fac, short))
        steps = trials.pop(fac or "hand_crusher")
        steps[0] = f"$(l){T['trial']}$()$(br)" + steps[0]
        pages += text_pages(steps, PAGE_LINES)
        pages += [{"type": "patchouli:text", "text": t} for t in spot_text[1:]]
        if recipes:
            pages += text_pages([f"$(l){T['recipes']}$()"] + recipes, PAGE_LINES)
        write(os.path.join(lang_dir, "entries", rid, f"{n:02d}.json"), {
            "name": short, "icon": item, "category": f"mi:{rid}", "sortnum": n, "pages": pages})
    if trials:
        raise ValueError(f"Unused facility tutorials in {code}: {list(trials)}")


def processors(code, lang):
    """The same schema-2 profiles used by the game supply the reference values."""
    folder = BOOKS / "manual" / code
    trials = lessons(code, "processors")
    zh = code == "zh_cn"
    write(folder / "categories/processors.json", {
        "name": "处理器" if zh else "Processors", "icon": "mi:cpu_1", "sortnum": 1,
        "description": ("每次扫描的周期预算和待机、满载功率均为默认值。服务器数据包可调整这些参数。"
                        if zh else "Per-scan budgets and power ratings are defaults. Server data packs can change them.")})
    for order, item in enumerate(("cpu_1", "high_speed_processor", "risc_cpu_2", "cisc_cpu_3", "risc_cpu_3")):
        src = Path(ROOT, "mi-machines/src/main/resources/data/mi/mi/plc_cpu", item + ".json")
        spec = json.loads(src.read_text(encoding="utf8"))
        if spec["schema"] != 2:
            raise ValueError(f"Unsupported profile {item}")
        name = lang["item.mi." + item].split("（")[0].split(" (")[0]
        model = f"{spec['isa']}_{spec['tier']}"
        fpu = ("硬件浮点" if zh else "Hardware FPU") if spec["fpu"] else ("软件浮点" if zh else "Software float")
        headline = f"$(2){model}$()$(br){spec['bits']} {'位' if zh else 'bit'}$(br){fpu}"
        if zh:
            text = [f"$(l)扫描预算$()$(br)PLC {spec['plc_budget']:,} 周期$(br)中控 {spec['central_budget']:,} 周期",
                    f"$(l)功率$()$(br)待机 {spec['idle_watts']:,} W$(br)满载 {spec['full_watts']:,} W"]
        else:
            text = [f"$(l)Cycles per scan$()$(br)PLC {spec['plc_budget']:,}$(br)Central {spec['central_budget']:,}",
                    f"$(l)Power$()$(br)Idle {spec['idle_watts']:,} W$(br)Full load {spec['full_watts']:,} W"]
        write(folder / "entries/processors" / (model + ".json"), {
            "name": name, "icon": "mi:" + item, "category": "mi:processors", "sortnum": order,
            "pages": [{"type": "patchouli:spotlight", "item": "mi:" + item, "title": name,
                       "text": headline, "link_recipe": False}] + text_pages(text, PAGE_LINES)
                     + text_pages(trials.pop(model), PAGE_LINES)})
    if trials:
        raise ValueError(f"Unused processor tutorials in {code}: {list(trials)}")


def assembly_tables(code):
    """Give the client structured rows from the published ISA tables, balanced across pages."""
    zh = code == "zh_cn"
    drills = lessons(code, "opcode_drills")
    lang = json.loads(Path(LANG_DIR, code + ".json").read_text(encoding="utf8"))
    tables = dict(sections(Path(ROOT, "docs/plc-asm.md").read_text(encoding="utf8"), 2))
    targets = {
        "RISC": (BOOKS / "plc_risc" / code, ["00", "10", "20", "28", "31"], 53, "mi:risc_cpu_3", 10),
        "CISC": (BOOKS / "plc_cisc" / code, ["00", "10", "20", "30", "40", "50", "60", "70", "86", "C2",
                                             "0F01", "0F70", "0F80", "0F90", "0FF0"], 204, "mi:cisc_cpu_3", 10),
    }
    for isa, (folder, groups, expected_count, icon, sortnum) in targets.items():
        write(folder / "templates/opcodes.json", {"components": [{
            "type": "patchouli:custom", "x": 0, "y": 0,
            "class": "io.github.muxue1230.mi.neoforge.compat.patchouli.OpcodeComponent"
        }]})
        cid = isa.lower() + "_ops"
        write(folder / "categories" / (cid + ".json"), {
            "name": isa + (" 指令速查表" if zh else " Opcode Table"), "icon": icon, "sortnum": sortnum,
            "description": ("按十六进制编码排列。右上角为执行周期。鼠标悬停查看编码格式、操作数、标志位和检查项。" if zh
                            else "Sorted by hex opcode. Execution cycles appear at the upper right. Hover for encoding, operands, flags and checks.")})
        rows = [[field.strip() for field in line.strip("|").split("|")]
                for line in tables[isa].splitlines() if re.match(r"^\| [0-9A-F]{2,4} \|", line)]
        opcodes = [r[0] for r in rows]
        if len(set(opcodes)) != expected_count or len(set(opcodes)) != len(rows):
            raise ValueError(f"Missing or duplicate {isa} instruction")
        cuts = [opcodes.index(op) for op in groups] + [len(rows)]
        for order, (first, end) in enumerate(zip(cuts, cuts[1:])):
            group = rows[first:end]
            label = f"{group[0][0]} {group[0][1]} – {group[-1][1]}"
            pages = []
            count = math.ceil(len(group) / 5)
            for page in range(count):
                # Distribute the remainder instead of leaving one instruction on the last page.
                chunk = group[page * len(group) // count:(page + 1) * len(group) // count]
                entries = []
                for opcode, mnemonic, form, args, flags, cycles, checks in chunk:
                    if not zh:
                        cycles = cycles.replace("跳转", "taken").replace("内存", "mem")
                    for key in checks.split(","):
                        if key != "—" and f"mi.guide.op.check.{key}" not in lang:
                            raise ValueError(f"Missing {code} instruction check: {key}")
                    entries.append({"opcode": opcode, "mnemonic": mnemonic, "form": form, "args": args,
                                    "flags": flags, "cycles": cycles,
                                    "checks": checks.split(",") if checks != "—" else []})
                pages.append({"type": "mi:opcodes", "isa": isa, "instructions": entries})
            key = cid + "/" + groups[order].lower()
            if len(pages) % 2:
                pages.extend(text_pages(drills.pop(key), PAGE_LINES))
            write(folder / "entries" / (key + ".json"), {
                "name": label, "icon": icon, "category": "mi:" + cid, "sortnum": order, "pages": pages})
    if drills:
        raise ValueError(f"Unused opcode tutorials in {code}: {list(drills)}")


def chapters(code, book):
    """Guide headings carry a stable entry id, item icon (or - to inherit), and localized title."""
    folder = BOOKS / book / code
    path = SOURCE / code / (book + ".md")
    if not path.is_file():
        return
    source = path.read_text(encoding="utf8")
    first = {"primer": len(CATEGORIES), "manual": 2}.get(book, 0)
    for index, (title, body) in enumerate(sections(source, 2), first):
        cid, icon, name = title.split(" ", 2)
        write(folder / "categories" / (cid + ".json"), {
            "name": name, "description": inline(body.split("\n### ", 1)[0]),
            "icon": icon, "sortnum": index})
        for n, (heading, md) in enumerate(sections(body, 3)):
            eid, item, label = heading.split(" ", 2)
            pages = guide_pages(md)
            if not pages:
                raise ValueError(f"Empty entry {code}/{book}/{cid}/{eid}")
            write(folder / "entries" / cid / (eid + ".json"), {
                "name": label, "icon": icon if item == "-" else item,
                "category": "mi:" + cid, "sortnum": n, "pages": pages})


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Report outdated or missing pages without writing files.")
    CHECK = parser.parse_args().check
    main()
    if STALE:
        for page in STALE[:12]:
            print(page.relative_to(ROOT))
        sys.exit(f"{len(STALE)} guide resources out of date. Run python tools/gen_patchouli.py.")
