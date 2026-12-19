# 现代工业（MI Core）模组兼容矩阵

本文档说明把 MI Core（Minecraft 1.21.1 / NeoForge）放入科技整合包后，与主流模组的交互行为、配置开关、平衡档位、防搬动保护、流体状态规则及整合包自定义方式。

> **关于名称区分**：本模组为 **Modern Industry（MI Core，模组 ID `mi`）**，与 Fabric/NeoForge 上另一个同名简称模组 **Modern Industrialization（`modern_industrialization`）** 是完全不同的两个项目，命名空间互不冲突。

---

## 1. 兼容等级定义

| 等级 | 含义 | 测试级别 |
|---|---|---|
| **C0** | 深度适配：独立方块/能力逻辑 + 互通配方 + 内置 MI 平衡包 | 完整 GameTest + 开服冒烟 + 套利检测 |
| **C1** | 只读或单向适配：库存读取、配方查看器、脚本结构定义 | 专项 GameTest / 编译与加载验证 |
| **C2** | 纯数据适配：配方、标签、燃料、推荐配置、防搬动黑名单 | 配方/标签加载 GameTest + 套利检测 |
| **C3** | 通用接口（FE / `IItemHandler` / `IFluidHandler` / `InventoryApi`）互通：零适配代码 | 端到端 GameTest + 开服冒烟 |

---

## 2. 模组兼容总表

### 2.1 核心适配器与工具插件（C0 / C1 / C2）

| 模组 | 等级 | 实测版本范围 | 装了会发生什么 | 能否关闭 | 平衡档 |
|---|---|---|---|---|---|
| **Create（机械动力）** | C0 | `[6.0.11,7)` | 注册动力耦合器 `mi:power_coupler`（双向，默认 1 SU = 4 W）；20 条粉碎轮 + 9 条辊压机互通配方；锌锭/黄铜锭产物统一到 Create；全部 113 个 MI 多方块成员挂 `#create:non_movable` + `PushReaction.BLOCK` 防机械活塞/运动结构搬走 | `mi-common.toml` `[compat] create = false`（仅停用耦合器行为，保留方块注册防双端注册表不一致） | 原始 / MI 平衡（默认）/ 自定义 |
| **Mekanism（通用机械）** | C0 | `[10.7.19,10.8)` | MI 流体口经纯公开 API（`mekanism:chemical_handler` + `IChemicalHandler`）暴露 Mekanism 化学品能力（7 种流体 1:1 互换，见 §4）；**仅放行默认状态（常温常压工业级）流体**；铅/锡/青铜锭产物统一到 Mekanism（无 IE 时钢锭回退 Mekanism）；方铅精矿 → 铅 2 条配方；MI 多方块成员经 `#c:relocation_not_supported` 自动进入纸箱黑名单 | `[compat] mekanism = false` | 原始 / MI 平衡（默认，矿处理压到 1.5/2/2.5/3 倍 + 修复 Create 灵魂火把循环）/ 自定义 |
| **Immersive Engineering（沉浸工程）** | C0 | `[12.4.2,13)` | 破碎机 21 + 金属压模机 8 + 电弧炉 1 条互通配方；柴油发电机烧 MI 柴油/燃料油；MI 锅炉与燃气轮机烧生物柴油（36 kJ/mB）；煤焦油入 `c:creosote`；煤焦炭经 `c:coal_coke` 双向互通；钢/铝/镍锭产物统一到 IE（无 Mekanism 时铅锭回退 IE） | `[compat] immersiveengineering = false` | 原始 / MI 平衡（默认，矿处理压到 1.5×）/ 自定义 |
| **Applied Energistics 2（AE2）** | C1 | `[19.2.20,20)` | 传感器与 PLC 可经 `InventoryApi` 只读查询整座 ME 网络库存；赛特斯石英 → 石英砂 2 条配方；MI 硅入 `c:silicon`；MI 多方块成员经 `#c:relocation_not_supported` 自动进入 `#ae2:blacklisted/spatial` 空间塔黑名单 | `[compat] ae2 = false` | 无 |
| **Refined Storage 2** | C1 | `[2.0.9,3)` | 传感器与 PLC 可经 `InventoryApi` 只读查询整座 RS2 存储网络库存（与 AE2 对称，仓储深度对接归 MI: Storage） | `[compat] refinedstorage = false` | 无 |
| **JEI** | C1 | `19.76+` | 每种工艺一个配方分类 + 可旋转切层的 3D 多方块结构分类；自动隐藏产物统一后被替代的 MI 锭；设施/设备界面排除区域 | 随 JEI 自动扫描 | — |
| **EMI** | C1 | `1.1.24+` | **原生 EMI 插件**（不依赖 JEI 兼容层）：全部工艺分类、3D 多方块结构分类、工作站绑定、排除区域与统一物品隐藏；与 JEI 共装时自动去重 | 随 EMI 自动扫描 | — |
| **Jade** | C1 | `15.11+` | 设施、设备、管道、多方块成员 4 种实时信息提示 | 随 Jade 自动扫描 | — |
| **Ponder** | C1 | `1.0.92+` | 按 W 查看 54 座设施 3D 搭建演示与机械臂/水泵演示；1.21.1 仅装 Create 即可（Create 内置 Ponder） | 客户端自动检测 | — |
| **Patchouli** | C2 | `1.21.1-93+` | 书 + 燧石合成《现代工业手册》（含 3D 搭建投影页） | 纯数据书 | — |
| **KubeJS** | C1 | `2101.7.2+` | 注册 `mi:process` 原生 `RecipeSchema`（通过 `kubejs.plugins.txt` 自动发现，含全部字段提示与 Codec 值域校验） | 随 KubeJS 自动加载 | — |
| **Almost Unified** | C2 | `1.21.1` | 见 §3.2 协作说明与推荐配置 `docs/examples/almostunified-unify.json` | 整合包配置 | — |

