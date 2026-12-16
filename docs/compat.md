# 现代工业（MI Core）模组兼容矩阵

本文档说明把 MI Core（Minecraft 1.21.1 / NeoForge）放入科技整合包后，与主流模组的交互行为、配置开关、平衡档位及整合包自定义方式。

> **关于名称区分**：本模组为 **Modern Industry（MI Core，模组 ID `mi`）**，与 Fabric/NeoForge 上另一个同名简称模组 **Modern Industrialization（`modern_industrialization`）** 是完全不同的两个项目，命名空间互不冲突。

---

## 1. 兼容等级定义

| 等级 | 含义 | 测试级别 |
|---|---|---|
| **C0** | 深度适配：独立方块/能力逻辑 + 互通配方 + 内置 MI 平衡包 | 完整 GameTest + 开服冒烟 + 套利检测 |
| **C1** | 只读或单向适配：库存读取、配方查看器、脚本结构定义 | 专项 GameTest / 编译与加载验证 |
| **C2** | 纯数据适配：配方、标签、燃料、推荐配置 | 配方加载测试 + 套利检测 |
| **C3** | 通用接口（FE / ItemHandler / FluidHandler）互通：零适配代码 | 变流器推 FE GameTest + 开服冒烟 |

---

## 2. 模组兼容总表

