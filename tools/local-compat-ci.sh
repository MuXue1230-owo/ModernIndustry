#!/usr/bin/env bash
# 本地兼容 CI 脚本（规划 v2 阶段 0 / G1 / G13）
#
# 用法：
#   bash tools/local-compat-ci.sh                 # 运行全套（单测 + 矩阵 GameTest + 套利检查 + 打包 + 双组开服冒烟）
#   bash tools/local-compat-ci.sh --only unit     # 只跑单测与静态/套利检查
#   bash tools/local-compat-ci.sh --only matrix   # 只跑兼容 GameTest 矩阵
#   bash tools/local-compat-ci.sh --only smoke    # 只跑打包与开服冒烟（含四模组组合）
#   bash tools/local-compat-ci.sh --with-fe         # 额外跑阶段 4 FE 验证组
#   bash tools/local-compat-ci.sh --with-rs         # 额外跑阶段 4 Refined Storage 组
#   bash tools/local-compat-ci.sh --with-oil        # 额外跑石油/天然气衍生模组兼容组（IP/CDG/TFMG/PNC/CLF）
#   bash tools/local-compat-ci.sh --with-protection # 额外跑非油气第一批（Carry On/BG2/ATO/FTB Materials）
#   bash tools/local-compat-ci.sh --with-tech       # 额外跑非油气第二批（Create: Metallurgy/Ender IO/IF/Oritech）
#   bash tools/local-compat-ci.sh --with-logistics  # 额外跑非油气第三批物流与高容存储 C3 组
#   bash tools/local-compat-ci.sh --with-nuclear    # 额外跑非油气第三批核电与蒸汽发电 C3 组
#   bash tools/local-compat-ci.sh --all-extended    # 跑全部扩展兼容组

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

ONLY=""
COMBO=""
WITH_FE=0
WITH_RS=0
WITH_OIL=0
WITH_PROTECTION=0
WITH_TECH=0
WITH_LOGISTICS=0
WITH_NUCLEAR=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --only) ONLY="${2:-}"; shift 2 ;;
    --combo) COMBO="${2:-}"; shift 2 ;;
    --with-fe) WITH_FE=1; shift ;;
    --with-rs) WITH_RS=1; shift ;;
    --with-oil) WITH_OIL=1; shift ;;
    --with-protection) WITH_PROTECTION=1; shift ;;
    --with-tech) WITH_TECH=1; shift ;;
    --with-logistics) WITH_LOGISTICS=1; shift ;;
    --with-nuclear) WITH_NUCLEAR=1; shift ;;
    --all-extended)
      WITH_FE=1; WITH_RS=1; WITH_OIL=1
      WITH_PROTECTION=1; WITH_TECH=1; WITH_LOGISTICS=1; WITH_NUCLEAR=1
      shift ;;
    -h|--help) sed -n '2,18p' "$0"; exit 0 ;;
    *) echo "未知参数: $1" >&2; exit 2 ;;
  esac
done

LOG_DIR="$ROOT/build/local-ci/logs"
mkdir -p "$LOG_DIR"

# 选择安装了 numpy/scipy 的 python3
pick_python() {
  for py in python3 /usr/bin/python3; do
    if command -v "$py" >/dev/null 2>&1 && "$py" -c "import numpy, scipy" >/dev/null 2>&1; then
      echo "$py"
      return 0
    fi
  done
  echo "python3"
}
PY="$(pick_python)"

prop() {
  grep -E "^${1}=" "$ROOT/gradle.properties" | head -n1 | cut -d= -f2-
}

find_cached_jar() {
  local pattern="$1"
  local found
  found=$(find "$HOME/.gradle/caches/modules-2/files-2.1" -type f -name "$pattern" ! -name "*-sources.jar" ! -name "*-javadoc.jar" ! -name "*-api.jar" 2>/dev/null | head -n1 || true)
  if [[ -z "$found" ]]; then
    echo "找不到 Gradle 缓存中的 jar：$pattern（请先运行一次带对应 -Pwith_* 的 gradle 任务）" >&2
    return 1
  fi
  echo "$found"
}

