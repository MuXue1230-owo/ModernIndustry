"""方块 / 物品模型静态检查：游戏加载模型时会拒绝的写法，在 CI 里先报出来（否则只在日志里报错，方块变成紫黑格）。

- 元素坐标在 -16..32 之内；元素旋转角只能是 0、±22.5、±45。
- 模型引用的 mi:block/ 贴图都存在；方块状态引用的 mi: 模型都存在。
- 动画渲染器（KineticRenderers.java）用到的部件模型都存在。
"""
import glob
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "mi-machines", "src", "main", "resources", "assets", "mi")


def main():
    problems = []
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
    print(f"模型检查：{len(models)} 个模型，{len(problems)} 个问题")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
