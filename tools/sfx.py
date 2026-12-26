"""核对游戏音效、注册表与本地化字幕。只读检查，不覆盖声音资源。"""

import json
import re
import sys
from pathlib import Path


def check_events(root):
    """Validate shipped, positional MI events without an external codec or audio device."""
    root = Path(root)
    assets = root / "mi-machines/src/main/resources/assets/mi"
    registry = root / "mi-core/src/main/java/io/github/muxue1230/mi/core/registry/MiSounds.java"
    source = registry.read_text("utf-8")
    ids = re.findall(r'= register\("([a-z0-9_.]+)"\);', source)
    cycles = re.findall(r'= cycle\("([a-z0-9_.]+)", \d+\);', source)
    positional = {key + suffix for key in cycles for suffix in ("", "_start", "_stop")}
    ids.extend(key + suffix for key in cycles for suffix in ("", "_start", "_stop"))
    events = json.loads((assets / "sounds.json").read_text("utf-8"))
    captions = {lang: json.loads((assets / "lang" / f"{lang}.json").read_text("utf-8"))
                for lang in ("zh_cn", "en_us")}
    errors = []
    if not ids or len(set(ids)) != len(ids):
        errors.append("MiSounds 缺少注册项或存在重名")
    for key in sorted(set(ids) ^ events.keys()):
        errors.append(f"{key} 与 MiSounds 的注册不一致")
    referenced = set()
    for key, event in events.items():
        sub = event.get("subtitle", "")
        for lang, entries in captions.items():
            if not entries.get(sub, "").strip():
                errors.append(f"{key} 缺少 {lang} 字幕")
        samples = event.get("sounds", [])
        if not samples:
            errors.append(f"{key} 没有音频")
        if key in positional and len(samples) != 1:
            errors.append(f"{key} 需要独立的单段声音")
        for entry in samples:
            if key in positional and (not isinstance(entry, dict) or entry.get("stream", False)
                                      or not entry.get("preload") or entry.get("name") != "mi:" + key.replace(".", "/")):
                errors.append(f"{key} 需要独立预载的非流式文件")
            name = entry if isinstance(entry, str) else entry["name"]
            if not re.fullmatch(r"mi:[a-z0-9_/]+", name):
                errors.append(f"{key} 无效声音路径 {name}")
                continue
            path = assets / "sounds" / (name[3:] + ".ogg")
            referenced.add(path)
            if not path.is_file():
                errors.append(f"{key} 缺少 {name}.ogg")
                continue
            with path.open("rb") as stream:
                header = stream.read(512)
            # First Ogg page, variable segment table, Vorbis identification header.
            start = 27 + header[26] if len(header) >= 27 else 0
            if (header[:5] != b"OggS\x00" or header[start:start + 7] != b"\x01vorbis"
                    or header[start + 11:start + 12] != b"\x01"):
                errors.append(f"{key} 需要单声道 Vorbis 音频")
    for unused in sorted(set((assets / "sounds").rglob("*.ogg")) - referenced):
        errors.append(f"未引用声音 {unused.relative_to(assets)}")
    return len(events), errors


if __name__ == "__main__":
    root = Path(__file__).resolve().parents[1]
    count, issues = check_events(root)
    for issue in issues:
        print(issue)
    print(f"MI sound events: {count}, problems: {len(issues)}")
    sys.exit(bool(issues))