run_gametest_combo() {
  local name="$1"
  local min_runs="$2"
  shift 2
  local log="$LOG_DIR/gametest-${name}.log"
  echo "=== [GameTest] 组合: ${name} (args: $*) ==="
  rm -rf "$ROOT/mi-neoforge/run/world"
  set +e
  ./gradlew :mi-neoforge:runGameTestServer --no-daemon --console=plain "$@" 2>&1 | tee "$log"
  local rc=${PIPESTATUS[0]}
  set -e
  if [[ $rc -ne 0 ]]; then
    echo "ERROR: 组合 ${name} 退出码 ${rc}，详见 ${log}" >&2
    return 1
  fi
  if ! grep -Eq "All [0-9]+ required tests passed" "$log"; then
    echo "ERROR: 组合 ${name} 未见 'All N required tests passed'，详见 ${log}" >&2
    return 1
  fi
  local ran skipped
  ran=$(grep -c '\[MI-COMPAT-RUN\]' "$log" || true)
  skipped=$(grep -c '\[MI-COMPAT-SKIP\]' "$log" || true)
  echo "--- 组合 ${name}: 兼容测试实际执行 ${ran} 项，明确跳过 ${skipped} 项（下限 ${min_runs}）---"
  if [[ "$ran" -lt "$min_runs" ]]; then
    echo "ERROR: 组合 ${name} 兼容测试执行数 ${ran} < 期望下限 ${min_runs}" >&2
    return 1
  fi
}

run_unit_and_checks() {
  echo "=== [1/4] 单元测试（逐模块运行，规避 Gradle 9.2.1 多模块测试退出卡死） ==="
  for mod in mi-plc mi-core mi-material mi-multiblock mi-process mi-energy mi-logistics mi-machines mi-neoforge; do
    ./gradlew ":${mod}:test" --no-daemon --console=plain
  done

  echo "=== [2/4] 套利检测（全 4 模组 balanced + 各单模组 native） ==="
  if "$PY" -c "import numpy, scipy" >/dev/null 2>&1; then
    PYTHONIOENCODING=utf-8 "$PY" tools/arbitrage_check.py --mods create mekanism immersiveengineering ae2 --tier balanced
    for m in create mekanism immersiveengineering ae2; do
      PYTHONIOENCODING=utf-8 "$PY" tools/arbitrage_check.py --mods "$m" --tier native
    done
    # 若已缓存第二批非油气科技模组 jar，一并纳入套利检测
    if find "$HOME/.gradle/caches/modules-2/files-2.1/maven.modrinth/create-metallurgy" -name "*.jar" 2>/dev/null | grep -q . \
       && find "$HOME/.gradle/caches/modules-2/files-2.1/maven.modrinth/enderio" -name "*.jar" 2>/dev/null | grep -q . \
       && find "$HOME/.gradle/caches/modules-2/files-2.1/maven.modrinth/industrial-foregoing" -name "*.jar" 2>/dev/null | grep -q . \
       && find "$HOME/.gradle/caches/modules-2/files-2.1/maven.modrinth/oritech" -name "*.jar" 2>/dev/null | grep -q .; then
      echo "=== [2a/4] 套利检测（非油气第二批：Create + CM + Ender IO + IF + Oritech） ==="
      PYTHONIOENCODING=utf-8 "$PY" tools/arbitrage_check.py --mods create createmetallurgy enderio industrialforegoing oritech --tier balanced
    fi
  else
    echo "WARN: 未找到带 numpy+scipy 的 python3，跳过套利检测" >&2
    return 1
  fi

  if [[ -f tools/compat_balance_check.py ]]; then
    echo "=== [2b/4] 平衡包覆盖 ID 存在性检查 ==="
    PYTHONIOENCODING=utf-8 "$PY" tools/compat_balance_check.py
  fi
}