### 2.2 油气衍生模组兼容（C2）

| 模组 | 实测版本 | 交互内容 |
|---|---|---|
| **Immersive Petroleum（沉浸原油）** | `4.5.0-39` | 双向油气互通：MI 原油/石脑油/柴油/炼厂气经 `c:` 标签进 IP 蒸馏塔、加氢处理器、柴油发电机与火炬塔；IP 原油/石脑油进 MI 石化装置，柴油/含硫柴油/汽油/煤油/石油气进 MI 燃气轮机与锅炉 |
| **Create: Diesel Generators** | `1.3.16` | 双向互通：MI 原油进 CDG 蒸馏塔，MI 柴油/燃料油/石脑油驱动 CDG 柴油机/大型引擎；CDG 原油进 MI 石化装置，柴油/汽油/生物柴油进 MI 燃气轮机与锅炉 |
| **Create: The Factory Must Grow (TFMG)** | `1.2.0` | 双向互通：TFMG 原油/石脑油/乙烯/丙烯/重油进 MI 石化/聚合/化工链，柴油/煤油/汽油/LPG 进 MI 燃气轮机与锅炉；MI 原油进 TFMG 分馏塔，MI 燃料与气体入 `tfmg:firebox_fuel`/`flammable`/`gas` |
| **PneumaticCraft: Repressurized（气动工艺）** | `8.2.24` | 双向互通：MI 原油进气动炼油厂与地震仪，MI 8 种流体燃料进气动液体压缩机（`fuel_quality`）；气动原油/燃料反向接入 MI 装置 |
| **Create: Liquid Fuel** | `3.0.0` | MI 柴油、燃料油、石脑油、天然气、炼厂气、裂解燃料气经条件内置包 `compat/createliquidfuel_data` 的 `liquid_fuel` DataMap 驱动 Create 烈焰人燃烧室 |

### 2.3 非油气科技、冶金、统一与安全防护（C2）

