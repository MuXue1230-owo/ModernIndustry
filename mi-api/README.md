# 为 Modern Industry 开发衍生模组

这份指南使用 Minecraft 1.21.1、NeoForge 21.1.268 和 Java 21。已发布的编译依赖是 `io.github.muxue1230.mi:mi-api:0.8.0`。Core 主干正在验证 0.8.1，已有衍生模组可以继续按 0.8.0 编译。模组版本、API 版本和世界数据版本分别管理。

## 接入现有 NeoForge 项目

在项目的 `build.gradle` 中添加公开 Maven 仓库和编译依赖。

```groovy
repositories {
    exclusiveContent {
        forRepository {
            maven { url = uri('https://raw.githubusercontent.com/MuXue1230-owo/ModernIndustry/maven') }
        }
        filter { includeModule 'io.github.muxue1230.mi', 'mi-api' }
    }
}
dependencies {
    compileOnly 'io.github.muxue1230.mi:mi-api:0.8.0'
    // 仅开发运行时需要。用 -Pmi_core_jar=/path/to/modern-industry-neoforge-....jar 指定本体。
    if (providers.gradleProperty('mi_core_jar').isPresent()) {
        runtimeOnly files(rootProject.file(providers.gradleProperty('mi_core_jar').get()))
    }
}
```

在 `META-INF/neoforge.mods.toml` 中声明本体依赖。将 `your_mod` 换成自己的 mod ID。以下范围针对使用 0.8.0 的示例，填写自己测过的本体版本。

```toml
[[dependencies.your_mod]]
modId = "mi"
type = "required"
versionRange = "[0.6.0,0.7.0)"
ordering = "AFTER"
side = "BOTH"
```

运行时只放本体和你的模组。不要把 `mi-api` 作为额外模组放进 mods 目录，也不要将其打进衍生 JAR。否则可能出现类重复或同名接口无法转换。编译期常量 `MiConstants.API_VERSION` 可能已经内联，不能用它探测运行时是否存在可选功能。

## 选择接入点

| 需求 | 入口 | 约定 |
| --- | --- | --- |
| 统一时间、能量、压强和温度 | [unit](src/main/java/io/github/muxue1230/mi/api/unit) | 20 刻每秒。功率 W，能量 J，压强 Pa，温度以 0.1 K 存储。用 `Temperature.ofCelsius` 处理摄氏值。 |
| 接入供能 | [EnergyPort](src/main/java/io/github/muxue1230/mi/api/energy/EnergyPort.java) | 先用 `simulate=true` 查询，实际传输以第二次返回值为准。检查介质和电压，不能把一次模拟当作预留。 |
| 发布设备读数 | [DataPointProvider](src/main/java/io/github/muxue1230/mi/api/machine/DataPointProvider.java) | 通过 `DataPointSink` 给出本次读数。点名称与单位由提供者约定。 |
| 声明多方块与材料 | `MiApi.structures()`、`MiApi.materials()` | 使用自己的命名空间。参考 [Physics](https://github.com/MuXue1230-owo/ModernIndustry-Physics) 对材料读数和属性的使用。 |
| 读库存或接入新的库位 | [InventoryApi](src/main/java/io/github/muxue1230/mi/api/inventory/InventoryApi.java) | 只在服务端主线程取当前刻的快照。自定义提供者对不负责的位置返回 null，已接管的空仓返回空视图。 |
| 注册存储条件、监听入出库 | [StorageApi](src/main/java/io/github/muxue1230/mi/api/storage/StorageApi.java) | 无 Storage 本体时也可注册。先查 `installed()`，有仓库提供者才能实际执行入库检查和产生事件。 |
| 扩展 PLC 指令或扩展卡 | [PlcApi](src/main/java/io/github/muxue1230/mi/api/plc/PlcApi.java)、[PlcExpansionCard](src/main/java/io/github/muxue1230/mi/api/plc/PlcExpansionCard.java) | 用自己的 ID 声明参数、执行费用和作用。跨扫描保留状态，读回执后再决定下一步。 |

### 注册时机和库存事务

对于依赖 Core 已装好的服务，在 `FMLCommonSetupEvent.enqueueWork` 中注册一次。不要在每次进世界时重复注册全局条件或监听器。只保留不可变 ID，使用时再从当前服务端世界查找方块。不要让监听器长期持有玩家、世界、区块或旧库存视图。

1. 在服务端查 `view(level, pos, side)`。读取插件只能看到空位时，先核对区块是否加载、访问面和提供者优先级。比较物品要同时比较组件。
2. 用 `reserve(level, pos, template, count, ttlTicks)` 申请临时预留。预留只做记账，其他系统仍可能取走实物。重启或到期后重新查询，不能把预留 ID 当作存档中的货物。
3. 在原维度 `commit`，成功后接收返回的物品。短缺时检查结果中未能退回的物品，妥善安置后再重试。只读提供者会返回 `UNSUPPORTED`。放弃时在原维度 `release`，不要把失败的提交当成交付。即使只有一个调用方，也应在 0.8.0 上主动复制可变物品。

## 兼容范围

- **0.8 系列基础约定**涵盖 `MiConstants.id`、模组命名空间、`unit` 的数值换算和饱和运算、`EnergyPort` 现有必选方法、`DataPointProvider` 与 `DataPointSink`。补丁保持既有调用方式。对外部实现者增加能力时提供默认方法或单独接口。
- **实验接口**以 `@ApiStatus.Experimental` 标记为准，包括库存、仓储、房间、PLC 以及电流类型等。保留 0.8.0 现有签名并执行回归测试。跨次版本仍应读[变更记录](../CHANGELOG-api.md)并复测。其余领域接口按用例验证，未作全面冻结。
- **实现细节**包括 `MiApi.Internal`、标有 `@ApiStatus.Internal` 的成员和 `mi-core` 等实现模块。普通衍生模组不应安装或替换 Core 的服务。注册自己提供的内容即可。
- **世界数据**使用自有命名空间、独立数据版本和逐步迁移。避免保存枚举序号、Java 类名或运行时对象引用。读旧存档时对缺少的字段给出兼容默认值。新旧版本混用前备份存档，在副本中测试重启和区块重载。

## 在 Core 仓库中验证

```sh
./gradlew :mi-api:unitTest :mi-neoforge:runGameTestServer
```

兼容测试离线比对[已发布 JAR 的类型清单](src/test/resources/compat/mi-api-0.8.0.txt)。检查现有类型、字段、方法、泛型声明、编译期常量和枚举顺序，阻止给原有类型新增必实现方法。清单记录的内部符号仅用于发现意外改动。行为和存档语义还需游戏测试验证。不要用本次构建的输出直接覆盖基线。
