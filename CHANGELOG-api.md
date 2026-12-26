# mi-api 变更记录

版本按 semver，以 `MiConstants.API_VERSION` 为准，独立于模组版本。1.0 之前次版本号可以有破坏性变更，在这里单列。
新接口统一标 `@ApiStatus.Experimental`，评审冻结后去掉；准备移除的标 `@Deprecated(forRemoval = true)` 并至少保留一个次版本。实现包（`mi-core`、`mi-logistics` 等）不承诺兼容。

## 0.8.1（随 Core 0.7.0 提供）

现有模组继续依赖公开的 0.8.0。保留原接口和存档数据版本，补丁的兼容边界见[开发指南](mi-api/README.md#兼容范围)。

- 修复超大库存折算标准堆数的溢出。PLC 读取大库存的费用上限仍为 `Integer.MAX_VALUE`。
- 库存预留和仓储事件对外提供物品及位置快照。改动返回的物品不会改写待提交的种类、原库存或其他监听者读到的组件。
- 释放预留与提交一样要求同一维度。跨维度调用返回 false，原预留保留到释放、成功提交或超时。

## 0.8.0（2026-12-19）

坐标为 `io.github.muxue1230.mi:mi-api:0.8.0`。请使用[公开 Maven 仓库](README.md#开发衍生模组)。

- `PlcApi.registerCall` 和 `PlcCommand.schema` 支持用 `PlcCall` 声明参数类型、周期费用和对世界的影响。旧指令仍可用 `registerCommand` 注册。
- 指令在主线程提交，控制程序在后续扫描读取回执。`PlcContext.requestId()` 可用于区分机箱、启动代次和请求序号。
- `PlcExpansionItem` 可为扩展槽提供寄存器描述。

新增实验性 `plc.PlcDiagnostic`。离线编译器和游戏共享诊断码、来源、行列及文本参数，无需加载游戏类型。原有 PLC 扩展注册接口保持兼容。

新增实验性 `plc.PlcExpansionCard`。扩展卡用不可变表声明 1 KiB 窗口内各寄存器的偏移、宽度、初值、等待周期和读写权限。输入、输出和中断在扫描边界交换。

## 0.7.0（2026-12-15）

无破坏性变更，只有新增。

**新增**
- `machine.MaintenanceTarget`（`@ApiStatus.Experimental`）：多方块设施接入维护口（`mi:maintenance`）与自动换件（PLC `<部件>.replace := 1`、基础控制器 `REPLACE`、工厂中控 `CALL("mi:maintain")`）的统一扩展接口。
- `multiblock.PortType.MAINTENANCE`（`mi:maintenance`）与 `machine.ReasonCode.MAINTENANCE` / `FLOODED` / `HARDWARE` / `POWER`。
- `machine.WearView` 默认方法：`hotSwap()`、`swapSeconds()`、`lifeFactor()`。
- `multiblock.StructureLogic.tickWhenStopped(StructureContext, int)` 与 `StructureContext.turnOff(ReasonCode)` / `turnOn()`（`@ApiStatus.Experimental`），支持停机/故障态下的自然冷却、转子惰转与换件倒计时推进。
- `multiblock.StructureLogic.writeConfig` / `readConfig`：多方块逻辑的纯配置导入/导出钩子（不含库存与运行态）。

## 0.6.0（2026-12-14）

无破坏性变更，只有新增。

**新增**
- `room` 包（issue #3 P2，房间框架公开）：`RoomType`（墙体匹配、体积 / 边长上限、每 tick 扫描格数、静态属性；开着的门一律不算墙）、`Room`（已封闭的房间，`property(key)` 可给动态值）、`RoomScanner`（从控制器正面分帧广度优先泛洪，墙以外的方块照样穿过；`step` / `scanAll` / `walls()` / `countWalls` / `toRoom`）、`RoomApi`（`MiApi.rooms()`：`registerType`、`type`、`typeFor(控制器方块)`、`publish`、`withdraw`、`roomsAt`、`property(level, pos, key)`，常量 `CLEANLINESS`、`TEMPERATURE`）。
- 工艺条件 `cleanliness` 读的房间洁净度改为房间属性 `mi:cleanliness`：衍生模组的房间给出这个属性，房间里的 MI 设施同样得到加成。

**公开的数据格式**
- 结构 JSON `"kind": "spatial"`：`controller`、`walls`（匹配器写法同 `keys`）、`max_volume`（默认 32768）、`max_edge`（64）、`cells_per_tick`（2048）、`properties`（属性 id → 数值）。房间类型 id 就是结构 id；同 id 时数据包定义优先于代码登记。
- 结构 JSON `"kind": "composite"`：`members`（`structures`、`min`、`max`，按顺序）、`on_member_lost`（`pause` / `independent`）。和旧的 `data/<ns>/mi/line/*.json` 写法相同，同 id 时结构目录里的优先。

## 0.5.0（2026-12-13）

无破坏性变更，0.4.0 的代码可以直接升级。衍生模组只调用 `StructureApi` 时不受影响；自己实现了 `StructureApi` 接口的（一般不会）需要补上两个新方法。

**新增**
- `StructureApi.newController(BlockBehaviour.Properties)` 与 `StructureApi.trackController(Supplier<? extends Block>)`：衍生模组在自己的命名空间注册多方块控制器，配上自己的结构 JSON（`controller` 字段写这个方块），成型、扳手报错、加段重新成型、失效 / 挂起 / 只取不存、拆除分批掉落都和 MI 的设施一样（issue #3）。`trackController` 要在模组构造期调用。
- 行为说明（第三方结构同样适用）：扳手右键结构里任意一格都会成型或报错；未成型时空手右键控制器不开界面只报状态；装了 Jade 时对着已成型结构的任意成员都显示设施状态。方块本身有扳手操作的（断路器、齿轮箱、阀门，或打了 `mi:wrench_interactive` 方块标签的）保持自己的操作。
- `fluid.VesselStrength`：储罐爆破压强的计算接口，默认额定耐压 × 4；MI: Physics 在模组构造期用 `VesselStrength.install` 换成按材料强度计算。
- `energy.CurrentType`（AC / DC / ANY）与 `EnergyPort.currentType()`（默认 ANY）：交直流电网（主规格 4.6）。

**公开的数据格式**（不是 Java 接口，衍生模组用自己的命名空间写数据即可）
- 研究主题：`data/<ns>/mi/research/<path>.json`，字段 `field`（领域）、`icon`（图标物品 id）、`unlocks`（成果物品 id 列表，只作说明）；名称和说明走语言键 `research.<ns>.<path>` 与 `research.<ns>.<path>.desc`。主题 id 是 `<ns>:<path>`，写在技术资料的数据组件 `mi:research_topic` 上。
- `mi:process` 配方的 `item_inputs` 条目新增可选字段 `"consumed"`（默认 `true`）。写 `false` 的输入只要求在设施里，配方完成后留在原位，只需要一份（不随并行批数翻倍）。配合 `{"type": "neoforge:components", "items": "mi:technical_dossier", "components": {"mi:research_topic": "<ns>:<path>"}}` 就是「需要某主题的技术资料」。手工装配台不做带不消耗输入的配方。
- 进度触发器 `mi:structure_formed`：`{"trigger": "mi:structure_formed", "conditions": {"structure": "<结构 id>"}}`，结构成型时给 24 格内的玩家触发；不写 `structure` 时任何结构都算。

## 0.4.0（2026-12-11）

无破坏性变更，0.3.0 的代码可以直接升级。

**新增**
- `control.ControlPoint`：信息网络上可读写的设备（`标签.字段`），PLC 通过它控制传送带、机械臂、漏斗、水泵等执行器；第三方设备实现后即可被 PLC 读写。
- 说明：第三方库存经 `InventoryApi.registerProvider` 接入的用法有了正式示例：Industrial Continuum 自带的应用能源 2 适配器以优先级 50 注册只读来源，让库存传感器和 PLC 读到整个 ME 网络。

## 0.3.0（2026-12-11）

首个正式发布的版本：`io.github.muxue1230.mi:mi-api:0.3.0`。从 0.2.0（抽自 Core jar）升级时注意下面的破坏性变更。

**破坏性变更**
- `StructureCapability.register` 对同一 ID 用不同合并规则重复注册时抛出 `IllegalStateException`（以前静默返回先注册的一方）。
- `StructureApi.registerLogicType` / `bindLogic` 重复注册同一 ID 时抛出 `IllegalStateException`（以前静默覆盖）。
- `StorageEnvironment.traits` 变为不可变副本。

**新增**
- `StructureContext.memberCount(Block)`：统计已成型结构里某种方块的成员数（默认实现返回 0）。
- 压差流量（路线 #4）：`FluidEndpoint.pumpHead()`（源头扬程，默认 1 bar）与 `FluidEndpoint.backPressure()`（接收端背压，默认常压）。Core 管网按 √(压差 / 1 bar) 放大或缩小额定流量（最多 4 倍），压差不为正时不送；送达压力随流量下降，不再原样传递。
- 库存预留两阶段事务：`InventoryApi.commit(level, reservation, side)` 按预留全有或全无地取货，返回 `CommitResult`（`COMMITTED` / `NOT_FOUND` / `SHORTAGE` / `UNSUPPORTED`）；先到的预留优先，外部取走造成的短缺由后到的预留承担。库存来源可实现 `InventoryProvider.handle` 返回 `InventoryHandle` 以支持取货（默认只读）。
- `FixedMath`（`api.unit`）：饱和加减乘与不受 long 范围限制的 `mulDiv`；`Units.energyFor` 与 `TemperedFluid.mix` 改用它，越界时饱和而不是回绕。
- `StructureCapability.byId` 对未注册的 ID 按前缀推断合并规则（`catalyst/` → any，`operation/` → sum，其余 → max），并记为隐式条目；`StructureCapability.implicitIds()` 列出仍是隐式的 ID。

## 0.2.0（S0，为 MI: Storage 等衍生模组准备，issue #1）

**破坏性变更**
- `TemperedFluid` 从 `io.github.muxue1230.mi.logistics.fluid` 移到 `io.github.muxue1230.mi.api.fluid`，新增 `pressure`（Pa）与 `purity`（`PurityGrade`）两个分量；三参数构造仍可用（常压、工业级）。混合时压力取较高者、纯度取较低者。
- 服务端配置 `plc.instructionBudget` / `plc.minScanInterval` 改为 `plc.budgetPerScan`（默认 1024）/ `plc.scanPeriodTicks`（默认 10）。

**新增（Experimental）**
- `api.port`：`FluidEndpoint`、`ItemEndpoint` 端口契约；`PortRateLimit` 限速契约与 `TokenBucket` 令牌桶。Core 的物品口、流体口按服务端配置 `ports.itemsPerTick`（64）/ `ports.fluidPerTick`（1000 mB）限速。
- `api.inventory`：`InventoryView` 只读快照、`InventoryProvider`、`InventoryApi`（`registerProvider`、带 TTL 的 `reserve` / `release`、`available`），经 `MiApi.inventory()` 取得。
- `api.plc`：`PlcCommand`（DONE / PENDING / FAILED）、`PlcContext`（预算、跨周期 state）、`PlcApi`（`registerCommand`、扫描周期、每周期预算、`inventoryCost`），经 `MiApi.plc()` 取得。
- `api.storage`：`StorageApi`（存储条件注册、入出库事件；没装 MI: Storage 时 `installed()` 为 false，注册照常）、`StorageCondition`、`StorageEnvironment`、`StorageEvent`，经 `MiApi.storage()` 取得。
- `api.machine.WearView` 与 `WearView.Provider`：耗损部件只读视图。
- `DropSink.itemQueued`：排队掉落，合并满堆、按 `drops.stacksPerTick`（8）每 tick 生成。
- `Units`：`CUBIC_METER_MB = 1000`、`STANDARD_STACK = 64`、`ATMOSPHERE_PA`、`cubicMeters()`、`standardStacks()`。
- 数据组件 `mi:pressure`（long，Pa）。

**构建**
- `mi-api` 可单独发布：`./gradlew :mi-api:publishToMavenLocal`，或 `:mi-api:publishAllPublicationsToBuildRepoRepository` 发到 `build/repo`。坐标 `io.github.muxue1230.mi:mi-api:0.2.0`，POM 不带依赖，衍生模组自带 Minecraft 环境 `compileOnly` 它。