| 模组 | 等级 | 实测版本范围 | 装了会发生什么 | 能否关闭 | 平衡档 |
|---|---|---|---|---|---|
| **Create（机械动力）** | C0 | `[6.0.11,7)` | 注册动力耦合器 `mi:power_coupler`（双向，默认 1 SU = 4 W）；20 条粉碎轮 + 9 条辊压机互通配方；锌锭/黄铜锭产物统一到 Create；全部 113 个 MI 多方块成员挂 `#create:non_movable` + `PushReaction.BLOCK` 防机械活塞/运动结构搬走 | `mi-common.toml` `[compat] create = false`（仅停用耦合器行为，保留方块注册防双端注册表不一致） | 原始 / MI 平衡（默认）/ 自定义 |
| **Mekanism（通用机械）** | C0 | `[10.7.19,10.8)` | MI 流体口经纯公开 API（`mekanism:chemical_handler` + `IChemicalHandler`）暴露 Mekanism 化学品能力（7 种流体 1:1 互换，见 §4）；**仅放行默认状态（常温常压工业级）流体**；铅/锡/青铜锭产物统一到 Mekanism（无 IE 时钢锭回退 Mekanism）；方铅精矿 → 铅 2 条配方；MI 多方块成员经 `#c:relocation_not_supported` 自动进入纸箱黑名单 | `[compat] mekanism = false` | 原始 / MI 平衡（默认，矿处理 2/3/4/5 倍压到 1.5/2/2.5/3 倍 + 修复 Create 灵魂火把循环）/ 自定义 |
| **Immersive Engineering（沉浸工程）** | C0 | `[12.4.2,13)` | 破碎机 21 + 金属压模机 8 + 电弧炉 1 条互通配方；柴油发电机烧 MI 柴油/燃料油；MI 锅炉与燃气轮机烧生物柴油（36 kJ/mB）；煤焦油入 `c:creosote`；钢/铝/镍锭产物统一到 IE（无 Mekanism 时铅锭回退 IE） | `[compat] immersiveengineering = false` | 原始 / MI 平衡（默认，矿处理压到 1.5×）/ 自定义 |
| **Applied Energistics 2（AE2）** | C1 | `[19.2.20,20)` | 传感器与 PLC 可经 `InventoryApi` 只读查询整座 ME 网络库存；赛特斯石英 → 石英砂 2 条配方；MI 硅入 `c:silicon` | `[compat] ae2 = false` | 无（不显示平衡档） |
| **Refined Storage 2** | C1 | `[2.0.9,3)` | 传感器与 PLC 可经 `InventoryApi` 只读查询整座 RS2 存储网络库存（与 AE2 对称，仓储深度对接归 MI: Storage） | `[compat] refinedstorage = false` | 无 |
| **JEI** | C1 | `19.76+` | 每种工艺一个配方分类 + 可旋转切层的 3D 多方块结构分类；自动隐藏产物统一后被替代的 MI 锭；设施/设备界面排除区域 | 随 JEI 自动扫描 | — |
| **EMI** | C1 | `1.1.24+` | **原生 EMI 插件**（不依赖 JEI 兼容层）：全部工艺分类、3D 多方块结构分类、工作站绑定、排除区域与统一物品隐藏；与 JEI 共装时因分类 ID 对齐自动去重 | 随 EMI 自动扫描 | — |
| **Jade** | C1 | `15.11+` | 设施、设备、管道、多方块成员 4 种实时信息提示 | 随 Jade 自动扫描 | — |
| **Ponder** | C1 | `1.0.92+` | 按 W 查看 54 座设施 3D 搭建演示与机械臂/水泵演示；1.21.1 仅装 Create 即可（Create 内置 Ponder，Modrinth 无官方独立 Ponder 项目） | 客户端自动检测 | — |
| **Patchouli** | C2 | `1.21.1-93+` | 书 + 燧石合成《现代工业手册》（含 3D 搭建投影页） | 纯数据书 | — |
| **KubeJS** | C1 | `2101.7.2+` | 注册 `mi:process` 原生 `RecipeSchema`（通过 `kubejs.plugins.txt` 自动发现，含全部字段提示与 Codec 值域校验，不做额外 KubeJS 事件） | 随 KubeJS 自动加载 | — |
| **Almost Unified** | C2 | `1.21.1` | 见 §3.2 协作说明与推荐配置 `docs/examples/almostunified-unify.json` | 整合包配置 | — |
| **Immersive Petroleum（沉浸原油）** | C2 | `4.5.0-39` | 双向油气互通：MI 原油/石脑油/柴油/炼厂气经 `c:` 标签进入 IP 蒸馏塔、加氢处理器、柴油发电机与火炬塔；IP 原油/石脑油可进 MI 石化装置，IP 柴油/含硫柴油/汽油/煤油/石油气可进 MI 燃气轮机与锅炉 | 纯数据与标准 `c:` 流体标签 | — |
| **Create: Diesel Generators** | C2 | `1.3.16` | 双向互通：MI 原油进 CDG 蒸馏塔，MI 柴油/燃料油/石脑油可驱动 CDG 柴油机/大型引擎；CDG 原油进 MI 石化装置，CDG 柴油/汽油/生物柴油进 MI 燃气轮机与锅炉 | 纯数据与标准 `c:` 流体标签 | — |
| **Create: The Factory Must Grow (TFMG)** | C2 | `1.2.0` | 双向互通：TFMG 原油/石脑油/乙烯/丙烯/重油进 MI 石化/聚合/化工链，TFMG 柴油/煤油/汽油/LPG 进 MI 燃气轮机与锅炉；MI 原油可进 TFMG 钢制分馏塔，MI 燃料与气体挂入 `tfmg:firebox_fuel`/`flammable`/`gas` | 纯数据与标准 `c:` 流体标签 | — |
| **PneumaticCraft: Repressurized（气动工艺）** | C2 | `8.2.24` | 双向互通：MI 原油进气动炼油厂与地震仪，MI 柴油/燃料油/石脑油/天然气/炼厂气/裂解燃料气/乙烯/氢均可进气动液体压缩机（`fuel_quality`）；气动原油进 MI 石化装置，气动柴油/煤油/汽油/LPG/生物柴油进 MI 燃气轮机与锅炉 | 纯数据与标准 `c:` 流体标签 | — |
| **Create: Liquid Fuel** | C2 | `3.0.0` | MI 柴油、燃料油、石脑油、天然气、炼厂气、裂解燃料气经 NeoForge `liquid_fuel` DataMap 驱动 Create 烈焰人燃烧室 | 纯数据（DataMap） | — |
| **Powah / Flux Networks / Create Crafts & Additions / Create: New Age / Oritech** | C3 | `Powah 6.2.10` / `Flux Networks 8.0.0` / `Create C&A 1.7.2` / `Create: New Age 1.2.0` / `Oritech 1.2.14` | 经并网变流器 `mi:grid_tie_converter`（默认 1 FE = 2.5 J、损耗 5%，服务端可配）直接收发 FE（5 个模组均已通过 `FeCompatGameTests` 实测），不破坏 MI 交直流电压体系 | 通用接口，无需开关 | — |

> **未支持 / 不规划**：
> - **Thermal 系列**：截至 2026-12，TeamCoFH 的 Thermal Foundation / Expansion 在 Modrinth 与 CurseForge 均无官方 1.21.1 NeoForge 版本。
> - **CC: Tweaked**：PLC 保持为 MI 唯一内置自动化编程入口，不提供 CC 外设。
> - **CraftTweaker / The One Probe / Curios**：不规划（已由 KubeJS / Jade 覆盖，MI 无可穿戴饰品）。

---

## 3. 产物统一与整合包配置

### 3.1 数据驱动产物统一（`data/mi/compat/unification.json`）

MI 的 `mi:process` 工艺配方在运行时按 `data/mi/compat/unification.json` 动态解析主产物，并由服务端同步给客户端用于 JEI/EMI 隐藏旧物品。默认优先级如下（装了对应模组且未在 `mi-common.toml` 关闭时生效，否则回退 MI 自身锭）：

