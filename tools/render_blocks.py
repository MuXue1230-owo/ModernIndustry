"""把方块模型渲染成等轴测总览图，用来核对外观（读 assets 里的 JSON 模型与贴图，不需要启动游戏）。

用法（仓库根目录）：  python tools/render_blocks.py 输出.png
每个方块按它的物品模型渲染（管道、电缆是一段直管），能看到上、北（正面）、东三个面。
"""
import json
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi")


# ---------------------------------------------------------------- 渲染
S = 4.6  # 每 1/16 方块的像素
K = math.cos(math.radians(30)) * S
H = math.sin(math.radians(30)) * S
SHADE = {"up": 1.0, "north": 0.84, "east": 0.64}


def proj(p):
    x, y, z = p
    return (-(x + z) * K, -y * S + (x - z) * H)


def face_quads(e):
    (x1, y1, z1), (x2, y2, z2) = e["from"], e["to"]
    # 可见面：上、北、东。角点顺序：左上、右上、左下；默认 UV 与 Minecraft 一致
    return {
        "up": ((x1, y2, z1), (x2, y2, z1), (x1, y2, z2), (x1, z1, x2, z2)),
        "north": ((x2, y2, z1), (x1, y2, z1), (x2, y1, z1), (16 - x2, 16 - y2, 16 - x1, 16 - y1)),
        "east": ((x2, y2, z2), (x2, y2, z1), (x2, y1, z2), (16 - z2, 16 - y2, 16 - z1, 16 - y1)),
    }


def draw_face(canvas, origin, tex, corners, uv, shade):
    p0, p1, p2 = [proj(c) for c in corners]
    p0, p1, p2 = [(p[0] + origin[0], p[1] + origin[1]) for p in (p0, p1, p2)]
    ax, ay = p1[0] - p0[0], p1[1] - p0[1]
    bx, by = p2[0] - p0[0], p2[1] - p0[1]
    det = ax * by - ay * bx
    if abs(det) < 1e-6:
        return
    p3 = (p1[0] + bx, p1[1] + by)
    xs = [p[0] for p in (p0, p1, p2, p3)]
    ys = [p[1] for p in (p0, p1, p2, p3)]
    bx0, by0 = math.floor(min(xs)), math.floor(min(ys))
    w, h = math.ceil(max(xs)) - bx0 + 1, math.ceil(max(ys)) - by0 + 1
    u0, v0, u1, v1 = uv
    # 画布 (X, Y) → (s, t) → 贴图 (U, V)
    ia, ib, ic, idd = by / det, -bx / det, -ay / det, ax / det
    ox, oy = bx0 - p0[0], by0 - p0[1]
    du, dv = u1 - u0, v1 - v0
    a = ia * du
    b = ib * du
    c = u0 + (ia * ox + ib * oy) * du
    d = ic * dv
    e = idd * dv
    f = v0 + (ic * ox + idd * oy) * dv
    patch = tex.transform((w, h), Image.AFFINE, (a, b, c, d, e, f), resample=Image.NEAREST)
    r, g, bb, al = patch.split()
    r, g, bb = [ch.point(lambda v: v * shade) for ch in (r, g, bb)]
    patch = Image.merge("RGBA", (r, g, bb, al))
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).polygon([(p[0] - bx0, p[1] - by0) for p in (p0, p1, p3, p2)], fill=255)
    al = Image.composite(patch.split()[3], Image.new("L", (w, h), 0), mask)
    patch.putalpha(al)
    canvas.alpha_composite(patch, (bx0, by0))


def render(canvas, origin, elements, offset=(0, 0, 0)):
    els = []
    for e in elements:
        e2 = dict(e, uv=dict(e["uv"]))
        e2["uv"]["local"] = face_quads(e)
        e2["from"] = [e["from"][k] + offset[k] for k in range(3)]
        e2["to"] = [e["to"][k] + offset[k] for k in range(3)]
        els.append(e2)
    render_scene(canvas, origin, els)


def render_scene(canvas, origin, elements):
    faces = []
    for e in elements:
        quads = face_quads(e)
        for name in ("up", "north", "east"):
            tex = e["uv"].get("tex_override", {}).get(name, e["tex"])
            uv = (0, 0, 16, 16) if e["uv"].get("full") else e["uv"]["local"][name][3]
            c = quads[name][:3]
            p = [sum(q[i] for q in (c[1], c[2])) / 2 for i in range(3)]  # 面中心
            faces.append((p[0] - p[2] + p[1], tex, c, uv, SHADE[name]))
    faces.sort(key=lambda f: f[0])
    for _, tex, c, uv, sh in faces:
        draw_face(canvas, origin, tex, c, uv, sh)



