"""手绘物品贴图：每个物品一张 16×16 字符网格（见 tools/art_hand.py 的 draw）。

约定：数字 0–4 是该物品材质的明暗阶（0 描边最暗、4 高光，光从左上来），字母是点缀色。
每个子模块导出 ITEMS = {物品名: (网格, 调色板)}。
"""

import glob
import importlib
import os

MODULES = ("parts", "minerals", "processed", "powders", "plc")


def all_items():
    items = {}
    for m in MODULES:
        items.update(importlib.import_module(f"art_items.{m}").ITEMS)
    return items


def apply(root):
    """把手绘贴图写到各物品现有贴图的位置（物品贴图分散在几个模块里）。返回写了几张。"""
    import art_hand
    n = 0
    for name, (grid, pal) in all_items().items():
        hits = glob.glob(os.path.join(root, "*", "src", "main", "resources", "assets", "mi", "textures", "item", name + ".png"))
        if len(hits) != 1:
            raise SystemExit(f"手绘物品 {name}：找不到唯一的现有贴图（{hits}）")
        art_hand.draw(grid, pal).save(hits[0], optimize=True)
        n += 1
    return n


if __name__ == "__main__":
    import sys
    sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    print(f"手绘物品贴图 {apply(os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))} 张")
