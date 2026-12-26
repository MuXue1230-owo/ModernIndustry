"""方块 / 物品模型静态检查：游戏加载模型时会拒绝的写法，在 CI 里先报出来（否则只在日志里报错，方块变成紫黑格）。

- 元素坐标在 -16..32 之内；元素旋转角只能是 0、±22.5、±45。
- 模型引用的 mi:block/ 贴图都存在；方块状态引用的 mi: 模型都存在。
- 随模组发布的物品和方块贴图按 16×16 像素绘制，动画按帧检查。
- 动画渲染器（KineticRenderers.java）用到的部件模型都存在。
- 定位音效的注册、单声道 Vorbis 资源和双语字幕完整。
"""
import glob
import json
import os
import re
import struct
import sys
from pathlib import Path

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi")


def check_sprite(path):
    """Check MI's own atlas sources only. Resource packs and GUI sheets have their own scale."""
    with path.open("rb") as stream:
        header = stream.read(24)
    if len(header) != 24 or header[:16] != b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR":
        return "PNG 文件头损坏"
    width, height = struct.unpack(">II", header[16:])
    meta = path.with_suffix(".png.mcmeta")
    animation = None
    if meta.is_file():
        try:
            animation = json.loads(meta.read_text(encoding="utf-8")).get("animation")
        except (ValueError, AttributeError):
            return "无法解析贴图元数据"
    if animation is None:
        if (width, height) != (16, 16):
            return f"静态贴图应为 16×16，实际 {width}×{height}"
    elif not isinstance(animation, dict):
        return "动画配置应为对象"
    else:
        if "width" in animation or "height" in animation:
            frame = (animation.get("width", width), animation.get("height", height))
        else:
            frame = (min(width, height),) * 2
        if frame != (16, 16) or not width or not height or width % 16 or height % 16:
            return f"动画应由完整的 16×16 帧构成，实际 {width}×{height}，单帧 {frame}"


def main():
    from sfx import check_events
    sounds, problems = check_events(ROOT)
    sprites = 0
    for root in Path(ROOT).glob("mi-*/src/main/resources/assets/mi/textures"):
        for group in ("item", "block"):
            for path in (root / group).rglob("*.png"):
                sprites += 1
                error = check_sprite(path)
                if error:
                    problems.append(f"{path.relative_to(ROOT)}：{error}")
    models = {}
    for path in glob.glob(os.path.join(ASSETS, "models", "**", "*.json"), recursive=True):
        rel = os.path.relpath(path, os.path.join(ASSETS, "models")).replace(os.sep, "/")[:-5]
        with open(path, encoding="utf-8") as f:
            models[rel] = json.load(f)
    textures = {os.path.relpath(p, os.path.join(ASSETS, "textures")).replace(os.sep, "/")[:-4]
                for p in glob.glob(os.path.join(ASSETS, "textures", "**", "*.png"), recursive=True)}
    for name, m in models.items():
        for i, e in enumerate(m.get("elements", [])):
            for v in e["from"] + e["to"]:
                if v < -16 or v > 32:
                    problems.append(f"{name} 元素 {i}：坐标 {v} 超出 -16..32")
                    break
            r = e.get("rotation")
            if r and r.get("angle") not in (0, 22.5, -22.5, 45, -45):
                problems.append(f"{name} 元素 {i}：旋转角 {r.get('angle')} 不合法")
        for k, v in m.get("textures", {}).items():
            if isinstance(v, str) and v.startswith("mi:") and v[3:] not in textures:
                problems.append(f"{name}：贴图 {k} = {v} 不存在")
        parent = m.get("parent", "")
        if parent.startswith("mi:") and parent[3:] not in models:
            problems.append(f"{name}：父模型 {parent} 不存在")
    for path in glob.glob(os.path.join(ASSETS, "blockstates", "*.json")):
        with open(path, encoding="utf-8") as f:
            text = f.read()
        for ref in set(re.findall(r'"model"\s*:\s*"mi:([^"]+)"', text)):
            if ref not in models:
                problems.append(f"方块状态 {os.path.basename(path)}：模型 mi:{ref} 不存在")
    kr = os.path.join(ROOT, "mi-neoforge", "src", "main", "java", "io", "github", "muxue1230", "mi", "neoforge", "client",
                      "KineticRenderers.java")
    if os.path.exists(kr):
        with open(kr, encoding="utf-8") as f:
            src = f.read()
        for ref in set(re.findall(r'(?:model|spin[XYZ])\("([a-z0-9_]+)"', src)):
            if "block/" + ref not in models:
                problems.append(f"KineticRenderers：部件模型 block/{ref} 不存在")
    for p in problems:
        print("✗", p)
    print(f"模型检查：{len(models)} 个模型，{sprites} 张贴图，{sounds} 个音效，{len(problems)} 个问题")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
