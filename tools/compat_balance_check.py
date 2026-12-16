"""平衡包覆盖配方 ID 存在性检查（规划 v2 阶段 3 / §5 风险应对）。

检查 mi-neoforge/src/main/resources/compat/<mod>_balanced/ 下的每一条配方覆盖：
1. JSON 语法合法；
2. 带有针对该模组的 neoforge:mod_loaded 条件（卸掉对方模组不报错）；
3. 对应的配方路径在 Gradle 缓存里已钉版本的对方模组 jar 中真实存在（防止上游改配方 ID 导致平衡覆盖静默失效）。

用法：
  python3 tools/compat_balance_check.py
"""
import glob
import json
import os
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
GRADLE = os.path.expanduser("~/.gradle/caches")
COMPAT_DIR = os.path.join(ROOT, "mi-neoforge", "src", "main", "resources", "compat")


def read_props():
    props = {}
    with open(os.path.join(ROOT, "gradle.properties"), encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            k, v = line.split("=", 1)
            props[k.strip()] = v.strip()
    return props


def find_mod_jar(mod, props):
    mc = props["minecraft_version"]
    patterns = {
        "create": f"modules-2/files-2.1/com.simibubi.create/create-{mc}/{props['create_version']}/*/create-{mc}-*.jar",
        "mekanism": f"modules-2/files-2.1/mekanism/Mekanism/{props['mekanism_version']}/*/Mekanism-*.jar",
        "immersiveengineering": f"modules-2/files-2.1/blusunrize.immersiveengineering/ImmersiveEngineering/{props['ie_version']}/*/ImmersiveEngineering-*.jar",
        "ae2": f"modules-2/files-2.1/maven.modrinth/ae2/{props['ae2_version']}/*/ae2-*.jar",
    }
    if mod not in patterns:
        sys.exit(f"未知平衡包模组：{mod}（请在 tools/compat_balance_check.py 补充 jar 查找规则）")
    hits = sorted(p for p in glob.glob(os.path.join(GRADLE, patterns[mod]))
                  if "-sources" not in p and "-javadoc" not in p and "-api" not in p)
    if not hits:
        sys.exit(f"找不到 {mod} 的 jar（预期 {patterns[mod]}）；请先运行 ./gradlew :mi-neoforge:compileJava -Pwith_compat")
    return hits[-1]


def has_mod_loaded_condition(data, mod):
    if not isinstance(data, dict):
        return False
    for cond in data.get("neoforge:conditions", []):
        if isinstance(cond, dict) and cond.get("type") == "neoforge:mod_loaded" and cond.get("modid") == mod:
            return True
    return False


def main():
    props = read_props()
    packs = sorted(d for d in os.listdir(COMPAT_DIR) if d.endswith("_balanced") and os.path.isdir(os.path.join(COMPAT_DIR, d)))
    if not packs:
        sys.exit("未找到任何 *_balanced 平衡包目录")

    errors = []
    total_checked = 0
    for pack in packs:
        mod = pack[:-len("_balanced")]
        pack_dir = os.path.join(COMPAT_DIR, pack)
        data_dir = os.path.join(pack_dir, "data")
        if not os.path.isdir(data_dir):
            errors.append(f"{pack}: 缺少 data/ 目录（空平衡包不应保留）")
            continue

        jar_path = find_mod_jar(mod, props)
        with zipfile.ZipFile(jar_path) as zf:
            jar_entries = set(zf.namelist())

        mod_checked = 0
        for dirpath, _, filenames in os.walk(data_dir):
            for fname in sorted(filenames):
                if not fname.endswith(".json"):
                    continue
                full = os.path.join(dirpath, fname)
                rel = os.path.relpath(full, pack_dir).replace(os.sep, "/")
                mod_checked += 1
                total_checked += 1
                try:
                    with open(full, encoding="utf-8") as f:
                        obj = json.load(f)
                except ValueError as exc:
                    errors.append(f"{pack}/{rel}: JSON 解析失败：{exc}")
                    continue
                if not has_mod_loaded_condition(obj, mod):
                    errors.append(f"{pack}/{rel}: 缺少 neoforge:mod_loaded({mod}) 条件")
                # 1.21.1 配方目录可能是 recipe/ 或 recipes/
                alt_rel = rel.replace("/recipe/", "/recipes/", 1) if "/recipe/" in rel else rel.replace("/recipes/", "/recipe/", 1)
                if rel not in jar_entries and alt_rel not in jar_entries:
                    errors.append(f"{pack}/{rel}: 目标配方 ID 不存在于上游 jar ({os.path.basename(jar_path)})")

        if mod_checked == 0:
            errors.append(f"{pack}: data/ 下没有发现任何 JSON 覆盖文件")
        else:
            print(f"[OK] {pack}: 校验 {mod_checked} 条覆盖，全部匹配上游 {os.path.basename(jar_path)}")

    if errors:
        print(f"平衡包覆盖校验失败（{len(errors)} 项错误）：", file=sys.stderr)
        for err in errors[:50]:
            print(f"  - {err}", file=sys.stderr)
        return 1
    print(f"平衡包覆盖校验通过：共 {len(packs)} 个平衡包、{total_checked} 条覆盖全部存在且带 mod_loaded 条件")
    return 0


if __name__ == "__main__":
    sys.exit(main())