run_matrix() {
  echo "=== [3/4] GameTest 兼容矩阵 ==="
  if [[ -n "$COMBO" ]]; then
    case "$COMBO" in
      mi-only) run_gametest_combo "mi-only" 0 ;;
      create) run_gametest_combo "create" 7 -Pwith_create ;;
      mekanism) run_gametest_combo "mekanism" 4 -Pwith_mekanism ;;
      ie) run_gametest_combo "ie" 2 -Pwith_ie ;;
      ae2) run_gametest_combo "ae2" 2 -Pwith_ae2 ;;
      all-compat) run_gametest_combo "all-compat" 15 -Pwith_compat ;;
      rs) run_gametest_combo "rs" 1 -Pwith_rs ;;
      fe-compat) run_gametest_combo "fe-compat" 12 -Pwith_fe_compat ;;
      oil-compat) run_gametest_combo "oil-compat" 13 -Pwith_oil_compat ;;
      protection-compat) run_gametest_combo "protection-compat" 4 -Pwith_protection_compat ;;
      tech-compat) run_gametest_combo "tech-compat" 11 -Pwith_tech_compat ;;
      logistics-compat) run_gametest_combo "logistics-compat" 9 -Pwith_logistics_compat ;;
      nuclear-compat) run_gametest_combo "nuclear-compat" 7 -Pwith_nuclear_compat ;;
      *) echo "未知组合: $COMBO" >&2; return 2 ;;
    esac
    return 0
  fi
  run_gametest_combo "mi-only" 0
  run_gametest_combo "create" 7 -Pwith_create
  run_gametest_combo "mekanism" 4 -Pwith_mekanism
  run_gametest_combo "ie" 2 -Pwith_ie
  run_gametest_combo "ae2" 2 -Pwith_ae2
  run_gametest_combo "all-compat" 15 -Pwith_compat
  if [[ "$WITH_RS" -eq 1 ]]; then
    run_gametest_combo "rs" 1 -Pwith_rs
  fi
  if [[ "$WITH_FE" -eq 1 ]]; then
    run_gametest_combo "fe-compat" 12 -Pwith_fe_compat
  fi
  if [[ "$WITH_OIL" -eq 1 ]]; then
    run_gametest_combo "oil-compat" 13 -Pwith_oil_compat
  fi
  if [[ "$WITH_PROTECTION" -eq 1 ]]; then
    run_gametest_combo "protection-compat" 4 -Pwith_protection_compat
  fi
  if [[ "$WITH_TECH" -eq 1 ]]; then
    run_gametest_combo "tech-compat" 11 -Pwith_tech_compat
  fi
  if [[ "$WITH_LOGISTICS" -eq 1 ]]; then
    run_gametest_combo "logistics-compat" 9 -Pwith_logistics_compat
  fi
  if [[ "$WITH_NUCLEAR" -eq 1 ]]; then
    run_gametest_combo "nuclear-compat" 7 -Pwith_nuclear_compat
  fi
}