def load_model(ref):
    ns, path = ref.split(":")
    with open(os.path.join(ASSETS, "models", path + ".json"), encoding="utf-8") as f:
        return json.load(f)


VANILLA = os.path.join(ROOT, "mi-neoforge", "build", "moddev", "artifacts",
                       "neoforge-21.1.268-client-extra-aka-minecraft-resources.jar")


def texture(ref, cache={}):
    if ref not in cache and ref.startswith("minecraft:"):
        import io
        import zipfile
        try:
            with zipfile.ZipFile(VANILLA) as z:
                data = z.read("assets/minecraft/textures/" + ref.split(":")[1] + ".png")
            cache[ref] = Image.open(io.BytesIO(data)).convert("RGBA")
        except (OSError, KeyError):
            cache[ref] = Image.new("RGBA", (16, 16), (125, 125, 125, 255))  # 没有原版资源时用灰色代替
    if ref not in cache:
        path = ref.split(":")[1]
        p = os.path.join(ASSETS, "textures", path + ".png")
        cache[ref] = Image.open(p).convert("RGBA") if os.path.exists(p) else Image.new("RGBA", (16, 16), (255, 0, 255, 255))
    return cache[ref]


def resolve(tmap, key):
    seen = 0
    while key.startswith("#") and seen < 8:
        key = tmap.get(key[1:], "mi:block/missing")
        seen += 1
    return key


def elements_of(item_name):
    if not os.path.exists(os.path.join(ASSETS, "models", "item", item_name + ".json")):
        return None
    m = load_model("mi:item/" + item_name)
    parent = m.get("parent", "")
    if not parent.startswith("mi:block/"):
        return None
    b = load_model(parent)
    tmap = b.get("textures", {})
    out = []
    for e in b.get("elements", []):
        (x1, y1, z1), (x2, y2, z2) = e["from"], e["to"]
        default = {"up": (x1, z1, x2, z2), "north": (16 - x2, 16 - y2, 16 - x1, 16 - y1),
                   "east": (16 - z2, 16 - y2, 16 - z1, 16 - y1)}
        over, local = {}, {}
        for f in ("up", "north", "east"):
            face = e["faces"].get(f)
            if face is None:
                over[f] = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
                local[f] = (None, None, None, (0, 0, 16, 16))
                continue
            over[f] = texture(resolve(tmap, face["texture"]))
            local[f] = (None, None, None, tuple(face.get("uv", default[f])))
        out.append({"from": e["from"], "to": e["to"], "tex": None, "uv": {"tex_override": over, "local": local}})
    return out


def font(size):
    for f in ("C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/simhei.ttf",
              "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc", "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"):
        if os.path.exists(f):
            return ImageFont.truetype(f, size)
    return ImageFont.load_default()


def main(out):
    lang = {}
    lp = os.path.join(ASSETS, "lang", "zh_cn.json")
    if os.path.exists(lp):
        with open(lp, encoding="utf-8") as f:
            lang = json.load(f)
    names = sorted(fn[:-5] for fn in os.listdir(os.path.join(ASSETS, "blockstates")))
    blocks = [(n, elements_of(n)) for n in names]
    blocks = [(n, e) for n, e in blocks if e]
    cols, cw, ch = 10, 200, 230
    rows = (len(blocks) + cols - 1) // cols
    sheet = Image.new("RGBA", (cols * cw, 70 + rows * ch), (30, 33, 38, 255))
    dr = ImageDraw.Draw(sheet)
    dr.text((20, 16), f"《现代工业》全部方块外观（{len(blocks)} 个）", font=font(28), fill=(235, 238, 242))
    for i, (n, els) in enumerate(blocks):
        cx, cy = (i % cols) * cw, 70 + (i // cols) * ch
        dr.rounded_rectangle([cx + 6, cy + 4, cx + cw - 6, cy + ch - 6], 8, fill=(42, 46, 52))
        render_scene(sheet, (round(cx + cw / 2 + 16 * K), cy + 140), els)
        label = lang.get("block.mi." + n, n)
        wdt = dr.textlength(label, font=font(16))
        dr.text((cx + (cw - wdt) / 2, cy + ch - 36), label, font=font(16), fill=(225, 228, 232))
    sheet.save(out)
    print("ok", out, len(blocks))


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "build", "blocks.png"))