| 模组 | 实测版本 | 交互内容与边界 |
|---|---|---|
| **Carry On** | `2.2.6.13` | 全部 113 个 `#mi:multiblock_members` 加入 `carryon:block_blacklist`（经 `ListHandler.isPermitted(Block)` 实测返回 `false`），即使整合包修改 Carry On 配置也无法抱走多方块成员 |
| **Building Gadgets 2** | `21.1.1` | 全部 `#mi:multiblock_members` 显式加入 `buildinggadgets2:deny`（实测 BG2 自身 `deny` 标签不包含 `#c:relocation_not_supported`），防止剪切粘贴/替换/破坏法杖拆坏多方块 |
| **Create: Metallurgy** | `1.0.3-1.21.1` | **精确防套利换算**：MI 熔融金属为 `144 mB/锭`（挂 `c:molten_*`），CM 为 `90 mB/锭`（不挂 `c:molten_*`），两者绝不混入 1:1 标签。双向条件配方：CM 石墨模具以 **`160 mB`**（含重力铸造冒口损耗，切断电弧炉炉渣/电炉灰副产物循环）浇铸 8 种 MI 熔融金属成锭与 5 种金属板；MI 连铸连轧机以 **`90 mB`** 接收 8 种 CM 熔融金属成锭。`c:coal_coke`、`createmetallurgy:slag` 互通；钨锭统一至 `createmetallurgy:tungsten_ingot` |
| **Ender IO** | `8.2.15-beta` | 8 种 MI 特色原矿接入 SAG 磨粉机（`bonus: "none"`，产率与 MI 颚式破碎机一致防刷矿）；合金炉新增青铜（3:1→4）与黄铜（2:1→3）基础合金（保留 MI 高温特种钢/高温合金曲线）；Ender IO 石英粉 1:1 进 MI 颚式破碎机制石英砂；`c:silicon` 互通（MI 单晶拉制仍严格要求电子级 `mi:polysilicon`）；电容库 FE 推送与储罐流体组件保留实测通过 |
| **Industrial Foregoing** | `1.21-3.6.40` | **塑料单向防击穿**：`mi:polyethylene` 入 `c:plastics`（供 IF 化学溶解室使用）、`mi:synthetic_rubber` 入 `c:rubbers`，但 MI 自身配方仍严格要求 `mi:polyethylene` 避免原木胶乳塑料绕过 MI 石油裂解线；`c:biofuel` 接入 MI 燃气轮机（32 kJ/mB）与小/大锅炉 |
| **Oritech（C3 → C2）** | `1.2.14` | 在原有并网变流器 FE 互通基础上，补充 `platinum_ingot`（首选）、`nickel_ingot`、`steel_ingot` 产物统一候选，并通过 `c:sulfuric_acid`、`c:plastics`、`c:silicon`、`c:biofuel` 实现化工与材料互通 |
| **All The Ores (ATO)** | `3.2.0` | 作为 `unification.json` 中 9 种金属锭的兜底统一候选（排在 Create/IE/Mekanism 之后）；**注意**：ATO 会将 `#c:ores/sulfur` 与 `#c:ores/fluorite` 全局加入 `minecraft:needs_iron_tool`，装 ATO 后下界自然硫矿石挖掘等级会随全局标签提升至铁镐级 |
| **FTB Materials** | `21.1.3` | 作为 `unification.json` 中全部 10 种金属锭（含 `platinum`、`tungsten`）的兜底统一候选，并附互斥 1:1 旧锭工作台转换配方 |

### 2.4 通用接口生态验证组（C3，零适配代码）

| 分组 | 已验证模组与版本 | 实测结论 |
|---|---|---|
| **FE 发电与储能** | **Powah** `6.2.10`、**Flux Networks** `8.0.0`、**Create Crafts & Additions** `1.7.2`、**Create: New Age** `1.2.0`、**Oritech** `1.2.14` | 经并网变流器 `mi:grid_tie_converter`（默认 1 FE = 2.5 J、损耗 5%）直接收发 FE，`FeCompatGameTests` 全过 |
| **核电与蒸汽发电** | **Mekanism Generators** `10.7.19.85`、**Extreme Reactors 2** `2.4.28`、**NuclearCraft: Neoteric** `1.3.15` | 并网变流器成功向 NuclearCraft `basic_voltaic_pile` 推 FE；Mekanism Generators 发电机正常暴露 `EnergyStorage`；`mi:low_pressure_steam` 入 `#c:steam` 供外部消费，同时 MI 自身蒸汽配方保持不改为 `#c:steam` 防外部零温压蒸汽套利 |
| **物流管道与自动化** | **Pipez** `1.2.31`、**LaserIO** `1.9.11`、**Integrated Dynamics** `1.39.3` + **Integrated Tunnels** `1.13.2`、**XNet** `7.0.10`、**Modular Routers** `13.2.7`、**Super Factory Manager** `4.34.0` | 与 MI 物品口/流体口/并网变流器邻接交互正常；XNet 控制器实测接收变流器 FE；**Pipez 流体管实测端到端完整保留 450 °C / 10 bar / 电子级全部三项流体组件**（见 §4） |
| **高容容器只读** | **Functional Storage** `1.5.7`、**Sophisticated Storage** `1.6.28` | `MiApi.inventory().view(...)` 实测精确读出 Functional Storage 单格抽屉 `512` 物品（无 64 堆叠截断）与 Sophisticated Storage 铁箱 `200` 物品（深度仓储仍归 MI: Storage） |

