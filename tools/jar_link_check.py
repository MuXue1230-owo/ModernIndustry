"""发布 jar 的类引用检查（issue #4）。

读 jar 里每个 .class 的常量池，找出所有指向本模组包（io/github/muxue1230/mi/）的类引用，
包括类常量和方法/字段描述符里出现的类型；只要有一个引用的类不在 jar 里，就报错退出。
开发环境跑的是 classes 目录，被 jar 任务排除的类（例如 gametest 包）在那里照样存在，
只有检查打出来的 jar 才能发现这种「生产环境一加载就 NoClassDefFoundError」的问题。

用法：python tools/jar_link_check.py mi-neoforge/build/libs/industrial-continuum-neoforge-<版本>.jar
"""
import re
import struct
import sys
import zipfile

PREFIX = "io/github/muxue1230/mi/"
DESC_TYPE = re.compile(r"L([^;<>]+);")


def constant_pool(data):
    """返回 (类名列表, 所有 UTF8 字符串列表)。"""
    if data[:4] != b"\xca\xfe\xba\xbe":
        raise ValueError("不是 class 文件")
    count = struct.unpack(">H", data[8:10])[0]
    utf8 = {}
    class_idx = []
    desc_idx = []
    i, pos = 1, 10
    while i < count:
        tag = data[pos]
        if tag == 1:  # Utf8
            n = struct.unpack(">H", data[pos + 1:pos + 3])[0]
            utf8[i] = data[pos + 3:pos + 3 + n].decode("utf-8", "replace")
            pos += 3 + n
        elif tag == 7:  # Class
            class_idx.append(struct.unpack(">H", data[pos + 1:pos + 3])[0])
            pos += 3
        elif tag == 16:  # MethodType
            desc_idx.append(struct.unpack(">H", data[pos + 1:pos + 3])[0])
            pos += 3
        elif tag == 12:  # NameAndType
            desc_idx.append(struct.unpack(">H", data[pos + 3:pos + 5])[0])
            pos += 5
        elif tag in (8, 19, 20):  # String, Module, Package
            pos += 3
        elif tag in (3, 4, 9, 10, 11, 17, 18):  # Integer, Float, *ref, Dynamic, InvokeDynamic
            pos += 5
        elif tag == 15:  # MethodHandle
            pos += 4
        elif tag in (5, 6):  # Long, Double：占两个槽
            pos += 9
            i += 1
        else:
            raise ValueError(f"未知常量池标签 {tag}")
        i += 1
    refs = set()
    for k in class_idx:
        name = utf8.get(k, "")
        if name.startswith("["):
            refs.update(DESC_TYPE.findall(name))
        else:
            refs.add(name)
    for k in desc_idx:
        refs.update(DESC_TYPE.findall(utf8.get(k, "")))
    return refs


FORBIDDEN_PREFIXES = (
    PREFIX + "neoforge/client/DevGuiCheck",
    PREFIX + "neoforge/gametest/",
    PREFIX + "plc/cli/",
    "com/simibubi/create/",
    "mekanism/",
    "blusunrize/",
    "appeng/",
    "dev/emi/",
    "dev/latvian/",
    "com/refinedmods/",
    "mezz/jei/",
    "snownee/jade/",
    "net/createmod/ponder/",
)


def main(path):
    with zipfile.ZipFile(path) as jar:
        classes = {n[:-6] for n in jar.namelist() if n.endswith(".class")}
        leaked = sorted(c for c in classes if c.startswith(FORBIDDEN_PREFIXES))
        if leaked:
            print(f"{path}：发布 jar 误打入了 {len(leaked)} 个开发工具或第三方模组类：")
            for c in leaked[:20]:
                print(f"  {c}")
            return 1
        missing = {}
        for name in sorted(classes):
            if not name.startswith(PREFIX):
                continue
            for ref in constant_pool(jar.read(name + ".class")):
                if ref.startswith(PREFIX) and ref not in classes:
                    missing.setdefault(ref, []).append(name)
    own = sum(1 for c in classes if c.startswith(PREFIX))
    if missing:
        print(f"{path}：{len(missing)} 个被引用的类不在 jar 里（生产环境会 NoClassDefFoundError）：")
        for ref, users in sorted(missing.items()):
            print(f"  {ref}  ← {', '.join(users[:5])}{' …' if len(users) > 5 else ''}")
        return 1
    print(f"{path}：{own} 个类，模组内引用全部能在 jar 里找到，且无开发工具或第三方模组类泄漏")
    return 0


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    sys.exit(max(main(p) for p in sys.argv[1:]))