run_smoke_instance() {
  local label="$1"
  shift
  local base="$ROOT/build/local-ci/server-base"
  local work="$ROOT/build/local-ci/smoke-${label}"
  local neo
  neo="$(prop neo_version)"

  if [[ ! -f "$base/run.sh" ]]; then
    mkdir -p "$base"
    echo "=== 安装 NeoForge ${neo} 专用服基线 ==="
    for i in 1 2 3; do
      curl -fsSL -o "$base/installer.jar" "https://maven.neoforged.net/releases/net/neoforged/neoforge/${neo}/neoforge-${neo}-installer.jar" && break
      sleep $((i * 5))
    done
    (cd "$base" && java -jar installer.jar --installServer > installer.log 2>&1) || {
      tail -50 "$base/installer.log" >&2
      return 1
    }
  fi

  rm -rf "$work"
  mkdir -p "$work/mods"
  cp -a "$base/libraries" "$base/run.sh" "$base/user_jvm_args.txt" "$work/"
  [[ -f "$base/run.bat" ]] && cp -a "$base/run.bat" "$work/"
  echo 'eula=true' > "$work/eula.txt"
  printf 'online-mode=false\nlevel-type=minecraft\\:flat\ngenerate-structures=false\nspawn-protection=0\n' > "$work/server.properties"

  for jar in "$@"; do
    cp "$jar" "$work/mods/"
  done
  echo "=== [Smoke: ${label}] mods 目录 ==="
  ls -lh "$work/mods"

  (
    cd "$work"
    rm -f console
    mkfifo console
    exec 3<>console
    ./run.sh nogui <&3 > server.log 2>&1 &
    local pid=$!
    for _ in $(seq 1 360); do
      if grep -q 'Done (' server.log; then break; fi
      if ! kill -0 "$pid" 2>/dev/null; then break; fi
      sleep 1
    done
    if grep -q 'Done (' server.log; then
      echo 'setblock 0 100 0 mi:machine_casing' >&3
      for _ in $(seq 1 20); do
        grep -qE 'Changed the block|Could not set the block|Unknown block' server.log && break
        sleep 1
      done
      if [[ "$label" == "with-compat" ]]; then
        echo 'setblock 1 100 0 mi:power_coupler' >&3
        for _ in $(seq 1 20); do
          [[ $(grep -c 'Changed the block' server.log || true) -ge 2 ]] && break
          sleep 1
        done
      fi
      echo stop >&3
      for _ in $(seq 1 60); do
        kill -0 "$pid" 2>/dev/null || break
        sleep 1
      done
      kill "$pid" 2>/dev/null || true
    else
      kill "$pid" 2>/dev/null || true
    fi
    exec 3>&-
  )

  cp "$work/server.log" "$LOG_DIR/smoke-${label}.log"
  if grep -vE '\[mixin/\]: Error loading class: org/jetbrains/annotations/' "$work/server.log" \
       | grep -nE 'NoClassDefFoundError|ClassNotFoundException|Failed to create mod instance|Mod loading has failed|Exception in server tick loop'; then
    echo "ERROR: [Smoke: ${label}] 启动日志包含致命错误" >&2
    tail -80 "$work/server.log" >&2
    return 1
  fi
  grep -q 'Done (' "$work/server.log" || {
    echo "ERROR: [Smoke: ${label}] 服务器未启动到 Done" >&2
    tail -80 "$work/server.log" >&2
    return 1
  }
  grep -q 'Changed the block' "$work/server.log" || {
    echo "ERROR: [Smoke: ${label}] 未能成功放置 MI 方块" >&2
    tail -40 "$work/server.log" >&2
    return 1
  }
  echo "--- [Smoke: ${label}] 通过 ---"
}

run_smoke() {
  echo "=== [4/4] 构建发布 jar、链接检查与开服冒烟 ==="
  ./gradlew :mi-neoforge:jar --no-daemon --console=plain
  local mi_jar
  mi_jar=$(ls "$ROOT"/mi-neoforge/build/libs/modern-industry-neoforge-*.jar | head -n1)
  PYTHONIOENCODING=utf-8 "$PY" tools/jar_link_check.py "$mi_jar"

  # 仅 MI 冒烟
  run_smoke_instance "mi-only" "$mi_jar"

  # 确保四个兼容模组已在 Gradle 缓存中
  ./gradlew :mi-neoforge:compileJava -Pwith_compat --no-daemon --console=plain >/dev/null
  local mc create_v mek_v ie_v ae2_v guideme_v
  mc="$(prop minecraft_version)"
  create_v="$(prop create_version)"
  mek_v="$(prop mekanism_version)"
  ie_v="$(prop ie_version)"
  ae2_v="$(prop ae2_version)"
  guideme_v="$(prop guideme_version)"

  local create_jar mek_jar ie_jar ae2_jar guideme_jar
  create_jar="$(find_cached_jar "create-${mc}-${create_v}.jar")"
  mek_jar="$(find_cached_jar "Mekanism-${mek_v}.jar")"
  ie_jar="$(find_cached_jar "ImmersiveEngineering-${ie_v}.jar")"
  ae2_jar="$(find_cached_jar "ae2-${ae2_v}.jar")"
  guideme_jar="$(find_cached_jar "guideme-${guideme_v}.jar")"

  run_smoke_instance "with-compat" "$mi_jar" "$create_jar" "$mek_jar" "$ie_jar" "$ae2_jar" "$guideme_jar"
}

case "$ONLY" in
  "")
    run_unit_and_checks
    run_matrix
    run_smoke
    ;;
  unit) run_unit_and_checks ;;
  matrix) run_matrix ;;
  smoke) run_smoke ;;
  *) echo "不支持的 --only 值: $ONLY" >&2; exit 2 ;;
esac

echo "=== 本地兼容 CI 全部通过 ==="