> **明确保持边界 / 不做深适配的模组**：
> - **Modern Industrialization**：独立完整工业线，靠通用 `c:` 金属/化工/塑料标签自然互通即可，不做双方配方桥接以免引发套利循环。
> - **Create: Ore Excavation**：与 IE 挖掘机同理，与 MI 矿床/勘探曲线分离，默认不给 MI 稀有矿加无限矿脉（整合包可自行配置）。
> - **Ad Astra / Mystical Agriculture / Productive Bees / Actually Additions / Farmer's Delight**：走通用 FE 与 `c:` 标签或交由整合包配置。
> - **Thermal 系列 / CC: Tweaked / CraftTweaker / The One Probe / Curios**：Thermal 暂无 1.21.1 NeoForge 官方版；其余按规划 v2 结论不做（PLC 为唯一内置编程入口，KubeJS / Jade 已覆盖）。

---

## 3. 产物统一与整合包配置

### 3.1 数据驱动产物统一（`data/mi/compat/unification.json`）

MI 的 `mi:process` 工艺配方在运行时按 `data/mi/compat/unification.json` 动态解析主产物，并由服务端同步给客户端用于 JEI/EMI 隐藏旧物品。默认优先序如下（命中首个已安装且未停用的模组，否则回退 MI 自身锭）：

| 材料 | 默认主产物优先序 |
|---|---|
| 锌 (`mi:zinc_ingot`) | `create` → `alltheores` → `ftbmaterials` |
| 黄铜 (`mi:brass_ingot`) | `create` → `alltheores` → `ftbmaterials` |
| 钢 (`mi:steel_ingot`) | `immersiveengineering` → `mekanism` → `createmetallurgy` → `oritech` → `alltheores` → `ftbmaterials` |
| 铅 (`mi:lead_ingot`) | `mekanism` → `immersiveengineering` → `alltheores` → `ftbmaterials` |
| 锡 (`mi:tin_ingot`) | `mekanism` → `alltheores` → `ftbmaterials` |
| 青铜 (`mi:bronze_ingot`) | `mekanism` → `alltheores` → `ftbmaterials` |
| 铝 (`mi:aluminum_ingot`) | `immersiveengineering` → `alltheores` → `ftbmaterials` |
| 镍 (`mi:nickel_ingot`) | `immersiveengineering` → `oritech` → `alltheores` → `ftbmaterials` |
| 铂 (`mi:platinum_ingot`) | `oritech` → `alltheores` → `ftbmaterials` |
| 钨 (`mi:tungsten_ingot`) | `createmetallurgy` → `ftbmaterials` |

- **整合包覆盖**：在数据包放置同名 `data/mi/compat/unification.json`（或 `data/<命名空间>/compat/unification.json`）即可覆盖优先序；把候选数组设为 `[]` 可保留 MI 自身物品。支持 `/reload` 实时生效。
- **旧存档兼容**：已有存档里的旧 MI 锭挂完整 `c:ingots/*` 标签可直接当原料使用，同时提供 34 条按优先序互斥的 1:1 无序工作台转换配方（`data/mi/recipe/compat/unify_convert/`）可将旧锭换成当前统一主锭。

### 3.2 与 Almost Unified 的协作关系

Almost Unified 的通用配方统一器（`GenericRecipeUnifier`）只扫描标准键名，不会改写 `mi:process` 的 `item_inputs` / `item_outputs`：
- **MI 原版工作台 / 熔炼配方**：由 Almost Unified 统一；
- **`mi:process` 工艺配方**：由 MI 自身的 `data/mi/compat/unification.json` 统一。

推荐参考 [docs/examples/almostunified-unify.json](examples/almostunified-unify.json) 保持两边优先级一致，并把 `mi:process` 加入 `ignoredRecipeTypes`、保留 MI 矿物名矿石标签（`c:ores/sphalerite` 等）。

### 3.3 通用工业 `c:` 标签层