| 材料 | 默认主产物优先序 |
|---|---|
| 锌 (`mi:zinc_ingot`) | `create:zinc_ingot` |
| 黄铜 (`mi:brass_ingot`) | `create:brass_ingot` |
| 钢 (`mi:steel_ingot`) | `immersiveengineering:ingot_steel` → `mekanism:ingot_steel` |
| 铅 (`mi:lead_ingot`) | `mekanism:ingot_lead` → `immersiveengineering:ingot_lead` |
| 锡 (`mi:tin_ingot`) | `mekanism:ingot_tin` |
| 青铜 (`mi:bronze_ingot`) | `mekanism:ingot_bronze` |
| 铝 (`mi:aluminum_ingot`) | `immersiveengineering:ingot_aluminum` |
| 镍 (`mi:nickel_ingot`) | `immersiveengineering:ingot_nickel` |

- **整合包覆盖**：在数据包里放置同名 `data/mi/compat/unification.json`（或 `data/<你的命名空间>/compat/unification.json`）即可覆盖优先序；把候选数组设为 `[]` 可保留 MI 自身物品。支持 `/reload` 实时生效。
- **旧存档兼容**：已有存档里的旧 MI 锭仍挂完整 `c:ingots/*` 标签可直接当原料使用，且装了对应目标模组时可用 1:1 无序工作台合成直接换成统一主锭。

### 3.2 与 Almost Unified 的协作关系

经 1.21.1 源码核实，Almost Unified 的通用配方统一器（`GenericRecipeUnifier`）只扫描标准键名（`input/inputs/result/results` 等），不会自动改写 `mi:process` 的 `item_inputs` / `item_outputs`：
- **MI 原版工作台 / 熔炼配方**：由 Almost Unified 统一；
- **`mi:process` 工艺配方**：由 MI 自身的 `data/mi/compat/unification.json` 统一。

推荐在整合包的 `config/almostunified/unify.json` 中参考 [docs/examples/almostunified-unify.json](examples/almostunified-unify.json)，让两边的模组优先级保持一致，并把 `mi:process` 加入 `ignoredRecipeTypes`、保留 MI 矿物名矿石标签（`c:ores/sphalerite` 等）。

---

## 4. 流体状态与外部储罐行为

- **Mekanism 化学品接口（`data/mi/compat/mekanism_chemicals.json`）**：
  - 默认 7 种 1:1 对照：`hydrogen`、`chlorine`、`sulfur_dioxide`、`sulfuric_acid`、`ethene↔ethylene`、`brine`、`steam↔low_pressure_steam`。整合包可通过数据包覆写或追加 `data/mi/compat/mekanism_chemicals.json`（值设为空字符串可移除某条映射）。
  - **状态过滤规则**：因 Mekanism `ChemicalStack` 不承载温度、压力与纯度，MI 流体口的化学品接口**只放行默认状态**（常温 ±10 K、1 atm、工业级纯度）流体；高温、高压或高纯流体对 Mekanism 加压管道不可见、不可抽取，且拒绝混灌，杜绝经外部管道绕过加热/加压/提纯工序的套利。
- **Create 流体储罐与常规 `IFluidHandler`**：
  - MI 流体口仅在温度/压力/纯度偏离常态时在 `FluidStack` 上写入 `DataComponent`，常温常压流体不带组件可与外部同种流体自由合并；
  - 经 `CreateGameTests.fluidTankComponentSeparation` 实测确认，Create 6.0.11 的流体储罐严格按 NeoForge `FluidStack.isSameFluidSameComponents` 隔离，高温蒸汽与常温蒸汽**不会**错误合并，温度组件完整保留。

---

## 5. KubeJS `mi:process` 配方示例

装了 KubeJS（2101.7.2+）后，可直接使用类型化构造器（字段写错或 `duration` 超出 `1..72000` 会在重载时给出清晰报错）：

```js
ServerEvents.recipes(event => {
  event.recipes.mi.process('mi:jaw_crusher', 80)
    .itemInputs([
      { ingredient: { tag: 'c:ores/iron' }, count: 1 }
    ])
    .itemOutputs([
      { result: { id: 'mi:crushed_iron_ore', count: 2 }, chance: 1.0, byproduct: false }
    ])
    .energy([
      { medium: 'mi:mechanical', power: 4000 }
    ])
})
```

---

## 6. 稳定性与本地验证

- **异常隔离**：每个适配器初始化与注册均包在 `MiCompat.safeRun` 中，若因对方模组小版本 API 破坏抛出 `LinkageError` 或 `RuntimeException`，仅停用该适配器并在日志打印对方版本与实测范围，游戏正常启动。
- **本地兼容 CI**：
  ```bash
  bash tools/local-compat-ci.sh                 # 全套：单测 + 套利检测 + 平衡包 ID 校验 + 6 组 GameTest 矩阵 + 双组专用服冒烟
  bash tools/local-compat-ci.sh --with-rs       # 额外运行 Refined Storage 2 测试
  bash tools/local-compat-ci.sh --with-fe       # 额外运行 C3 FE 模组验证组
  ```