除全部金属锭/粒/粉/板/杆/丝/齿轮与 17 种油气流体标签外，MI Core 现已挂齐：
- **物品**：`c:coal_coke`（`mi:coke`，MI 全部 13 条耗焦炭配方同步接受 `#c:coal_coke`）、`c:slag`、`c:plastics`（`mi:polyethylene`）、`c:rubbers`（`mi:synthetic_rubber`）、`c:silicon`、`c:dusts/sulfur`（`mi:native_sulfur`）。
- **流体**：`c:sulfuric_acid`、`c:chlorine`、`c:hydrogen`、`c:ammonia`、`c:brine`、`c:sulfur_dioxide`、`c:steam`（`mi:low_pressure_steam`，仅对外单向开放），以及 12 种 `c:molten_<metal>`（144 mB 体系）。

---

## 4. 流体状态（温度 / 压力 / 纯度）与外部储罐/管道实测结果

MI 流体口仅在温度、压力或纯度偏离常态时在 NeoForge `FluidStack` 上写入 `DataComponent`，常温常压工业级流体不带组件可与外部同种流体自由合并。经自动化 GameTest 实测：

| 外部组件 / 模组 | 实测对象 | 温压纯度 `DataComponent` 表现 | 说明 |
|---|---|---|---|
| **Pipez `1.2.31`** | `pipez:fluid_pipe`（MI 已成型出料口 → 进料口） | **完整保留**（实测 450 °C / 10 bar / `ELECTRONIC` 传输 2000 mB 零损耗） | 内部调用 `FluidStack.copy()`，安全传输热力学与电子级流体 |
| **Create `6.0.11`** | `create:fluid_tank` | **完整保留并严格隔离** | 按 `isSameFluidSameComponents` 隔离，高温与常温蒸汽不会误混 |
| **Ender IO `8.2.15`** | `enderio:fluid_tank` | **完整保留** | 实测 300 °C 蒸汽存入后完整保留温度组件 |
| **Functional Storage `1.5.7`** | `functionalstorage:fluid_1` | **完整保留** | 实测 300 °C 蒸汽存入流体抽屉后完整保留温度组件 |
| **NuclearCraft `1.3.15`** | `nuclearcraft:basic_barrel` | **完整保留** | 实测 300 °C 蒸汽存入流体桶后完整保留温度组件 |
| **Mekanism `10.7.19`** | 化学品接口（`data/mi/compat/mekanism_chemicals.json`） | **仅放行默认状态（D7 过滤）** | 因 `ChemicalStack` 不承载温压纯度，非默认状态流体对 Mekanism 不可见、不可抽取、拒绝混灌，杜绝绕过热力学/提纯套利 |

> **多方块防搬动保护总览**：全部 113 个 `#mi:multiblock_members` 现已同步覆盖原版活塞（`PushReaction.BLOCK`）、Create 机械活塞/运动结构（`#create:non_movable`）、Mekanism 纸箱与 AE2 空间塔（`#c:relocation_not_supported` → `#ae2:blacklisted/spatial`）、Carry On 2.2.6（`#carryon:block_blacklist`）以及 Building Gadgets 2 `21.1.1`（`#buildinggadgets2:deny`）。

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

- **异常隔离**：每个适配器初始化与注册均包在 `MiCompat.safeRun` 中，若因对方模组小版本 API 变动抛出 `LinkageError` 或 `RuntimeException`，仅停用该适配器并在日志打印对方版本与实测范围，游戏正常启动。
- **本地兼容 CI**：
  ```bash
  bash tools/local-compat-ci.sh                  # 基础全套：单测 + 套利检测 + 平衡包校验 + 6 组 GameTest 矩阵 + 双组专用服冒烟
  bash tools/local-compat-ci.sh --with-rs        # 额外运行 Refined Storage 2
  bash tools/local-compat-ci.sh --with-fe        # 额外运行 C3 FE 模组验证组
  bash tools/local-compat-ci.sh --with-oil       # 额外运行 5 个油气衍生模组组
  bash tools/local-compat-ci.sh --with-protection # 额外运行防搬动与 ATO/FTB Materials 统一组
  bash tools/local-compat-ci.sh --with-tech      # 额外运行 Create: Metallurgy / Ender IO / IF / Oritech 组
  bash tools/local-compat-ci.sh --with-logistics # 额外运行 6 款物流管道与 2 款高容存储 C3 组
  bash tools/local-compat-ci.sh --with-nuclear   # 额外运行 Mekanism Generators / Extreme Reactors / NuclearCraft 组
  bash tools/local-compat-ci.sh --all-extended   # 运行全部扩展兼容组
  ```
